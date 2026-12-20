package app.surubim.player;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Motor de Inteligência de Precisão para Canais Esportivos (100% local, zero custo de servidor).
 * - Tier 0 (130+): Transmissão Direta (canal PPV/evento citando os dois times)
 * - Tier 1 (100):  Canal Oficial (rede + número exato, ex: ESPN 4 nunca vaza para ESPN 1/2/3)
 * - Tier 2 (52-82): Streaming / PPV / Aliases de transmissão (CazéTV, Prime Video, Paramount+, Max, etc.)
 * - Tier 3 (40+):  Fallback inteligente por liga / time quando a lista oficial não traz canal
 * - Tier 4:        Prioridade de qualidade (4K/UHD > FHD > HD > H265 > SD) + bloqueio de ruído (24H, Rádio, News, Filmes)
 */
public final class SportsChannelMatcher {

    public static final int SUPER_MATCH_BASE = 130;
    public static final int TIER1_EXACT_BASE = 100;
    public static final int TIER1_CLUBES_BASE = 98;
    public static final int TIER1_HBOMAX_BASE = 96;
    public static final int TIER3_FALLBACK_BASE = 40;
    public static final int WRONG_NUM_PENALTY = -72;
    public static final int MIN_SCORE = 35;

    public static final String BADGE_DIRECT = "Transmissão Direta";
    public static final String BADGE_OFFICIAL = "Canal Oficial";
    public static final String BADGE_FALLBACK = "Alternativo · Esportes";

    private static final Pattern DIACRITICS = Pattern.compile("[\\u0300-\\u036f]");
    private static final Pattern NON_ALNUM = Pattern.compile("[^A-Z0-9\\s]+");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern NUM_ZERO = Pattern.compile("\\b0+(\\d+)\\b");

    private static final Pattern Q_4K = Pattern.compile("\\b(?:4K|UHD|2160P?)\\b");
    private static final Pattern Q_FHD = Pattern.compile("\\b(?:FHD|FULL\\s*HD|1080P?)\\b");
    private static final Pattern Q_HD = Pattern.compile("\\b(?:HD|720P?)\\b");
    private static final Pattern Q_H265 = Pattern.compile("\\b(?:H\\.?265|HEVC|X265)\\b");
    private static final Pattern Q_SD = Pattern.compile("\\b(?:SD|480P?|LOW)\\b");
    private static final Pattern BACKUP = Pattern.compile("\\b(?:BACKUP|BKP|ALTERNATIVO|ALT|RESERVA|ESPELHO)\\b");

    private static final Pattern STRIP_TAGS = Pattern.compile(
            "\\b(?:4K|UHD|2160P?|FHD|FULL\\s*HD|1080P?|HD|720P?|SD|480P?|H\\.?265|HEVC|X265|"
                    + "H\\.?264|AVC|LOW|BR|BRA|PT|BACKUP|BKP|ALTERNATIVO|ALT|RESERVA|ESPELHO|"
                    + "DUAL|LEG|DUB|AAC|60FPS|FPS|50FPS)\\b"
    );

    private static final Pattern OTHER_MATCH_VS = Pattern.compile("\\b(?:X|VS|CONTRA)\\b");
    private static final Pattern PPV_HINT = Pattern.compile("\\b(?:PPV|AO\\s+VIVO|EVENTO|EVENTOS|JOGO|JOGOS)\\b");
    private static final Pattern NOISE_24H = Pattern.compile("\\b(?:24H|24HS|24\\s*HORAS?|24\\s*HRS?)\\b");
    private static final Pattern NOISE_RADIO = Pattern.compile("\\b(?:RADIO|FM|AM)\\b");
    private static final Pattern NOISE_NEWS = Pattern.compile("\\b(?:NEWS|JORNALISMO|NOTICIAS?)\\b");
    private static final Pattern NOISE_OTHER = Pattern.compile("\\b(?:MUSICA|CLIPES|GOSPEL|NOVELAS?|INFANTIL|KIDS|DESENHOS?|ANIMES?)\\b");

