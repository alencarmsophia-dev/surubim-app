package app.surubim.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * Mini-game leve em Canvas nativo ("Pulso Dourado") para a tela de preparacao.
 * Zero alocacoes pesadas por frame, pausa automaticamente ao sair da tela.
 */
public class SetupMiniGameView extends View {

    public interface ScoreListener {
        void onScoreChanged(int score, int best, int combo);
    }

    private static final int MAX_ORBS = 5;
    private static final int MAX_PARTICLES = 48;
    private static final int MAX_POPUPS = 8;
    private static final int BG_STARS = 18;

    private static class Orb {
        boolean active;
        float x, y, vx, vy, r;
        float age, maxAge;
        boolean rare;
    }

    private static class Particle {
        boolean active;
        float x, y, vx, vy, r, life, maxLife;
        int color;
    }

    private static class Popup {
        boolean active;
        float x, y, age;
        String text;
        int color;
    }

    private final Orb[] orbs = new Orb[MAX_ORBS];
    private final Particle[] parts = new Particle[MAX_PARTICLES];
    private final Popup[] popups = new Popup[MAX_POPUPS];
    private final float[] bgX = new float[BG_STARS];
    private final float[] bgY = new float[BG_STARS];
    private final float[] bgA = new float[BG_STARS];

    private final Random rng = new Random();
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint starPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flarePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint partPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint popPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();

    private final float dp;
    private final SharedPreferences prefs;
    private ScoreListener listener;

    private boolean running = false;
    private long lastNs = 0L;
    private float spawnAccum = 0f;
    private int score = 0;
    private int best = 0;
    private int combo = 0;
    private long lastHitMs = 0L;
    private boolean hasInteracted = false;

    public SetupMiniGameView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        prefs = ctx.getSharedPreferences("surubim_minigame", Context.MODE_PRIVATE);
        best = prefs.getInt("best_score", 0);

