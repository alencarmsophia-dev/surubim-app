package app.surubim.player;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.ref.SoftReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Busca Inteligente Suave, Expansao de Franquias & Anti-Ruido em 4 Camadas (R$ 0):
 *  - T1 (Exato / Prefixo / Frase em borda / Todos os tokens exatos): sempre em #1,
 *    comparando tambem o titulo limpo (sem [4K]/(2021)/DUB) para igualdade entre Filmes e Series.
 *  - T2 (Fonetica Suave PT-BR/EN — somente Filmes/Series quando T1 global < 3).
 *  - T3 (Damerau-Levenshtein Adaptativo — somente Filmes/Series quando T1 global < 3).
 *  - T4 (Expansao Inteligente de Franquia/Saga — somente Filmes/Series):
 *    ao buscar um titulo especifico (ex: "Homem-Aranha: Sem Volta Para Casa"), coloca
 *    o titulo pesquisado em #1 e preenche abaixo outros titulos da mesma saga/franquia
 *    com teto global rigido de 18 itens VOD (aplicado APOS filtro Kids/Adulto).
 *  - Camada TMDB (sob demanda gratuita): acionada quando exactVodCount == 0.
 */
public final class SmartSearchHelper {

    public static final int TIER_NONE      = 0;
    public static final int TIER_EXACT     = 1;
    public static final int TIER_PHONETIC  = 2;
    public static final int TIER_FUZZY     = 3;
    public static final int TIER_FRANCHISE = 4;

    public interface ItemFilter {
        boolean accept(CatalogDb.Item item);
    }

    public static final class SearchResult {
        public final List<CatalogDb.Item> items;
        public final int exactVodCount;
        public final int phoneticVodCount;
        public final int fuzzyVodCount;
        public final int franchiseVodCount;

        public SearchResult(List<CatalogDb.Item> items, int exactVodCount, int phoneticVodCount, int fuzzyVodCount) {
            this(items, exactVodCount, phoneticVodCount, fuzzyVodCount, 0);
        }

        public SearchResult(List<CatalogDb.Item> items, int exactVodCount, int phoneticVodCount,
                            int fuzzyVodCount, int franchiseVodCount) {
            this.items = items != null ? items : Collections.emptyList();
            this.exactVodCount = exactVodCount;
            this.phoneticVodCount = phoneticVodCount;
            this.fuzzyVodCount = fuzzyVodCount;
            this.franchiseVodCount = franchiseVodCount;
        }
    }

    private static final String[] TMDB_KEYS = new String[] {
            "1924847c6443ccece618e3d11fd1157c",
            "2e4bd757fb3c9abfc765e99a37fd8cec",
            "b95bdc9e0ea55b5e22569d1caf0a47c9"
    };
    private static final String PREF_BACKOFF = "sb_smart_tmdb_backoff_until";
    private static final Pattern DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern DEDUP_BRACKETS = Pattern.compile("\\[[^\\]]*\\]|\\([^)]*\\)");
    private static final Pattern DEDUP_NOISE = Pattern.compile("(?i)\\b(4k|8k|uhd|fhd|hd|sd|h265|h264|hevc|dublado|dub|legendado|leg|dual|audio|nacional|completo|cam|hdcam|ts|telesync|webrip|bluray|cinema|lancamento|qualidade|ptbr|br|19\\d{2}|20[0-3]\\d)\\b");
    private static final Pattern LOW_QUAL = Pattern.compile("(?i)\\b(cam|hdcam|ts|telesync|cinema|qualidade)\\b");
    private static final Pattern HIGH_QUAL = Pattern.compile("(?i)\\b(4k|uhd|fhd|1080)\\b");

    private static final Pattern FRANCHISE_SEP = Pattern.compile("\\s*(?::|\\s[-\\u2013\\u2014]\\s|\\|)\\s*");
    private static final Pattern FRANCHISE_SEQUEL = Pattern.compile(
            "(?i)\\s+(?:\\d+|ii|iii|iv|v|vi|vii|viii|ix|x|parte|part|capitulo|chapter|vol\\.?|volume|temporada|season)\\b.*$"
    );

    private static final int MAX_GENTLE_RESULTS      = 12;
    private static final int MAX_PURE_FUZZY_RESULTS  = 8;
    private static final int MAX_FRANCHISE_TOTAL_VOD = 18; // Faixa 15-20 solicitada

    private static final Map<String, String> ROMAN_MAP = new HashMap<>();
    private static final Set<String> STOP_WORDS = new HashSet<>();
    private static final Set<String> GENERIC_SINGLE_BLOCKLIST = new HashSet<>();

    static {
        ROMAN_MAP.put("i", "1");   ROMAN_MAP.put("ii", "2");   ROMAN_MAP.put("iii", "3");
        ROMAN_MAP.put("iv", "4");  ROMAN_MAP.put("v", "5");    ROMAN_MAP.put("vi", "6");
        ROMAN_MAP.put("vii", "7"); ROMAN_MAP.put("viii", "8"); ROMAN_MAP.put("ix", "9");
        ROMAN_MAP.put("x", "10");  ROMAN_MAP.put("xi", "11");  ROMAN_MAP.put("xii", "12");
        ROMAN_MAP.put("xiii", "13"); ROMAN_MAP.put("xiv", "14"); ROMAN_MAP.put("xv", "15");
        ROMAN_MAP.put("xvi", "16"); ROMAN_MAP.put("xvii", "17"); ROMAN_MAP.put("xviii", "18");
        ROMAN_MAP.put("xix", "19"); ROMAN_MAP.put("xx", "20");

        Collections.addAll(STOP_WORDS,
                "o", "a", "os", "as", "de", "da", "do", "das", "dos", "e", "em",
                "no", "na", "um", "uma", "para", "pra", "por", "com",
                "the", "of", "and", "in", "to", "an"
        );

        Collections.addAll(GENERIC_SINGLE_BLOCKLIST,
                // PT-BR genericos
                "homem", "mulher", "amor", "vida", "noite", "dia", "mundo", "cidade",
                "casa", "guerra", "tempo", "historia", "ultimo", "ultima", "novo", "nova",
                "grande", "super", "menino", "menina", "pai", "mae", "filho", "filha",
                "rei", "rainha", "terra", "fogo", "agua", "morte", "jogo", "jogos",
                "filme", "serie", "saga", "parte", "temporada",
                // EN genericos
                "dark", "dead", "star", "man", "king", "world", "love", "night",
                "black", "white", "red", "blue", "big", "little", "bad", "good",
                "fast", "last", "first", "house", "city", "time", "story", "war",
                "life", "day", "new", "great", "american", "secret", "movie", "collection"
        );
    }

