package app.surubim.player;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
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
    private static long lastPullMs = 0L;
    private static volatile boolean hasPulledOnce = false;

    public static void forcePullAsync(final Context ctx, final Runnable onUpdated) {
        lastPullMs = 0L;
        pullAsync(ctx, onUpdated);
    }

    public static void pullAsync(final Context ctx, final Runnable onUpdated) {
        final long now = System.currentTimeMillis();
        if (hasPulledOnce && now - lastPullMs < 20000L) return;
        lastPullMs = now;
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        final String pid = ProfileManager.getActiveProfileId(app);
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                String urlStr = ApiClient.SITE + "/api/sync" + (pid.isEmpty() ? "" : ("?profile_id=" + pid));
                c = (HttpURLConnection) new URL(urlStr).openConnection();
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
                JSONArray profs = j.optJSONArray("profiles");
                boolean hadDual = ProfileManager.hasDualProfiles(app);
                if (j.has("profiles")) {
                    ProfileManager.saveProfilesFromJson(app, profs);
                }
                JSONObject spObj = j.optJSONObject("single_profile");
                if (spObj != null) {
                    ProfileManager.applySingleProfileFromJson(app, spObj);
                }
                JSONObject st = j.optJSONObject("state");
                hasPulledOnce = true;
                boolean changed = (st != null && CatalogDb.get(app).importSyncJson(st));
                if ((changed || (!hadDual && ProfileManager.hasDualProfiles(app))) && onUpdated != null) {
                    MAIN.post(onUpdated);
                }
            } catch (Exception ignored) {
            } finally { if (c != null) c.disconnect(); }
        });
    }

    public static void pushAsync(final Context ctx) {
        pushInternal(ctx, false);
    }

    public static void pushNowAsync(final Context ctx) {
        pushInternal(ctx, true);
    }

    private static void pushInternal(final Context ctx, final boolean force) {
        final long now = System.currentTimeMillis();
        if (!force && now - lastPushMs < 6000L) return;
        lastPushMs = now;
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                JSONObject payload = CatalogDb.get(app).exportSyncJson();
                payload.put("sync_replace", hasPulledOnce);
                String pid = ProfileManager.getActiveProfileId(app);
                if (!pid.isEmpty()) payload.put("profile_id", pid);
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
                    finalMsg = "Enviado para sua TV — abrindo no Surubim TV...";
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
                } catch (Exception ignored) { android.util.Log.w("SurubimApp", "SurubimApp err: " + ignored.getMessage()); }
            }
            return new CastResp(code, errMsg);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    public interface ProfileSyncCallback {
        void onDone(boolean synced);
    }

    public static void updateProfileRemoteAsync(final Context ctx, final String profileId, final String name, final String color) {
        updateProfileRemoteAsync(ctx, profileId, name, color, null, null);
    }

    public static void updateProfileRemoteAsync(final Context ctx, final String profileId, final String name, final String color, final String avatar, final ProfileSyncCallback cb) {
        if (ctx == null) {
            if (cb != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.onDone(false));
            return;
        }
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) {
            if (cb != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.onDone(false));
            return;
        }
        EXEC.execute(() -> {
            boolean ok = false;
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync?action=update_profile").openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(7000);
                c.setReadTimeout(8000);
                c.setDoOutput(true);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                JSONObject body = new JSONObject();
                body.put("action", "update_profile");
                if (profileId != null && !profileId.isEmpty()) body.put("profile_id", profileId);
                if (name != null) body.put("name", name);
                if (color != null) body.put("color", color);
                if (avatar != null) body.put("avatar", avatar);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(body.toString().getBytes("UTF-8"));
                }
                int code = c.getResponseCode();
                ok = (code >= 200 && code < 300);
            } catch (Exception ignored) { android.util.Log.w("SurubimApp", "SurubimApp err: " + ignored.getMessage()); }
            finally { if (c != null) try { c.disconnect(); } catch (Exception ignored) { android.util.Log.w("SurubimApp", "SurubimApp err: " + ignored.getMessage()); } }
            final boolean finalOk = ok;
            if (cb != null) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.onDone(finalOk));
            }
        });
    }


    public static void pushExplicitAsync(final Context ctx, final String explicitPid, final JSONObject payload) {
        if (payload == null) return;
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                JSONObject copy = new JSONObject(payload.toString());
                copy.put("sync_replace", true);
                if (explicitPid != null && !explicitPid.isEmpty()) copy.put("profile_id", explicitPid);
                byte[] bytes = copy.toString().getBytes(StandardCharsets.UTF_8);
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

    public static void forcePullProfileAsync(final Context ctx, final String targetPid, final Runnable onUpdated) {
        lastPullMs = System.currentTimeMillis();
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                String urlStr = ApiClient.SITE + "/api/sync" + (targetPid != null && !targetPid.isEmpty() ? ("?profile_id=" + targetPid) : "");
                c = (HttpURLConnection) new URL(urlStr).openConnection();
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
                JSONArray profs = j.optJSONArray("profiles");
                if (profs != null && profs.length() >= 2) {
                    ProfileManager.saveProfilesFromJson(app, profs);
                }
                // Só aplica se o usuário ainda estiver neste perfil!
                if (targetPid != null && !targetPid.isEmpty() && !targetPid.equals(ProfileManager.getActiveProfileId(app))) {
                    return;
                }
                JSONObject st = j.optJSONObject("state");
                hasPulledOnce = true;
                CatalogDb.get(app).replaceSyncJson(st);
                if (st != null && targetPid != null && !targetPid.isEmpty()) {
                    ApiClient.prefs(app).edit().putString("prof_snap_" + targetPid, st.toString()).apply();
                }
                if (onUpdated != null) MAIN.post(onUpdated);
            } catch (Exception ignored) {
            } finally { if (c != null) c.disconnect(); }
        });
    }

}
