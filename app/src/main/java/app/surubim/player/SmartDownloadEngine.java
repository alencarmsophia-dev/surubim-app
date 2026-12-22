package app.surubim.player;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Motor de Download Inteligente por Afinidade Real — Sistema SURUBIM.
 *
 * Regras de afinidade (nunca dispara por 1 clique acidental):
 *  - Dispara apenas quando o usuário completa >= 2 episódios distintos (>= 75% cada) da mesma série,
 *    OU quando curtiu/favoritou a série (Gostei/Amei/Minha Lista) e completou >= 75% do episódio atual.
 *  - Nunca dispara para séries avaliadas como "DISLIKE" ou bloqueadas no Perfil Kids.
 *  - Mantém estritamente no máximo 1 próximo episódio pré-baixado por série.
 *  - Ao atingir >= 90% de um episódio baixado automaticamente, remove o arquivo anterior para liberar espaço
 *    (nunca apaga downloads manuais do usuário).
 *  - Guardas de hardware (zero permissões extras): Wi-Fi obrigatório, bateria >= 20% (ou carregando),
 *    fora do modo economia de energia e >= 2 GB livres no aparelho.
 */
public final class SmartDownloadEngine {

    private static final String PREFS = "surubim_smart_dl";
    private static final String KEY_ENABLED = "pref_smart_dl_enabled";
    private static final String KEY_WIFI_ONLY = "pref_dl_wifi_only";
    private static final String KEY_ONBOARDING_SEEN = "pref_dl_onboarding_seen";
    private static final String KEY_SMART_URLS = "smart_downloaded_urls";
    private static final String PREFIX_WATCHED75 = "watched75_";
    private static final String PREFIX_SERIES_SMART_URL = "series_smart_url_";

    private static final long MIN_FREE_BYTES = 2L * 1024L * 1024L * 1024L; // 2 GB
    private static final int MIN_BATTERY_PCT = 20;

    private static final Object LOCK = new Object();

    private SmartDownloadEngine() {}

    public static final class StorageStats {
        public final long freeBytes;
        public final long totalBytes;
        public final long appUsedBytes;

        public StorageStats(long freeBytes, long totalBytes, long appUsedBytes) {
            this.freeBytes = Math.max(0L, freeBytes);
            this.totalBytes = Math.max(1L, totalBytes);
            this.appUsedBytes = Math.max(0L, appUsedBytes);
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ==================== PREFERÊNCIAS & ONBOARDING ====================

    public static boolean isSmartDownloadEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ENABLED, true);
    }

