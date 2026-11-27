package app.surubim.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Prévia híbrida de arraste na barra de tempo (v2.18):
 * - Vídeos baixados (Offline / file://): extrai miniatura real (176x99) do arquivo local em ~50ms via keyframe + cache LRU (0 conexões de rede)
 * - Streaming online (IPTV): ZERO 2ª conexão (100% seguro para limite de 1 tela); exibe bolha cinema flutuante com tempo exato, deslocamento (+/-) e tempo restante
 */
public class ScrubPreviewHelper {
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicInteger reqGen = new AtomicInteger(0);
    private final LruCache<Integer, Bitmap> thumbCache = new LruCache<>(24);

    private MediaMetadataRetriever retriever;
    private volatile boolean localMode = false;
    private String currentLocalPath = null;

    // UI flutuante (adicionada no root FrameLayout do PlayerActivity)
    private FrameLayout hostRoot;
    private LinearLayout card;
    private FrameLayout thumbBox;
    private ImageView ivThumb;
    private TextView tvTime;
    private TextView tvDelta;
    private TextView tvSub;

    private long lastDecodeMs = 0L;

    public ScrubPreviewHelper(Context ctx) {
        this.ctx = ctx;
    }

    public boolean isLocalMode() {
        return localMode;
    }

    public void attachTo(FrameLayout root) {
        this.hostRoot = root;

        card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#EE0A0E17"));
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), Color.parseColor("#66D9A441"));
        card.setBackground(bg);
        card.setPadding(dp(8), dp(8), dp(8), dp(7));
        card.setElevation(dp(10));
        card.setVisibility(View.GONE);
        card.setAlpha(0f);

        // Quadro de miniatura (visível apenas no modo offline/local)
        thumbBox = new FrameLayout(ctx);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setColor(Color.parseColor("#05070C"));
        tbg.setCornerRadius(dp(6));
        thumbBox.setBackground(tbg);
        thumbBox.setClipToOutline(true);

        ivThumb = new ImageView(ctx);
        ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbBox.addView(ivThumb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(dp(168), dp(94));
        tblp.bottomMargin = dp(6);
        card.addView(thumbBox, tblp);

        // Linha principal: Tempo exato + Delta (+/-)
        LinearLayout timeRow = new LinearLayout(ctx);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER);

        tvTime = new TextView(ctx);
        tvTime.setText("00:00");
        tvTime.setTextColor(Color.WHITE);
        tvTime.setTextSize(14f);
        tvTime.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        timeRow.addView(tvTime);

        tvDelta = new TextView(ctx);
        tvDelta.setText("");
        tvDelta.setTextColor(Color.parseColor("#D9A441"));
        tvDelta.setTextSize(11.5f);
        tvDelta.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvDelta.setPadding(dp(7), 0, 0, 0);
        timeRow.addView(tvDelta);

        card.addView(timeRow);

        // Sub-linha discreta (tempo restante / prévia na tela)
        tvSub = new TextView(ctx);
        tvSub.setText("");
        tvSub.setTextColor(Color.parseColor("#8D97AB"));
        tvSub.setTextSize(10f);
        tvSub.setPadding(0, dp(2), 0, 0);
        card.addView(tvSub);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lp.bottomMargin = dp(78);
        root.addView(card, lp);
    }

    public void setMediaSource(final String playableUrl) {
        reqGen.incrementAndGet();
        final String path = extractLocalPath(playableUrl);
        final boolean isLocal = (path != null);
        this.localMode = isLocal;

        if (card != null) {
            main.post(() -> {
                thumbBox.setVisibility(isLocal ? View.VISIBLE : View.GONE);
                ivThumb.setImageBitmap(null);
            });
        }

        worker.execute(() -> {
            releaseRetrieverInternal();
            thumbCache.evictAll();
            currentLocalPath = null;
            if (!isLocal) return; // Streaming online: ZERO segunda conexão!
            try {
                MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                mmr.setDataSource(path);
                retriever = mmr;
                currentLocalPath = path;
            } catch (Exception ignored) {
                releaseRetrieverInternal();
                localMode = false;
                main.post(() -> {
                    if (thumbBox != null) thumbBox.setVisibility(View.GONE);
                });
            }
        });
    }

    public void onScrubStart(SeekBar sb, long startMs, long durMs) {
        if (card == null) return;
        thumbBox.setVisibility(localMode ? View.VISIBLE : View.GONE);
        card.animate().cancel();
        card.setVisibility(View.VISIBLE);
        card.animate().alpha(1f).setDuration(120).start();
        onScrubMove(sb, startMs, startMs, durMs);
    }

    public void onScrubMove(SeekBar sb, long targetMs, long startMs, long durMs) {
        if (card == null || sb == null) return;
        tvTime.setText(fmtTime(targetMs));

        long diffSec = (targetMs - startMs) / 1000L;
        if (diffSec == 0) {
            tvDelta.setVisibility(View.GONE);
        } else {
            tvDelta.setVisibility(View.VISIBLE);
            String sign = diffSec > 0 ? "+" : "-";
            tvDelta.setText(sign + fmtTime(Math.abs(diffSec) * 1000L));
            tvDelta.setTextColor(diffSec > 0 ? Color.parseColor("#D9A441") : Color.parseColor("#9AA4B8"));
        }

        if (durMs > 0 && targetMs <= durMs) {
            long rem = Math.max(0L, durMs - targetMs);
            tvSub.setText("Faltam " + fmtTime(rem));
            tvSub.setVisibility(View.VISIBLE);
        } else {
            tvSub.setVisibility(View.GONE);
        }

        positionAboveThumb(sb);

        if (localMode) {
            requestLocalThumb(targetMs);
        }
    }

    public void setOnlineHint(String hint) {
        if (tvSub == null || localMode) return;
        if (hint != null && !hint.isEmpty()) {
            tvSub.setText(hint);
            tvSub.setVisibility(View.VISIBLE);
        }
    }

    public void onScrubEnd() {
        reqGen.incrementAndGet();
        if (card == null) return;
        card.animate().cancel();
        card.animate().alpha(0f).setDuration(150).withEndAction(() -> {
            if (card != null) card.setVisibility(View.GONE);
        }).start();
    }

    private void positionAboveThumb(SeekBar sb) {
        if (card == null || hostRoot == null || sb == null) return;
        int max = sb.getMax();
        float frac = max > 0 ? (sb.getProgress() / (float) max) : 0f;

        int[] sbLoc = new int[2];
        int[] rootLoc = new int[2];
        sb.getLocationInWindow(sbLoc);
        hostRoot.getLocationInWindow(rootLoc);

        int usableW = Math.max(1, sb.getWidth() - sb.getPaddingLeft() - sb.getPaddingRight());
        float thumbCenterX = (sbLoc[0] - rootLoc[0]) + sb.getPaddingLeft() + (frac * usableW);

        int cardW = card.getWidth();
        if (cardW <= 0) {
            card.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            cardW = card.getMeasuredWidth();
        }
        int rootW = hostRoot.getWidth();
        int margin = dp(16);
        float x = thumbCenterX - (cardW / 2f);
        if (x < margin) x = margin;
        if (rootW > 0 && x + cardW > rootW - margin) x = rootW - cardW - margin;
        card.setTranslationX(x);
    }

    private void requestLocalThumb(final long targetMs) {
        final int bucket = (int) Math.max(0L, (targetMs / 1000L) / 2L);
        Bitmap cached = thumbCache.get(bucket);
        if (cached != null && !cached.isRecycled()) {
            ivThumb.setImageBitmap(cached);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastDecodeMs < 95L) return;
        lastDecodeMs = now;

        final int gen = reqGen.incrementAndGet();
        final long timeUs = Math.max(0L, targetMs) * 1000L;
        final int tw = dp(168);
        final int th = dp(94);

        worker.execute(() -> {
            if (gen != reqGen.get()) return;
            MediaMetadataRetriever mmr = retriever;
            if (mmr == null) return;
            try {
                Bitmap bmp;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    bmp = mmr.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, tw, th);
                } else {
                    Bitmap raw = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (raw != null) {
                        bmp = Bitmap.createScaledBitmap(raw, tw, th, true);
                        if (bmp != raw) raw.recycle();
                    } else {
                        bmp = null;
                    }
                }
                if (bmp != null) {
                    thumbCache.put(bucket, bmp);
                    if (gen == reqGen.get()) {
                        main.post(() -> {
                            if (ivThumb != null && !bmp.isRecycled()) {
                                ivThumb.setImageBitmap(bmp);
                            }
                        });
                    }
                }
            } catch (Exception ignored) {}
        });
    }

    public void release() {
        reqGen.incrementAndGet();
        worker.execute(() -> {
            releaseRetrieverInternal();
            thumbCache.evictAll();
        });
        worker.shutdown();
    }

    private void releaseRetrieverInternal() {
        if (retriever != null) {
            try { retriever.release(); } catch (Exception ignored) {}
            retriever = null;
        }
    }

    private static String extractLocalPath(String url) {
        if (url == null || url.isEmpty()) return null;
        try {
            if (url.startsWith("file://")) {
                String p = Uri.parse(url).getPath();
                if (p != null && new File(p).exists()) return p;
            } else if (url.startsWith("/")) {
                if (new File(url).exists()) return url;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String fmtTime(long ms) {
        long s = Math.max(0L, ms / 1000L);
        long h = s / 3600L;
        long m = (s % 3600L) / 60L;
        long sec = s % 60L;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, sec);
        return String.format(Locale.US, "%02d:%02d", m, sec);
    }

    private int dp(int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