    private static final Pattern SPORTS_GROUP = Pattern.compile(
            "\\b(?:ESPORTES?|SPORTS?|FUTEBOL|PPV|PAY\\s*PER\\s*VIEW|EVENTOS?|AO\\s+VIVO|LUTA|LUTAS|UFC|NBA|PREMIERE|SPORTV|ESPN|COMBATE|BANDSPORTS|STREAMING|CAZE)\\b"
    );
    private static final Pattern MOVIE_GROUP = Pattern.compile(
            "\\b(?:FILMES?|CINE|TELECINE|HBO|SERIES?|NOVELAS?|VARIEDADES?)\\b"
    );

    private static final Pattern PREFERRED_SP_NAC = Pattern.compile("\\b(?:SP|SAO\\s+PAULO|NACIONAL)\\b");
    private static final Pattern PREFERRED_RJ = Pattern.compile("\\b(?:RJ|RIO\\s+DE\\s+JANEIRO|REDE)\\b");
    private static final Pattern MINOR_AFFILIATE = Pattern.compile(
            "\\b(?:RPC|RBS|EPTV|NSC|INTER\\s*TV|VERDES\\s*MARES|MIRANTE|LIBERAL|ANHANGUERA|"
                    + "CENTRO\\s+AMERICA|MORENA|AMAZONICA|REDE\\s+BAHIA|TV\\s+BAHIA|TV\\s+TEM|VANGUARDA|"
                    + "TV\\s+DIARIO|INTEGRACAO|TV\\s+TRIBUNA|TV\\s+SERGIPE|CABO\\s+BRANCO|ASA\\s+BRANCA|"
                    + "TV\\s+CLUBE|FRONTEIRA|TV\\s+PARANAIBA|TV\\s+ITAPOAN|TV\\s+GAZETA|TV\\s+MIRIM)\\b"
    );

    // Padrões específicos de redes brasileiras
    private static final Pattern RE_ESPN_NUM = Pattern.compile("\\bESPN(?:\\s+BRASIL)?\\s+([1-9]|EXTRA)\\b");
    private static final Pattern RE_SPORTV_NUM = Pattern.compile("\\bSPORTV\\s+([1-9]|EXTRA)\\b");
    private static final Pattern RE_PREMIERE_NUM = Pattern.compile("\\bPREMIERE\\s+([1-9])\\b");
    private static final Pattern RE_MAX_NOISE = Pattern.compile("\\b(?:CINEMAX|MAX\\s*PRIME|MAX\\s*UP|TELECINE|MEGAMAX|MULTIMAX|IMAX)\\b");
    private static final Pattern RE_DISNEY_NOISE = Pattern.compile("\\bDISNEY\\s+(?:CHANNEL|JR|JUNIOR|XD)\\b");

