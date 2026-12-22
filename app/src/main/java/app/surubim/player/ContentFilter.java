package app.surubim.player;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Filtro silencioso ultra-amplo e de alta precisão (v3) na organização do catálogo:
 * - Bloqueia canais, categorias e conteúdos estrangeiros (ARG, PT, USA, ES, MX, CL, CO, PE, UY, PY, UK, FR, DE, IT, LATAM, etc.)
 *   mantendo 100% do conteúdo brasileiro e dublado em português do Brasil
 * - Remove legendados em PT/EN/ES/FR/JP/KR, abreviações curtas, variações e erros de digitação
 * - Remove adultos/+18 em PT/EN/ES/FR/IT/DE, canais, estúdios, abreviações e variantes
 * - Protege canais e categorias brasileiras (Globo SP/RJ/MG/RS/PE/PR/ES/MA/PA/AL, ESPN, CNN Brasil, TNT, Filmes de Ação, etc.)
 */
public final class ContentFilter {
    private static final Pattern DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");

    // Siglas usadas APENAS como prefixo explícito no início do título/grupo com separador (ex: "ARG | ESPN [M]", "PT: SPORT TV", "[USA] FOX")
    // Nunca inclui BR / BRA / PT-BR / BRASIL.
    private static final String FOREIGN_PREFIX_CODES =
            "arg|ar|ara|af|al|alb|ale|at|aut|au|aus|be|bel|bg|bul|bo|bol|bos|"
            + "ca|can|ch|che|chi|chl|cl|cn|chn|co|col|cr|cu|cz|cze|"
            + "de|deu|dk|den|do|ec|ecu|eg|egy|en|eng|equ|es|esp|eu|eua|eur|ext|"
            + "fi|fin|fr|fra|gb|ger|global|gr|gre|gt|hn|hol|hr|cro|hu|hun|"
            + "id|ind|ie|il|isr|in|ing|int|intl|ir|irn|it|ita|"
            + "jp|jpn|kr|kor|ku|kur|lat|latam|lb|ma|mar|mk|mac|mx|mex|my|"
            + "ni|nl|nld|ned|no|nor|nz|pa|par|pe|per|ph|pk|pak|pl|pol|por|pr|prt|pry|pt|py|"
            + "ro|rom|rs|srb|ru|rus|sa|se|swe|sk|slo|sv|"
            + "th|tha|tn|tr|tur|ua|ukr|uk|uru|ury|us|usa|uy|ve|ven|vn|vnm|world|za";

    private static final Pattern FOREIGN_PREFIX = Pattern.compile(
            "^(?!pt[\\s\\-]*br\\b)"
            + "(?:"
            + "[\\[\\(\\{|]\\s*(?:" + FOREIGN_PREFIX_CODES + ")\\s*[\\]\\)\\}|]"
            + "|(?:" + FOREIGN_PREFIX_CODES + ")\\s*(?:[|:/•·–—]|\\-+\\s+)"
            + ")"
    );

    // Siglas inequivocamente estrangeiras (jamais colidem com preposições PT como "de/do/no" ou siglas de estados BR como "RS/ES/PR/PE/PA/MA/AL/RO/SE")
    private static final String SAFE_FOREIGN_TOKENS =
            "arg|usa|eua|uk|esp|mex|chl|col|uru|ury|pry|bol|ecu|ven|fra|deu|ger|ita|nld|pol|rus|tur|jpn|kor|chn|can|aus|latam|intl|prt";

