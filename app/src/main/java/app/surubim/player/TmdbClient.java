package app.surubim.player;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cliente TMDb leve e estratégico para TV:
 * - Usa chaves entregues no login (com rotação automática em caso de 429).
 * - Rate-limit estrito (~9 req/s, bem abaixo do limite de 50 req/s do TMDb).
 * - Cache persistente em SQLite (tmdb_cache): cada título é buscado só 1 vez.
 * - Cancela requisições de cards reciclados durante rolagem rápida.
 */
public class TmdbClient {
    private static final String IMG_POSTER = "https://image.tmdb.org/t/p/w500";
    private static final String IMG_BACKDROP = "https://image.tmdb.org/t/p/w1280";
    private static final long MIN_INTERVAL_MS = 110L; // max ~9 req/s (limite TMDb = 50 req/s)

    private static final Pattern YEAR_RE = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");
    private static final Pattern BRACKETS_RE = Pattern.compile("\\[[^\\]]*\\]|\\([^)]*\\)");
    private static final Pattern NOISE_RE = Pattern.compile("(?i)\\b(4k|8k|uhd|fhd|hd|sd|h265|h264|hevc|dublado|dub|legendado|leg|dual|audio|nacional|completo|cam|hdcam|webrip|bluray|cinema|lancamento|lançamento|qualidade|ts|telesync|pt-br|ptbr|br)\\b");
    private static final Pattern SE_RE = Pattern.compile("(?i)\\b(s\\d{1,2}e\\d{1,3}|t\\d{1,2}e\\d{1,3}|temporada\\s*\\d+)\\b.*$");
    private static final Pattern LEAD_JUNK = Pattern.compile("^[\\s•·∙●○▪▫.\\-|►▸»]+");

    private static final ExecutorService EXEC = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object RATE_LOCK = new Object();
    private static long lastRequestAt = 0L;
    private static int keyIdx = 0;

    public interface DetailsCallback {
        void onResult(CatalogDb.TmdbEntry entry);
    }

