package app.surubim.player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public class ChannelGrouper {
    private static final Pattern QUAL_STRIP = Pattern.compile(
            "(?i)(?:\\s*[\\[(]?(?:4K|8K|UHD|FHD|FULL\\s*HD|HD|SD|H265|HEVC|60FPS|ALT\\s*\\d*|OPC\\s*\\d*|OP\\s*\\d*|BACKUP|BKP|2|3)[\\])]?)+\\s*$");
    private static final Pattern BLOCKED_LIVE_RE = Pattern.compile(
            "(?i)(?:^|[^A-Z0-9])(?:4K|8K|UHD|2160P?|FHD|FULL\\s*HD|FULLHD|1080P?)(?:$|[^A-Z0-9])");

    public static boolean isBlockedLiveQuality(CatalogDb.Item it) {
        if (it == null) return false;
        return isBlockedLiveQuality(it.name, it.grp);
    }

    public static boolean isBlockedLiveQuality(String name, String grp) {
        if (ContentFilter.isItemBlocked(0, name, "", grp)) return true;
        if (name != null && BLOCKED_LIVE_RE.matcher(name).find()) return true;
        String lbl = detectLabel(name);
        if ("4K".equals(lbl) || "FHD".equals(lbl)) return true;
        if ("AO VIVO".equals(lbl) && grp != null && BLOCKED_LIVE_RE.matcher(grp).find()) return true;
        return false;
    }

    public static List<CatalogDb.Item> filterLiveItems(List<CatalogDb.Item> raw) {
        List<CatalogDb.Item> out = new ArrayList<>();
        if (raw == null) return out;
        for (CatalogDb.Item it : raw) {
            if (it == null || it.name == null) continue;
            if (isBlockedLiveQuality(it)) continue;
            out.add(it);
        }
        return out;
    }

    public static class GroupedChannel {
        public final String displayName;
        public final CatalogDb.Item primary;
        public final String[] qualLabels;
        public final String[] qualUrls;
        public final String summary;

        public GroupedChannel(String displayName, CatalogDb.Item primary, String[] qualLabels, String[] qualUrls, String summary) {
            this.displayName = displayName;
            this.primary = primary;
            this.qualLabels = qualLabels;
            this.qualUrls = qualUrls;
            this.summary = summary;
        }
    }

    public static List<GroupedChannel> group(List<CatalogDb.Item> raw) {
        Map<String, List<CatalogDb.Item>> buckets = new LinkedHashMap<>();
        for (CatalogDb.Item it : raw) {
            if (it == null || it.name == null) continue;
            if (isBlockedLiveQuality(it)) continue;
            String base = normalizeBase(it.name);
            String key = base.toLowerCase(Locale.ROOT);
            List<CatalogDb.Item> list = buckets.get(key);
            if (list == null) {
                list = new ArrayList<>();
                buckets.put(key, list);
            }
            list.add(it);
        }

        List<GroupedChannel> out = new ArrayList<>(buckets.size());
        for (List<CatalogDb.Item> list : buckets.values()) {
            Collections.sort(list, Comparator.comparingInt(a -> qualityRank(detectLabel(a.name))));
            CatalogDb.Item best = list.get(0);
            String bestLogo = best.logo;
            if (bestLogo == null || !bestLogo.startsWith("http")) {
                for (CatalogDb.Item cand : list) {
                    if (cand.logo != null && cand.logo.startsWith("http")) { bestLogo = cand.logo; break; }
                }
            }
            CatalogDb.Item primary = new CatalogDb.Item();
            primary.id = best.id;
            primary.type = best.type;
            primary.name = normalizeBase(best.name);
            primary.url = best.url;
            primary.logo = bestLogo != null ? bestLogo : "";
            primary.grp = best.grp;

            int n = list.size();
            String[] labels = new String[n];
            String[] urls = new String[n];
            StringBuilder sum = new StringBuilder();
            Map<String, Integer> seenLbl = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                String lbl = detectLabel(list.get(i).name);
                int cnt = seenLbl.containsKey(lbl) ? (seenLbl.get(lbl) + 1) : 1;
                seenLbl.put(lbl, cnt);
                labels[i] = (cnt > 1) ? (lbl + " " + cnt) : lbl;
                urls[i] = list.get(i).url;
                if (i < 4) {
                    if (sum.length() > 0) sum.append(" · ");
                    sum.append(labels[i]);
                }
            }
            out.add(new GroupedChannel(primary.name, primary, labels, urls, sum.length() > 0 ? sum.toString() : "AO VIVO"));
        }
        return out;
    }

    public static String normalizeBase(String name) {
        if (name == null) return "";
        String c = QUAL_STRIP.matcher(name.trim()).replaceAll("").replaceAll("[\\s\\-|]+$", "").trim();
        return c.length() >= 2 ? c : name.trim();
    }

    public static String detectLabel(String name) {
        if (name == null) return "HD";
        String u = name.toUpperCase(Locale.ROOT);
        if (u.contains("4K") || u.contains("UHD")) return "4K";
        if (u.contains("FHD") || u.contains("FULL HD") || u.contains("1080")) return "FHD";
        if (u.contains("H265") || u.contains("HEVC")) return "H265";
        if (u.contains("HD") || u.contains("720")) return "HD";
        if (u.contains("SD")) return "SD";
        return "AO VIVO";
    }

    private static int qualityRank(String q) {
        if ("HD".equals(q)) return 0;
        if ("AO VIVO".equals(q)) return 1;
        if ("H265".equals(q)) return 2;
        if ("SD".equals(q)) return 3;
        if ("FHD".equals(q)) return 90;
        if ("4K".equals(q)) return 91;
        return 4;
    }
}
