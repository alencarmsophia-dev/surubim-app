package app.surubim.player;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import org.json.JSONObject;

import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordenador central de atualização de catálogo em segundo plano (somente Wi-Fi):
 * - Modelo novo (tabelas sombra + troca atômica no CatalogDb), sem bloquear o uso do app.
 * - ForegroundService (CatalogSyncService) quando iniciado com o app aberto (continua mesmo se fechar).
 * - WorkManager periódico a cada 12h (NetworkType.UNMETERED) para atualizar mesmo com o app fechado.
 */
public final class CatalogSyncManager {
    private static final String WORK_PERIODIC = "surubim_catalog_wifi_periodic";
    private static final String WORK_ONETIME = "surubim_catalog_wifi_onetime";
    private static final long AUTO_CHECK_COOLDOWN_MS = 30L * 60L * 1000L;

    public enum SyncOutcome {
        UPDATED,
        UP_TO_DATE,
        SKIPPED_NO_WIFI,
        SKIPPED_NO_AUTH,
        ALREADY_RUNNING,
        WIFI_LOST,
        ERROR
    }

    public interface Listener {
        void onCatalogSyncProgress(int percent, String stage);
        void onCatalogSyncFinished(boolean updated, String message);
    }

    public interface ProgressSink {
        void onProgress(int percent, String stage);
    }

    private static final AtomicBoolean SYNC_RUNNING = new AtomicBoolean(false);
    private static final CopyOnWriteArraySet<Listener> LISTENERS = new CopyOnWriteArraySet<>();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private static volatile int lastPercent = 0;
    private static volatile String lastStage = "";

    private CatalogSyncManager() {}

    public static boolean isSyncing() {
        return SYNC_RUNNING.get();
    }

    public static int getLastPercent() {
        return lastPercent;
    }

    public static String getLastStage() {
        return lastStage;
    }

    public static void addListener(Listener l) {
        if (l != null) LISTENERS.add(l);
    }

    public static void removeListener(Listener l) {
        if (l != null) LISTENERS.remove(l);
    }

