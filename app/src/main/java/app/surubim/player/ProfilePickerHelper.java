package app.surubim.player;

import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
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
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Seletor de Perfis Cinema Original SURUBIM para Celular (v25):
 * - Cartaz limpo SEM texto embutido (TMDB /images iso_639_1 == null) + Logo PNG oficial transparente da TMDB por cima
 * - Zero texto duplicado, zero legenda "Em alta / Assista agora" (estética ultra-minimalista)
 * - Cache persistente em disco local (filesDir/surubim_hero_cache_v1) para abertura instantânea (0 ms) mesmo sem internet ou Wi-Fi fraco
 * - Revelação sincronizada e suave (pôster + logo + cor ambiente + dock curvo chegam juntos)
 */
public class ProfilePickerHelper {

    private static final String PREF_BANNERS = "surubim_profile_banners";
    private static final String KEY_SLIDES_V9 = "slides_clean_v9_json";
    private static final String KEY_TS_V9 = "slides_clean_v9_ts";
    private static final String DISK_CACHE_DIR = "surubim_hero_cache_v1";
    private static final long BANNER_TTL_MS = 12L * 60L * 60L * 1000L;
    private static final int MAX_SLIDES = 8;
    private static final int PREFETCH_DISK_COUNT = 6;
    private static final String[] TMDB_KEYS = {
            "1924847c6443ccece618e3d11fd1157c",
            "2e4bd757fb3c9abfc765e99a37fd8cec",
            "b95bdc9e0ea55b5e22569d1caf0a47c9"
    };

    private interface BmpConsumer { void accept(Bitmap b); }

    private static final class HeroSlide {
        final String posterUrl;
        final String logoUrl;

        HeroSlide(String posterUrl, String logoUrl) {
            this.posterUrl = posterUrl != null ? posterUrl : "";
            this.logoUrl = logoUrl != null ? logoUrl : "";
        }

        boolean isValid() {
            return !posterUrl.isEmpty() && !logoUrl.isEmpty();
        }
    }

    private static volatile List<HeroSlide> cachedSlidesMem = new ArrayList<>();
    private static volatile Bitmap preloadedFirstBmp = null;
    private static volatile Bitmap preloadedFirstLogoBmp = null;
    private static volatile HeroSlide preloadedFirstSlide = null;
    private static volatile boolean warmupStarted = false;
    private static volatile boolean warmupDone = false;
    private static volatile boolean bgRefreshRunning = false;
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
        private final Paint subtleBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
            subtleBorderPaint.setStyle(Paint.Style.STROKE);
            subtleBorderPaint.setColor(Color.parseColor("#1FFFFFFF"));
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
            return t.isEmpty() ? "S" : t.substring(0, 1).toUpperCase(Locale.ROOT);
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

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            ensureShaders(w, h);

            float side = Math.min(w, h);
            float left = (w - side) * 0.5f;
            float top = (h - side) * 0.5f;
            float stroke = Math.max(1.5f, side * 0.012f);
            float radius = side * 0.12f;

            boxRect.set(left, top, left + side, top + side);
            strokeRect.set(left + stroke * 0.5f, top + stroke * 0.5f,
                    left + side - stroke * 0.5f, top + side - stroke * 0.5f);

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
            textPaint.setColor(Color.WHITE);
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

    // ==================== CACHE EM DISCO PERSISTENTE (0 ms / OFFLINE / WI-FI RUIM) ====================

