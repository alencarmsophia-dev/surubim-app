package app.surubim.player;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.text.TextUtils;
import android.widget.ScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Seletor de Perfis Cinema Original SURUBIM para Celular:
 * - Integrado nativamente ao fim da vinheta oficial (SurubimIntroView + plim), sem segunda tela de carregamento
 * - Avatares limpos flutuantes (sem caixotes retangulares) + álbum WebP de 6 avatares
 * - Banner TMDB Top 10 ocupando os 66% inferiores com fusão obsidian contínua em 6 paradas (zero corte seco)
 */
public class ProfilePickerHelper {

    private static final String PREF_BANNERS = "surubim_profile_banners";
    private static final String KEY_URLS = "urls_hd_v7_portrait_json";
    private static final String KEY_TS = "urls_ts";
    private static final long BANNER_TTL_MS = 12L * 60L * 60L * 1000L;
    private static final String[] TMDB_KEYS = {
            "1924847c6443ccece618e3d11fd1157c",
            "2e4bd757fb3c9abfc765e99a37fd8cec",
            "b95bdc9e0ea55b5e22569d1caf0a47c9"
    };

    private static volatile List<String> cachedUrlsMem = new ArrayList<>();
    private static volatile Bitmap preloadedFirstBmp = null;
    private static volatile String preloadedFirstUrl = null;
    private static volatile boolean warmupStarted = false;
    private static volatile boolean warmupDone = false;
    private static final List<Runnable> readyWaiters = new ArrayList<>();

    public static class AvatarCrestView extends View {
        private String colorKey;
        private String initial;
        private String avatarId;
        private Bitmap loadedBmp;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF boxRect = new RectF();
        private final RectF strokeRect = new RectF();
        private final Path clipPath = new Path();
        private int lastShaderW = -1, lastShaderH = -1;
        private String lastShaderColor = "";

        public AvatarCrestView(Context ctx, String colorKey, String name) {
            this(ctx, colorKey, name, "");
        }

        public AvatarCrestView(Context ctx, String colorKey, String name, String avatarId) {
            super(ctx);
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            this.avatarId = avatarId != null ? avatarId : "";
            ringPaint.setStyle(Paint.Style.STROKE);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            triggerBitmapLoad();
        }

        public void update(String colorKey, String name) {
            update(colorKey, name, this.avatarId);
        }

        public void update(String colorKey, String name, String avatarId) {
            String nextAv = avatarId != null ? avatarId : "";
            boolean avChanged = !nextAv.equals(this.avatarId);
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            this.avatarId = nextAv;
            this.lastShaderColor = "";
            if (avChanged || loadedBmp == null || loadedBmp.isRecycled()) {
                triggerBitmapLoad();
            }
            invalidate();
        }

        private void triggerBitmapLoad() {
            if (avatarId == null || avatarId.isEmpty() || "mono".equals(avatarId)) {
                loadedBmp = null;
                return;
            }
            Bitmap cached = AvatarCatalog.getLocalBitmapSync(getContext(), avatarId);
            if (cached == null) cached = AvatarCatalog.getCachedBitmap(avatarId);
            if (cached != null && !cached.isRecycled()) {
                loadedBmp = cached;
                return;
            }
            loadedBmp = null;
            final String reqId = avatarId;
            AvatarCatalog.loadBitmapAsync(getContext(), reqId, (id, bmp) -> {
                if (reqId.equals(AvatarCrestView.this.avatarId) && bmp != null && !bmp.isRecycled()) {
                    AvatarCrestView.this.loadedBmp = bmp;
                    invalidate();
                }
            });
        }

        private static String extractInitial(String name) {
            if (name == null) return "S";
            String t = name.trim();
            return t.isEmpty() ? "S" : t.substring(0, 1).toUpperCase();
        }

        private void ensureShaders(int w, int h) {
            if (w == lastShaderW && h == lastShaderH && colorKey.equals(lastShaderColor)) return;
            lastShaderW = w;
            lastShaderH = h;
            lastShaderColor = colorKey;
            int mainC = ProfileManager.primaryColor(colorKey);
            int lightC = ProfileManager.accentLightColor(colorKey);
            int darkC = ProfileManager.darkSurfaceColor(colorKey);
            ringPaint.setShader(new LinearGradient(0, 0, w, h, lightC, mainC, Shader.TileMode.CLAMP));
            bgPaint.setShader(new LinearGradient(0, 0, w, h, blend(darkC, mainC, 0.34f), darkC, Shader.TileMode.CLAMP));
        }

        private final Paint subtleBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        {
            subtleBorderPaint.setStyle(Paint.Style.STROKE);
            subtleBorderPaint.setColor(Color.parseColor("#1FFFFFFF"));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            ensureShaders(w, h);

            float side = Math.min(w, h);
            float left = (w - side) * 0.5f;
            float top = (h - side) * 0.5f;
            float stroke = Math.max(1.5f, side * 0.012f);
            float radius = side * 0.12f; // Quadrado arredondado fiel ao modelo Netflix

            boxRect.set(left, top, left + side, top + side);
            strokeRect.set(left + stroke * 0.5f, top + stroke * 0.5f, left + side - stroke * 0.5f, top + side - stroke * 0.5f);

            Bitmap avBmp = loadedBmp;
            if (avBmp != null && !avBmp.isRecycled()) {
                clipPath.reset();
                clipPath.addRoundRect(boxRect, radius, radius, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clipPath);
                canvas.drawBitmap(avBmp, null, boxRect, bmpPaint);
                canvas.restore();

                subtleBorderPaint.setStrokeWidth(stroke);
                canvas.drawRoundRect(strokeRect, radius, radius, subtleBorderPaint);
                return;
            }

            canvas.drawRoundRect(boxRect, radius, radius, bgPaint);
            subtleBorderPaint.setStrokeWidth(stroke);
            canvas.drawRoundRect(strokeRect, radius, radius, subtleBorderPaint);

            textPaint.setTextSize(side * 0.44f);
            textPaint.setColor(Color.parseColor("#FFFFFF"));
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float ty = (top + side * 0.5f) - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(initial, left + side * 0.5f, ty, textPaint);
        }

