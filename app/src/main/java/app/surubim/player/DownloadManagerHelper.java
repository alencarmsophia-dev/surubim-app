package app.surubim.player;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Gerenciador nativo de downloads offline em segundo plano (v2.15):
 * - Roda protegido pelo DownloadService (Foreground Service dataSync) -> não para ao minimizar ou bloquear a tela
 * - Notificação funcional ao vivo com %, MB baixados, velocidade (MB/s), tempo restante e botão Cancelar
 * - Notificação de conclusão/falha + abertura direta na aba Downloads
 * - Buffer otimizado de 256 KB + gravação bufferizada para maior velocidade
 * - 100% armazenamento privado do app (Play Protect limpo)
 */
public class DownloadManagerHelper {
    public interface Listener {
        void onDownloadUpdated(CatalogDb.DownloadRecord record);
    }

    private static DownloadManagerHelper instance;
    private final Context appCtx;
    private final File dlDir;
    private final ExecutorService queue = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Set<String> cancelledUrls = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> activeUrls = Collections.synchronizedSet(new HashSet<>());
    private final CopyOnWriteArrayList<String> orderedQueue = new CopyOnWriteArrayList<>();
    private final AtomicInteger pendingCount = new AtomicInteger(0);
    private volatile String currentUrl = null;
    private volatile String currentTitle = "";
    private volatile String currentSub = "";
    private volatile int currentPct = -1;
    private volatile String currentSpeedText = "";
    private volatile String currentEtaText = "";

    public static synchronized DownloadManagerHelper get(Context ctx) {
        if (instance == null) instance = new DownloadManagerHelper(ctx.getApplicationContext());
        return instance;
    }

