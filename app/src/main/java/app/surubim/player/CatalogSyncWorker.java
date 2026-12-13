package app.surubim.player;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/**
 * Worker oficial do WorkManager para manter o catálogo atualizado em segundo plano
 * mesmo com o aplicativo fechado — executa exclusivamente conectado no Wi-Fi (UNMETERED).
 */
public class CatalogSyncWorker extends Worker {
    public CatalogSyncWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        boolean force = getInputData().getBoolean("force", false);
        CatalogSyncManager.SyncOutcome outcome = CatalogSyncManager.runSyncCore(
                getApplicationContext(), force, null);

        if (outcome == CatalogSyncManager.SyncOutcome.WIFI_LOST
                || outcome == CatalogSyncManager.SyncOutcome.ERROR) {
            return getRunAttemptCount() < 3 ? Result.retry() : Result.failure();
        }
        return Result.success();
    }
}
