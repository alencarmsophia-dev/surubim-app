package app.surubim.player;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Atualizador nativo in-app do SURUBIM Mobile:
 * baixa o APK diretamente em cache privado e abre o instalador nativo do Android
 * via FileProvider sem depender de navegador externo.
 */
public final class MobileAppUpdater {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private MobileAppUpdater() {}

    public static class UpdateInfo {
        public final int remoteCode;
        public final String remoteName;
        public final String apkUrl;
        public final String notes;
        public final long localCode;
        public final String localName;
        public final boolean hasUpdate;

        public UpdateInfo(int remoteCode, String remoteName, String apkUrl, String notes,
                          long localCode, String localName) {
            this.remoteCode = remoteCode;
            this.remoteName = remoteName != null ? remoteName : "";
            this.apkUrl = apkUrl != null ? apkUrl : "";
            this.notes = notes != null ? notes : "";
            this.localCode = localCode;
            this.localName = localName != null ? localName : "2.9.0";
            this.hasUpdate = remoteCode > localCode && !this.apkUrl.isEmpty();
        }
    }

    public interface CheckCallback {
        void onResult(UpdateInfo info, String errorMsg);
    }

    public interface DownloadCallback {
        void onProgress(int percent, long downloadedBytes, long totalBytes);
        void onSuccess(File apkFile);
        void onError(String errorMsg, boolean cancelled);
    }