    /**
     * Solicita permissão de notificação em tempo de execução no Android 13+ (API 33+)
     * para garantir que a barra de progresso de download apareça imediatamente.
     */
    public static void ensureNotificationPermission(Activity act) {
        if (act == null || Build.VERSION.SDK_INT < 33) return;
        if (ContextCompat.checkSelfPermission(act, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(act, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 4105);
        }
    }

    private DownloadManagerHelper(Context ctx) {
        this.appCtx = ctx;
        File ext = ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        this.dlDir = new File(ext != null ? ext : ctx.getFilesDir(), "surubim_offline");
        if (!dlDir.exists()) dlDir.mkdirs();
    }

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** Retorna 1, 2, 3... se o vídeo estiver aguardando na fila; 0 se já estiver baixando ou não estiver na fila. */
    public int getQueuePosition(String url) {
        if (url == null || url.isEmpty()) return 0;
        if (url.equals(currentUrl)) return 0;
        int pos = 0;
        for (String u : orderedQueue) {
            if (u.equals(currentUrl)) continue;
            pos++;
            if (u.equals(url)) return pos;
        }
        return 0;
    }

    public boolean isActiveOrQueued(String url) {
        return url != null && activeUrls.contains(url);
    }

    public String getLiveSpeedText(String url) {
        if (url != null && url.equals(currentUrl)) return currentSpeedText != null ? currentSpeedText : "";
        return "";
    }

    public String getLiveEtaText(String url) {
        if (url != null && url.equals(currentUrl)) return currentEtaText != null ? currentEtaText : "";
        return "";
    }

    public int getWaitingCount() {
        int c = 0;
        for (String u : orderedQueue) {
            if (!u.equals(currentUrl)) c++;
        }
        return c;
    }

    public boolean isHlsStream(String url) {
        if (url == null) return false;
        return url.toLowerCase(Locale.ROOT).contains(".m3u8");
    }

    public String getCompletedPlayableUri(String url) {
        CatalogDb.DownloadRecord r = CatalogDb.get(appCtx).getDownload(url);
        if (r != null && r.status == CatalogDb.DownloadRecord.STATUS_COMPLETED && r.localPath != null) {
            File f = new File(r.localPath);
            if (f.exists() && f.length() > 1024) {
                return Uri.fromFile(f).toString();
            }
        }
        return null;
    }

    public void enqueue(int type, String title, String url, String poster, String grp,
                        String seriesName, int season, int episode) {
        if (url == null || url.isEmpty()) return;
        if (activeUrls.contains(url)) return;
        cancelledUrls.remove(url);
        activeUrls.add(url);
        if (!orderedQueue.contains(url)) orderedQueue.add(url);
        int count = pendingCount.incrementAndGet();

        String ext = guessExtension(url);
        File target = new File(dlDir, md5(url) + ext);

        CatalogDb.DownloadRecord rec = new CatalogDb.DownloadRecord();
        rec.url = url;
        rec.type = type;
        rec.title = title != null ? title : "Vídeo";
        rec.seriesName = seriesName != null ? seriesName : "";
        rec.season = season;
        rec.episode = episode;
        rec.poster = poster != null ? poster : "";
        rec.grp = grp != null ? grp : "";
        rec.localPath = target.getAbsolutePath();
        rec.status = CatalogDb.DownloadRecord.STATUS_QUEUED;
        rec.bytesDone = 0;
        rec.bytesTotal = 0;
        CatalogDb.get(appCtx).upsertDownload(rec);
        notifyListeners(rec);

        if (!DownloadService.isServiceRunning()) {
            currentTitle = rec.title;
            currentSub = "Iniciando download...";
            currentPct = -1;
            startForegroundService(rec.url, rec.title, "Iniciando download...", -1, Math.max(0, count - 1));
        } else {
            // Mantém o título/progresso do download ativo na notificação e só atualiza a contagem da fila
            String activeT = (currentTitle != null && !currentTitle.isEmpty()) ? currentTitle : rec.title;
            String activeS = (currentSub != null && !currentSub.isEmpty()) ? currentSub : "Baixando...";
            DownloadService.updateLiveProgress(appCtx, currentUrl != null ? currentUrl : rec.url,
                    activeT, activeS, currentPct, Math.max(0, getWaitingCount()));
        }

        queue.execute(() -> runDownload(rec, target));
    }

    private void runDownload(CatalogDb.DownloadRecord rec, File target) {
        HttpURLConnection conn = null;
        currentUrl = rec.url;
        currentTitle = rec.title;
        currentSub = "Conectando ao servidor...";
        currentPct = -1;
        currentSpeedText = "";
        currentEtaText = "";
        try {
            if (cancelledUrls.remove(rec.url)) {
                cleanupCancelled(rec, target);
                return;
            }
            rec.status = CatalogDb.DownloadRecord.STATUS_DOWNLOADING;
            CatalogDb.get(appCtx).upsertDownload(rec);
            notifyListeners(rec);
            DownloadService.updateLiveProgress(appCtx, rec.url, rec.title, currentSub, -1, Math.max(0, getWaitingCount()));

            long done = 0L;
            if (target.exists()) target.delete();
            int maxAttempts = 3;
            Exception lastErr = null;

            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                if (cancelledUrls.remove(rec.url)) {
                    cleanupCancelled(rec, target);
                    return;
                }
                try {
                    if (conn != null) { conn.disconnect(); conn = null; }
                    boolean tryResume = (attempt > 1 && done > 0 && target.exists() && target.length() == done);
                    conn = openWithRedirects(rec.url, 6, tryResume ? done : 0L);
                    int code = conn.getResponseCode();
                    String ctype = conn.getContentType();
                    if (ctype != null) {
                        String cl = ctype.toLowerCase(Locale.ROOT);
                        if (cl.contains("mpegurl") || cl.contains("m3u8")) {
                            lastErr = new Exception("Streams HLS/m3u8 não suportam download direto.");
                            break;
                        }
                    }
                    boolean appendMode = false;
                    if (code == 206 && tryResume) {
                        appendMode = true;
                        long remLen = conn.getContentLengthLong();
                        if (remLen > 0 && rec.bytesTotal <= 0) rec.bytesTotal = done + remLen;
                    } else if (code >= 200 && code < 300) {
                        done = 0L;
                        long total = conn.getContentLengthLong();
                        if (total > 0) rec.bytesTotal = total;
                    } else {
                        throw new Exception("HTTP " + code);
                    }

                    long lastNotify = System.currentTimeMillis();
                    long lastBytes = done;
                    double smoothSpeed = 0.0;

                    try (InputStream in = conn.getInputStream();
                         BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(target, appendMode), 262144)) {
                        byte[] buf = new byte[262144];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            if (cancelledUrls.remove(rec.url)) {
                                cleanupCancelled(rec, target);
                                return;
                            }
                            out.write(buf, 0, n);
                            done += n;
                            rec.bytesDone = done;
                            long now = System.currentTimeMillis();
                            long dt = now - lastNotify;
                            if (dt >= 700) {
                                double instSpeed = ((done - lastBytes) * 1000.0) / Math.max(1L, dt);
                                smoothSpeed = (smoothSpeed <= 0.0) ? instSpeed : (smoothSpeed * 0.6 + instSpeed * 0.4);
                                lastNotify = now;
                                lastBytes = done;

                                int pct = rec.getPercent();
                                String speedStr = formatSpeed(smoothSpeed);
                                String etaStr = rec.bytesTotal > 0 ? formatEta(rec.bytesTotal - rec.bytesDone, smoothSpeed) : "";
                                currentSpeedText = speedStr;
                                currentEtaText = etaStr;
                                String sub;
                                if (rec.bytesTotal > 0) {
                                    sub = formatBytes(rec.bytesDone) + " / " + formatBytes(rec.bytesTotal)
                                            + " · " + speedStr
                                            + (etaStr.isEmpty() ? "" : (" · " + etaStr));
                                } else {
                                    sub = formatBytes(rec.bytesDone) + " · " + speedStr;
                                }
                                currentSub = sub;
                                currentPct = rec.bytesTotal > 0 ? pct : -1;

                                CatalogDb.get(appCtx).upsertDownload(rec);
                                notifyListeners(rec);
                                DownloadService.updateLiveProgress(
                                        appCtx, rec.url, rec.title, sub,
                                        currentPct,
                                        Math.max(0, getWaitingCount())
                                );
                            }
                        }
                        out.flush();
                    }
                    lastErr = null;
                    break;
                } catch (Exception ex) {
                    lastErr = ex;
                    if (cancelledUrls.contains(rec.url)) break;
                    if (attempt < maxAttempts) {
                        currentSub = "Reconectando (" + (attempt + 1) + "/" + maxAttempts + ")...";
                        currentSpeedText = "";
                        currentEtaText = "";
                        notifyListeners(rec);
                        DownloadService.updateLiveProgress(appCtx, rec.url, rec.title, currentSub, currentPct, Math.max(0, getWaitingCount()));
                        try { Thread.sleep(1400L * attempt); } catch (InterruptedException ignored) {}
                    }
                }
            }