    private static final Map<String, List<String>> TEAM_ALIASES = new HashMap<>();
    static {
        addAlias("FLAMENGO", "FLA", "MENGAO", "CRF");
        addAlias("PALMEIRAS", "PAL", "VERDAO", "SEP");
        addAlias("CORINTHIANS", "COR", "TIMAO", "SCCP");
        addAlias("SAO PAULO", "SPFC", "TRICOLOR PAULISTA");
        addAlias("ATLETICO MG", "ATLETICO MINEIRO", "CAM", "GALO");
        addAlias("ATHLETICO PR", "ATHLETICO PARANAENSE", "CAP", "FURACAO");
        addAlias("BOTAFOGO", "BOT", "FOGAO", "BFR");
        addAlias("FLUMINENSE", "FLU", "FFC");
        addAlias("VASCO", "VASCO DA GAMA", "VAS", "CRVG");
        addAlias("GREMIO", "GRE", "FBPA");
        addAlias("INTERNACIONAL", "INTER", "COLORADO", "SCI");
        addAlias("CRUZEIRO", "CRU", "RAPOSA");
        addAlias("BAHIA", "BAH", "ECB");
        addAlias("FORTALEZA", "FOR", "FEC");
        addAlias("SANTOS", "SAN", "PEIXE");
        addAlias("BRAGANTINO", "RB BRAGANTINO", "RED BULL BRAGANTINO");
        addAlias("REAL MADRID", "RMA", "REAL");
        addAlias("BARCELONA", "BARCA", "FCB");
        addAlias("MANCHESTER CITY", "MAN CITY", "MCI", "CITY");
        addAlias("MANCHESTER UNITED", "MAN UNITED", "MAN UTD", "MUN");
        addAlias("LIVERPOOL", "LIV", "LFC");
        addAlias("ARSENAL", "ARS");
        addAlias("CHELSEA", "CHE");
        addAlias("PSG", "PARIS SAINT GERMAIN", "PARIS SG");
        addAlias("BAYERN", "BAYERN MUNICH", "BAYERN DE MUNIQUE", "BAYERN MUNCHEN");
        addAlias("INTER MILAN", "INTERNAZIONALE", "INTER DE MILAO");
        addAlias("LAKERS", "LA LAKERS", "LOS ANGELES LAKERS", "LAL");
        addAlias("CELTICS", "BOSTON CELTICS", "BOS");
        addAlias("WARRIORS", "GOLDEN STATE WARRIORS", "GSW");
    }

    private static void addAlias(String canonical, String... aliases) {
        List<String> list = new ArrayList<>();
        list.add(canonical);
        list.addAll(Arrays.asList(aliases));
        TEAM_ALIASES.put(canonical, list);
        for (String a : aliases) {
            if (a.length() >= 4 && !TEAM_ALIASES.containsKey(a)) {
                TEAM_ALIASES.put(a, list);
            }
        }
    }

    public static final class IndexedChannel {
        public final ChannelGrouper.GroupedChannel ref;
        public final String displayName;
        public final String groupName;
        public final String normFull;
        public final String core;
        public final Set<String> tokens;
        public final int qualityDelta;
        public final int noisePenalty;
        public final boolean isSportsGroup;
        public final boolean isMovieGroup;

        public IndexedChannel(ChannelGrouper.GroupedChannel gc) {
            this.ref = gc;
            this.displayName = gc.displayName != null ? gc.displayName : "";
            String rawName = (gc.primary != null && gc.primary.name != null) ? gc.primary.name : this.displayName;
            this.groupName = (gc.primary != null && gc.primary.grp != null) ? gc.primary.grp : "";
            String sum = gc.summary != null ? gc.summary : "";

            String normName = normalizeRaw(rawName + " " + sum);
            String gNorm = normalizeRaw(this.groupName);
            this.normFull = normName;

            int q = 0;
            if (Q_4K.matcher(normName).find()) q += 6;
            else if (Q_FHD.matcher(normName).find()) q += 4;
            else if (Q_HD.matcher(normName).find()) q += 2;
            else if (Q_SD.matcher(normName).find()) q -= 2;
            if (Q_H265.matcher(normName).find()) q += 1;
            if (BACKUP.matcher(normalizeRaw(this.displayName)).find()) q -= 3;
            this.qualityDelta = q;

            String c = normalizeRaw(this.displayName);
            c = STRIP_TAGS.matcher(c).replaceAll(" ");
            c = NUM_ZERO.matcher(c).replaceAll("$1");
            c = MULTI_SPACE.matcher(c).replaceAll(" ").trim();
            this.core = c;
            this.tokens = c.isEmpty() ? Collections.emptySet() : new HashSet<>(Arrays.asList(c.split(" ")));

            this.isSportsGroup = SPORTS_GROUP.matcher(gNorm).find()
                    || c.contains("PPV") || c.contains("ESPORTE") || c.contains("PREMIERE")
                    || c.contains("SPORTV") || c.contains("ESPN") || c.contains("COMBATE")
                    || c.contains("CAZE") || c.contains("UFC") || c.contains("NBA");
            this.isMovieGroup = !this.isSportsGroup && MOVIE_GROUP.matcher(gNorm).find();

            int np = 0;
            if (NOISE_24H.matcher(normName).find() || NOISE_24H.matcher(gNorm).find()) np -= 80;
            if (NOISE_RADIO.matcher(normName).find() || gNorm.contains("RADIO")) np -= 90;
            if (NOISE_NEWS.matcher(normName).find() || gNorm.contains("NOTICIA")) np -= 70;
            if (NOISE_OTHER.matcher(normName).find()) np -= 80;
            this.noisePenalty = np;
        }
    }

