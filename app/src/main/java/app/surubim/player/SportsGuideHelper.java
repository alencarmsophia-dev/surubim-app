package app.surubim.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

/**
 * Organizador de categorias Ao Vivo + Central de Esportes v3:
 * - Cache em 3 camadas: Memória (L1) + SharedPreferences (L2, abertura instantânea 0ms) + Atualização silenciosa (L3, TTL 3 min)
 * - Pré-aquecimento silencioso ao abrir o app / trocar perfil (bloqueado no Perfil Kids)
 * - Cooldown de 10s no botão atualizar para proteger rede e bateria (zero sobrecarga no servidor)
 */
public class SportsGuideHelper {

    public static final String BUCKET_SPORTS   = "Esportes";
    public static final String BUCKET_MOVIES   = "Filmes & Séries";
    public static final String BUCKET_24H      = "Canais 24 Horas";
    public static final String BUCKET_OPEN     = "Abertos & Notícias";
    public static final String BUCKET_KIDS     = "Infantil";
    public static final String BUCKET_DOCS     = "Documentários";
    public static final String BUCKET_RELIGION = "Religiosos";
    public static final String BUCKET_OTHER    = "Outros";

    public static final List<String> BUCKET_ORDER = Arrays.asList(
            BUCKET_SPORTS,
            BUCKET_MOVIES,
            BUCKET_24H,
            BUCKET_OPEN,
            BUCKET_KIDS,
            BUCKET_DOCS,
            BUCKET_RELIGION,
            BUCKET_OTHER
    );

    private static final long STALE_TTL_MS = 180_000L; // 3 minutos
    private static final long REFRESH_COOLDOWN_MS = 10_000L; // 10 segundos
    private static final String PREFS_NAME = "surubim_sports_guide_v9";
    private static final String KEY_JSON = "last_good_json";
    private static final String KEY_WALL_MS = "last_good_wall_ms";
    private static final long WEEK_TTL_MS = 1_800_000L; // 30 minutos
    private static final String KEY_WEEK_JSON = "week_7d_json_v12";
    private static final String KEY_WEEK_WALL_MS = "week_7d_wall_ms_v12";

    public static String bucketForGroup(String rawGroup) {
        String s = rawGroup == null ? "" : rawGroup.toLowerCase(Locale.ROOT);
        if (s.contains("24h") || s.contains("24 hora") || s.contains("24/7") || s.contains("24 hrs")) {
            return BUCKET_24H;
        }
        if (s.contains("esport") || s.contains("sport") || s.contains("futebol") || s.contains("premiere")
                || s.contains("espn") || s.contains("combate") || s.contains("ufc") || s.contains("dazn")
                || s.contains("nba") || s.contains("ppv") || s.contains("caze") || s.contains("cazé")
                || s.contains("jogo") || s.contains("lutas")) {
            return BUCKET_SPORTS;
        }
        if (s.contains("film") || s.contains("cine") || s.contains("telecine") || s.contains("hbo")
                || s.contains("max") || s.contains("movie") || s.contains("séri") || s.contains("seri")
                || s.contains("novela") || s.contains("dorama") || s.contains("warner") || s.contains("paramount")
                || s.contains("megapix") || s.contains("universal") || s.contains("star channel")) {
            return BUCKET_MOVIES;
        }
        if (s.contains("abert") || s.contains("globo") || s.contains("sbt") || s.contains("record")
                || s.contains("band") || s.contains("redetv") || s.contains("regional")
                || s.contains("notíci") || s.contains("notici") || s.contains("news") || s.contains("jornal")
                || s.contains("cnn") || s.contains("jovem pan")) {
            return BUCKET_OPEN;
        }
        if (s.contains("infantil") || s.contains("kids") || s.contains("desenh") || s.contains("cartoon")
                || s.contains("disney") || s.contains("nick") || s.contains("gloob")) {
            return BUCKET_KIDS;
        }
        if (s.contains("relig") || s.contains("gospel") || s.contains("crist") || s.contains("igreja") || s.contains("catol") || s.contains("evang")) {
            return BUCKET_RELIGION;
        }
        if (s.contains("doc") || s.contains("discovery") || s.contains("history") || s.contains("animal")
                || s.contains("natgeo") || s.contains("nature") || s.contains("varied") || s.contains("entreten")
                || s.contains("cultura") || s.contains("músic") || s.contains("music") || s.contains("show")
                || s.contains("mtv") || s.contains("multishow") || s.contains("reality") || s.contains("bbb")
                || s.contains("culin") || s.contains("gnt") || s.contains("viva")) {
            return BUCKET_DOCS;
        }
        return BUCKET_OTHER;
    }

    public static class Match {
        public String league;
        public String leagueFull;
        public String leagueLogo;
        public String home;
        public String away;
        public String homeLogo;
        public String awayLogo;
        public String homeScore;
        public String awayScore;
        public String status; // "live", "pre", "post"
        public String clock;
        public String dateBrt;
        public String timeBrt;
        public String venue;
        public String sport = "futebol";
        public int sortDate = 0; // YYYYMMDD em horário de Brasília
        public List<String> channels = new ArrayList<>();