    // 0b. ESTRANGEIRO — Categorias / grupos de países ou idiomas estrangeiros
    private static final Pattern FOREIGN_GRP_STRICT = Pattern.compile(
            "\\b(?:argentin[ao]s?|portugal|portugues(?:es|as?)?|espanha|espana|espanho(?:l|is|las?)|spanish|"
            + "estados\\s+unidos|united\\s+states|eua|usa|americanos?|"
            + "reino\\s+unido|inglaterra|ingles(?:es|as?)?|united\\s+kingdom|"
            + "mexico|mexican[ao]s?|colombia|colombian[ao]s?|chile|chilen[ao]s?|"
            + "peru|peruan[ao]s?|uruguai|uruguay|uruguai[ao]s?|paraguai|paraguay|paraguai[ao]s?|"
            + "bolivia|bolivian[ao]s?|equador|ecuador|equatorian[ao]s?|venezuela|venezuelan[ao]s?|"
            + "panama|costa\\s+rica|guatemala|honduras|el\\s+salvador|nicaragua|cuba|porto\\s+rico|puerto\\s+rico|republica\\s+dominicana|"
            + "latinos?|latam|hispan[ao]s?|internaciona(?:l|is)|international|estrangeir[ao]s?|"
            + "franca|france|frances(?:es|as?)?|italia|italy|italian[ao]s?|alemanha|germany|alema(?:o|es|s)?|"
            + "holanda|netherlands|paises\\s+baixos|holandes(?:es)?|belgica|belgas?|suica|austria|polonia|polones(?:es)?|"
            + "russia|russ[ao]s?|ucrania|ucranian[ao]s?|turquia|turc[ao]s?|"
            + "arabes?|arabia|egito|egipci[ao]s?|marrocos|marroquin[ao]s?|"
            + "japao|japones(?:es|as?)?|coreia|corean[ao]s?|china|chines(?:es|as?)?|india|indian[ao]s?|"
            + "canada|canadenses?|australia|australian[ao]s?|africa|african[ao]s?|europa|europeus?|asia|asiatic[ao]s?|"
            + "canais?\\s+(?:do\\s+)?mundo|canais?\\s+pt|tv\\s+portugal)\\b"
            + "|^(?:mundo|world|global|pt|arg|ar|es|esp|us|usa|eua|uk|mx|mex|cl|chl|co|col|pe|per|uy|uru|py|par|bo|ec|ve|fr|de|it|nl|ca|au|ru|tr|jp|kr|cn|lat|latam|int|intl)$"
            + "|(?:^|[\\s|\\[\\(\\{\\-–—/:•·+])(?:" + SAFE_FOREIGN_TOKENS + ")(?:$|[\\s|\\]\\)\\}\\-–—/:•·+])"
            + "|(?:^|[\\s|\\[\\(\\{\\-–—/:•·+])pt(?!\\s*[\\-]?\\s*br\\b)(?:$|[\\s|\\]\\)\\}\\-–—/:•·+])"
    );

    // Protege categorias legítimas de VOD dublado em PT-BR (ex: "Novelas Turcas", "Doramas", "Animes", "Filmes Nacionais")
    private static final Pattern VOD_DUB_SAFE_GRP = Pattern.compile(
            "\\b(?:novelas?|doramas?|k[\\s\\-]?dramas?|animes?|dublad[ao]s?|nacional|nacionais|brasil(?:eir[ao]s?)?|pt[\\s\\-]?br)\\b"
    );

    // 0c. ESTRANGEIRO — Sufixos de país e emissoras exclusivamente estrangeiras (aplicado em canais Ao Vivo)
    private static final Pattern FOREIGN_LIVE_SUFFIX = Pattern.compile(
            "(?:[\\s|\\-–—/:•·\\[\\(\\{])(?:arg|argentina|portugal|esp|espanha|espana|usa|eua|uk|mex|mexico|chl|chile|col|colombia|per|peru|uru|ury|uruguai|uruguay|par|pry|paraguai|paraguay|ven|venezuela|ecu|equador|bol|bolivia|fra|franca|ger|deu|alemanha|ita|italia|latam|latino|deportes)(?:$|[\\s|\\-–—/:•·\\]\\)\\}])"
            + "|(?:[\\s|\\-–—/:•·\\[\\(\\{])pt(?!\\s*[\\-]?\\s*br\\b)(?:$|[\\s|\\-–—/:•·\\]\\)\\}])"
    );

