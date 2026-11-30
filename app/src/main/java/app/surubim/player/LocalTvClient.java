package app.surubim.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Cliente Wi-Fi Local para Fire TV (porta 8765):
 * - Custo R$ 0: conversa direto na rede local sem tocar em Vercel ou Supabase.
 * - Zero polling em segundo plano: só envia 1 requisição quando o usuário toca.
 */
public final class LocalTvClient {
    public static final int DEFAULT_PORT = 8765;
    private static final String PREF_IP = "local_tv_ip";
    private static final String PREF_PIN = "local_tv_pin";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onResult(boolean ok, String message);
    }

    private LocalTvClient() {}

    public static String getSavedIp(Context ctx) {
        if (ctx == null) return "";
        return ApiClient.prefs(ctx).getString(PREF_IP, "").trim();
    }

    public static String getSavedPin(Context ctx) {
        if (ctx == null) return "";
        return ApiClient.prefs(ctx).getString(PREF_PIN, "").trim();
    }

    public static boolean isConfigured(Context ctx) {
        return !getSavedIp(ctx).isEmpty() && !getSavedPin(ctx).isEmpty();
    }

    public static void saveConnection(Context ctx, String ip, String pin) {
        if (ctx == null) return;
        SharedPreferences.Editor ed = ApiClient.prefs(ctx).edit();
        ed.putString(PREF_IP, cleanIp(ip));
        ed.putString(PREF_PIN, pin == null ? "" : pin.trim());
        ed.apply();
    }

    public static void clearConnection(Context ctx) {
        if (ctx == null) return;
        ApiClient.prefs(ctx).edit().remove(PREF_IP).remove(PREF_PIN).apply();
    }

    public static String cleanIp(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("http://") || s.startsWith("https://")) {
            try {
                Uri u = Uri.parse(s);
                if (u.getHost() != null && !u.getHost().isEmpty()) {
                    return u.getHost().trim();
                }
            } catch (Exception ignored) {}
        }
        int slash = s.indexOf('/');
        if (slash > 0) s = s.substring(0, slash);
        int colon = s.indexOf(':');
        if (colon > 0) s = s.substring(0, colon);
        return s.trim();
    }

    /**
     * Aceita tanto IP puro ("192.168.0.15") quanto link completo ("http://192.168.0.15:8765/?p=4821").
     * Retorna [ip, pinExtraidoOuFallback].
     */
    public static String[] parseInput(String rawIpOrUrl, String rawPin) {
        String ip = cleanIp(rawIpOrUrl);
        String pin = rawPin == null ? "" : rawPin.trim();
        if (rawIpOrUrl != null && rawIpOrUrl.contains("p=")) {
            try {
                Uri u = Uri.parse(rawIpOrUrl.trim().startsWith("http") ? rawIpOrUrl.trim() : ("http://" + rawIpOrUrl.trim()));
                String qp = u.getQueryParameter("p");
                if (qp != null && !qp.trim().isEmpty()) pin = qp.trim();
                if (u.getHost() != null && !u.getHost().isEmpty()) ip = u.getHost().trim();
            } catch (Exception ignored) {}
        }
        return new String[]{ip, pin};
    }

    public static void testAndSave(final Context ctx, final String rawIpOrUrl, final String rawPin, final Callback cb) {
        final String[] parsed = parseInput(rawIpOrUrl, rawPin);
        final String ip = parsed[0];
        final String pin = parsed[1];
        if (ip.isEmpty() || pin.isEmpty()) {
            post(cb, false, "Informe o IP da Fire TV e o PIN de 4 dígitos.");
            return;
        }
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String urlStr = "http://" + ip + ":" + DEFAULT_PORT + "/api/quick?p=" + URLEncoder.encode(pin, "UTF-8") + "&tab=recent";
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(2800);
                conn.setReadTimeout(3000);
                int code = conn.getResponseCode();
                if (code == 200) {
                    saveConnection(ctx, ip, pin);
                    post(cb, true, "Fire TV conectada em " + ip + " (Wi-Fi Local)");
                } else if (code == 403) {
                    post(cb, false, "PIN inválido. Confira o código atual na tela da Fire TV.");
                } else {
                    post(cb, false, "A Fire TV respondeu HTTP " + code + ".");
                }
            } catch (Exception e) {
                post(cb, false, "Não foi possível achar a TV em " + ip + ". Verifique se estão no mesmo Wi-Fi e com o Surubim aberto na Fire TV.");
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    public static void sendPlay(final Context ctx, final String title, final String url, final int type,
                                final String grp, final String logo, final String seriesName,
                                final long posMs, final Callback cb) {
        final String ip = getSavedIp(ctx);
        final String pin = getSavedPin(ctx);
        if (ip.isEmpty() || pin.isEmpty()) {
            post(cb, false, "Conecte sua Fire TV primeiro em Conectar TV (Wi-Fi Local).");
            return;
        }
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("title", title != null ? title : "");
                body.put("url", url != null ? url : "");
                body.put("type", type);
                body.put("group", grp != null ? grp : "");
                body.put("logo", logo != null ? logo : "");
                body.put("series_name", seriesName != null ? seriesName : "");
                if (posMs > 0) body.put("pos_ms", posMs);
                postJson(ip, pin, "/api/play", body.toString(),
                        "Abrindo na Fire TV: " + (title != null ? title : "vídeo"), cb);
            } catch (Exception e) {
                post(cb, false, "Erro ao preparar envio para a TV.");
            }
        }).start();
    }

    public static void sendCmd(final Context ctx, final String op, final long deltaMs, final Callback cb) {
        final String ip = getSavedIp(ctx);
        final String pin = getSavedPin(ctx);
        if (ip.isEmpty() || pin.isEmpty()) {
            post(cb, false, "Nenhuma Fire TV conectada no Wi-Fi Local.");
            return;
        }
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("op", op != null ? op : "");
                body.put("delta_ms", deltaMs);
                postJson(ip, pin, "/api/cmd", body.toString(), "Comando enviado", cb);
            } catch (Exception e) {
                post(cb, false, "Erro ao enviar comando.");
            }
        }).start();
    }

    private static void postJson(String ip, String pin, String path, String jsonBody, String okMsg, Callback cb) {
        HttpURLConnection conn = null;
        try {
            String urlStr = "http://" + ip + ":" + DEFAULT_PORT + path + "?p=" + URLEncoder.encode(pin, "UTF-8");
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(2800);
            conn.setReadTimeout(3500);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
                os.flush();
            }
            int code = conn.getResponseCode();
            String resp = readAll(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
            if (code == 403) {
                post(cb, false, "PIN expirado. Abra Conectar Celular na Fire TV e atualize o PIN.");
                return;
            }
            JSONObject j = resp.startsWith("{") ? new JSONObject(resp) : null;
            if (code == 200 && (j == null || j.optBoolean("ok", true))) {
                post(cb, true, okMsg);
            } else {
                String err = (j != null && !j.optString("error", "").isEmpty())
                        ? j.optString("error")
                        : "Não foi possível comunicar com a Fire TV.";
                post(cb, false, err);
            }
        } catch (Exception e) {
            post(cb, false, "Sem resposta da Fire TV (" + ip + "). Confira se está no mesmo Wi-Fi.");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream is) {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        } catch (Exception ignored) {}
        return sb.toString().trim();
    }

    private static void post(final Callback cb, final boolean ok, final String msg) {
        if (cb == null) return;
        MAIN.post(() -> cb.onResult(ok, msg));
    }
}