    private static String canonicalDedupKey(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String nfd = Normalizer.normalize(raw, Normalizer.Form.NFD);
        String s = DIACRITICS.matcher(nfd).replaceAll("");
        s = DEDUP_BRACKETS.matcher(s).replaceAll(" ");
        s = DEDUP_NOISE.matcher(s).replaceAll(" ");
        s = NON_ALNUM.matcher(s.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
        if (s.isEmpty()) return normalize(raw);
        return joinSpace(tokenize(s, false));
    }

    private static int qualityRank(String raw) {
        if (raw == null) return 0;
        if (LOW_QUAL.matcher(raw).find()) return -20;
        if (HIGH_QUAL.matcher(raw).find()) return 10;
        return 6;
    }

    private static final class IndexEntry {
        final long id;
        final String rawName;
        final String norm;
        final String canon;
        final String cleanNorm;
        final String sigNorm;
        final String[] tokens;
        final String[] phonPrimary;
        final String[] phonSoftZs;

        IndexEntry(long id, String rawName, String norm, String canon, String cleanNorm,
                   String sigNorm, String[] tokens, String[] phonPrimary, String[] phonSoftZs) {
            this.id = id;
            this.rawName = rawName;
            this.norm = norm;
            this.canon = canon;
            this.cleanNorm = cleanNorm;
            this.sigNorm = sigNorm;
            this.tokens = tokens;
            this.phonPrimary = phonPrimary;
            this.phonSoftZs = phonSoftZs;
        }
    }

    private static final class CachedIndex {
        final int expectedCount;
        final List<IndexEntry> entries;

        CachedIndex(int expectedCount, List<IndexEntry> entries) {
            this.expectedCount = expectedCount;
            this.entries = entries;
        }
    }

    private static final class PreparedQuery {
        final String qNorm;
        final String qCanon;
        final String[] qTokens;
        final String[] qPhonPrimary;
        final String[] qPhonSoftZs;
        final int bonus;

        PreparedQuery(String qNorm, String qCanon, String[] qTokens,
                      String[] qPhonPrimary, String[] qPhonSoftZs, int bonus) {
            this.qNorm = qNorm;
            this.qCanon = qCanon;
            this.qTokens = qTokens;
            this.qPhonPrimary = qPhonPrimary;
            this.qPhonSoftZs = qPhonSoftZs;
            this.bonus = bonus;
        }
    }

    private static final class TypedScoredEntry implements Comparable<TypedScoredEntry> {
        final int type;
        final IndexEntry entry;
        final int score;
        final int tier;

        TypedScoredEntry(int type, IndexEntry entry, int score, int tier) {
            this.type = type;
            this.entry = entry;
            this.score = score;
            this.tier = tier;
        }

        @Override
        public int compareTo(TypedScoredEntry o) {
            if (this.tier != o.tier) return Integer.compare(this.tier, o.tier);
            if (o.score != this.score) return Integer.compare(o.score, this.score);
            int qa = qualityRank(this.entry.rawName), qb = qualityRank(o.entry.rawName);
            if (qb != qa) return Integer.compare(qb, qa);
            int la = this.entry.cleanNorm.length(), lb = o.entry.cleanNorm.length();
            if (la != lb) return Integer.compare(la, lb);
            return Integer.compare(this.type, o.type);
        }
    }

    private static final class FranchiseRoot {
        final String rootNorm;
        final String rootSig;

        FranchiseRoot(String rootNorm, String rootSig) {
            this.rootNorm = rootNorm;
            this.rootSig = rootSig;
        }
    }

    private static final Map<Integer, SoftReference<CachedIndex>> INDEX_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, List<String>> TMDB_ALIAS_CACHE = new ConcurrentHashMap<>();

    private SmartSearchHelper() {}

    public static void invalidateCache() {
        INDEX_CACHE.clear();
    }

    public static String normalize(String s) {
        if (s == null || s.isEmpty()) return "";
        String nfd = Normalizer.normalize(s, Normalizer.Form.NFD);
        String noAcc = DIACRITICS.matcher(nfd).replaceAll("").toLowerCase(Locale.ROOT);
        return NON_ALNUM.matcher(noAcc).replaceAll(" ").trim();
    }

    private static String canonToken(String t) {
        String r = ROMAN_MAP.get(t);
        return r != null ? r : t;
    }

    private static boolean isAllDigits(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static String phoneticFold(String tok, boolean softZs) {
        if (tok == null) return "";
        int n = tok.length();
        if (n <= 2 || isAllDigits(tok)) return tok;
        String s = tok.replace("ph", "f")
                      .replace("ck", "c")
                      .replace('y', 'i')
                      .replace('k', 'c');
        StringBuilder sb = new StringBuilder(s.length());
        char prev = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == prev && "tlpsrncmfb".indexOf(ch) >= 0) continue;
            sb.append(ch);
            prev = ch;
        }
        String out = sb.toString();
        if (softZs && out.length() >= 4) {
            out = out.replace('z', 's');
        }
        return out;
    }

    private static String[] foldTokens(String[] toks, boolean softZs) {
        String[] out = new String[toks.length];
        for (int i = 0; i < toks.length; i++) {
            out[i] = phoneticFold(toks[i], softZs);
        }
        return out;
    }

