package app.surubim.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.Random;

/**
 * Vinheta cinematografica de abertura do simbolo oficial S (estilo estudio):
 * - 0..820ms: construcao progressiva diagonal do logo oficial S com feixe dourado e micro-particulas
 * - 820..1420ms: reflexo metalico especular (SRC_ATOP) cruzando apenas os pixels do S
 * - 1420..1850ms: pausa dramatica elegante antes de revelar o catalogo ja montado ao fundo
 */
public class SurubimIntroView extends View {

    private static final float BUILD_MS = 820f;
    private static final float SHEEN_START = 780f;
    private static final float SHEEN_DUR = 640f;
    private static final int MAX_SPARKS = 26;

    private final float dp;
    private final Bitmap logoBmp;
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF logoRect = new RectF();

    private final float[] sx = new float[MAX_SPARKS];
    private final float[] sy = new float[MAX_SPARKS];
    private final float[] svx = new float[MAX_SPARKS];
    private final float[] svy = new float[MAX_SPARKS];
    private final float[] sr = new float[MAX_SPARKS];
    private final float[] sLife = new float[MAX_SPARKS];
    private final float[] sMax = new float[MAX_SPARKS];
    private final Random rng = new Random();

    private long startNs = 0L;
    private long lastNs = 0L;
    private boolean running = false;
    private float sparkAccum = 0f;

    public SurubimIntroView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        logoBmp = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.logo_mark);
        sheenPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void startIntro() {
        startNs = System.nanoTime();
        lastNs = startNs;
        running = true;
        postInvalidateOnAnimation();
    }

    public void stopIntro() {
        running = false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startIntro();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopIntro();
        super.onDetachedFromWindow();
    }

    private float easeOutCubic(float t) {
        float inv = 1f - Math.max(0f, Math.min(1f, t));
        return 1f - inv * inv * inv;
    }

    private float easeInOutQuad(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t < 0.5f ? 2f * t * t : 1f - (float) Math.pow(-2f * t + 2f, 2) / 2f;
    }

    private void spawnSpark(float x, float y) {
        for (int i = 0; i < MAX_SPARKS; i++) {
            if (sLife[i] >= sMax[i]) {
                sx[i] = x + (rng.nextFloat() - 0.5f) * 26f * dp;
                sy[i] = y + (rng.nextFloat() - 0.5f) * 8f * dp;
                svx[i] = (rng.nextFloat() - 0.5f) * 26f * dp;
                svy[i] = -(14f + rng.nextFloat() * 34f) * dp;
                sr[i] = (1.1f + rng.nextFloat() * 1.5f) * dp;
                sLife[i] = 0f;
                sMax[i] = 0.42f + rng.nextFloat() * 0.38f;
                return;
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        canvas.drawColor(Color.parseColor("#05070C"));

        long nowNs = System.nanoTime();
        if (startNs == 0L) startNs = nowNs;
        float dt = Math.min(0.04f, Math.max(0.001f, (nowNs - lastNs) / 1_000_000_000f));
        lastNs = nowNs;
        float elapsedMs = (nowNs - startNs) / 1_000_000f;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float baseSize = Math.min(136f * dp, w * 0.34f);

        float buildT = easeOutCubic(elapsedMs / BUILD_MS);
        float scale = 0.90f + 0.10f * easeOutCubic(elapsedMs / 1050f);
        float sz = baseSize * scale;
        logoRect.set(cx - sz * 0.5f, cy - sz * 0.5f, cx + sz * 0.5f, cy + sz * 0.5f);

        // Halo anamorfico dourado ultra discreto atras do S
        float glowAlpha = Math.min(1f, elapsedMs / 900f) * (0.88f + 0.12f * (float) Math.sin(elapsedMs / 420.0));
        glowPaint.setShader(new RadialGradient(
                cx, cy, sz * 1.15f,
                Color.argb((int) (46 * glowAlpha), 217, 164, 65),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(cx, cy, sz * 1.15f, glowPaint);

        if (logoBmp != null && !logoBmp.isRecycled()) {
            // Camada isolada para revelar o S e aplicar o brilho especular estritamente sobre os pixels do S
            int save = canvas.saveLayer(logoRect.left - 8f * dp, logoRect.top - 8f * dp,
                    logoRect.right + 8f * dp, logoRect.bottom + 8f * dp, null);

            if (buildT < 0.999f) {
                float tilt = sz * 0.22f;
                float revealY = logoRect.bottom - (logoRect.height() + tilt) * buildT;
                clipPath.reset();
                clipPath.moveTo(logoRect.left - 8f * dp, logoRect.bottom + 8f * dp);
                clipPath.lineTo(logoRect.right + 8f * dp, logoRect.bottom + 8f * dp);
                clipPath.lineTo(logoRect.right + 8f * dp, revealY + tilt);
                clipPath.lineTo(logoRect.left - 8f * dp, revealY);
                clipPath.close();
                canvas.save();
                canvas.clipPath(clipPath);
                canvas.drawBitmap(logoBmp, null, logoRect, bmpPaint);
                canvas.restore();

                // Feixe luminoso dourado percorrendo a borda de construcao
                float beamY = revealY + tilt * 0.5f;
                beamPaint.setShader(new LinearGradient(
                        logoRect.left, beamY - 8f * dp,
                        logoRect.right, beamY + 8f * dp,
                        new int[]{ Color.TRANSPARENT, Color.argb(210, 245, 214, 138), Color.TRANSPARENT },
                        new float[]{ 0f, 0.5f, 1f },
                        Shader.TileMode.CLAMP
                ));
                beamPaint.setStrokeWidth(2.6f * dp);
                canvas.drawLine(logoRect.left + 8f * dp, revealY, logoRect.right - 8f * dp, revealY + tilt, beamPaint);

                sparkAccum += dt;
                if (sparkAccum >= 0.032f) {
                    sparkAccum = 0f;
                    spawnSpark(cx, beamY);
                }
            } else {
                canvas.drawBitmap(logoBmp, null, logoRect, bmpPaint);
            }

            // Reflexo metalico diagonal "Studio Sheen" cruzando o S ja formado
            if (elapsedMs >= SHEEN_START && elapsedMs <= SHEEN_START + SHEEN_DUR) {
                float st = easeInOutQuad((elapsedMs - SHEEN_START) / SHEEN_DUR);
                float sx0 = logoRect.left - sz * 0.65f + (sz * 2.3f) * st;
                sheenPaint.setShader(new LinearGradient(
                        sx0 - sz * 0.35f, logoRect.top,
                        sx0 + sz * 0.35f, logoRect.bottom,
                        new int[]{ Color.TRANSPARENT, Color.argb(145, 255, 245, 210), Color.TRANSPARENT },
                        new float[]{ 0f, 0.5f, 1f },
                        Shader.TileMode.CLAMP
                ));
                canvas.drawRect(logoRect, sheenPaint);
            }

            canvas.restoreToCount(save);
        }

        // Micro-particulas douradas sutis
        for (int i = 0; i < MAX_SPARKS; i++) {
            if (sMax[i] <= 0f || sLife[i] >= sMax[i]) continue;
            sLife[i] += dt;
            if (sLife[i] >= sMax[i]) continue;
            sx[i] += svx[i] * dt;
            sy[i] += svy[i] * dt;
            float a = 1f - (sLife[i] / sMax[i]);
            sparkPaint.setColor(Color.argb((int) (210 * a), 238, 198, 110));
            canvas.drawCircle(sx[i], sy[i], sr[i] * a, sparkPaint);
        }

        if (running && elapsedMs < 3600f) {
            postInvalidateOnAnimation();
        }
    }
}
