package app.surubim.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.Shader;
import android.view.View;

/**
 * Vinheta vetorial oficial da logo S (v4):
 * - 100% vetorial em alta definicao matematica (ZERO pixelizacao, ZERO borda branca, ZERO aura, ZERO cortina)
 * - 0..700ms: tela preta nativa #05070C limpa
 * - 700..2850ms (~2.15s): o proprio S oficial se forma ponta a ponta seguindo as curvas reais
 *   das 5 pecas da logo (arco superior -> crescente esquerda -> play central -> crescente direita -> cauda inferior)
 * - 2550..3200ms: brilho metalico dourado sutil restrito ao interior vetorial do S
 * - 3200..3550ms: pausa nitida antes da transicao suave para o catalogo
 */
public class SurubimIntroView extends View {

    private static final float BLACK_HOLD_MS = 700f;
    private static final float DRAW_DUR_MS = 2150f;
    private static final float SHEEN_START_MS = 2550f;
    private static final float SHEEN_DUR_MS = 650f;

    // Contornos vetoriais exatos das 5 pecas da logo oficial Surubim S (coordenadas normalizadas 0..1)
    private static final float[][] PIECE_POLYS = {
        // Peca 1 (44 pontos)
        { 0.4824f, 0.0541f, 0.5898f, 0.0557f, 0.7246f, 0.0733f, 0.8320f, 0.0951f, 0.8524f, 0.1035f, 0.8580f, 0.1152f, 0.8496f, 0.1317f, 0.8379f, 0.1412f, 0.7871f, 0.1627f, 0.7246f, 0.1767f, 0.6543f, 0.1830f, 0.6094f, 0.2272f, 0.5781f, 0.2447f, 0.5371f, 0.2584f, 0.5098f, 0.2627f, 0.5000f, 0.2627f, 0.4975f, 0.2598f, 0.5195f, 0.2432f, 0.5430f, 0.2196f, 0.5533f, 0.2031f, 0.5586f, 0.1832f, 0.5156f, 0.1807f, 0.4688f, 0.1865f, 0.4277f, 0.1967f, 0.3965f, 0.2103f, 0.3662f, 0.2324f, 0.3490f, 0.2559f, 0.3412f, 0.2734f, 0.3350f, 0.3066f, 0.3350f, 0.3242f, 0.3412f, 0.3555f, 0.3497f, 0.3770f, 0.3477f, 0.3790f, 0.3273f, 0.3672f, 0.2949f, 0.3348f, 0.2728f, 0.2891f, 0.2666f, 0.2598f, 0.2666f, 0.2344f, 0.2806f, 0.1777f, 0.3057f, 0.1367f, 0.3359f, 0.1065f, 0.3574f, 0.0912f, 0.4160f, 0.0658f, 0.4824f, 0.0541f },
        // Peca 2 (27 pontos)
        { 0.2695f, 0.1147f, 0.2731f, 0.1152f, 0.2721f, 0.1191f, 0.2416f, 0.1699f, 0.2318f, 0.2012f, 0.2275f, 0.2305f, 0.2276f, 0.2617f, 0.2315f, 0.2871f, 0.2455f, 0.3281f, 0.2695f, 0.3661f, 0.3019f, 0.3965f, 0.3522f, 0.4277f, 0.3525f, 0.5918f, 0.3496f, 0.5947f, 0.2988f, 0.5709f, 0.2559f, 0.5436f, 0.2080f, 0.5000f, 0.1791f, 0.4609f, 0.1596f, 0.4238f, 0.1436f, 0.3691f, 0.1416f, 0.3027f, 0.1498f, 0.2637f, 0.1596f, 0.2363f, 0.1771f, 0.2031f, 0.2041f, 0.1680f, 0.2375f, 0.1367f, 0.2695f, 0.1147f },
        // Peca 3 (8 pontos)
        { 0.4082f, 0.3472f, 0.4121f, 0.3471f, 0.5703f, 0.4408f, 0.6611f, 0.4980f, 0.6582f, 0.5026f, 0.4102f, 0.6510f, 0.4072f, 0.6465f, 0.4082f, 0.3472f },
        // Peca 4 (31 pontos)
        { 0.6152f, 0.4000f, 0.6230f, 0.3998f, 0.6523f, 0.4096f, 0.7051f, 0.4349f, 0.7489f, 0.4648f, 0.7793f, 0.4912f, 0.7988f, 0.5128f, 0.8287f, 0.5566f, 0.8522f, 0.6172f, 0.8584f, 0.6562f, 0.8564f, 0.7031f, 0.8502f, 0.7324f, 0.8346f, 0.7734f, 0.8017f, 0.8242f, 0.7645f, 0.8613f, 0.7266f, 0.8893f, 0.7221f, 0.8867f, 0.7467f, 0.8496f, 0.7623f, 0.8105f, 0.7685f, 0.7734f, 0.7662f, 0.7168f, 0.7525f, 0.6738f, 0.7246f, 0.6300f, 0.6922f, 0.5996f, 0.6523f, 0.5768f, 0.6498f, 0.5723f, 0.7539f, 0.5084f, 0.7623f, 0.5000f, 0.6875f, 0.4467f, 0.6211f, 0.4069f, 0.6152f, 0.4000f },
        // Peca 5 (50 pontos)
        { 0.6055f, 0.6010f, 0.6172f, 0.6029f, 0.6484f, 0.6166f, 0.6747f, 0.6348f, 0.6963f, 0.6562f, 0.7213f, 0.6973f, 0.7295f, 0.7285f, 0.7295f, 0.7793f, 0.7174f, 0.8223f, 0.6914f, 0.8641f, 0.6543f, 0.8991f, 0.6133f, 0.9225f, 0.5840f, 0.9342f, 0.5332f, 0.9443f, 0.4824f, 0.9443f, 0.4395f, 0.9381f, 0.3789f, 0.9186f, 0.3086f, 0.8842f, 0.2871f, 0.8780f, 0.2539f, 0.8803f, 0.1895f, 0.9069f, 0.1442f, 0.9141f, 0.1725f, 0.8633f, 0.1822f, 0.8340f, 0.1865f, 0.8086f, 0.1865f, 0.7598f, 0.1822f, 0.7402f, 0.1725f, 0.7109f, 0.1465f, 0.6637f, 0.1660f, 0.6693f, 0.2168f, 0.6983f, 0.2578f, 0.7414f, 0.2871f, 0.7918f, 0.3047f, 0.8053f, 0.3574f, 0.8154f, 0.4062f, 0.8193f, 0.4961f, 0.8154f, 0.5469f, 0.8053f, 0.5918f, 0.7897f, 0.6289f, 0.7641f, 0.6471f, 0.7422f, 0.6572f, 0.7188f, 0.6568f, 0.7129f, 0.6504f, 0.7084f, 0.6055f, 0.7041f, 0.5508f, 0.6940f, 0.5117f, 0.6842f, 0.4877f, 0.6738f, 0.5098f, 0.6576f, 0.6055f, 0.6010f }
    };