    private static String[] tokenize(String normStr, boolean dropStops) {
        if (normStr == null || normStr.isEmpty()) return new String[0];
        String[] parts = normStr.split(" ");
        List<String> all = new ArrayList<>(parts.length);
        for (String p : parts) {
            if (!p.isEmpty()) all.add(canonToken(p));
        }
        if (!dropStops || all.size() <= 1) {
            return all.toArray(new String[0]);
        }
        List<String> filt = new ArrayList<>(all.size());
        for (String t : all) {
            if (!STOP_WORDS.contains(t)) filt.add(t);
        }
        return (filt.isEmpty() ? all : filt).toArray(new String[0]);
    }

    private static String joinSpace(String[] arr) {
        if (arr.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(arr[i]);
        }
        return sb.toString();
    }

    private static boolean firstCharCompatible(String qt, String it) {
        if (qt.isEmpty() || it.isEmpty()) return false;
        char q0 = qt.charAt(0);
        char i0 = it.charAt(0);
        if (q0 == i0) return true;
        if (qt.length() >= 2 && it.length() >= 2 && q0 == it.charAt(1) && qt.charAt(1) == i0) {
            return true;
        }
        if ((q0 == 'k' && i0 == 'c') || (q0 == 'c' && i0 == 'k')) return true;
        if ((q0 == 'f' && it.startsWith("ph")) || (i0 == 'f' && qt.startsWith("ph"))) return true;
        if ((q0 == 'y' && i0 == 'i') || (q0 == 'i' && i0 == 'y')) return true;
        if ((q0 == 'z' && i0 == 's') || (q0 == 's' && i0 == 'z')) return true;
        return false;
    }

    // Damerau-Levenshtein limitado (dist <= 2) com fast-path O(n) para dist == 1
    private static int editDist(String a, String b, int maxDist, int[] p2, int[] p1, int[] cur) {
        int la = a.length(), lb = b.length();
        int diff = la - lb;
        if (diff > maxDist || diff < -maxDist) return maxDist + 1;
        if (a.equals(b)) return 0;
        if (la == 0) return lb;
        if (lb == 0) return la;

        if (maxDist == 1) {
            int i = 0, j = 0;
            while (i < la && j < lb && a.charAt(i) == b.charAt(j)) { i++; j++; }
            if (i == la || j == lb) return (la - i) + (lb - j);
            if (la == lb) {
                if (i + 1 < la && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i)) {
                    i += 2;
                    while (i < la && a.charAt(i) == b.charAt(i)) i++;
                    return i == la ? 1 : 2;
                }
                i++;
                while (i < la && a.charAt(i) == b.charAt(i)) i++;
                return i == la ? 1 : 2;
            }
            if (la > lb) i++; else j++;
            while (i < la && j < lb && a.charAt(i) == b.charAt(j)) { i++; j++; }
            return (i == la && j == lb) ? 1 : 2;
        }

