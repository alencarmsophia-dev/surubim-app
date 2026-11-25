package app.surubim.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.ActivityInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    // >>> Endereço do seu site. Troque aqui se mudar de domínio.
    static final String SITE = "https://surubim-online.vercel.app/";

    // Garante que o player (dentro de um iframe) possa entrar em tela cheia.
    static final String FS_FIX =
        "(function(){if(window.__suFs)return;window.__suFs=1;"
        + "function fix(f){try{f.setAttribute('allowfullscreen','');"
        + "var a=f.getAttribute('allow')||'';"
        + "if(a.indexOf('fullscreen')<0)f.setAttribute('allow',(a?a+'; ':'')+'fullscreen; autoplay; picture-in-picture');}catch(e){}}"
        + "function scan(n){if(!n||n.nodeType!==1)return;if(n.tagName==='IFRAME')fix(n);"
        + "var l=n.querySelectorAll?n.querySelectorAll('iframe'):[];for(var i=0;i<l.length;i++)fix(l[i]);}"
        + "new MutationObserver(function(ms){ms.forEach(function(m){m.addedNodes.forEach(scan);});})"
        + ".observe(document,{childList:true,subtree:true});"
        + "var all=document.querySelectorAll('iframe');for(var i=0;i<all.length;i++)fix(all[i]);})();";

    private FrameLayout root;
    private WebView web;
    private boolean checkingUpdate = false;
    private String userAgent = "";
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        userAgent = s.getUserAgentString();
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setAllowFileAccess(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.addJavascriptInterface(new Bridge(), "SurubimApp");
        web.setBackgroundColor(0xFF000000);
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());

        if (b == null) web.loadUrl(SITE);
        else web.restoreState(b);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            hideCustom();
        } else if (web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() { super.onPause(); web.onPause(); }

    @Override
    protected void onResume() { super.onResume(); web.onResume(); maybeCheckUpdate(); }

    @Override
    protected void onDestroy() {
        if (web != null) { root.removeView(web); web.destroy(); }
        super.onDestroy();
    }

    // ---------- aviso de nova versão do app ----------
    // Lê SITE + "app-version.json" ({"versionCode":109,"name":"1.4","url":"https://.../Surubim.apk"})
    // e compara com o versionCode instalado. Só avisa; quem instala é a pessoa.
    // Arquivo ausente, sem internet ou qualquer erro: não avisa e não atrapalha.
    private static final long CHECK_EVERY_MS = 6L * 3600 * 1000;  // confere no máximo a cada 6 h
    private static final long SNOOZE_MS = 24L * 3600 * 1000;      // "Depois" esconde o aviso por 24 h

    private long installedCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return Long.MAX_VALUE; // sem saber a versão instalada, nunca avisa
        }
    }

    private void maybeCheckUpdate() {
        if (checkingUpdate) return;
        final SharedPreferences sp = getSharedPreferences("upd", MODE_PRIVATE);
        final long now = System.currentTimeMillis();
        if (now - sp.getLong("last", 0) < CHECK_EVERY_MS) return;
        checkingUpdate = true;
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(SITE + "app-version.json").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Cache-Control", "no-cache");
                if (c.getResponseCode() != 200) return;
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[4096];
                    int k;
                    while ((k = in.read(buf)) > 0) bo.write(buf, 0, k);
                }
                JSONObject j = new JSONObject(bo.toString("UTF-8"));
                final long remote = j.optLong("versionCode", 0);
                final String name = j.optString("name", "");
                final String url = j.optString("url", SITE + "Surubim.apk");
                if (remote <= 0 || !url.startsWith("https://")) return;
                sp.edit().putLong("last", now).apply();
                boolean snoozed = sp.getLong("skip_code", 0) == remote && now < sp.getLong("skip_until", 0);
                if (remote > installedCode() && !snoozed) {
                    runOnUiThread(() -> showUpdate(remote, url, name));
                }
            } catch (Exception ignored) {
            } finally {
                checkingUpdate = false;
            }
        }).start();
    }

    private void showUpdate(final long code, final String url, String name) {
        if (isFinishing() || isDestroyed() || customView != null) return;
        final Runnable later = () -> getSharedPreferences("upd", MODE_PRIVATE).edit()
                .putLong("skip_code", code).putLong("skip_until", System.currentTimeMillis() + SNOOZE_MS).apply();
        try {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Nova versão disponível")
                    .setMessage("Há uma versão mais nova do app" + (name.isEmpty() ? "" : " (" + name + ")")
                            + ". Toque em Baixar e, quando o arquivo terminar de baixar, abra-o para atualizar.")
                    .setPositiveButton("Baixar", (d, w) -> {
                        later.run();
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "Não foi possível abrir o link de download.", Toast.LENGTH_LONG).show();
                        }
                    })
                    .setNegativeButton("Depois", (d, w) -> later.run())
                    .setOnCancelListener(d -> later.run())
                    .show();
        } catch (Exception ignored) { }
    }

    // ---------- downloads (aba Downloads) ----------
    // O app baixa direto do servidor do provedor (DownloadManager do Android: segundo plano,
    // notificação e retomada) e guarda em Android/data/<app>/files/Movies/Surubim.
    // O site toca o arquivo pelo endereço interno /__dl/<arquivo> (ver serveDownload).
    private static final String[] VIDEO_EXT = {"mp4", "mkv", "avi", "ts", "webm", "mov", "m4v", "mpg", "mpeg", "flv", "wmv"};

    private File dlDir() {
        File base = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (base == null) return null;
        File d = new File(base, "Surubim");
        if (!d.isDirectory() && !d.mkdirs()) return null;
        return d;
    }

    private JSONArray dlLoad() {
        try {
            return new JSONArray(getSharedPreferences("dl", MODE_PRIVATE).getString("items", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void dlSave(JSONArray a) {
        getSharedPreferences("dl", MODE_PRIVATE).edit().putString("items", a.toString()).apply();
    }

    private static String dlExt(String url) {
        try {
            String p = Uri.parse(url).getPath();
            if (p == null) return "mp4";
            int i = p.lastIndexOf('.');
            if (i < 0 || i < p.lastIndexOf('/')) return "mp4";
            return p.substring(i + 1).toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return "mp4";
        }
    }

    private static String dlSafe(String title) {
        String t = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ").trim().replaceAll("\\s+", "_");
        if (t.length() > 80) t = t.substring(0, 80);
        return t.isEmpty() ? "video" : t;
    }

    private static String dlJson(boolean ok, String msg) {
        try {
            return new JSONObject().put("ok", ok).put("msg", msg).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private JSONObject dlInfo(DownloadManager dm, JSONObject it, File dir) throws Exception {
        String state = "erro", reason = "";
        long done = 0, total = 0;
        Cursor c = dm.query(new DownloadManager.Query().setFilterById(it.optLong("dm", -1)));
        try {
            if (c != null && c.moveToFirst()) {
                int st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                if (st == DownloadManager.STATUS_SUCCESSFUL) state = "pronto";
                else if (st == DownloadManager.STATUS_FAILED) reason = "código " + c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                else if (st == DownloadManager.STATUS_PAUSED) state = "pausado";
                else state = "baixando";
            } else {
                reason = "removido da lista do sistema";
            }
        } finally {
            if (c != null) c.close();
        }
        if (state.equals("pronto")) {
            File f = dir == null ? null : new File(dir, it.optString("file"));
            if (f == null || !f.isFile()) {
                state = "erro";
                reason = "arquivo não encontrado";
            } else {
                done = f.length();
                total = done;
            }
        }
        return new JSONObject().put("id", it.optString("id")).put("title", it.optString("title"))
                .put("file", it.optString("file")).put("state", state).put("done", done)
                .put("total", total).put("reason", reason);
    }

    private static String dlMime(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".mkv")) return "video/x-matroska";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".ts")) return "video/mp2t";
        if (n.endsWith(".avi")) return "video/x-msvideo";
        if (n.endsWith(".mov")) return "video/quicktime";
        return "video/mp4";
    }

    /** Entrega o arquivo baixado ao player, com suporte a Range (avançar e voltar no vídeo). */
    private WebResourceResponse serveDownload(Uri u, WebResourceRequest r) {
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        try {
            File dir = dlDir();
            String seg = u.getLastPathSegment();
            String name = seg == null ? "" : new File(seg).getName();
            File f = (dir == null || name.isEmpty()) ? null : new File(dir, name);
            if (f == null || !f.isFile()) {
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, new ByteArrayInputStream(new byte[0]));
            }
            long len = f.length(), start = 0, end = len - 1;
            boolean partial = false;
            String rg = r.getRequestHeaders().get("Range");
            if (rg != null && rg.startsWith("bytes=")) {
                try {
                    String[] p = rg.substring(6).trim().split("-", 2);
                    if (p[0].isEmpty() && p.length > 1) {
                        start = Math.max(0, len - Long.parseLong(p[1].trim()));
                    } else {
                        start = Long.parseLong(p[0].trim());
                        if (p.length > 1 && !p[1].trim().isEmpty()) end = Math.min(end, Long.parseLong(p[1].trim()));
                    }
                    partial = start >= 0 && start <= end;
                } catch (Exception e) {
                    partial = false;
                }
                if (!partial) {
                    start = 0;
                    end = len - 1;
                }
            }
            FileInputStream in = new FileInputStream(f);
            long skip = start;
            while (skip > 0) {
                long k = in.skip(skip);
                if (k <= 0) break;
                skip -= k;
            }
            long count = end - start + 1;
            h.put("Accept-Ranges", "bytes");
            h.put("Content-Length", String.valueOf(count));
            if (partial) h.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
            return new WebResourceResponse(dlMime(name), null, partial ? 206 : 200, partial ? "Partial Content" : "OK", h, new LimitedStream(in, count));
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "utf-8", 500, "Error", h, new ByteArrayInputStream(new byte[0]));
        }
    }

    private static class LimitedStream extends FilterInputStream {
        private long left;

        LimitedStream(InputStream in, long n) {
            super(in);
            left = n;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) return -1;
            int b = super.read();
            if (b >= 0) left--;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int n = super.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }
    }

    // ---------- tela cheia do vídeo ----------
    private void showCustom(View v, WebChromeClient.CustomViewCallback cb) {
        if (customView != null) { cb.onCustomViewHidden(); return; }
        customView = v;
        customCb = cb;
        web.setVisibility(View.GONE);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        root.addView(v, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        immersive(true);
    }

    private void hideCustom() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        if (customCb != null) customCb.onCustomViewHidden();
        customCb = null;
        web.setVisibility(View.VISIBLE);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
        immersive(false);
    }

    @SuppressWarnings("deprecation")
    private void immersive(boolean on) {
        View d = getWindow().getDecorView();
        if (on) {
            d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    /** Chamada pelo botão "Sair da conta" do player. */
    private class Bridge {
        /**
         * "Assistir em app externo": abre o link do vídeo no Web Video Caster, no VLC
         * ou no navegador. kind = "wvc" | "vlc" | "web".
         */
        @JavascriptInterface
        public void openExternal(final String kind, final String url, final String title) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        if (url == null) return;
                        Uri u = Uri.parse(url.trim());
                        String sc = u.getScheme();
                        if (!"http".equalsIgnoreCase(sc) && !"https".equalsIgnoreCase(sc)) {
                            Toast.makeText(MainActivity.this, "Endereço de vídeo inválido.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        String pkg = null;
                        if ("vlc".equals(kind)) pkg = "org.videolan.vlc";
                        else if ("wvc".equals(kind)) pkg = "com.instantbits.cast.webvideo";

                        if (pkg == null) { // navegador
                            Intent web = new Intent(Intent.ACTION_VIEW, u);
                            web.addCategory(Intent.CATEGORY_BROWSABLE);
                            startActivity(web);
                            return;
                        }
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(u, "video/*");
                        i.setPackage(pkg);
                        if (title != null && !title.isEmpty()) i.putExtra("title", title);
                        try {
                            startActivity(i);
                        } catch (ActivityNotFoundException nf) {
                            Toast.makeText(MainActivity.this,
                                    ("vlc".equals(kind) ? "VLC" : "Web Video Caster") + " não está instalado.",
                                    Toast.LENGTH_LONG).show();
                            try {
                                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)));
                            } catch (Exception e2) {
                                startActivity(new Intent(Intent.ACTION_VIEW,
                                        Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)));
                            }
                        }
                    } catch (Exception ex) {
                        Toast.makeText(MainActivity.this, "Não foi possível abrir o app.", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }

        // ---- downloads ----
        @JavascriptInterface
        public String startDownload(String url, String title) {
            try {
                if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return dlJson(false, "Endereço de download inválido.");
                String ext = dlExt(url);
                if (ext.equals("m3u8")) return dlJson(false, "Esse item é uma transmissão (m3u8) e ainda não dá para baixar no app.");
                if (!Arrays.asList(VIDEO_EXT).contains(ext)) ext = "mp4";
                File dir = dlDir();
                if (dir == null) return dlJson(false, "Sem acesso ao armazenamento do aparelho.");
                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);

                JSONArray items = dlLoad(), keep = new JSONArray();
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.getJSONObject(i);
                    if (url.equals(it.optString("url"))) {
                        if (!"erro".equals(dlInfo(dm, it, dir).optString("state"))) return dlJson(false, "Esse item já está em Downloads.");
                        dm.remove(it.optLong("dm", -1)); // tentativa anterior falhou: recomeça do zero
                        new File(dir, it.optString("file")).delete();
                        continue;
                    }
                    keep.put(it);
                }

                String id = Long.toString(System.currentTimeMillis(), 36);
                String file = dlSafe(title) + "_" + id + "." + ext;
                DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(url));
                rq.setTitle(title == null || title.trim().isEmpty() ? "Surubim" : title);
                rq.setDescription("Surubim");
                rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                rq.setAllowedOverMetered(true);
                rq.setAllowedOverRoaming(true);
                if (!userAgent.isEmpty()) rq.addRequestHeader("User-Agent", userAgent);
                rq.setDestinationInExternalFilesDir(MainActivity.this, Environment.DIRECTORY_MOVIES, "Surubim/" + file);
                long dmId = dm.enqueue(rq);

                keep.put(new JSONObject().put("id", id).put("dm", dmId).put("title", title == null ? "" : title)
                        .put("file", file).put("url", url).put("t", System.currentTimeMillis()));
                dlSave(keep);
                return dlJson(true, "Download iniciado. Veja em Downloads, no menu ⋮.");
            } catch (Exception e) {
                return dlJson(false, "Não foi possível iniciar o download.");
            }
        }

        @JavascriptInterface
        public String listDownloads() {
            JSONArray out = new JSONArray();
            try {
                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                File dir = dlDir();
                JSONArray items = dlLoad();
                for (int i = items.length() - 1; i >= 0; i--) out.put(dlInfo(dm, items.getJSONObject(i), dir));
            } catch (Exception ignored) { }
            return out.toString();
        }

        @JavascriptInterface
        public boolean deleteDownload(String id) {
            try {
                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                File dir = dlDir();
                JSONArray items = dlLoad(), keep = new JSONArray();
                boolean found = false;
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.getJSONObject(i);
                    if (!found && it.optString("id").equals(id)) {
                        found = true;
                        dm.remove(it.optLong("dm", -1));
                        if (dir != null) new File(dir, it.optString("file")).delete();
                    } else {
                        keep.put(it);
                    }
                }
                dlSave(keep);
                return found;
            } catch (Exception e) {
                return false;
            }
        }

        /** Identificador estável deste aparelho (o Painel usa para contar aparelhos por usuário). */
        @JavascriptInterface
        public String deviceId() {
            try {
                String a = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
                byte[] h = MessageDigest.getInstance("SHA-256").digest(("surubim|" + a).getBytes("UTF-8"));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 12; i++) sb.append(String.format("%02x", h[i]));
                return sb.toString();
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void logout() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    hideCustom();
                    web.loadUrl("about:blank");
                    web.postDelayed(new Runnable() {
                        @Override public void run() {
                            WebStorage.getInstance().deleteAllData();
                            CookieManager cm = CookieManager.getInstance();
                            cm.removeAllCookies(null);
                            cm.flush();
                            web.clearCache(true);
                            web.clearHistory();
                            web.loadUrl(SITE);
                        }
                    }, 500);
                }
            });
        }
    }

    private class Chrome extends WebChromeClient {
        @Override public void onShowCustomView(View v, CustomViewCallback cb) { showCustom(v, cb); }
        @Override public void onHideCustomView() { hideCustom(); }

        // O WebView ignora alert()/confirm() se o app não os implementa (confirm() devolvia
        // "não" na hora, e botões como "Sair" pareciam mortos). Aqui viram diálogos nativos.
        @Override
        public boolean onJsAlert(WebView v, String url, String message, final JsResult result) {
            if (isFinishing()) { result.cancel(); return true; }
            new AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage(message)
                    .setPositiveButton("OK", (d, w) -> result.confirm())
                    .setOnCancelListener(d -> result.cancel())
                    .show();
            return true;
        }

        @Override
        public boolean onJsConfirm(WebView v, String url, String message, final JsResult result) {
            if (isFinishing()) { result.cancel(); return true; }
            new AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage(message)
                    .setPositiveButton("OK", (d, w) -> result.confirm())
                    .setNegativeButton("Cancelar", (d, w) -> result.cancel())
                    .setOnCancelListener(d -> result.cancel())
                    .show();
            return true;
        }
    }

    private class Client extends WebViewClient {

        @Override
        public void onPageStarted(WebView v, String url, Bitmap icon) {
            super.onPageStarted(v, url, icon);
            v.evaluateJavascript(FS_FIX, null);
        }

        @Override
        public void onPageFinished(WebView v, String url) {
            super.onPageFinished(v, url);
            v.evaluateJavascript(FS_FIX, null);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String sc = r.getUrl().getScheme();
            if ("intent".equals(sc)) { // rede de segurança: links intent:// do site (VLC / Web Video Caster)
                String raw = r.getUrl().toString();
                try {
                    Intent it = Intent.parseUri(raw, Intent.URI_INTENT_SCHEME);
                    it.addCategory(Intent.CATEGORY_BROWSABLE);
                    it.setComponent(null);
                    it.setSelector(null);
                    startActivity(it);
                } catch (ActivityNotFoundException nf) {
                    try {
                        String fb = Intent.parseUri(raw, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url");
                        if (fb != null) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fb)));
                    } catch (Exception ignored) { }
                } catch (Exception ignored) { }
                return true;
            }
            if ("http".equals(sc) || "https".equals(sc) || "blob".equals(sc)
                    || "about".equals(sc) || "data".equals(sc)) return false;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()));
            } catch (Exception ignored) { }
            return true;
        }

        /**
         * Pedidos http:// (vídeo, listas HLS etc.) passam pelo próprio app, que
         * acrescenta o cabeçalho CORS. Assim o hls.js/mpegts.js lê servidores
         * que não liberam CORS. Se algo falhar, devolve null e o WebView faz o
         * pedido normal (conteúdo misto já está liberado).
         */
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if ("https".equals(u.getScheme()) && u.getHost() != null && u.getHost().equals(Uri.parse(SITE).getHost())
                    && u.getPath() != null && u.getPath().startsWith("/__dl/")) {
                return serveDownload(u, r);
            }
            if (!"http".equals(u.getScheme())) return null;
            if (!"GET".equalsIgnoreCase(r.getMethod())) return null;
            try {
                String target = u.toString();
                HttpURLConnection c = null;
                for (int i = 0; i < 6; i++) {
                    c = (HttpURLConnection) new URL(target).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(40000);
                    c.setInstanceFollowRedirects(false);
                    for (Map.Entry<String, String> e : r.getRequestHeaders().entrySet()) {
                        String k = e.getKey();
                        if (k.equalsIgnoreCase("Origin") || k.equalsIgnoreCase("Referer")
                                || k.equalsIgnoreCase("Accept-Encoding")
                                || k.equalsIgnoreCase("Host")) continue;
                        c.setRequestProperty(k, e.getValue());
                    }
                    int rc = c.getResponseCode();
                    if (rc >= 300 && rc < 400) {
                        String loc = c.getHeaderField("Location");
                        if (loc == null) break;
                        target = new URL(new URL(target), loc).toString();
                        c.disconnect();
                        c = null;
                        continue;
                    }
                    break;
                }
                if (c == null) return null;

                int code = c.getResponseCode();
                if (code < 200 || code > 599 || (code >= 300 && code < 400)) return null;

                Map<String, String> h = new HashMap<>();
                for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
                    if (e.getKey() == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                    String k = e.getKey().toLowerCase();
                    if (k.equals("content-length") || k.equals("content-range")
                            || k.equals("accept-ranges") || k.equals("content-type")) {
                        h.put(e.getKey(), e.getValue().get(0));
                    }
                }
                h.put("Access-Control-Allow-Origin", "*");
                h.put("Access-Control-Expose-Headers", "Content-Length, Content-Range, Accept-Ranges");

                String ct = c.getContentType();
                String mime = "application/octet-stream";
                String enc = null;
                if (ct != null) {
                    String[] parts = ct.split(";");
                    mime = parts[0].trim();
                    for (int i = 1; i < parts.length; i++) {
                        String p = parts[i].trim();
                        if (p.toLowerCase().startsWith("charset=")) enc = p.substring(8).trim();
                    }
                }
                InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in == null) in = new ByteArrayInputStream(new byte[0]);
                String reason = c.getResponseMessage();
                if (reason == null || reason.isEmpty()) reason = "OK";
                return new WebResourceResponse(mime, enc, code, reason, h, in);
            } catch (Exception ex) {
                return null;
            }
        }
    }
}