    // Curvas guias (Bezier cubicas) por onde cada peca se forma ponta a ponta:
    // { tStart, tEnd, strokeWidthNorm, x0, y0, cx1, cy1, cx2, cy2, x3, y3 }
    private static final float[][] PIECE_SPINES = {
        { 0.00f, 0.44f, 0.25f, 0.88f, 0.11f, 0.64f, 0.08f, 0.28f, 0.08f, 0.35f, 0.39f },
        { 0.16f, 0.56f, 0.23f, 0.28f, 0.11f, 0.14f, 0.25f, 0.16f, 0.48f, 0.37f, 0.59f },
        { 0.38f, 0.64f, 0.34f, 0.40f, 0.50f, 0.48f, 0.50f, 0.58f, 0.50f, 0.69f, 0.50f },
        { 0.48f, 0.84f, 0.23f, 0.61f, 0.40f, 0.85f, 0.52f, 0.86f, 0.74f, 0.72f, 0.90f },
        { 0.56f, 1.00f, 0.32f, 0.54f, 0.64f, 0.78f, 0.72f, 0.58f, 0.95f, 0.10f, 0.83f }
    };

    private final float dp;
    private final Paint goldFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint goldStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path[] piecePaths = new Path[5];
    private final Path[] spinePaths = new Path[5];
    private final PathMeasure[] spineMeasures = new PathMeasure[5];
    private final float[] spineLens = new float[5];
    private final Path fullSPath = new Path();
    private final Path partialPath = new Path();

    private int cachedW = -1;
    private int cachedH = -1;
    private float logoLeft = 0f;
    private float logoTop = 0f;
    private float logoSize = 0f;

    private long startNs = 0L;
    private boolean running = false;

    public SurubimIntroView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;

        goldFillPaint.setStyle(Paint.Style.FILL);
        goldStrokePaint.setStyle(Paint.Style.STROKE);
        goldStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        goldStrokePaint.setStrokeJoin(Paint.Join.ROUND);
        sheenPaint.setStyle(Paint.Style.FILL);