            if (cancelledUrls.remove(rec.url)) {
                cleanupCancelled(rec, target);
                return;
            }
            if (lastErr != null) throw lastErr;

            if (rec.bytesTotal <= 0) rec.bytesTotal = target.length();
            rec.bytesDone = target.length();
            rec.status = CatalogDb.DownloadRecord.STATUS_COMPLETED;
            CatalogDb.get(appCtx).upsertDownload(rec);
            notifyListeners(rec);
            DownloadService.notifyCompleted(appCtx, rec.title, formatBytes(rec.bytesDone));
        } catch (Exception e) {
            if (target.exists()) target.delete();
            if (cancelledUrls.remove(rec.url)) {
                CatalogDb.get(appCtx).deleteDownloadRecord(rec.url);
            } else {
                rec.status = CatalogDb.DownloadRecord.STATUS_FAILED;
                CatalogDb.get(appCtx).upsertDownload(rec);
                notifyListeners(rec);
                DownloadService.notifyFailed(appCtx, rec.title);
            }
        } finally {
            orderedQueue.remove(rec.url);
            if (rec.url.equals(currentUrl)) {
                currentUrl = null;
                currentSpeedText = "";
                currentEtaText = "";
            }
            activeUrls.remove(rec.url);
            if (conn != null) conn.disconnect();
            if (pendingCount.decrementAndGet() <= 0) {
                pendingCount.set(0);
                orderedQueue.clear();
                stopForegroundService();
            }
        }
    }

    private void startForegroundService(String url, String title, String sub, int pct, int queueExtra) {
        try {
            Intent i = new Intent(appCtx, DownloadService.class);
            i.setAction(DownloadService.ACTION_START);
            i.putExtra("url", url);
            i.putExtra("title", title);
            i.putExtra("sub", sub);
            i.putExtra("pct", pct);
            i.putExtra("queue_extra", queueExtra);
            ContextCompat.startForegroundService(appCtx, i);
        } catch (Exception ignored) {}
    }

    private void stopForegroundService() {
        try {
            Intent i = new Intent(appCtx, DownloadService.class);
            i.setAction(DownloadService.ACTION_STOP);
            appCtx.startService(i);
        } catch (Exception ignored) {}
    }

    private void cleanupCancelled(CatalogDb.DownloadRecord rec, File target) {
        if (target.exists()) target.delete();
        CatalogDb.get(appCtx).deleteDownloadRecord(rec.url);
        rec.status = -1;
        notifyListeners(rec);
    }

    public void cancelActiveDownload() {
        String url = currentUrl;
        if (url != null && !url.isEmpty()) {
            cancelOrDelete(url);
        } else {
            stopForegroundService();
        }
    }

    public void cancelOrDelete(final String url) {
        if (url == null || url.isEmpty()) return;
        orderedQueue.remove(url);
        if (activeUrls.contains(url)) cancelledUrls.add(url);
        AppExecutors.io(() -> {
            CatalogDb.DownloadRecord rec = CatalogDb.get(appCtx).getDownload(url);
            if (rec != null && rec.localPath != null && !rec.localPath.isEmpty()) {
                try {
                    File f = new File(rec.localPath);
                    if (f.exists()) f.delete();
                } catch (Exception ignored) {}
            }
            CatalogDb.get(appCtx).deleteDownloadRecord(url);
            CatalogDb.DownloadRecord removed = new CatalogDb.DownloadRecord();
            removed.url = url;
            removed.status = -1;
            notifyListeners(removed);
        });
    }

    public long getTotalStorageBytes() {
        long total = 0L;
        List<CatalogDb.DownloadRecord> all = CatalogDb.get(appCtx).getAllDownloads();
        for (CatalogDb.DownloadRecord r : all) {
            if (r.localPath != null && !r.localPath.isEmpty()) {
                File f = new File(r.localPath);
                if (f.exists()) total += f.length();
            }
        }
        return total;
    }

    public static String formatBytes(long b) {
        if (b <= 0) return "0 MB";
        if (b < 1024L * 1024L) return String.format(Locale.US, "%.0f KB", b / 1024.0);
        if (b < 1024L * 1024L * 1024L) return String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0));
        return String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0));
    }

    private static String formatSpeed(double bytesPerSec) {
        if (bytesPerSec <= 0) return "0 KB/s";
        if (bytesPerSec < 1024.0 * 1024.0) {
            return String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0);
        }
        return String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0));
    }

    private static String formatEta(long remainingBytes, double bytesPerSec) {
        if (remainingBytes <= 0 || bytesPerSec < 1024.0) return "";
        long secs = (long) (remainingBytes / bytesPerSec);
        if (secs < 60) return "~" + Math.max(1, secs) + "s";
        long mins = secs / 60;
        long remSecs = secs % 60;
        if (mins < 60) return "~" + mins + "m " + String.format(Locale.US, "%02ds", remSecs);
        long hrs = mins / 60;
        long remMins = mins % 60;
        return "~" + hrs + "h " + String.format(Locale.US, "%02dm", remMins);
    }

    private HttpURLConnection openWithRedirects(String urlStr, int maxRedirects, long resumeFromByte) throws Exception {
        String current = urlStr;
        for (int i = 0; i <= maxRedirects; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("Accept-Encoding", "identity");
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Surubim/2.15");
            if (resumeFromByte > 0) {
                c.setRequestProperty("Range", "bytes=" + resumeFromByte + "-");
            }
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new Exception("Redirect inválido");
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            return c;
        }
        throw new Exception("Muitos redirecionamentos");
    }

    private void notifyListeners(CatalogDb.DownloadRecord rec) {
        main.post(() -> {
            for (Listener l : listeners) {
                try { l.onDownloadUpdated(rec); } catch (Exception ignored) {}
            }
        });
    }

    private static String guessExtension(String url) {
        String low = url.toLowerCase(Locale.ROOT);
        if (low.contains(".mkv")) return ".mkv";
        if (low.contains(".ts")) return ".ts";
        return ".mp4";
    }

    private static String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }
}