    /**
     * Retorna true estritamente quando a rede ativa é Wi-Fi com acesso à internet.
     */
    public static boolean isOnWifi(Context ctx) {
        if (ctx == null) return false;
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getApplicationContext()
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network active = cm.getActiveNetwork();
            if (active == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            return caps != null
                    && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Agenda a verificação e atualização periódica automática (a cada 12h) somente no Wi-Fi,
     * funcionando mesmo quando o aplicativo está fechado ou após reiniciar o celular.
     */
    public static void schedulePeriodicWifiSync(Context ctx) {
        if (ctx == null) return;
        try {
            Context app = ctx.getApplicationContext();
            Constraints constraints = new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresBatteryNotLow(true)
                    .build();
            PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(
                    CatalogSyncWorker.class, 12, TimeUnit.HOURS, 2, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                    .build();
            WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                    WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req);
        } catch (Exception ignored) {}
    }

    /**
     * Agenda uma atualização única assim que o aparelho conectar em uma rede Wi-Fi.
     */
    public static void scheduleOneTimeWifiSync(Context ctx, boolean force) {
        if (ctx == null) return;
        try {
            Context app = ctx.getApplicationContext();
            Constraints constraints = new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .build();
            Data input = new Data.Builder()
                    .putBoolean("force", force)
                    .build();
            OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(CatalogSyncWorker.class)
                    .setConstraints(constraints)
                    .setInputData(input)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                    .build();
            WorkManager.getInstance(app).enqueueUniqueWork(
                    WORK_ONETIME, ExistingWorkPolicy.REPLACE, req);
        } catch (Exception ignored) {}
    }

    /**
     * Inicia a atualização em segundo plano via ForegroundService (continua mesmo se fechar o app).
     * Se não estiver no Wi-Fi, agenda automaticamente para iniciar assim que conectar ao Wi-Fi.
     */
    public static void startForegroundWifiSync(Context ctx, boolean manual) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        schedulePeriodicWifiSync(app);

        if (SYNC_RUNNING.get()) {
            if (manual) {
                showToast(app, "Atualização do catálogo já está em andamento em segundo plano.");
            }
            return;
        }

        SharedPreferences sp = ApiClient.prefs(app);
        String tok = sp.getString("token", "");
        if (tok == null || tok.isEmpty() || !sp.getBoolean("catalog_ready", false)) {
            return;
        }

        if (!isOnWifi(app)) {
            scheduleOneTimeWifiSync(app, manual);
            if (manual) {
                showToast(app, "Sem Wi-Fi no momento: atualização agendada para iniciar automaticamente no Wi-Fi.");
            }
            return;
        }

        if (!manual) {
            long now = System.currentTimeMillis();
            if ((now - sp.getLong("cat_silent_chk", 0L)) < AUTO_CHECK_COOLDOWN_MS) {
                return;
            }
        }

        try {
            Intent svc = new Intent(app, CatalogSyncService.class);
            svc.setAction(CatalogSyncService.ACTION_START);
            svc.putExtra("manual", manual);
            ContextCompat.startForegroundService(app, svc);
            if (manual) {
                showToast(app, "Atualizando catálogo no Wi-Fi em segundo plano — pode continuar usando ou fechar o app.");
            }
        } catch (Exception e) {
            // Fallback seguro via WorkManager caso o sistema restrinja ForegroundService
            scheduleOneTimeWifiSync(app, manual);
            if (manual) {
                showToast(app, "Atualização agendada em segundo plano no Wi-Fi.");
            }
        }
    }

    /**
     * Núcleo compartilhado entre CatalogSyncService e CatalogSyncWorker.
     * Sempre respeita Wi-Fi estrito antes e durante todo o download.
     */
    public static SyncOutcome runSyncCore(Context ctx, boolean force, ProgressSink sink) {
        if (ctx == null) return SyncOutcome.ERROR;
        final Context app = ctx.getApplicationContext();

        if (!isOnWifi(app)) {
            return SyncOutcome.SKIPPED_NO_WIFI;
        }

        SharedPreferences sp = ApiClient.prefs(app);
        String tok = sp.getString("token", "");
        if (tok == null || tok.isEmpty() || !sp.getBoolean("catalog_ready", false)) {
            return SyncOutcome.SKIPPED_NO_AUTH;
        }

        if (!SYNC_RUNNING.compareAndSet(false, true)) {
            return SyncOutcome.ALREADY_RUNNING;
        }

        try {
            emitProgress(2, "Verificando atualizações no Wi-Fi...", sink);
            ApiClient.ApiResult res = ApiClient.getSignedUrls(app, tok);
            if (res.code != 200 || res.json == null) {
                emitFinished(false, force ? "Não foi possível verificar o catálogo agora." : "");
                return SyncOutcome.ERROR;
            }

            long now = System.currentTimeMillis();
            sp.edit().putLong("cat_silent_chk", now).apply();

            int remoteVer = res.json.optInt("version", 0);
            int localVer = sp.getInt("version", 0);
            if (!force && remoteVer > 0 && remoteVer <= localVer) {
                emitFinished(false, "");
                return SyncOutcome.UP_TO_DATE;
            }

            if (!isOnWifi(app)) {
                scheduleOneTimeWifiSync(app, force);
                emitFinished(false, force ? "Wi-Fi desconectado. Continuará automaticamente ao reconectar." : "");
                return SyncOutcome.WIFI_LOST;
            }

            JSONObject cat = res.json.getJSONObject("catalog");
            String url = cat.getString("url");
            long sz = cat.optLong("size", 0L);

            CatalogDb.get(app).importAllInBackgroundShadow(url, sz, new CatalogDb.ShadowProgress() {
                @Override
                public void onProgress(int percent, String stage) {
                    emitProgress(percent, stage, sink);
                }

                @Override
                public boolean shouldAbort() {
                    return !isOnWifi(app);
                }
            });

            SharedPreferences.Editor ed = sp.edit()
                    .putBoolean("catalog_ready", true)
                    .putBoolean("loaded_0", true)
                    .putBoolean("loaded_1", true)
                    .putBoolean("loaded_2", true)
                    .putInt("version", remoteVer > 0 ? remoteVer : (localVer + 1))
                    .putLong("cat_last_sync_ms", System.currentTimeMillis())
                    .putLong("cat_silent_chk", System.currentTimeMillis());
            org.json.JSONArray tk = res.json.optJSONArray("tmdb_keys");
            if (tk != null && tk.length() > 0) ed.putString("tmdb_keys", tk.toString());
            org.json.JSONArray ok = res.json.optJSONArray("omdb_keys");
            if (ok != null && ok.length() > 0) ed.putString("omdb_keys", ok.toString());
            ed.apply();

            TmdbClient.clearNegativeCaches();
            emitFinished(true, "Catálogo atualizado em segundo plano!");
            return SyncOutcome.UPDATED;
        } catch (Exception e) {
            boolean wifiAbort = (e.getMessage() != null && e.getMessage().contains("WIFI_ABORT")) || !isOnWifi(app);
            if (wifiAbort) {
                scheduleOneTimeWifiSync(app, force);
                emitFinished(false, force ? "Wi-Fi desconectado. A atualização continuará ao reconectar no Wi-Fi." : "");
                return SyncOutcome.WIFI_LOST;
            }
            emitFinished(false, force ? "Falha ao atualizar. Seu catálogo atual foi mantido." : "");
            return SyncOutcome.ERROR;
        } finally {
            lastPercent = 0;
            lastStage = "";
            SYNC_RUNNING.set(false);
        }
    }

    private static void emitProgress(int percent, String stage, ProgressSink sink) {
        lastPercent = percent;
        lastStage = stage != null ? stage : "";
        if (sink != null) {
            try { sink.onProgress(percent, lastStage); } catch (Exception ignored) {}
        }
        if (!LISTENERS.isEmpty()) {
            MAIN_HANDLER.post(() -> {
                for (Listener l : LISTENERS) {
                    try { l.onCatalogSyncProgress(percent, lastStage); } catch (Exception ignored) {}
                }
            });
        }
    }

    private static void emitFinished(boolean updated, String message) {
        if (!LISTENERS.isEmpty()) {
            MAIN_HANDLER.post(() -> {
                for (Listener l : LISTENERS) {
                    try { l.onCatalogSyncFinished(updated, message); } catch (Exception ignored) {}
                }
            });
        }
    }

    private static void showToast(Context app, String msg) {
        MAIN_HANDLER.post(() -> {
            try { Toast.makeText(app, msg, Toast.LENGTH_LONG).show(); } catch (Exception ignored) {}
        });
    }
}