        public String channelsText() {
            if (channels.isEmpty()) return "Canais de Esportes";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < channels.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(channels.get(i));
            }
            return sb.toString();
        }
    }

    public static class League {
        public String id;
        public String name;
        public String shortName;
        public String logo;
        public String color;
        public int liveCount;
        public int upcomingCount;
        public List<String> channels = new ArrayList<>();
        public List<Match> upcoming = new ArrayList<>();

        public String channelsText() {
            if (channels.isEmpty()) return "Canais de Esportes";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < channels.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(channels.get(i));
            }
            return sb.toString();
        }
    }

    public static class GuideData {
        public final List<Match> matches = new ArrayList<>();
        public final List<League> leagues = new ArrayList<>();
        public long fetchedAtMs = 0L;
        public boolean fromCache = false;
        public boolean networkError = false;
    }

    public interface FullCallback {
        void onLoaded(GuideData data);
    }

    public interface SmartCallback {
        void onResult(GuideData data, boolean fromCache, boolean stale, boolean networkError);
        void onThrottled(long remainingMs);
    }

    public interface Callback {
        void onLoaded(List<Match> matches);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean(false);
    private static volatile GuideData cachedData = null;
    private static volatile long cachedAtMs = 0L;
    private static volatile long lastManualAttemptElapsedMs = 0L;

    public static boolean isLive(Match m) {
        if (m == null || m.status == null) return false;
        String st = m.status.trim().toLowerCase(Locale.ROOT);
        return "live".equals(st) || "in".equals(st);
    }

    public static boolean isEnded(Match m) {
        if (m == null || m.status == null) return false;
        String st = m.status.trim().toLowerCase(Locale.ROOT);
        return "post".equals(st) || "final".equals(st) || "ft".equals(st) || "ended".equals(st);
    }

    public static boolean shouldShowScores(Match m) {
        if (m == null) return false;
        if (!isLive(m) && !isEnded(m)) return false;
        String hs = m.homeScore == null ? "" : m.homeScore.trim();
        String as = m.awayScore == null ? "" : m.awayScore.trim();
        return !hs.isEmpty() || !as.isEmpty();
    }

    public static String formatStatusBadge(Match m) {
        if (m == null) return "PROGRAMADO";
        if (isEnded(m)) return "ENCERRADO";
        if (isLive(m)) {
            String ck = m.clock == null ? "" : m.clock.trim();
            return ck.isEmpty() ? "AO VIVO" : ("AO VIVO · " + ck);
        }
        String tm = m.timeBrt == null ? "" : m.timeBrt.trim();
        if (!tm.isEmpty()) return "HOJE · " + tm;
        return "PROGRAMADO";
    }

    public static List<String> resolveSmartChannels(Match m) {
        List<String> out = new ArrayList<>();
        if (m != null && m.channels != null && !m.channels.isEmpty()) {
            for (String c : m.channels) {
                if (c != null && !c.trim().isEmpty()) out.add(c.trim());
            }
            if (!out.isEmpty()) return out;
        }
        String sp = (m != null && m.sport != null) ? m.sport.toLowerCase(Locale.ROOT) : "";
        String lg = (m != null && m.league != null) ? m.league.toLowerCase(Locale.ROOT) : "";
        String comb = sp + " " + lg;
        if (comb.contains("ufc") || comb.contains("mma") || comb.contains("luta") || comb.contains("boxe")) {
            return Arrays.asList("UFC Fight Pass", "Combate");
        }
        if (comb.contains("nba") || comb.contains("basquete") || comb.contains("basketball")) {
            return Arrays.asList("NBA League Pass", "ESPN", "Prime Video");
        }
        if (comb.contains("nfl") || comb.contains("futebol americano")) {
            return Arrays.asList("ESPN", "RedeTV");
        }
        if (comb.contains("f1") || comb.contains("formula")) {
            return Arrays.asList("BandSports", "Band");
        }
        return Arrays.asList("Premiere", "SporTV", "ESPN");
    }

    public static int getCachedLiveCount() {
        GuideData d = cachedData;
        if (d == null || d.matches.isEmpty()) return 0;
        int cnt = 0;
        for (Match m : d.matches) {
            if (isLive(m)) cnt++;
        }
        return cnt;
    }

    public static GuideData getCachedOrDisk(Context ctx) {
        if (cachedData != null) return cachedData;
        if (ctx == null) return null;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_JSON, "");
            long ts = sp.getLong(KEY_WALL_MS, 0L);
            if (raw != null && raw.length() > 10) {
                GuideData parsed = parseGuideJson(raw);
                if (parsed != null) {
                    parsed.fetchedAtMs = ts;
                    parsed.fromCache = true;
                    cachedData = parsed;
                    cachedAtMs = ts;
                    return parsed;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static void prewarmAsync(Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        if (ProfileManager.isKidsMode(appCtx)) return;
        fetchSmartAsync(appCtx, false, null);
    }

    public static void fetchSmartAsync(Context ctx, final boolean force, final SmartCallback cb) {
        final Context appCtx = ctx != null ? ctx.getApplicationContext() : null;
        if (appCtx != null && ProfileManager.isKidsMode(appCtx)) return;

        final GuideData existing = getCachedOrDisk(appCtx);
        final long nowWall = System.currentTimeMillis();
        final boolean stale = (existing == null) || (cachedAtMs <= 0L) || ((nowWall - cachedAtMs) >= STALE_TTL_MS);

        if (existing != null && cb != null) {
            MAIN.post(() -> cb.onResult(existing, true, stale, false));
        }

        if (!force && !stale) return;

        long nowElapsed = SystemClock.elapsedRealtime();
        if (force && lastManualAttemptElapsedMs > 0L) {
            long delta = nowElapsed - lastManualAttemptElapsedMs;
            if (delta < REFRESH_COOLDOWN_MS) {
                long rem = REFRESH_COOLDOWN_MS - delta;
                if (cb != null) MAIN.post(() -> cb.onThrottled(rem));
                return;
            }
        }

        if (!IN_FLIGHT.compareAndSet(false, true)) return;
        if (force) lastManualAttemptElapsedMs = nowElapsed;

        AppExecutors.io(() -> {
            GuideData fresh = null;
            boolean netErr = false;
            HttpURLConnection c = null;
            try {
                String urlStr = ApiClient.SITE + "/api/esportes" + (force ? ("?t=" + System.currentTimeMillis()) : "");
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setConnectTimeout(9000);
                c.setReadTimeout(10000);
                if (c.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    String raw = sb.toString();
                    GuideData parsed = parseGuideJson(raw);
                    if (parsed != null) {
                        long ts = System.currentTimeMillis();
                        parsed.fetchedAtMs = ts;
                        parsed.fromCache = false;
                        cachedData = parsed;
                        cachedAtMs = ts;
                        fresh = parsed;
                        if (appCtx != null && raw.length() < 300_000) {
                            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                                    .edit()
                                    .putString(KEY_JSON, raw)
                                    .putLong(KEY_WALL_MS, ts)
                                    .apply();
                        }
                    } else {
                        netErr = true;
                    }
                } else {
                    netErr = true;
                }
            } catch (Exception ignored) {
                netErr = true;
            } finally {
                if (c != null) c.disconnect();
                IN_FLIGHT.set(false);
            }

            if (appCtx != null && ProfileManager.isKidsMode(appCtx)) return;
            final GuideData finalRes = fresh != null ? fresh : (existing != null ? existing : new GuideData());
            final boolean isFromCache = (fresh == null && existing != null);
            final boolean isErr = (fresh == null && netErr);
            finalRes.networkError = isErr;
            if (cb != null) {
                MAIN.post(() -> cb.onResult(finalRes, isFromCache, isFromCache, isErr));
            }
        });
    }

    public static void fetchTodayMatchesAsync(final Callback cb) {
        fetchFullGuideAsync(data -> cb.onLoaded(data != null ? data.matches : new ArrayList<>()));
    }

    public static void fetchFullGuideAsync(final FullCallback cb) {
        fetchFullGuideAsync(false, cb);
    }

    public static void fetchFullGuideAsync(final boolean force, final FullCallback cb) {
        final long now = System.currentTimeMillis();
        if (!force && cachedData != null && (now - cachedAtMs) < STALE_TTL_MS) {
            MAIN.post(() -> cb.onLoaded(cachedData));
            return;
        }
        AppExecutors.io(() -> {
            GuideData out = null;
            HttpURLConnection c = null;
            try {
                String urlStr = ApiClient.SITE + "/api/esportes" + (force ? ("?t=" + System.currentTimeMillis()) : "");
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                if (c.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    out = parseGuideJson(sb.toString());
                    if (out != null) {
                        out.fetchedAtMs = System.currentTimeMillis();
                        cachedData = out;
                        cachedAtMs = out.fetchedAtMs;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
            final GuideData res = out != null ? out : (cachedData != null ? cachedData : new GuideData());
            MAIN.post(() -> cb.onLoaded(res));
        });
    }


    public interface WeekCallback {
        void onLoaded(List<Match> matches, boolean fromCache, boolean loadingMore);
    }

    private static final AtomicBoolean WEEK_IN_FLIGHT = new AtomicBoolean(false);
    private static volatile List<Match> cachedWeekMatches = null;
    private static volatile long cachedWeekAtMs = 0L;

    public static List<Match> getCachedWeekOrDisk(Context ctx) {
        if (cachedWeekMatches != null && !cachedWeekMatches.isEmpty()) return cachedWeekMatches;
        if (ctx == null) return null;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_WEEK_JSON, "");
            long ts = sp.getLong(KEY_WEEK_WALL_MS, 0L);
            if (raw != null && raw.length() > 10) {
                List<Match> parsed = parseWeekCacheJson(raw);
                if (parsed != null && !parsed.isEmpty()) {
                    cachedWeekMatches = parsed;
                    cachedWeekAtMs = ts;
                    return parsed;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static void fetchUpcoming7DaysAsync(Context ctx, final boolean force, final WeekCallback cb) {
        final Context appCtx = ctx != null ? ctx.getApplicationContext() : null;
        if (appCtx != null && ProfileManager.isKidsMode(appCtx)) return;

        final List<Match> existing = getCachedWeekOrDisk(appCtx);
        final long nowWall = System.currentTimeMillis();
        final boolean stale = (existing == null || existing.isEmpty())
                || (cachedWeekAtMs <= 0L)
                || ((nowWall - cachedWeekAtMs) >= WEEK_TTL_MS);

        if (existing != null && !existing.isEmpty() && cb != null) {
            MAIN.post(() -> cb.onLoaded(existing, true, force || stale));
        }

        if (!force && !stale) return;
        if (!WEEK_IN_FLIGHT.compareAndSet(false, true)) return;

        AppExecutors.io(() -> {
            List<Match> collected = Collections.synchronizedList(new ArrayList<>());
            ExecutorService pool = Executors.newFixedThreadPool(3);
            try {
                TimeZone brt = TimeZone.getTimeZone("America/Sao_Paulo");
                Calendar cal = Calendar.getInstance(brt);
                SimpleDateFormat apiFmt = new SimpleDateFormat("yyyyMMdd", Locale.US);
                apiFmt.setTimeZone(brt);
                final int todayYmd = Integer.parseInt(apiFmt.format(cal.getTime()));

                List<String> targetDays = new ArrayList<>();
                for (int d = 1; d <= 6; d++) {
                    Calendar cDay = (Calendar) cal.clone();
                    cDay.add(Calendar.DAY_OF_YEAR, d);
                    targetDays.add(apiFmt.format(cDay.getTime()));
                }

                // 6 dias x 2 modalidades principais (Futebol global + NBA) + 1 chamada UFC
                CountDownLatch latch = new CountDownLatch(targetDays.size() * 2 + 1);
                for (final String ymd : targetDays) {
                    pool.execute(() -> {
                        try {
                            List<Match> list = fetchEspnDay("soccer/all", ymd, "futebol", todayYmd);
                            collected.addAll(list);
                        } catch (Exception ignored) {
                        } finally {
                            latch.countDown();
                        }
                    });
                    pool.execute(() -> {
                        try {
                            List<Match> list = fetchEspnDay("basketball/nba", ymd, "basquete", todayYmd);
                            collected.addAll(list);
                        } catch (Exception ignored) {
                        } finally {
                            latch.countDown();
                        }
                    });
                }
                pool.execute(() -> {
                    try {
                        List<Match> list = fetchEspnDay("mma/ufc", "", "lutas", todayYmd);
                        collected.addAll(list);
                    } catch (Exception ignored) {
                    } finally {
                        latch.countDown();
                    }
                });

                latch.await(16, TimeUnit.SECONDS);
            } catch (Exception ignored) {
            } finally {
                pool.shutdownNow();
                WEEK_IN_FLIGHT.set(false);
            }

            // Deduplica e ordena cronologicamente
            List<Match> clean = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            synchronized (collected) {
                for (Match m : collected) {
                    if (m == null || isEnded(m)) continue;
                    String k = m.sortDate + "|" + normCaptionKey(m.home) + "|" + normCaptionKey(m.away);
                    if (seen.add(k)) clean.add(m);
                }
            }
            Collections.sort(clean, (a, b) -> {
                if (a.sortDate != b.sortDate) return Integer.compare(a.sortDate, b.sortDate);
                String ta = a.timeBrt != null ? a.timeBrt : "99:99";
                String tb = b.timeBrt != null ? b.timeBrt : "99:99";
                return ta.compareTo(tb);
            });

            if (!clean.isEmpty()) {
                long ts = System.currentTimeMillis();
                cachedWeekMatches = clean;
                cachedWeekAtMs = ts;
                if (appCtx != null) {
                    try {
                        String serialized = serializeWeekCacheJson(clean);
                        if (serialized.length() < 400_000) {
                            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                                    .edit()
                                    .putString(KEY_WEEK_JSON, serialized)
                                    .putLong(KEY_WEEK_WALL_MS, ts)
                                    .apply();
                        }
                    } catch (Exception ignored) {
                    }
                }
            }

            final List<Match> finalOut = !clean.isEmpty() ? clean : (existing != null ? existing : new ArrayList<>());
            if (cb != null) {
                MAIN.post(() -> cb.onLoaded(finalOut, clean.isEmpty(), false));
            }
        });
    }

    private static List<Match> fetchEspnDay(String sportPath, String ymd, String sportKey, int todayYmd) {
        List<Match> out = new ArrayList<>();
        String urlStr = "https://site.api.espn.com/apis/site/v2/sports/" + sportPath + "/scoreboard"
                + (ymd != null && !ymd.isEmpty() ? ("?dates=" + ymd) : "");
        String raw = httpGetGzipWithRetry(urlStr, 2);
        if (raw == null || raw.length() < 20) return out;

        try {
            JSONObject root = new JSONObject(raw);
            JSONArray events = root.optJSONArray("events");
            if (events == null) return out;

            TimeZone utc = TimeZone.getTimeZone("UTC");
            TimeZone brt = TimeZone.getTimeZone("America/Sao_Paulo");
            SimpleDateFormat isoNoSec = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US);
            isoNoSec.setTimeZone(utc);
            SimpleDateFormat isoSec = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            isoSec.setTimeZone(utc);
            SimpleDateFormat outDate = new SimpleDateFormat("dd/MM", Locale.US);
            outDate.setTimeZone(brt);
            SimpleDateFormat outTime = new SimpleDateFormat("HH:mm", Locale.US);
            outTime.setTimeZone(brt);
            SimpleDateFormat outYmd = new SimpleDateFormat("yyyyMMdd", Locale.US);
            outYmd.setTimeZone(brt);

            int maxYmd = addDaysYmd(todayYmd, 7);

            for (int i = 0; i < events.length(); i++) {
                JSONObject ev = events.optJSONObject(i);
                if (ev == null) continue;

                JSONObject stObj = ev.optJSONObject("status");
                JSONObject stType = stObj != null ? stObj.optJSONObject("type") : null;
                String state = stType != null ? stType.optString("state", "pre").toLowerCase(Locale.ROOT) : "pre";
                if ("post".equals(state)) continue; // Nunca mostrar encerrados

                JSONArray compsArr = ev.optJSONArray("competitions");
                if (compsArr == null || compsArr.length() == 0) continue;
                JSONObject comp = compsArr.optJSONObject(0);
                if (comp == null) continue;
                JSONArray competitors = comp.optJSONArray("competitors");
                if (competitors == null || competitors.length() < 2) continue;

                JSONObject homeC = null, awayC = null;
                for (int k = 0; k < competitors.length(); k++) {
                    JSONObject c = competitors.optJSONObject(k);
                    if (c == null) continue;
                    String ha = c.optString("homeAway", "");
                    if ("home".equalsIgnoreCase(ha)) homeC = c;
                    else if ("away".equalsIgnoreCase(ha)) awayC = c;
                }
                if (homeC == null || awayC == null) {
                    homeC = competitors.optJSONObject(0);
                    awayC = competitors.optJSONObject(1);
                }
                if (homeC == null || awayC == null) continue;

                String homeName = extractCompetitorName(homeC);
                String awayName = extractCompetitorName(awayC);
                if (homeName.isEmpty() || awayName.isEmpty()) continue;

                String rawDate = ev.optString("date", "");
                Date parsedDt = null;
                try {
                    parsedDt = isoNoSec.parse(rawDate);
                } catch (Exception e1) {
                    try { parsedDt = isoSec.parse(rawDate); } catch (Exception ignored) {}
                }
                if (parsedDt == null) continue;

                int evYmd = Integer.parseInt(outYmd.format(parsedDt));
                if (evYmd < todayYmd || evYmd > maxYmd) continue;

                Match m = new Match();
                m.sport = sportKey;
                m.status = "in".equals(state) ? "live" : "pre";
                m.clock = stObj != null ? stObj.optString("displayClock", "") : "";
                m.home = homeName;
                m.away = awayName;
                m.homeLogo = extractCompetitorLogo(homeC);
                m.awayLogo = extractCompetitorLogo(awayC);
                m.homeScore = normalizeScore(homeC, "score");
                m.awayScore = normalizeScore(awayC, "score");
                m.dateBrt = outDate.format(parsedDt);
                m.timeBrt = outTime.format(parsedDt);
                m.sortDate = evYmd;

                JSONObject venueObj = comp.optJSONObject("venue");
                m.venue = venueObj != null ? venueObj.optString("fullName", "") : "";

                JSONObject seasonObj = ev.optJSONObject("season");
                String slug = seasonObj != null ? seasonObj.optString("slug", "") : "";
                String lgName = resolveBrazilianLeagueName(slug, sportKey);
                m.league = lgName;
                m.leagueFull = lgName;
                m.leagueLogo = resolveStaticLeagueLogo(slug, lgName, sportKey);

                m.channels.addAll(resolveBrazilianChannelsForSlug(slug, sportKey));
                out.add(m);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static int addDaysYmd(int baseYmd, int days) {
        try {
            TimeZone brt = TimeZone.getTimeZone("America/Sao_Paulo");
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.US);
            f.setTimeZone(brt);
            Date d = f.parse(String.valueOf(baseYmd));
            Calendar c = Calendar.getInstance(brt);
            c.setTime(d);
            c.add(Calendar.DAY_OF_YEAR, days);
            return Integer.parseInt(f.format(c.getTime()));
        } catch (Exception e) {
            return baseYmd + days;
        }
    }

    private static String extractCompetitorName(JSONObject c) {
        JSONObject team = c.optJSONObject("team");
        if (team != null) {
            String s = team.optString("shortDisplayName", "").trim();
            if (!s.isEmpty()) return s;
            s = team.optString("displayName", "").trim();
            if (!s.isEmpty()) return s;
        }
        JSONObject ath = c.optJSONObject("athlete");
        if (ath != null) {
            String s = ath.optString("shortName", "").trim();
            if (!s.isEmpty()) return s;
            return ath.optString("displayName", "").trim();
        }
        return "";
    }

    private static String extractCompetitorLogo(JSONObject c) {
        JSONObject team = c.optJSONObject("team");
        if (team != null) {
            String logo = team.optString("logo", "").trim();
            if (!logo.isEmpty()) return logo;
        }
        return "";
    }


    private static String toDarkEspnLeagueLogo(String url) {
        if (url == null) return "";
        String u = url.trim();
        if (u.isEmpty()) return "";
        if (u.startsWith("http://a.espncdn.com/")) {
            u = "https://" + u.substring(7);
        }
        if (u.contains("/leaguelogos/soccer/500/")) {
            u = u.replace("/leaguelogos/soccer/500/", "/leaguelogos/soccer/500-dark/");
        }
        return u;
    }

    private static String resolveStaticLeagueLogo(String rawSlug, String leagueName, String sportKey) {
        if ("basquete".equals(sportKey)) {
            return "https://a.espncdn.com/combiner/i?img=/i/teamlogos/leagues/500-dark/nba.png&w=500&h=500&transparent=true";
        }
        if ("lutas".equals(sportKey)) {
            return "https://a.espncdn.com/i/teamlogos/leagues/500/ufc.png";
        }
        String s = ((rawSlug != null ? rawSlug : "") + " " + (leagueName != null ? leagueName : ""))
                .toLowerCase(Locale.ROOT).trim();
        if (s.contains("friendly") || s.contains("friendlies") || s.contains("amistoso")) {
            return "https://surubim-online.vercel.app/img/amistoso-badge.png";
        }
        if (s.contains("bra.1") || s.contains("brasileir")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/85.png";
        if (s.contains("bra.2") || s.contains("serie-b") || s.contains("série b")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2299.png";
        if (s.contains("bra.copa") || s.contains("copa-do-brasil") || s.contains("copa do brasil")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/528.png";
        if (s.contains("libertadores")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/58.png";
        if (s.contains("sudamericana") || s.contains("sul-americana")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/1208.png";
        if (s.contains("champions")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2.png";
        if (s.contains("europa.conf") || s.contains("conference")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/20296.png";
        if (s.contains("europa")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2310.png";
        if (s.contains("eng.1") || s.contains("premier")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/23.png";
        if (s.contains("eng.fa") || s.contains("fa-cup") || s.contains("copa da inglaterra")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/40.png";
        if (s.contains("eng.league_cup") || s.contains("efl-cup") || s.contains("carabao") || s.contains("copa da liga")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/41.png";
        if (s.contains("esp.2") || s.contains("laliga-2") || s.contains("laliga2") || s.contains("la liga 2") || s.contains("segunda-division")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/107.png";
        if (s.contains("esp.1") || s.contains("laliga") || s.contains("la-liga") || s.contains("la liga") || s.contains("espanhol")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/15.png";
        if (s.contains("copa_del_rey") || s.contains("copa-del-rey") || s.contains("copa do rei")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/80.png";
        if (s.contains("ita.1") || s.contains("italian") || s.contains("italiano")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/12.png";
        if (s.contains("coppa_italia") || s.contains("coppa-italia") || s.contains("copa da it")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2192.png";
        if (s.contains("ger.1") || s.contains("bundesliga") || s.contains("alem")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/10.png";
        if (s.contains("fra.1") || s.contains("ligue-1") || s.contains("ligue 1") || s.contains("franc")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/9.png";
        if (s.contains("por.1") || s.contains("portug") || s.contains("primeira-liga")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/14.png";
        if (s.contains("ned.1") || s.contains("eredivisie") || s.contains("holand")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/11.png";
        if (s.contains("ksa.1") || s.contains("saudi")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2488.png";
        if (s.contains("tur.1") || s.contains("turk") || s.contains("turco")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/18.png";
        if (s.contains("arg.1") || s.contains("argentin")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/1.png";
        if (s.contains("usa.1") || s.contains("mls")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/19.png";
        if (s.contains("mex.1") || s.contains("liga-mx") || s.contains("mexican")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/22.png";
        return "";
    }

    private static String resolveBrazilianLeagueName(String slug, String sportKey) {
        if ("basquete".equals(sportKey)) return "NBA";
        if ("lutas".equals(sportKey)) return "UFC";
        String s = slug == null ? "" : slug.toLowerCase(Locale.ROOT);
        if (s.contains("premier-league")) return "Premier League";
        if (s.contains("laliga") || s.contains("la-liga")) return "La Liga";
        if (s.contains("serie-a") && (s.contains("ital") || !s.contains("braz"))) return "Serie A (Itália)";
        if (s.contains("bundesliga")) return "Bundesliga";
        if (s.contains("ligue-1")) return "Ligue 1";
        if (s.contains("champions-league")) return "Champions League";
        if (s.contains("europa-league")) return "Europa League";
        if (s.contains("conference-league")) return "Conference League";
        if (s.contains("libertadores")) return "Copa Libertadores";
        if (s.contains("sudamericana")) return "Sul-Americana";
        if (s.contains("copa-do-brasil")) return "Copa do Brasil";
        if (s.contains("brasileir") || s.contains("brazil")) return "Brasileirão";
        if (s.contains("saudi-pro")) return "Liga Saudita";
        if (s.contains("eredivisie")) return "Eredivisie";
        if (s.contains("primeira-liga") || s.contains("portug")) return "Liga Portugal";
        if (s.contains("fa-cup")) return "FA Cup";
        if (s.contains("carabao") || s.contains("efl-cup")) return "Copa da Liga Inglesa";
        if (s.contains("copa-del-rey")) return "Copa do Rei";
        if (s.contains("mls")) return "MLS";
        if (s.contains("liga-mx")) return "Liga MX";
        if (s.isEmpty() || "regular-season".equals(s)) return "Futebol Internacional";
        String cleaned = s.replaceAll("^\\d{4}(-\\d{2})?-", "").replace("-", " ").trim();
        if (cleaned.isEmpty()) return "Futebol Internacional";
        String[] parts = cleaned.split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.length() > 1 ? p.substring(1) : "");
        }
        return sb.toString();
    }

    private static List<String> resolveBrazilianChannelsForSlug(String slug, String sportKey) {
        if ("basquete".equals(sportKey)) return Arrays.asList("NBA League Pass", "ESPN", "Prime Video");
        if ("lutas".equals(sportKey)) return Arrays.asList("UFC Fight Pass", "Combate");
        String s = slug == null ? "" : slug.toLowerCase(Locale.ROOT);
        if (s.contains("premier-league") || s.contains("laliga") || s.contains("la-liga") || s.contains("serie-a") || s.contains("fa-cup") || s.contains("carabao")) {
            return Arrays.asList("ESPN", "Disney+");
        }
        if (s.contains("champions-league")) return Arrays.asList("TNT", "Max", "SBT");
        if (s.contains("europa-league") || s.contains("ligue-1") || s.contains("bundesliga")) return Arrays.asList("CazéTV", "SporTV");
        if (s.contains("libertadores") || s.contains("sudamericana")) return Arrays.asList("ESPN", "Paramount+", "Globo");
        if (s.contains("brasileir") || s.contains("copa-do-brasil")) return Arrays.asList("Premiere", "SporTV", "Globo");
        if (s.contains("saudi-pro")) return Arrays.asList("BandSports", "GOAT");
        return Arrays.asList("ESPN", "SporTV", "Premiere");
    }

    private static String httpGetGzipWithRetry(String urlStr, int attempts) {
        for (int a = 0; a < attempts; a++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(10000);
                c.setRequestProperty("Accept-Encoding", "gzip");
                c.setRequestProperty("Connection", "close");
                if (c.getResponseCode() == 200) {
                    java.io.InputStream in = c.getInputStream();
                    if ("gzip".equalsIgnoreCase(c.getContentEncoding())) {
                        in = new GZIPInputStream(in);
                    }
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    return sb.toString();
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return null;
    }

    private static String serializeWeekCacheJson(List<Match> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Match m : list) {
                JSONObject o = new JSONObject();
                o.put("league", m.league);
                o.put("league_full", m.leagueFull);
                o.put("league_logo", m.leagueLogo);
                o.put("home", m.home);
                o.put("away", m.away);
                o.put("home_logo", m.homeLogo);
                o.put("away_logo", m.awayLogo);
                o.put("status", m.status);
                o.put("date_brt", m.dateBrt);
                o.put("time_brt", m.timeBrt);
                o.put("venue", m.venue);
                o.put("sport", m.sport);
                o.put("sort_date", m.sortDate);
                JSONArray chs = new JSONArray();
                for (String cn : m.channels) chs.put(cn);
                o.put("channels", chs);
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        return arr.toString();
    }

    private static List<Match> parseWeekCacheJson(String raw) {
        List<Match> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                Match m = parseMatch(o);
                if (m != null) {
                    m.sortDate = o.optInt("sort_date", 0);
                    out.add(m);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static GuideData parseGuideJson(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            JSONObject j = new JSONObject(raw);
            if (!j.has("matches") && !j.has("leagues")) return null;
            GuideData out = new GuideData();
            JSONArray arr = j.optJSONArray("matches");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    Match m = parseMatch(arr.optJSONObject(i));
                    if (m != null) out.matches.add(m);
                }
            }
            JSONArray lArr = j.optJSONArray("leagues");
            if (lArr != null) {
                for (int i = 0; i < lArr.length(); i++) {
                    JSONObject lo = lArr.optJSONObject(i);
                    if (lo == null) continue;
                    League lg = new League();
                    lg.id = lo.optString("id", "");
                    lg.name = lo.optString("name", "Campeonato");
                    lg.shortName = lo.optString("short", lg.name);
                    lg.logo = lo.optString("logo", "");
                    lg.color = lo.optString("color", "#D9A441");
                    lg.liveCount = lo.optInt("live_count", 0);
                    lg.upcomingCount = lo.optInt("upcoming_count", 0);
                    JSONArray chs = lo.optJSONArray("channels");
                    if (chs != null) {
                        for (int k = 0; k < chs.length(); k++) {
                            String cn = chs.optString(k, "").trim();
                            if (!cn.isEmpty()) lg.channels.add(cn);
                        }
                    }
                    JSONArray up = lo.optJSONArray("upcoming");
                    if (up != null) {
                        for (int k = 0; k < up.length(); k++) {
                            Match m = parseMatch(up.optJSONObject(k));
                            if (m != null) lg.upcoming.add(m);
                        }
                    }
                    out.leagues.add(lg);
                }
            }
            return out;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String normalizeScore(JSONObject o, String key) {
        if (o == null || o.isNull(key)) return "";
        String s = o.optString(key, "").trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s) || "-".equals(s)) return "";
        return s;
    }

    private static Match parseMatch(JSONObject o) {
        if (o == null) return null;
        Match m = new Match();
        m.league = o.optString("league", "Esportes");
        m.leagueFull = o.optString("league_full", m.league);
        m.leagueLogo = o.optString("league_logo", "");
        m.home = o.optString("home", "");
        m.away = o.optString("away", "");
        m.homeLogo = o.optString("home_logo", "");
        m.awayLogo = o.optString("away_logo", "");
        m.homeScore = normalizeScore(o, "home_score");
        m.awayScore = normalizeScore(o, "away_score");
        m.status = o.optString("status", "pre");
        m.clock = o.optString("clock", "");
        m.dateBrt = o.optString("date_brt", "");
        m.timeBrt = o.optString("time_brt", "");
        m.venue = o.optString("venue", "");
        String sp = o.optString("sport", "").trim().toLowerCase(Locale.ROOT);
        if (sp.isEmpty()) {
            String lgLow = (m.league != null ? m.league : "").toLowerCase(Locale.ROOT);
            if (lgLow.contains("nba") || lgLow.contains("basquete")) sp = "basquete";
            else if (lgLow.contains("ufc") || lgLow.contains("mma") || lgLow.contains("luta")) sp = "lutas";
            else sp = "futebol";
        }
        m.sport = sp;
        JSONArray chs = o.optJSONArray("channels");
        if (chs != null) {
            for (int k = 0; k < chs.length(); k++) {
                String cn = chs.optString(k, "").trim();
                if (!cn.isEmpty()) m.channels.add(cn);
            }
        }
        return m;
    }

    private static String normCaptionKey(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    public static String matchTeamCaptionForChannel(String channelName, List<Match> matches) {
        if (channelName == null || matches == null || matches.isEmpty()) return "";
        String chLow = normCaptionKey(channelName);
        if (chLow.isEmpty()) return "";
        for (Match m : matches) {
            if (isEnded(m)) continue;
            String h = normCaptionKey(m.home);
            String a = normCaptionKey(m.away);
            if ((h.length() >= 4 && chLow.contains(h)) || (a.length() >= 4 && chLow.contains(a))) {
                if (isLive(m)) {
                    String hs = m.homeScore.isEmpty() ? "0" : m.homeScore;
                    String as = m.awayScore.isEmpty() ? "0" : m.awayScore;
                    return "AO VIVO · " + m.home + " " + hs + " x " + as + " " + m.away + (m.clock.isEmpty() ? "" : (" (" + m.clock + ")"));
                }
                return "Hoje " + m.timeBrt + " · " + m.home + " x " + m.away;
            }
        }
        return "";
    }

    public static String matchCaptionForChannel(String channelName, List<Match> matches) {
        String teamHit = matchTeamCaptionForChannel(channelName, matches);
        if (!teamHit.isEmpty()) return teamHit;
        if (channelName == null || matches == null || matches.isEmpty()) return "";
        String chLow = normCaptionKey(channelName);
        if (chLow.isEmpty() || chLow.matches("^(24h|24\\s*h|24\\s*horas)\\b.*")) return "";
        for (Match m : matches) {
            if (!isLive(m)) continue;
            for (String net : m.channels) {
                String nLow = normCaptionKey(net);
                if (nLow.length() < 3) continue;
                boolean netHasNum = nLow.matches(".*\\b[2-9]\\b.*") || nLow.contains("extra");
                if (!netHasNum && (nLow.equals("espn") || nLow.equals("espn brasil") || nLow.equals("sportv") || nLow.equals("premiere"))) {
                    if (chLow.matches(".*(espn|sportv|premiere)\\s*([2-9]|extra)\\b.*")) continue;
                }
                String re = "(?:^|[^a-z0-9])" + java.util.regex.Pattern.quote(nLow) + "(?:[^a-z0-9]|$)";
                if (java.util.regex.Pattern.compile(re).matcher(chLow).find()) {
                    String hs = m.homeScore.isEmpty() ? "0" : m.homeScore;
                    String as = m.awayScore.isEmpty() ? "0" : m.awayScore;
                    return "AO VIVO · " + m.home + " " + hs + " x " + as + " " + m.away + (m.clock.isEmpty() ? "" : (" · " + m.clock));
                }
            }
        }
        return "";
    }
}
