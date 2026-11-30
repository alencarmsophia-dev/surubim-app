package app.surubim.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.Shader;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.view.View;

/**
 * Vinheta 100% vetorial nativa da logo S (v5 — clique do Play + plim nativo):
 * - ZERO vídeo por cima: renderização matemática vetorial em alta definição em qualquer DPI.
 * - Logomarca 100% intacta (mesmas 5 peças vetoriais oficiais).
 * - 0..700ms: tela preta nativa #05070C limpa.
 * - 700..2550ms: as 4 curvas externas do S se formam ponta a ponta (sem o triângulo central).
 * - 2620..2900ms: o triângulo Play central entra com clique elástico suave + brilho sutil + som "plim" via SoundPool.
 * - 2820..3470ms: brilho metálico dourado percorre o interior vetorial do S completo.
 */
public class SurubimIntroView extends View {

    private static final float BLACK_HOLD_MS = 700f;
    private static final float S_DRAW_DUR_MS = 1850f;
    private static final float PLAY_CLICK_MS = 2620f;
    private static final float PLAY_POP_DUR_MS = 280f;
    private static final float SHEEN_START_MS = 2820f;
    private static final float SHEEN_DUR_MS = 650f;

    // Contornos vetoriais exatos das 5 peças da logo oficial Surubim S (coordenadas normalizadas 0..1)
    private static final float[][] PIECE_POLYS = {
        // Peça 1 (arco superior — 44 pontos)
        { 0.4824f, 0.0541f, 0.5898f, 0.0557f, 0.7246f, 0.0733f, 0.8320f, 0.0951f, 0.8524f, 0.1035f, 0.8580f, 0.1152f, 0.8496f, 0.1317f, 0.8379f, 0.1412f, 0.7871f, 0.1627f, 0.7246f, 0.1767f, 0.6543f, 0.1830f, 0.6094f, 0.2272f, 0.5781f, 0.2447f, 0.5371f, 0.2584f, 0.5098f, 0.2627f, 0.5000f, 0.2627f, 0.4975f, 0.2598f, 0.5195f, 0.2432f, 0.5430f, 0.2196f, 0.5533f, 0.2031f, 0.5586f, 0.1832f, 0.5156f, 0.1807f, 0.4688f, 0.1865f, 0.4277f, 0.1967f, 0.3965f, 0.2103f, 0.3662f, 0.2324f, 0.3490f, 0.2559f, 0.3412f, 0.2734f, 0.3350f, 0.3066f, 0.3350f, 0.3242f, 0.3412f, 0.3555f, 0.3497f, 0.3770f, 0.3477f, 0.3790f, 0.3273f, 0.3672f, 0.2949f, 0.3348f, 0.2728f, 0.2891f, 0.2666f, 0.2598f, 0.2666f, 0.2344f, 0.2806f, 0.1777f, 0.3057f, 0.1367f, 0.3359f, 0.1065f, 0.3574f, 0.0912f, 0.4160f, 0.0658f, 0.4824f, 0.0541f },
        // Peça 2 (crescente esquerda — 27 pontos)
        { 0.2695f, 0.1147f, 0.2731f, 0.1152f, 0.2721f, 0.1191f, 0.2416f, 0.1699f, 0.2318f, 0.2012f, 0.2275f, 0.2305f, 0.2276f, 0.2617f, 0.2315f, 0.2871f, 0.2455f, 0.3281f, 0.2695f, 0.3661f, 0.3019f, 0.3965f, 0.3522f, 0.4277f, 0.3525f, 0.5918f, 0.3496f, 0.5947f, 0.2988f, 0.5709f, 0.2559f, 0.5436f, 0.2080f, 0.5000f, 0.1791f, 0.4609f, 0.1596f, 0.4238f, 0.1436f, 0.3691f, 0.1416f, 0.3027f, 0.1498f, 0.2637f, 0.1596f, 0.2363f, 0.1771f, 0.2031f, 0.2041f, 0.1680f, 0.2375f, 0.1367f, 0.2695f, 0.1147f },
        // Peça 3 (triângulo Play central — 8 pontos)
        { 0.4082f, 0.3472f, 0.4121f, 0.3471f, 0.5703f, 0.4408f, 0.6611f, 0.4980f, 0.6582f, 0.5026f, 0.4102f, 0.6510f, 0.4072f, 0.6465f, 0.4082f, 0.3472f },
        // Peça 4 (crescente direita — 31 pontos)
        { 0.6152f, 0.4000f, 0.6230f, 0.3998f, 0.6523f, 0.4096f, 0.7051f, 0.4349f, 0.7489f, 0.4648f, 0.7793f, 0.4912f, 0.7988f, 0.5128f, 0.8287f, 0.5566f, 0.8522f, 0.6172f, 0.8584f, 0.6562f, 0.8564f, 0.7031f, 0.8502f, 0.7324f, 0.8346f, 0.7734f, 0.8017f, 0.8242f, 0.7645f, 0.8613f, 0.7266f, 0.8893f, 0.7221f, 0.8867f, 0.7467f, 0.8496f, 0.7623f, 0.8105f, 0.7685f, 0.7734f, 0.7662f, 0.7168f, 0.7525f, 0.6738f, 0.7246f, 0.6300f, 0.6922f, 0.5996f, 0.6523f, 0.5768f, 0.6498f, 0.5723f, 0.7539f, 0.5084f, 0.7623f, 0.5000f, 0.6875f, 0.4467f, 0.6211f, 0.4069f, 0.6152f, 0.4000f },
        // Peça 5 (cauda inferior — 50 pontos)
        { 0.6055f, 0.6010f, 0.6172f, 0.6029f, 0.6484f, 0.6166f, 0.6747f, 0.6348f, 0.6963f, 0.6562f, 0.7213f, 0.6973f, 0.7295f, 0.7285f, 0.7295f, 0.7793f, 0.7174f, 0.8223f, 0.6914f, 0.8641f, 0.6543f, 0.8991f, 0.6133f, 0.9225f, 0.5840f, 0.9342f, 0.5332f, 0.9443f, 0.4824f, 0.9443f, 0.4395f, 0.9381f, 0.3789f, 0.9186f, 0.3086f, 0.8842f, 0.2871f, 0.8780f, 0.2539f, 0.8803f, 0.1895f, 0.9069f, 0.1442f, 0.9141f, 0.1725f, 0.8633f, 0.1822f, 0.8340f, 0.1865f, 0.8086f, 0.1865f, 0.7598f, 0.1822f, 0.7402f, 0.1725f, 0.7109f, 0.1465f, 0.6637f, 0.1660f, 0.6693f, 0.2168f, 0.6983f, 0.2578f, 0.7414f, 0.2871f, 0.7918f, 0.3047f, 0.8053f, 0.3574f, 0.8154f, 0.4062f, 0.8193f, 0.4961f, 0.8154f, 0.5469f, 0.8053f, 0.5918f, 0.7897f, 0.6289f, 0.7641f, 0.6471f, 0.7422f, 0.6572f, 0.7188f, 0.6568f, 0.7129f, 0.6504f, 0.7084f, 0.6055f, 0.7041f, 0.5508f, 0.6940f, 0.5117f, 0.6842f, 0.4877f, 0.6738f, 0.5098f, 0.6576f, 0.6055f, 0.6010f }
    };