        for (int i = 0; i < 5; i++) {
            piecePaths[i] = new Path();
            spinePaths[i] = new Path();
            spineMeasures[i] = new PathMeasure();
        }

        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    private void ensureGeometry(int w, int h) {
        if (w == cachedW && h == cachedH) return;
        cachedW = w;
        cachedH = h;

        logoSize = Math.min(144f * dp, w * 0.36f);
        logoLeft = (w - logoSize) * 0.5f;
        logoTop = (h - logoSize) * 0.5f;

        LinearGradient goldGrad = new LinearGradient(
                logoLeft, logoTop + logoSize,
                logoLeft + logoSize, logoTop,
                new int[] {
                        Color.rgb(185, 130, 41),
                        Color.rgb(232, 190, 102),
                        Color.rgb(247, 224, 154),
                        Color.rgb(204, 152, 62)
                },
                new float[] { 0.0f, 0.38f, 0.68f, 1.0f },
                Shader.TileMode.CLAMP
        );
        goldFillPaint.setShader(goldGrad);
        goldStrokePaint.setShader(goldGrad);

        fullSPath.reset();
        for (int i = 0; i < 5; i++) {
            Path p = piecePaths[i];
            p.reset();
            float[] coords = PIECE_POLYS[i];
            if (coords.length >= 4) {
                p.moveTo(logoLeft + coords[0] * logoSize, logoTop + coords[1] * logoSize);
                for (int k = 2; k < coords.length; k += 2) {
                    p.lineTo(logoLeft + coords[k] * logoSize, logoTop + coords[k + 1] * logoSize);
                }
                p.close();
            }
            fullSPath.addPath(p);

            float[] sp = PIECE_SPINES[i];
            Path s = spinePaths[i];
            s.reset();
            s.moveTo(logoLeft + sp[3] * logoSize, logoTop + sp[4] * logoSize);
            s.cubicTo(
                    logoLeft + sp[5] * logoSize, logoTop + sp[6] * logoSize,
                    logoLeft + sp[7] * logoSize, logoTop + sp[8] * logoSize,
                    logoLeft + sp[9] * logoSize, logoTop + sp[10] * logoSize
            );
            spineMeasures[i].setPath(s, false);
            spineLens[i] = spineMeasures[i].getLength();
        }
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

        ensureGeometry(w, h);

        // Fundo preto obsidiana solido #05070C — zero aura, zero pixelizacao
        canvas.drawColor(Color.parseColor("#05070C"));

        long nowNs = System.nanoTime();
        if (startNs == 0L) startNs = nowNs;
        float elapsedMs = (nowNs - startNs) / 1_000_000f;

        // 0..700ms: tela preta limpa nativa
        if (elapsedMs < BLACK_HOLD_MS) {
            if (running) postInvalidateOnAnimation();
            return;
        }

        float animMs = elapsedMs - BLACK_HOLD_MS;
        float globalT = clamp01(animMs / DRAW_DUR_MS);
        float settleScale = 0.94f + 0.06f * easeOutCubic(animMs / (DRAW_DUR_MS + 250f));

        float cx = w * 0.5f;
        float cy = h * 0.5f;

        canvas.save();
        canvas.scale(settleScale, settleScale, cx, cy);

        if (globalT >= 0.999f) {
            // Logo S 100% vetorial completa
            canvas.drawPath(fullSPath, goldFillPaint);
        } else {
            // Cada peca se forma ponta a ponta estritamente dentro de seu proprio contorno vetorial
            for (int i = 0; i < 5; i++) {
                float tStart = PIECE_SPINES[i][0];
                float tEnd = PIECE_SPINES[i][1];
                if (globalT <= tStart) continue;

                float localT = easeInOutCubic((globalT - tStart) / (tEnd - tStart));
                if (localT >= 0.995f) {
                    canvas.drawPath(piecePaths[i], goldFillPaint);
                } else if (spineLens[i] > 1f) {
                    canvas.save();
                    canvas.clipPath(piecePaths[i]);
                    partialPath.reset();
                    spineMeasures[i].getSegment(0f, spineLens[i] * localT, partialPath, true);
                    goldStrokePaint.setStrokeWidth(PIECE_SPINES[i][2] * logoSize);
                    canvas.drawPath(partialPath, goldStrokePaint);
                    canvas.restore();
                }
            }
        }

        // Brilho metalico especular discreto correndo apenas por dentro do S vetorial
        if (elapsedMs >= SHEEN_START_MS && elapsedMs <= SHEEN_START_MS + SHEEN_DUR_MS) {
            float st = easeInOutCubic((elapsedMs - SHEEN_START_MS) / SHEEN_DUR_MS);
            float sx0 = logoLeft - logoSize * 0.65f + (logoSize * 2.3f) * st;
            sheenPaint.setShader(new LinearGradient(
                    sx0 - logoSize * 0.30f, logoTop,
                    sx0 + logoSize * 0.30f, logoTop + logoSize,
                    new int[] { Color.TRANSPARENT, Color.argb(105, 255, 248, 224), Color.TRANSPARENT },
                    new float[] { 0f, 0.5f, 1f },
                    Shader.TileMode.CLAMP
            ));
            canvas.save();
            canvas.clipPath(fullSPath);
            canvas.drawRect(logoLeft, logoTop, logoLeft + logoSize, logoTop + logoSize, sheenPaint);
            canvas.restore();
        }

        canvas.restore();

        if (running && elapsedMs < 4400f) {
            postInvalidateOnAnimation();
        }
    }
}
