package app.surubim.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

/**
 * Serviço em primeiro plano (dataSync) para atualização do catálogo no Wi-Fi:
 * - Mantém a sincronização viva mesmo se o usuário minimizar ou fechar o aplicativo.
 * - Notificação silenciosa (IMPORTANCE_LOW) que some automaticamente ao concluir.
 */
public class CatalogSyncService extends Service {
    public static final String ACTION_START = "app.surubim.player.CAT_SYNC_START";
    private static final String CHANNEL_ID = "surubim_catalog_sync";
    private static final int NOTIF_ID = 4109;
    private static final int ACCENT_GOLD = 0xFFD9A441;

    private volatile boolean workerStarted = false;
    private long lastNotifMs = 0L;

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        final boolean manual = intent != null && intent.getBooleanExtra("manual", false);
        Notification n = buildNotification(this, "Preparando atualização no Wi-Fi...", 0, true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, n);
        }

        if (workerStarted) {
            return START_NOT_STICKY;
        }
        workerStarted = true;

        Thread t = new Thread(() -> {
            CatalogSyncManager.SyncOutcome outcome = CatalogSyncManager.SyncOutcome.ERROR;
            try {
                outcome = CatalogSyncManager.runSyncCore(getApplicationContext(), manual, (pct, stage) -> {
                    long now = System.currentTimeMillis();
                    if (now - lastNotifMs >= 600L || pct >= 100) {
                        lastNotifMs = now;
                        updateNotification(pct, stage);
                    }
                });
            } finally {
                final CatalogSyncManager.SyncOutcome finalOutcome = outcome;
                if (manual) {
                    new Handler(Looper.getMainLooper()).post(() -> {
                        try {
                            if (finalOutcome == CatalogSyncManager.SyncOutcome.UPDATED) {
                                Toast.makeText(getApplicationContext(), "Catálogo atualizado com sucesso!", Toast.LENGTH_LONG).show();
                            } else if (finalOutcome == CatalogSyncManager.SyncOutcome.UP_TO_DATE) {
                                Toast.makeText(getApplicationContext(), "Seu catálogo já está na última versão.", Toast.LENGTH_SHORT).show();
                            } else if (finalOutcome == CatalogSyncManager.SyncOutcome.WIFI_LOST) {
                                Toast.makeText(getApplicationContext(), "Wi-Fi desconectado. A atualização continuará ao reconectar.", Toast.LENGTH_LONG).show();
                            } else if (finalOutcome == CatalogSyncManager.SyncOutcome.ERROR) {
                                Toast.makeText(getApplicationContext(), "Não foi possível atualizar agora. Seu catálogo atual foi mantido.", Toast.LENGTH_LONG).show();
                            }
                        } catch (Exception ignored) {}
                    });
                }
                workerStarted = false;
                try { stopForeground(true); } catch (Exception ignored) {}
                stopSelf();
            }
        }, "SurubimCatalogSyncSvc");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        t.setDaemon(true);
        t.start();

        return START_NOT_STICKY;
    }

    private void updateNotification(int pct, String stage) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIF_ID, buildNotification(this, stage, pct, pct <= 0));
            }
        } catch (Exception ignored) {}
    }

    private static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) return;
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "Atualização de catálogo",
                    NotificationManager.IMPORTANCE_LOW
            );
            ch.setDescription("Sincronização silenciosa do catálogo Surubim via Wi-Fi");
            ch.setSound(null, null);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private static Notification buildNotification(Context ctx, String stage, int pct, boolean indeterminate) {
        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(ctx, 4109, openIntent, piFlags);

        String sub = (stage != null && !stage.isEmpty()) ? stage : "Atualizando catálogo no Wi-Fi...";
        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_check)
                .setColor(ACCENT_GOLD)
                .setContentTitle("Surubim · Atualizando catálogo")
                .setContentText(indeterminate ? sub : (sub + " (" + pct + "%)"))
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pi);

        if (indeterminate) {
            b.setProgress(100, 0, true);
        } else {
            b.setProgress(100, Math.max(0, Math.min(100, pct)), false);
        }
        return b.build();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