    // Curvas guias para as 4 peças externas do S (índice 2 = triângulo Play entra no clique final)
    private static final float[][] PIECE_SPINES = {
        { 0.00f, 0.46f, 0.25f, 0.88f, 0.11f, 0.64f, 0.08f, 0.28f, 0.08f, 0.35f, 0.39f },
        { 0.18f, 0.60f, 0.23f, 0.28f, 0.11f, 0.14f, 0.25f, 0.16f, 0.48f, 0.37f, 0.59f },
        { 0.00f, 0.00f, 0.00f, 0.40f, 0.50f, 0.48f, 0.50f, 0.58f, 0.50f, 0.69f, 0.50f },
        { 0.42f, 0.84f, 0.23f, 0.61f, 0.40f, 0.85f, 0.52f, 0.86f, 0.74f, 0.72f, 0.90f },
        { 0.54f, 1.00f, 0.32f, 0.54f, 0.64f, 0.78f, 0.72f, 0.58f, 0.95f, 0.10f, 0.83f }
    };

    private static final int[] OUTER_INDICES = { 0, 1, 3, 4 };

    private final float dp;
    private final Paint goldFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint goldStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint triFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
    private float triCx = 0f;
    private float triCy = 0f;

    private SoundPool soundPool;
    private int plimSoundId = 0;
    private boolean plimLoaded = false;
    private boolean plimPlayed = false;

    private long startNs = 0L;
    private boolean running = false;

    public SurubimIntroView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;

        goldFillPaint.setStyle(Paint.Style.FILL);
        goldStrokePaint.setStyle(Paint.Style.STROKE);
        goldStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        goldStrokePaint.setStrokeJoin(Paint.Join.ROUND);
        triFillPaint.setStyle(Paint.Style.FILL);
        flashPaint.setStyle(Paint.Style.FILL);
        sheenPaint.setStyle(Paint.Style.FILL);

        for (int i = 0; i < 5; i++) {
            piecePaths[i] = new Path();
            spinePaths[i] = new Path();
            spineMeasures[i] = new PathMeasure();
        }

