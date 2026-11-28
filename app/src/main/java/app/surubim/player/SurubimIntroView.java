package app.surubim.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Vinheta organica da logo S desenhando-se pelas proprias curvas (v3):
 * - Fundo preto obsidiana solido #05070C (ZERO aura, ZERO cortina reta)
 * - 0..850ms: respiro em tela preta limpa (entrada suave sem salto)
 * - 850..2900ms (~2.05s): traco caligrafico dourado percorre as curvas reais do S
 *   (arco superior -> cintura diagonal -> arco inferior), engrossando suavemente
 *   e esculpindo a logo oficial S por dentro da propria curva
 * - 2500..3250ms: brilho metalico sutil apenas nos pixels dourados do S
 * - 2900..3650ms: pausa nitida antes da transicao suave para a Home
 */
public class SurubimIntroView extends View {

    private static final float BLACK_HOLD_MS = 850f;
    private static final float CURVE_DUR_MS = 2050f;
    private static final float SHEEN_START_MS = 2500f;
    private static final float SHEEN_DUR_MS = 750f;

    private final float dp;
    private final Bitmap logoBmp;

    // Caixa real dos pixels nao-transparentes dentro de logo_mark (0..1)
    private float contentL = 0f;
    private float contentT = 0f;
    private float contentR = 1f;
    private float contentB = 1f;

    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint srcInPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint ribbonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path sCurvePath = new Path();
    private final Path partialBodyPath = new Path();
    private final Path partialLeadPath = new Path();
    private final PathMeasure pathMeasure = new PathMeasure();
    private final RectF logoRect = new RectF();
    private final float[] tipPos = new float[2];
    private final float[] tipTan = new float[2];

    private float cachedLeft = -1f;
    private float cachedTop = -1f;
    private float cachedSize = -1f;
    private float curveLength = 0f;

    private long startNs = 0L;
    private boolean running = false;