        for (int i = 0; i < MAX_ORBS; i++) orbs[i] = new Orb();
        for (int i = 0; i < MAX_PARTICLES; i++) parts[i] = new Particle();
        for (int i = 0; i < MAX_POPUPS; i++) popups[i] = new Popup();
        for (int i = 0; i < BG_STARS; i++) {
            bgX[i] = rng.nextFloat();
            bgY[i] = rng.nextFloat();
            bgA[i] = 0.25f + rng.nextFloat() * 0.55f;
        }

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp);
        borderPaint.setColor(Color.parseColor("#38D9A441"));

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(1.4f * dp);

        flarePaint.setStyle(Paint.Style.STROKE);
        flarePaint.setStrokeWidth(1.5f * dp);
        flarePaint.setStrokeCap(Paint.Cap.ROUND);

        popPaint.setTextSize(13f * dp);
        popPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        popPaint.setTextAlign(Paint.Align.CENTER);

        hintPaint.setTextSize(11.5f * dp);
        hintPaint.setColor(Color.parseColor("#7A869E"));
        hintPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setScoreListener(ScoreListener l) {
        this.listener = l;
        if (listener != null) listener.onScoreChanged(score, best, combo);
    }

    public int getBestScore() {
        return best;
    }

    public void startGame() {
        if (running) return;
        running = true;
        lastNs = System.nanoTime();
        postInvalidateOnAnimation();
    }

    public void stopGame() {
        running = false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startGame();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopGame();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        bounds.set(dp, dp, w - dp, h - dp);
        bgPaint.setShader(new LinearGradient(
                0, 0, 0, h,
                Color.parseColor("#0D1322"),
                Color.parseColor("#070B14"),
                Shader.TileMode.CLAMP
        ));
        if (w > 0 && h > 0) {
            spawnOrb(w, h);
            spawnOrb(w, h);
        }
    }

    private void spawnOrb(int w, int h) {
        for (int i = 0; i < MAX_ORBS; i++) {
            Orb o = orbs[i];
            if (!o.active) {
                boolean rare = rng.nextFloat() < 0.24f;
                float r = (rare ? 17f : 21f) * dp;
                float margin = r + 14f * dp;
                float uw = Math.max(1f, w - margin * 2f);
                float uh = Math.max(1f, h - margin * 2f);
                o.active = true;
                o.rare = rare;
                o.r = r;
                o.x = margin + rng.nextFloat() * uw;
                o.y = margin + rng.nextFloat() * uh;
                float ang = rng.nextFloat() * (float) (Math.PI * 2.0);
                float spd = (rare ? 28f : 18f) * dp;
                o.vx = (float) Math.cos(ang) * spd;
                o.vy = (float) Math.sin(ang) * spd;
                o.age = 0f;
                o.maxAge = rare ? 3.2f : 4.4f;
                return;
            }
        }
    }

    private void emitBurst(float x, float y, boolean rare) {
        int count = rare ? 16 : 12;
        int emitted = 0;
        for (int i = 0; i < MAX_PARTICLES && emitted < count; i++) {
            Particle p = parts[i];
            if (!p.active) {
                float ang = (float) ((Math.PI * 2.0 * emitted) / count + rng.nextFloat() * 0.45f);
                float spd = (48f + rng.nextFloat() * 78f) * dp;
                p.active = true;
                p.x = x;
                p.y = y;
                p.vx = (float) Math.cos(ang) * spd;
                p.vy = (float) Math.sin(ang) * spd;
                p.r = (1.8f + rng.nextFloat() * 2.2f) * dp;
                p.life = 0f;
                p.maxLife = 0.42f + rng.nextFloat() * 0.28f;
                p.color = rare ? (emitted % 2 == 0 ? 0xFFFFF3CC : 0xFFE8BC66)
                               : (emitted % 2 == 0 ? 0xFFD9A441 : 0xFFF2D086);
                emitted++;
            }
        }
    }

    private void emitPopup(float x, float y, String text, int color) {
        for (int i = 0; i < MAX_POPUPS; i++) {
            Popup p = popups[i];
            if (!p.active) {
                p.active = true;
                p.x = x;
                p.y = y;
                p.age = 0f;
                p.text = text;
                p.color = color;
                return;
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            float tx = event.getX();
            float ty = event.getY();
            int bestIdx = -1;
            float bestDistSq = Float.MAX_VALUE;
            for (int i = 0; i < MAX_ORBS; i++) {
                Orb o = orbs[i];
                if (!o.active) continue;
                float hitR = o.r + 18f * dp;
                float dx = tx - o.x;
                float dy = ty - o.y;
                float d2 = dx * dx + dy * dy;
                if (d2 <= hitR * hitR && d2 < bestDistSq) {
                    bestDistSq = d2;
                    bestIdx = i;
                }
            }
            if (bestIdx >= 0) {
                hasInteracted = true;
                Orb o = orbs[bestIdx];
                o.active = false;
                long now = SystemClock.uptimeMillis();
                if (now - lastHitMs <= 1650L) combo = Math.min(5, combo + 1);
                else combo = 1;
                lastHitMs = now;

                int pts = (o.rare ? 25 : 10) * combo;
                score += pts;
                if (score > best) {
                    best = score;
                    prefs.edit().putInt("best_score", best).apply();
                }
                emitBurst(o.x, o.y, o.rare);
                String lbl = combo > 1 ? ("+" + pts + "  " + combo + "x") : ("+" + pts);
                emitPopup(o.x, o.y - 8f * dp, lbl, o.rare ? 0xFFFFF3CC : 0xFFE8BC66);
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (listener != null) listener.onScoreChanged(score, best, combo);
                if (getWidth() > 0 && getHeight() > 0) spawnOrb(getWidth(), getHeight());
                return true;
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long nowNs = System.nanoTime();
        float dt = lastNs == 0L ? 0.016f : (nowNs - lastNs) / 1_000_000_000f;
        lastNs = nowNs;
        if (dt > 0.05f) dt = 0.05f;

        // Fundo obsidiana arredondado com borda dourada sutil
        float rad = 16f * dp;
        canvas.drawRoundRect(bounds, rad, rad, bgPaint);
        canvas.drawRoundRect(bounds, rad, rad, borderPaint);

        // Estrelas sutis de fundo
        for (int i = 0; i < BG_STARS; i++) {
            int alpha = (int) (40 + 55 * Math.abs(Math.sin(nowNs / 1.4e9 + i * 1.7)) * bgA[i]);
            starPaint.setColor(Color.argb(alpha, 232, 188, 102));
            canvas.drawCircle(bgX[i] * w, bgY[i] * h, (1.1f + (i % 2) * 0.6f) * dp, starPaint);
        }

        // Spawn continuo
        spawnAccum += dt;
        int activeCount = 0;
        for (int i = 0; i < MAX_ORBS; i++) if (orbs[i].active) activeCount++;
        if (activeCount < 2 || (spawnAccum >= 1.15f && activeCount < 4)) {
            spawnOrb(w, h);
            spawnAccum = 0f;
        }

        // Atualiza e desenha orbes dourados
        for (int i = 0; i < MAX_ORBS; i++) {
            Orb o = orbs[i];
            if (!o.active) continue;
            o.age += dt;
            if (o.age >= o.maxAge) {
                o.active = false;
                continue;
            }
            o.x += o.vx * dt;
            o.y += o.vy * dt;
            float pad = o.r + 8f * dp;
            if (o.x < pad) { o.x = pad; o.vx = Math.abs(o.vx); }
            if (o.x > w - pad) { o.x = w - pad; o.vx = -Math.abs(o.vx); }
            if (o.y < pad) { o.y = pad; o.vy = Math.abs(o.vy); }
            if (o.y > h - pad) { o.y = h - pad; o.vy = -Math.abs(o.vy); }

            float lifeFrac = o.age / o.maxAge;
            float alphaF = lifeFrac < 0.14f ? (lifeFrac / 0.14f)
                         : (lifeFrac > 0.78f ? (1f - lifeFrac) / 0.22f : 1f);
            float pulse = 1f + 0.06f * (float) Math.sin(o.age * 5.2f);
            float cr = o.r * pulse;

            // Halo suave
            int haloAlpha = (int) (75 * alphaF);
            haloPaint.setShader(new RadialGradient(
                    o.x, o.y, cr * 1.9f,
                    o.rare ? Color.argb(haloAlpha, 255, 240, 190) : Color.argb(haloAlpha, 217, 164, 65),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(o.x, o.y, cr * 1.9f, haloPaint);

            // Anel externo decrescente (mostra tempo restante)
            float rem = 1f - lifeFrac;
            ringPaint.setColor(o.rare ? Color.argb((int) (180 * alphaF), 255, 243, 204)
                                      : Color.argb((int) (145 * alphaF), 232, 188, 102));
            canvas.drawCircle(o.x, o.y, cr * (0.85f + 0.45f * rem), ringPaint);

            // Nucleo luminoso
            orbPaint.setColor(o.rare ? Color.argb((int) (245 * alphaF), 255, 245, 212)
                                     : Color.argb((int) (235 * alphaF), 217, 164, 65));
            canvas.drawCircle(o.x, o.y, cr * 0.56f, orbPaint);

            // Brilho em estrela de 4 pontas no raro
            if (o.rare) {
                flarePaint.setColor(Color.argb((int) (230 * alphaF), 255, 255, 255));
                float fl = cr * 0.72f;
                canvas.drawLine(o.x - fl, o.y, o.x + fl, o.y, flarePaint);
                canvas.drawLine(o.x, o.y - fl, o.x, o.y + fl, flarePaint);
            }
        }

        // Particulas do estouro
        for (int i = 0; i < MAX_PARTICLES; i++) {
            Particle p = parts[i];
            if (!p.active) continue;
            p.life += dt;
            if (p.life >= p.maxLife) { p.active = false; continue; }
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            p.vx *= 0.94f;
            p.vy *= 0.94f;
            float a = 1f - (p.life / p.maxLife);
            partPaint.setColor((p.color & 0x00FFFFFF) | ((int) (255 * a) << 24));
            canvas.drawCircle(p.x, p.y, p.r * a, partPaint);
        }

        // Popups de pontuacao
        for (int i = 0; i < MAX_POPUPS; i++) {
            Popup p = popups[i];
            if (!p.active) continue;
            p.age += dt;
            if (p.age >= 0.78f) { p.active = false; continue; }
            p.y -= 28f * dp * dt;
            float a = 1f - (p.age / 0.78f);
            popPaint.setColor((p.color & 0x00FFFFFF) | ((int) (255 * a) << 24));
            canvas.drawText(p.text, p.x, p.y, popPaint);
        }

        if (!hasInteracted) {
            canvas.drawText("Toque nas luzes douradas enquanto preparamos tudo", w * 0.5f, h - 12f * dp, hintPaint);
        }

        if (running) postInvalidateOnAnimation();
    }
}
