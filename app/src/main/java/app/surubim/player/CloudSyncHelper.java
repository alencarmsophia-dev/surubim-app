package app.surubim.player;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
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


    public static String getLinkedTvCode(Context ctx) {
        return ApiClient.prefs(ctx).getString("linked_tv_code", "").trim();
    }

    public static void setLinkedTvCode(Context ctx, String code) {
        String c = code == null ? "" : code.replaceAll("[^0-9A-Za-z]", "").toUpperCase().trim();
        ApiClient.prefs(ctx).edit().putString("linked_tv_code", c).apply();
    }

    public interface VerifyCallback {
        void onResult(boolean ok, String message);
    }

    public static void verifyTvCodeAsync(final Context ctx, final String rawCode, final VerifyCallback cb) {
        final String code = rawCode == null ? "" : rawCode.replaceAll("[^0-9A-Za-z]", "").toUpperCase().trim();
        if (code.length() < 4) {
            new Handler(Looper.getMainLooper()).post(() -> cb.onResult(false, "Digite o código de 6 dígitos da TV."));
            return;
        }
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                String tok = ApiClient.prefs(ctx).getString("token", "");
                if (tok == null || tok.isEmpty()) {
                    new Handler(Looper.getMainLooper()).post(() -> cb.onResult(false, "Faça login novamente."));
                    return;
                }
                JSONObject body = new JSONObject();
                body.put("action", "tv_code_verify");
                body.put("tv_code", code);
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync").openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                c.setDoOutput(true);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                try (OutputStream os = c.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
                int codeHttp = c.getResponseCode();
                InputStream is = (codeHttp >= 200 && codeHttp < 300) ? c.getInputStream() : c.getErrorStream();
                String resp = "";
                if (is != null) {
                    java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[2048]; int n;
                    while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
                    resp = baos.toString("UTF-8");
                }
                if (codeHttp >= 200 && codeHttp < 300) {
                    setLinkedTvCode(ctx, code);
                    new Handler(Looper.getMainLooper()).post(() -> cb.onResult(true, "TV vinculada! Código " + code + " salvo."));
                } else {
                    String err = "Código não encontrado na TV.";
                    try { JSONObject j = new JSONObject(resp); if (j.has("error")) err = j.optString("error", err); } catch (Exception ignored) {}
                    final String fErr = err;
                    new Handler(Looper.getMainLooper()).post(() -> cb.onResult(false, fErr));
                }
            } catch (Exception e) {
                new Handler(Looper.getMainLooper()).post(() -> cb.onResult(false, "Sem conexão com o servidor."));
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        }).start();
    }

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

    public static void pushNowAsync(final Context ctx) {
        lastPushMs = 0L;
        pushAsync(ctx);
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
        String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) {
            if (cb != null) MAIN.post(() -> cb.onDone(false, "Faça login novamente."));
            return;
        }
        final String initialTok = tok;
        EXEC.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("action", "cast");
                body.put("title", title != null ? title : "Vídeo");
                body.put("url", url != null ? url : "");
                body.put("type", type);
                body.put("group", grp != null ? grp : "");
                body.put("logo", logo != null ? logo : "");
                body.put("series_name", seriesName != null ? seriesName : "");
                String linkedCode = getLinkedTvCode(ctx);
                if (!linkedCode.isEmpty()) body.put("tv_code", linkedCode);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);

                CastResp resp = postCast(initialTok, bytes);
                if (resp.code == 401) {
                    ApiClient.ApiResult ref = ApiClient.refresh(app, initialTok);
                    if (ref != null && ref.code == 200 && ref.json != null) {
                        String newTok = ref.json.optString("token", "");
                        if (!newTok.isEmpty()) {
                            ApiClient.prefs(app).edit().putString("token", newTok).apply();
                            resp = postCast(newTok, bytes);
                        }
                    }
                }

                final boolean ok = (resp.code == 200);
                final String finalMsg;
                if (ok) {
                    finalMsg = "Enviado para sua TV — abra a tela inicial do Surubim na TV";
                } else if (resp.error != null && !resp.error.isEmpty()) {
                    finalMsg = resp.error;
                } else {
                    finalMsg = "Não foi possível enviar para a TV (HTTP " + resp.code + ").";
                }
                if (cb != null) MAIN.post(() -> cb.onDone(ok, finalMsg));
            } catch (Exception e) {
                if (cb != null) MAIN.post(() -> cb.onDone(false, "Erro de conexão ao enviar para a TV."));
            }
        });
    }

    private static class CastResp {
        final int code;
        final String error;
        CastResp(int code, String error) { this.code = code; this.error = error; }
    }

    private static CastResp postCast(String tok, byte[] bytes) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync?action=cast").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Authorization", "Bearer " + tok);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = c.getOutputStream()) { os.write(bytes); }
            int code = c.getResponseCode();
            if (code == 200) return new CastResp(200, null);
            InputStream es = c.getErrorStream();
            String errMsg = null;
            if (es != null) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(es, StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) sb.append(line);
                }
                try {
                    JSONObject ej = new JSONObject(sb.toString());
                    errMsg = ej.optString("error", null);
                } catch (Exception ignored) {}
            }
            return new CastResp(code, errMsg);
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