        if (lb >= cur.length) return maxDist + 1;
        for (int j = 0; j <= lb; j++) p1[j] = j;
        for (int i = 1; i <= la; i++) {
            cur[0] = i;
            int rowMin = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= lb; j++) {
                int cost = (ca == b.charAt(j - 1)) ? 0 : 1;
                int del = p1[j] + 1;
                int ins = cur[j - 1] + 1;
                int sub = p1[j - 1] + cost;
                int v = Math.min(Math.min(del, ins), sub);
                if (i > 1 && j > 1 && ca == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    int tr = p2[j - 2] + 1;
                    if (tr < v) v = tr;
                }
                cur[j] = v;
                if (v < rowMin) rowMin = v;
            }
            if (rowMin > maxDist) return maxDist + 1;
            int[] tmp = p2; p2 = p1; p1 = cur; cur = tmp;
        }
        return p1[lb];
    }

    // ==================== EXTRACAO DE RAIZ DE FRANQUIA (T4) ====================

    private static String trimLeadingStops(String normPhrase) {
        if (normPhrase == null || normPhrase.isEmpty()) return "";
        String[] parts = normPhrase.split(" ");
        int start = 0;
        while (start < parts.length - 1 && STOP_WORDS.contains(parts[start])) start++;
        if (start == 0) return normPhrase;
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < parts.length; i++) {
            if (i > start) sb.append(' ');
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    private static boolean isValidFranchiseRoot(String[] sigToks) {
        if (sigToks == null || sigToks.length == 0) return false;
        if (sigToks.length >= 2) {
            int combined = 0;
            for (String t : sigToks) combined += t.length();
            return combined >= 7;
        }
        String tok = sigToks[0];
        return tok.length() >= 6 && !GENERIC_SINGLE_BLOCKLIST.contains(tok);
    }

    private static FranchiseRoot extractRootFromText(String rawText) {
        if (rawText == null || rawText.trim().isEmpty()) return null;
        String noBrackets = DEDUP_BRACKETS.matcher(rawText).replaceAll(" ").trim();
        String noAcc = DIACRITICS.matcher(Normalizer.normalize(noBrackets, Normalizer.Form.NFD)).replaceAll("");

        // S1: Separador explicito de subtitulo (":", " - ", " – ", "|") + S2 encadeado ("John Wick 4: Baba Yaga" -> "john wick")
        String[] sep = FRANCHISE_SEP.split(noAcc, 2);
        if (sep.length == 2 && !sep[0].trim().isEmpty()) {
            String pRaw = sep[0].trim();
            Matcher mSeq = FRANCHISE_SEQUEL.matcher(pRaw);
            if (mSeq.find() && mSeq.start() > 0) pRaw = pRaw.substring(0, mSeq.start()).trim();
            String pNorm = trimLeadingStops(normalize(pRaw));
            String[] sig = tokenize(pNorm, true);
            if (isValidFranchiseRoot(sig)) return new FranchiseRoot(pNorm, joinSpace(sig));
        }

        // S2: Fronteira de sequencia/numeracao ("Velozes e Furiosos 9", "Toy Story 3", "Duna Parte II")
        Matcher mSeq = FRANCHISE_SEQUEL.matcher(noAcc);
        if (mSeq.find() && mSeq.start() > 0) {
            String pRaw = noAcc.substring(0, mSeq.start()).trim();
            String pNorm = trimLeadingStops(normalize(pRaw));
            String[] sig = tokenize(pNorm, true);
            if (isValidFranchiseRoot(sig)) return new FranchiseRoot(pNorm, joinSpace(sig));
        }

        // S3: 3+ tokens significativos sem separador ("Harry Potter e a Pedra Filosofal" -> "harry potter")
        String normFull = trimLeadingStops(normalize(noAcc));
        String[] sigAll = tokenize(normFull, true);
        if (sigAll.length >= 3) {
            String[] first2 = new String[] { sigAll[0], sigAll[1] };
            if (isValidFranchiseRoot(first2)) {
                String p2 = first2[0] + " " + first2[1];
                return new FranchiseRoot(p2, p2);
            }
        }

        // S4: 1 ou 2 tokens significativos -> nunca trunca 2 para 1 (evita "A Vida Bela" -> "vida")
        if (isValidFranchiseRoot(sigAll)) return new FranchiseRoot(normFull, joinSpace(sigAll));
        return null;
    }

    private static FranchiseRoot extractFranchiseRoot(String rawQuery, String topMatchedRaw) {
        if (topMatchedRaw != null && !topMatchedRaw.isEmpty()) {
            FranchiseRoot r = extractRootFromText(topMatchedRaw);
            if (r != null) return r;
        }
        return extractRootFromText(rawQuery);
    }

    private static int wordBoundaryMatch(String text, String root) {
        if (text == null || root == null || text.isEmpty() || root.isEmpty()) return 0;
        int rlen = root.length();
        int tlen = text.length();
        if (text.startsWith(root) && (tlen == rlen || text.charAt(rlen) == ' ')) return 2;
        String needle = " " + root;
        int idx = text.indexOf(needle);
        while (idx >= 0) {
            int end = idx + needle.length();
            if (end == tlen || text.charAt(end) == ' ') return 1;
            idx = text.indexOf(needle, idx + 1);
        }
        return 0;
    }

    private static int matchFranchiseStrength(IndexEntry e, FranchiseRoot root) {
        int best = Math.max(
                wordBoundaryMatch(e.norm, root.rootNorm),
                wordBoundaryMatch(e.canon, root.rootNorm)
        );
        if (!root.rootSig.isEmpty()) {
            best = Math.max(best, wordBoundaryMatch(e.sigNorm, root.rootSig));
        }
        return best;
    }

    // ==================== PONTUACAO EM CAMADAS (T1 / T2 / T3) ====================

    private static int scoreEntryPacked(IndexEntry e, PreparedQuery pq, boolean allowGentle,
                                        int[] p2, int[] p1, int[] cur) {
        String sn = e.norm;
        if (sn.isEmpty()) return 0;
        String sc = e.canon;
        String clean = e.cleanNorm;
        int lenBonus = Math.max(0, 40 - Math.min(40, clean.length() >> 1));

        // --- TIER 1: Correspondencia direta (exata, prefixo, frase em borda) ---
        if (sn.equals(pq.qNorm) || sc.equals(pq.qCanon) || clean.equals(pq.qCanon) || clean.equals(pq.qNorm)) {
            return (TIER_EXACT << 20) | (1000 + lenBonus + pq.bonus);
        }
        if (sn.startsWith(pq.qNorm) || sc.startsWith(pq.qCanon) || clean.startsWith(pq.qCanon)) {
            return (TIER_EXACT << 20) | (900 + lenBonus + pq.bonus);
        }
        if (pq.qNorm.length() >= 3 && (sn.contains(" " + pq.qNorm) || sc.contains(" " + pq.qCanon))) {
            return (TIER_EXACT << 20) | (820 + lenBonus + pq.bonus);
        }

        // --- Correspondencia por tokens significativos ---
        String[] its = e.tokens;
        String[] qts = pq.qTokens;
        int qLen = qts.length;
        if (its.length == 0 || qLen == 0) return 0;

        int need = (qLen <= 4) ? qLen : (int) Math.ceil(0.80 * qLen);
        int matched = 0;
        int tokenPts = 0;
        int worstTier = TIER_EXACT;

        for (int qi = 0; qi < qLen; qi++) {
            String qt = qts[qi];
            int qtLen = qt.length();
            String qPh1 = pq.qPhonPrimary[qi];
            String qPh2 = pq.qPhonSoftZs[qi];

            int bestPts = 0;
            int bestTokTier = TIER_NONE;

            for (int ii = 0; ii < its.length; ii++) {
                String it = its[ii];
                int itLen = it.length();
                if (it.equals(qt)) {
                    bestPts = 100;
                    bestTokTier = TIER_EXACT;
                    break;
                }
                if (qtLen >= 3 && it.startsWith(qt) && (qtLen >= 4 || qtLen * 2 >= itLen)) {
                    if (86 > bestPts) {
                        bestPts = 86;
                        bestTokTier = TIER_EXACT;
                    }
                    continue;
                }
                if (!allowGentle) continue;

                // TIER 2: Fonetica suave PT-BR/EN
                if (qtLen >= 3 && itLen >= 3 && bestPts < 80) {
                    if (qPh1.equals(e.phonPrimary[ii])) {
                        int maxL = Math.max(qtLen, itLen);
                        int maxAllow = Math.min(3, maxL);
                        int rawD = editDist(qt, it, maxAllow, p2, p1, cur);
                        double sim = 1.0 - ((double) rawD / maxL);
                        if (rawD <= maxAllow && sim >= 0.65) {
                            bestPts = 80;
                            bestTokTier = TIER_PHONETIC;
                            continue;
                        }
                    }
                    if (qtLen >= 4 && itLen >= 4 && bestPts < 74 && qPh2.equals(e.phonSoftZs[ii])) {
                        int maxL = Math.max(qtLen, itLen);
                        int maxAllow = Math.min(3, maxL);
                        int rawD = editDist(qt, it, maxAllow, p2, p1, cur);
                        double sim = 1.0 - ((double) rawD / maxL);
                        if (rawD <= maxAllow && sim >= 0.70) {
                            bestPts = 74;
                            bestTokTier = TIER_PHONETIC;
                            continue;
                        }
                    }
                }

                // TIER 3: Damerau-Levenshtein adaptativo
                if (qtLen >= 4 && itLen >= 4 && bestPts < 68 && !isAllDigits(qt) && !isAllDigits(it)) {
                    int budget = (qtLen >= 7) ? 2 : 1;
                    int lenDiff = qtLen - itLen;
                    if (lenDiff > budget || lenDiff < -budget) continue;
                    if (!firstCharCompatible(qt, it)) continue;

                    int d = editDist(qt, it, budget, p2, p1, cur);
                    if (d <= budget) {
                        int maxL = Math.max(qtLen, itLen);
                        double sim = 1.0 - ((double) d / maxL);
                        double minSim = (qtLen == 4) ? 0.75 : 0.78;
                        if (sim >= minSim) {
                            int pts = (d == 1) ? 68 : 54;
                            if (pts > bestPts) {
                                bestPts = pts;
                                bestTokTier = TIER_FUZZY;
                            }
                        }
                    }
                }
            }

            if (bestPts > 0) {
                matched++;
                tokenPts += bestPts;
                if (bestTokTier > worstTier) worstTier = bestTokTier;
            } else if (matched + (qLen - 1 - qi) < need) {
                matched = 0;
                break;
            }
        }

        if (matched >= need) {
            float avg = (float) tokenPts / qLen;
            int base;
            if (worstTier == TIER_EXACT) {
                base = Math.round(avg * 6.5f) + (matched == qLen ? 80 : 0);
            } else if (worstTier == TIER_PHONETIC) {
                base = Math.round(avg * 5.6f) + (matched == qLen ? 50 : 0);
            } else {
                base = Math.round(avg * 4.8f) + (matched == qLen ? 40 : 0);
            }
            return (worstTier << 20) | (base + lenBonus + pq.bonus);
        }

        // Resgate suave de frase inteira (d == 1) para erros em palavra curta no fim (ex: "the last of uz")
        if (allowGentle && pq.qNorm.length() >= 8) {
            int ql = pq.qNorm.length();
            int sl = sn.length();
            if (Math.abs(ql - sl) <= 1) {
                int d = editDist(pq.qNorm, sn, 1, p2, p1, cur);
                if (d == 1) {
                    int maxL = Math.max(ql, sl);
                    if (1.0 - (1.0 / maxL) >= 0.85) {
                        return (TIER_FUZZY << 20) | (340 + lenBonus + pq.bonus);
                    }
                }
            }
        }

        return 0;
    }

    private static List<IndexEntry> getOrBuildIndex(CatalogDb db, int type) {
        int currentCount = db.countByType(type);
        SoftReference<CachedIndex> ref = INDEX_CACHE.get(type);
        CachedIndex cached = (ref != null) ? ref.get() : null;
        if (cached != null && cached.expectedCount == currentCount) {
            return cached.entries;
        }
        List<Object[]> rows = db.loadSearchIndexRows(type);
        List<IndexEntry> entries = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            long id = (Long) r[0];
            String rawName = (String) r[1];
            String n = normalize(rawName);
            String[] toks = tokenize(n, false);
            String[] sigToks = tokenize(n, true);
            String clean = canonicalDedupKey(rawName);
            String[] ph1 = foldTokens(toks, false);
            String[] ph2 = foldTokens(toks, true);
            entries.add(new IndexEntry(id, rawName, n, joinSpace(toks), clean, joinSpace(sigToks), toks, ph1, ph2));
        }
        INDEX_CACHE.put(type, new SoftReference<>(new CachedIndex(currentCount, entries)));
        return entries;
    }

    private static List<PreparedQuery> prepareQueries(List<String> queries) {
        List<PreparedQuery> pqs = new ArrayList<>(queries.size());
        for (int i = 0; i < queries.size(); i++) {
            String qn = normalize(queries.get(i));
            if (qn.length() < 2) continue;
            if (STOP_WORDS.contains(qn)) continue;
            String[] allToks = tokenize(qn, false);
            String[] qToks = tokenize(qn, true);
            if (qToks.length == 0) continue;
            pqs.add(new PreparedQuery(
                    qn,
                    joinSpace(allToks),
                    qToks,
                    foldTokens(qToks, false),
                    foldTokens(qToks, true),
                    i == 0 ? 120 : 0));
        }
        return pqs;
    }

    private static String entryIdentityKey(int type, IndexEntry e) {
        return type == 2 ? ("2:" + e.rawName) : (type + ":" + e.id);
    }

    private static String dedupKeyFor(int type, String rawName) {
        String dk = canonicalDedupKey(rawName);
        return dk.isEmpty() ? "" : (type + ":" + dk);
    }

    private static List<CatalogDb.Item> hydrateUnified(CatalogDb db, List<TypedScoredEntry> ordered) {
        if (ordered.isEmpty()) return Collections.emptyList();
        List<Long> movieIds = new ArrayList<>();
        List<String> seriesNames = new ArrayList<>();
        List<Long> liveIds = new ArrayList<>();

        for (TypedScoredEntry te : ordered) {
            if (te.type == 1) movieIds.add(te.entry.id);
            else if (te.type == 2) seriesNames.add(te.entry.rawName);
            else liveIds.add(te.entry.id);
        }

        Map<Long, CatalogDb.Item> movieMap = new HashMap<>();
        if (!movieIds.isEmpty()) {
            for (CatalogDb.Item it : db.fetchItemsByIds(1, movieIds)) {
                if (it != null) movieMap.put(it.id, it);
            }
        }
        Map<String, CatalogDb.Item> seriesMap = new HashMap<>();
        if (!seriesNames.isEmpty()) {
            for (CatalogDb.Item it : db.fetchSeriesByNames(seriesNames)) {
                if (it != null) {
                    String k = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                    if (k != null) seriesMap.put(k, it);
                }
            }
        }
        Map<Long, CatalogDb.Item> liveMap = new HashMap<>();
        if (!liveIds.isEmpty()) {
            for (CatalogDb.Item it : db.fetchItemsByIds(0, liveIds)) {
                if (it != null) liveMap.put(it.id, it);
            }
        }

        List<CatalogDb.Item> out = new ArrayList<>(ordered.size());
        for (TypedScoredEntry te : ordered) {
            CatalogDb.Item it = null;
            if (te.type == 1) it = movieMap.get(te.entry.id);
            else if (te.type == 2) it = seriesMap.get(te.entry.rawName);
            else it = liveMap.get(te.entry.id);
            if (it != null) out.add(it);
        }
        return out;
    }

    // ==================== MOTOR UNIFICADO CROSS-TYPE (FILMES + SERIES) ====================

    public static SearchResult searchAllDetailed(CatalogDb db, List<String> queries, int limit,
                                                 boolean allowGentleVod, boolean allowFranchiseVod,
                                                 ItemFilter itemFilter) {
        if (db == null || queries == null || queries.isEmpty() || limit <= 0) {
            return new SearchResult(Collections.emptyList(), 0, 0, 0, 0);
        }
        List<PreparedQuery> pqs = prepareQueries(queries);
        if (pqs.isEmpty()) {
            return new SearchResult(Collections.emptyList(), 0, 0, 0, 0);
        }

        List<IndexEntry> moviePool = getOrBuildIndex(db, 1);
        List<IndexEntry> seriesPool = getOrBuildIndex(db, 2);

        int[] p2 = new int[64];
        int[] p1 = new int[64];
        int[] cur = new int[64];

        // 1. TIER 1 global (Filmes + Series juntos)
        List<TypedScoredEntry> t1Vod = new ArrayList<>();
        Set<String> matchedIds = new HashSet<>();

        for (IndexEntry e : moviePool) {
            int best = 0;
            for (PreparedQuery pq : pqs) {
                int sc = scoreEntryPacked(e, pq, false, p2, p1, cur) & 0xFFFFF;
                if (sc > best) best = sc;
            }
            if (best > 0) {
                t1Vod.add(new TypedScoredEntry(1, e, best, TIER_EXACT));
                matchedIds.add(entryIdentityKey(1, e));
            }
        }
        for (IndexEntry e : seriesPool) {
            int best = 0;
            for (PreparedQuery pq : pqs) {
                int sc = scoreEntryPacked(e, pq, false, p2, p1, cur) & 0xFFFFF;
                if (sc > best) best = sc;
            }
            if (best > 0) {
                t1Vod.add(new TypedScoredEntry(2, e, best, TIER_EXACT));
                matchedIds.add(entryIdentityKey(2, e));
            }
        }
        Collections.sort(t1Vod);

        // 2. TIER 2 (Fonetica) + TIER 3 (Fuzzy suave) — apenas se T1 global VOD < 3
        List<TypedScoredEntry> gentleVod = new ArrayList<>();
        if (allowGentleVod && t1Vod.size() < 3) {
            for (int type = 1; type <= 2; type++) {
                List<IndexEntry> pool = (type == 1) ? moviePool : seriesPool;
                for (IndexEntry e : pool) {
                    if (matchedIds.contains(entryIdentityKey(type, e))) continue;
                    int bestTier = Integer.MAX_VALUE;
                    int bestScore = 0;
                    for (PreparedQuery pq : pqs) {
                        int packed = scoreEntryPacked(e, pq, true, p2, p1, cur);
                        if (packed == 0) continue;
                        int t = packed >>> 20;
                        int sc = packed & 0xFFFFF;
                        if (t < bestTier || (t == bestTier && sc > bestScore)) {
                            bestTier = t;
                            bestScore = sc;
                        }
                    }
                    if (bestScore > 0 && bestTier >= TIER_PHONETIC) {
                        gentleVod.add(new TypedScoredEntry(type, e, bestScore, bestTier));
                        matchedIds.add(entryIdentityKey(type, e));
                    }
                }
            }
            Collections.sort(gentleVod);
        }

        // 3. TIER 4 (Expansao Inteligente de Franquia/Saga — teto global de 18 itens VOD)
        List<TypedScoredEntry> franchiseVod = new ArrayList<>();
        boolean franchiseActive = false;
        if (allowFranchiseVod && t1Vod.size() < MAX_FRANCHISE_TOTAL_VOD) {
            String topRaw = !t1Vod.isEmpty() ? t1Vod.get(0).entry.rawName
                    : (!gentleVod.isEmpty() ? gentleVod.get(0).entry.rawName : null);
            FranchiseRoot root = extractFranchiseRoot(queries.get(0), topRaw);
            if (root != null) {
                for (int type = 1; type <= 2; type++) {
                    List<IndexEntry> pool = (type == 1) ? moviePool : seriesPool;
                    for (IndexEntry e : pool) {
                        if (matchedIds.contains(entryIdentityKey(type, e))) continue;
                        int strength = matchFranchiseStrength(e, root);
                        if (strength == 0) continue;
                        int lenBonus = Math.max(0, 40 - Math.min(40, e.cleanNorm.length() >> 1));
                        int sc = (strength == 2 ? 220 : 120) + lenBonus;
                        franchiseVod.add(new TypedScoredEntry(type, e, sc, TIER_FRANCHISE));
                    }
                }
                if (!franchiseVod.isEmpty()) {
                    Collections.sort(franchiseVod);
                    franchiseActive = true;
                }
            }
        }

        // 4. Montagem deduplicada com margem de seguranca para filtro Kids/Adulto antes do corte final
        int finalVodCap = franchiseActive
                ? Math.min(limit, MAX_FRANCHISE_TOTAL_VOD)
                : (t1Vod.isEmpty() ? Math.min(limit, MAX_GENTLE_RESULTS) : limit);
        int hydrateCap = (itemFilter != null) ? Math.max(finalVodCap * 3, 54) : finalVodCap;

        Set<String> seenDedup = new HashSet<>();
        List<TypedScoredEntry> vodCandidates = new ArrayList<>(Math.min(hydrateCap, t1Vod.size() + gentleVod.size() + franchiseVod.size()));

        for (TypedScoredEntry te : t1Vod) {
            if (vodCandidates.size() >= hydrateCap) break;
            String dk = dedupKeyFor(te.type, te.entry.rawName);
            if (!dk.isEmpty() && !seenDedup.add(dk)) continue;
            vodCandidates.add(te);
        }
        int gentleAdded = 0;
        int fuzzyAdded = 0;
        int gentleHydrateCap = (itemFilter != null) ? MAX_GENTLE_RESULTS * 3 : MAX_GENTLE_RESULTS;
        int fuzzyHydrateCap = (itemFilter != null) ? MAX_PURE_FUZZY_RESULTS * 3 : MAX_PURE_FUZZY_RESULTS;
        for (TypedScoredEntry te : gentleVod) {
            if (vodCandidates.size() >= hydrateCap || gentleAdded >= gentleHydrateCap) break;
            if (te.tier == TIER_FUZZY && fuzzyAdded >= fuzzyHydrateCap) continue;
            String dk = dedupKeyFor(te.type, te.entry.rawName);
            if (!dk.isEmpty() && !seenDedup.add(dk)) continue;
            vodCandidates.add(te);
            gentleAdded++;
            if (te.tier == TIER_FUZZY) fuzzyAdded++;
        }
        for (TypedScoredEntry te : franchiseVod) {
            if (vodCandidates.size() >= hydrateCap) break;
            String dk = dedupKeyFor(te.type, te.entry.rawName);
            if (!dk.isEmpty() && !seenDedup.add(dk)) continue;
            vodCandidates.add(te);
        }

        // 5. Hidrata VOD mantendo ordem exata de (tier, score) e aplica filtro Kids/Adulto ANTES do teto
        List<CatalogDb.Item> hydratedVod = hydrateUnified(db, vodCandidates);
        List<CatalogDb.Item> finalItems = new ArrayList<>(finalVodCap + 10);

        int exactCount = 0;
        int phonCount = 0;
        int fuzzyCount = 0;
        int franCount = 0;

        // Mapeia tier por identidade para contabilizar com precisao apos hidratacao
        Map<String, Integer> tierById = new HashMap<>(vodCandidates.size());
        for (TypedScoredEntry te : vodCandidates) {
            tierById.put(entryIdentityKey(te.type, te.entry), te.tier);
        }

        for (CatalogDb.Item it : hydratedVod) {
            if (finalItems.size() >= finalVodCap) break;
            if (itemFilter != null && !itemFilter.accept(it)) continue;
            String idKey = (it.type == 2)
                    ? ("2:" + ((it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name))
                    : (it.type + ":" + it.id);
            Integer tObj = tierById.get(idKey);
            int t = tObj != null ? tObj : TIER_EXACT;
            if (t == TIER_FUZZY && fuzzyCount >= MAX_PURE_FUZZY_RESULTS) continue;
            if ((t == TIER_PHONETIC || t == TIER_FUZZY) && (phonCount + fuzzyCount) >= MAX_GENTLE_RESULTS) continue;

            finalItems.add(it);
            if (t == TIER_EXACT) exactCount++;
            else if (t == TIER_PHONETIC) phonCount++;
            else if (t == TIER_FUZZY) fuzzyCount++;
            else if (t == TIER_FRANCHISE) franCount++;
        }

        // 6. Canais ao vivo (type == 0) apenas TIER 1 (fora do teto de franquia VOD)
        int liveLimit = Math.max(8, limit / 4);
        List<CatalogDb.Item> liveItems = searchByTypeInternal(db, 0, pqs, liveLimit, false);
        for (CatalogDb.Item it : liveItems) {
            if (itemFilter != null && !itemFilter.accept(it)) continue;
            finalItems.add(it);
        }

        return new SearchResult(finalItems, exactCount, phonCount, fuzzyCount, franCount);
    }

    public static SearchResult searchAllDetailed(CatalogDb db, List<String> queries, int limit, boolean allowGentleVod) {
        return searchAllDetailed(db, queries, limit, allowGentleVod, true, null);
    }

    public static SearchResult searchAllDetailed(CatalogDb db, String query, int limit) {
        return searchAllDetailed(db, Collections.singletonList(query), limit, true, true, null);
    }

    private static List<CatalogDb.Item> searchByTypeInternal(CatalogDb db, int type, List<PreparedQuery> pqs,
                                                             int limit, boolean allowGentle) {
        List<IndexEntry> pool = getOrBuildIndex(db, type);
        if (pool.isEmpty()) return Collections.emptyList();

        int[] p2 = new int[64];
        int[] p1 = new int[64];
        int[] cur = new int[64];
        boolean isVod = (type == 1 || type == 2);

        List<TypedScoredEntry> tier1List = new ArrayList<>();
        Set<String> matchedIds = new HashSet<>();
        for (IndexEntry e : pool) {
            int best = 0;
            for (PreparedQuery pq : pqs) {
                int sc = scoreEntryPacked(e, pq, false, p2, p1, cur) & 0xFFFFF;
                if (sc > best) best = sc;
            }
            if (best > 0) {
                tier1List.add(new TypedScoredEntry(type, e, best, TIER_EXACT));
                matchedIds.add(entryIdentityKey(type, e));
            }
        }

        List<TypedScoredEntry> gentleList = new ArrayList<>();
        if (allowGentle && isVod && tier1List.size() < 3) {
            for (IndexEntry e : pool) {
                if (matchedIds.contains(entryIdentityKey(type, e))) continue;
                int bestTier = Integer.MAX_VALUE;
                int bestScore = 0;
                for (PreparedQuery pq : pqs) {
                    int packed = scoreEntryPacked(e, pq, true, p2, p1, cur);
                    if (packed == 0) continue;
                    int t = packed >>> 20;
                    int sc = packed & 0xFFFFF;
                    if (t < bestTier || (t == bestTier && sc > bestScore)) {
                        bestTier = t;
                        bestScore = sc;
                    }
                }
                if (bestScore > 0 && bestTier >= TIER_PHONETIC) {
                    gentleList.add(new TypedScoredEntry(type, e, bestScore, bestTier));
                }
            }
        }

        if (tier1List.isEmpty() && gentleList.isEmpty()) return Collections.emptyList();
        Collections.sort(tier1List);
        Collections.sort(gentleList);

        int effLimit = tier1List.isEmpty() ? Math.min(limit, MAX_GENTLE_RESULTS) : limit;
        Set<String> seenDedup = new HashSet<>();
        List<TypedScoredEntry> chosen = new ArrayList<>(Math.min(effLimit, tier1List.size() + gentleList.size()));

        for (TypedScoredEntry te : tier1List) {
            if (chosen.size() >= effLimit) break;
            if (isVod) {
                String dk = dedupKeyFor(type, te.entry.rawName);
                if (!dk.isEmpty() && !seenDedup.add(dk)) continue;
            }
            chosen.add(te);
        }
        int fuzzyCount = 0;
        int gentleCap = Math.min(effLimit, MAX_GENTLE_RESULTS);
        for (TypedScoredEntry te : gentleList) {
            if (chosen.size() >= gentleCap) break;
            if (te.tier == TIER_FUZZY && fuzzyCount >= MAX_PURE_FUZZY_RESULTS) break;
            if (isVod) {
                String dk = dedupKeyFor(type, te.entry.rawName);
                if (!dk.isEmpty() && !seenDedup.add(dk)) continue;
            }
            chosen.add(te);
            if (te.tier == TIER_FUZZY) fuzzyCount++;
        }
        return hydrateUnified(db, chosen);
    }

    public static List<CatalogDb.Item> searchByType(CatalogDb db, int type, List<String> queries, int limit) {
        if (db == null || queries == null || queries.isEmpty() || limit <= 0) return Collections.emptyList();
        List<PreparedQuery> pqs = prepareQueries(queries);
        if (pqs.isEmpty()) return Collections.emptyList();
        return searchByTypeInternal(db, type, pqs, limit, type == 1 || type == 2);
    }

    public static List<CatalogDb.Item> searchByType(CatalogDb db, int type, String query, int limit) {
        return searchByType(db, type, Collections.singletonList(query), limit);
    }

    public static List<CatalogDb.Item> searchAll(CatalogDb db, List<String> queries, int limit) {
        return searchAllDetailed(db, queries, limit, true, true, null).items;
    }

    public static List<CatalogDb.Item> searchAll(CatalogDb db, String query, int limit) {
        return searchAll(db, Collections.singletonList(query), limit);
    }

    /**
     * Camada TMDB (sob demanda): consulta 1 unica vez o endpoint gratuito /search/multi
     * da TMDB para obter titulos traduzidos (PT-BR <-> idioma original).
     */
    public static List<String> fetchTmdbAliasesSync(Context ctx, String rawQuery) {
        String qNorm = normalize(rawQuery);
        if (qNorm.length() < 3) return Collections.emptyList();
        List<String> cached = TMDB_ALIAS_CACHE.get(qNorm);
        if (cached != null) return cached;

        SharedPreferences sp = (ctx != null) ? ApiClient.prefs(ctx) : null;
        if (sp != null) {
            long until = sp.getLong(PREF_BACKOFF, 0L);
            if (until > System.currentTimeMillis()) return Collections.emptyList();
        }

        for (int k = 0; k < TMDB_KEYS.length; k++) {
            HttpURLConnection conn = null;
            try {
                String urlStr = "https://api.themoviedb.org/3/search/multi?api_key=" + TMDB_KEYS[k]
                        + "&language=pt-BR&include_adult=false&page=1&query="
                        + URLEncoder.encode(rawQuery.trim(), "UTF-8");
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(7500);
                conn.setReadTimeout(8500);
                conn.setRequestProperty("Accept", "application/json");
                int code = conn.getResponseCode();
                if (code == 429) {
                    if (k + 1 < TMDB_KEYS.length) continue;
                    if (sp != null) sp.edit().putLong(PREF_BACKOFF, System.currentTimeMillis() + 3600_000L).apply();
                    return Collections.emptyList();
                }
                if (code != 200) return Collections.emptyList();

                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject json = new JSONObject(sb.toString());
                JSONArray results = json.optJSONArray("results");
                if (results == null) {
                    TMDB_ALIAS_CACHE.put(qNorm, Collections.emptyList());
                    return Collections.emptyList();
                }

                Set<String> seenNorm = new HashSet<>();
                seenNorm.add(qNorm);
                LinkedHashSet<String> aliases = new LinkedHashSet<>();
                for (int i = 0; i < results.length() && i < 3 && aliases.size() < 4; i++) {
                    JSONObject it = results.optJSONObject(i);
                    if (it == null) continue;
                    String mt = it.optString("media_type", "");
                    if (!"movie".equals(mt) && !"tv".equals(mt)) continue;
                    String[] cands = new String[] {
                            it.optString("title", ""),
                            it.optString("name", ""),
                            it.optString("original_title", ""),
                            it.optString("original_name", "")
                    };
                    for (String c : cands) {
                        String t = c == null ? "" : c.trim();
                        String tn = normalize(t);
                        if (tn.length() >= 3 && seenNorm.add(tn)) {
                            aliases.add(t);
                        }
                    }
                }
                List<String> out = new ArrayList<>(aliases);
                TMDB_ALIAS_CACHE.put(qNorm, out);
                return out;
            } catch (Exception ignored) {
                return Collections.emptyList();
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return Collections.emptyList();
    }
}
