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
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Vinheta cinematografica minimalista do simbolo oficial S (v2):
 * - Fundo preto solido #05070C (ZERO aura/gradiente pixelizado)
 * - 0..950ms: respiro em tela preta limpa (elimina corte com o icone do Android)
 * - 950..2950ms (2.0s): construcao suave e continua do S oficial com brilho metalico sutil
 * - 2950..3650ms: pausa elegante com o S nitido antes da transicao suave para a Home
 */
public class SurubimIntroView extends View {

    private static final float BLACK_HOLD_MS = 950f;
    private static final float BUILD_DUR_MS = 1950f;
    private static final float SHEEN_START_MS = 2350f;
    private static final float SHEEN_DUR_MS = 900f;

    private final float dp;
    private final Bitmap logoBmp;
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint beamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF logoRect = new RectF();

    private long startNs = 0L;
    private boolean running = false;

    public SurubimIntroView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        logoBmp = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.logo_mark, opts);
        sheenPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void startIntro() {
        startNs = System.nanoTime();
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

    private float easeInOutCubic(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
    }

    private float easeOutCubic(float t) {
        float inv = 1f - Math.max(0f, Math.min(1f, t));
        return 1f - inv * inv * inv;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        // Fundo 100% preto obsidiana solido — sem aura, sem pixelizacao
        canvas.drawColor(Color.parseColor("#05070C"));

        long nowNs = System.nanoTime();
        if (startNs == 0L) startNs = nowNs;
        float elapsedMs = (nowNs - startNs) / 1_000_000f;

        // 0..950ms: tela preta limpa para iniciar sem corte nem salto
        if (elapsedMs < BLACK_HOLD_MS) {
            if (running) postInvalidateOnAnimation();
            return;
        }

        float animMs = elapsedMs - BLACK_HOLD_MS;
        float buildT = easeInOutCubic(animMs / BUILD_DUR_MS);
        float alphaIn = Math.min(1f, animMs / 320f);
        float scale = 0.93f + 0.07f * easeOutCubic(animMs / (BUILD_DUR_MS + 350f));

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float sz = Math.min(132f * dp, w * 0.33f) * scale;
        logoRect.set(cx - sz * 0.5f, cy - sz * 0.5f, cx + sz * 0.5f, cy + sz * 0.5f);

        if (logoBmp != null && !logoBmp.isRecycled()) {
            bmpPaint.setAlpha((int) (255 * alphaIn));
            int save = canvas.saveLayer(logoRect.left - 10f * dp, logoRect.top - 10f * dp,
                    logoRect.right + 10f * dp, logoRect.bottom + 10f * dp, null);

            if (buildT < 0.999f) {
                float tilt = sz * 0.20f;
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

                // Fio de luz fino acompanhando a construcao (fade suave nas pontas)
                float beamAlpha = (float) Math.sin(buildT * Math.PI);
                if (beamAlpha > 0.04f) {
                    beamPaint.setShader(new LinearGradient(
                            logoRect.left, revealY, logoRect.right, revealY + tilt,
                            new int[]{ Color.TRANSPARENT, Color.argb((int) (175 * beamAlpha), 245, 218, 150), Color.TRANSPARENT },
                            new float[]{ 0f, 0.5f, 1f },
                            Shader.TileMode.CLAMP
                    ));
                    beamPaint.setStrokeWidth(2.0f * dp);
                    canvas.drawLine(logoRect.left + 8f * dp, revealY, logoRect.right - 8f * dp, revealY + tilt, beamPaint);
                }
            } else {
                canvas.drawBitmap(logoBmp, null, logoRect, bmpPaint);
            }

            // Brilho metalico especular cruzando estritamente os pixels do S
            if (elapsedMs >= SHEEN_START_MS && elapsedMs <= SHEEN_START_MS + SHEEN_DUR_MS) {
                float st = easeInOutCubic((elapsedMs - SHEEN_START_MS) / SHEEN_DUR_MS);
                float sx0 = logoRect.left - sz * 0.7f + (sz * 2.4f) * st;
                sheenPaint.setShader(new LinearGradient(
                        sx0 - sz * 0.34f, logoRect.top,
                        sx0 + sz * 0.34f, logoRect.bottom,
                        new int[]{ Color.TRANSPARENT, Color.argb(120, 255, 246, 218), Color.TRANSPARENT },
                        new float[]{ 0f, 0.5f, 1f },
                        Shader.TileMode.CLAMP
                ));
                canvas.drawRect(logoRect, sheenPaint);
            }

            canvas.restoreToCount(save);
        }

        if (running && elapsedMs < 4800f) {
            postInvalidateOnAnimation();
        }
    }
}
