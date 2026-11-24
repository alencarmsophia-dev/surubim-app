package app.surubim.player;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    // >>> Endereço do seu site. Troque aqui se mudar de domínio.
    static final String SITE = "https://surubim-online.vercel.app/";

    private FrameLayout root;
    private WebView web;
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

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
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setAllowFileAccess(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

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
    protected void onResume() { super.onResume(); web.onResume(); }

    @Override
    protected void onDestroy() {
        if (web != null) { root.removeView(web); web.destroy(); }
        super.onDestroy();
    }

    // ---------- tela cheia do vídeo ----------
    private void showCustom(View v, WebChromeClient.CustomViewCallback cb) {
        if (customView != null) { cb.onCustomViewHidden(); return; }
        customView = v;
        customCb = cb;
        web.setVisibility(View.GONE);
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

    private class Chrome extends WebChromeClient {
        @Override public void onShowCustomView(View v, CustomViewCallback cb) { showCustom(v, cb); }
        @Override public void onHideCustomView() { hideCustom(); }
    }

    private class Client extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String sc = r.getUrl().getScheme();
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
