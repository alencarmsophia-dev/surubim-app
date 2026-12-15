package app.surubim.player;

import android.os.Handler;
import android.os.Looper;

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

/**
 * Organizador de categorias Ao Vivo + Central de Esportes v2 (Jogos de Hoje + Campeonatos 7 dias).
 * Cache local de 3 minutos em memória (zero sobrecarga no servidor).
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
    }

    public interface FullCallback {
        void onLoaded(GuideData data);
    }

    public interface Callback {
        void onLoaded(List<Match> matches);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static GuideData cachedData = null;
    private static long cachedAtMs = 0L;

    public static void fetchTodayMatchesAsync(final Callback cb) {
        fetchFullGuideAsync(data -> cb.onLoaded(data != null ? data.matches : new ArrayList<>()));
    }

    public static void fetchFullGuideAsync(final FullCallback cb) {
        fetchFullGuideAsync(false, cb);
    }

    public static void fetchFullGuideAsync(final boolean force, final FullCallback cb) {
        final long now = System.currentTimeMillis();
        if (!force && cachedData != null && (now - cachedAtMs) < 180_000L) {
            MAIN.post(() -> cb.onLoaded(cachedData));
            return;
        }
        new Thread(() -> {
            GuideData out = new GuideData();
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
                    JSONObject j = new JSONObject(sb.toString());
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
                    cachedData = out;
                    cachedAtMs = System.currentTimeMillis();
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
            final GuideData res = (cachedData != null && out.matches.isEmpty() && out.leagues.isEmpty()) ? cachedData : out;
            MAIN.post(() -> cb.onLoaded(res));
        }).start();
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
        m.homeScore = o.optString("home_score", "0");
        m.awayScore = o.optString("away_score", "0");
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
            if ("post".equals(m.status)) continue;
            String h = normCaptionKey(m.home);
            String a = normCaptionKey(m.away);
            if ((h.length() >= 4 && chLow.contains(h)) || (a.length() >= 4 && chLow.contains(a))) {
                if ("live".equals(m.status)) {
                    return "AO VIVO · " + m.home + " " + m.homeScore + " x " + m.awayScore + " " + m.away + (m.clock.isEmpty() ? "" : (" (" + m.clock + ")"));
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
            if (!"live".equals(m.status)) continue;
            for (String net : m.channels) {
                String nLow = normCaptionKey(net);
                if (nLow.length() < 3) continue;
                boolean netHasNum = nLow.matches(".*\\b[2-9]\\b.*") || nLow.contains("extra");
                if (!netHasNum && (nLow.equals("espn") || nLow.equals("espn brasil") || nLow.equals("sportv") || nLow.equals("premiere"))) {
                    if (chLow.matches(".*(espn|sportv|premiere)\\s*([2-9]|extra)\\b.*")) continue;
                }
                String re = "(?:^|[^a-z0-9])" + java.util.regex.Pattern.quote(nLow) + "(?:[^a-z0-9]|$)";
                if (java.util.regex.Pattern.compile(re).matcher(chLow).find()) {
                    return "AO VIVO · " + m.home + " " + m.homeScore + " x " + m.awayScore + " " + m.away + (m.clock.isEmpty() ? "" : (" · " + m.clock));
                }
            }
        }
        return "";
    }
}
