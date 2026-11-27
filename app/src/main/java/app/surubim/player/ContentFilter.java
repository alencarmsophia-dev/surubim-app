package app.surubim.player;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Filtro silencioso de alta precisão aplicado durante a organização do catálogo:
 * - Remove automaticamente todo conteúdo legendado (categorias e títulos individuais)
 * - Remove automaticamente todo conteúdo adulto / +18 (categorias, canais e VOD)
 * - Sem falsos positivos em títulos dublados comuns (ex: Lego, O Legado, A Lenda, Hotel Transilvânia, Hot Wheels)
 */
public final class ContentFilter {
    private static final Pattern DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");

    // 1. LEGENDADO — Nível de categoria/grupo
    private static final Pattern SUB_GRP = Pattern.compile(
            "\\blegendad[oa]s?\\b"
            + "|(?:^|[\\s|\\[\\(\\-–—/:•·+])leg\\.?(?:$|[\\s|\\]\\)\\-–—/:•·+])"
            + "|[\\[\\(]\\s*l\\s*[\\]\\)]"
            + "|\\b(?:subtitled|subbed|eng\\s*sub|pt[\\s\\-]?br\\s*sub|pt\\s*sub|sub[\\s\\-]?pt|com\\s+legenda|c/\\s*legenda|audio\\s+original|original\\s+audio|sem\\s+dublagem|nao\\s+dublado)\\b"
            + "|(?:^|[\\s|\\-–—/:•·])(?:ingles|english|japones|japanese|coreano|korean|espanhol|spanish|frances|french)(?:$|[\\s|\\-–—/:•·])"
    );

    // 2. LEGENDADO — Nível de título / série
    private static final Pattern SUB_ITEM = Pattern.compile(
            "\\blegendad[oa]s?\\b"
            + "|[\\[\\(]\\s*l\\s*[\\]\\)]"
            + "|[\\[\\(]\\s*leg\\.?\\s*[\\]\\)]"
            + "|(?:[\\s|\\-–—/:•·])leg\\.?(?:$|[\\s|\\-–—/:•·\\]\\)])"
            + "|\\b(?:subtitled|subbed|eng\\s*sub|pt[\\s\\-]?br\\s*sub|pt\\s*sub|sub[\\s\\-]?pt|com\\s+legenda|c/\\s*legenda|audio\\s+original|original\\s+audio|sem\\s+dublagem|nao\\s+dublado)\\b"
    );

    private static final Pattern DUB_OVERRIDE = Pattern.compile(
            "\\b(?:dublad[oa]s?|dual\\s*audio|nacional)\\b"
    );

    // 3. ADULTO / +18 — Amplo (grupos, canais, filmes e séries)
    private static final Pattern ADULT_ANY = Pattern.compile(
            "(?<!\\d)\\+\\s*18(?!\\d)|(?<!\\d)18\\s*\\+(?!\\d)|[\\[\\(]\\s*18\\s*[\\]\\)]"
            + "|\\b(?:adulto?s?|adult|maior(?:es)?\\s+de\\s+18|proibidao|proibido\\s+para\\s+menores|so\\s+para\\s+adultos|apenas\\s+adultos|for\\s+adults)\\b"
            + "|\\b(?:xxx|porn[o]?\\w*|sexo|sexy|sexhot|sexy\\s*hot|sex\\s*prive|sexprive|sex\\s*(?:tv|hd|fhd|sd|4k|zone|club|extreme|channel|cinema|movie))\\b"
            + "|\\b(?:erotic[oa]s?|sensual|softcore|hardcore|nsfw|hentai|ecchi|yaoi|yuri)\\b"
            + "|\\b(?:playboy|brazzers|xbrazzers|pornhub|xvideos|xnxx|redtube|youporn|bangbros|naughty\\s*america|reality\\s*kings|blacked|vixen|tushy|digital\\s*playground|dorcel|hustler|penthouse|vivid\\s*(?:tv|red|touch)|blue\\s*hustler|visit[\\s\\-]?x|pink\\s*(?:o|erotic)|redlight|centoxcento|passion\\s*xxx|brasileirinhas?|cine\\s*prive|cineprive|emmanuelle|onlyfans|camgirl)\\b"
            + "|\\b(?:putaria|boquete|suruba|orgia|fetiche|bdsm|strip(?:per|tease)|milf|safad[ao]s?|pelad[ao]s?)\\b"
            + "|\\b(?:canal\\s+adulto|canais\\s+adulto|filmes?\\s+adulto|series?\\s+adulto|prive\\s*(?:tv|hd|fhd|sd|4k|club|brasil))\\b"
    );

    // 4. ADULTO — Específico de categoria (evita falsos positivos em títulos normais como Hot Wheels / Saving Private Ryan)
    private static final Pattern ADULT_GRP = Pattern.compile(
            "\\bhot\\b(?!\\s*(?:wheels|dog|shots|fuzz|tub))"
            + "|\\b(?:private|prive|venus|sct|18\\s*anos|sem\\s+censura)\\b"
    );

    // 5. ADULTO — Específico de nomes de canais adultos diretos
    private static final Pattern ADULT_CHANNEL = Pattern.compile(
            "^(?:venus|private|prive|sct|sex|hot|playboy|hustler|dorcel|redlight|vivid|sexhot|sexy\\s*hot|sex\\s*prive)(?:\\s+(?:tv|hd|fhd|sd|4k|uhd|h265|br|brasil|red|gold|spicy|extreme|club|channel|plus|\\d+))*$"
    );

    private ContentFilter() {}

    public static String norm(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String n = Normalizer.normalize(raw, Normalizer.Form.NFD);
        n = DIACRITICS.matcher(n).replaceAll("");
        return n.toLowerCase(Locale.ROOT).trim();
    }

    public static boolean isGroupBlocked(String grp) {
        String g = norm(grp);
        if (g.isEmpty()) return false;
        if (ADULT_ANY.matcher(g).find() || ADULT_GRP.matcher(g).find()) return true;
        if (SUB_GRP.matcher(g).find() && !DUB_OVERRIDE.matcher(g).find()) return true;
        return false;
    }

    public static boolean isItemBlocked(String name, String seriesName, String grp) {
        if (isGroupBlocked(grp)) return true;
        return isItemTextBlocked(name, seriesName);
    }

    public static boolean isItemTextBlocked(String name, String seriesName) {
        String n = norm(name);
        if (!n.isEmpty()) {
            if (ADULT_ANY.matcher(n).find() || ADULT_CHANNEL.matcher(n).matches()) return true;
            if (SUB_ITEM.matcher(n).find() && !DUB_OVERRIDE.matcher(n).find()) return true;
        }
        if (seriesName != null && !seriesName.isEmpty() && !seriesName.equals(name)) {
            String s = norm(seriesName);
            if (!s.isEmpty()) {
                if (ADULT_ANY.matcher(s).find()) return true;
                if (SUB_ITEM.matcher(s).find() && !DUB_OVERRIDE.matcher(s).find()) return true;
            }
        }
        return false;
    }
}