    public static void setSmartDownloadEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public static boolean isWifiOnlyEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_WIFI_ONLY, true);
    }

    public static void setWifiOnlyEnabled(Context ctx, boolean wifiOnly) {
        prefs(ctx).edit().putBoolean(KEY_WIFI_ONLY, wifiOnly).apply();
    }

    public static boolean hasSeenOnboarding(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ONBOARDING_SEEN, false);
    }

    public static void markOnboardingSeen(Context ctx) {
        prefs(ctx).edit().putBoolean(KEY_ONBOARDING_SEEN, true).apply();
    }

    public static void resetOnboarding(Context ctx) {
        prefs(ctx).edit().putBoolean(KEY_ONBOARDING_SEEN, false).apply();
    }

    // ==================== TELEMETRIA DE ARMAZENAMENTO E REDE ====================

    public static File getDownloadStorageDir(Context ctx) {
        Context app = ctx.getApplicationContext();
        File base = app.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (base == null) base = app.getFilesDir();
        return base;
    }

    public static StorageStats getStorageStats(Context ctx) {
        long free = 0L;
        long total = 1L;
        try {
            File dir = getDownloadStorageDir(ctx);
            if (dir != null) {
                if (!dir.exists()) dir.mkdirs();
                StatFs stat = new StatFs(dir.getAbsolutePath());
                free = stat.getAvailableBytes();
                total = Math.max(1L, stat.getTotalBytes());
            }
        } catch (Exception ignored) {
        }
        long used = 0L;
        try {
            used = DownloadManagerHelper.get(ctx).getTotalStorageBytes();
        } catch (Exception ignored) {
        }
        return new StorageStats(free, total, used);
    }

    public static String formatGigabytes(long bytes) {
        if (bytes <= 0L) return "0 GB";
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 10.0) {
            return String.format(Locale.US, "%.0f GB", gb);
        }
        return String.format(Locale.US, "%.1f GB", gb);
    }

    public static boolean isOnWifi(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getApplicationContext()
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network net = cm.getActiveNetwork();
            if (net == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(net);
            if (caps == null) return false;
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean isBatterySafe(Context ctx) {
        try {
            Context app = ctx.getApplicationContext();
            Intent battery = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            boolean charging = false;
            int pct = 100;
            if (battery != null) {
                int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                charging = plugged != 0
                        || status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
                int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0 && scale > 0) {
                    pct = (int) ((level * 100L) / scale);
                }
            }
            if (charging) return true;
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null && pm.isPowerSaveMode()) return false;
            return pct >= MIN_BATTERY_PCT;
        } catch (Exception ignored) {
            return true;
        }
    }

    public static boolean hasEnoughFreeSpace(Context ctx) {
        StorageStats s = getStorageStats(ctx);
        return s.freeBytes >= MIN_FREE_BYTES;
    }

    // ==================== RASTREAMENTO DE DOWNLOADS AUTOMÁTICOS ====================

    public static boolean isSmartDownloadedUrl(Context ctx, String url) {
        if (url == null || url.isEmpty()) return false;
        synchronized (LOCK) {
            Set<String> set = prefs(ctx).getStringSet(KEY_SMART_URLS, null);
            return set != null && set.contains(url);
        }
    }

    private static void markSmartUrl(Context ctx, String seriesName, String url) {
        if (url == null || url.isEmpty()) return;
        synchronized (LOCK) {
            SharedPreferences sp = prefs(ctx);
            Set<String> cur = sp.getStringSet(KEY_SMART_URLS, null);
            Set<String> next = cur != null ? new HashSet<>(cur) : new HashSet<String>();
            next.add(url);
            SharedPreferences.Editor ed = sp.edit().putStringSet(KEY_SMART_URLS, next);
            if (seriesName != null && !seriesName.trim().isEmpty()) {
                ed.putString(PREFIX_SERIES_SMART_URL + seriesKey(seriesName), url);
            }
            ed.apply();
        }
    }

    public static void unmarkSmartUrl(Context ctx, String seriesName, String url) {
        if (url == null || url.isEmpty()) return;
        synchronized (LOCK) {
            SharedPreferences sp = prefs(ctx);
            Set<String> cur = sp.getStringSet(KEY_SMART_URLS, null);
            SharedPreferences.Editor ed = sp.edit();
            if (cur != null && cur.contains(url)) {
                Set<String> next = new HashSet<>(cur);
                next.remove(url);
                ed.putStringSet(KEY_SMART_URLS, next);
            }
            if (seriesName != null && !seriesName.trim().isEmpty()) {
                String k = PREFIX_SERIES_SMART_URL + seriesKey(seriesName);
                String tracked = sp.getString(k, null);
                if (url.equals(tracked)) {
                    ed.remove(k);
                }
            }
            ed.apply();
        }
    }

    // ==================== AFINIDADE REAL & HOOKS DO PLAYER ====================

    private static String seriesKey(String seriesName) {
        if (seriesName == null) return "";
        String norm = seriesName.trim().toLowerCase(Locale.ROOT);
        return Integer.toHexString(norm.hashCode());
    }

    private static int recordEpisodeWatched75(Context ctx, String seriesName, String canonicalUrl, int season, int episode) {
        String key = PREFIX_WATCHED75 + seriesKey(seriesName);
        String epToken = (season > 0 && episode > 0)
                ? ("S" + season + "E" + episode)
                : ("U:" + Integer.toHexString(canonicalUrl.hashCode()));
        synchronized (LOCK) {
            SharedPreferences sp = prefs(ctx);
            Set<String> cur = sp.getStringSet(key, null);
            Set<String> next = cur != null ? new HashSet<>(cur) : new HashSet<String>();
            next.add(epToken);
            sp.edit().putStringSet(key, next).apply();
            return next.size();
        }
    }

    private static boolean isSeriesDisliked(Context ctx, String seriesName) {
        if (seriesName == null || seriesName.trim().isEmpty()) return false;
        try {
            SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences("surubim_title_ratings", Context.MODE_PRIVATE);
            String ratingKey = "rating_2_2:" + seriesName.trim().toLowerCase(Locale.ROOT);
            String val = sp.getString(ratingKey, "");
            return "DISLIKE".equals(val);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isSeriesLikedOrFavorited(Context ctx, String seriesName) {
        if (seriesName == null || seriesName.trim().isEmpty()) return false;
        Context app = ctx.getApplicationContext();
        // 1. surubim_likes (SeriesActivity)
        try {
            SharedPreferences likes = app.getSharedPreferences("surubim_likes", Context.MODE_PRIVATE);
            if (likes.getBoolean("S:" + seriesName, false)) return true;
        } catch (Exception ignored) {
        }
        // 2. surubim_title_ratings (MovieDetailActivity / MaxSearchController)
        try {
            SharedPreferences ratings = app.getSharedPreferences("surubim_title_ratings", Context.MODE_PRIVATE);
            String ratingKey = "rating_2_2:" + seriesName.trim().toLowerCase(Locale.ROOT);
            String val = ratings.getString(ratingKey, "");
            if ("LOVE".equals(val) || "LIKE".equals(val)) return true;
        } catch (Exception ignored) {
        }
        // 3. CatalogDb favoritos ("Minha Lista")
        try {
            CatalogDb.Item probe = new CatalogDb.Item();
            probe.type = 2;
            probe.seriesName = seriesName;
            probe.name = seriesName;
            if (CatalogDb.get(app).isFavorite(probe)) return true;
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Chamado quando um episódio de série atinge >= 75% de reprodução.
     * Avalia afinidade real e enfileira no máximo 1 próximo episódio se todas as guardas passarem.
     */
    public static void onEpisodeThreshold75(Context ctx, String seriesName, String canonicalUrl, int season, int episode) {
        if (ctx == null || seriesName == null || seriesName.trim().isEmpty()
                || canonicalUrl == null || canonicalUrl.trim().isEmpty()) {
            return;
        }
        final Context app = ctx.getApplicationContext();
        final String sName = seriesName.trim();
        final String cUrl = canonicalUrl.trim();
        AppExecutors.io(() -> {
            try {
                // Sempre registra o episódio concluído (>= 75%) para histórico de afinidade
                int watchedCount = recordEpisodeWatched75(app, sName, cUrl, season, episode);

                if (!isSmartDownloadEnabled(app)) return;
                if (isSeriesDisliked(app, sName)) return;

                boolean likedOrFav = isSeriesLikedOrFavorited(app, sName);
                boolean hasRealAffinity = (watchedCount >= 2) || likedOrFav;
                if (!hasRealAffinity) return;

                // Guardas de dispositivo (Wi-Fi obrigatório, bateria segura, >= 2 GB livres)
                if (!isOnWifi(app)) return;
                if (!isBatterySafe(app)) return;
                if (!hasEnoughFreeSpace(app)) return;

                CatalogDb db = CatalogDb.get(app);
                List<CatalogDb.Item> rawEps = db.getEpisodes(sName);
                if (rawEps == null || rawEps.isEmpty()) return;

                // Deduplica episódios por URL canônica preservando a ordem natural
                List<CatalogDb.Item> eps = new ArrayList<>();
                Set<String> seenUrls = new HashSet<>();
                for (CatalogDb.Item ep : rawEps) {
                    if (ep == null || ep.url == null || ep.url.isEmpty()) continue;
                    if (seenUrls.add(ep.url)) eps.add(ep);
                }

                int curIdx = -1;
                for (int i = 0; i < eps.size(); i++) {
                    if (cUrl.equals(eps.get(i).url)) {
                        curIdx = i;
                        break;
                    }
                }
                if (curIdx < 0 && season > 0 && episode > 0) {
                    for (int i = 0; i < eps.size(); i++) {
                        if (eps.get(i).season == season && eps.get(i).episode == episode) {
                            curIdx = i;
                            break;
                        }
                    }
                }
                if (curIdx < 0 || curIdx + 1 >= eps.size()) return;

                CatalogDb.Item next = eps.get(curIdx + 1);
                if (next == null || next.url == null || next.url.isEmpty()) return;

                // Blindagem do Perfil Kids
                if (ProfileManager.isKidsMode(app) && !KidsContentFilter.isAllowed(next)) return;

                DownloadManagerHelper dm = DownloadManagerHelper.get(app);
                if (dm.isHlsStream(next.url)) return;
                if (dm.isActiveOrQueued(next.url)) return;

                // Evita duplicar se já existe completo em disco
                CatalogDb.DownloadRecord existing = db.getDownload(next.url);
                if (existing != null && existing.status == CatalogDb.DownloadRecord.STATUS_COMPLETED
                        && existing.localPath != null && new File(existing.localPath).exists()) {
                    return;
                }

                // Regra estrita de 1 episódio à frente por série:
                // Se já existe outro episódio inteligente pendente/concluído para esta série (diferente do atual), não enfileira outro.
                String prevSmartUrl;
                synchronized (LOCK) {
                    prevSmartUrl = prefs(app).getString(PREFIX_SERIES_SMART_URL + seriesKey(sName), null);
                }
                if (prevSmartUrl != null && !prevSmartUrl.isEmpty()
                        && !prevSmartUrl.equals(cUrl) && !prevSmartUrl.equals(next.url)) {
                    boolean stillActive = dm.isActiveOrQueued(prevSmartUrl);
                    CatalogDb.DownloadRecord prevRec = db.getDownload(prevSmartUrl);
                    boolean stillOnDisk = prevRec != null
                            && prevRec.status == CatalogDb.DownloadRecord.STATUS_COMPLETED
                            && prevRec.localPath != null && new File(prevRec.localPath).exists();
                    if (stillActive || stillOnDisk) {
                        return;
                    }
                }

                String epTitle = (next.season > 0 && next.episode > 0)
                        ? String.format(Locale.US, "%s — T%02d · E%02d", sName, next.season, next.episode)
                        : (next.name != null && !next.name.isEmpty() ? next.name : sName);

                markSmartUrl(app, sName, next.url);
                dm.enqueue(2, epTitle, next.url, next.logo, next.grp, sName, next.season, next.episode);
            } catch (Exception ignored) {
            }
        });
    }

    /**
     * Chamado quando um episódio atinge >= 90% de reprodução (ou termina).
     * Remove automaticamente o arquivo APENAS se foi baixado pelo Download Inteligente.
     */
    public static void onEpisodeThreshold90(Context ctx, String seriesName, String canonicalUrl) {
        if (ctx == null || canonicalUrl == null || canonicalUrl.trim().isEmpty()) return;
        final Context app = ctx.getApplicationContext();
        final String sName = seriesName != null ? seriesName.trim() : "";
        final String cUrl = canonicalUrl.trim();
        AppExecutors.io(() -> {
            try {
                if (!isSmartDownloadedUrl(app, cUrl)) return;
                unmarkSmartUrl(app, sName, cUrl);
                DownloadManagerHelper.get(app).cancelOrDelete(cUrl);
            } catch (Exception ignored) {
            }
        });
    }
}
