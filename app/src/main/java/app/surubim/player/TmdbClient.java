package app.surubim.player;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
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
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Motor TMDb Cinema v7 para SURUBIM Celular (espelhando a arquitetura robusta do TV Pro):
 * - Sempre resolve pôster oficial HD (w500) e banner HD (w1280) do TMDb para Filmes e Séries,
 *   eliminando capas repetidas/erradas do provedor.
 * - Rotação automática entre chaves do servidor + 3 chaves reservas com backoff exponencial e Retry-After em 429/5xx.
 * - Pools enxutos (3+2+2 com timeout de 30s) + deduplicação in-flight por título.
 * - Cache em RAM (1600 entradas, 0ms) + SQLite persistente (prefixo v7:) + pré-aquecimento na entrada.
 * - WeakHashMap de tags para nunca colidir com ImageView.setTag() do ImageLoader.
 */
public class TmdbClient {
    private static final String IMG_POSTER = "https://image.tmdb.org/t/p/w500";
    private static final String IMG_BACKDROP = "https://image.tmdb.org/t/p/w1280";
    private static final String CACHE_PREFIX = "v8:";
    private static final long MIN_INTERVAL_MS = 20L;
    private static final int MAX_HTTP_BYTES = 2 * 1024 * 1024;

    private static final Pattern YEAR_RE = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");
    private static final Pattern BRACKETS_RE = Pattern.compile("\\[[^\\]]*\\]|\\([^)]*\\)");
    private static final Pattern NOISE_RE = Pattern.compile("(?i)\\b(4k|8k|uhd|fhd|hd|sd|hdr|h265|h264|hevc|dublado|dub|legendado|leg|dual|audio|nacional|completo|cam|hdcam|webrip|bluray|cinema|lancamento|lançamento|qualidade|ts|telesync|pt-br|ptbr|br)\\b");
    private static final Pattern SE_RE = Pattern.compile("(?i)\\b(s\\d{1,2}e\\d{1,3}|t\\d{1,2}e\\d{1,3}|temporada\\s*\\d+)\\b.*$");
    private static final Pattern LEAD_JUNK = Pattern.compile("^[\\s•·∙●○▪▫.\\-|►▸»]+");

