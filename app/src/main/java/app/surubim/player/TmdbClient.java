package app.surubim.player;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Motor TMDb Cinema v7 para SURUBIM Celular (espelhando a arquitetura robusta do TV Pro):
 * - Sempre resolve pôster oficial HD (w500) e banner HD (w1280) do TMDb para Filmes e Séries,
 *   eliminando capas repetidas/erradas do provedor.
 * - Rotação automática entre chaves do servidor + 3 chaves reservas em caso de 429/401/403/5xx.
 * - Pools separados (Filmes / Séries / Pré-aquecimento) + deduplicação in-flight por título.
 * - Cache em RAM (1600 entradas, 0ms) + SQLite persistente (prefixo v7:) + pré-aquecimento na entrada.
 * - WeakHashMap de tags para nunca colidir com ImageView.setTag() do ImageLoader.
 */
public class TmdbClient {
    private static final String IMG_POSTER = "https://image.tmdb.org/t/p/w500";
    private static final String IMG_BACKDROP = "https://image.tmdb.org/t/p/w1280";
    private static final String CACHE_PREFIX = "v7:";
    private static final long MIN_INTERVAL_MS = 60L;

    private static final Pattern YEAR_RE = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");
    private static final Pattern BRACKETS_RE = Pattern.compile("\\[[^\\]]*\\]|\\([^)]*\\)");
    private static final Pattern NOISE_RE = Pattern.compile("(?i)\\b(4k|8k|uhd|fhd|hd|sd|hdr|h265|h264|hevc|dublado|dub|legendado|leg|dual|audio|nacional|completo|cam|hdcam|webrip|bluray|cinema|lancamento|lançamento|qualidade|ts|telesync|pt-br|ptbr|br)\\b");
    private static final Pattern SE_RE = Pattern.compile("(?i)\\b(s\\d{1,2}e\\d{1,3}|t\\d{1,2}e\\d{1,3}|temporada\\s*\\d+)\\b.*$");
    private static final Pattern LEAD_JUNK = Pattern.compile("^[\\s•·∙●○▪▫.\\-|►▸»]+");