    private static final Pattern FOREIGN_LIVE_NETWORKS = Pattern.compile(
            "\\b(?:"
            + "tyc\\s*sports?|telefe|el\\s+trece|america\\s+tv|tv\\s+publica|cronica\\s+tv|c5n|a24|todo\\s+noticias|el\\s+nueve|"
            + "rtp\\s*[123]|rtp\\s+(?:internacional|memoria|africa|acores|madeira)|"
            + "sic\\s+(?:noticias|radical|mulher|caras|k|internacional)|"
            + "tvi\\s+(?:reality|ficcao|internacional|24)|cnn\\s+portugal|cmtv|benfica\\s+tv|btv|sporting\\s+tv|porto\\s+canal|"
            + "sport\\s*tv\\s*(?:[1-6]|\\+|plus|nba|multisports?)|eleven\\s+sports?|"
            + "caracol\\s+tv|rcn\\s+tv|win\\s+sports?|tigo\\s+sports?|gol\\s+peru|liga\\s*1\\s*max|"
            + "univision|telemundo|azteca\\s+(?:uno|7|corazon)|las\\s+estrellas|tudn|afizzionados|"
            + "tvn\\s+chile|mega\\s+chile|chilevision|canal\\s*13\\s+(?:cl|chile|arg)|"
            + "movistar\\s*(?:\\+|plus|liga|deportes|cine|estrenos)?|antena\\s*3|telecinco|la\\s+sexta|cuatro|tve|gol\\s+play|"
            + "sky\\s+sports?|bein\\s+sports?|directv\\s+sports?|dsports?|"
            + "vtv\\s+uruguay|monte\\s+carlo\\s+tv|teledoce|canal\\s*10\\s+uruguay"
            + ")\\b"
    );

    // 1. LEGENDADO — Nível de categoria/grupo (amplo: PT, EN, ES, FR, JP, KR, abreviações e erros comuns)
    private static final Pattern SUB_GRP = Pattern.compile(
            "\\blegend[a-z]*\\b"
            + "|\\b(?:lgd|lgn|lgnd|legd|legnd|subt|subs|subbed|subtitled|subtitulad[oa]s?|vose|vost|vostfr|vostpt|fansub|hardsub|softsub|multisub|multi[\\s\\-]?sub|engsub|ptsub|brsub|espsub|latino|raw)\\b"
            + "|(?:^|[\\s|\\[\\(\\{\\-–—/:•·+])(?:leg|sub|orig|eng|usa|jpn|kor|esp|fra|deu|ger|ita|rus|tur)\\.?(?:$|[\\s|\\]\\)\\}\\-–—/:•·+])"
            + "|[\\[\\(\\{]\\s*l\\s*[\\]\\)\\}]"
            + "|(?:^|[\\s|\\-–—/:•·])l(?:$|[\\s|\\-–—/:•·])"
            + "|\\b(?:eng|pt|pt[\\s\\-]?br|br|es|esp)\\s*sub\\b"
            + "|\\bsub[\\s\\-]?(?:pt|br|en|eng|es|esp)\\b"
            + "|\\b(?:com\\s+legenda|c/\\s*legenda|c/\\s*leg|s/\\s*dub|sem\\s+dublagem|sem\\s+dub|nao\\s+dublado|so\\s+leg|somente\\s+leg|audio\\s+original|original\\s+audio|versao\\s+original|idioma\\s+original)\\b"
            + "|(?:^|[\\s|\\-–—/:•·])(?:ingles|english|japones|japanese|coreano|korean|espanhol|spanish|frances|french|italiano|italian|alemao|german|russo|russian|arabe|arabic|turco|turkish|chines|chinese|mandarim|indiano|hindi|tailandes|thai|filipino)(?:$|[\\s|\\-–—/:•·])"
    );

    // 2. LEGENDADO — Nível de título / série (abreviações, colchetes, sufixos, multi-idiomas)
    private static final Pattern SUB_ITEM = Pattern.compile(
            "\\blegend[a-z]*\\b"
            + "|\\b(?:lgd|lgn|lgnd|legd|legnd|subt|subbed|subtitled|subtitulad[oa]s?|vose|vost|vostfr|vostpt|fansub|hardsub|softsub|multisub|multi[\\s\\-]?sub|engsub|ptsub|brsub|espsub)\\b"
            + "|[\\[\\(\\{]\\s*(?:l|leg\\.?|sub\\.?|orig\\.?|raw|en|eng|jp|jpn|kr|kor|es|esp|lat|vose|vost)\\s*[\\]\\)\\}]"
            + "|(?:[\\s|\\-–—/:•·\\[\\(\\{])(?:leg|sub|lgd|lgn)\\.?(?:$|[\\s|\\-–—/:•·\\]\\)\\}])"
            + "|(?:[\\s|\\-–—/:•·])l$"
            + "|\\b(?:eng|pt|pt[\\s\\-]?br|br|es|esp)\\s*sub\\b"
            + "|\\bsub[\\s\\-]?(?:pt|br|en|eng|es|esp)\\b"
            + "|\\b(?:com\\s+legenda|c/\\s*legenda|c/\\s*leg|s/\\s*dub|sem\\s+dublagem|sem\\s+dub|nao\\s+dublado|so\\s+leg|somente\\s+leg|audio\\s+original|original\\s+audio|versao\\s+original)\\b"
            + "|\\bmulti[\\s\\-]?(?:audio|sub|lang|idioma)\\b"
    );

