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
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

/**
 * Serviço em primeiro plano (dataSync) com notificação funcional de download:
 * - Barra de progresso ao vivo (%, MB baixados, velocidade e tempo restante)
 * - Botão "Cancelar" direto na notificação
 * - Toque abre direto a aba Downloads do Surubim
 * - Notificação separada de conclusão ou falha ao terminar
 */
public class DownloadService extends Service {
    public static final String ACTION_START = "app.surubim.player.DL_START";
    public static final String ACTION_UPDATE = "app.surubim.player.DL_UPDATE";
    public static final String ACTION_CANCEL = "app.surubim.player.DL_CANCEL";
    public static final String ACTION_STOP = "app.surubim.player.DL_STOP";

    private static final String CHANNEL_PROGRESS = "surubim_downloads";
    private static final String CHANNEL_DONE = "surubim_downloads_done";
    private static final int NOTIF_PROGRESS_ID = 4102;
    private static final int ACCENT_GOLD = 0xFFD9A441;

    private static volatile boolean isRunning = false;

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannels(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            isRunning = false;
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_CANCEL.equals(action)) {
            String url = intent != null ? intent.getStringExtra("url") : null;
            if (url != null && !url.isEmpty()) {
                DownloadManagerHelper.get(this).cancelOrDelete(url);
            } else {
                DownloadManagerHelper.get(this).cancelActiveDownload();
            }
            return START_NOT_STICKY;
        }

        String url = intent != null ? intent.getStringExtra("url") : "";
        String title = intent != null ? intent.getStringExtra("title") : "Preparando download...";
        int pct = intent != null ? intent.getIntExtra("pct", -1) : -1;
        String sub = intent != null ? intent.getStringExtra("sub") : "Baixando em segundo plano";
        int queueExtra = intent != null ? intent.getIntExtra("queue_extra", 0) : 0;

        Notification n = buildProgressNotification(this, url, title, sub, pct, queueExtra);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_PROGRESS_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_PROGRESS_ID, n);
        }
        isRunning = true;
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        super.onDestroy();
    }

    public static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (nm.getNotificationChannel(CHANNEL_PROGRESS) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_PROGRESS,
                        "Downloads em andamento",
                        NotificationManager.IMPORTANCE_LOW
                );
                ch.setDescription("Progresso ao vivo dos downloads offline do Surubim");
                ch.setSound(null, null);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
                NotificationChannel done = new NotificationChannel(
                        CHANNEL_DONE,
                        "Downloads concluídos",
                        NotificationManager.IMPORTANCE_DEFAULT
                );
                done.setDescription("Aviso quando um filme ou episódio terminar de baixar");
                nm.createNotificationChannel(done);
            }
        }
    }

    public static void updateLiveProgress(Context ctx, String url, String title, String sub, int pct, int queueExtra) {
        try {
            ensureChannels(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                Notification n = buildProgressNotification(ctx, url, title, sub, pct, queueExtra);
                nm.notify(NOTIF_PROGRESS_ID, n);
            }
        } catch (Exception ignored) {}
    }

    public static void notifyCompleted(Context ctx, String title, String sizeText) {
        try {
            ensureChannels(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            String safeTitle = (title != null && !title.isEmpty()) ? title : "Conteúdo";
            String body = safeTitle + (sizeText != null && !sizeText.isEmpty() ? (" · " + sizeText + " pronto offline") : " pronto para assistir offline");
            Notification n = new NotificationCompat.Builder(ctx, CHANNEL_DONE)
                    .setSmallIcon(R.drawable.ic_check)
                    .setColor(ACCENT_GOLD)
                    .setContentTitle("Download concluído")
                    .setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                    .setContentIntent(buildOpenDownloadsIntent(ctx, 4110))
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build();
            int id = 4200 + Math.abs(safeTitle.hashCode() % 500);
            nm.notify(id, n);
        } catch (Exception ignored) {}
    }

    public static void notifyFailed(Context ctx, String title) {
        try {
            ensureChannels(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            String safeTitle = (title != null && !title.isEmpty()) ? title : "Conteúdo";
            String body = "Não foi possível baixar " + safeTitle + ". Toque para tentar novamente.";
            Notification n = new NotificationCompat.Builder(ctx, CHANNEL_DONE)
                    .setSmallIcon(R.drawable.ic_close)
                    .setColor(0xFFE05A5A)
                    .setContentTitle("Falha no download")
                    .setContentText(body)
                    .setContentIntent(buildOpenDownloadsIntent(ctx, 4111))
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build();
            int id = 4800 + Math.abs(safeTitle.hashCode() % 200);
            nm.notify(id, n);
        } catch (Exception ignored) {}
    }

    private static PendingIntent buildOpenDownloadsIntent(Context ctx, int reqCode) {
        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.putExtra("open_tab", 4);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getActivity(ctx, reqCode, openIntent, piFlags);
    }

    private static Notification buildProgressNotification(Context ctx, String url, String title, String sub, int pct, int queueExtra) {
        String displayTitle = (title != null && !title.isEmpty()) ? title : "Baixando conteúdo";
        if (queueExtra > 0) {
            displayTitle = displayTitle + " (+" + queueExtra + " na fila)";
        }

        Intent cancelIntent = new Intent(ctx, DownloadService.class);
        cancelIntent.setAction(ACTION_CANCEL);
        if (url != null) cancelIntent.putExtra("url", url);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent cancelPi = PendingIntent.getService(ctx, 4109, cancelIntent, piFlags);

        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_download)
                .setColor(ACCENT_GOLD)
                .setSubText(pct >= 0 && pct <= 100 ? (pct + "%") : "Surubim Downloads")
                .setContentTitle(displayTitle)
                .setContentText(sub != null ? sub : "Baixando em segundo plano...")
                .setContentIntent(buildOpenDownloadsIntent(ctx, 4108))
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(R.drawable.ic_close, "Cancelar", cancelPi);

        if (pct >= 0 && pct <= 100) {
            b.setProgress(100, pct, false);
        } else {
            b.setProgress(0, 0, true);
        }
        return b.build();
    }

    public static boolean isServiceRunning() {
        return isRunning;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
