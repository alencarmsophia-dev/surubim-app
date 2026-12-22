package app.surubim.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Loader de imagens em alta definição para celular:
 * - Posters nítidos (até 440x660, ARGB_8888)
 * - Hero Banners e Backdrops em HD real (até 1280x720, RGB_565 opaco) sem embaçamento
 * - Memória adaptativa para aparelhos de 1 GB RAM, escrita atômica em disco e trim com throttle
 */
public class ImageLoader {
    private static final long MAX_DISK_BYTES = 90L * 1024L * 1024L;
    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final long TRIM_INTERVAL_MS = 30_000L;
    private static ImageLoader instance;

    private final LruCache<String, Bitmap> memCache;
    private final File diskDir;
    private final ExecutorService pool;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object trimLock = new Object();
    private volatile long lastTrimAt = 0L;
    private final ConcurrentHashMap<String, Long> failedUrls = new ConcurrentHashMap<>();
    private static final long FAIL_TTL_MS = 180_000L;

    public interface LoadCallback {
        void onBitmap(Bitmap bmp);
    }

    public static synchronized ImageLoader get(Context ctx) {
        if (instance == null) instance = new ImageLoader(ctx.getApplicationContext());
        return instance;
    }

    private ImageLoader(Context ctx) {
        diskDir = new File(ctx.getCacheDir(), "posters_hd");
        if (!diskDir.exists()) diskDir.mkdirs();

        ThreadPoolExecutor exec = new ThreadPoolExecutor(
                4, 4, 30L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>());
        exec.allowCoreThreadTimeOut(true);
        pool = exec;

        int maxMemKb = Math.min(24 * 1024, Math.max(8 * 1024, (int) (Runtime.getRuntime().maxMemory() / 1024 / 8)));
        memCache = new LruCache<String, Bitmap>(maxMemKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getAllocationByteCount() / 1024);
            }
        };
    }

    public void load(final String url, final ImageView iv) {
        loadInternal(url, iv, 440, 660, "p_", false, false, null);
    }

    public void loadHero(final String url, final ImageView iv) {
        loadInternal(url, iv, 1280, 720, "hd_", true, false, null);
    }

    /** Carrega logo PNG transparente preservando canal alpha (ARGB_8888, sem fundo preto). */
    public void loadLogo(final String url, final ImageView iv, final LoadCallback cb) {
        loadInternal(url, iv, 480, 220, "lg_", false, true, cb);
    }

    /** Carrega thumbnail 16:9 leve (RGB_565) para episodios em lista 60 fps. */
    public void loadThumb(final String url, final ImageView iv) {
        loadInternal(url, iv, 360, 204, "th_", false, false, null);
    }

    public Bitmap prefetchLogoSync(final String url) {
        if (url == null || !url.startsWith("http")) return null;
        final String key = "lg_" + md5(url);
        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        Bitmap bmp = loadDiskOrNet(url, key, 480, 220, true);
        if (bmp != null) memCache.put(key, bmp);
        return bmp;
    }

    public void trimMemory() {
        try {
            memCache.trimToSize(Math.max(1024, memCache.maxSize() / 3));
        } catch (Exception ignored) {}
    }

    public Bitmap getCachedHero(final String url) {
        if (url == null || !url.startsWith("http")) return null;
        Bitmap cached = memCache.get("hd_" + md5(url));
        return (cached != null && !cached.isRecycled()) ? cached : null;
    }

    public Bitmap prefetchPosterSync(final String url) {
        if (url == null || !url.startsWith("http")) return null;
        final String key = "p_" + md5(url);
        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        Bitmap bmp = loadDiskOrNet(url, key, 440, 660);
        if (bmp != null) memCache.put(key, bmp);
        return bmp;
    }

    public Bitmap prefetchHeroSync(final String url) {
        if (url == null || !url.startsWith("http")) return null;
        final String key = "hd_" + md5(url);
        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        Bitmap bmp = loadDiskOrNet(url, key, 1280, 720);
        if (bmp != null) memCache.put(key, bmp);
        return bmp;
    }

    public void loadLogoWithCallback(final String url, final LoadCallback cb) {
        if (url == null || !url.startsWith("http")) {
            if (cb != null) main.post(() -> cb.onBitmap(null));
            return;
        }
        final String key = "lg_" + md5(url);
        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            if (cb != null) main.post(() -> cb.onBitmap(cached));
            return;
        }
        pool.execute(() -> {
            Bitmap bmp = loadDiskOrNet(url, key, 192, 192, true);
            if (bmp != null) memCache.put(key, bmp);
            if (cb != null) main.post(() -> cb.onBitmap(bmp));
        });
    }

    public void loadHeroWithCallback(final String url, final LoadCallback cb) {
        if (url == null || !url.startsWith("http")) {
            if (cb != null) main.post(() -> cb.onBitmap(null));
            return;
        }
        final String key = "hd_" + md5(url);
        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            if (cb != null) main.post(() -> cb.onBitmap(cached));
            return;
        }
        pool.execute(() -> {
            Bitmap bmp = loadDiskOrNet(url, key, 1280, 720);
            if (bmp != null) memCache.put(key, bmp);
            if (cb != null) main.post(() -> cb.onBitmap(bmp));
        });
    }

    private void loadInternal(final String url, final ImageView iv, final int maxW, final int maxH,
                              final String prefix, final boolean keepPreviousWhileLoading, final boolean forceArgb, final LoadCallback cb) {
        if (iv == null) return;
        if (url == null || !url.startsWith("http")) {
            iv.animate().cancel();
            iv.setTag(url);
            if (!keepPreviousWhileLoading) iv.setImageBitmap(null);
            if (cb != null) cb.onBitmap(null);
            return;
        }
        final String key = prefix + md5(url);
        // Fast-path 0ms em RAM: checa LruCache ANTES de limpar qualquer drawable (zero piscada!)
        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            iv.animate().cancel();
            iv.setTag(url);
            iv.setAlpha(1f);
            iv.setImageBitmap(cached);
            if (cb != null) cb.onBitmap(cached);
            return;
        }
        // Se já está exibindo exatamente esta URL com drawable válido, evita reset visual
        if (url.equals(iv.getTag()) && iv.getDrawable() != null) {
            iv.setAlpha(1f);
            return;
        }
        iv.animate().cancel();
        iv.setTag(url);
        if (!keepPreviousWhileLoading) {
            iv.setImageBitmap(null);
        }
        final WeakReference<ImageView> ivRef = new WeakReference<>(iv);
        pool.execute(() -> {
            ImageView check = ivRef.get();
            if (check == null || !url.equals(check.getTag())) return;
            Bitmap bmp = loadDiskOrNet(url, key, maxW, maxH, forceArgb);
            if (bmp != null) {
                memCache.put(key, bmp);
                main.post(() -> {
                    ImageView target = ivRef.get();
                    if (target != null && url.equals(target.getTag())) {
                        target.animate().cancel();
                        if (target.getDrawable() == null) {
                            target.setAlpha(0f);
                            target.setImageBitmap(bmp);
                            target.animate().alpha(1f).setDuration(120).start();
                        } else {
                            target.setAlpha(1f);
                            target.setImageBitmap(bmp);
                        }
                        if (cb != null) cb.onBitmap(bmp);
                    }
                });
            } else if (cb != null) {
                main.post(() -> {
                    ImageView target = ivRef.get();
                    if (target != null && url.equals(target.getTag())) cb.onBitmap(null);
                });
            }
        });
    }

    private Bitmap loadDiskOrNet(String urlStr, String key, int maxW, int maxH) {
        return loadDiskOrNet(urlStr, key, maxW, maxH, false);
    }

    private Bitmap loadDiskOrNet(String urlStr, String key, int maxW, int maxH, boolean forceArgb) {
        Long failedAt = failedUrls.get(key);
        if (failedAt != null && (System.currentTimeMillis() - failedAt) < FAIL_TTL_MS) {
            return null;
        }
        File f = new File(diskDir, key + ".img");
        if (f.exists() && f.length() > 0) {
            f.setLastModified(System.currentTimeMillis());
            Bitmap decoded = decodeSampled(f, maxW, maxH, forceArgb);
            if (decoded != null) return decoded;
            f.delete();
        }
        File tmp = new File(diskDir, key + "." + Thread.currentThread().getId() + ".tmp");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(7000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Surubim/2.2");
            int code = c.getResponseCode();
            if (code != 200) { if (code == 404 || code == 403 || code == 410) failedUrls.put(key, System.currentTimeMillis()); return null; }
            boolean exceeded = false;
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n, total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_IMAGE_BYTES) {
                        exceeded = true;
                        break;
                    }
                    out.write(buf, 0, n);
                }
            }
            if (exceeded || !tmp.exists() || tmp.length() == 0) {
                if (tmp.exists()) tmp.delete();
                return null;
            }
            if (!tmp.renameTo(f)) {
                if (f.exists() && f.length() > 0) {
                    tmp.delete();
                } else {
                    Bitmap fallback = decodeSampled(tmp, maxW, maxH, forceArgb);
                    tmp.delete();
                    return fallback;
                }
            }
            trimDiskIfNeeded();
            return decodeSampled(f, maxW, maxH, forceArgb);
        } catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private Bitmap decodeSampled(File f, int maxW, int maxH, boolean forceArgb) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            int w = opts.outWidth, h = opts.outHeight;
            if (w <= 0 || h <= 0) return null;
            int sample = 1;
            while ((w / (sample * 2)) >= maxW || (h / (sample * 2)) >= maxH) {
                sample *= 2;
            }
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            o2.inPreferredConfig = forceArgb ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Throwable t) {
            return null;
        }
    }

    private void trimDiskIfNeeded() {
        long now = System.currentTimeMillis();
        if (now - lastTrimAt < TRIM_INTERVAL_MS) return;
        synchronized (trimLock) {
            now = System.currentTimeMillis();
            if (now - lastTrimAt < TRIM_INTERVAL_MS) return;
            lastTrimAt = now;
            try {
                File[] files = diskDir.listFiles();
                if (files == null || files.length < 180) return;
                long sum = 0;
                for (File f : files) {
                    if (f != null && !f.getName().endsWith(".tmp")) sum += f.length();
                }
                if (sum <= MAX_DISK_BYTES) return;
                Arrays.sort(files, Comparator.comparingLong(File::lastModified));
                for (File f : files) {
                    if (f == null || f.getName().endsWith(".tmp")) continue;
                    sum -= f.length();
                    f.delete();
                    if (sum <= MAX_DISK_BYTES * 3 / 4) break;
                }
            } catch (Exception ignored) {}
        }
    }

    private String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }
}