        initPlimSound(ctx);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    private void initPlimSound(Context ctx) {
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            soundPool = new SoundPool.Builder()
                    .setMaxStreams(1)
                    .setAudioAttributes(attrs)
                    .build();
            soundPool.setOnLoadCompleteListener((sp, sampleId, status) -> {
                if (status == 0 && sampleId == plimSoundId) {
                    plimLoaded = true;
                }
            });
            plimSoundId = soundPool.load(ctx, R.raw.intro_plim, 1);
        } catch (Exception ignored) {
            soundPool = null;
        }
    }

    private void playPlimOnce() {
        if (plimPlayed) return;
        plimPlayed = true;
        if (soundPool == null || !plimLoaded || plimSoundId == 0) return;
        try {
            AudioManager am = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() == AudioManager.RINGER_MODE_SILENT) return;
            soundPool.play(plimSoundId, 0.80f, 0.80f, 1, 0, 1.0f);
        } catch (Exception ignored) {}
    }

    private void releaseSound() {
        if (soundPool != null) {
            try { soundPool.release(); } catch (Exception ignored) {}
            soundPool = null;
            plimSoundId = 0;
            plimLoaded = false;
        }
    }

    private void ensureGeometry(int w, int h) {
        if (w == cachedW && h == cachedH) return;
        cachedW = w;
        cachedH = h;

        logoSize = Math.min(144f * dp, w * 0.36f);
        logoLeft = (w - logoSize) * 0.5f;
        logoTop = (h - logoSize) * 0.5f;
        triCx = logoLeft + 0.495f * logoSize;
        triCy = logoTop + 0.499f * logoSize;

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
        triFillPaint.setShader(goldGrad);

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
        plimPlayed = false;
        running = true;
        postInvalidateOnAnimation();
    }

    public void stopIntro() {
        running = false;
        releaseSound();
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

    private float popClickScale(float t) {
        t = clamp01(t);
        if (t < 0.48f) {
            float u = easeOutCubic(t / 0.48f);
            return 0.15f + 0.98f * u;
        } else if (t < 0.78f) {
            float u = easeInOutCubic((t - 0.48f) / 0.30f);
            return 1.13f - 0.17f * u;
        } else {
            float u = easeOutCubic((t - 0.78f) / 0.22f);
            return 0.96f + 0.04f * u;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        ensureGeometry(w, h);
        canvas.drawColor(Color.parseColor("#05070C"));

        long nowNs = System.nanoTime();
        if (startNs == 0L) startNs = nowNs;
        float elapsedMs = (nowNs - startNs) / 1_000_000f;

        if (elapsedMs < BLACK_HOLD_MS) {
            if (running) postInvalidateOnAnimation();
            return;
        }

        float animMs = elapsedMs - BLACK_HOLD_MS;
        float globalT = clamp01(animMs / S_DRAW_DUR_MS);
        float settleScale = 0.94f + 0.06f * easeOutCubic(animMs / (S_DRAW_DUR_MS + 250f));

        float cx = w * 0.5f;
        float cy = h * 0.5f;

        canvas.save();
        canvas.scale(settleScale, settleScale, cx, cy);

        // 1. As 4 curvas externas do S se formam ponta a ponta (sem o triângulo central)
        for (int idx : OUTER_INDICES) {
            float tStart = PIECE_SPINES[idx][0];
            float tEnd = PIECE_SPINES[idx][1];
            if (globalT <= tStart) continue;

            float localT = easeInOutCubic((globalT - tStart) / (tEnd - tStart));
            if (localT >= 0.995f) {
                canvas.drawPath(piecePaths[idx], goldFillPaint);
            } else if (spineLens[idx] > 1f) {
                canvas.save();
                canvas.clipPath(piecePaths[idx]);
                partialPath.reset();
                spineMeasures[idx].getSegment(0f, spineLens[idx] * localT, partialPath, true);
                goldStrokePaint.setStrokeWidth(PIECE_SPINES[idx][2] * logoSize);
                canvas.drawPath(partialPath, goldStrokePaint);
                canvas.restore();
            }
        }

        // 2. Triângulo Play central entra no final com clique elástico suave + efeito sonoro "plim"
        if (elapsedMs >= PLAY_CLICK_MS) {
            playPlimOnce();
            float pt = clamp01((elapsedMs - PLAY_CLICK_MS) / PLAY_POP_DUR_MS);
            float sc = popClickScale(pt);
            int alpha = Math.round(255f * clamp01(pt / 0.25f));

            canvas.save();
            canvas.scale(sc, sc, triCx, triCy);
            triFillPaint.setAlpha(alpha);
            canvas.drawPath(piecePaths[2], triFillPaint);

            float flashT = clamp01((elapsedMs - PLAY_CLICK_MS) / 180f);
            if (flashT < 1f) {
                int flashA = Math.round((1f - flashT) * 122f);
                flashPaint.setColor(Color.argb(flashA, 255, 248, 224));
                canvas.drawPath(piecePaths[2], flashPaint);
            }
            canvas.restore();
        }

        // 3. Brilho metálico especular correndo apenas dentro do S vetorial completo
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

        if (running && elapsedMs < 4600f) {
            postInvalidateOnAnimation();
        }
    }
}