    private static final Pattern DUB_OVERRIDE = Pattern.compile(
            "\\b(?:dublad[oa]s?|dual\\s*audio|nacional)\\b"
    );

    // 3. ADULTO / +18 — Ultra-amplo (PT/EN/ES/FR/IT/DE, abreviações, estúdios, canais e gírias)
    private static final Pattern ADULT_ANY = Pattern.compile(
            "(?<!\\d)\\+\\s*18(?!\\d)|(?<!\\d)18\\s*\\+(?!\\d)|[\\[\\(\\{]\\s*18\\s*[\\]\\)\\}]|\\b(?:x18|18x|r18|r\\-18|nc17|nc\\-17|ma18|x\\-?rated)\\b"
            + "|\\b(?:adulto?s?|adulta?s?|adlt|maior(?:es)?\\s+de\\s+18|proibidao|proibidona|proibido\\s+para\\s+menores|so\\s+para\\s+adultos|apenas\\s+adultos|for\\s+adults|only\\s+adults|solo\\s+adultos|zona\\s+proibida)\\b"
            + "|\\b(?:xxx+|porn[a-z]*|prn|sexo|sexy|sexhot|sexyhot|sexy\\s*hot|sex\\s*prive|sexprive|sexzone|sex\\s*zone|sextreme|sex\\s*extreme|sexon|sex\\s*on|sextv|sex\\s*(?:tv|hd|fhd|sd|4k|uhd|club|channel|cinema|movie|time|brasil))\\b"
            + "|\\b(?:erot[a-z]*|sensual|softcore|hardcore|nsfw|hentai|ecchi|yaoi|yuri|doujin|gravure|av\\s*idol)\\b"
            + "|\\b(?:playboy|brazzers|xbrazzers|pornhub|xvideos|xnxx|redtube|youporn|spankbang|eporner|bangbros|naughty\\s*america|reality\\s*kings|blacked|vixen|tushy|deeper|digital\\s*playground|evil\\s*angel|jules\\s*jordan|kink|metart|twistys|mofos|fake\\s*taxi|public\\s*agent|team\\s*skeet|mylf|momxxx|pure\\s*taboo|ddf|babestation|dorcel|marc\\s*dorcel|hustler|blue\\s*hustler|penthouse|vivid\\s*(?:tv|red|touch)|visit[\\s\\-]?x|pink\\s*(?:o|erotic)|pinko|redlight|red\\s*light|centoxcento|cento\\s*x\\s*cento|passion\\s*xxx|beate\\s*uhse|manhandle|man\\-?x|x\\-?mo|xtsy|extasy\\s*tv|superone|true\\s*amateurs|brasileirinhas?|cine\\s*prive|cineprive|sexy\\s*clube|sexyclub|emmanuelle|onlyfans|camgirl)\\b"
            + "|\\b(?:putaria|boquete|suruba|orgias?|fetiche|fetish|bdsm|strip(?:per|tease)|milf|safad[ao]s?|pelad[ao]s?|nudes?|orgasmo|menage|swinger|shemale|travesti|lesbic[ao]s?|lesbian|gay\\s*xxx|trans\\s*xxx|webcam\\s*xxx|anal\\s*xxx|novinhas?\\s+(?:pelad|safad|xxx|put|gostos)\\w*)\\b"
            + "|\\b(?:canal\\s+adulto|canais\\s+adulto|filmes?\\s+adulto|series?\\s+adulto|prive\\s*(?:tv|hd|fhd|sd|4k|club|brasil)|hot\\s*(?:tv|hd|fhd|sd|4k|club|xxx))\\b"
    );