    public static final class MatchResult {
        public final ChannelGrouper.GroupedChannel channel;
        public final int score;
        public final String badge;
        public final String reason;

        public MatchResult(ChannelGrouper.GroupedChannel channel, int score, String badge, String reason) {
            this.channel = channel;
            this.score = score;
            this.badge = badge;
            this.reason = reason;
        }
    }

    public static List<IndexedChannel> indexGroupedChannels(List<ChannelGrouper.GroupedChannel> raw) {
        if (raw == null || raw.isEmpty()) return Collections.emptyList();
        List<IndexedChannel> out = new ArrayList<>(raw.size());
        for (ChannelGrouper.GroupedChannel gc : raw) {
            if (gc == null || gc.primary == null || gc.primary.url == null || gc.primary.url.isEmpty()) continue;
            out.add(new IndexedChannel(gc));
        }
        return out;
    }

    public static List<MatchResult> matchForMatch(SportsGuideHelper.Match m, List<IndexedChannel> indexed, int maxResults) {
        if (m == null || indexed == null || indexed.isEmpty()) return Collections.emptyList();

        List<String> targetChannels = SportsGuideHelper.resolveSmartChannels(m);
        boolean isSuggestedFallback = (m.channels == null || m.channels.isEmpty());
        Set<String> homeTokens = expandTeamVariants(m.home);
        Set<String> awayTokens = expandTeamVariants(m.away);
        String sportLow = m.sport != null ? m.sport.toLowerCase(Locale.ROOT) : "futebol";
        String leagueNorm = normalizeRaw(m.league);

        List<MatchResult> hits = new ArrayList<>();
        for (IndexedChannel ch : indexed) {
            if (ch.noisePenalty <= -70) continue;

            boolean hasHome = matchesAnyPhrase(ch.core, homeTokens);
            boolean hasAway = matchesAnyPhrase(ch.core, awayTokens);
            boolean bothTeams = hasHome && hasAway && !homeTokens.isEmpty() && !awayTokens.isEmpty();

            int bestNetScore = 0;
            String bestNetName = "";
            for (String apiNet : targetChannels) {
                int ns = scoreCanonicalNetwork(apiNet, ch, bothTeams, hasHome, hasAway);
                if (isSuggestedFallback && ns >= TIER1_EXACT_BASE) {
                    ns = 76; // Sugestão inteligente não se passa por confirmação oficial da API
                }
                if (ns > bestNetScore) {
                    bestNetScore = ns;
                    bestNetName = apiNet;
                }
            }

            int score = 0;
            String badge = BADGE_FALLBACK;
            String reason = "";

            if (bothTeams) {
                // Tier 0: Transmissão direta dedicada ao confronto (ex: PPV 01 Flamengo x Palmeiras)
                score = SUPER_MATCH_BASE;
                if (bestNetScore >= 88) score += 10;
                if (PPV_HINT.matcher(ch.core).find()) score += 6;
                score += ch.qualityDelta + ch.noisePenalty;
                badge = BADGE_DIRECT;
                reason = "Confronto direto no canal";
            } else if (bestNetScore >= 88) {
                // Tier 1: Canal Oficial exato
                score = bestNetScore + ch.qualityDelta + ch.noisePenalty;
                if (hasHome || hasAway) score += 6;
                badge = BADGE_OFFICIAL;
                reason = bestNetName;
            } else if (bestNetScore >= 50) {
                // Tier 2: Alias de streaming / PPV / canal alternativo
                score = bestNetScore + ch.qualityDelta + ch.noisePenalty;
                if (hasHome || hasAway) score += 8;
                badge = BADGE_FALLBACK;
                reason = bestNetName;
            } else if ((hasHome || hasAway) && ch.isSportsGroup) {
                // Tier 3: Fallback por time dentro da grade de esportes
                score = TIER3_FALLBACK_BASE + 14 + (ch.isSportsGroup ? 10 : 0) + ch.qualityDelta + ch.noisePenalty;
                badge = BADGE_FALLBACK;
                reason = "Time localizado na grade";
            } else if (isSuggestedFallback && ch.isSportsGroup) {
                int lgScore = scoreLeagueFallback(sportLow, leagueNorm, ch);
                if (lgScore > 0) {
                    score = lgScore + ch.qualityDelta + ch.noisePenalty;
                    badge = BADGE_FALLBACK;
                    reason = "Grade esportiva sugerida";
                }
            }

            if (score >= MIN_SCORE) {
                hits.add(new MatchResult(ch.ref, score, badge, reason));
            }
        }

        Collections.sort(hits, (a, b) -> {
            if (b.score != a.score) return Integer.compare(b.score, a.score);
            return a.channel.displayName.compareToIgnoreCase(b.channel.displayName);
        });

        if (hits.size() > maxResults) {
            return new ArrayList<>(hits.subList(0, maxResults));
        }
        return hits;
    }

