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
 * Organizador inteligente de categorias de canais Ao Vivo + guia leve de Jogos do Dia (/api/esportes).
 * Cache local de 3 minutos (zero carga extra no servidor, zero travamento na UI).
 */
public class SportsGuideHelper {

    public static final String BUCKET_SPORTS   = "Esportes";
    public static final String BUCKET_MOVIES   = "Filmes & Séries";
    public static final String BUCKET_24H      = "Canais 24 Horas";
    public static final String BUCKET_OPEN     = "Abertos & Notícias";
    public static final String BUCKET_KIDS     = "Infantil";
    public static final String BUCKET_DOCS     = "Documentários & Variedades";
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
        public String home;
        public String away;
        public String homeScore;
        public String awayScore;
        public String status; // "live", "pre", "post"
        public String clock;
        public String timeBrt;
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

    public interface Callback {
        void onLoaded(List<Match> matches);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static List<Match> cachedMatches = null;
    private static long cachedAtMs = 0L;

    public static void fetchTodayMatchesAsync(final Callback cb) {
        final long now = System.currentTimeMillis();
        if (cachedMatches != null && (now - cachedAtMs) < 180_000L) {
            MAIN.post(() -> cb.onLoaded(cachedMatches));
            return;
        }
        new Thread(() -> {
            List<Match> out = new ArrayList<>();
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/esportes").openConnection();
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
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
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            Match m = new Match();
                            m.league = o.optString("league", "Esportes");
                            m.home = o.optString("home", "");
                            m.away = o.optString("away", "");
                            m.homeScore = o.optString("home_score", "0");
                            m.awayScore = o.optString("away_score", "0");
                            m.status = o.optString("status", "pre");
                            m.clock = o.optString("clock", "");
                            m.timeBrt = o.optString("time_brt", "");
                            JSONArray chs = o.optJSONArray("channels");
                            if (chs != null) {
                                for (int k = 0; k < chs.length(); k++) {
                                    String cn = chs.optString(k, "").trim();
                                    if (!cn.isEmpty()) m.channels.add(cn);
                                }
                            }
                            out.add(m);
                        }
                    }
                    cachedMatches = out;
                    cachedAtMs = System.currentTimeMillis();
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
            final List<Match> res = (cachedMatches != null && out.isEmpty()) ? cachedMatches : out;
            MAIN.post(() -> cb.onLoaded(res));
        }).start();
    }

    /**
     * Retorna uma mini legenda discreta para um canal de Esportes:
     * 1) Se o nome do canal (ex: PPV) citar um dos times jogando hoje, retorna esse jogo exato.
     * 2) Se o canal for uma emissora (Premiere, SporTV, ESPN, TNT, Globo, Paramount, SBT, Band)
     *    com jogo AO VIVO agora naquela liga, retorna o placar ao vivo.
     */
    public static String matchCaptionForChannel(String channelName, List<Match> matches) {
        if (channelName == null || matches == null || matches.isEmpty()) return "";
        String chLow = channelName.toLowerCase(Locale.ROOT);

        // 1) Match direto por nome do time no título do canal (comum em PPV / Jogos do Dia)
        for (Match m : matches) {
            if ("post".equals(m.status)) continue;
            String h = m.home == null ? "" : m.home.toLowerCase(Locale.ROOT);
            String a = m.away == null ? "" : m.away.toLowerCase(Locale.ROOT);
            if ((h.length() >= 4 && chLow.contains(h)) || (a.length() >= 4 && chLow.contains(a))) {
                if ("live".equals(m.status)) {
                    return "AO VIVO · " + m.home + " " + m.homeScore + " x " + m.awayScore + " " + m.away + (m.clock.isEmpty() ? "" : (" (" + m.clock + ")"));
                }
                return "Hoje " + m.timeBrt + " · " + m.home + " x " + m.away;
            }
        }

        // 2) Match por emissora de jogo AO VIVO agora
        for (Match m : matches) {
            if (!"live".equals(m.status)) continue;
            for (String net : m.channels) {
                String nLow = net.toLowerCase(Locale.ROOT);
                if (nLow.length() >= 3 && chLow.contains(nLow)) {
                    return "AO VIVO · " + m.home + " " + m.homeScore + " x " + m.awayScore + " " + m.away + (m.clock.isEmpty() ? "" : (" · " + m.clock));
                }
            }
        }
        return "";
    }
}