    private static List<String> getKeys(Context ctx) {
        List<String> keys = new ArrayList<>();
        try {
            String raw = ApiClient.prefs(ctx).getString("tmdb_keys", "");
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

    private static void waitRateSlot() {
        synchronized (RATE_LOCK) {
            long now = System.currentTimeMillis();
            long wait = (lastRequestAt + MIN_INTERVAL_MS) - now;
            if (wait > 0) {
                try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
            }
            lastRequestAt = System.currentTimeMillis();
        }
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
        Matcher m = Pattern.compile("(?:^|\\D)((?:19|20)\\d{2})(?:\\D|$)").matcher(text);
        String last = "";
        while (m.find()) {
            try {
                int y = Integer.parseInt(m.group(1));
                if (y >= 1920 && y <= 2035) last = m.group(1);
            } catch (Exception ignored) {}
        }
        return last;
    }

    private static JSONObject pickBestTmdbResult(JSONArray results, String cleanQuery, String queryYear, boolean isTv) {
        if (results == null || results.length() == 0) return null;
        String qNorm = normTmdb(cleanQuery);
        if (qNorm.isEmpty()) return null;
        String[] qToks = qNorm.split(" ");

        JSONObject best = null;
        int bestScore = -99999;

        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.optJSONObject(i);
            if (r == null) continue;
            String t1 = normTmdb(isTv ? r.optString("name", "") : r.optString("title", ""));
            String t2 = normTmdb(isTv ? r.optString("original_name", "") : r.optString("original_title", ""));
            boolean exact = qNorm.equals(t1) || qNorm.equals(t2);

            int score = 0;
            if (exact) {
                score += 1000;
            } else {
                double bestRatio = 0.0;
                String[] cands = new String[]{t1, t2};
                for (String c : cands) {
                    if (c.isEmpty()) continue;
                    String[] rToks = c.split(" ");
                    int hits = 0;
                    for (String qt : qToks) {
                        for (String rt : rToks) {
                            if (qt.equals(rt)) { hits++; break; }
                        }
                    }
                    int maxLen = Math.max(qToks.length, rToks.length);
                    double ratio = maxLen > 0 ? ((double) hits / maxLen) : 0.0;
                    if (ratio > bestRatio) bestRatio = ratio;
                }
                if (bestRatio < 0.72) continue; // Rejeita sequencias/subtitulos diferentes
                score += (int) Math.round(bestRatio * 600.0);
            }

            String dt = isTv ? r.optString("first_air_date", "") : r.optString("release_date", "");
            String rYear = (dt != null && dt.length() >= 4) ? dt.substring(0, 4) : "";
            if (queryYear != null && !queryYear.isEmpty() && !rYear.isEmpty()) {
                try {
                    int yd = Math.abs(Integer.parseInt(queryYear) - Integer.parseInt(rYear));
                    if (yd == 0) score += 600;
                    else if (yd == 1) score += 180;
                    else if (yd == 2) score -= 280;
                    else score -= 650;
                } catch (Exception ignored) {}
            }

            int votes = r.optInt("vote_count", 0);
            score += Math.min(200, (int) Math.round(Math.log(votes + 1.0) * 24.0));
            if (!r.optString("backdrop_path", "").isEmpty() && !"null".equals(r.optString("backdrop_path", ""))) score += 18;
            if (!r.optString("poster_path", "").isEmpty() && !"null".equals(r.optString("poster_path", ""))) score += 12;

            if (score > bestScore) {
                bestScore = score;
                best = r;
            }
        }
        if (best != null && queryYear != null && !queryYear.isEmpty()) {
            String bdt = isTv ? best.optString("first_air_date", "") : best.optString("release_date", "");
            String by = (bdt != null && bdt.length() >= 4) ? bdt.substring(0, 4) : "";
            if (!by.isEmpty()) {
                try {
                    if (Math.abs(Integer.parseInt(queryYear) - Integer.parseInt(by)) >= 5) return null;
                } catch (Exception ignored) {}
            }
        }
        return bestScore >= 420 ? best : null;
    }

    private static CatalogDb.TmdbEntry queryTmdbSync(Context ctx, int type, String rawTitle) {
        return queryTmdbSync(ctx, type, rawTitle, "");
    }

    private static CatalogDb.TmdbEntry queryTmdbSync(Context ctx, int type, String rawTitle, String groupHint) {
        String[] ty = cleanTitleAndYear(rawTitle);
        String clean = ty[0];
        String year = ty[1];
        if (year.isEmpty() && groupHint != null && !groupHint.isEmpty()) {
            year = extractYearHint(groupHint);
        }
        if (clean.length() < 2) return null;

        final String kind = (type == 2) ? "tv" : "movie";
        final String cacheKey = "v3:" + kind + ":" + clean.toLowerCase(Locale.ROOT) + (year.isEmpty() ? "" : (":" + year));

        CatalogDb.TmdbEntry cached = CatalogDb.get(ctx).getTmdbCache(cacheKey);
        if (cached != null) {
            if (cached.backdrop != null && cached.backdrop.contains("/w780/")) {
                cached.backdrop = cached.backdrop.replace("/w780/", "/w1280/");
            }
            if (cached.poster != null && cached.poster.contains("/w342/")) {
                cached.poster = cached.poster.replace("/w342/", "/w500/");
            }
            return cached;
        }

        List<String> keys = getKeys(ctx);
        if (keys.isEmpty()) return null;

        CatalogDb.TmdbEntry emptyEntry = new CatalogDb.TmdbEntry();
        for (int attempt = 0; attempt < Math.min(keys.size(), 3); attempt++) {
            String apiKey;
            synchronized (RATE_LOCK) {
                apiKey = keys.get((keyIdx + attempt) % keys.size());
            }
            waitRateSlot();
            HttpURLConnection conn = null;
            try {
                String q = URLEncoder.encode(clean, "UTF-8");
                StringBuilder urlStr = new StringBuilder("https://api.themoviedb.org/3/search/")
                        .append(kind)
                        .append("?api_key=").append(apiKey)
                        .append("&language=pt-BR&include_adult=false&query=").append(q);
                if (!year.isEmpty()) {
                    urlStr.append(type == 2 ? "&first_air_date_year=" : "&year=").append(year);
                }
                conn = (HttpURLConnection) new URL(urlStr.toString()).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(7000);
                int code = conn.getResponseCode();
                if (code == 429) {
                    synchronized (RATE_LOCK) { keyIdx = (keyIdx + 1) % keys.size(); }
                    continue;
                }
                if (code != 200) return null;

                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject json = new JSONObject(sb.toString());
                JSONArray results = json.optJSONArray("results");
                if (results == null || results.length() == 0) {
                    // Salva entrada vazia no cache para não repetir consulta inútil
                    CatalogDb.get(ctx).saveTmdbCache(cacheKey, emptyEntry);
                    return emptyEntry;
                }
                JSONObject best = pickBestTmdbResult(results, clean, year, type == 2);
                if (best == null) {
                    CatalogDb.get(ctx).saveTmdbCache(cacheKey, emptyEntry);
                    return emptyEntry;
                }
                CatalogDb.TmdbEntry entry = new CatalogDb.TmdbEntry();
                String pp = best.optString("poster_path", "");
                String bp = best.optString("backdrop_path", "");
                entry.poster = (pp != null && !pp.isEmpty() && !"null".equals(pp)) ? (IMG_POSTER + pp) : "";
                entry.backdrop = (bp != null && !bp.isEmpty() && !"null".equals(bp)) ? (IMG_BACKDROP + bp) : "";
                entry.overview = best.optString("overview", "");
                String dt = type == 2 ? best.optString("first_air_date", "") : best.optString("release_date", "");
                entry.year = (dt != null && dt.length() >= 4) ? dt.substring(0, 4) : year;
                double vote = best.optDouble("vote_average", 0);
                entry.rating = vote > 0.1 ? String.format(Locale.US, "%.1f", vote) : "";
                CatalogDb.get(ctx).saveTmdbCache(cacheKey, entry);
                return entry;
            } catch (Exception ignored) {
                return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    /**
     * Carrega a capa do TMDb para um card de Filme/Série com placeholder de carregamento antes.
     * Se o card for reciclado durante a rolagem, cancela silenciosamente sem gastar requisição!
     */
    public static void loadCardPoster(final Context ctx, final int type, final String title,
                                      final String fallbackLogo, final ImageView iv, final View loadingView) {
        final String reqId = type + "|" + (title != null ? title : "") + "|" + (fallbackLogo != null ? fallbackLogo : "");
        iv.setTag(reqId);
        iv.setImageDrawable(null);
        if (loadingView != null) loadingView.setVisibility(View.VISIBLE);

        // Se não for Filme/Série ou não houver chaves TMDb, carrega logo do provedor direto
        boolean hasCatalogPoster = fallbackLogo != null && (fallbackLogo.startsWith("http://") || fallbackLogo.startsWith("https://"));
        if (type == 0 || hasCatalogPoster || getKeys(ctx).isEmpty()) {
            ImageLoader.get(ctx).load(fallbackLogo, iv);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            return;
        }

        EXEC.execute(() -> {
            // Se o card já foi reciclado na fila, aborta ANTES de chamar a API!
            if (!reqId.equals(iv.getTag())) return;
            CatalogDb.TmdbEntry entry = queryTmdbSync(ctx, type, title);
            final String chosen = (entry != null && entry.poster != null && !entry.poster.isEmpty())
                    ? entry.poster : fallbackLogo;
            MAIN.post(() -> {
                if (!reqId.equals(iv.getTag())) return;
                ImageLoader.get(ctx).load(chosen, iv);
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

    private static void enrichWithOmdbSync(Context ctx, int type, String rawTitle, CatalogDb.TmdbEntry entry) {
        enrichWithOmdbSync(ctx, type, rawTitle, "", entry);
    }

    private static void enrichWithOmdbSync(Context ctx, int type, String rawTitle, String groupHint, CatalogDb.TmdbEntry entry) {
        if (entry == null) return;
        if (entry.castText != null && !entry.castText.isEmpty() && entry.overview != null && !entry.overview.isEmpty()) return;
        List<String> omdbKeys = getOmdbKeys(ctx);
        if (omdbKeys.isEmpty()) return;
        String[] ty = cleanTitleAndYear(rawTitle);
        String hintYear = !ty[1].isEmpty() ? ty[1] : extractYearHint(groupHint);
        String clean = ty[0], year = (entry.year != null && !entry.year.isEmpty()) ? entry.year : hintYear;
        if (clean.length() < 2) return;
        final String kind = (type == 2) ? "tv" : "movie";
        final String cacheKey = "v3:" + kind + ":" + clean.toLowerCase(Locale.ROOT) + (hintYear.isEmpty() ? "" : (":" + hintYear));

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
                if ((entry.rating == null || entry.rating.isEmpty())) {
                    String ir = j.optString("imdbRating", "");
                    if (!ir.isEmpty() && !"N/A".equalsIgnoreCase(ir)) entry.rating = ir;
                }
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
        EXEC.execute(() -> {
            CatalogDb.TmdbEntry entry = queryTmdbSync(ctx, type, title, groupHint);
            if (entry == null) entry = new CatalogDb.TmdbEntry();
            enrichWithOmdbSync(ctx, type, title, groupHint, entry);
            final CatalogDb.TmdbEntry fin = entry;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public interface TrendingCallback {
        void onTitles(List<String> titles);
    }

    public static void fetchTrendingTitles(final Context ctx, final int type, final TrendingCallback cb) {
        if (cb == null) return;
        EXEC.execute(() -> {
            List<String> out = new ArrayList<>();
            List<String> keys = getKeys(ctx);
            if (!keys.isEmpty()) {
                HttpURLConnection conn = null;
                try {
                    String kind = (type == 2) ? "tv" : "movie";
                    String u = "https://api.themoviedb.org/3/trending/" + kind + "/week?api_key=" + keys.get(0) + "&language=pt-BR";
                    conn = (HttpURLConnection) new URL(u).openConnection();
                    conn.setConnectTimeout(6000);
                    conn.setReadTimeout(7000);
                    if (conn.getResponseCode() == 200) {
                        StringBuilder sb = new StringBuilder();
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                            String line; while ((line = br.readLine()) != null) sb.append(line);
                        }
                        JSONArray arr = new JSONObject(sb.toString()).optJSONArray("results");
                        if (arr != null) {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject o = arr.optJSONObject(i);
                                if (o == null) continue;
                                String t = type == 2 ? o.optString("name", "") : o.optString("title", "");
                                if (!t.isEmpty()) out.add(t);
                            }
                        }
                    }
                } catch (Exception ignored) {
                } finally { if (conn != null) conn.disconnect(); }
            }
            MAIN.post(() -> cb.onTitles(out));
        });
    }


    public static List<String> fetchTrendingTitlesSync(final Context ctx, final int type) {
        List<String> out = new ArrayList<>();
        List<String> keys = getKeys(ctx);
        if (keys.isEmpty()) return out;
        HttpURLConnection conn = null;
        try {
            String kind = (type == 2) ? "tv" : "movie";
            String u = "https://api.themoviedb.org/3/trending/" + kind + "/week?api_key=" + keys.get(0) + "&language=pt-BR";
            conn = (HttpURLConnection) new URL(u).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(7000);
            if (conn.getResponseCode() == 200) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONArray arr = new JSONObject(sb.toString()).optJSONArray("results");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        String title = type == 2 ? o.optString("name", "") : o.optString("title", "");
                        if (!title.isEmpty()) out.add(title);
                    }
                }
            }
        } catch (Exception ignored) {
        } finally { if (conn != null) conn.disconnect(); }
        return out;
    }
}