    private static ExecutorService newBoundedPool(int size, final String name, final int priority) {
        ThreadPoolExecutor exec = new ThreadPoolExecutor(
                size, size, 30L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, name);
                    t.setPriority(priority);
                    return t;
                });
        exec.allowCoreThreadTimeOut(true);
        return exec;
    }

    private static final ExecutorService EXEC_PRIORITY = newBoundedPool(4, "SurubimTmdbPrio", Thread.NORM_PRIORITY);
    private static final ExecutorService EXEC = newBoundedPool(5, "SurubimTmdbMov", Thread.NORM_PRIORITY - 1);
    private static final ExecutorService EXEC_SERIES = newBoundedPool(4, "SurubimTmdbSer", Thread.NORM_PRIORITY - 1);
    private static final ExecutorService PREWARM_EXEC = newBoundedPool(4, "SurubimTmdbWarm", Thread.MIN_PRIORITY + 1);

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object RATE_LOCK = new Object();
    private static final Object SERIES_RATE_LOCK = new Object();
    private static long lastRequestAt = 0L;
    private static long lastSeriesRequestAt = 0L;
    private static int keyIdx = 0;
    private static int seriesKeyIdx = 1;
    private static volatile long circuitOpenUntilMs = 0L;
    private static final AtomicInteger consecutive429 = new AtomicInteger(0);

    private static final LruCache<String, CatalogDb.TmdbEntry> MEM_CACHE = new LruCache<>(1600);
    private static final Map<ImageView, String> REQ_TAGS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ConcurrentHashMap<String, Object> IN_FLIGHT_LOCKS = new ConcurrentHashMap<>();

    private static final LruCache<String, String> LOGO_CACHE = new LruCache<>(400);
    private static final LruCache<String, HeroArt> HERO_ART_CACHE = new LruCache<>(400);

    public static final class HeroArt {
        public final String artworkUrl;
        public final String logoUrl;
        public final boolean isTextless;
        public HeroArt(String artworkUrl, String logoUrl, boolean isTextless) {
            this.artworkUrl = artworkUrl;
            this.logoUrl = logoUrl;
            this.isTextless = isTextless;
        }
    }

    public interface HeroArtCallback { void onHeroArt(HeroArt art); }

    public interface LogoCallback {
        void onLogo(String logoUrl);
    }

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

    public static void clearNegativeCaches() {
        cachedRawTmdbKeys = null;
        try {
            Map<String, CatalogDb.TmdbEntry> snap = MEM_CACHE.snapshot();
            for (Map.Entry<String, CatalogDb.TmdbEntry> e : snap.entrySet()) {
                CatalogDb.TmdbEntry v = e.getValue();
                if (v == null || ((v.poster == null || v.poster.isEmpty()) && (v.backdrop == null || v.backdrop.isEmpty()))) {
                    MEM_CACHE.remove(e.getKey());
                }
            }
        } catch (Throwable ignored) {}
        try {
            Map<String, HeroArt> hsnap = HERO_ART_CACHE.snapshot();
            for (Map.Entry<String, HeroArt> e : hsnap.entrySet()) {
                HeroArt a = e.getValue();
                if (a == null || ((a.artworkUrl == null || a.artworkUrl.isEmpty()) && (a.logoUrl == null || a.logoUrl.isEmpty()))) {
                    HERO_ART_CACHE.remove(e.getKey());
                }
            }
        } catch (Throwable ignored) {}
        try {
            Map<String, String> lsnap = LOGO_CACHE.snapshot();
            for (Map.Entry<String, String> e : lsnap.entrySet()) {
                if (e.getValue() == null || e.getValue().isEmpty()) {
                    LOGO_CACHE.remove(e.getKey());
                }
            }
        } catch (Throwable ignored) {}
    }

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
        if ("SurubimTmdbPrio".equals(Thread.currentThread().getName())) return;
        long circuitWait = circuitOpenUntilMs - System.currentTimeMillis();
        if (circuitWait > 0) {
            try {
                Thread.sleep(Math.min(circuitWait, 8000L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (isSeries) {
            synchronized (SERIES_RATE_LOCK) {
                long now = System.currentTimeMillis();
                long wait = (lastSeriesRequestAt + MIN_INTERVAL_MS) - now;
                if (wait > 0) {
                    try { Thread.sleep(wait); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
                lastSeriesRequestAt = System.currentTimeMillis();
            }
            return;
        }
        synchronized (RATE_LOCK) {
            long now = System.currentTimeMillis();
            long wait = (lastRequestAt + MIN_INTERVAL_MS) - now;
            if (wait > 0) {
                try { Thread.sleep(wait); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            lastRequestAt = System.currentTimeMillis();
        }
    }

    private static long parseRetryAfterMs(HttpURLConnection conn) {
        if (conn == null) return -1L;
        try {
            String ra = conn.getHeaderField("Retry-After");
            if (ra != null) {
                String trimmed = ra.trim();
                if (!trimmed.isEmpty() && trimmed.matches("\\d+")) {
                    long sec = Long.parseLong(trimmed);
                    if (sec > 0) return Math.min(30_000L, sec * 1000L);
                }
            }
        } catch (Exception ignored) {}
        return -1L;
    }

    private static void applyBackoff(int code, int attempt, HttpURLConnection conn) {
        if (code == 429) {
            int streak = consecutive429.incrementAndGet();
            long expMs = 2000L << Math.min(Math.max(0, streak - 1), 2); // 2s -> 4s -> 8s
            long retryAfterMs = parseRetryAfterMs(conn);
            long delayMs = retryAfterMs > 0 ? Math.max(retryAfterMs, expMs) : expMs;
            delayMs = Math.min(delayMs, 30_000L);
            long until = System.currentTimeMillis() + delayMs;
            if (until > circuitOpenUntilMs) circuitOpenUntilMs = until;
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        } else if (code >= 500) {
            long delayMs = Math.min(8000L, 1000L << Math.min(attempt, 3)); // 1s -> 2s -> 4s -> 8s
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static String readBoundedStream(InputStream in, int maxBytes) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n, total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("HTTP response exceeded " + maxBytes + " bytes");
            }
            baos.write(buf, 0, n);
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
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

    private static boolean isSpecialOrDocTitle(String normTitle) {
        if (normTitle == null || normTitle.isEmpty()) return false;
        return normTitle.contains("anniversary") || normTitle.contains("aniversario")
                || normTitle.contains("reunion") || normTitle.contains("reencontro")
                || normTitle.contains("making of") || normTitle.contains("behind the scenes")
                || normTitle.contains("bastidores") || normTitle.contains("especial")
                || normTitle.contains("special") || normTitle.contains("documentario")
                || normTitle.contains("documentary") || normTitle.contains("tributo")
                || normTitle.contains("tribute") || normTitle.contains("20th")
                || normTitle.contains("25th") || normTitle.contains("10th");
    }

    private static boolean hasDocumentaryGenre(JSONObject obj) {
        if (obj == null) return false;
        JSONArray g = obj.optJSONArray("genre_ids");
        if (g == null) return false;
        for (int i = 0; i < g.length(); i++) {
            if (g.optInt(i, -1) == 99) return true;
        }
        return false;
    }

    private static JSONObject pickBestTmdbResult(JSONArray results, String cleanQuery, String queryYear, boolean isTv) {
        if (results == null || results.length() == 0) return null;
        String qNorm = normTmdb(cleanQuery);
        if (qNorm.isEmpty()) return null;
        String[] qToks = qNorm.split(" ");
        boolean queryWantsSpecial = isSpecialOrDocTitle(qNorm);
        int qYearNum = 0;
        if (queryYear != null && queryYear.length() == 4) {
            try { qYearNum = Integer.parseInt(queryYear); } catch (Exception ignored) {}
        }

        JSONObject best = null;
        int bestScore = Integer.MIN_VALUE;
        int limit = Math.min(results.length(), 14);

        for (int i = 0; i < limit; i++) {
            JSONObject obj = results.optJSONObject(i);
            if (obj == null) continue;
            String mt = obj.optString("media_type", "");
            if (!mt.isEmpty()) {
                if (isTv && !"tv".equalsIgnoreCase(mt)) continue;
                if (!isTv && !"movie".equalsIgnoreCase(mt)) continue;
            }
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

            if (!queryWantsSpecial && (isSpecialOrDocTitle(t1) || isSpecialOrDocTitle(t2) || hasDocumentaryGenre(obj))) {
                score -= 180;
            }

            String dt = isTv ? obj.optString("first_air_date", "") : obj.optString("release_date", "");
            int rYear = 0;
            if (dt != null && dt.length() >= 4) {
                try { rYear = Integer.parseInt(dt.substring(0, 4)); } catch (Exception ignored) {}
            }
            if (qYearNum > 0 && rYear > 0) {
                int diff = Math.abs(rYear - qYearNum);
                if (diff == 0) score += 35;
                else if (diff == 1) score += 18;
                else if (diff <= 3) score += 5;
                else if (diff >= 6 && !exact) score -= 35;
            } else if (exact && rYear >= 2025) {
                score += 45;
            } else if (exact && rYear >= 2023) {
                score += 20;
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
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(5200);
                int code = conn.getResponseCode();
                if (code == 429 || code >= 500) {
                    applyBackoff(code, attempt, conn);
                    continue;
                }
                if (code == 401 || code == 403) {
                    continue;
                }
                if (code != 200) return null;
                consecutive429.set(0);
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = readBoundedStream(in, MAX_HTTP_BYTES);
                }
                JSONObject json = new JSONObject(body);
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

                // Nunca guarda entrada vazia em RAM/SQLite para permitir recuperação imediata após atualização de catálogo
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
                conn.setConnectTimeout(3500);
                conn.setReadTimeout(4500);
                if (conn.getResponseCode() != 200) continue;
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = readBoundedStream(in, MAX_HTTP_BYTES);
                }
                JSONObject j = new JSONObject(body);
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
                String k = it.type + "|" + (it.name != null ? it.name.trim().toLowerCase(Locale.ROOT) : "");
                if (seen.add(k)) batch.add(it);
            }
        }
        final int heroCount = batch.size();
        if (priorityCards != null) {
            for (CatalogDb.Item it : priorityCards) {
                if (it == null || it.type == 0) continue;
                String k = it.type + "|" + (it.name != null ? it.name.trim().toLowerCase(Locale.ROOT) : "");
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
                            HeroArt art = prewarmHeroArtSync(app, it.type, it.name);
                            if (art == null || !art.isTextless || art.artworkUrl == null) {
                                String fallbackHero = toHeroVerticalUrl(entry, it.logo);
                                if (fallbackHero != null && fallbackHero.startsWith("http")) {
                                    loader.prefetchHeroSync(fallbackHero);
                                }
                            }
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
            final Set<String> seenRest = new HashSet<>(seen);
            PREWARM_EXEC.execute(() -> {
                for (CatalogDb.Item it : rest) {
                    if (it == null || it.type == 0) continue;
                    String k = it.type + "|" + (it.name != null ? it.name.trim().toLowerCase(Locale.ROOT) : "");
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
        final WeakReference<ImageView> ivRef = new WeakReference<>(iv);
        final WeakReference<View> loadRef = loadingView != null ? new WeakReference<>(loadingView) : null;
        (type == 2 ? EXEC_SERIES : EXEC).execute(() -> {
            ImageView cur = ivRef.get();
            if (cur == null || !reqId.equals(REQ_TAGS.get(cur))) return;
            CatalogDb.TmdbEntry entry = queryTmdbSync(app, type, title, groupHint);
            cur = ivRef.get();
            if (cur == null || !reqId.equals(REQ_TAGS.get(cur))) return;
            final String chosen = (entry != null && entry.poster != null && !entry.poster.isEmpty())
                    ? entry.poster : fallbackLogo;
            MAIN.post(() -> {
                ImageView target = ivRef.get();
                if (target == null || !reqId.equals(REQ_TAGS.get(target))) return;
                ImageLoader.get(app).load(chosen, target);
                View lv = loadRef != null ? loadRef.get() : null;
                if (lv != null) lv.setVisibility(View.GONE);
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
        if (ctx == null || entry == null) return;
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
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = readBoundedStream(in, MAX_HTTP_BYTES);
                }
                JSONObject j = new JSONObject(body);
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
        if (ctx == null || cb == null) return;
        if (title != null && !title.trim().isEmpty()) {
            String[] ty = cleanTitleAndYear(title);
            String clean = ty[0];
            String year = ty[1];
            if (clean.length() >= 2) {
                String ck = CACHE_PREFIX + (type == 2 ? "tv:" : "movie:") + clean.toLowerCase(Locale.ROOT) + (year.isEmpty() ? "" : (":" + year));
                CatalogDb.TmdbEntry hit = MEM_CACHE.get(ck);
                if (hit != null && ((hit.poster != null && !hit.poster.isEmpty()) || (hit.backdrop != null && !hit.backdrop.isEmpty()))) {
                    if (Looper.myLooper() == Looper.getMainLooper()) {
                        cb.onResult(hit);
                    } else {
                        MAIN.post(() -> cb.onResult(hit));
                    }
                    return;
                }
            }
        }
        final Context app = ctx.getApplicationContext();
        EXEC_PRIORITY.execute(() -> {
            CatalogDb.TmdbEntry entry = queryTmdbSync(app, type, title, groupHint);
            if (entry == null) entry = new CatalogDb.TmdbEntry();
            boolean hasCore = (entry.poster != null && !entry.poster.isEmpty())
                    || (entry.backdrop != null && !entry.backdrop.isEmpty())
                    || (entry.overview != null && !entry.overview.isEmpty());
            if (!hasCore) {
                enrichWithOmdbSync(app, type, title, groupHint, entry);
            }
            final CatalogDb.TmdbEntry fin = entry;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public static void fetchTrendingTitles(final Context ctx, final int type, final TrendingCallback cb) {
        if (ctx == null || cb == null) return;
        final Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            List<String> out = fetchTrendingTitlesSync(app, type);
            MAIN.post(() -> cb.onTitles(out));
        });
    }

    public static List<String> fetchTrendingTitlesSync(Context ctx, int type) {
        List<String> out = new ArrayList<>();
        if (ctx == null) return out;
        List<String> keys = getKeys(ctx);
        if (keys.isEmpty()) return out;
        String kind = (type == 2) ? "tv" : "movie";
        String prefKey = "tmdb_trend_v2_" + kind;
        String prefTs = "tmdb_trend_v2_ts_" + kind;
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
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(5200);
                int code = conn.getResponseCode();
                if (code == 429 || code >= 500) {
                    applyBackoff(code, attempt, conn);
                    continue;
                }
                if (code == 401 || code == 403) continue;
                if (code != 200) break;
                consecutive429.set(0);
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = readBoundedStream(in, MAX_HTTP_BYTES);
                }
                JSONArray arr = new JSONObject(body).optJSONArray("results");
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

    /**
     * Busca a logo oficial transparente (PNG w500) do filme ou serie na API oficial do TMDb.
     * Prioriza idioma pt -> en -> sem idioma; cache em RAM (0ms em revisitas).
     */
    /**
     * Retorna a melhor imagem VERTICAL nativa (poster w780) para Hero Cards verticais.
     * Nunca corta backdrop horizontal 16:9 quando houver poster vertical disponivel.
     */
    public static String toHeroVerticalUrl(CatalogDb.TmdbEntry entry, String fallbackLogo) {
        if (entry != null && entry.poster != null && !entry.poster.isEmpty()) {
            return entry.poster.replace("/t/p/w500/", "/t/p/w780/").replace("/t/p/w342/", "/t/p/w780/");
        }
        if (entry != null && entry.backdrop != null && !entry.backdrop.isEmpty()) {
            return entry.backdrop;
        }
        return (fallbackLogo != null && fallbackLogo.startsWith("http")) ? fallbackLogo : null;
    }

    /**
     * Retorna a melhor imagem HORIZONTAL 16:9 (backdrop) para cards largos (ex: recomendados da busca).
     * Blindada contra reciclagem de RecyclerView (REQ_TAGS atualizado antes de retornar + WeakReference).
     */
    public static void loadCardBackdrop(final Context ctx, final int type, final String title,
                                        final String groupHint, final String fallbackLogo, final ImageView iv) {
        if (ctx == null || iv == null) return;
        final String tagKey = "bd:" + type + ":" + (title != null ? title : "");
        REQ_TAGS.put(iv, tagKey);
        CatalogDb.TmdbEntry cached = getCachedEntry(ctx, type, title, groupHint);
        if (cached != null) {
            String url = (cached.backdrop != null && !cached.backdrop.isEmpty()) ? cached.backdrop
                    : ((cached.poster != null && !cached.poster.isEmpty()) ? cached.poster : fallbackLogo);
            if (url != null && url.startsWith("http")) {
                ImageLoader.get(ctx).loadHero(url, iv);
                return;
            }
        }
        final WeakReference<ImageView> ivRef = new WeakReference<>(iv);
        final Context appCtx = ctx.getApplicationContext();
        fetchDetails(appCtx, type, title, groupHint, entry -> {
            ImageView target = ivRef.get();
            if (target == null || !tagKey.equals(REQ_TAGS.get(target))) return;
            String url = null;
            if (entry != null && entry.backdrop != null && !entry.backdrop.isEmpty()) url = entry.backdrop;
            else if (entry != null && entry.poster != null && !entry.poster.isEmpty()) url = entry.poster;
            else url = fallbackLogo;
            if (url != null && url.startsWith("http")) ImageLoader.get(appCtx).loadHero(url, target);
        });
    }

    /** Fast-path 0ms: retorna HeroArt (poster vertical sem texto + logo PNG) ja em RAM, se disponivel. */
    public static HeroArt getCachedHeroArt(int type, String rawTitle) {
        if (rawTitle == null || rawTitle.trim().isEmpty()) return null;
        String[] cleaned = cleanTitleAndYear(rawTitle);
        if (cleaned[0].isEmpty()) return null;
        String cacheKey = (type == 2 ? "tv:" : "mv:") + cleaned[0].toLowerCase(Locale.ROOT) + ":" + cleaned[1];
        return HERO_ART_CACHE.get(cacheKey);
    }

    /** Fast-path 0ms: retorna URL da logo transparente ja em RAM, se disponivel. */
    public static String getCachedLogoUrl(int type, String rawTitle) {
        HeroArt art = getCachedHeroArt(type, rawTitle);
        if (art != null && art.logoUrl != null && !art.logoUrl.isEmpty()) return art.logoUrl;
        if (rawTitle == null || rawTitle.trim().isEmpty()) return null;
        String[] cleaned = cleanTitleAndYear(rawTitle);
        if (cleaned[0].isEmpty()) return null;
        String cacheKey = (type == 2 ? "tv:" : "mv:") + cleaned[0].toLowerCase(Locale.ROOT) + ":" + cleaned[1];
        String cached = LOGO_CACHE.get(cacheKey);
        return (cached != null && !cached.isEmpty()) ? cached : null;
    }

    /** Pre-aquece sincrono o poster vertical SEM TEXTO (iso_639_1 == null) + logo PNG transparente na RAM. */
    public static HeroArt prewarmHeroArtSync(Context ctx, int type, String rawTitle) {
        if (ctx == null || rawTitle == null || rawTitle.trim().isEmpty()) return null;
        String[] cleaned = cleanTitleAndYear(rawTitle);
        if (cleaned[0].isEmpty()) return null;
        boolean isTv = (type == 2);
        String cacheKey = (isTv ? "tv:" : "mv:") + cleaned[0].toLowerCase(Locale.ROOT) + ":" + cleaned[1];
        HeroArt art = HERO_ART_CACHE.get(cacheKey);
        if (art == null) {
            art = fetchHeroArtSync(ctx.getApplicationContext(), isTv, cleaned[0], cleaned[1]);
            if (art != null && ((art.artworkUrl != null && !art.artworkUrl.isEmpty()) || (art.logoUrl != null && !art.logoUrl.isEmpty()))) {
                HERO_ART_CACHE.put(cacheKey, art);
                if (art.logoUrl != null && !art.logoUrl.isEmpty()) {
                    LOGO_CACHE.put(cacheKey, art.logoUrl);
                }
            }
        }
        ImageLoader loader = ImageLoader.get(ctx.getApplicationContext());
        if (art.isTextless && art.artworkUrl != null && !art.artworkUrl.isEmpty()) {
            loader.prefetchHeroSync(art.artworkUrl);
        }
        if (art.isTextless && art.logoUrl != null && !art.logoUrl.isEmpty()) {
            loader.prefetchLogoSync(art.logoUrl);
        }
        return art;
    }

    /** Compatibilidade: pre-aquece sincrono a arte limpa e logo na RAM. */
    public static void prewarmHeroLogoSync(Context ctx, int type, String rawTitle) {
        prewarmHeroArtSync(ctx, type, rawTitle);
    }

    /**
     * Pre-aquece em background os principais destaques (poster vertical SEM TEXTO w780 + logo PNG)
     * enquanto o usuario esta na tela de perfis, deixando a Home instantanea (0ms) ao entrar.
     */
    private static final java.util.concurrent.atomic.AtomicBoolean PICKER_PREWARM_RUNNING =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    public static void prewarmProfilePickerCatalogAsync(final Context ctx) {
        if (ctx == null || !PICKER_PREWARM_RUNNING.compareAndSet(false, true)) return;
        final Context app = ctx.getApplicationContext();
        PREWARM_EXEC.execute(() -> {
            try {
                CatalogDb db = CatalogDb.get(app);
                boolean kids = ProfileManager.isKidsMode(app);
                List<CatalogDb.Item> movies = db.queryPage(1, "Todos", 10, 0);
                List<CatalogDb.Item> series = db.queryPage(2, "Todos", 10, 0);
                if (kids) {
                    movies = KidsContentFilter.filterList(app, movies);
                    series = KidsContentFilter.filterList(app, series);
                }
                List<CatalogDb.Item> top = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    if (i < series.size()) top.add(series.get(i));
                    if (i < movies.size()) top.add(movies.get(i));
                }
                ImageLoader loader = ImageLoader.get(app);
                for (CatalogDb.Item it : top) {
                    if (it == null) continue;
                    CatalogDb.TmdbEntry entry = queryTmdbSync(app, it.type, it.name, it.grp);
                    HeroArt art = prewarmHeroArtSync(app, it.type, it.name);
                    if (entry != null && entry.backdrop != null && entry.backdrop.startsWith("http")) {
                        loader.prefetchHeroSync(entry.backdrop);
                    }
                    if (art == null || !art.isTextless || art.artworkUrl == null) {
                        String vUrl = toHeroVerticalUrl(entry, it.logo);
                        if (vUrl != null && vUrl.startsWith("http")) loader.prefetchHeroSync(vUrl);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                PICKER_PREWARM_RUNNING.set(false);
            }
        });
    }


    /**
     * Pre-aquece sincrono (backdrop 16:9 HD + logo PNG oficial + metadados TMDB) para os primeiros
     * itens do Top 10 Filmes e Top 10 Series ainda na entrada do app, garantindo abertura em 0ms.
     */
    public static void prewarmTop10Sync(final Context ctx,
                                        final List<CatalogDb.Item> top10Movies,
                                        final List<CatalogDb.Item> top10Series,
                                        final int countPerRail,
                                        final long maxWaitMs) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        final List<CatalogDb.Item> targets = new ArrayList<>();
        if (top10Movies != null) {
            for (int i = 0; i < Math.min(countPerRail, top10Movies.size()); i++) {
                if (top10Movies.get(i) != null) targets.add(top10Movies.get(i));
            }
        }
        if (top10Series != null) {
            for (int i = 0; i < Math.min(countPerRail, top10Series.size()); i++) {
                if (top10Series.get(i) != null) targets.add(top10Series.get(i));
            }
        }
        if (targets.isEmpty()) return;

        final CountDownLatch latch = new CountDownLatch(targets.size());
        final ImageLoader loader = ImageLoader.get(app);
        for (final CatalogDb.Item it : targets) {
            ExecutorService pool = (it.type == 2) ? EXEC_SERIES : EXEC;
            pool.execute(() -> {
                try {
                    CatalogDb.TmdbEntry entry = queryTmdbSync(app, it.type, it.name, it.grp);
                    if (entry != null && entry.backdrop != null && entry.backdrop.startsWith("http")) {
                        loader.prefetchHeroSync(entry.backdrop);
                    }
                    HeroArt art = prewarmHeroArtSync(app, it.type, it.name);
                    if (art != null && art.logoUrl != null && art.logoUrl.startsWith("http")) {
                        loader.prefetchLogoSync(art.logoUrl);
                    }
                } catch (Exception ignored) {
                } finally {
                    latch.countDown();
                }
            });
        }
        try {
            latch.await(Math.max(500L, maxWaitMs), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Pre-aquece em background (sem travar UI) os demais cards (#4..#10) do Top 10 Filmes e Series
     * para que deslizar o carrossel seja 100% instantaneo.
     */
    public static void prewarmTop10RemainingAsync(final Context ctx,
                                                  final List<CatalogDb.Item> top10Movies,
                                                  final List<CatalogDb.Item> top10Series,
                                                  final int startIdx) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        final List<CatalogDb.Item> rest = new ArrayList<>();
        if (top10Movies != null) {
            for (int i = startIdx; i < top10Movies.size(); i++) {
                if (top10Movies.get(i) != null) rest.add(top10Movies.get(i));
            }
        }
        if (top10Series != null) {
            for (int i = startIdx; i < top10Series.size(); i++) {
                if (top10Series.get(i) != null) rest.add(top10Series.get(i));
            }
        }
        if (rest.isEmpty()) return;

        PREWARM_EXEC.execute(() -> {
            ImageLoader loader = ImageLoader.get(app);
            for (CatalogDb.Item it : rest) {
                try {
                    CatalogDb.TmdbEntry entry = queryTmdbSync(app, it.type, it.name, it.grp);
                    if (entry != null && entry.backdrop != null && entry.backdrop.startsWith("http")) {
                        loader.prefetchHeroSync(entry.backdrop);
                    }
                    HeroArt art = prewarmHeroArtSync(app, it.type, it.name);
                    if (art != null && art.logoUrl != null && art.logoUrl.startsWith("http")) {
                        loader.prefetchLogoSync(art.logoUrl);
                    }
                } catch (Exception ignored) {
                }
            }
        });
    }

    /**
     * Busca arte limpa SEM TEXTO (poster vertical iso_639_1==null -> backdrop sem texto) + logo PNG oficial.
     * Evita 100% logos duplicadas em cima de cartazes que ja tem titulo impresso.
     */
    public static void fetchHeroArt(final Context ctx, final int type, final String rawTitle,
                                    final String groupHint, final HeroArtCallback cb) {
        if (ctx == null || cb == null || rawTitle == null || rawTitle.trim().isEmpty()) {
            if (cb != null) MAIN.post(() -> cb.onHeroArt(new HeroArt(null, null, false)));
            return;
        }
        final String[] cleaned = cleanTitleAndYear(rawTitle);
        final String query = cleaned[0];
        final String year = cleaned[1];
        if (query.isEmpty()) {
            MAIN.post(() -> cb.onHeroArt(new HeroArt(null, null, false)));
            return;
        }
        final boolean isTv = (type == 2);
        final String cacheKey = (isTv ? "tv:" : "mv:") + query.toLowerCase(Locale.ROOT) + ":" + year;
        final HeroArt cached = HERO_ART_CACHE.get(cacheKey);
        if (cached != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                cb.onHeroArt(cached);
            } else {
                MAIN.post(() -> cb.onHeroArt(cached));
            }
            return;
        }
        final Context appCtx = ctx.getApplicationContext();
        EXEC_PRIORITY.execute(() -> {
            HeroArt found = fetchHeroArtSync(appCtx, isTv, query, year);
            if (found != null && ((found.artworkUrl != null && !found.artworkUrl.isEmpty()) || (found.logoUrl != null && !found.logoUrl.isEmpty()))) {
                HERO_ART_CACHE.put(cacheKey, found);
                if (found.logoUrl != null && !found.logoUrl.isEmpty()) {
                    LOGO_CACHE.put(cacheKey, found.logoUrl);
                }
            }
            MAIN.post(() -> cb.onHeroArt(found));
        });
    }

    public static void fetchTitleLogo(final Context ctx, final int type, final String rawTitle,
                                      final String groupHint, final LogoCallback cb) {
        if (cb == null) return;
        fetchHeroArt(ctx, type, rawTitle, groupHint, art ->
                cb.onLogo(art != null && art.logoUrl != null && !art.logoUrl.isEmpty() ? art.logoUrl : null));
    }

    private static boolean isTextlessLang(JSONObject imgObj) {
        if (imgObj == null) return false;
        if (imgObj.isNull("iso_639_1")) return true;
        String lang = imgObj.optString("iso_639_1", "").trim();
        return lang.isEmpty() || "null".equalsIgnoreCase(lang) || "xx".equalsIgnoreCase(lang);
    }

    private static HeroArt fetchHeroArtSync(Context ctx, boolean isTv, String query, String year) {
        List<String> keys = getKeys(ctx);
        if (keys.isEmpty()) return new HeroArt(null, null, false);
        String endpoint = isTv ? "tv" : "movie";
        int tmdbId = -1;

        for (int attempt = 0; attempt < Math.min(3, keys.size()); attempt++) {
            waitRateSlot(isTv);
            String key = nextApiKey(keys, isTv);
            HttpURLConnection conn = null;
            try {
                String qEnc = URLEncoder.encode(query, "UTF-8");
                StringBuilder u = new StringBuilder("https://api.themoviedb.org/3/search/")
                        .append(endpoint).append("?api_key=").append(key)
                        .append("&language=pt-BR&include_adult=false&query=").append(qEnc);
                if (year != null && !year.isEmpty()) {
                    u.append(isTv ? "&first_air_date_year=" : "&year=").append(year);
                }
                conn = (HttpURLConnection) new URL(u.toString()).openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(7000);
                int code = conn.getResponseCode();
                if (code == 429 || code >= 500) { applyBackoff(code, attempt, conn); continue; }
                if (code == 401 || code == 403) continue;
                if (code != 200) break;
                consecutive429.set(0);
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = readBoundedStream(in, MAX_HTTP_BYTES);
                }
                JSONArray results = new JSONObject(body).optJSONArray("results");
                if (results != null && results.length() > 0) {
                    JSONObject best = pickBestTmdbResult(results, query, year, isTv);
                    if (best != null) tmdbId = best.optInt("id", -1);
                }
                if (tmdbId <= 0 && year != null && !year.isEmpty()) {
                    JSONArray rNoYr = searchTmdbRaw(keys, isTv, endpoint, "pt-BR", query, "");
                    JSONObject best2 = pickBestTmdbResult(rNoYr, query, "", isTv);
                    if (best2 != null) tmdbId = best2.optInt("id", -1);
                }
                if (tmdbId <= 0) {
                    JSONArray rEn = searchTmdbRaw(keys, isTv, endpoint, "en-US", query, "");
                    JSONObject best3 = pickBestTmdbResult(rEn, query, year, isTv);
                    if (best3 != null) tmdbId = best3.optInt("id", -1);
                }
                break;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        if (tmdbId <= 0) return new HeroArt(null, null, false);

        // Em UMA unica chamada /images: logo PNG + poster vertical SEM TEXTO + fallback backdrop SEM TEXTO
        for (int attempt = 0; attempt < Math.min(3, keys.size()); attempt++) {
            waitRateSlot(isTv);
            String key = nextApiKey(keys, isTv);
            HttpURLConnection conn = null;
            try {
                String urlStr = "https://api.themoviedb.org/3/" + endpoint + "/" + tmdbId
                        + "/images?api_key=" + key + "&include_image_language=null,pt,en";
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(7000);
                int code = conn.getResponseCode();
                if (code == 429 || code >= 500) { applyBackoff(code, attempt, conn); continue; }
                if (code == 401 || code == 403) continue;
                if (code != 200) break;
                consecutive429.set(0);
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = readBoundedStream(in, MAX_HTTP_BYTES);
                }
                JSONObject json = new JSONObject(body);

                String bestLogoPath = null;
                double bestLogoScore = -1.0;
                JSONArray logos = json.optJSONArray("logos");
                if (logos != null) {
                    for (int i = 0; i < logos.length(); i++) {
                        JSONObject lo = logos.optJSONObject(i);
                        if (lo == null) continue;
                        String fp = lo.optString("file_path", "");
                        if (fp.isEmpty() || fp.toLowerCase(Locale.ROOT).endsWith(".svg")) continue;
                        String lang = lo.isNull("iso_639_1") ? "" : lo.optString("iso_639_1", "");
                        double langBonus = "pt".equalsIgnoreCase(lang) ? 100.0
                                : ("en".equalsIgnoreCase(lang) ? 60.0 : 25.0);
                        double vote = lo.optDouble("vote_average", 0.0) * 3.0;
                        double aspect = lo.optDouble("aspect_ratio", 2.0);
                        double aspectBonus = (aspect >= 1.2 && aspect <= 5.5) ? 15.0 : 0.0;
                        double score = langBonus + vote + aspectBonus;
                        if (score > bestLogoScore) {
                            bestLogoScore = score;
                            bestLogoPath = fp;
                        }
                    }
                }

                String bestTextlessPoster = null;
                double bestPosterScore = -1.0;
                JSONArray posters = json.optJSONArray("posters");
                if (posters != null) {
                    for (int i = 0; i < posters.length(); i++) {
                        JSONObject po = posters.optJSONObject(i);
                        if (!isTextlessLang(po)) continue;
                        String fp = po.optString("file_path", "");
                        if (fp.isEmpty()) continue;
                        int w = po.optInt("width", 0);
                        double aspect = po.optDouble("aspect_ratio", 0.667);
                        if (aspect < 0.50 || aspect > 0.85) continue;
                        double score = po.optDouble("vote_average", 0.0) * 5.0
                                + Math.min(po.optInt("vote_count", 0), 50) * 0.25
                                + (w >= 1000 ? 12.0 : (w >= 500 ? 6.0 : 0.0));
                        if (score > bestPosterScore) {
                            bestPosterScore = score;
                            bestTextlessPoster = fp;
                        }
                    }
                }

                String bestTextlessBackdrop = null;
                if (bestTextlessPoster == null) {
                    double bestBdScore = -1.0;
                    JSONArray backdrops = json.optJSONArray("backdrops");
                    if (backdrops != null) {
                        for (int i = 0; i < backdrops.length(); i++) {
                            JSONObject bd = backdrops.optJSONObject(i);
                            if (!isTextlessLang(bd)) continue;
                            String fp = bd.optString("file_path", "");
                            if (fp.isEmpty()) continue;
                            int w = bd.optInt("width", 0);
                            double score = bd.optDouble("vote_average", 0.0) * 5.0
                                    + Math.min(bd.optInt("vote_count", 0), 50) * 0.25
                                    + (w >= 1280 ? 10.0 : 0.0);
                            if (score > bestBdScore) {
                                bestBdScore = score;
                                bestTextlessBackdrop = fp;
                            }
                        }
                    }
                }

                String artUrl = null;
                boolean textless = false;
                if (bestTextlessPoster != null) {
                    artUrl = "https://image.tmdb.org/t/p/w780" + bestTextlessPoster;
                    textless = true;
                } else if (bestTextlessBackdrop != null) {
                    artUrl = IMG_BACKDROP + bestTextlessBackdrop;
                    textless = true;
                }
                String logoUrl = bestLogoPath != null ? (IMG_POSTER + bestLogoPath) : null;
                return new HeroArt(artUrl, logoUrl, textless);
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return new HeroArt(null, null, false);
    }

    // =========================================================================
    // MOTOR DE DETALHES RICOS & EPISODIOS TMDB (DADOS REAIS PARA TELA CINEMA)
    // =========================================================================
    private static final LruCache<String, RichDetails> RICH_CACHE = new LruCache<>(200);
    private static final LruCache<String, Map<Integer, EpisodeMeta>> SEASON_CACHE = new LruCache<>(120);
    private static final LruCache<String, Integer> TMDB_ID_CACHE = new LruCache<>(400);

    public static final class RichDetails {
        public final int tmdbId;
        public final String title;
        public final String overview;
        public final String year;
        public final String rating;
        public final String posterUrl;
        public final String backdropUrl;
        public final String certification;
        public final String certificationDesc;
        public final String certificationNote;
        public final int runtimeMin;
        public final int runtimeMinutes;
        public final String runtimeFormatted;
        public final int numberOfSeasons;
        public final List<String> genres;
        public final List<String> cast;
        public final List<String> directors;
        public final List<String> writers;
        public final List<String> producers;
        public final List<String> spokenLanguages;
        public final String directorOrCreator;
        public final String trailerYoutubeKey;
        public final String trailerKey;

        public RichDetails(int tmdbId, String title, String overview, String year, String rating,
                           String posterUrl, String backdropUrl, String certification, String certificationDesc,
                           String certificationNote, int runtimeMin, int numberOfSeasons,
                           List<String> genres, List<String> cast, List<String> directors,
                           List<String> writers, List<String> producers, List<String> spokenLanguages,
                           String directorOrCreator, String trailerYoutubeKey) {
            this.tmdbId = tmdbId;
            this.title = title != null ? title : "";
            this.overview = overview != null ? overview : "";
            this.year = year != null ? year : "";
            this.rating = rating != null ? rating : "";
            this.posterUrl = posterUrl != null ? posterUrl : "";
            this.backdropUrl = backdropUrl != null ? backdropUrl : "";
            this.certification = certification != null ? certification : "";
            this.certificationDesc = certificationDesc != null ? certificationDesc : "";
            this.certificationNote = certificationNote != null ? certificationNote : "";
            this.runtimeMin = runtimeMin;
            this.runtimeMinutes = runtimeMin;
            this.runtimeFormatted = formatRuntimePtBr(runtimeMin);
            this.numberOfSeasons = numberOfSeasons;
            this.genres = genres != null ? genres : Collections.emptyList();
            this.cast = cast != null ? cast : Collections.emptyList();
            this.directors = directors != null ? directors : Collections.emptyList();
            this.writers = writers != null ? writers : Collections.emptyList();
            this.producers = producers != null ? producers : Collections.emptyList();
            this.spokenLanguages = spokenLanguages != null ? spokenLanguages : Collections.emptyList();
            this.directorOrCreator = directorOrCreator != null ? directorOrCreator : "";
            this.trailerYoutubeKey = trailerYoutubeKey != null ? trailerYoutubeKey : "";
            this.trailerKey = this.trailerYoutubeKey;
        }
    }

    public static final class EpisodeMeta {
        public final int episodeNumber;
        public final String name;
        public final String overview;
        public final int runtimeMin;
        public final String stillUrl;
        public final String airYear;

        public EpisodeMeta(int episodeNumber, String name, String overview,
                           int runtimeMin, String stillUrl, String airYear) {
            this.episodeNumber = episodeNumber;
            this.name = name != null ? name : "";
            this.overview = overview != null ? overview : "";
            this.runtimeMin = runtimeMin;
            this.stillUrl = stillUrl != null ? stillUrl : "";
            this.airYear = airYear != null ? airYear : "";
        }
    }

    public interface RichDetailsCallback {
        void onRichDetails(RichDetails details);
    }

    public interface SeasonEpisodesCallback {
        void onSeasonEpisodes(Map<Integer, EpisodeMeta> episodes);
    }

    public static void cancelRequest(ImageView iv) {
        if (iv != null) {
            REQ_TAGS.remove(iv);
            iv.animate().cancel();
        }
    }

    public static RichDetails getCachedRichDetails(int type, String rawTitle) {
        if (rawTitle == null || rawTitle.trim().isEmpty()) return null;
        String[] cleaned = cleanTitleAndYear(rawTitle);
        if (cleaned[0].isEmpty()) return null;
        String key = (type == 2 ? "tv:" : "mv:") + cleaned[0].toLowerCase(Locale.ROOT) + ":" + cleaned[1];
        return RICH_CACHE.get(key);
    }

    public static Map<Integer, EpisodeMeta> getCachedSeasonEpisodes(int tmdbId, int seasonNumber) {
        if (tmdbId <= 0 || seasonNumber <= 0) return null;
        return SEASON_CACHE.get(tmdbId + ":s" + seasonNumber);
    }

    public static void fetchRichDetails(final Context ctx, final int type, final String rawTitle,
                                        final String groupHint, final RichDetailsCallback cb) {
        fetchRichDetails(ctx, type, rawTitle, cb);
    }

    public static void fetchRichDetails(final Context ctx, final int type, final String rawTitle,
                                        final RichDetailsCallback cb) {
        if (ctx == null || cb == null || rawTitle == null || rawTitle.trim().isEmpty()) {
            if (cb != null) MAIN.post(() -> cb.onRichDetails(null));
            return;
        }
        final String[] cleaned = cleanTitleAndYear(rawTitle);
        final String query = cleaned[0];
        final String year = cleaned[1];
        if (query.isEmpty()) {
            MAIN.post(() -> cb.onRichDetails(null));
            return;
        }
        final boolean isTv = (type == 2);
        final String cacheKey = (isTv ? "tv:" : "mv:") + query.toLowerCase(Locale.ROOT) + ":" + year;
        final RichDetails cached = RICH_CACHE.get(cacheKey);
        if (cached != null) {
            MAIN.post(() -> cb.onRichDetails(cached));
            return;
        }
        final Context appCtx = ctx.getApplicationContext();
        EXEC_PRIORITY.execute(() -> {
            RichDetails res = fetchRichDetailsSync(appCtx, isTv, query, year, cacheKey);
            if (res != null) {
                RICH_CACHE.put(cacheKey, res);
                if (res.tmdbId > 0) TMDB_ID_CACHE.put(cacheKey, res.tmdbId);
            }
            MAIN.post(() -> cb.onRichDetails(res));
        });
    }

    public static void fetchSeasonEpisodes(final Context ctx, final int tmdbIdHint, final String rawTitle,
                                           final int seasonNumber, final SeasonEpisodesCallback cb) {
        if (ctx == null || cb == null || seasonNumber <= 0) {
            if (cb != null) MAIN.post(() -> cb.onSeasonEpisodes(Collections.emptyMap()));
            return;
        }
        if (tmdbIdHint > 0) {
            Map<Integer, EpisodeMeta> cached = SEASON_CACHE.get(tmdbIdHint + ":s" + seasonNumber);
            if (cached != null) {
                MAIN.post(() -> cb.onSeasonEpisodes(cached));
                return;
            }
        }
        final Context appCtx = ctx.getApplicationContext();
        EXEC_PRIORITY.execute(() -> {
            int tmdbId = tmdbIdHint;
            if (tmdbId <= 0 && rawTitle != null && !rawTitle.trim().isEmpty()) {
                String[] cleaned = cleanTitleAndYear(rawTitle);
                if (!cleaned[0].isEmpty()) {
                    String cacheKey = "tv:" + cleaned[0].toLowerCase(Locale.ROOT) + ":" + cleaned[1];
                    Integer idCached = TMDB_ID_CACHE.get(cacheKey);
                    if (idCached != null && idCached > 0) {
                        tmdbId = idCached;
                    } else {
                        tmdbId = resolveTmdbIdSync(appCtx, true, cleaned[0], cleaned[1]);
                        if (tmdbId > 0) TMDB_ID_CACHE.put(cacheKey, tmdbId);
                    }
                }
            }
            if (tmdbId <= 0) {
                MAIN.post(() -> cb.onSeasonEpisodes(Collections.emptyMap()));
                return;
            }
            String sKey = tmdbId + ":s" + seasonNumber;
            Map<Integer, EpisodeMeta> cached = SEASON_CACHE.get(sKey);
            if (cached != null) {
                MAIN.post(() -> cb.onSeasonEpisodes(cached));
                return;
            }
            Map<Integer, EpisodeMeta> loaded = fetchSeasonEpisodesSync(appCtx, tmdbId, seasonNumber);
            if (loaded != null && !loaded.isEmpty()) {
                SEASON_CACHE.put(sKey, loaded);
            }
            final Map<Integer, EpisodeMeta> out = loaded != null ? loaded : Collections.emptyMap();
            MAIN.post(() -> cb.onSeasonEpisodes(out));
        });
    }

    private static int resolveTmdbIdSync(Context ctx, boolean isTv, String query, String year) {
        List<String> keys = getKeys(ctx);
        if (keys.isEmpty()) return -1;
        String endpoint = isTv ? "tv" : "movie";
        for (int attempt = 0; attempt < Math.min(3, keys.size()); attempt++) {
            waitRateSlot(isTv);
            String key = nextApiKey(keys, isTv);
            HttpURLConnection conn = null;
            try {
                String qEnc = URLEncoder.encode(query, "UTF-8");
                StringBuilder u = new StringBuilder("https://api.themoviedb.org/3/search/")
                        .append(endpoint).append("?api_key=").append(key)
                        .append("&language=pt-BR&include_adult=false&query=").append(qEnc);
                if (year != null && !year.isEmpty()) {
                    u.append(isTv ? "&first_air_date_year=" : "&year=").append(year);
                }
                conn = (HttpURLConnection) new URL(u.toString()).openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(7000);
                int code = conn.getResponseCode();
                if (code == 429 || code >= 500) { applyBackoff(code, attempt, conn); continue; }
                if (code == 401 || code == 403) continue;
                if (code != 200) break;
                consecutive429.set(0);
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = readBoundedStream(in, MAX_HTTP_BYTES);
                }
                JSONArray results = new JSONObject(body).optJSONArray("results");
                if (results != null && results.length() > 0) {
                    JSONObject best = pickBestTmdbResult(results, query, year, isTv);
                    if (best != null) return best.optInt("id", -1);
                }
                break;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return -1;
    }

    private static String normalizeCert(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if (s.isEmpty()) return "";
        if ("AL".equals(s) || "LIVRE".equals(s) || "G".equals(s) || "TV-G".equals(s) || "TV-Y".equals(s)) return "L";
        if ("PG".equals(s) || "TV-PG".equals(s) || "TV-Y7".equals(s)) return "10";
        if ("PG-13".equals(s)) return "12";
        if ("TV-14".equals(s)) return "14";
        if ("R".equals(s)) return "16";
        if ("NC-17".equals(s) || "TV-MA".equals(s)) return "18";
        if (s.equals("L") || s.equals("10") || s.equals("12") || s.equals("14") || s.equals("16") || s.equals("18")) return s;
        return s.length() <= 5 ? s : "";
    }

    private static String defaultCertDescription(String cert) {
        if (cert == null) return "";
        switch (cert) {
            case "L": return "Livre para todos os públicos";
            case "10": return "Não recomendado para menores de 10 anos";
            case "12": return "Não recomendado para menores de 12 anos";
            case "14": return "Não recomendado para menores de 14 anos";
            case "16": return "Não recomendado para menores de 16 anos";
            case "18": return "Não recomendado para menores de 18 anos";
            default: return "";
        }
    }

    private static RichDetails fetchRichDetailsSync(Context ctx, boolean isTv, String query, String year, String cacheKey) {
        Integer idCached = TMDB_ID_CACHE.get(cacheKey);
        int tmdbId = (idCached != null && idCached > 0) ? idCached : resolveTmdbIdSync(ctx, isTv, query, year);
        if (tmdbId <= 0) return null;
        TMDB_ID_CACHE.put(cacheKey, tmdbId);

        List<String> keys = getKeys(ctx);
        if (keys.isEmpty()) return null;
        String endpoint = isTv ? "tv" : "movie";
        String append = isTv ? "videos,content_ratings,credits" : "videos,release_dates,credits";

        for (int attempt = 0; attempt < Math.min(3, keys.size()); attempt++) {
            waitRateSlot(isTv);
            String key = nextApiKey(keys, isTv);
            HttpURLConnection conn = null;
            try {
                String urlStr = "https://api.themoviedb.org/3/" + endpoint + "/" + tmdbId
                        + "?api_key=" + key + "&language=pt-BR&append_to_response=" + append
                        + "&include_video_language=pt,en,null";
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(8000);
                int code = conn.getResponseCode();
                if (code == 429 || code >= 500) { applyBackoff(code, attempt, conn); continue; }
                if (code == 401 || code == 403) continue;
                if (code != 200) break;
                consecutive429.set(0);
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = readBoundedStream(in, MAX_HTTP_BYTES);
                }
                JSONObject json = new JSONObject(body);
                String title = json.optString(isTv ? "name" : "title", "");
                String overview = json.optString("overview", "").trim();
                String dateStr = json.optString(isTv ? "first_air_date" : "release_date", "");
                String outYear = dateStr.length() >= 4 ? dateStr.substring(0, 4) : "";
                double voteAvg = json.optDouble("vote_average", 0.0);
                String rating = voteAvg > 0.1 ? String.format(Locale.US, "%.1f", voteAvg) : "";
                String ppPath = json.optString("poster_path", "");
                String posterUrl = (!ppPath.isEmpty() && !"null".equals(ppPath)) ? (IMG_POSTER + ppPath) : "";
                String bdPath = json.optString("backdrop_path", "");
                String backdropUrl = (!bdPath.isEmpty() && !"null".equals(bdPath)) ? (IMG_BACKDROP + bdPath) : "";

                List<String> genres = new ArrayList<>();
                JSONArray gArr = json.optJSONArray("genres");
                if (gArr != null) {
                    for (int i = 0; i < gArr.length() && genres.size() < 4; i++) {
                        JSONObject go = gArr.optJSONObject(i);
                        if (go != null) {
                            String gn = go.optString("name", "").trim();
                            if (!gn.isEmpty()) genres.add(gn);
                        }
                    }
                }

                int runtimeMin = 0;
                int numSeasons = 0;
                if (isTv) {
                    numSeasons = json.optInt("number_of_seasons", 0);
                    JSONArray epRun = json.optJSONArray("episode_run_time");
                    if (epRun != null && epRun.length() > 0) runtimeMin = epRun.optInt(0, 0);
                } else {
                    runtimeMin = json.optInt("runtime", 0);
                }

                String cert = "";
                String certNote = "";
                if (isTv) {
                    JSONObject cr = json.optJSONObject("content_ratings");
                    JSONArray res = cr != null ? cr.optJSONArray("results") : null;
                    String brCert = "", usCert = "";
                    if (res != null) {
                        for (int i = 0; i < res.length(); i++) {
                            JSONObject ro = res.optJSONObject(i);
                            if (ro == null) continue;
                            String iso = ro.optString("iso_3166_1", "");
                            String rVal = ro.optString("rating", "").trim();
                            if ("BR".equalsIgnoreCase(iso) && !rVal.isEmpty()) brCert = rVal;
                            else if ("US".equalsIgnoreCase(iso) && !rVal.isEmpty()) usCert = rVal;
                        }
                    }
                    cert = normalizeCert(!brCert.isEmpty() ? brCert : usCert);
                } else {
                    JSONObject rd = json.optJSONObject("release_dates");
                    JSONArray res = rd != null ? rd.optJSONArray("results") : null;
                    String brCert = "", usCert = "";
                    if (res != null) {
                        for (int i = 0; i < res.length(); i++) {
                            JSONObject ro = res.optJSONObject(i);
                            if (ro == null) continue;
                            String iso = ro.optString("iso_3166_1", "");
                            if (!"BR".equalsIgnoreCase(iso) && !"US".equalsIgnoreCase(iso)) continue;
                            JSONArray rels = ro.optJSONArray("release_dates");
                            if (rels == null) continue;
                            for (int j = 0; j < rels.length(); j++) {
                                JSONObject item = rels.optJSONObject(j);
                                if (item == null) continue;
                                String cVal = item.optString("certification", "").trim();
                                if (!cVal.isEmpty()) {
                                    if ("BR".equalsIgnoreCase(iso) && brCert.isEmpty()) {
                                        brCert = cVal;
                                        certNote = item.optString("note", "").trim();
                                    }
                                    else if ("US".equalsIgnoreCase(iso) && usCert.isEmpty()) usCert = cVal;
                                }
                            }
                        }
                    }
                    cert = normalizeCert(!brCert.isEmpty() ? brCert : usCert);
                }
                String certDesc = defaultCertDescription(cert);

                List<String> cast = new ArrayList<>();
                List<String> directors = new ArrayList<>();
                List<String> writers = new ArrayList<>();
                List<String> producers = new ArrayList<>();
                List<String> spokenLanguages = new ArrayList<>();
                JSONArray spArr = json.optJSONArray("spoken_languages");
                if (spArr != null) {
                    for (int i = 0; i < spArr.length(); i++) {
                        JSONObject sp = spArr.optJSONObject(i);
                        if (sp == null) continue;
                        String isoLang = sp.optString("iso_639_1", "").trim().toLowerCase(Locale.ROOT);
                        String langName = mapLangPtBr(isoLang, sp.optString("name", "").trim());
                        if (!langName.isEmpty() && !spokenLanguages.contains(langName)) spokenLanguages.add(langName);
                    }
                }
                StringBuilder dirSb = new StringBuilder();
                if (isTv) {
                    JSONArray creators = json.optJSONArray("created_by");
                    if (creators != null) {
                        for (int i = 0; i < creators.length() && i < 3; i++) {
                            JSONObject co = creators.optJSONObject(i);
                            if (co != null) {
                                String cn = co.optString("name", "").trim();
                                if (!cn.isEmpty()) {
                                    if (dirSb.length() > 0) dirSb.append(", ");
                                    dirSb.append(cn);
                                    if (!directors.contains(cn)) directors.add(cn);
                                }
                            }
                        }
                    }
                }
                JSONObject credits = json.optJSONObject("credits");
                if (credits != null) {
                    JSONArray castArr = credits.optJSONArray("cast");
                    if (castArr != null) {
                        for (int i = 0; i < castArr.length() && cast.size() < 10; i++) {
                            JSONObject po = castArr.optJSONObject(i);
                            if (po != null) {
                                String pn = po.optString("name", "").trim();
                                if (!pn.isEmpty() && !cast.contains(pn)) cast.add(pn);
                            }
                        }
                    }
                    JSONArray crewArr = credits.optJSONArray("crew");
                    if (crewArr != null) {
                        for (int i = 0; i < crewArr.length(); i++) {
                            JSONObject co = crewArr.optJSONObject(i);
                            if (co == null) continue;
                            String nm = co.optString("name", "").trim();
                            if (nm.isEmpty()) continue;
                            String job = co.optString("job", "").trim();
                            String dept = co.optString("department", "").trim();
                            if ("Director".equalsIgnoreCase(job)) {
                                if (directors.size() < 4 && !directors.contains(nm)) {
                                    directors.add(nm);
                                    if (!isTv) {
                                        if (dirSb.length() > 0) dirSb.append(", ");
                                        dirSb.append(nm);
                                    }
                                }
                            } else if ("Screenplay".equalsIgnoreCase(job) || "Writer".equalsIgnoreCase(job)
                                    || "Story".equalsIgnoreCase(job) || "Writing".equalsIgnoreCase(dept)) {
                                if (writers.size() < 6 && !writers.contains(nm)) writers.add(nm);
                            } else if ("Producer".equalsIgnoreCase(job) || "Executive Producer".equalsIgnoreCase(job)) {
                                if (producers.size() < 6 && !producers.contains(nm)) producers.add(nm);
                            }
                        }
                    }
                }

                String bestTrailerKey = "";
                int bestTrailerScore = -1;
                JSONObject vids = json.optJSONObject("videos");
                JSONArray vArr = vids != null ? vids.optJSONArray("results") : null;
                if (vArr != null) {
                    for (int i = 0; i < vArr.length(); i++) {
                        JSONObject vo = vArr.optJSONObject(i);
                        if (vo == null) continue;
                        if (!"YouTube".equalsIgnoreCase(vo.optString("site", ""))) continue;
                        String vKey = vo.optString("key", "").trim();
                        if (vKey.isEmpty()) continue;
                        String vType = vo.optString("type", "");
                        String vLang = vo.optString("iso_639_1", "");
                        boolean official = vo.optBoolean("official", false);
                        int score = 0;
                        if ("Trailer".equalsIgnoreCase(vType)) score += 100;
                        else if ("Teaser".equalsIgnoreCase(vType)) score += 50;
                        else score += 10;
                        if ("pt".equalsIgnoreCase(vLang)) score += 40;
                        else if ("en".equalsIgnoreCase(vLang)) score += 20;
                        if (official) score += 15;
                        if (score > bestTrailerScore) {
                            bestTrailerScore = score;
                            bestTrailerKey = vKey;
                        }
                    }
                }

                return new RichDetails(tmdbId, title, overview, outYear, rating, posterUrl, backdropUrl,
                        cert, certDesc, certNote, runtimeMin, numSeasons, genres, cast, directors,
                        writers, producers, spokenLanguages, dirSb.toString(), bestTrailerKey);
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private static Map<Integer, EpisodeMeta> fetchSeasonEpisodesSync(Context ctx, int tmdbId, int seasonNumber) {
        List<String> keys = getKeys(ctx);
        if (keys.isEmpty()) return Collections.emptyMap();
        for (int attempt = 0; attempt < Math.min(3, keys.size()); attempt++) {
            waitRateSlot(true);
            String key = nextApiKey(keys, true);
            HttpURLConnection conn = null;
            try {
                String urlStr = "https://api.themoviedb.org/3/tv/" + tmdbId + "/season/" + seasonNumber
                        + "?api_key=" + key + "&language=pt-BR";
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(8000);
                int code = conn.getResponseCode();
                if (code == 429 || code >= 500) { applyBackoff(code, attempt, conn); continue; }
                if (code == 401 || code == 403) continue;
                if (code != 200) break;
                consecutive429.set(0);
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = readBoundedStream(in, MAX_HTTP_BYTES);
                }
                JSONArray eps = new JSONObject(body).optJSONArray("episodes");
                Map<Integer, EpisodeMeta> out = new java.util.HashMap<>();
                if (eps != null) {
                    for (int i = 0; i < eps.length(); i++) {
                        JSONObject eo = eps.optJSONObject(i);
                        if (eo == null) continue;
                        int epNum = eo.optInt("episode_number", 0);
                        if (epNum <= 0) continue;
                        String epName = eo.optString("name", "").trim();
                        String epOv = eo.optString("overview", "").trim();
                        int epRun = eo.optInt("runtime", 0);
                        String still = eo.optString("still_path", "");
                        String stillUrl = (!still.isEmpty() && !"null".equals(still))
                                ? ("https://image.tmdb.org/t/p/w500" + still) : "";
                        String airDate = eo.optString("air_date", "");
                        String airYear = airDate.length() >= 4 ? airDate.substring(0, 4) : "";
                        out.put(epNum, new EpisodeMeta(epNum, epName, epOv, epRun, stillUrl, airYear));
                    }
                }
                return out;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return Collections.emptyMap();
    }


    private static String formatRuntimePtBr(int mins) {
        if (mins <= 0) return "";
        int h = mins / 60;
        int m = mins % 60;
        if (h > 0 && m > 0) return h + " h " + m + " min";
        if (h > 0) return h + " h";
        return m + " min";
    }

    private static String mapLangPtBr(String iso, String fallback) {
        if ("pt".equals(iso)) return "Português";
        if ("en".equals(iso)) return "Inglês";
        if ("es".equals(iso)) return "Espanhol";
        if ("fr".equals(iso)) return "Francês";
        if ("it".equals(iso)) return "Italiano";
        if ("de".equals(iso)) return "Alemão";
        if ("ja".equals(iso)) return "Japonês";
        if ("ko".equals(iso)) return "Coreano";
        if ("zh".equals(iso)) return "Mandarim";
        return fallback != null ? fallback : "";
    }
}