    // 4. ADULTO — Nível de categoria/grupo (cobre termos curtos que em categoria são sempre adultos, sem afetar filmes normais)
    private static final Pattern ADULT_GRP = Pattern.compile(
            "\\bhot\\b(?!\\s*(?:wheels|dog|shots|fuzz|tub))"
            + "|\\b(?:private|prive|venus|sct|xxl|xx|18\\s*anos|sem\\s+censura|uncensored|unrated|proibid[ao]s?|amador(?:es)?|caseiro?s?|gostosas?|novinhas?|nuas?|naked|nude|privacy|exotica|babes|jav|anal)\\b"
    );

    // 5. ADULTO — Nível de canal direto (evita falsos positivos em documentários ou filmes)
    private static final Pattern ADULT_CHANNEL = Pattern.compile(
            "^(?:venus|private|prive|sct|sex|hot|xxl|playboy|hustler|dorcel|redlight|vivid|sexhot|sexyhot|sexy\\s*hot|sex\\s*prive|exotica|extasy|passion|babes|pinko|visitx)(?:\\s+(?:tv|hd|fhd|sd|4k|uhd|h265|br|brasil|red|gold|spicy|extreme|club|channel|plus|xxx|\\d+))*$"
    );

    private ContentFilter() {}

    public static String norm(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String n = Normalizer.normalize(raw, Normalizer.Form.NFD);
        n = DIACRITICS.matcher(n).replaceAll("");
        return n.toLowerCase(Locale.ROOT).trim();
    }

    public static boolean isForeignGroup(int type, String grp) {
        String g = norm(grp);
        if (g.isEmpty()) return false;
        if (FOREIGN_PREFIX.matcher(g).find()) return true;
        if (type == 0) {
            // Ao Vivo: bloqueio estrito de qualquer categoria estrangeira
            return FOREIGN_GRP_STRICT.matcher(g).find();
        }
        // Filmes/Séries: protege categorias dubladas em PT-BR como "Novelas Turcas", "Doramas", "Animes"
        if (VOD_DUB_SAFE_GRP.matcher(g).find()) return false;
        return FOREIGN_GRP_STRICT.matcher(g).find();
    }

    public static boolean isForeignItemText(int type, String name, String seriesName) {
        String n = norm(name);
        if (!n.isEmpty()) {
            if (FOREIGN_PREFIX.matcher(n).find()) return true;
            if (type == 0) {
                if (FOREIGN_LIVE_SUFFIX.matcher(n).find()) return true;
                if (FOREIGN_LIVE_NETWORKS.matcher(n).find()) return true;
            }
        }
        if (seriesName != null && !seriesName.isEmpty() && !seriesName.equals(name)) {
            String s = norm(seriesName);
            if (!s.isEmpty() && FOREIGN_PREFIX.matcher(s).find()) return true;
        }
        return false;
    }

    public static boolean isGroupBlocked(String grp) {
        return isGroupBlocked(-1, grp);
    }

    public static boolean isGroupBlocked(int type, String grp) {
        String g = norm(grp);
        if (g.isEmpty()) return false;
        if (ADULT_ANY.matcher(g).find() || ADULT_GRP.matcher(g).find()) return true;
        if (isForeignGroup(type, grp)) return true;
        if (SUB_GRP.matcher(g).find() && !DUB_OVERRIDE.matcher(g).find()) return true;
        return false;
    }

    public static boolean isItemBlocked(String name, String seriesName, String grp) {
        return isItemBlocked(-1, name, seriesName, grp);
    }

    public static boolean isItemBlocked(int type, String name, String seriesName, String grp) {
        if (isGroupBlocked(type, grp)) return true;
        return isItemTextBlocked(type, name, seriesName);
    }

    public static boolean isItemTextBlocked(String name, String seriesName) {
        return isItemTextBlocked(-1, name, seriesName);
    }

    public static boolean isItemTextBlocked(int type, String name, String seriesName) {
        if (isForeignItemText(type, name, seriesName)) return true;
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