        private static int blend(int c1, int c2, float ratio) {
            float inv = 1f - ratio;
            return Color.rgb(
                    Math.round(Color.red(c1) * inv + Color.red(c2) * ratio),
                    Math.round(Color.green(c1) * inv + Color.green(c2) * ratio),
                    Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio)
            );
        }
    }

    public static void warmupBanners(final Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        if (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled() && !cachedUrlsMem.isEmpty()) {
            warmupDone = true;
            return;
        }
        if (warmupStarted) return;
        warmupStarted = true;
        warmupDone = false;

        AppExecutors.io(() -> {
            try {
                List<String> urls = readCachedBanners(appCtx);
                boolean stale = isBannerCacheStale(appCtx);
                if (urls.isEmpty()) {
                    urls = fetchBannersFromTmdb(appCtx);
                } else if (stale) {
                    AppExecutors.io(() -> fetchBannersFromTmdb(appCtx));
                }
                if (!urls.isEmpty()) {
                    List<String> shuffled = new ArrayList<>(urls);
                    Collections.shuffle(shuffled);
                    cachedUrlsMem = shuffled;
                    for (int i = 0; i < Math.min(3, shuffled.size()); i++) {
                        String u = shuffled.get(i);
                        Bitmap bmp = downloadBackdropRgb565(u);
                        if (bmp != null) {
                            preloadedFirstBmp = bmp;
                            preloadedFirstUrl = u;
                            break;
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                warmupDone = true;
                notifyReadyWaiters();
            }
        });
    }

    public static void waitUntilBannerReady(final Activity act, final long maxWaitMs, final Runnable onReady) {
        if (onReady == null) return;
        if (warmupDone || (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled())) {
            onReady.run();
            return;
        }
        warmupBanners(act);
        final Handler h = new Handler(Looper.getMainLooper());
        final boolean[] fired = { false };
        final Runnable fireOnce = () -> {
            if (fired[0]) return;
            fired[0] = true;
            h.removeCallbacksAndMessages(null);
            onReady.run();
        };
        synchronized (readyWaiters) {
            if (warmupDone) {
                h.post(fireOnce);
                return;
            }
            readyWaiters.add(() -> h.post(fireOnce));
        }
        h.postDelayed(fireOnce, Math.max(400L, maxWaitMs));
    }

    private static void notifyReadyWaiters() {
        List<Runnable> copy;
        synchronized (readyWaiters) {
            if (readyWaiters.isEmpty()) return;
            copy = new ArrayList<>(readyWaiters);
            readyWaiters.clear();
        }
        for (Runnable r : copy) {
            try { r.run(); } catch (Exception ignored) {}
        }
    }

    private static boolean isBannerCacheStale(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_BANNERS, Context.MODE_PRIVATE);
            long ts = sp.getLong(KEY_TS, 0L);
            return ts <= 0L || (System.currentTimeMillis() - ts) >= BANNER_TTL_MS;
        } catch (Exception e) {
            return true;
        }
    }

    private static List<String> readCachedBanners(Context ctx) {
        List<String> out = new ArrayList<>();
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_BANNERS, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_URLS, "");
            if (raw == null || !raw.startsWith("[")) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length() && out.size() < 10; i++) {
                String u = arr.optString(i, "");
                if (!u.isEmpty()) out.add(u);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static List<String> fetchBannersFromTmdb(Context ctx) {
        List<String> fetched = new ArrayList<>();
        String todayStr = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
        for (String key : TMDB_KEYS) {
            for (int page = 1; page <= 2 && fetched.size() < 10; page++) {
                HttpURLConnection c = null;
                try {
                    URL u = new URL("https://api.themoviedb.org/3/trending/all/week?language=pt-BR&page=" + page + "&api_key=" + key);
                    c = (HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(4500);
                    c.setReadTimeout(4500);
                    c.setRequestProperty("Accept", "application/json");
                    if (c.getResponseCode() == 200) {
                        BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream()));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        br.close();
                        JSONObject json = new JSONObject(sb.toString());
                        JSONArray res = json.optJSONArray("results");
                        if (res != null) {
                            for (int i = 0; i < res.length() && fetched.size() < 10; i++) {
                                JSONObject item = res.optJSONObject(i);
                                if (item == null) continue;
                                String mt = item.optString("media_type", "movie");
                                if ("person".equals(mt)) continue;
                                // Bloqueia qualquer título ainda não lançado ou sem votos reais
                                String dateRaw = "tv".equals(mt)
                                        ? item.optString("first_air_date", "")
                                        : item.optString("release_date", "");
                                if (dateRaw == null || dateRaw.length() < 10) continue;
                                if (dateRaw.substring(0, 10).compareTo(todayStr) > 0) continue;
                                if (item.optInt("vote_count", 0) < 25) continue;
                                boolean isPortraitDevice = ctx != null
                                        && ctx.getResources().getDisplayMetrics().heightPixels
                                        > ctx.getResources().getDisplayMetrics().widthPixels;
                                String ppImg = item.optString("poster_path", "");
                                String bp = item.optString("backdrop_path", "");
                                String fullUrl = null;
                                if (isPortraitDevice && ppImg != null && !ppImg.isEmpty() && !"null".equals(ppImg)) {
                                    fullUrl = "https://image.tmdb.org/t/p/w780" + ppImg;
                                } else if (bp != null && !bp.isEmpty() && !"null".equals(bp)) {
                                    fullUrl = "https://image.tmdb.org/t/p/w1280" + bp;
                                }
                                if (fullUrl != null && !fetched.contains(fullUrl)) fetched.add(fullUrl);
                            }
                        }
                    } else {
                        break;
                    }
                } catch (Exception ignored) {
                    break;
                } finally {
                    if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
                }
            }
            if (!fetched.isEmpty()) break;
        }
        if (!fetched.isEmpty() && ctx != null) {
            try {
                JSONArray arr = new JSONArray();
                for (String u : fetched) arr.put(u);
                ctx.getSharedPreferences(PREF_BANNERS, Context.MODE_PRIVATE).edit()
                        .putString(KEY_URLS, arr.toString())
                        .putLong(KEY_TS, System.currentTimeMillis())
                        .apply();
            } catch (Exception ignored) {}
        }
        return fetched;
    }

    private static Bitmap downloadBackdropRgb565(String urlStr) {
        if (urlStr == null || urlStr.isEmpty()) return null;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(4500);
            c.setReadTimeout(5000);
            if (c.getResponseCode() != 200) return null;
            InputStream is = c.getInputStream();
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeStream(is, null, opts);
            is.close();
            return bmp;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    private static void applyEdgeToEdgeWindow(Dialog dlg) {
        Window w = dlg.getWindow();
        if (w == null) return;
        w.setFormat(android.graphics.PixelFormat.RGBA_8888);
        w.setBackgroundDrawable(new ColorDrawable(Color.parseColor("#000000")));
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        w.setStatusBarColor(Color.parseColor("#05070C"));
        w.setNavigationBarColor(Color.parseColor("#04060A"));
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
    }

    private static int getStatusBarHeight(Context ctx) {
        int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return resId > 0 ? ctx.getResources().getDimensionPixelSize(resId) : dp(ctx, 28);
    }

    public static void showPickerDialog(final Activity act, final Runnable onSelected) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final List<ProfileManager.Profile> profiles = ProfileManager.getProfiles(act);
        if (profiles.size() < 2) {
            if (onSelected != null) onSelected.run();
            return;
        }

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(true);
        // Pré-aquece em background os cartazes limpos e logos oficiais TMDb enquanto escolhe o perfil
        TmdbClient.prewarmProfilePickerCatalogAsync(act);

        final FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#000000"));

        // ==================== CAMADA 1: BANNER SUPERIOR (56% RETRATO) FADE PURO PARA #000000 ====================
        final android.util.DisplayMetrics dm = act.getResources().getDisplayMetrics();
        final int screenW = dm.widthPixels;
        final int screenH = dm.heightPixels;
        final float screenWDp = screenW / Math.max(1f, dm.density);
        final boolean isLandscape = screenW > screenH;
        final boolean isCompact = !isLandscape && screenWDp < 350f;
        final boolean isTablet = Math.min(screenW, screenH) / Math.max(1f, dm.density) >= 560f;
        final int bannerH = isLandscape ? ViewGroup.LayoutParams.MATCH_PARENT : Math.max(dp(act, 280), Math.round(screenH * 0.56f));

        final FrameLayout bannerStage = new FrameLayout(act);
        bannerStage.setClickable(false);
        bannerStage.setFocusable(false);

        final ImageView imgA = new ImageView(act);
        imgA.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imgA.setAlpha(0f);
        bannerStage.addView(imgA, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final ImageView imgB = new ImageView(act);
        imgB.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imgB.setAlpha(0f);
        bannerStage.addView(imgB, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Vinheta superior sutil para legibilidade da status bar
        final View topBlend = new View(act);
        GradientDrawable topGd = new GradientDrawable(
                isLandscape ? GradientDrawable.Orientation.LEFT_RIGHT : GradientDrawable.Orientation.TOP_BOTTOM,
                isLandscape
                        ? new int[]{ Color.parseColor("#FF000000"), Color.parseColor("#CC000000"), Color.parseColor("#38000000"), Color.parseColor("#00000000") }
                        : new int[]{ Color.parseColor("#AA000000"), Color.parseColor("#33000000"), Color.parseColor("#00000000") }
        );
        topGd.setDither(true);
        topBlend.setBackground(topGd);
        if (isLandscape) {
            bannerStage.addView(topBlend, new FrameLayout.LayoutParams(
                    Math.round(screenW * 0.58f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
        } else {
            bannerStage.addView(topBlend, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 92), Gravity.TOP));
        }

        // Dissolve inferior suave para OLED #000000 puro (sem corte seco)
        final View botBlend = new View(act);
        GradientDrawable botGd = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        Color.parseColor("#00000000"),
                        Color.parseColor("#55000000"),
                        Color.parseColor("#C8000000"),
                        Color.parseColor("#F5000000"),
                        Color.parseColor("#FF000000")
                }
        );
        botGd.setDither(true);
        botBlend.setBackground(botGd);
        int botH = isLandscape ? Math.round(screenH * 0.36f) : Math.round(bannerH * 0.52f);
        bannerStage.addView(botBlend, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, botH, Gravity.BOTTOM));

        root.addView(bannerStage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, bannerH, Gravity.TOP));

        // Marca SURUBIM minimalista no topo
        TextView brand = new TextView(act);
        brand.setText("SURUBIM");
        brand.setTextColor(Color.parseColor("#E8BC66"));
        brand.setTextSize(13.5f);
        brand.setLetterSpacing(0.32f);
        brand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brand.setShadowLayer(10f, 0f, 2f, Color.parseColor("#CC000000"));
        FrameLayout.LayoutParams brandLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        brandLp.topMargin = getStatusBarHeight(act) + dp(act, 14);
        root.addView(brand, brandLp);

        // ==================== CAMADA 2: SELETOR INFERIOR ESTILO NETFLIX (GRADE 3 COLUNAS + TILE EDITAR) ====================
        final LinearLayout content = new LinearLayout(act);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        int sidePad = dp(act, isCompact ? 16 : 24);
        int botNavPad = dp(act, isLandscape ? 20 : 34);
        content.setPadding(sidePad, dp(act, 12), sidePad, botNavPad);
        content.setAlpha(0f);
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        final TextView heading = new TextView(act);
        heading.setText("Escolha o seu perfil");
        heading.setTextColor(Color.parseColor("#FFFFFF"));
        heading.setTextSize(16.5f);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0, 0, 0, dp(act, 18));
        content.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout gridContainer = new LinearLayout(act);
        gridContainer.setOrientation(LinearLayout.VERTICAL);
        gridContainer.setGravity(Gravity.CENTER_HORIZONTAL);
        gridContainer.setClipChildren(false);
        gridContainer.setClipToPadding(false);
        content.addView(gridContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final boolean[] editMode = { false };
        final boolean[] launching = { false };
        final int avDp = isTablet ? 100 : (isCompact ? 74 : (isLandscape ? 80 : 84));
        final int gapDp = isTablet ? 24 : (isCompact ? 14 : 18);
        final int cols = isLandscape ? 4 : 3;

        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            gridContainer.removeAllViews();
            List<ProfileManager.Profile> curList = ProfileManager.getProfiles(act);

            // Total de tiles = perfis + 1 tile quadrado cinza ("Editar" / "Pronto")
            int totalSlots = curList.size() + 1;
            int rowCount = (totalSlots + cols - 1) / cols;

            for (int r = 0; r < rowCount; r++) {
                LinearLayout row = new LinearLayout(act);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                row.setClipChildren(false);
                row.setClipToPadding(false);

                for (int c = 0; c < cols; c++) {
                    int idx = r * cols + c;
                    if (idx >= totalSlots) break;

                    LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                            dp(act, avDp + 10), ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (c > 0) cellLp.leftMargin = dp(act, gapDp - 6);

                    if (idx < curList.size()) {
                        final ProfileManager.Profile pr = curList.get(idx);

                        final LinearLayout item = new LinearLayout(act);
                        item.setOrientation(LinearLayout.VERTICAL);
                        item.setGravity(Gravity.CENTER_HORIZONTAL);
                        item.setClickable(true);
                        item.setFocusable(true);
                        item.setClipChildren(false);
                        item.setClipToPadding(false);
                        if (Build.VERSION.SDK_INT >= 26) item.setDefaultFocusHighlightEnabled(false);

                        final FrameLayout avatarBox = new FrameLayout(act);
                        avatarBox.setClipChildren(false);
                        avatarBox.setClipToPadding(false);

                        final AvatarCrestView avatar = new AvatarCrestView(act, pr.color, pr.name, pr.avatar);
                        avatarBox.addView(avatar, new FrameLayout.LayoutParams(dp(act, avDp), dp(act, avDp)));

                        // Modo Editar: scrim escuro translúcido (#99000000) + lápis vetorial branco central
                        if (editMode[0]) {
                            View editScrim = new View(act);
                            GradientDrawable scrimGd = new GradientDrawable();
                            scrimGd.setColor(Color.parseColor("#99000000"));
                            scrimGd.setCornerRadius(dp(act, 10));
                            editScrim.setBackground(scrimGd);
                            editScrim.setAlpha(0f);
                            avatarBox.addView(editScrim, new FrameLayout.LayoutParams(dp(act, avDp), dp(act, avDp)));
                            editScrim.animate().alpha(1f).setDuration(180L).start();

                            ImageView pencilIv = new ImageView(act);
                            pencilIv.setImageResource(R.drawable.ic_edit_pencil_24);
                            pencilIv.setColorFilter(Color.WHITE);
                            pencilIv.setAlpha(0f);
                            pencilIv.setScaleX(0.85f);
                            pencilIv.setScaleY(0.85f);
                            FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
                                    dp(act, 28), dp(act, 28), Gravity.CENTER);
                            avatarBox.addView(pencilIv, pLp);
                            pencilIv.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start();
                        }

                        item.addView(avatarBox, new LinearLayout.LayoutParams(dp(act, avDp), dp(act, avDp)));

                        TextView tvName = new TextView(act);
                        tvName.setText(pr.name);
                        tvName.setGravity(Gravity.CENTER);
                        tvName.setMaxLines(1);
                        tvName.setEllipsize(TextUtils.TruncateAt.END);
                        tvName.setTextColor(Color.parseColor(pr.isKids ? "#7DD3FC" : "#E5E5E7"));
                        tvName.setTextSize(12.5f);
                        tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                        tvName.setPadding(dp(act, 2), dp(act, 8), dp(act, 2), 0);
                        item.addView(tvName, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                        item.setOnTouchListener((v, ev) -> {
                            int a = ev.getAction();
                            if (a == android.view.MotionEvent.ACTION_DOWN) {
                                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90L).start();
                            } else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                                v.animate().scaleX(1f).scaleY(1f).setDuration(130L).start();
                            }
                            return false;
                        });

                        item.setOnClickListener(v -> {
                            if (editMode[0]) {
                                ProfileEditActivity.launch(act, pr.id, () -> {
                                    if (!act.isFinishing() && !act.isDestroyed() && dlg.isShowing()) renderRef[0].run();
                                });
                                return;
                            }
                            if (launching[0]) return;
                            launching[0] = true;

                            // Transição cinematográfica estilo Netflix: avatar cresce suavemente até o centro
                            int[] avLoc = new int[2];
                            int[] rootLoc = new int[2];
                            avatar.getLocationInWindow(avLoc);
                            root.getLocationInWindow(rootLoc);
                            int avW = avatar.getWidth() > 0 ? avatar.getWidth() : dp(act, avDp);
                            int avH = avatar.getHeight() > 0 ? avatar.getHeight() : dp(act, avDp);
                            float startX = avLoc[0] - rootLoc[0];
                            float startY = avLoc[1] - rootLoc[1];
                            float targetX = (root.getWidth() - avW) * 0.5f;
                            float targetY = (root.getHeight() - avH) * 0.46f;

                            final View zoomVeil = new View(act);
                            zoomVeil.setBackgroundColor(Color.parseColor("#FF000000"));
                            zoomVeil.setAlpha(0f);
                            root.addView(zoomVeil, new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                            final AvatarCrestView flyAvatar = new AvatarCrestView(act, pr.color, pr.name, pr.avatar);
                            flyAvatar.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(avW, avH, Gravity.TOP | Gravity.START);
                            flyAvatar.setTranslationX(startX);
                            flyAvatar.setTranslationY(startY);
                            root.addView(flyAvatar, flp);

                            avatar.setVisibility(View.INVISIBLE);

                            android.animation.TimeInterpolator easeOut = (Build.VERSION.SDK_INT >= 21)
                                    ? new PathInterpolator(0.22f, 1f, 0.36f, 1f)
                                    : new DecelerateInterpolator(2.2f);

                            zoomVeil.animate().alpha(1f).setDuration(260L).setInterpolator(easeOut).start();
                            content.animate().alpha(0f).setDuration(200L).start();
                            brand.animate().alpha(0f).setDuration(180L).start();

                            flyAvatar.animate()
                                    .translationX(targetX)
                                    .translationY(targetY)
                                    .scaleX(1.72f)
                                    .scaleY(1.72f)
                                    .setDuration(360L)
                                    .setInterpolator(easeOut)
                                    .withEndAction(() -> {
                                        if (!act.isFinishing() && !act.isDestroyed()) {
                                            ProfileManager.switchToProfile(act, pr.id, onSelected);
                                        }
                                        flyAvatar.postDelayed(() -> {
                                            flyAvatar.animate()
                                                    .scaleX(2.05f)
                                                    .scaleY(2.05f)
                                                    .alpha(0f)
                                                    .setDuration(210L)
                                                    .setInterpolator(easeOut)
                                                    .start();
                                            root.animate()
                                                    .alpha(0f)
                                                    .setDuration(230L)
                                                    .withEndAction(() -> {
                                                        try { if (dlg.isShowing()) dlg.dismiss(); } catch (Exception ignored) {}
                                                    })
                                                    .start();
                                        }, 180L);
                                    })
                                    .start();
                        });

                        row.addView(item, cellLp);
                    } else {
                        // Tile quadrado cinza "Editar" (lápis) -> "Pronto" (X) — idêntico ao modelo Netflix
                        final LinearLayout editTile = new LinearLayout(act);
                        editTile.setOrientation(LinearLayout.VERTICAL);
                        editTile.setGravity(Gravity.CENTER_HORIZONTAL);
                        editTile.setClickable(true);
                        editTile.setFocusable(true);
                        if (Build.VERSION.SDK_INT >= 26) editTile.setDefaultFocusHighlightEnabled(false);

                        FrameLayout tileBox = new FrameLayout(act);
                        GradientDrawable tileBg = new GradientDrawable();
                        tileBg.setColor(Color.parseColor("#2C2C2E"));
                        tileBg.setCornerRadius(dp(act, 10));
                        tileBox.setBackground(tileBg);

                        ImageView iconIv = new ImageView(act);
                        iconIv.setImageResource(editMode[0] ? R.drawable.ic_close_24 : R.drawable.ic_edit_pencil_24);
                        iconIv.setColorFilter(Color.WHITE);
                        tileBox.addView(iconIv, new FrameLayout.LayoutParams(
                                dp(act, 26), dp(act, 26), Gravity.CENTER));
                        editTile.addView(tileBox, new LinearLayout.LayoutParams(dp(act, avDp), dp(act, avDp)));

                        TextView tvEdit = new TextView(act);
                        tvEdit.setText(editMode[0] ? "Pronto" : "Editar");
                        tvEdit.setGravity(Gravity.CENTER);
                        tvEdit.setMaxLines(1);
                        tvEdit.setTextColor(Color.parseColor("#E5E5E7"));
                        tvEdit.setTextSize(12.5f);
                        tvEdit.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                        tvEdit.setPadding(0, dp(act, 8), 0, 0);
                        editTile.addView(tvEdit, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                        editTile.setOnTouchListener((v, ev) -> {
                            int a = ev.getAction();
                            if (a == android.view.MotionEvent.ACTION_DOWN) {
                                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90L).start();
                            } else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                                v.animate().scaleX(1f).scaleY(1f).setDuration(130L).start();
                            }
                            return false;
                        });

                        editTile.setOnClickListener(v -> {
                            editMode[0] = !editMode[0];
                            renderRef[0].run();
                        });

                        row.addView(editTile, cellLp);
                    }
                }

                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (r > 0) rLp.topMargin = dp(act, 18);
                gridContainer.addView(row, rLp);
            }

            heading.setText(editMode[0] ? "Editar perfis" : "Escolha o seu perfil");
        };

        // ==================== SLIDESHOW LENTO E SUAVE (1º BANNER JÁ DECODIFICADO!) ====================
        final Handler slideHandler = new Handler(Looper.getMainLooper());
        final boolean[] alive = { true };
        final List<String> bannerUrls = new ArrayList<>(cachedUrlsMem);
        final int[] curIdx = { 0 };
        final boolean[] useA = { true };
        final Runnable[] cycleTask = new Runnable[1];

        cycleTask[0] = () -> {
            if (!alive[0] || !dlg.isShowing() || bannerUrls.isEmpty()) return;
            final String nextUrl = bannerUrls.get(curIdx[0] % bannerUrls.size());
            curIdx[0] = (curIdx[0] + 1) % bannerUrls.size();

            AppExecutors.io(() -> {
                final Bitmap bmp = downloadBackdropRgb565(nextUrl);
                slideHandler.post(() -> {
                    if (!alive[0] || !dlg.isShowing()) return;
                    if (bmp == null) {
                        slideHandler.postDelayed(cycleTask[0], 3500L);
                        return;
                    }
                    ImageView inView = useA[0] ? imgA : imgB;
                    ImageView outView = useA[0] ? imgB : imgA;
                    useA[0] = !useA[0];

                    inView.animate().cancel();
                    outView.animate().cancel();
                    inView.setImageBitmap(bmp);
                    inView.setAlpha(0f);
                    inView.setScaleX(1.0f);
                    inView.setScaleY(1.0f);
                    inView.bringToFront();
                    topBlend.bringToFront();
                    botBlend.bringToFront();

                    ObjectAnimator fadeIn = ObjectAnimator.ofFloat(inView, "alpha", 0f, 0.78f);
                    fadeIn.setDuration(1900L);
                    fadeIn.start();
                    inView.animate().scaleX(1.05f).scaleY(1.05f).setDuration(9500L).start();

                    ObjectAnimator fadeOut = ObjectAnimator.ofFloat(outView, "alpha", outView.getAlpha(), 0f);
                    fadeOut.setDuration(1900L);
                    fadeOut.start();

                    slideHandler.postDelayed(cycleTask[0], 8000L);
                });
            });
        };

        dlg.setOnDismissListener(d -> {
            alive[0] = false;
            slideHandler.removeCallbacksAndMessages(null);
            imgA.animate().cancel();
            imgB.animate().cancel();
            content.animate().cancel();
        });

        // Pinta o 1º banner já pré-carregado ANTES de dlg.show() (zero flash preto!)
        if (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled()) {
            imgA.setImageBitmap(preloadedFirstBmp);
            imgA.setAlpha(0.78f);
            useA[0] = false;
            if (preloadedFirstUrl != null) {
                for (int i = 0; i < bannerUrls.size(); i++) {
                    if (bannerUrls.get(i).equals(preloadedFirstUrl)) {
                        curIdx[0] = (i + 1) % bannerUrls.size();
                        break;
                    }
                }
            }
        }

        dlg.setContentView(root);
        applyEdgeToEdgeWindow(dlg);
        dlg.show();
        renderRef[0].run();

        // Revelação suave da tela de perfis logo após a vinheta oficial
        content.animate().alpha(1f).setDuration(380L).start();

        if (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled()) {
            imgA.animate().scaleX(1.05f).scaleY(1.05f).setDuration(9500L).start();
            if (bannerUrls.size() > 1) {
                slideHandler.postDelayed(cycleTask[0], 8000L);
            }
        } else if (!bannerUrls.isEmpty()) {
            slideHandler.post(cycleTask[0]);
        } else {
            warmupBanners(act);
            waitUntilBannerReady(act, 4500L, () -> {
                if (!alive[0] || !dlg.isShowing()) return;
                if (!cachedUrlsMem.isEmpty()) {
                    bannerUrls.clear();
                    bannerUrls.addAll(cachedUrlsMem);
                    curIdx[0] = 0;
                    slideHandler.post(cycleTask[0]);
                }
            });
        }
    }

    private static void showEditProfileDialog(final Activity act, final ProfileManager.Profile pr, final Runnable onSaved) {
        final Dialog ed = new Dialog(act);
        ed.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(act, 26), dp(act, 24), dp(act, 26), dp(act, 22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#0D1320"));
        bg.setCornerRadius(dp(act, 18));
        bg.setStroke(dp(act, 2), Color.parseColor("#2A354D"));
        box.setBackground(bg);

        TextView title = new TextView(act);
        title.setText("Editar " + pr.name);
        title.setTextColor(Color.parseColor("#F4F6FA"));
        title.setTextSize(18f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        box.addView(title);

        final EditText etName = new EditText(act);
        etName.setText(pr.name);
        etName.setHint("Nome do perfil");
        etName.setHintTextColor(Color.parseColor("#6B778D"));
        etName.setTextColor(Color.WHITE);
        etName.setSingleLine(true);
        etName.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(24) });
        etName.setPadding(dp(act, 14), dp(act, 10), dp(act, 14), dp(act, 10));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(Color.parseColor("#131B2C"));
        inBg.setCornerRadius(dp(act, 12));
        inBg.setStroke(dp(act, 1), Color.parseColor("#2E3B56"));
        etName.setBackground(inBg);
        int modalFieldW = Math.min(dp(act, 300), Math.max(dp(act, 210), act.getResources().getDisplayMetrics().widthPixels - dp(act, 92)));
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(modalFieldW, dp(act, 46));
        inLp.topMargin = dp(act, 14);
        box.addView(etName, inLp);

        TextView lblColor = new TextView(act);
        lblColor.setText("Cor do avatar");
        lblColor.setTextColor(Color.parseColor("#8A94A6"));
        lblColor.setTextSize(12.5f);
        lblColor.setPadding(0, dp(act, 16), 0, dp(act, 10));
        box.addView(lblColor);

        final String[] pickedColor = { pr.color };
        final LinearLayout colorRow = new LinearLayout(act);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        final View[] swatches = new View[ProfileManager.COLORS.length];

        for (int i = 0; i < ProfileManager.COLORS.length; i++) {
            final String ck = ProfileManager.COLORS[i];
            View sw = new View(act);
            sw.setFocusable(true);
            sw.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) sw.setDefaultFocusHighlightEnabled(false);
            swatches[i] = sw;
            sw.setOnClickListener(v -> {
                pickedColor[0] = ck;
                for (int k = 0; k < swatches.length; k++) {
                    updateSwatchBg(act, swatches[k], ProfileManager.COLORS[k], ProfileManager.COLORS[k].equals(pickedColor[0]));
                }
            });
            updateSwatchBg(act, sw, ck, ck.equals(pickedColor[0]));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(act, 38), dp(act, 38));
            if (i > 0) slp.leftMargin = dp(act, 12);
            colorRow.addView(sw, slp);
        }
        box.addView(colorRow);

        TextView lblAvatar = new TextView(act);
        lblAvatar.setText("Foto do perfil");
        lblAvatar.setTextColor(Color.parseColor("#8A94A6"));
        lblAvatar.setTextSize(12.5f);
        lblAvatar.setPadding(0, dp(act, 16), 0, dp(act, 10));
        box.addView(lblAvatar);

        final String[] pickedAvatar = { (pr.avatar != null && !pr.avatar.isEmpty()) ? pr.avatar : ProfileManager.defaultAvatarFor(pr.id) };
        HorizontalScrollView avScroll = new HorizontalScrollView(act);
        avScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout avRow = new LinearLayout(act);
        avRow.setOrientation(LinearLayout.HORIZONTAL);
        avRow.setPadding(dp(act, 2), dp(act, 4), dp(act, 2), dp(act, 4));
        final FrameLayout[] avWraps = new FrameLayout[ProfileManager.AVATARS.length];
        final AvatarCrestView[] avViews = new AvatarCrestView[ProfileManager.AVATARS.length];

        for (int i = 0; i < ProfileManager.AVATARS.length; i++) {
            final String ak = ProfileManager.AVATARS[i];
            final FrameLayout wrap = new FrameLayout(act);
            wrap.setPadding(dp(act, 3), dp(act, 3), dp(act, 3), dp(act, 3));
            wrap.setFocusable(true);
            wrap.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) wrap.setDefaultFocusHighlightEnabled(false);

            final AvatarCrestView avv = new AvatarCrestView(act, pickedColor[0], pr.name, ak);
            wrap.addView(avv, new FrameLayout.LayoutParams(dp(act, 48), dp(act, 48), Gravity.CENTER));
            avWraps[i] = wrap;
            avViews[i] = avv;

            final Runnable refreshAvBorders = () -> {
                for (int k = 0; k < avWraps.length; k++) {
                    boolean sel = ProfileManager.AVATARS[k].equals(pickedAvatar[0]);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setShape(GradientDrawable.OVAL);
                    gd.setColor(Color.TRANSPARENT);
                    if (sel) gd.setStroke(dp(act, 2), Color.parseColor("#E8BC66"));
                    else if (avWraps[k].hasFocus()) gd.setStroke(dp(act, 2), Color.parseColor("#94A3B8"));
                    avWraps[k].setBackground(gd);
                }
            };

            wrap.setOnFocusChangeListener((v, has) -> refreshAvBorders.run());
            wrap.setOnClickListener(v -> {
                pickedAvatar[0] = ak;
                refreshAvBorders.run();
            });

            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(act, 54), dp(act, 54));
            if (i > 0) alp.leftMargin = dp(act, 10);
            avRow.addView(wrap, alp);
            if (i == ProfileManager.AVATARS.length - 1) refreshAvBorders.run();
        }
        avScroll.addView(avRow);
        box.addView(avScroll, new LinearLayout.LayoutParams(modalFieldW, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btnRow = new LinearLayout(act);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = dp(act, 22);

        Button btnNo = new Button(act);
        btnNo.setText("Cancelar");
        btnNo.setAllCaps(false);
        btnNo.setTextColor(Color.parseColor("#9AA5B8"));
        btnNo.setBackground(makePillBg(act));
        btnNo.setPadding(dp(act, 18), 0, dp(act, 18), 0);
        btnNo.setOnClickListener(v -> ed.dismiss());
        btnRow.addView(btnNo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 40)));

        Button btnOk = new Button(act);
        btnOk.setText("Salvar");
        btnOk.setAllCaps(false);
        btnOk.setTextColor(Color.parseColor("#14110A"));
        btnOk.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable okBg = new GradientDrawable(); okBg.setColor(Color.parseColor("#D9A441")); okBg.setCornerRadius(dp(act, 20)); btnOk.setBackground(okBg);
        btnOk.setPadding(dp(act, 22), 0, dp(act, 22), 0);
        btnOk.setOnClickListener(v -> {
            String nm = etName.getText().toString().trim();
            if (nm.isEmpty()) nm = pr.name;
            ProfileManager.setAvatarId(act, pr.id, pickedAvatar[0]);
            ProfileManager.updateProfileLocal(act, pr.id, nm, pickedColor[0]);
            CloudSyncHelper.updateProfileRemoteAsync(act, pr.id, nm, pickedColor[0]);
            ed.dismiss();
            Toast.makeText(act, "Perfil atualizado", Toast.LENGTH_SHORT).show();
            if (onSaved != null) onSaved.run();
        });
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 40));
        okLp.leftMargin = dp(act, 10);
        btnRow.addView(btnOk, okLp);
        box.addView(btnRow, brlp);

        ScrollView edScroll = new ScrollView(act);
        edScroll.setVerticalScrollBarEnabled(false);
        edScroll.addView(box);
        ed.setContentView(edScroll);
        if (ed.getWindow() != null) ed.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        ed.show();
    }

    private static void updateSwatchBg(Context ctx, View v, String colorKey, boolean selected) {
        GradientDrawable foc = new GradientDrawable();
        foc.setShape(GradientDrawable.OVAL);
        foc.setColor(ProfileManager.primaryColor(colorKey));
        foc.setStroke(dp(ctx, 3), Color.WHITE);

        GradientDrawable norm = new GradientDrawable();
        norm.setShape(GradientDrawable.OVAL);
        norm.setColor(ProfileManager.primaryColor(colorKey));
        norm.setStroke(dp(ctx, selected ? 2 : 1), selected ? Color.parseColor("#F4F6FA") : Color.parseColor("#2A354D"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        v.setBackground(sld);
    }

    private static StateListDrawable makeProfileCardBg(Context ctx, String colorKey) {
        int accent = ProfileManager.primaryColor(colorKey);
        GradientDrawable foc = new GradientDrawable();
        foc.setColor(ProfileManager.darkSurfaceColor(colorKey));
        foc.setCornerRadius(dp(ctx, 22));
        foc.setStroke(dp(ctx, 2), accent);

        GradientDrawable norm = new GradientDrawable();
        norm.setColor(Color.parseColor("#E60E131D"));
        norm.setCornerRadius(dp(ctx, 22));
        norm.setStroke(dp(ctx, 2), Color.parseColor("#1D2638"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        return sld;
    }

    private static StateListDrawable makePillBg(Context ctx) {
        GradientDrawable foc = new GradientDrawable();
        foc.setColor(Color.parseColor("#221D15"));
        foc.setCornerRadius(dp(ctx, 22));
        foc.setStroke(dp(ctx, 2), Color.parseColor("#D9A441"));

        GradientDrawable norm = new GradientDrawable();
        norm.setColor(Color.parseColor("#E6121722"));
        norm.setCornerRadius(dp(ctx, 22));
        norm.setStroke(dp(ctx, 2), Color.parseColor("#222C40"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        return sld;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    private static class MiniGoldSView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final int accentColor;
        private final int lightColor;

        MiniGoldSView(Context ctx, String colorKey) {
            super(ctx);
            this.accentColor = ProfileManager.primaryColor(colorKey);
            this.lightColor = ProfileManager.accentLightColor(colorKey);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float s = Math.min(w, h) / 100f;
            float ox = (w - 100f * s) / 2f;
            float oy = (h - 100f * s) / 2f;
            c.save();
            c.translate(ox, oy);
            c.scale(s, s);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(
                    15f, 8f, 85f, 92f, lightColor, accentColor, Shader.TileMode.CLAMP));
            path.reset();
            path.moveTo(22f, 20f); path.lineTo(78f, 20f); path.lineTo(68f, 34f); path.lineTo(12f, 34f); path.close();
            path.moveTo(20f, 43f); path.lineTo(80f, 43f); path.lineTo(70f, 57f); path.lineTo(10f, 57f); path.close();
            path.moveTo(22f, 66f); path.lineTo(78f, 66f); path.lineTo(68f, 80f); path.lineTo(12f, 80f); path.close();
            c.drawPath(path, paint);
            paint.setShader(null);
            c.restore();
        }
    }

    private static void showSwitchOverlayAndRun(final Activity act, final ProfileManager.Profile target, final Runnable onSelected) {
        if (act == null || act.isFinishing() || act.isDestroyed()) {
            ProfileManager.switchToProfile(act, target.id, onSelected);
            return;
        }
        String curPid = ProfileManager.getActiveProfileId(act);
        if (curPid != null && curPid.equals(target.id)) {
            ProfileManager.switchToProfile(act, target.id, onSelected);
            return;
        }
        final Dialog overlay = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        overlay.requestWindowFeature(Window.FEATURE_NO_TITLE);
        overlay.setCancelable(false);

        FrameLayout bg = new FrameLayout(act);
        bg.setBackgroundColor(Color.parseColor("#FF06080D"));

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);

        MiniGoldSView sView = new MiniGoldSView(act, target.color);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(act, 68), dp(act, 68));
        slp.bottomMargin = dp(act, 16);
        box.addView(sView, slp);

        TextView tvMsg = new TextView(act);
        tvMsg.setText("Trocando para " + target.name + "...");
        tvMsg.setTextColor(Color.parseColor("#E6EAF2"));
        tvMsg.setTextSize(16);
        tvMsg.setTypeface(Typeface.DEFAULT_BOLD);
        tvMsg.setGravity(Gravity.CENTER);
        box.addView(tvMsg);

        bg.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        overlay.setContentView(bg);
        applyEdgeToEdgeWindow(overlay);
        try { overlay.show(); } catch (Exception ignored) {}

        bg.setAlpha(0f);
        bg.animate().alpha(1f).setDuration(140).start();
        sView.animate().scaleX(1.10f).scaleY(1.10f).setDuration(300)
                .withEndAction(() -> sView.animate().scaleX(1.0f).scaleY(1.0f).setDuration(260).start())
                .start();

        final Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(() -> {
            if (!act.isFinishing() && !act.isDestroyed()) {
                ProfileManager.switchToProfile(act, target.id, onSelected);
            }
        }, 140L);
        h.postDelayed(() -> {
            try {
                if (overlay.isShowing()) {
                    bg.animate().alpha(0f).setDuration(160).withEndAction(() -> {
                        try { if (overlay.isShowing()) overlay.dismiss(); } catch (Exception ignored) {}
                    }).start();
                }
            } catch (Exception ignored) {}
        }, 620L);
    }
}