    private static final ExecutorService EXEC = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "SurubimTmdbMov");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final ExecutorService EXEC_SERIES = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "SurubimTmdbSer");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final ExecutorService PREWARM_EXEC = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "SurubimTmdbWarm");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object RATE_LOCK = new Object();
    private static final Object SERIES_RATE_LOCK = new Object();
    private static long lastRequestAt = 0L;
    private static long lastSeriesRequestAt = 0L;
    private static int keyIdx = 0;
    private static int seriesKeyIdx = 1;

    private static final LruCache<String, CatalogDb.TmdbEntry> MEM_CACHE = new LruCache<>(1600);
    private static final Map<ImageView, String> REQ_TAGS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ConcurrentHashMap<String, Object> IN_FLIGHT_LOCKS = new ConcurrentHashMap<>();

    public interface DetailsCallback {
        void onResult(CatalogDb.TmdbEntry entry);
    }

    public interface TrendingCallback {
        void onTitles(List<String> titles);
    }

    private static final String[] BACKUP_TMDB_KEYS = new String[] {
            "1924847c6443ccece618e3d11fd1157c",
            "2e4bd757fb3c9abfc765e99a37fd8cec",
            "b95bdc9e0ea55b5e22569d1caf0a47c9"
    };

    private static volatile String cachedRawTmdbKeys = null;
    private static volatile List<String> cachedTmdbKeys = new ArrayList<>();

    private static List<String> getKeys(Context ctx) {
        String raw = "";
        try {
            raw = ApiClient.prefs(ctx).getString("tmdb_keys", "");
            if (raw == null) raw = "";
        } catch (Exception ignored) {}
        if (raw.equals(cachedRawTmdbKeys) && !cachedTmdbKeys.isEmpty()) return cachedTmdbKeys;
        List<String> keys = new ArrayList<>();
        try {
            if (raw.startsWith("[")) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String k = arr.optString(i, "").trim();
                    if (!k.isEmpty() && !keys.contains(k)) keys.add(k);
                }
            }
        } catch (Exception ignored) {}
        for (String bk : BACKUP_TMDB_KEYS) {
            if (bk != null && !bk.isEmpty() && !keys.contains(bk)) keys.add(bk);
        }
        cachedRawTmdbKeys = raw;
        cachedTmdbKeys = keys;
        return keys;
    }

    private static String nextApiKey(List<String> keys, boolean isSeries) {
        if (isSeries) {
            synchronized (SERIES_RATE_LOCK) {
                int idx = seriesKeyIdx % keys.size();
                seriesKeyIdx = (idx + 1) % keys.size();
                return keys.get(idx);
            }
        }
        synchronized (RATE_LOCK) {
            int idx = keyIdx % keys.size();
            keyIdx = (idx + 1) % keys.size();
            return keys.get(idx);
        }
    }

    private static void waitRateSlot(boolean isSeries) {
        if (isSeries) {
            synchronized (SERIES_RATE_LOCK) {
                long now = System.currentTimeMillis();
                long wait = (lastSeriesRequestAt + MIN_INTERVAL_MS) - now;
                if (wait > 0) {
                    try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
                }
                lastSeriesRequestAt = System.currentTimeMillis();
            }
            return;
        }
        synchronized (RATE_LOCK) {
            long now = System.currentTimeMillis();
            long wait = (lastRequestAt + MIN_INTERVAL_MS) - now;
            if (wait > 0) {
                try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
            }
            lastRequestAt = System.currentTimeMillis();
        }
    }

    private static String[] cleanTitleAndYear(String rawTitle) {
        if (rawTitle == null) return new String[]{"", ""};
        String year = "";
        Matcher ym = YEAR_RE.matcher(rawTitle);
        while (ym.find()) year = ym.group(1);

        String s = rawTitle;
        s = LEAD_JUNK.matcher(s).replaceFirst("");
        s = SE_RE.matcher(s).replaceAll(" ");
        s = BRACKETS_RE.matcher(s).replaceAll(" ");
        s = NOISE_RE.matcher(s).replaceAll(" ");
        if (!year.isEmpty()) s = s.replace(year, " ");
        s = s.replaceAll("[|_/:\\-]+", " ").replaceAll("\\s+", " ").trim();
        return new String[]{s, year};
    }

    private static String simplifyTitleForRetry(String clean) {
        if (clean == null) return "";
        String s = clean.trim();
        int idx = s.indexOf(" - ");
        if (idx >= 3) s = s.substring(0, idx).trim();
        String[] parts = s.split("\\s+");
        if (parts.length > 4) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                if (i > 0) sb.append(' ');
                sb.append(parts[i]);
            }
            return sb.toString().trim();
        }
        return s;
    }

    private static String buildCacheKey(int type, String clean, String year) {
        String kind = (type == 2) ? "tv" : "movie";
        return CACHE_PREFIX + kind + ":" + clean.toLowerCase(Locale.ROOT) + (year.isEmpty() ? "" : (":" + year));
    }

    private static String normTmdb(String s) {
        if (s == null || s.isEmpty()) return "";
        String nfd = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }

    private static String extractYearHint(String text) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = YEAR_RE.matcher(text);
        String y = "";
        while (m.find()) y = m.group(1);
        return y;
    }

    private static JSONObject pickBestTmdbResult(JSONArray results, String cleanQuery, String queryYear, boolean isTv) {
        if (results == null || results.length() == 0) return null;
        String qNorm = normTmdb(cleanQuery);
        if (qNorm.isEmpty()) return null;
        String[] qToks = qNorm.split(" ");
        int qYearNum = 0;
        if (queryYear != null && queryYear.length() == 4) {
            try { qYearNum = Integer.parseInt(queryYear); } catch (Exception ignored) {}
        }

        JSONObject best = null;
        int bestScore = Integer.MIN_VALUE;
        int limit = Math.min(results.length(), 10);

        for (int i = 0; i < limit; i++) {
            JSONObject obj = results.optJSONObject(i);
            if (obj == null) continue;
            String t1 = normTmdb(isTv ? obj.optString("name", "") : obj.optString("title", ""));
            String t2 = normTmdb(isTv ? obj.optString("original_name", "") : obj.optString("original_title", ""));
            String cand = !t1.isEmpty() ? t1 : t2;
            if (cand.isEmpty()) continue;

            int score = 0;
            boolean exact = qNorm.equals(t1) || qNorm.equals(t2);
            if (exact) {
                score += 120;
            } else if ((!t1.isEmpty() && (t1.startsWith(qNorm) || qNorm.startsWith(t1)))
                    || (!t2.isEmpty() && (t2.startsWith(qNorm) || qNorm.startsWith(t2)))) {
                score += 75;
            } else {
                int matched = 0;
                int significant = 0;
                for (String qt : qToks) {
                    if (qt.length() < 2) continue;
                    significant++;
                    if (t1.contains(qt) || t2.contains(qt)) matched++;
                }
                if (significant == 0 || matched == 0) continue;
                int ratio = (matched * 100) / significant;
                if (ratio < 55) continue;
                score += (ratio * 60) / 100;
            }

            String dt = isTv ? obj.optString("first_air_date", "") : obj.optString("release_date", "");
            if (qYearNum > 0 && dt != null && dt.length() >= 4) {
                try {
                    int rYear = Integer.parseInt(dt.substring(0, 4));
                    int diff = Math.abs(rYear - qYearNum);
                    if (diff == 0) score += 35;
                    else if (diff == 1) score += 18;
                    else if (diff <= 3) score += 5;
                    else if (diff >= 6 && !exact) score -= 35;
                } catch (Exception ignored) {}
            }

            String pp = obj.optString("poster_path", "");
            if (pp != null && !pp.isEmpty() && !"null".equals(pp)) score += 18;
            String bp = obj.optString("backdrop_path", "");
            if (bp != null && !bp.isEmpty() && !"null".equals(bp)) score += 8;
            double pop = obj.optDouble("popularity", 0);
            if (pop > 20) score += 10;
            else if (pop > 5) score += 5;

            if (score > bestScore) {
                bestScore = score;
                best = obj;
            }
        }
        return bestScore >= 40 ? best : null;
    }

    private static JSONArray searchTmdbRaw(List<String> keys, boolean isSeries, String endpoint, String lang, String query, String year) {
        int maxAttempts = Math.min(keys.size(), 4);
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            String apiKey = nextApiKey(keys, isSeries);
            waitRateSlot(isSeries);
            HttpURLConnection conn = null;
            try {
                String q = URLEncoder.encode(query, "UTF-8");
                StringBuilder urlStr = new StringBuilder("https://api.themoviedb.org/3/search/")
                        .append(endpoint)
                        .append("?api_key=").append(apiKey)
                        .append("&language=").append(lang)
                        .append("&include_adult=false&query=").append(q);
                if (year != null && !year.isEmpty()) {
                    urlStr.append("tv".equals(endpoint) ? "&first_air_date_year=" : "&year=").append(year);
                }
                conn = (HttpURLConnection) new URL(urlStr.toString()).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(7500);
                int code = conn.getResponseCode();
                if (code == 429 || code == 401 || code == 403 || code >= 500) {
                    continue;
                }
                if (code != 200) return null;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject json = new JSONObject(sb.toString());
                return json.optJSONArray("results");
            } catch (Exception ignored) {
                if (attempt + 1 >= maxAttempts) return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private static CatalogDb.TmdbEntry entryFromJson(JSONObject best, String fallbackYear, boolean isTv) {
        CatalogDb.TmdbEntry entry = new CatalogDb.TmdbEntry();
        String pp = best.optString("poster_path", "");
        String bp = best.optString("backdrop_path", "");
        entry.poster = (pp != null && !pp.isEmpty() && !"null".equals(pp)) ? (IMG_POSTER + pp) : "";
        entry.backdrop = (bp != null && !bp.isEmpty() && !"null".equals(bp)) ? (IMG_BACKDROP + bp) : "";
        entry.overview = best.optString("overview", "");
        String dt = isTv ? best.optString("first_air_date", "") : best.optString("release_date", "");
        entry.year = (dt != null && dt.length() >= 4) ? dt.substring(0, 4) : fallbackYear;
        double vote = best.optDouble("vote_average", 0);
        entry.rating = vote > 0.1 ? String.format(Locale.US, "%.1f", vote) : "";
        return entry;
    }

    /**
     * Consulta instantânea em RAM (0ms) — usada pela Home/Hero para troca instantânea sem piscar.
     */
    public static CatalogDb.TmdbEntry getCachedEntry(Context ctx, int type, String rawTitle, String groupHint) {
        if (type == 0 || rawTitle == null || rawTitle.isEmpty()) return null;
        String[] ty = cleanTitleAndYear(rawTitle);
        String clean = ty[0];
        String year = ty[1];
        if (clean.length() < 2) return null;
        return MEM_CACHE.get(buildCacheKey(type, clean, year));
    }

    private static CatalogDb.TmdbEntry queryTmdbSync(Context ctx, int type, String rawTitle) {
        return queryTmdbSync(ctx, type, rawTitle, "");
    }

    private static CatalogDb.TmdbEntry queryTmdbSync(Context ctx, int type, String rawTitle, String groupHint) {
        if (ctx == null || type == 0) return null;
        String[] ty = cleanTitleAndYear(rawTitle);
        String clean = ty[0];
        String year = ty[1];
        if (clean.length() < 2) return null;

        final boolean isTv = (type == 2);
        final String kind = isTv ? "tv" : "movie";
        final String cacheKey = buildCacheKey(type, clean, year);

        // 1. RAM cache (0ms)
        CatalogDb.TmdbEntry mem = MEM_CACHE.get(cacheKey);
        if (mem != null) return mem;

        // 2. Deduplicação in-flight: evita requisições simultâneas repetidas para o mesmo título
        Object lock = IN_FLIGHT_LOCKS.computeIfAbsent(cacheKey, k -> new Object());
        synchronized (lock) {
            try {
                mem = MEM_CACHE.get(cacheKey);
                if (mem != null) return mem;

                // 3. SQLite cache persistente (v7:)
                CatalogDb.TmdbEntry cached = CatalogDb.get(ctx).getTmdbCache(cacheKey);
                if (cached != null) {
                    if (cached.backdrop != null && cached.backdrop.contains("/w780/")) {
                        cached.backdrop = cached.backdrop.replace("/w780/", "/w1280/");
                    }
                    if (cached.poster != null && cached.poster.contains("/w342/")) {
                        cached.poster = cached.poster.replace("/w342/", "/w500/");
                    }
                    MEM_CACHE.put(cacheKey, cached);
                    return cached;
                }

                List<String> keys = getKeys(ctx);
                if (keys.isEmpty()) return null;

                // Tentativa 1: pt-BR com ano (se houver)
                JSONArray results = searchTmdbRaw(keys, isTv, kind, "pt-BR", clean, year);
                JSONObject best = pickBestTmdbResult(results, clean, year, isTv);

                // Tentativa 2: pt-BR sem filtro de ano (muitos títulos têm ano divergente no catálogo)
                if (best == null && !year.isEmpty()) {
                    results = searchTmdbRaw(keys, isTv, kind, "pt-BR", clean, "");
                    best = pickBestTmdbResult(results, clean, "", isTv);
                }

                // Tentativa 3: título simplificado (sem subtítulo longo)
                if (best == null) {
                    String simple = simplifyTitleForRetry(clean);
                    if (!simple.isEmpty() && !simple.equalsIgnoreCase(clean)) {
                        results = searchTmdbRaw(keys, isTv, kind, "pt-BR", simple, "");
                        best = pickBestTmdbResult(results, simple, "", isTv);
                    }
                }

                // Tentativa 4: busca em en-US (títulos não traduzidos)
                if (best == null) {
                    results = searchTmdbRaw(keys, isTv, kind, "en-US", clean, "");
                    best = pickBestTmdbResult(results, clean, year, isTv);
                }

                if (best != null) {
                    CatalogDb.TmdbEntry entry = entryFromJson(best, year, isTv);
                    MEM_CACHE.put(cacheKey, entry);
                    CatalogDb.get(ctx).saveTmdbCache(cacheKey, entry);
                    return entry;
                }

                // Tentativa 5: fallback OMDb caso exista chave configurada
                CatalogDb.TmdbEntry omdbFallback = queryOmdbBackupPoster(ctx, clean, year, isTv);
                if (omdbFallback != null && omdbFallback.poster != null && !omdbFallback.poster.isEmpty()) {
                    MEM_CACHE.put(cacheKey, omdbFallback);
                    CatalogDb.get(ctx).saveTmdbCache(cacheKey, omdbFallback);
                    return omdbFallback;
                }

                // Guarda miss apenas em RAM (não envenena SQLite se foi erro temporário)
                if (results != null) {
                    CatalogDb.TmdbEntry emptyEntry = new CatalogDb.TmdbEntry();
                    MEM_CACHE.put(cacheKey, emptyEntry);
                    return emptyEntry;
                }
                return null;
            } finally {
                IN_FLIGHT_LOCKS.remove(cacheKey, lock);
            }
        }
    }

    private static CatalogDb.TmdbEntry queryOmdbBackupPoster(Context ctx, String cleanTitle, String year, boolean isSeries) {
        List<String> omdbKeys = getOmdbKeys(ctx);
        if (omdbKeys.isEmpty()) return null;
        for (int i = 0; i < Math.min(omdbKeys.size(), 2); i++) {
            HttpURLConnection conn = null;
            try {
                String q = URLEncoder.encode(cleanTitle, "UTF-8");
                StringBuilder u = new StringBuilder("https://www.omdbapi.com/?apikey=").append(omdbKeys.get(i))
                        .append("&t=").append(q)
                        .append("&type=").append(isSeries ? "series" : "movie");
                if (year != null && !year.isEmpty()) u.append("&y=").append(year);
                conn = (HttpURLConnection) new URL(u.toString()).openConnection();
                conn.setConnectTimeout(4500);
                conn.setReadTimeout(5500);
                if (conn.getResponseCode() != 200) continue;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                if (!"True".equalsIgnoreCase(j.optString("Response", ""))) return null;
                String poster = j.optString("Poster", "");
                if (poster == null || !poster.startsWith("http")) return null;
                CatalogDb.TmdbEntry e = new CatalogDb.TmdbEntry();
                e.poster = poster;
                e.backdrop = "";
                String plot = j.optString("Plot", "");
                e.overview = (!plot.isEmpty() && !"N/A".equalsIgnoreCase(plot)) ? plot : "";
                e.year = extractYearHint(j.optString("Year", ""));
                String ir = j.optString("imdbRating", "");
                e.rating = (!ir.isEmpty() && !"N/A".equalsIgnoreCase(ir)) ? ir : "";
                return e;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    /**
     * Pré-aquecimento estratégico na entrada do app:
     * - Fase 1 (síncrona com teto maxWaitMs): aquece TODOS os banners do Hero (w1280) + capas visíveis
     *   da Home (w500) em paralelo direto na RAM + disco do ImageLoader, terminando antes se já estiver pronto.
     * - Fase 2 (background): aquece o restante das fileiras sem atrapalhar a navegação.
     */
    public static void prewarmHomeSync(final Context ctx,
                                       final List<CatalogDb.Item> heroItems,
                                       final List<CatalogDb.Item> priorityCards,
                                       final List<CatalogDb.Item> deferredCards,
                                       final long maxWaitMs) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        final ImageLoader loader = ImageLoader.get(app);

        List<CatalogDb.Item> batch = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        if (heroItems != null) {
            for (CatalogDb.Item it : heroItems) {
                if (it == null || it.type == 0) continue;
                String k = "H|" + it.type + "|" + (it.name != null ? it.name : "");
                if (seen.add(k)) batch.add(it);
            }
        }
        final int heroCount = batch.size();
        if (priorityCards != null) {
            for (CatalogDb.Item it : priorityCards) {
                if (it == null || it.type == 0) continue;
                String k = "P|" + it.type + "|" + (it.name != null ? it.name : "");
                if (seen.add(k)) {
                    batch.add(it);
                    if (batch.size() >= heroCount + 22) break;
                }
            }
        }

        if (!batch.isEmpty()) {
            final CountDownLatch latch = new CountDownLatch(batch.size());
            for (int i = 0; i < batch.size(); i++) {
                final CatalogDb.Item it = batch.get(i);
                final boolean isHero = (i < heroCount);
                ExecutorService pool = (it.type == 2) ? EXEC_SERIES : EXEC;
                pool.execute(() -> {
                    try {
                        CatalogDb.TmdbEntry entry = queryTmdbSync(app, it.type, it.name, it.grp);
                        if (isHero) {
                            String bg = null;
                            if (entry != null && entry.backdrop != null && !entry.backdrop.isEmpty()) bg = entry.backdrop;
                            else if (entry != null && entry.poster != null && !entry.poster.isEmpty()) bg = entry.poster;
                            else if (it.logo != null && it.logo.startsWith("http")) bg = it.logo;
                            if (bg != null) loader.prefetchHeroSync(bg);
                        }
                        String poster = (entry != null && entry.poster != null && !entry.poster.isEmpty())
                                ? entry.poster : it.logo;
                        if (poster != null && poster.startsWith("http")) {
                            loader.prefetchPosterSync(poster);
                        }
                    } catch (Exception ignored) {
                    } finally {
                        latch.countDown();
                    }
                });
            }
            try {
                latch.await(Math.max(1500L, maxWaitMs), TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {}
        }

        // Fase 2: pré-aquecimento silencioso do restante das fileiras em baixa prioridade
        if (deferredCards != null && !deferredCards.isEmpty()) {
            final List<CatalogDb.Item> rest = new ArrayList<>(deferredCards);
            PREWARM_EXEC.execute(() -> {
                Set<String> seenRest = new HashSet<>();
                for (CatalogDb.Item it : rest) {
                    if (it == null || it.type == 0) continue;
                    String k = it.type + "|" + (it.name != null ? it.name : "");
                    if (!seenRest.add(k)) continue;
                    try {
                        CatalogDb.TmdbEntry entry = queryTmdbSync(app, it.type, it.name, it.grp);
                        String poster = (entry != null && entry.poster != null && !entry.poster.isEmpty())
                                ? entry.poster : it.logo;
                        if (poster != null && poster.startsWith("http")) {
                            loader.prefetchPosterSync(poster);
                        }
                    } catch (Exception ignored) {}
                }
            });
        }
    }

    /**
     * Carrega a capa oficial HD (w500) do TMDb para Filmes e Séries (com fallback seguro apenas se o TMDb não tiver capa).
     * Usa WeakHashMap (REQ_TAGS) para nunca colidir com ImageView.setTag() do ImageLoader.
     */
    public static void loadCardPoster(final Context ctx, final int type, final String title,
                                      final String fallbackLogo, final ImageView iv, final View loadingView) {
        loadCardPoster(ctx, type, title, "", fallbackLogo, iv, loadingView);
    }

    public static void loadCardPoster(final Context ctx, final int type, final String title, final String groupHint,
                                      final String fallbackLogo, final ImageView iv, final View loadingView) {
        if (ctx == null || iv == null) return;
        final String reqId = type + "|" + (title != null ? title : "") + "|" + (fallbackLogo != null ? fallbackLogo : "");
        REQ_TAGS.put(iv, reqId);

        if (type == 0 || getKeys(ctx).isEmpty()) {
            ImageLoader.get(ctx).load(fallbackLogo, iv);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            return;
        }

        // 1. Fast-path síncrono em RAM (0ms — já pré-aquecido na entrada!)
        CatalogDb.TmdbEntry memFast = getCachedEntry(ctx, type, title, groupHint);
        if (memFast != null) {
            String chosenFast = (memFast.poster != null && !memFast.poster.isEmpty()) ? memFast.poster : fallbackLogo;
            ImageLoader.get(ctx).load(chosenFast, iv);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            return;
        }

        // Limpa imagem reciclada anterior sem exibir capa errada do provedor antes do TMDb responder
        iv.setImageDrawable(null);
        if (loadingView != null) loadingView.setVisibility(View.VISIBLE);

        final Context app = ctx.getApplicationContext();
        (type == 2 ? EXEC_SERIES : EXEC).execute(() -> {
            if (!reqId.equals(REQ_TAGS.get(iv))) return;
            CatalogDb.TmdbEntry entry = queryTmdbSync(app, type, title, groupHint);
            if (!reqId.equals(REQ_TAGS.get(iv))) return;
            final String chosen = (entry != null && entry.poster != null && !entry.poster.isEmpty())
                    ? entry.poster : fallbackLogo;
            MAIN.post(() -> {
                if (!reqId.equals(REQ_TAGS.get(iv))) return;
                ImageLoader.get(app).load(chosen, iv);
                if (loadingView != null) loadingView.setVisibility(View.GONE);
            });
        });
    }

    private static List<String> getOmdbKeys(Context ctx) {
        List<String> keys = new ArrayList<>();
        try {
            String raw = ApiClient.prefs(ctx).getString("omdb_keys", "");
            if (raw != null && raw.startsWith("[")) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String k = arr.optString(i, "").trim();
                    if (!k.isEmpty()) keys.add(k);
                }
            }
        } catch (Exception ignored) {}
        return keys;
    }

    private static void enrichWithOmdbSync(Context ctx, int type, String rawTitle, String groupHint, CatalogDb.TmdbEntry entry) {
        if (entry == null) return;
        if (entry.castText != null && !entry.castText.isEmpty() && entry.overview != null && !entry.overview.isEmpty()) return;
        List<String> omdbKeys = getOmdbKeys(ctx);
        if (omdbKeys.isEmpty()) return;
        String[] ty = cleanTitleAndYear(rawTitle);
        String hintYear = ty[1];
        String clean = ty[0], year = (entry.year != null && !entry.year.isEmpty()) ? entry.year : hintYear;
        if (clean.length() < 2) return;
        final String cacheKey = buildCacheKey(type, clean, hintYear);

        for (int i = 0; i < Math.min(omdbKeys.size(), 3); i++) {
            HttpURLConnection conn = null;
            try {
                String q = URLEncoder.encode(clean, "UTF-8");
                StringBuilder u = new StringBuilder("https://www.omdbapi.com/?apikey=").append(omdbKeys.get(i))
                        .append("&t=").append(q)
                        .append("&type=").append(type == 2 ? "series" : "movie");
                if (!year.isEmpty()) u.append("&y=").append(year);
                conn = (HttpURLConnection) new URL(u.toString()).openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(6000);
                if (conn.getResponseCode() != 200) continue;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                if (!"True".equalsIgnoreCase(j.optString("Response", ""))) return;
                if (!year.isEmpty()) {
                    String oy = extractYearHint(j.optString("Year", ""));
                    if (!oy.isEmpty()) {
                        try {
                            if (Math.abs(Integer.parseInt(year) - Integer.parseInt(oy)) > 2) return;
                        } catch (Exception ignored) {}
                    }
                }
                String actors = j.optString("Actors", "");
                if (!actors.isEmpty() && !"N/A".equalsIgnoreCase(actors)) entry.castText = actors;
                String runtime = j.optString("Runtime", "");
                if (!runtime.isEmpty() && !"N/A".equalsIgnoreCase(runtime)) entry.runtime = runtime;
                String plot = j.optString("Plot", "");
                if ((entry.overview == null || entry.overview.trim().isEmpty()) && !plot.isEmpty() && !"N/A".equalsIgnoreCase(plot)) {
                    entry.overview = plot;
                }
                if (entry.rating == null || entry.rating.isEmpty()) {
                    String ir = j.optString("imdbRating", "");
                    if (!ir.isEmpty() && !"N/A".equalsIgnoreCase(ir)) entry.rating = ir;
                }
                MEM_CACHE.put(cacheKey, entry);
                CatalogDb.get(ctx).saveTmdbCache(cacheKey, entry);
                return;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
    }

    public static void fetchDetails(final Context ctx, final int type, final String title, final DetailsCallback cb) {
        fetchDetails(ctx, type, title, "", cb);
    }

    public static void fetchDetails(final Context ctx, final int type, final String title, final String groupHint, final DetailsCallback cb) {
        if (cb == null) return;
        final Context app = ctx.getApplicationContext();
        (type == 2 ? EXEC_SERIES : EXEC).execute(() -> {
            CatalogDb.TmdbEntry entry = queryTmdbSync(app, type, title, groupHint);
            if (entry == null) entry = new CatalogDb.TmdbEntry();
            enrichWithOmdbSync(app, type, title, groupHint, entry);
            final CatalogDb.TmdbEntry fin = entry;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public static void fetchTrendingTitles(final Context ctx, final int type, final TrendingCallback cb) {
        if (cb == null) return;
        final Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            List<String> out = fetchTrendingTitlesSync(app, type);
            MAIN.post(() -> cb.onTitles(out));
        });
    }

    public static List<String> fetchTrendingTitlesSync(Context ctx, int type) {
        List<String> out = new ArrayList<>();
        List<String> keys = getKeys(ctx);
        if (keys.isEmpty()) return out;
        String kind = (type == 2) ? "tv" : "movie";
        String prefKey = "tmdb_trend_" + kind;
        String prefTs = "tmdb_trend_ts_" + kind;
        long now = System.currentTimeMillis();
        long savedTs = ApiClient.prefs(ctx).getLong(prefTs, 0);
        String savedJson = ApiClient.prefs(ctx).getString(prefKey, "");
        if (now - savedTs < 6L * 3600L * 1000L && savedJson != null && savedJson.startsWith("[")) {
            try {
                JSONArray a = new JSONArray(savedJson);
                for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
                if (!out.isEmpty()) return out;
            } catch (Exception ignored) {}
        }
        int maxAttempts = Math.min(keys.size(), 4);
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            String apiKey = nextApiKey(keys, type == 2);
            waitRateSlot(type == 2);
            HttpURLConnection conn = null;
            try {
                String u = "https://api.themoviedb.org/3/trending/" + kind + "/week?api_key=" + apiKey + "&language=pt-BR";
                conn = (HttpURLConnection) new URL(u).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(7500);
                int code = conn.getResponseCode();
                if (code == 429 || code == 401 || code == 403 || code >= 500) continue;
                if (code != 200) break;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONArray arr = new JSONObject(sb.toString()).optJSONArray("results");
                if (arr != null) {
                    JSONArray cacheArr = new JSONArray();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        String t = (type == 2) ? o.optString("name", "") : o.optString("title", "");
                        if (!t.isEmpty() && !out.contains(t)) {
                            out.add(t);
                            cacheArr.put(t);
                        }
                    }
                    if (!out.isEmpty()) {
                        ApiClient.prefs(ctx).edit().putString(prefKey, cacheArr.toString()).putLong(prefTs, now).apply();
                    }
                }
                break;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return out;
    }
}