    public static List<MatchResult> matchForNetwork(String networkName, List<IndexedChannel> indexed, int maxResults) {
        if (networkName == null || networkName.trim().isEmpty() || indexed == null || indexed.isEmpty()) {
            return Collections.emptyList();
        }
        List<MatchResult> hits = new ArrayList<>();
        for (IndexedChannel ch : indexed) {
            if (ch.noisePenalty <= -70) continue;
            int ns = scoreCanonicalNetwork(networkName, ch, false, false, false);
            if (ns <= 0) continue;
            int score = ns + ch.qualityDelta + ch.noisePenalty;
            if (score >= MIN_SCORE) {
                String badge = ns >= 88 ? BADGE_OFFICIAL : BADGE_FALLBACK;
                hits.add(new MatchResult(ch.ref, score, badge, networkName));
            }
        }
        Collections.sort(hits, (a, b) -> {
            if (b.score != a.score) return Integer.compare(b.score, a.score);
            return a.channel.displayName.compareToIgnoreCase(b.channel.displayName);
        });
        if (hits.size() > maxResults) {
            return new ArrayList<>(hits.subList(0, maxResults));
        }
        return hits;
    }

    private static int scoreLeagueFallback(String sportLow, String leagueNorm, IndexedChannel ch) {
        String c = ch.core;
        if (sportLow.contains("luta") || leagueNorm.contains("UFC") || leagueNorm.contains("MMA")) {
            if (containsPhrase(c, "FIGHT PASS") || containsPhrase(c, "COMBATE") || containsPhrase(c, "UFC")) return 74;
        }
        if (sportLow.contains("basquete") || leagueNorm.contains("NBA")) {
            if (containsPhrase(c, "LEAGUE PASS") || containsPhrase(c, "NBA")) return 74;
        }
        if (leagueNorm.contains("BRASILEIRAO") || leagueNorm.contains("COPA DO BRASIL")) {
            if (containsPhrase(c, "PREMIERE") || containsPhrase(c, "SPORTV")) return 56;
        }
        if (leagueNorm.contains("LIBERTADORES") || leagueNorm.contains("CHAMPIONS") || leagueNorm.contains("PREMIER LEAGUE")) {
            if (containsPhrase(c, "ESPN") || containsPhrase(c, "TNT SPORTS")) return 56;
        }
        return 0;
    }

