package app.surubim.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Vinheta limpa em alta definicao da logo oficial S:
 * - Zero cortina, zero mascaras brancas, zero aura, zero elementos inventados por cima
 * - 0..750ms: tela preta solida #05070C (continuacao nativa imediata ao toque no icone)
 * - 750..2150ms (1.4s): entrada suave e fluida apenas da propria logo S em alta qualidade
 * - 2150..2800ms: pausa nitida com a logo parada
 * - 2800..3080ms: pulso final discreto ("cliquezinho") antes de abrir o catalogo
 */
public class SurubimIntroView extends View {

    private static final float BLACK_HOLD_MS = 750f;
    private static final float ENTER_DUR_MS = 1400f;
    private static final float CLICK_START_MS = 2800f;
    private static final float CLICK_DUR_MS = 260f;

    private final float dp;
    private final Bitmap logoBmp;
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final RectF logoRect = new RectF();

    private long startNs = 0L;
    private boolean running = false;

    public SurubimIntroView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        opts.inScaled = false;
        logoBmp = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.logo_mark, opts);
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

    private float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private float easeOutCubic(float t) {
        float inv = 1f - clamp01(t);
        return 1f - inv * inv * inv;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        // Fundo preto obsidiana puro #05070C
        canvas.drawColor(Color.parseColor("#05070C"));

        long nowNs = System.nanoTime();
        if (startNs == 0L) startNs = nowNs;
        float elapsedMs = (nowNs - startNs) / 1_000_000f;

        // 0..750ms: tela preta limpa nativa
        if (elapsedMs < BLACK_HOLD_MS) {
            if (running) postInvalidateOnAnimation();
            return;
        }

        if (logoBmp != null && !logoBmp.isRecycled()) {
            float animMs = elapsedMs - BLACK_HOLD_MS;
            float enterT = easeOutCubic(animMs / ENTER_DUR_MS);
            float alpha = easeOutCubic(animMs / (ENTER_DUR_MS * 0.72f));
            float scale = 0.84f + 0.16f * enterT;

            // Pulso final bem simples e limpo ("cliquezinho") antes de abrir o catalogo
            if (elapsedMs >= CLICK_START_MS && elapsedMs <= CLICK_START_MS + CLICK_DUR_MS) {
                float ct = clamp01((elapsedMs - CLICK_START_MS) / CLICK_DUR_MS);
                scale += 0.045f * (float) Math.sin(ct * Math.PI);
            }

            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float sz = Math.min(132f * dp, w * 0.34f) * scale;
            logoRect.set(cx - sz * 0.5f, cy - sz * 0.5f, cx + sz * 0.5f, cy + sz * 0.5f);

            bmpPaint.setAlpha((int) (255 * clamp01(alpha)));
            canvas.drawBitmap(logoBmp, null, logoRect, bmpPaint);
        }

        if (running && elapsedMs < 4000f) {
            postInvalidateOnAnimation();
        }
    }
}
