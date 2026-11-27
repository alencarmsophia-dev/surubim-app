package app.surubim.player;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CloudSyncHelper {
    public interface CastCallback {
        void onDone(boolean ok, String msg);
    }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static long lastPushMs = 0L;

    public static void pullAsync(final Context ctx, final Runnable onUpdated) {
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync").openConnection();
                c.setRequestMethod("GET");
                c.setConnectTimeout(7000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                if (c.getResponseCode() != 200) return;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                JSONObject st = j.optJSONObject("state");
                if (st != null && CatalogDb.get(app).importSyncJson(st)) {
                    if (onUpdated != null) MAIN.post(onUpdated);
                }
            } catch (Exception ignored) {
            } finally { if (c != null) c.disconnect(); }
        });
    }

    public static void pushAsync(final Context ctx) {
        final long now = System.currentTimeMillis();
        if (now - lastPushMs < 6000L) return;
        lastPushMs = now;
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                JSONObject payload = CatalogDb.get(app).exportSyncJson();
                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync").openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(7000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = c.getOutputStream()) { os.write(bytes); }
                c.getResponseCode();
            } catch (Exception ignored) {
            } finally { if (c != null) c.disconnect(); }
        });
    }

    public static void sendToTvAsync(final Context ctx, final String title, final String url, final int type,
                                     final String grp, final String logo, final String seriesName, final CastCallback cb) {
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) {
            if (cb != null) MAIN.post(() -> cb.onDone(false, "Faça login novamente."));
            return;
        }
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                JSONObject body = new JSONObject();
                body.put("title", title != null ? title : "Vídeo");
                body.put("url", url != null ? url : "");
                body.put("type", type);
                body.put("group", grp != null ? grp : "");
                body.put("logo", logo != null ? logo : "");
                body.put("series_name", seriesName != null ? seriesName : "");
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);

                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync?action=cast").openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = c.getOutputStream()) { os.write(bytes); }
                int code = c.getResponseCode();
                final boolean ok = (code == 200);
                if (cb != null) {
                    MAIN.post(() -> cb.onDone(ok, ok
                            ? "Enviado para sua TV — abra a tela inicial do Surubim na TV"
                            : "Não foi possível enviar agora (verifique a tabela user_sync)."));
                }
            } catch (Exception e) {
                if (cb != null) MAIN.post(() -> cb.onDone(false, "Erro de conexão ao enviar para a TV."));
            } finally { if (c != null) c.disconnect(); }
        });
    }
}