    public SurubimIntroView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        logoBmp = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.logo_mark, opts);
        detectLogoBounds();

        maskPaint.setStyle(Paint.Style.STROKE);
        maskPaint.setStrokeCap(Paint.Cap.ROUND);
        maskPaint.setStrokeJoin(Paint.Join.ROUND);
        maskPaint.setColor(Color.WHITE);

        srcInPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));

        ribbonPaint.setStyle(Paint.Style.STROKE);
        ribbonPaint.setStrokeCap(Paint.Cap.ROUND);
        ribbonPaint.setStrokeJoin(Paint.Join.ROUND);

        tipPaint.setStyle(Paint.Style.FILL);

        sheenPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    private void detectLogoBounds() {
        if (logoBmp == null || logoBmp.isRecycled()) return;
        int bw = logoBmp.getWidth();
        int bh = logoBmp.getHeight();
        if (bw <= 0 || bh <= 0) return;
        int step = Math.max(1, Math.min(bw, bh) / 96);
        int minX = bw, minY = bh, maxX = -1, maxY = -1;
        for (int y = 0; y < bh; y += step) {
            for (int x = 0; x < bw; x += step) {
                if (((logoBmp.getPixel(x, y) >>> 24) & 0xFF) > 36) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX > minX && maxY > minY) {
            contentL = (float) minX / bw;
            contentT = (float) minY / bh;
            contentR = (float) (maxX + 1) / bw;
            contentB = (float) (maxY + 1) / bh;
        }
    }

    private void ensureCurvePath(float left, float top, float sz) {
        if (Math.abs(left - cachedLeft) < 0.25f
                && Math.abs(top - cachedTop) < 0.25f
                && Math.abs(sz - cachedSize) < 0.25f) {
            return;
        }
        cachedLeft = left;
        cachedTop = top;
        cachedSize = sz;

        float bx = left + contentL * sz;
        float by = top + contentT * sz;
        float bw = Math.max(1f, (contentR - contentL) * sz);
        float bh = Math.max(1f, (contentB - contentT) * sz);

        // Curva continua do S oficial: arco superior -> cintura -> arco inferior
        sCurvePath.reset();
        sCurvePath.moveTo(bx + bw * 0.90f, by + bh * 0.08f);
        sCurvePath.cubicTo(
                bx + bw * 0.60f, by - bh * 0.02f,
                bx + bw * 0.14f, by + bh * 0.04f,
                bx + bw * 0.12f, by + bh * 0.30f
        );
        sCurvePath.cubicTo(
                bx + bw * 0.10f, by + bh * 0.54f,
                bx + bw * 0.88f, by + bh * 0.44f,
                bx + bw * 0.86f, by + bh * 0.68f
        );
        sCurvePath.cubicTo(
                bx + bw * 0.84f, by + bh * 0.94f,
                bx + bw * 0.42f, by + bh * 0.99f,
                bx + bw * 0.08f, by + bh * 0.88f
        );

        pathMeasure.setPath(sCurvePath, false);
        curveLength = pathMeasure.getLength();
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

    private float easeInOutCubic(float t) {
        t = clamp01(t);
        return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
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

        // Fundo 100% preto obsidiana solido — zero aura, zero pixelizacao
        canvas.drawColor(Color.parseColor("#05070C"));

        long nowNs = System.nanoTime();
        if (startNs == 0L) startNs = nowNs;
        float elapsedMs = (nowNs - startNs) / 1_000_000f;

        // 0..850ms: tela preta limpa para iniciar sem corte nem salto
        if (elapsedMs < BLACK_HOLD_MS) {
            if (running) postInvalidateOnAnimation();
            return;
        }

        float animMs = elapsedMs - BLACK_HOLD_MS;
        float rawT = clamp01(animMs / CURVE_DUR_MS);
        float curveT = easeInOutCubic(rawT);
        float settleT = easeOutCubic(animMs / (CURVE_DUR_MS + 300f));

        // Abertura organica: leve rotacao suave e escala assentando
        float scale = 0.91f + 0.09f * settleT;
        float rotDeg = -5.0f * (1f - settleT);

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float baseSz = Math.min(132f * dp, w * 0.34f);
        logoRect.set(cx - baseSz * 0.5f, cy - baseSz * 0.5f, cx + baseSz * 0.5f, cy + baseSz * 0.5f);
        ensureCurvePath(logoRect.left, logoRect.top, baseSz);

        if (logoBmp != null && !logoBmp.isRecycled()) {
            canvas.save();
            canvas.rotate(rotDeg, cx, cy);
            canvas.scale(scale, scale, cx, cy);

            float pad = baseSz * 0.35f;
            int save = canvas.saveLayer(logoRect.left - pad, logoRect.top - pad,
                    logoRect.right + pad, logoRect.bottom + pad, null);

            if (curveT < 0.998f && curveLength > 1f) {
                float drawDist = curveLength * curveT;

                // 1) Mascara organica acompanhando as curvas reais do S
                //    Comeca fina e vai ganhando corpo enquanto a curva se transforma na logo
                partialBodyPath.reset();
                pathMeasure.getSegment(0f, drawDist, partialBodyPath, true);
                float bodySpan = Math.max(contentR - contentL, contentB - contentT) * baseSz;
                float strokeW = bodySpan * (0.14f + 0.34f * easeOutCubic(rawT));
                maskPaint.setStrokeWidth(strokeW);
                maskPaint.setAlpha((int) (255 * Math.min(1f, animMs / 180f)));
                canvas.drawPath(partialBodyPath, maskPaint);

                // 2) Esculpe os pixels oficiais da logo S estritamente dentro da curva tracada
                srcInPaint.setAlpha(255);
                canvas.drawBitmap(logoBmp, null, logoRect, srcInPaint);

                // 3) Ponta dourada fluida na frente da curva (some suavemente ao concluir)
                float leadFade = curveT < 0.82f ? 1f : (1f - (curveT - 0.82f) / 0.18f);
                leadFade = clamp01(leadFade) * Math.min(1f, animMs / 140f);
                if (leadFade > 0.02f) {
                    float leadStart = Math.max(0f, drawDist - curveLength * 0.15f);
                    partialLeadPath.reset();
                    pathMeasure.getSegment(leadStart, drawDist, partialLeadPath, true);

                    ribbonPaint.setStrokeWidth(Math.max(2.6f * dp, bodySpan * 0.055f) * (1f - 0.35f * curveT));
                    ribbonPaint.setShader(new LinearGradient(
                            logoRect.left, logoRect.top, logoRect.right, logoRect.bottom,
                            new int[]{
                                    Color.argb((int) (190 * leadFade), 217, 164, 65),
                                    Color.argb((int) (240 * leadFade), 255, 232, 168)
                            },
                            null, Shader.TileMode.CLAMP));
                    canvas.drawPath(partialLeadPath, ribbonPaint);

                    if (pathMeasure.getPosTan(drawDist, tipPos, tipTan)) {
                        tipPaint.setColor(Color.argb((int) (235 * leadFade), 255, 240, 194));
                        canvas.drawCircle(tipPos[0], tipPos[1], Math.max(2.4f * dp, bodySpan * 0.032f), tipPaint);
                    }
                }
            } else {
                // Logo S 100% completa e nitida
                bmpPaint.setAlpha(255);
                canvas.drawBitmap(logoBmp, null, logoRect, bmpPaint);
            }

            // 4) Brilho metalico sutil cruzando apenas os pixels dourados do S
            if (elapsedMs >= SHEEN_START_MS && elapsedMs <= SHEEN_START_MS + SHEEN_DUR_MS) {
                float st = easeInOutCubic((elapsedMs - SHEEN_START_MS) / SHEEN_DUR_MS);
                float sx0 = logoRect.left - baseSz * 0.7f + (baseSz * 2.4f) * st;
                sheenPaint.setShader(new LinearGradient(
                        sx0 - baseSz * 0.32f, logoRect.top,
                        sx0 + baseSz * 0.32f, logoRect.bottom,
                        new int[]{ Color.TRANSPARENT, Color.argb(115, 255, 246, 218), Color.TRANSPARENT },
                        new float[]{ 0f, 0.5f, 1f },
                        Shader.TileMode.CLAMP
                ));
                canvas.drawRect(logoRect, sheenPaint);
            }

            canvas.restoreToCount(save);
            canvas.restore();
        }

        if (running && elapsedMs < 4600f) {
            postInvalidateOnAnimation();
        }
    }
}