    private static int scoreCanonicalNetwork(String apiChannel, IndexedChannel ch,
                                             boolean bothTeams, boolean hasHome, boolean hasAway) {
        String net = normalizeRaw(apiChannel);
        if (net.isEmpty()) return 0;
        String c = ch.core;
        if (c.isEmpty()) return 0;

        // 1) ESPN (exato por número: ESPN != ESPN 2/3/4/5/6)
        if (net.startsWith("ESPN")) {
            if (!ch.tokens.contains("ESPN")) return 0;
            String wantNum = extractNumberToken(RE_ESPN_NUM, net);
            String hasNum = extractNumberToken(RE_ESPN_NUM, c);
            if (wantNum == null || "1".equals(wantNum)) {
                if (hasNum == null || "1".equals(hasNum)) return TIER1_EXACT_BASE;
                return TIER1_EXACT_BASE + WRONG_NUM_PENALTY;
            } else {
                if (wantNum.equals(hasNum)) return TIER1_EXACT_BASE;
                return TIER1_EXACT_BASE + WRONG_NUM_PENALTY;
            }
        }

        // 2) SporTV (exato por número)
        if (net.startsWith("SPORTV") || net.startsWith("SPORT TV")) {
            if (!ch.tokens.contains("SPORTV")) return 0;
            String wantNum = extractNumberToken(RE_SPORTV_NUM, net.replace("SPORT TV", "SPORTV"));
            String hasNum = extractNumberToken(RE_SPORTV_NUM, c);
            if (wantNum == null || "1".equals(wantNum)) {
                if (hasNum == null || "1".equals(hasNum)) return TIER1_EXACT_BASE;
                return TIER1_EXACT_BASE + WRONG_NUM_PENALTY;
            } else {
                if (wantNum.equals(hasNum)) return TIER1_EXACT_BASE;
                return TIER1_EXACT_BASE + WRONG_NUM_PENALTY;
            }
        }

        // 3) Premiere (exato por número + Clubes/FC)
        if (net.startsWith("PREMIERE")) {
            if (!ch.tokens.contains("PREMIERE")) return 0;
            String wantNum = extractNumberToken(RE_PREMIERE_NUM, net);
            String hasNum = extractNumberToken(RE_PREMIERE_NUM, c);
            if (wantNum == null || "1".equals(wantNum)) {
                if (hasNum == null || "1".equals(hasNum)) {
                    return (c.contains("CLUBES") || ch.tokens.contains("FC")) ? TIER1_CLUBES_BASE : TIER1_EXACT_BASE;
                }
                return TIER1_EXACT_BASE + WRONG_NUM_PENALTY;
            } else {
                if (wantNum.equals(hasNum)) return TIER1_EXACT_BASE;
                return TIER1_EXACT_BASE + WRONG_NUM_PENALTY;
            }
        }

        // 4) TNT Sports (bloqueia TNT filmes)
        if (net.contains("TNT")) {
            if (containsPhrase(c, "TNT SPORTS") || containsPhrase(c, "TNT SPORT")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "ESTADIO TNT") || containsPhrase(c, "ESPORTE INTERATIVO")) return 80;
            if (ch.tokens.contains("TNT") && ch.isSportsGroup) return 60;
            return 0;
        }

        // 5) Max / HBO Max (bloqueia Cinemax, MaxPrime, Telecine, HBO Max filmes)
        if (net.equals("MAX") || net.equals("HBO MAX")) {
            if (RE_MAX_NOISE.matcher(c).find()) return 0;
            if (c.matches("^MAX(?:\\s+(?:[1-9]|ESPORTES?|EVENTOS?|AO\\s+VIVO))?$")) return TIER1_EXACT_BASE;
            if (c.matches("^HBO\\s+MAX\\s+(?:[1-9]|ESPORTES?|EVENTOS?|AO\\s+VIVO)$")) return TIER1_HBOMAX_BASE;
            if (containsPhrase(c, "MAX") && ch.isSportsGroup && !ch.isMovieGroup) return 72;
            return 0;
        }