    public static boolean isTrustedUpdateUrl(String url) {
        if (url == null || !url.startsWith("https://")) return false;
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return false;
            String h = host.toLowerCase(Locale.ROOT);
            return h.equals("github.com") || h.endsWith(".github.com")
                    || h.equals("githubusercontent.com") || h.endsWith(".githubusercontent.com")
                    || h.contains("surubim");
        } catch (Exception e) {
            return false;
        }
    }

    public static long installedVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return 0L;
        }
    }

    public static String installedVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return (pi.versionName != null && !pi.versionName.isEmpty()) ? pi.versionName : "2.9.0";
        } catch (Exception e) {
            return "2.9.0";
        }
    }

    public static void checkForUpdateAsync(final Context ctx, final CheckCallback cb) {
        final Context appCtx = ctx.getApplicationContext();
        AppExecutors.io(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/app-version.json?t=" + System.currentTimeMillis()).openConnection();
                c.setConnectTimeout(7000);
                c.setReadTimeout(7000);
                if (c.getResponseCode() != 200) throw new Exception("Servidor indisponível (" + c.getResponseCode() + ")");
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n, total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 512 * 1024) throw new Exception("Resposta inválida");
                        baos.write(buf, 0, n);
                    }
                }
                JSONObject j = new JSONObject(new String(baos.toByteArray(), StandardCharsets.UTF_8));
                int remoteCode = j.optInt("versionCode", 0);
                String remoteName = j.optString("versionName", "").trim();
                String apkUrl = j.optString("apkUrl", ApiClient.SITE + "/Surubim.apk").trim();
                String notes = j.optString("notes", j.optString("changelog", "")).trim();
                if (!isTrustedUpdateUrl(apkUrl)) {
                    apkUrl = "";
                }
                long localCode = installedVersionCode(appCtx);
                String localName = installedVersionName(appCtx);
                final UpdateInfo info = new UpdateInfo(remoteCode, remoteName, apkUrl, notes, localCode, localName);
                MAIN.post(() -> cb.onResult(info, null));
            } catch (Exception e) {
                final String msg = e.getMessage() != null ? e.getMessage() : "Falha ao verificar atualizações.";
                MAIN.post(() -> cb.onResult(null, msg));
            } finally {
                if (c != null) c.disconnect();
            }
        });
    }

    public static void downloadApkAsync(final Context ctx, final String apkUrl,
                                        final AtomicBoolean cancelFlag, final DownloadCallback cb) {
        final Context appCtx = ctx.getApplicationContext();
        AppExecutors.io(() -> {
            HttpURLConnection conn = null;
            File tmpFile = null;
            try {
                if (!isTrustedUpdateUrl(apkUrl)) {
                    throw new Exception("Endereço de atualização não confiável.");
                }
                String curUrl = apkUrl;
                int redirects = 0;
                while (redirects < 6) {
                    conn = (HttpURLConnection) new URL(curUrl).openConnection();
                    conn.setInstanceFollowRedirects(false);
                    conn.setConnectTimeout(12000);
                    conn.setReadTimeout(25000);
                    conn.setRequestProperty("User-Agent", "SurubimAndroid/" + installedVersionName(appCtx));
                    int code = conn.getResponseCode();
                    if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                        String loc = conn.getHeaderField("Location");
                        conn.disconnect();
                        conn = null;
                        if (loc == null || loc.trim().isEmpty()) throw new Exception("Redirecionamento inválido.");
                        curUrl = new URL(new URL(curUrl), loc.trim()).toString();
                        if (!isTrustedUpdateUrl(curUrl)) throw new Exception("Redirecionamento bloqueado por segurança.");
                        redirects++;
                        continue;
                    }
                    if (code != 200) throw new Exception("Falha no download (HTTP " + code + ").");
                    break;
                }
                if (conn == null) throw new Exception("Muitos redirecionamentos no download.");

                long totalBytes = conn.getContentLengthLong();
                File dir = new File(appCtx.getCacheDir(), "updates");
                if (!dir.exists()) dir.mkdirs();
                File outFile = new File(dir, "surubim_update.apk");
                tmpFile = new File(dir, "surubim_update.apk.tmp");
                if (tmpFile.exists()) tmpFile.delete();

                long downloaded = 0L;
                long lastEmit = 0L;
                try (InputStream in = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(tmpFile)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelFlag != null && cancelFlag.get()) {
                            throw new CancelledException();
                        }
                        fos.write(buf, 0, n);
                        downloaded += n;
                        long now = System.currentTimeMillis();
                        if (now - lastEmit >= 120L) {
                            lastEmit = now;
                            final long dSnap = downloaded;
                            final long tSnap = totalBytes;
                            final int pct = tSnap > 0 ? (int) Math.min(99, (dSnap * 100L) / tSnap) : -1;
                            MAIN.post(() -> cb.onProgress(pct, dSnap, tSnap));
                        }
                    }
                    fos.flush();
                }

                // Valida assinatura ZIP/APK (PK)
                if (tmpFile.length() < 100 * 1024 || !hasApkMagicHeader(tmpFile)) {
                    throw new Exception("Arquivo baixado está corrompido ou incompleto.");
                }
                if (outFile.exists()) outFile.delete();
                if (!tmpFile.renameTo(outFile)) {
                    throw new Exception("Não foi possível preparar o pacote de instalação.");
                }
                final long finalLen = outFile.length();
                MAIN.post(() -> {
                    cb.onProgress(100, finalLen, finalLen);
                    cb.onSuccess(outFile);
                });
            } catch (CancelledException ce) {
                if (tmpFile != null && tmpFile.exists()) tmpFile.delete();
                MAIN.post(() -> cb.onError("Download cancelado.", true));
            } catch (Exception e) {
                if (tmpFile != null && tmpFile.exists()) tmpFile.delete();
                final String msg = e.getMessage() != null ? e.getMessage() : "Erro ao baixar atualização.";
                MAIN.post(() -> cb.onError(msg, false));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static boolean hasApkMagicHeader(File f) {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] h = new byte[4];
            return fis.read(h) == 4 && h[0] == 0x50 && h[1] == 0x4B && h[2] == 0x03 && h[3] == 0x04;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean canInstallPackages(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                return ctx.getPackageManager().canRequestPackageInstalls();
            } catch (Exception ignored) {
                return true;
            }
        }
        return true;
    }

    /**
     * Retorna true se abriu o instalador nativo do Android;
     * retorna false se precisou abrir a tela de permissao "Instalar apps desconhecidos".
     */
    public static boolean installApk(Activity act, File apkFile) {
        if (act == null || apkFile == null || !apkFile.exists()) return false;
        if (!canInstallPackages(act)) {
            Toast.makeText(act, "Autorize o SURUBIM a instalar atualizações e volte para concluir.", Toast.LENGTH_LONG).show();
            try {
                Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + act.getPackageName()));
                act.startActivity(perm);
            } catch (Exception e) {
                Toast.makeText(act, "Ative 'Instalar apps desconhecidos' nas configurações do Android.", Toast.LENGTH_LONG).show();
            }
            return false;
        }
        try {
            Uri uri = FileProvider.getUriForFile(act, act.getPackageName() + ".fileprovider", apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(intent);
            return true;
        } catch (Exception e) {
            Toast.makeText(act, "Não foi possível abrir o instalador: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    public static String fmtMb(long bytes) {
        if (bytes <= 0L) return "0 MB";
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static final class CancelledException extends Exception {}
}
