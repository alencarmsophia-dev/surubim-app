package app.surubim.player;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.ActivityInfo;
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

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.io.FileOutputStream;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    // >>> Endereço do seu site. Troque aqui se mudar de domínio.
    static final String SITE = "https://surubim-online.vercel.app/";
    // calculado uma vez (antes era refeito a cada pedido do WebView)
    static final String SITE_HOST = Uri.parse(SITE).getHost();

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
        // O app fica sempre em pé. Só gira para o lado no vídeo em tela cheia (ver showCustom).
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);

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
        try { if (dlSrv != null) dlSrv.close(); } catch (Exception ignored) { }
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
    // O app baixa direto do servidor do provedor, pelo mesmo caminho que o player usa
    // (HttpURLConnection, seguindo redirecionamentos, com retomada), e guarda em
    // Android/data/<app>/files/Movies/Surubim. Não precisa de permissão de arquivos.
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

    /** Estado de um download em andamento (vive só enquanto o app está aberto). */
    private static final class DlState {
        volatile long done = 0, total = 0;
        volatile String state = "baixando", reason = "";
        volatile boolean cancel = false;
    }

    private static final class DlHttp extends IOException {
        final int code;
        DlHttp(int code) { super("HTTP " + code); this.code = code; }
    }

    private final Map<String, DlState> dlLive = new ConcurrentHashMap<>();
    private final ExecutorService dlPool = Executors.newFixedThreadPool(2);
    private final Object dlLock = new Object();

    /** Marca no registro que o arquivo terminou (ok) e guarda o tamanho final. */
    private void dlMark(String id, boolean ok, long total) {
        synchronized (dlLock) {
            try {
                JSONArray items = dlLoad();
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.getJSONObject(i);
                    if (it.optString("id").equals(id)) {
                        it.put("ok", ok);
                        it.put("total", total);
                        break;
                    }
                }
                dlSave(items);
            } catch (Exception ignored) { }
        }
    }

    private JSONObject dlInfo(JSONObject it, File dir) throws Exception {
        String id = it.optString("id");
        String state, reason = "";
        long done, total;
        File f = dir == null ? null : new File(dir, it.optString("file"));
        DlState st = dlLive.get(id);
        if (st != null) {
            state = st.state; reason = st.reason; done = st.done; total = st.total;
        } else if (it.optBoolean("ok")) {
            if (f != null && f.isFile()) {
                state = "pronto"; done = f.length(); total = done;
            } else {
                state = "erro"; reason = "arquivo não encontrado"; done = 0; total = 0;
            }
        } else {
            // o app foi fechado no meio do download: dá para retomar de onde parou
            state = "pausado";
            done = (f != null && f.isFile()) ? f.length() : 0;
            total = it.optLong("total", 0);
        }
        return new JSONObject().put("id", id).put("title", it.optString("title"))
                .put("file", it.optString("file")).put("state", state).put("done", done)
                .put("total", total).put("reason", reason);
    }

    private volatile boolean dlChannelOk = false;

    private void dlNotify(String id, String title, DlState st) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26 && !dlChannelOk) {
                nm.createNotificationChannel(new NotificationChannel("dl", "Downloads", NotificationManager.IMPORTANCE_LOW));
                dlChannelOk = true;
            }
            Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "dl") : new Notification.Builder(this);
            nb.setContentTitle(title == null || title.trim().isEmpty() ? "Surubim" : title);
            nb.setOnlyAlertOnce(true);
            if ("baixando".equals(st.state)) {
                nb.setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true);
                if (st.total > 0) {
                    int pct = (int) Math.min(100, st.done * 100 / st.total);
                    nb.setProgress(100, pct, false).setContentText("Baixando " + pct + "%");
                } else {
                    nb.setProgress(0, 0, true).setContentText("Baixando…");
                }
            } else if ("pronto".equals(st.state)) {
                nb.setSmallIcon(android.R.drawable.stat_sys_download_done).setOngoing(false).setAutoCancel(true)
                        .setContentText("Download concluído");
            } else {
                nb.setSmallIcon(android.R.drawable.stat_sys_warning).setOngoing(false).setAutoCancel(true)
                        .setContentText("Download falhou");
            }
            nm.notify(id.hashCode(), nb.build());
        } catch (Throwable ignored) { }
    }

    /** Mostra só servidor e nome do arquivo (sem usuário e senha) para diagnosticar erros. */
    private static String dlMask(String url) {
        try {
            Uri u = Uri.parse(url);
            String seg = u.getLastPathSegment();
            return u.getHost() + "/…/" + (seg == null ? "" : seg);
        } catch (Exception e) {
            return "";
        }
    }

    /** mode 0: como o player (Range desde o início); 1: sem Range; 2: sem Range e como o VLC. */
    private HttpURLConnection dlOpen(String target, long have, int mode) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(target).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept", "*/*");
        c.setRequestProperty("Accept-Encoding", "identity");
        if (mode == 2) c.setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20");
        else if (!userAgent.isEmpty()) c.setRequestProperty("User-Agent", userAgent);
        if (have > 0 || mode == 0) c.setRequestProperty("Range", "bytes=" + have + "-");
        return c;
    }

    /** Roda numa thread: baixa (e retoma, se a rede cair) até terminar ou dar erro definitivo. */
    private void dlWork(JSONObject it, File dir, DlState st) {
        final String id = it.optString("id"), url = it.optString("url"), title = it.optString("title");
        final File f = new File(dir, it.optString("file"));
        int fails = 0, mode = 0;
        dlNotify(id, title, st);
        while (!st.cancel) {
            HttpURLConnection c = null;
            long before = st.done;
            try {
                long have = f.isFile() ? f.length() : 0;
                String target = url;
                int rc;
                for (int i = 0; ; i++) {
                    if (i > 8) throw new IOException("redirecionamentos demais");
                    c = dlOpen(target, have, mode);
                    rc = c.getResponseCode();
                    if (rc >= 300 && rc < 400 && rc != 304) {
                        String loc = c.getHeaderField("Location");
                        c.disconnect();
                        c = null;
                        if (loc == null) throw new IOException("redirecionamento sem destino");
                        target = new URL(new URL(target), loc).toString();
                        continue;
                    }
                    break;
                }
                if (rc == 416 && have > 0) { // o arquivo já estava completo
                    st.total = have; st.done = have;
                    break;
                }
                if (rc != 200 && rc != 206) throw new DlHttp(rc);
                String ct = c.getContentType() == null ? "" : c.getContentType().toLowerCase(Locale.ROOT);
                if (ct.startsWith("text/") || ct.contains("mpegurl") || ct.contains("json")) {
                    throw new IOException("o provedor devolveu uma página em vez do vídeo");
                }
                long len = c.getContentLengthLong();
                boolean append = false;
                if (rc == 206 && have > 0) {
                    append = true;
                    long tot = -1;
                    String cr = c.getHeaderField("Content-Range");
                    if (cr != null && cr.contains("/")) {
                        try { tot = Long.parseLong(cr.substring(cr.lastIndexOf('/') + 1).trim()); } catch (Exception ignored) { }
                    }
                    st.total = tot > 0 ? tot : (len > 0 ? have + len : 0);
                    st.done = have;
                } else {
                    st.total = len > 0 ? len : 0; // sem tamanho: mostra só os MB baixados
                    st.done = 0;
                }
                InputStream in = c.getInputStream();
                FileOutputStream out = new FileOutputStream(f, append);
                try {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    long lastN = 0;
                    while (!st.cancel && (n = in.read(buf)) >= 0) {
                        out.write(buf, 0, n);
                        st.done += n;
                        long now = System.currentTimeMillis();
                        if (now - lastN > 1500) { lastN = now; dlNotify(id, title, st); }
                    }
                } finally {
                    try { out.close(); } catch (Exception ignored) { }
                    try { in.close(); } catch (Exception ignored) { }
                }
                if (st.cancel) break;
                long size = f.length();
                if (st.total > 0 && size < st.total) throw new IOException("a conexão caiu");
                if (size <= 0) throw new IOException("o provedor não enviou dados");
                st.total = size; st.done = size;
                break;
            } catch (DlHttp e) {
                if ((e.code == 400 || e.code == 403 || e.code == 404 || e.code == 405 || e.code == 406) && mode < 2 && st.done == before) {
                    mode++; // o provedor pode responder diferente conforme o pedido: tenta o próximo jeito
                    continue;
                }
                boolean retry = e.code >= 500 || e.code == 408 || e.code == 429;
                if (!retry || ++fails > 3) {
                    st.state = "erro"; st.reason = "HTTP " + e.code + "|" + dlMask(url);
                    dlNotify(id, title, st);
                    return;
                }
            } catch (Exception e) {
                if (st.done > before) fails = 0;
                if (++fails > 6) {
                    String m = e.getMessage();
                    st.state = "erro";
                    st.reason = (m == null || m.isEmpty()) ? "falha de rede" : m;
                    dlNotify(id, title, st);
                    return;
                }
            } finally {
                if (c != null) c.disconnect();
            }
            if (st.cancel) break;
            if (st.done > before) fails = 0;
            try { Thread.sleep(3000L * Math.max(1, fails)); } catch (InterruptedException ie) { break; }
        }
        if (st.cancel) return;
        st.state = "pronto";
        dlMark(id, true, f.length());
        dlLive.remove(id);
        dlNotify(id, title, st);
    }

    private void dlStart(JSONObject it, File dir) {
        DlState st = new DlState();
        File f = new File(dir, it.optString("file"));
        st.done = f.isFile() ? f.length() : 0;
        st.total = it.optLong("total", 0);
        dlLive.put(it.optString("id"), st);
        final JSONObject item = it;
        final File d = dir;
        dlPool.execute(new Runnable() {
            @Override public void run() { dlWork(item, d, st); }
        });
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

    // ---------- mini servidor local para tocar os downloads ----------
    // O <video> do WebView não recebe o cabeçalho Range de forma confiável pelo
    // shouldInterceptRequest: ao avançar/voltar ele pedia um trecho, recebia o arquivo
    // inteiro (200) e ficava carregando para sempre. Por isso o app serve os arquivos
    // por um servidor HTTP próprio, só neste aparelho (127.0.0.1) e com um segredo na
    // rota, e o Chromium faz o Range sozinho, como num servidor de verdade.
    private ServerSocket dlSrv;
    private final String dlToken = UUID.randomUUID().toString().replace("-", "");
    private final ExecutorService dlHttpPool = Executors.newCachedThreadPool();

    private synchronized int dlServerPort() {
        try {
            if (dlSrv == null || dlSrv.isClosed()) {
                final ServerSocket ss = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
                dlSrv = ss;
                Thread t = new Thread(new Runnable() {
                    @Override public void run() {
                        while (!ss.isClosed()) {
                            try {
                                final Socket s = ss.accept();
                                dlHttpPool.execute(new Runnable() {
                                    @Override public void run() { dlHandle(s); }
                                });
                            } catch (IOException e) {
                                break;
                            }
                        }
                    }
                }, "dl-http");
                t.setDaemon(true);
                t.start();
            }
            return dlSrv.getLocalPort();
        } catch (Exception e) {
            return 0;
        }
    }

    private static String dlReadLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) throw new IOException("linha grande");
        }
        return (c < 0 && sb.length() == 0) ? null : sb.toString();
    }

    private static void dlHead(OutputStream out, String status, String extra) throws IOException {
        String h = "HTTP/1.1 " + status + "\r\n" + extra
                + "Access-Control-Allow-Origin: *\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes(StandardCharsets.ISO_8859_1));
    }

    private void dlHandle(Socket s) {
        try {
            s.setSoTimeout(20000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String req = dlReadLine(in);
            if (req == null) return;
            String range = null, line;
            int guard = 0;
            while ((line = dlReadLine(in)) != null && !line.isEmpty() && ++guard < 64) {
                if (line.regionMatches(true, 0, "range:", 0, 6)) range = line.substring(6).trim();
            }
            String[] rp = req.split(" ");
            boolean head = rp.length > 1 && "HEAD".equals(rp[0]);
            if (rp.length < 2 || (!head && !"GET".equals(rp[0]))) {
                dlHead(out, "405 Method Not Allowed", "Content-Length: 0\r\n");
                return;
            }
            String path = rp[1];
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            String pre = "/" + dlToken + "/";
            File dir = dlDir();
            File f = null;
            if (dir != null && path.startsWith(pre)) {
                String name = new File(Uri.decode(path.substring(pre.length()))).getName();
                if (!name.isEmpty()) f = new File(dir, name);
            }
            if (f == null || !f.isFile()) {
                dlHead(out, "404 Not Found", "Content-Length: 0\r\n");
                return;
            }
            long len = f.length(), start = 0, end = len - 1;
            boolean partial = false;
            if (range != null && range.startsWith("bytes=") && len > 0) {
                try {
                    String spec = range.substring(6).split(",")[0].trim();
                    String[] p = spec.split("-", 2);
                    if (p[0].isEmpty()) {
                        long n = Long.parseLong(p[1].trim());
                        start = Math.max(0, len - n);
                    } else {
                        start = Long.parseLong(p[0].trim());
                        if (p.length > 1 && !p[1].trim().isEmpty()) end = Math.min(end, Long.parseLong(p[1].trim()));
                    }
                    if (start >= len) {
                        dlHead(out, "416 Range Not Satisfiable", "Content-Range: bytes */" + len + "\r\nContent-Length: 0\r\n");
                        return;
                    }
                    partial = start <= end;
                } catch (Exception e) {
                    partial = false;
                }
                if (!partial) { start = 0; end = len - 1; }
            }
            long count = len == 0 ? 0 : end - start + 1;
            String hd = "Content-Type: " + dlMime(f.getName()) + "\r\nAccept-Ranges: bytes\r\nContent-Length: " + count + "\r\n"
                    + (partial ? "Content-Range: bytes " + start + "-" + end + "/" + len + "\r\n" : "");
            dlHead(out, partial ? "206 Partial Content" : "200 OK", hd);
            if (head || count == 0) { out.flush(); return; }
            s.setSoTimeout(0);
            RandomAccessFile raf = new RandomAccessFile(f, "r");
            try {
                raf.seek(start);
                byte[] buf = new byte[64 * 1024];
                long left = count;
                while (left > 0) {
                    int n = raf.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n <= 0) break;
                    out.write(buf, 0, n);
                    left -= n;
                }
                out.flush();
            } finally {
                try { raf.close(); } catch (Exception ignored) { }
            }
        } catch (Exception ignored) {
            // o player cancela o pedido ao avançar/voltar: é normal
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    /**
     * Fecha a conexão com o provedor quando o WebView cancela o pedido (ex.: ao avançar).
     * Se o corpo foi lido até o fim, a conexão volta para o "pool" e é reaproveitada pelo próximo
     * pedido (antes era sempre derrubada: cada trecho HLS abria uma conexão nova, com DNS e TCP).
     */
    private static class ConnStream extends FilterInputStream {
        private final HttpURLConnection conn;
        private boolean eof = false;

        ConnStream(InputStream in, HttpURLConnection c) {
            super(in);
            conn = c;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b < 0) eof = true;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n < 0) eof = true;
            return n;
        }

        @Override
        public void close() throws IOException {
            try { super.close(); } catch (IOException ignored) { }
            if (!eof) {
                try { conn.disconnect(); } catch (Exception ignored) { }
            }
        }
    }

    // ---------- tela cheia do vídeo ----------
    private void showCustom(View v, WebChromeClient.CustomViewCallback cb) {
        if (customView != null) { cb.onCustomViewHidden(); return; }
        customView = v;
        customCb = cb;
        web.setVisibility(View.GONE);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR); // gira para o lado só quando o celular for girado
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
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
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
    /** Android 13+: pede a permissão de notificação (só aparece se o manifesto a declarar). */
    private void askNotifyPermission() {
        if (Build.VERSION.SDK_INT < 33) return;
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
                    }
                } catch (Throwable ignored) { }
            }
        });
    }

    private class Bridge {
        /** Endereço local (127.0.0.1) para tocar um download no <video>, com avançar/voltar. */
        @JavascriptInterface
        public String dlUrl(String file) {
            try {
                if (file == null || file.isEmpty()) return "";
                int p = dlServerPort();
                if (p == 0) return "";
                return "http://127.0.0.1:" + p + "/" + dlToken + "/" + Uri.encode(file);
            } catch (Exception e) {
                return "";
            }
        }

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

                synchronized (dlLock) {
                    JSONArray items = dlLoad();
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject it = items.getJSONObject(i);
                        if (!url.equals(it.optString("url"))) continue;
                        String state = dlInfo(it, dir).optString("state");
                        if ("pronto".equals(state)) return dlJson(false, "Esse item já está em Downloads.");
                        if ("baixando".equals(state)) return dlJson(false, "Esse item já está sendo baixado.");
                        dlLive.remove(it.optString("id"));
                        dlStart(it, dir); // parado ou com erro: continua de onde parou
                        return dlJson(true, "Retomando o download. Veja no botão de download, no topo.");
                    }
                    String id = Long.toString(System.currentTimeMillis(), 36);
                    String file = dlSafe(title) + "_" + id + "." + ext;
                    JSONObject it = new JSONObject().put("id", id).put("title", title == null ? "" : title)
                            .put("file", file).put("url", url).put("t", System.currentTimeMillis()).put("ok", false).put("total", 0);
                    items.put(it);
                    dlSave(items);
                    dlStart(it, dir);
                }
                askNotifyPermission();
                return dlJson(true, "Download iniciado. Veja no botão de download, no topo.");
            } catch (Exception e) {
                return dlJson(false, "Não foi possível iniciar o download.");
            }
        }

        @JavascriptInterface
        public String resumeDownload(String id) {
            try {
                File dir = dlDir();
                if (dir == null) return dlJson(false, "Sem acesso ao armazenamento do aparelho.");
                synchronized (dlLock) {
                    JSONArray items = dlLoad();
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject it = items.getJSONObject(i);
                        if (!it.optString("id").equals(id)) continue;
                        String state = dlInfo(it, dir).optString("state");
                        if ("baixando".equals(state) || "pronto".equals(state)) return dlJson(true, "");
                        dlLive.remove(id);
                        dlStart(it, dir);
                        return dlJson(true, "Retomando o download.");
                    }
                }
                return dlJson(false, "Item não encontrado.");
            } catch (Exception e) {
                return dlJson(false, "Não foi possível retomar.");
            }
        }

        @JavascriptInterface
        public int activeDownloads() {
            int n = 0;
            for (DlState st : dlLive.values()) if ("baixando".equals(st.state)) n++;
            return n;
        }

        /**
         * "Assistir pela galeria": abre o arquivo baixado em qualquer app de vídeo do
         * celular (galeria, VLC, MX Player...). O arquivo é entregue pelo DlProvider.
         */
        @JavascriptInterface
        public void openDownload(final String file) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        File dir = dlDir();
                        String name = file == null ? "" : new File(file).getName();
                        File f = (dir == null || name.isEmpty()) ? null : new File(dir, name);
                        if (f == null || !f.isFile()) {
                            Toast.makeText(MainActivity.this, "Arquivo não encontrado.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Uri uri = new Uri.Builder().scheme("content").authority(DlProvider.AUTH).appendPath(name).build();
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(uri, dlMime(name));
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        i.setClipData(ClipData.newRawUri(name, uri));
                        startActivity(Intent.createChooser(i, "Abrir vídeo com"));
                    } catch (ActivityNotFoundException nf) {
                        Toast.makeText(MainActivity.this, "Nenhum app de vídeo encontrado.", Toast.LENGTH_LONG).show();
                    } catch (Exception ex) {
                        Toast.makeText(MainActivity.this, "Não foi possível abrir o vídeo.", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }

        @JavascriptInterface
        public String listDownloads() {
            JSONArray out = new JSONArray();
            try {
                File dir = dlDir();
                JSONArray items = dlLoad();
                for (int i = items.length() - 1; i >= 0; i--) out.put(dlInfo(items.getJSONObject(i), dir));
            } catch (Exception ignored) { }
            return out.toString();
        }

        @JavascriptInterface
        public boolean deleteDownload(String id) {
            try {
                File dir = dlDir();
                DlState st = dlLive.remove(id);
                if (st != null) st.cancel = true;
                try {
                    NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null) nm.cancel(id.hashCode());
                } catch (Throwable ignored) { }
                synchronized (dlLock) {
                    JSONArray items = dlLoad(), keep = new JSONArray();
                    boolean found = false;
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject it = items.getJSONObject(i);
                        if (!found && it.optString("id").equals(id)) {
                            found = true;
                            if (dir != null) new File(dir, it.optString("file")).delete();
                        } else {
                            keep.put(it);
                        }
                    }
                    dlSave(keep);
                    return found;
                }
            } catch (Exception e) {
                return false;
            }
        }

        /**
         * Aparelho fraco (pouca RAM)? O site usa isso para ligar o Modo leve já na primeira
         * abertura, sem esperar a medição de fluidez.
         */
        @JavascriptInterface
        public boolean lowEnd() {
            try {
                ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                if (am == null) return false;
                if (am.isLowRamDevice()) return true;
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                // o Android informa um pouco menos que o valor da caixa: 3 GB aparece como ~2,8 GB
                return mi.totalMem > 0 && mi.totalMem <= 3L * 1024 * 1024 * 1024;
            } catch (Throwable t) {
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
            if ("https".equals(u.getScheme()) && u.getHost() != null && u.getHost().equals(SITE_HOST)
                    && u.getPath() != null && u.getPath().startsWith("/__dl/")) {
                return serveDownload(u, r);
            }
            if (!"http".equals(u.getScheme())) return null;
            if ("127.0.0.1".equals(u.getHost())) return null; // servidor local dos downloads: o WebView pede direto
            if (!"GET".equalsIgnoreCase(r.getMethod())) return null;
            // v19: o <video>/<img> do player NÃO manda o cabeçalho Origin (só fetch/XHR do
            // hls.js e do mpegts.js mandam). Esses pedidos vão direto pelo WebView, que faz o
            // Range (avançar/voltar) sozinho. Passando por aqui, o avanço recebia o arquivo
            // inteiro (200) em vez de um trecho (206) e o player ficava carregando para sempre.
            // Conteúdo misto continua liberado, e <video> sem "crossorigin" não precisa de CORS.
            boolean viaScript = false;
            for (String k : r.getRequestHeaders().keySet()) {
                if (k != null && k.equalsIgnoreCase("Origin")) { viaScript = true; break; }
            }
            if (!viaScript) return null;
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
                else in = new ConnStream(in, c);
                String reason = c.getResponseMessage();
                if (reason == null || reason.isEmpty()) reason = "OK";
                return new WebResourceResponse(mime, enc, code, reason, h, in);
            } catch (Exception ex) {
                return null;
            }
        }
    }
}