        // 6) Globo (prioriza SP/Nacional/RJ e rebaixa afiliadas locais; bloqueia GloboNews)
        if (net.contains("GLOBO")) {
            if (!ch.tokens.contains("GLOBO")) return 0;
            if (c.contains("GLOBONEWS") || c.contains("GLOBOPLAY")) return 0;
            int bonus = 0;
            if (PREFERRED_SP_NAC.matcher(c).find()) bonus = 4;
            else if (PREFERRED_RJ.matcher(c).find() || c.equals("GLOBO") || c.equals("TV GLOBO") || c.equals("REDE GLOBO")) bonus = 2;
            else if (MINOR_AFFILIATE.matcher(c).find()) bonus = -12;
            else bonus = -6;
            return TIER1_EXACT_BASE + bonus;
        }

        // 7) BandSports vs Band
        if (net.contains("BANDSPORTS") || net.contains("BAND SPORTS")) {
            if (containsPhrase(c, "BANDSPORTS") || containsPhrase(c, "BAND SPORTS") || containsPhrase(c, "BAND SPORT")) {
                return TIER1_EXACT_BASE;
            }
            return 0;
        }
        if (net.equals("BAND") || net.contains("BANDEIRANTES")) {
            if (c.contains("BANDSPORTS") || c.contains("BANDNEWS") || c.contains("BAND SPORT")) return 0;
            if (ch.tokens.contains("BAND") || ch.tokens.contains("BANDEIRANTES")) {
                int bonus = PREFERRED_SP_NAC.matcher(c).find() ? 2 : (MINOR_AFFILIATE.matcher(c).find() ? -8 : 0);
                return TIER1_EXACT_BASE + bonus;
            }
            return 0;
        }

        // 8) SBT / Record
        if (net.equals("SBT")) {
            return ch.tokens.contains("SBT") ? TIER1_EXACT_BASE : 0;
        }
        if (net.equals("RECORD") || net.equals("RECORD TV")) {
            return ch.tokens.contains("RECORD") ? TIER1_EXACT_BASE : 0;
        }

        // 9) CazéTV / YouTube
        if (net.contains("CAZE")) {
            if (containsPhrase(c, "CAZETV") || containsPhrase(c, "CAZE TV") || ch.tokens.contains("CAZE")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "JOGOS AO VIVO") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 56;
            return 0;
        }
        if (net.contains("YOUTUBE")) {
            if (containsPhrase(c, "YOUTUBE") || containsPhrase(c, "YT LIVE")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "CAZETV") || containsPhrase(c, "CAZE TV") || containsPhrase(c, "GOAT")) return 66;
            if (containsPhrase(c, "JOGOS AO VIVO") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 54;
            return 0;
        }

        // 10) Prime Video
        if (net.contains("PRIME VIDEO") || net.equals("AMAZON PRIME")) {
            if (containsPhrase(c, "PRIME VIDEO") || containsPhrase(c, "AMAZON PRIME")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "PRIME ESPORTES") || containsPhrase(c, "AMAZON ESPORTES")) return 80;
            if (ch.tokens.contains("PPV") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 52;
            return 0;
        }

        // 11) Paramount+
        if (net.contains("PARAMOUNT")) {
            if (containsPhrase(c, "PARAMOUNT NETWORK") && !ch.isSportsGroup) return 0;
            if (containsPhrase(c, "PARAMOUNT PLUS") || (ch.tokens.contains("PARAMOUNT") && ch.isSportsGroup)) return TIER1_EXACT_BASE;
            if (ch.tokens.contains("PPV") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 52;
            return 0;
        }

        // 12) Disney+ / Star+
        if (net.contains("DISNEY") || net.contains("STAR PLUS")) {
            if (RE_DISNEY_NOISE.matcher(c).find()) return 0;
            if (containsPhrase(c, "DISNEY PLUS") || containsPhrase(c, "STAR PLUS")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "DISNEY ESPORTES") || containsPhrase(c, "STAR ESPORTES")) return 78;
            if (ch.tokens.contains("ESPN") && extractNumberToken(RE_ESPN_NUM, c) == null) return 62;
            return 0;
        }