    private static File getDiskCacheDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), DISK_CACHE_DIR);
        if (!dir.exists()) {
            try { dir.mkdirs(); } catch (Exception ignored) {}
        }
        return dir;
    }

    private static String shortHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(input.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8 && i < digest.length; i++) {
                sb.append(String.format(Locale.US, "%02x", digest[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static File posterCacheFile(Context ctx, String url) {
        return new File(getDiskCacheDir(ctx), "p_" + shortHash(url) + ".img");
    }

    private static File logoCacheFile(Context ctx, String url) {
        return new File(getDiskCacheDir(ctx), "l_" + shortHash(url) + ".png");
    }

    private static boolean hasSlideOnDisk(Context ctx, HeroSlide slide) {
        if (ctx == null || slide == null || !slide.isValid()) return false;
        File pf = posterCacheFile(ctx, slide.posterUrl);
        File lf = logoCacheFile(ctx, slide.logoUrl);
        return pf.exists() && pf.length() > 1024 && lf.exists() && lf.length() > 256;
    }

    private static boolean downloadToFileAtomic(String urlStr, File dest) {
        if (urlStr == null || urlStr.isEmpty() || dest == null) return false;
        HttpURLConnection c = null;
        File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(4500);
            c.setReadTimeout(6000);
            if (c.getResponseCode() != 200) return false;
            try (InputStream is = c.getInputStream();
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = is.read(buf)) > 0) {
                    total += n;
                    if (total > 6 * 1024 * 1024) { // limite de segurança 6 MB
                        fos.close();
                        tmp.delete();
                        return false;
                    }
                    fos.write(buf, 0, n);
                }
                fos.flush();
            }
            if (tmp.length() < 256) {
                tmp.delete();
                return false;
            }
            if (dest.exists()) dest.delete();
            if (!tmp.renameTo(dest)) {
                tmp.delete();
                return false;
            }
            return true;
        } catch (Exception ignored) {
            try { if (tmp.exists()) tmp.delete(); } catch (Exception ignored2) {}
            return false;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    private static Bitmap decodeBoundedFile(File file, int maxW, int maxH, Bitmap.Config config) {
        if (file == null || !file.exists() || file.length() < 128) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int sample = 1;
            while ((bounds.outWidth / sample) > maxW * 2 || (bounds.outHeight / sample) > maxH * 2) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = config;
            try {
                return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            } catch (OutOfMemoryError oom) {
                try {
                    BitmapFactory.Options fb = new BitmapFactory.Options();
                    fb.inSampleSize = Math.max(2, sample * 2);
                    fb.inPreferredConfig = Bitmap.Config.RGB_565;
                    return BitmapFactory.decodeFile(file.getAbsolutePath(), fb);
                } catch (Throwable ignored2) {
                    return null;
                }
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap loadPosterBitmap(Context ctx, String url, boolean allowNetwork) {
        if (ctx == null || url == null || url.isEmpty()) return null;
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int maxW = Math.max(720, Math.min(1280, dm.widthPixels));
        int maxH = Math.max(720, Math.min(1600, dm.heightPixels));
        File f = posterCacheFile(ctx, url);
        if (!f.exists() || f.length() < 1024) {
            if (!allowNetwork || !downloadToFileAtomic(url, f)) return null;
        }
        Bitmap bmp = decodeBoundedFile(f, maxW, maxH, Bitmap.Config.RGB_565);
        if (bmp == null && allowNetwork) {
            f.delete();
            if (downloadToFileAtomic(url, f)) {
                bmp = decodeBoundedFile(f, maxW, maxH, Bitmap.Config.RGB_565);
            }
        }
        return bmp;
    }

    private static Bitmap loadLogoBitmap(Context ctx, String url, boolean allowNetwork) {
        if (ctx == null || url == null || url.isEmpty()) return null;
        File f = logoCacheFile(ctx, url);
        if (!f.exists() || f.length() < 256) {
            if (!allowNetwork || !downloadToFileAtomic(url, f)) return null;
        }
        Bitmap bmp = decodeBoundedFile(f, 720, 320, Bitmap.Config.ARGB_8888);
        if (bmp == null && allowNetwork) {
            f.delete();
            if (downloadToFileAtomic(url, f)) {
                bmp = decodeBoundedFile(f, 720, 320, Bitmap.Config.ARGB_8888);
            }
        }
        return bmp;
    }

    private static void pruneDiskCache(Context ctx, List<HeroSlide> keepSlides) {
        if (ctx == null || keepSlides == null || keepSlides.isEmpty()) return;
        try {
            Set<String> keep = new HashSet<>();
            for (HeroSlide s : keepSlides) {
                if (s != null && s.isValid()) {
                    keep.add(posterCacheFile(ctx, s.posterUrl).getName());
                    keep.add(logoCacheFile(ctx, s.logoUrl).getName());
                }
            }
            File[] files = getDiskCacheDir(ctx).listFiles();
            if (files == null) return;
            for (File f : files) {
                if (f != null && f.isFile() && !keep.contains(f.getName())) {
                    f.delete();
                }
            }
        } catch (Exception ignored) {}
    }

    // ==================== WARMUP & PRÉ-CARREGAMENTO SILENCIOSO ====================

    public static void warmupBanners(final Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        if (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled()
                && preloadedFirstLogoBmp != null && !preloadedFirstLogoBmp.isRecycled()
                && !cachedSlidesMem.isEmpty()) {
            warmupDone = true;
            return;
        }
        if (warmupStarted) return;
        warmupStarted = true;
        warmupDone = false;

        AppExecutors.io(() -> {
            try {
                List<HeroSlide> slides = readCachedSlides(appCtx);
                boolean stale = isBannerCacheStale(appCtx);

                // FAST-PATH 0 ms (OFFLINE / WI-FI RUIM): tenta abrir direto do cache local salvo no celular
                if (!slides.isEmpty()) {
                    List<HeroSlide> onDisk = new ArrayList<>();
                    for (HeroSlide s : slides) {
                        if (hasSlideOnDisk(appCtx, s)) onDisk.add(s);
                    }
                    if (!onDisk.isEmpty()) {
                        Collections.shuffle(onDisk);
                        List<HeroSlide> ordered = new ArrayList<>(onDisk);
                        for (HeroSlide s : slides) {
                            if (!ordered.contains(s)) ordered.add(s);
                        }
                        cachedSlidesMem = ordered;
                        for (HeroSlide cand : onDisk) {
                            Bitmap pb = loadPosterBitmap(appCtx, cand.posterUrl, false);
                            Bitmap lb = loadLogoBitmap(appCtx, cand.logoUrl, false);
                            if (pb != null && lb != null) {
                                preloadedFirstBmp = pb;
                                preloadedFirstLogoBmp = lb;
                                preloadedFirstSlide = cand;
                                break;
                            }
                        }
                        if (preloadedFirstBmp != null && preloadedFirstLogoBmp != null) {
                            warmupDone = true;
                            notifyReadyWaiters();
                            // Atualiza o cache local silenciosamente em segundo plano se expirado ou incompleto
                            if (stale || onDisk.size() < Math.min(PREFETCH_DISK_COUNT, slides.size())) {
                                refreshAndPrefetchBackground(appCtx, stale);
                            }
                            return;
                        }
                    }
                }

                // 1º acesso sem cache em disco: busca slides limpos na TMDB e salva pôster + logo juntos em disco
                if (slides.isEmpty() || stale) {
                    List<HeroSlide> fresh = fetchCleanSlidesFromTmdb(appCtx);
                    if (!fresh.isEmpty()) slides = fresh;
                }
                if (!slides.isEmpty()) {
                    List<HeroSlide> shuffled = new ArrayList<>(slides);
                    Collections.shuffle(shuffled);
                    cachedSlidesMem = shuffled;
                    for (int i = 0; i < Math.min(3, shuffled.size()); i++) {
                        HeroSlide cand = shuffled.get(i);
                        Bitmap pb = loadPosterBitmap(appCtx, cand.posterUrl, true);
                        Bitmap lb = loadLogoBitmap(appCtx, cand.logoUrl, true);
                        if (pb != null && lb != null) {
                            preloadedFirstBmp = pb;
                            preloadedFirstLogoBmp = lb;
                            preloadedFirstSlide = cand;
                            break;
                        }
                    }
                    // Pré-baixa demais slides em segundo plano para deixar futuras aberturas 100% offline-ready
                    final List<HeroSlide> toPrefetch = new ArrayList<>(shuffled);
                    AppExecutors.io(() -> prefetchSlidesToDisk(appCtx, toPrefetch));
                }
            } catch (Exception ignored) {
            } finally {
                if (preloadedFirstBmp == null || preloadedFirstBmp.isRecycled()) {
                    // Permite nova tentativa automática quando a internet voltar
                    warmupStarted = false;
                }
                warmupDone = true;
                notifyReadyWaiters();
            }
        });
    }

    private static void refreshAndPrefetchBackground(final Context appCtx, final boolean fetchFreshMetadata) {
        if (bgRefreshRunning) return;
        bgRefreshRunning = true;
        AppExecutors.io(() -> {
            try {
                List<HeroSlide> targetSlides = fetchFreshMetadata
                        ? fetchCleanSlidesFromTmdb(appCtx)
                        : readCachedSlides(appCtx);
                if (targetSlides.isEmpty()) targetSlides = readCachedSlides(appCtx);
                if (!targetSlides.isEmpty()) {
                    prefetchSlidesToDisk(appCtx, targetSlides);
                    pruneDiskCache(appCtx, targetSlides);
                    List<HeroSlide> merged = new ArrayList<>(targetSlides);
                    Collections.shuffle(merged);
                    cachedSlidesMem = merged;
                }
            } catch (Exception ignored) {
            } finally {
                bgRefreshRunning = false;
            }
        });
    }

    private static void prefetchSlidesToDisk(Context appCtx, List<HeroSlide> slides) {
        if (appCtx == null || slides == null) return;
        int cachedCount = 0;
        for (HeroSlide s : slides) {
            if (cachedCount >= PREFETCH_DISK_COUNT) break;
            if (s == null || !s.isValid()) continue;
            if (hasSlideOnDisk(appCtx, s)) {
                cachedCount++;
                continue;
            }
            boolean okP = downloadToFileAtomic(s.posterUrl, posterCacheFile(appCtx, s.posterUrl));
            boolean okL = okP && downloadToFileAtomic(s.logoUrl, logoCacheFile(appCtx, s.logoUrl));
            if (okP && okL) cachedCount++;
        }
    }

    public static void waitUntilBannerReady(final Activity act, final long maxWaitMs, final Runnable onReady) {
        if (onReady == null) return;
        if (warmupDone || (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled()
                && preloadedFirstLogoBmp != null && !preloadedFirstLogoBmp.isRecycled())) {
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
            long ts = sp.getLong(KEY_TS_V9, 0L);
            return ts <= 0L || (System.currentTimeMillis() - ts) >= BANNER_TTL_MS;
        } catch (Exception e) {
            return true;
        }
    }

    private static List<HeroSlide> readCachedSlides(Context ctx) {
        List<HeroSlide> slides = new ArrayList<>();
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_BANNERS, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_SLIDES_V9, "");
            if (raw == null || !raw.startsWith("[")) return slides;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length() && slides.size() < MAX_SLIDES; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                HeroSlide hs = new HeroSlide(o.optString("p", ""), o.optString("l", ""));
                if (hs.isValid()) slides.add(hs);
            }
            if (!slides.isEmpty()) cachedSlidesMem = slides;
        } catch (Exception ignored) {}
        return slides;
    }

    private static boolean isTextlessLang(JSONObject imgObj) {
        if (imgObj == null) return false;
        if (imgObj.isNull("iso_639_1")) return true;
        String lang = imgObj.optString("iso_639_1", "").trim();
        return lang.isEmpty() || "null".equalsIgnoreCase(lang) || "xx".equalsIgnoreCase(lang);
    }

    private static String httpGetString(String urlStr, int connectMs, int readMs) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() != 200) return null;
            BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception ignored) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    /**
     * Busca na TMDB exclusivamente obras com:
     * 1) Cartaz limpo SEM texto embutido (iso_639_1 == null) — retrato em celular, paisagem em tablet/landscape
     * 2) Logo oficial PNG transparente (/images -> logos, priorizando pt > en > null)
     */
    private static List<HeroSlide> fetchCleanSlidesFromTmdb(Context ctx) {
        List<HeroSlide> fetched = new ArrayList<>();
        Set<String> seenPosters = new HashSet<>();
        String todayStr = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        boolean isPortraitDevice = ctx == null
                || ctx.getResources().getDisplayMetrics().heightPixels
                >= ctx.getResources().getDisplayMetrics().widthPixels;

        for (String key : TMDB_KEYS) {
            int inspected = 0;
            for (int page = 1; page <= 2 && fetched.size() < MAX_SLIDES && inspected < 18; page++) {
                String body = httpGetString(
                        "https://api.themoviedb.org/3/trending/all/week?language=pt-BR&page=" + page + "&api_key=" + key,
                        4000, 4500);
                if (body == null) break;
                try {
                    JSONArray res = new JSONObject(body).optJSONArray("results");
                    if (res == null) break;
                    for (int i = 0; i < res.length() && fetched.size() < MAX_SLIDES && inspected < 18; i++) {
                        JSONObject item = res.optJSONObject(i);
                        if (item == null) continue;
                        String mt = item.optString("media_type", "movie");
                        if (!"movie".equals(mt) && !"tv".equals(mt)) continue;
                        int tmdbId = item.optInt("id", -1);
                        if (tmdbId <= 0) continue;

                        String dateRaw = "tv".equals(mt)
                                ? item.optString("first_air_date", "")
                                : item.optString("release_date", "");
                        if (dateRaw == null || dateRaw.length() < 10) continue;
                        if (dateRaw.substring(0, 10).compareTo(todayStr) > 0) continue;
                        if (item.optInt("vote_count", 0) < 25) continue;

                        inspected++;
                        HeroSlide clean = fetchCleanArtAndLogoForItem(key, mt, tmdbId, isPortraitDevice);
                        if (clean != null && clean.isValid() && !seenPosters.contains(clean.posterUrl)) {
                            seenPosters.add(clean.posterUrl);
                            fetched.add(clean);
                        }
                    }
                } catch (Exception ignored) {
                    break;
                }
            }
            if (!fetched.isEmpty()) break;
        }

        if (!fetched.isEmpty()) {
            cachedSlidesMem = new ArrayList<>(fetched);
            if (ctx != null) {
                try {
                    JSONArray arr = new JSONArray();
                    for (HeroSlide hs : fetched) {
                        JSONObject o = new JSONObject();
                        o.put("p", hs.posterUrl);
                        o.put("l", hs.logoUrl);
                        arr.put(o);
                    }
                    ctx.getSharedPreferences(PREF_BANNERS, Context.MODE_PRIVATE).edit()
                            .putString(KEY_SLIDES_V9, arr.toString())
                            .putLong(KEY_TS_V9, System.currentTimeMillis())
                            .apply();
                } catch (Exception ignored) {}
            }
        }
        return fetched;
    }

    private static HeroSlide fetchCleanArtAndLogoForItem(String apiKey, String mediaType, int tmdbId, boolean preferPortrait) {
        String imgBody = httpGetString(
                "https://api.themoviedb.org/3/" + mediaType + "/" + tmdbId
                        + "/images?api_key=" + apiKey + "&include_image_language=null,pt,en",
                3500, 4000);
        if (imgBody == null) return null;
        try {
            JSONObject json = new JSONObject(imgBody);

            // 1. Logo PNG oficial transparente (pt > en > neutro, nunca SVG)
            String bestLogoPath = null;
            double bestLogoScore = -1.0;
            JSONArray logos = json.optJSONArray("logos");
            if (logos != null) {
                for (int i = 0; i < logos.length(); i++) {
                    JSONObject lo = logos.optJSONObject(i);
                    if (lo == null) continue;
                    String fp = lo.optString("file_path", "");
                    if (fp.isEmpty() || fp.toLowerCase(Locale.ROOT).endsWith(".svg")) continue;
                    String lang = lo.isNull("iso_639_1") ? "" : lo.optString("iso_639_1", "");
                    double langBonus = "pt".equalsIgnoreCase(lang) ? 100.0
                            : ("en".equalsIgnoreCase(lang) ? 60.0 : 25.0);
                    double vote = lo.optDouble("vote_average", 0.0) * 3.0;
                    double aspect = lo.optDouble("aspect_ratio", 2.0);
                    double aspectBonus = (aspect >= 1.15 && aspect <= 5.5) ? 15.0 : 0.0;
                    double score = langBonus + vote + aspectBonus;
                    if (score > bestLogoScore) {
                        bestLogoScore = score;
                        bestLogoPath = fp;
                    }
                }
            }
            if (bestLogoPath == null) return null;

            // 2. Arte 100% SEM TEXTO (iso_639_1 == null)
            String bestPosterPath = null;
            if (preferPortrait) {
                double bestPScore = -1.0;
                JSONArray posters = json.optJSONArray("posters");
                if (posters != null) {
                    for (int i = 0; i < posters.length(); i++) {
                        JSONObject po = posters.optJSONObject(i);
                        if (!isTextlessLang(po)) continue;
                        String fp = po.optString("file_path", "");
                        if (fp.isEmpty()) continue;
                        int w = po.optInt("width", 0);
                        double aspect = po.optDouble("aspect_ratio", 0.667);
                        if (aspect < 0.50 || aspect > 0.85) continue;
                        double score = po.optDouble("vote_average", 0.0) * 5.0
                                + Math.min(po.optInt("vote_count", 0), 50) * 0.25
                                + (w >= 1000 ? 12.0 : (w >= 500 ? 6.0 : 0.0));
                        if (score > bestPScore) {
                            bestPScore = score;
                            bestPosterPath = fp;
                        }
                    }
                }
            }

            String bestBackdropPath = null;
            if (bestPosterPath == null) {
                double bestBdScore = -1.0;
                JSONArray backdrops = json.optJSONArray("backdrops");
                if (backdrops != null) {
                    for (int i = 0; i < backdrops.length(); i++) {
                        JSONObject bd = backdrops.optJSONObject(i);
                        if (!isTextlessLang(bd)) continue;
                        String fp = bd.optString("file_path", "");
                        if (fp.isEmpty()) continue;
                        int w = bd.optInt("width", 0);
                        double score = bd.optDouble("vote_average", 0.0) * 5.0
                                + Math.min(bd.optInt("vote_count", 0), 50) * 0.25
                                + (w >= 1280 ? 10.0 : 0.0);
                        if (score > bestBdScore) {
                            bestBdScore = score;
                            bestBackdropPath = fp;
                        }
                    }
                }
            }

            String artUrl = null;
            if (bestPosterPath != null) {
                artUrl = "https://image.tmdb.org/t/p/w780" + bestPosterPath;
            } else if (bestBackdropPath != null) {
                artUrl = "https://image.tmdb.org/t/p/w1280" + bestBackdropPath;
            }
            if (artUrl == null) return null;

            String logoUrl = "https://image.tmdb.org/t/p/w500" + bestLogoPath;
            return new HeroSlide(artUrl, logoUrl);
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Extrai cor escura atmosférica da metade inferior do pôster em < 1 ms (zero biblioteca externa). */
    private static int extractAmbientBaseColor(Bitmap bmp) {
        if (bmp == null || bmp.isRecycled()) return Color.parseColor("#11131A");
        try {
            int w = bmp.getWidth(), h = bmp.getHeight();
            if (w <= 4 || h <= 4) return Color.parseColor("#11131A");
            long rSum = 0, gSum = 0, bSum = 0;
            int cnt = 0;
            int yStart = (int) (h * 0.45f);
            int yEnd = (int) (h * 0.92f);
            int stepX = Math.max(1, w / 8);
            int stepY = Math.max(1, (yEnd - yStart) / 6);
            for (int y = yStart; y < yEnd; y += stepY) {
                for (int x = stepX / 2; x < w; x += stepX) {
                    int px = bmp.getPixel(x, y);
                    rSum += Color.red(px);
                    gSum += Color.green(px);
                    bSum += Color.blue(px);
                    cnt++;
                }
            }
            if (cnt <= 0) return Color.parseColor("#11131A");
            int r = (int) (rSum / cnt);
            int g = (int) (gSum / cnt);
            int b = (int) (bSum / cnt);
            int dr = Math.min(44, Math.max(12, (int) (r * 0.22f) + 8));
            int dg = Math.min(44, Math.max(12, (int) (g * 0.22f) + 8));
            int db = Math.min(50, Math.max(16, (int) (b * 0.24f) + 10));
            return Color.rgb(dr, dg, db);
        } catch (Throwable ignored) {
            return Color.parseColor("#11131A");
        }
    }

    private static int lightenColor(int base, int add) {
        return Color.rgb(
                Math.min(255, Color.red(base) + add),
                Math.min(255, Color.green(base) + add),
                Math.min(255, Color.blue(base) + add));
    }

    /**
     * Dock inferior com curvatura convexa suave (arco arquitetônico) + filete especular 1dp no contorno superior.
     * Desenhado nativamente em Canvas (60 fps, zero bitmap em RAM).
     */
    private static final class CurvedProfileDockView extends View {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path fillPath = new Path();
        private final Path rimPath = new Path();
        private int dockColor = Color.parseColor("#1B1D26");
        private int bottomColor = Color.parseColor("#12141B");
        private final float archRisePx;

        CurvedProfileDockView(Context ctx) {
            super(ctx);
            this.archRisePx = dp(ctx, 26);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, ctx.getResources().getDisplayMetrics().density));
        }

        void setDockColors(int topCol, int botCol) {
            this.dockColor = topCol;
            this.bottomColor = botCol;
            updateShaders(getWidth(), getHeight());
            invalidate();
        }

        private void updateShaders(int w, int h) {
            if (w <= 0 || h <= 0) return;
            fillPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{ dockColor, bottomColor },
                    new float[]{ 0f, 1f },
                    Shader.TileMode.CLAMP));
            rimPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{ 0x05FFFFFF, 0x24FFFFFF, 0x24FFFFFF, 0x05FFFFFF },
                    new float[]{ 0f, 0.28f, 0.72f, 1f },
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            updateShaders(w, h);
            float yEdge = archRisePx;
            float yCtrl = -archRisePx * 0.42f;
            fillPath.reset();
            fillPath.moveTo(0f, yEdge);
            fillPath.quadTo(w * 0.5f, yCtrl, w, yEdge);
            fillPath.lineTo(w, h);
            fillPath.lineTo(0f, h);
            fillPath.close();

            rimPath.reset();
            rimPath.moveTo(0f, yEdge);
            rimPath.quadTo(w * 0.5f, yCtrl, w, yEdge);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawPath(fillPath, fillPaint);
            canvas.drawPath(rimPath, rimPaint);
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
        showPickerDialog(act, false, onSelected);
    }

    public static void showPickerDialog(final Activity act, final boolean startInEditMode, final Runnable onSelected) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final List<ProfileManager.Profile> profiles = ProfileManager.getProfiles(act);
        if (profiles.isEmpty() || (!startInEditMode && profiles.size() < 2)) {
            if (onSelected != null) onSelected.run();
            return;
        }

        final Context appCtx = act.getApplicationContext();
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(true);

        final FrameLayout root = new FrameLayout(act);
        root.setAlpha(0f);

        // ==================== CAMADA 1: PALCO CINEMA (74% RETRATO) + AMBIENT TINT ====================
        final DisplayMetrics dm = act.getResources().getDisplayMetrics();
        final int screenW = dm.widthPixels;
        final int screenH = dm.heightPixels;
        final float screenWDp = screenW / Math.max(1f, dm.density);
        final boolean isLandscape = screenW > screenH;
        final boolean isCompact = !isLandscape && screenWDp < 350f;
        final boolean isTablet = Math.min(screenW, screenH) / Math.max(1f, dm.density) >= 560f;
        final int bannerH = isLandscape
                ? ViewGroup.LayoutParams.MATCH_PARENT
                : Math.max(dp(act, 360), Math.round(screenH * 0.74f));

        final int[] currentAmbient = { Color.parseColor("#13151D") };
        root.setBackgroundColor(currentAmbient[0]);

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

        // Vinheta superior sutil para legibilidade da barra de status
        final View topBlend = new View(act);
        GradientDrawable topGd = new GradientDrawable(
                isLandscape ? GradientDrawable.Orientation.LEFT_RIGHT : GradientDrawable.Orientation.TOP_BOTTOM,
                isLandscape
                        ? new int[]{ 0xE60D0F16, 0xA00D0F16, 0x260D0F16, 0x000D0F16 }
                        : new int[]{ 0x99080A10, 0x2E080A10, 0x00080A10 }
        );
        topGd.setDither(true);
        topBlend.setBackground(topGd);
        if (isLandscape) {
            bannerStage.addView(topBlend, new FrameLayout.LayoutParams(
                    Math.round(screenW * 0.56f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
        } else {
            bannerStage.addView(topBlend, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, getStatusBarHeight(act) + dp(act, 68), Gravity.TOP));
        }

        // Fusão atmosférica inferior tingida pela cor do pôster
        final View botBlend = new View(act);
        final Runnable[] updateAmbientScrim = new Runnable[1];
        updateAmbientScrim[0] = () -> {
            int amb = currentAmbient[0];
            int r = Color.red(amb), g = Color.green(amb), b = Color.blue(amb);
            GradientDrawable gd = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{
                            Color.argb(0, r, g, b),
                            Color.argb(95, r, g, b),
                            Color.argb(205, r, g, b),
                            Color.argb(246, r, g, b),
                            Color.argb(255, r, g, b)
                    });
            gd.setDither(true);
            botBlend.setBackground(gd);
            root.setBackgroundColor(amb);
        };
        int botH = isLandscape ? Math.round(screenH * 0.44f) : Math.round(bannerH * 0.56f);
        bannerStage.addView(botBlend, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, botH, Gravity.BOTTOM));

        root.addView(bannerStage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, bannerH, Gravity.TOP));

        // ==================== CAMADA 2: LOGO OFICIAL TMDB (MINIMALISTA) + ARCO CURVO + GRADE ====================
        final FrameLayout lowerStage = new FrameLayout(act);
        lowerStage.setClipChildren(false);
        lowerStage.setClipToPadding(false);
        root.addView(lowerStage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        final CurvedProfileDockView curvedDock = new CurvedProfileDockView(act);
        final FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(act, isLandscape ? 190 : 210), Gravity.BOTTOM);
        lowerStage.addView(curvedDock, dockLp);

        final LinearLayout content = new LinearLayout(act);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        int sidePad = dp(act, isCompact ? 16 : 24);
        int botNavPad = dp(act, isLandscape ? 20 : 34);
        content.setPadding(sidePad, dp(act, 6), sidePad, botNavPad);
        lowerStage.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        // Palco minimalista da Logo PNG oficial da TMDB (zero texto duplicado, zero legenda "Assista agora")
        final int logoMaxW = Math.min(dp(act, 270), Math.round(screenW * 0.68f));
        final int logoMaxH = dp(act, isLandscape ? 52 : (isCompact ? 56 : 68));
        final FrameLayout logoStage = new FrameLayout(act);
        logoStage.setPadding(dp(act, 10), 0, dp(act, 10), dp(act, isLandscape ? 16 : 24));

        final ImageView logoA = new ImageView(act);
        logoA.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logoA.setAdjustViewBounds(true);
        logoA.setMaxWidth(logoMaxW);
        logoA.setMaxHeight(logoMaxH);
        logoA.setAlpha(0f);
        logoStage.addView(logoA, new FrameLayout.LayoutParams(
                logoMaxW, logoMaxH, Gravity.CENTER));

        final ImageView logoB = new ImageView(act);
        logoB.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logoB.setAdjustViewBounds(true);
        logoB.setMaxWidth(logoMaxW);
        logoB.setMaxHeight(logoMaxH);
        logoB.setAlpha(0f);
        logoStage.addView(logoB, new FrameLayout.LayoutParams(
                logoMaxW, logoMaxH, Gravity.CENTER));

        content.addView(logoStage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView heading = new TextView(act);
        heading.setText("");
        heading.setVisibility(View.GONE);
        heading.setTextColor(Color.parseColor("#C8CDD6"));
        heading.setTextSize(15f);
        heading.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0, 0, 0, dp(act, 16));
        content.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout gridContainer = new LinearLayout(act);
        gridContainer.setOrientation(LinearLayout.VERTICAL);
        gridContainer.setGravity(Gravity.CENTER_HORIZONTAL);
        gridContainer.setClipChildren(false);
        gridContainer.setClipToPadding(false);
        content.addView(gridContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        gridContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
            int gridH = b - t;
            if (gridH > 0) {
                int desiredDockH = gridH + botNavPad + dp(act, 14);
                if (dockLp.height != desiredDockH) {
                    dockLp.height = desiredDockH;
                    curvedDock.setLayoutParams(dockLp);
                }
            }
        });

        updateAmbientScrim[0].run();
        curvedDock.setDockColors(lightenColor(currentAmbient[0], 14), currentAmbient[0]);

        final Handler slideHandler = new Handler(Looper.getMainLooper());
        final boolean[] alive = { true };
        final ValueAnimator[] ambientAnimRef = { null };
        final BmpConsumer applyAmbientFromBitmap = bmp -> {
            if (!alive[0]) return;
            int nextAmb = extractAmbientBaseColor(bmp);
            int prevAmb = currentAmbient[0];
            if (ambientAnimRef[0] != null) ambientAnimRef[0].cancel();
            ValueAnimator va = ValueAnimator.ofObject(new ArgbEvaluator(), prevAmb, nextAmb);
            va.setDuration(1200L);
            va.addUpdateListener(anim -> {
                if (!alive[0]) return;
                int col = (Integer) anim.getAnimatedValue();
                currentAmbient[0] = col;
                updateAmbientScrim[0].run();
                curvedDock.setDockColors(lightenColor(col, 14), col);
            });
            ambientAnimRef[0] = va;
            va.start();
        };

        final boolean[] editMode = { startInEditMode };
        final boolean[] launching = { false };
        final int avDp = isTablet ? 100 : (isCompact ? 74 : (isLandscape ? 80 : 84));
        final int gapDp = isTablet ? 24 : (isCompact ? 14 : 18);
        final int cols = isLandscape ? 4 : 3;

        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            gridContainer.removeAllViews();
            List<ProfileManager.Profile> curList = ProfileManager.getProfiles(act);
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
                            avatarBox.addView(pencilIv, new FrameLayout.LayoutParams(
                                    dp(act, 28), dp(act, 28), Gravity.CENTER));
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
                            if (a == MotionEvent.ACTION_DOWN) {
                                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90L).start();
                            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                                v.animate().scaleX(1f).scaleY(1f).setDuration(130L).start();
                            }
                            return false;
                        });

                        item.setOnClickListener(v -> {
                            if (editMode[0]) {
                                ProfileEditActivity.launch(act, pr.id, () -> {
                                    if (!act.isFinishing() && !act.isDestroyed() && dlg.isShowing()) {
                                        renderRef[0].run();
                                    }
                                });
                                return;
                            }
                            if (launching[0]) return;
                            launching[0] = true;
                            slideHandler.removeCallbacksAndMessages(null);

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
                            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                                    avW, avH, Gravity.TOP | Gravity.START);
                            flyAvatar.setTranslationX(startX);
                            flyAvatar.setTranslationY(startY);
                            root.addView(flyAvatar, flp);

                            avatar.setVisibility(View.INVISIBLE);

                            TimeInterpolator easeOut = (Build.VERSION.SDK_INT >= 21)
                                    ? new PathInterpolator(0.22f, 1f, 0.36f, 1f)
                                    : new DecelerateInterpolator(2.2f);

                            zoomVeil.animate().alpha(1f).setDuration(260L).setInterpolator(easeOut).start();
                            content.animate().alpha(0f).setDuration(200L).start();
                            curvedDock.animate().alpha(0f).setDuration(200L).start();

                            flyAvatar.animate()
                                    .translationX(targetX)
                                    .translationY(targetY)
                                    .scaleX(1.72f)
                                    .scaleY(1.72f)
                                    .setDuration(360L)
                                    .setInterpolator(easeOut)
                                    .withEndAction(() -> {
                                        if (!alive[0] || act.isFinishing() || act.isDestroyed()) return;
                                        ProfileManager.switchToProfile(act, pr.id, onSelected);
                                        slideHandler.postDelayed(() -> {
                                            if (!alive[0] || act.isFinishing() || act.isDestroyed()) return;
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
                        final LinearLayout editTile = new LinearLayout(act);
                        editTile.setOrientation(LinearLayout.VERTICAL);
                        editTile.setGravity(Gravity.CENTER_HORIZONTAL);
                        editTile.setClickable(true);
                        editTile.setFocusable(true);
                        if (Build.VERSION.SDK_INT >= 26) editTile.setDefaultFocusHighlightEnabled(false);

                        FrameLayout tileBox = new FrameLayout(act);
                        GradientDrawable tileBg = new GradientDrawable();
                        tileBg.setColor(Color.parseColor("#38FFFFFF"));
                        tileBg.setStroke(dp(act, 1), Color.parseColor("#18FFFFFF"));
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
                            if (a == MotionEvent.ACTION_DOWN) {
                                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90L).start();
                            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                                v.animate().scaleX(1f).scaleY(1f).setDuration(130L).start();
                            }
                            return false;
                        });

                        editTile.setOnClickListener(v -> {
                            if (startInEditMode && editMode[0]) {
                                try { dlg.dismiss(); } catch (Exception ignored) {}
                                return;
                            }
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

            if (editMode[0]) {
                heading.setText("Editar perfis");
                heading.setVisibility(View.VISIBLE);
            } else {
                heading.setText("");
                heading.setVisibility(View.GONE);
            }
        };

        // ==================== SLIDESHOW CALMO & SINCRONIZADO (PÔSTER LIMPO + LOGO PNG TMDB) ====================
        final List<HeroSlide> slideList = new ArrayList<>(cachedSlidesMem);
        final int[] curIdx = { 0 };
        final boolean[] useA = { true };
        final int[] consecutiveFails = { 0 };
        final Runnable[] cycleTask = new Runnable[1];

        cycleTask[0] = () -> {
            if (!alive[0] || launching[0] || !dlg.isShowing() || slideList.isEmpty()) return;
            final HeroSlide nextSlide = slideList.get(curIdx[0] % slideList.size());
            curIdx[0] = (curIdx[0] + 1) % slideList.size();

            AppExecutors.io(() -> {
                final Bitmap pb = loadPosterBitmap(appCtx, nextSlide.posterUrl, true);
                final Bitmap lb = pb != null ? loadLogoBitmap(appCtx, nextSlide.logoUrl, true) : null;
                slideHandler.post(() -> {
                    if (!alive[0] || launching[0] || !dlg.isShowing()) return;
                    if (pb == null || lb == null) {
                        consecutiveFails[0]++;
                        // Se estiver sem internet e nenhum outro slide estiver em disco, para sem ficar em loop
                        if (consecutiveFails[0] < slideList.size()) {
                            slideHandler.postDelayed(cycleTask[0], 2500L);
                        }
                        return;
                    }
                    consecutiveFails[0] = 0;

                    ImageView inImg = useA[0] ? imgA : imgB;
                    ImageView outImg = useA[0] ? imgB : imgA;
                    ImageView inLogo = useA[0] ? logoA : logoB;
                    ImageView outLogo = useA[0] ? logoB : logoA;
                    useA[0] = !useA[0];

                    inImg.animate().cancel();
                    outImg.animate().cancel();
                    inImg.setImageBitmap(pb);
                    inImg.setAlpha(0f);
                    inImg.setScaleX(1.0f);
                    inImg.setScaleY(1.0f);
                    inImg.bringToFront();
                    topBlend.bringToFront();
                    botBlend.bringToFront();

                    inLogo.animate().cancel();
                    outLogo.animate().cancel();
                    inLogo.setImageBitmap(lb);
                    inLogo.setAlpha(0f);
                    inLogo.setTranslationY(dp(act, 6));
                    inLogo.bringToFront();

                    applyAmbientFromBitmap.accept(pb);

                    ObjectAnimator fadeInImg = ObjectAnimator.ofFloat(inImg, "alpha", 0f, 0.94f);
                    fadeInImg.setDuration(1600L);
                    fadeInImg.start();
                    inImg.animate().scaleX(1.04f).scaleY(1.04f).setDuration(10000L).start();

                    ObjectAnimator fadeOutImg = ObjectAnimator.ofFloat(outImg, "alpha", outImg.getAlpha(), 0f);
                    fadeOutImg.setDuration(1800L);
                    fadeOutImg.start();

                    outLogo.animate().setStartDelay(0L).alpha(0f).translationY(dp(act, -4)).setDuration(520L).start();
                    inLogo.animate().alpha(1f).translationY(0f).setStartDelay(220L).setDuration(900L)
                            .setInterpolator(new DecelerateInterpolator(1.6f)).start();

                    if (slideList.size() > 1) {
                        slideHandler.postDelayed(cycleTask[0], 8500L);
                    }
                });
            });
        };

        dlg.setOnDismissListener(d -> {
            alive[0] = false;
            slideHandler.removeCallbacksAndMessages(null);
            imgA.animate().cancel();
            imgB.animate().cancel();
            logoA.animate().cancel();
            logoB.animate().cancel();
            root.animate().cancel();
            content.animate().cancel();
            curvedDock.animate().cancel();
            if (ambientAnimRef[0] != null) ambientAnimRef[0].cancel();
            if (startInEditMode && !launching[0] && onSelected != null) {
                onSelected.run();
            }
        });

        // Pinta pôster + logo oficial PNG + cor ambiente JUNTOS antes de dlg.show() (zero pop-in!)
        boolean hasPreloaded = preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled()
                && preloadedFirstLogoBmp != null && !preloadedFirstLogoBmp.isRecycled();
        if (hasPreloaded) {
            imgA.setImageBitmap(preloadedFirstBmp);
            imgA.setAlpha(0.94f);
            logoA.setImageBitmap(preloadedFirstLogoBmp);
            logoA.setAlpha(1f);
            useA[0] = false;
            currentAmbient[0] = extractAmbientBaseColor(preloadedFirstBmp);
            updateAmbientScrim[0].run();
            curvedDock.setDockColors(lightenColor(currentAmbient[0], 14), currentAmbient[0]);

            if (preloadedFirstSlide != null) {
                for (int i = 0; i < slideList.size(); i++) {
                    if (slideList.get(i).posterUrl.equals(preloadedFirstSlide.posterUrl)) {
                        curIdx[0] = (i + 1) % slideList.size();
                        break;
                    }
                }
            }
        }

        dlg.setContentView(root);
        applyEdgeToEdgeWindow(dlg);
        if (act.isFinishing() || act.isDestroyed()) return;
        try { dlg.show(); } catch (Throwable ignored) { return; }
        renderRef[0].run();

        // Revelação única, calma e sincronizada da tela inteira (pôster + logo + arco + perfis juntos)
        root.animate().alpha(1f).setDuration(420L).setInterpolator(new DecelerateInterpolator(1.6f)).start();

        if (hasPreloaded) {
            imgA.animate().scaleX(1.04f).scaleY(1.04f).setDuration(10000L).start();
            if (slideList.size() > 1) {
                slideHandler.postDelayed(cycleTask[0], 8500L);
            }
        } else if (!slideList.isEmpty()) {
            slideHandler.post(cycleTask[0]);
        } else {
            warmupBanners(act);
            waitUntilBannerReady(act, 4500L, () -> {
                if (!alive[0] || launching[0] || !dlg.isShowing()) return;
                if (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled()
                        && preloadedFirstLogoBmp != null && !preloadedFirstLogoBmp.isRecycled()) {
                    imgA.setImageBitmap(preloadedFirstBmp);
                    imgA.setAlpha(0f);
                    logoA.setImageBitmap(preloadedFirstLogoBmp);
                    logoA.setAlpha(0f);
                    useA[0] = false;
                    applyAmbientFromBitmap.accept(preloadedFirstBmp);
                    imgA.animate().alpha(0.94f).setDuration(900L).start();
                    imgA.animate().scaleX(1.04f).scaleY(1.04f).setDuration(10000L).start();
                    logoA.animate().alpha(1f).setDuration(900L).start();
                    slideList.clear();
                    slideList.addAll(cachedSlidesMem);
                    curIdx[0] = slideList.size() > 1 ? 1 : 0;
                    if (slideList.size() > 1) {
                        slideHandler.postDelayed(cycleTask[0], 8500L);
                    }
                } else if (!cachedSlidesMem.isEmpty()) {
                    slideList.clear();
                    slideList.addAll(cachedSlidesMem);
                    curIdx[0] = 0;
                    slideHandler.post(cycleTask[0]);
                }
            });
        }

        // Pré-aquece o catálogo da Home somente após a entrada suave para não disputar Wi-Fi na abertura
        slideHandler.postDelayed(() -> {
            if (alive[0] && !act.isFinishing() && !act.isDestroyed()) {
                TmdbClient.prewarmProfilePickerCatalogAsync(act);
            }
        }, 1800L);
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