        // 13) UFC Fight Pass / Combate
        if (net.contains("FIGHT PASS") || net.equals("UFC")) {
            if (containsPhrase(c, "FIGHT PASS")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "COMBATE")) return 80;
            if (ch.tokens.contains("UFC") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 76;
            if (ch.tokens.contains("PPV") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 54;
            return 0;
        }
        if (net.contains("COMBATE")) {
            if (containsPhrase(c, "COMBATE")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "FIGHT PASS")) return 78;
            return 0;
        }

        // 14) NBA League Pass / NBA
        if (net.contains("NBA")) {
            if (containsPhrase(c, "LEAGUE PASS") || containsPhrase(c, "NBA LP")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "NBA TV") || ch.tokens.contains("NBA")) return 78;
            if (ch.tokens.contains("PPV") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 52;
            return 0;
        }

        // 15) Canal GOAT / Nosso Futebol / DAZN
        if (net.contains("GOAT")) {
            if (ch.tokens.contains("GOAT")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "JOGOS AO VIVO") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 54;
            return 0;
        }
        if (net.contains("NOSSO FUTEBOL")) {
            if (containsPhrase(c, "NOSSO FUTEBOL")) return TIER1_EXACT_BASE;
            if (containsPhrase(c, "FUTEBOL AO VIVO") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 64;
            return 0;
        }
        if (net.contains("DAZN")) {
            if (ch.tokens.contains("DAZN")) return TIER1_EXACT_BASE;
            if (ch.tokens.contains("PPV") && isGenericPpvAllowed(c, bothTeams, hasHome, hasAway)) return 52;
            return 0;
        }

        // 16) Match genérico por limite de palavra
        if (net.length() >= 3 && containsPhrase(c, net)) {
            return ch.isSportsGroup ? 92 : 76;
        }
        return 0;
    }

    private static String extractNumberToken(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static Set<String> expandTeamVariants(String rawTeam) {
        Set<String> out = new LinkedHashSet<>();
        String n = normalizeRaw(rawTeam);
        if (n.length() < 3) return out;
        out.add(n);
        List<String> aliases = TEAM_ALIASES.get(n);
        if (aliases != null) out.addAll(aliases);
        // Também tenta mapear por substring longa de clubes conhecidos
        for (Map.Entry<String, List<String>> e : TEAM_ALIASES.entrySet()) {
            if (e.getKey().length() >= 5 && (n.contains(e.getKey()) || e.getKey().contains(n))) {
                out.addAll(e.getValue());
                break;
            }
        }
        return out;
    }

    private static boolean matchesAnyPhrase(String core, Set<String> variants) {
        if (core.isEmpty() || variants.isEmpty()) return false;
        for (String v : variants) {
            if (v.length() >= 3 && containsPhrase(core, v)) return true;
        }
        return false;
    }

    public static boolean isGenericPpvAllowed(String core, boolean bothTeams, boolean hasHome, boolean hasAway) {
        return bothTeams || !OTHER_MATCH_VS.matcher(core).find() || hasHome || hasAway;
    }

    public static boolean containsPhrase(String haystack, String phrase) {
        if (haystack == null || phrase == null || haystack.isEmpty() || phrase.isEmpty()) return false;
        int idx = haystack.indexOf(phrase);
        while (idx >= 0) {
            boolean startOk = (idx == 0) || (haystack.charAt(idx - 1) == ' ');
            int end = idx + phrase.length();
            boolean endOk = (end == haystack.length()) || (haystack.charAt(end) == ' ');
            if (startOk && endOk) return true;
            idx = haystack.indexOf(phrase, idx + 1);
        }
        return false;
    }

    public static String normalizeRaw(String s) {
        if (s == null || s.isEmpty()) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD);
        n = DIACRITICS.matcher(n).replaceAll("").toUpperCase(Locale.ROOT);
        n = n.replace("+", " PLUS ").replace("&", " E ");
        n = NON_ALNUM.matcher(n).replaceAll(" ");
        return MULTI_SPACE.matcher(n).replaceAll(" ").trim();
    }
}
