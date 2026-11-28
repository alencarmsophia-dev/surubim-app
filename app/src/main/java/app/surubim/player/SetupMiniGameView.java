package app.surubim.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * Mini-game interativo "Impacto Dourado" (v2):
 * Quebra-blocos cinematografico em 60fps com fisica de angulo real,
 * rastro de cometa, 4 formacoes de fase, power-ups (+BOLA, LARGO, FOGO)
 * e zero alocacoes por frame para nunca pesar o download em segundo plano.
 */
public class SetupMiniGameView extends View {

    public interface ScoreListener {
        void onScoreChanged(int score, int best, int wave);
    }

    private static final int COLS = 7;
    private static final int ROWS = 4;
    private static final int MAX_BRICKS = COLS * ROWS;
    private static final int MAX_BALLS = 3;
    private static final int TRAIL_LEN = 7;
    private static final int MAX_CAPSULES = 4;
    private static final int MAX_PARTICLES = 64;
    private static final int MAX_POPUPS = 8;

    private static final int PWR_NONE = 0;
    private static final int PWR_MULTI = 1; // +BOLA
    private static final int PWR_WIDE = 2;  // LARGO
    private static final int PWR_FIRE = 3;  // FOGO

    private static class Brick {
        boolean alive;
        int hp, maxHp;
        int power;
        float x, y, w, h;
        float hitFlash;
    }

    private static class Ball {
        boolean active;
        float x, y, vx, vy, r;
        final float[] tx = new float[TRAIL_LEN];
        final float[] ty = new float[TRAIL_LEN];
        int trailCount;
    }

    private static class Capsule {
        boolean active;
        float x, y, vy;
        int type;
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

    private final Brick[] bricks = new Brick[MAX_BRICKS];
    private final Ball[] balls = new Ball[MAX_BALLS];
    private final Capsule[] capsules = new Capsule[MAX_CAPSULES];
    private final Particle[] parts = new Particle[MAX_PARTICLES];
    private final Popup[] popups = new Popup[MAX_POPUPS];

    private final Random rng = new Random();
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brickEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paddlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paddleGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ballPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint partPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint popPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final RectF tmpRect = new RectF();

    private final float dp;
    private final SharedPreferences prefs;
    private ScoreListener listener;

    private boolean running = false;
    private long lastNs = 0L;
    private int viewW = 0, viewH = 0;

    private float paddleX = 0f;
    private float targetPaddleX = 0f;
    private float basePaddleW = 0f;
    private float paddleH = 0f;
    private float paddleY = 0f;
    private float wideTimer = 0f;
    private float fireTimer = 0f;
    private float shakeAmt = 0f;
    private float resetFlash = 0f;

    private int score = 0;
    private int best = 0;
    private int wave = 1;
    private int combo = 0;
    private boolean launched = false;

    public SetupMiniGameView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        prefs = ctx.getSharedPreferences("surubim_minigame_v2", Context.MODE_PRIVATE);
        best = prefs.getInt("best_score", 0);

        for (int i = 0; i < MAX_BRICKS; i++) bricks[i] = new Brick();
        for (int i = 0; i < MAX_BALLS; i++) balls[i] = new Ball();
        for (int i = 0; i < MAX_CAPSULES; i++) capsules[i] = new Capsule();
        for (int i = 0; i < MAX_PARTICLES; i++) parts[i] = new Particle();
        for (int i = 0; i < MAX_POPUPS; i++) popups[i] = new Popup();

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp);
        borderPaint.setColor(Color.parseColor("#44D9A441"));

        brickEdgePaint.setStyle(Paint.Style.STROKE);
        brickEdgePaint.setStrokeWidth(dp);

        capTextPaint.setTextSize(8.5f * dp);
        capTextPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        capTextPaint.setTextAlign(Paint.Align.CENTER);
        capTextPaint.setColor(Color.parseColor("#0B0F18"));

        popPaint.setTextSize(12f * dp);
        popPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        popPaint.setTextAlign(Paint.Align.CENTER);

        hintPaint.setTextSize(11.5f * dp);
        hintPaint.setColor(Color.parseColor("#8E9BB2"));
        hintPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setScoreListener(ScoreListener l) {
        this.listener = l;
        notifyScore();
    }

    private void notifyScore() {
        if (listener != null) listener.onScoreChanged(score, best, wave);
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
        if (isShown()) startGame();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopGame();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        viewW = w;
        viewH = h;
        bounds.set(dp, dp, w - dp, h - dp);
        bgPaint.setShader(new LinearGradient(
                0, 0, 0, h,
                Color.parseColor("#0D1424"),
                Color.parseColor("#060A12"),
                Shader.TileMode.CLAMP
        ));
        basePaddleW = Math.max(76f * dp, w * 0.25f);
        paddleH = 9f * dp;
        paddleY = h - 22f * dp;
        paddleX = w * 0.5f;
        targetPaddleX = paddleX;
        if (w > 0 && h > 0) {
            setupWave(1);
            resetServe();
        }
    }

    private float currentPaddleW() {
        return wideTimer > 0f ? Math.min(viewW * 0.44f, basePaddleW * 1.45f) : basePaddleW;
    }

    private void setupWave(int waveNum) {
        wave = waveNum;
        for (Capsule c : capsules) c.active = false;
        float padX = 12f * dp;
        float topY = 16f * dp;
        float gap = 5f * dp;
        float bw = (viewW - padX * 2f - gap * (COLS - 1)) / COLS;
        float bh = Math.min(18f * dp, (viewH * 0.34f - gap * (ROWS - 1)) / ROWS);
        int pattern = (waveNum - 1) % 4;

        int idx = 0;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                Brick b = bricks[idx++];
                boolean place = true;
                if (pattern == 1) {
                    // Diamante
                    int dist = Math.abs(c - 3) + Math.abs(r - 1);
                    place = dist <= 3;
                } else if (pattern == 2) {
                    // Arco Real
                    place = !(r == ROWS - 1 && (c == 2 || c == 3 || c == 4));
                } else if (pattern == 3) {
                    // Colmeia
                    place = ((r + c) % 2 == 0) || r == 0;
                }
                b.alive = place;
                b.x = padX + c * (bw + gap);
                b.y = topY + r * (bh + gap);
                b.w = bw;
                b.h = bh;
                b.hitFlash = 0f;
                if (place) {
                    boolean armored = (r == 0 && (c == 1 || c == 3 || c == 5)) || (waveNum >= 2 && r == 1 && c == 3);
                    b.maxHp = armored ? 2 : 1;
                    b.hp = b.maxHp;
                    float pr = rng.nextFloat();
                    if (pr < 0.11f) b.power = PWR_MULTI;
                    else if (pr < 0.19f) b.power = PWR_WIDE;
                    else if (pr < 0.25f) b.power = PWR_FIRE;
                    else b.power = PWR_NONE;
                }
            }
        }
        notifyScore();
    }

    private void resetServe() {
        for (Ball b : balls) b.active = false;
        combo = 0;
        wideTimer = 0f;
        fireTimer = 0f;
        launched = false;
        Ball b = balls[0];
        b.active = true;
        b.r = 5.6f * dp;
        b.x = paddleX;
        b.y = paddleY - paddleH * 0.5f - b.r - 2f * dp;
        float spd = (188f + Math.min(85f, (wave - 1) * 18f)) * dp;
        float ang = (float) Math.toRadians(-68 + rng.nextInt(36));
        b.vx = (float) Math.cos(ang) * spd;
        b.vy = -Math.abs((float) Math.sin(ang) * spd);
        b.trailCount = 0;
    }

    private void spawnExtraBalls() {
        Ball src = null;
        for (Ball b : balls) { if (b.active) { src = b; break; } }
        if (src == null) return;
        float spd = (float) Math.hypot(src.vx, src.vy);
        if (spd < 120f * dp) spd = 205f * dp;
        int spawned = 0;
        for (Ball b : balls) {
            if (!b.active && spawned < 2) {
                b.active = true;
                b.r = src.r;
                b.x = src.x;
                b.y = src.y;
                float ang = (float) Math.toRadians(spawned == 0 ? -55 : -125);
                b.vx = (float) Math.cos(ang) * spd;
                b.vy = -Math.abs((float) Math.sin(ang) * spd);
                b.trailCount = 0;
                spawned++;
            }
        }
    }

    private void emitBurst(float x, float y, int color, int count) {
        int emitted = 0;
        for (int i = 0; i < MAX_PARTICLES && emitted < count; i++) {
            Particle p = parts[i];
            if (!p.active) {
                float ang = rng.nextFloat() * (float) (Math.PI * 2.0);
                float spd = (38f + rng.nextFloat() * 92f) * dp;
                p.active = true;
                p.x = x;
                p.y = y;
                p.vx = (float) Math.cos(ang) * spd;
                p.vy = (float) Math.sin(ang) * spd;
                p.r = (1.6f + rng.nextFloat() * 2.1f) * dp;
                p.life = 0f;
                p.maxLife = 0.34f + rng.nextFloat() * 0.24f;
                p.color = color;
                emitted++;
            }
        }
    }

    private void emitPopup(float x, float y, String text, int color) {
        for (int i = 0; i < MAX_POPUPS; i++) {
            Popup p = popups[i];
            if (!p.active) {
                p.active = true;
                p.x = Math.max(32f * dp, Math.min(viewW - 32f * dp, x));
                p.y = y;
                p.age = 0f;
                p.text = text;
                p.color = color;
                return;
            }
        }
    }

    private void dropCapsule(float x, float y, int type) {
        if (type == PWR_NONE) return;
        for (Capsule c : capsules) {
            if (!c.active) {
                c.active = true;
                c.x = x;
                c.y = y;
                c.vy = 86f * dp;
                c.type = type;
                return;
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int act = event.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            float half = currentPaddleW() * 0.5f;
            targetPaddleX = Math.max(half + 6f * dp, Math.min(viewW - half - 6f * dp, event.getX()));
            if (!launched) {
                launched = true;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            return true;
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (viewW <= 0 || viewH <= 0) return;

        long nowNs = System.nanoTime();
        float dt = lastNs == 0L ? 0.016f : (nowNs - lastNs) / 1_000_000_000f;
        lastNs = nowNs;
        if (dt > 0.035f) dt = 0.035f;

        if (wideTimer > 0f) wideTimer = Math.max(0f, wideTimer - dt);
        if (fireTimer > 0f) fireTimer = Math.max(0f, fireTimer - dt);
        if (shakeAmt > 0f) shakeAmt = Math.max(0f, shakeAmt - dt * 16f);
        if (resetFlash > 0f) resetFlash = Math.max(0f, resetFlash - dt * 2.5f);

        // Movimento fluido da barra (1-para-1 responsivo)
        float halfW = currentPaddleW() * 0.5f;
        float clampedTarget = Math.max(halfW + 6f * dp, Math.min(viewW - halfW - 6f * dp, targetPaddleX));
        paddleX += (clampedTarget - paddleX) * Math.min(1f, dt * 26f);

        canvas.save();
        if (shakeAmt > 0.05f) {
            canvas.translate((rng.nextFloat() - 0.5f) * shakeAmt * dp, (rng.nextFloat() - 0.5f) * shakeAmt * dp);
        }

        // Fundo obsidiana + borda dourada
        float rad = 16f * dp;
        canvas.drawRoundRect(bounds, rad, rad, bgPaint);
        canvas.drawRoundRect(bounds, rad, rad, borderPaint);

        // Atualiza e desenha blocos
        int aliveCount = 0;
        for (Brick b : bricks) {
            if (!b.alive) continue;
            aliveCount++;
            if (b.hitFlash > 0f) b.hitFlash = Math.max(0f, b.hitFlash - dt * 5f);
            tmpRect.set(b.x, b.y, b.x + b.w, b.y + b.h);
            int fill;
            int edge;
            if (b.hitFlash > 0.1f) {
                fill = Color.parseColor("#FFF2CC");
                edge = Color.WHITE;
            } else if (b.power == PWR_MULTI) {
                fill = Color.parseColor("#13382C");
                edge = Color.parseColor("#34D399");
            } else if (b.power == PWR_FIRE) {
                fill = Color.parseColor("#3C1C14");
                edge = Color.parseColor("#F59E0B");
            } else if (b.hp >= 2) {
                fill = Color.parseColor("#473514");
                edge = Color.parseColor("#E8BC66");
            } else {
                fill = Color.parseColor("#161F33");
                edge = Color.parseColor("#3A4966");
            }
            brickPaint.setColor(fill);
            brickEdgePaint.setColor(edge);
            canvas.drawRoundRect(tmpRect, 5f * dp, 5f * dp, brickPaint);
            canvas.drawRoundRect(tmpRect, 5f * dp, 5f * dp, brickEdgePaint);
        }

        // Atualiza bolas
        int activeBalls = 0;
        for (Ball ball : balls) {
            if (!ball.active) continue;
            activeBalls++;

            if (!launched) {
                ball.x = paddleX;
                ball.y = paddleY - paddleH * 0.5f - ball.r - 2f * dp;
            } else {
                // Guarda rastro de cometa
                int limit = Math.min(ball.trailCount, TRAIL_LEN - 1);
                for (int t = limit; t > 0; t--) {
                    ball.tx[t] = ball.tx[t - 1];
                    ball.ty[t] = ball.ty[t - 1];
                }
                ball.tx[0] = ball.x;
                ball.ty[0] = ball.y;
                if (ball.trailCount < TRAIL_LEN) ball.trailCount++;

                ball.x += ball.vx * dt;
                ball.y += ball.vy * dt;

                // Paredes
                if (ball.x - ball.r < 4f * dp) { ball.x = 4f * dp + ball.r; ball.vx = Math.abs(ball.vx); }
                if (ball.x + ball.r > viewW - 4f * dp) { ball.x = viewW - 4f * dp - ball.r; ball.vx = -Math.abs(ball.vx); }
                if (ball.y - ball.r < 4f * dp) { ball.y = 4f * dp + ball.r; ball.vy = Math.abs(ball.vy); }

                // Colisao com barra dourada
                float pTop = paddleY - paddleH * 0.5f;
                float pBot = paddleY + paddleH * 0.5f;
                if (ball.vy > 0f && ball.y + ball.r >= pTop && ball.y - ball.r <= pBot
                        && ball.x >= paddleX - halfW - ball.r && ball.x <= paddleX + halfW + ball.r) {
                    float rel = (ball.x - paddleX) / Math.max(1f, halfW);
                    rel = Math.max(-0.92f, Math.min(0.92f, rel));
                    float spd = Math.min(315f * dp, (float) Math.hypot(ball.vx, ball.vy) * 1.015f);
                    float ang = rel * (float) Math.toRadians(60);
                    ball.vx = (float) Math.sin(ang) * spd;
                    ball.vy = -(float) Math.cos(ang) * spd;
                    ball.y = pTop - ball.r - 0.5f;
                    combo = 0;
                    emitBurst(ball.x, pTop, 0xFFE8BC66, 5);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }

                // Colisao com blocos
                for (Brick b : bricks) {
                    if (!b.alive) continue;
                    float cx = Math.max(b.x, Math.min(ball.x, b.x + b.w));
                    float cy = Math.max(b.y, Math.min(ball.y, b.y + b.h));
                    float dx = ball.x - cx;
                    float dy = ball.y - cy;
                    if (dx * dx + dy * dy <= ball.r * ball.r) {
                        if (fireTimer <= 0f) {
                            if (Math.abs(dx) > Math.abs(dy)) ball.vx = -ball.vx;
                            else ball.vy = -ball.vy;
                            float minVy = 72f * dp;
                            if (Math.abs(ball.vy) < minVy) {
                                ball.vy = (ball.vy >= 0f ? 1f : -1f) * minVy;
                            }
                        }
                        b.hp = fireTimer > 0f ? 0 : (b.hp - 1);
                        b.hitFlash = 1f;
                        combo = Math.min(6, combo + 1);
                        if (b.hp <= 0) {
                            b.alive = false;
                            aliveCount--;
                            int pts = (b.maxHp >= 2 ? 25 : 10) * Math.max(1, combo);
                            score += pts;
                            if (score > best) {
                                best = score;
                                prefs.edit().putInt("best_score", best).apply();
                            }
                            int burstCol = b.power == PWR_MULTI ? 0xFF34D399
                                         : (b.maxHp >= 2 ? 0xFFE8BC66 : 0xFF93C5FD);
                            emitBurst(b.x + b.w * 0.5f, b.y + b.h * 0.5f, burstCol, 10);
                            if (combo >= 3) emitPopup(b.x + b.w * 0.5f, b.y, combo + "x +" + pts, 0xFFFFF2CC);
                            if (b.power != PWR_NONE) dropCapsule(b.x + b.w * 0.5f, b.y + b.h * 0.5f, b.power);
                            shakeAmt = Math.min(3.2f, shakeAmt + (b.maxHp >= 2 ? 2.2f : 1.0f));
                            notifyScore();
                        } else {
                            emitBurst(cx, cy, 0xFFE8BC66, 5);
                        }
                        break;
                    }
                }

                // Saiu embaixo
                if (ball.y - ball.r > viewH + 6f * dp) {
                    ball.active = false;
                    activeBalls--;
                }
            }

            // Desenha rastro de cometa
            int bColor = fireTimer > 0f ? 0xFFF59E0B : 0xFFE8BC66;
            for (int t = ball.trailCount - 1; t >= 0; t--) {
                float frac = 1f - ((float) t / TRAIL_LEN);
                ballPaint.setColor((bColor & 0x00FFFFFF) | ((int) (130 * frac * frac) << 24));
                canvas.drawCircle(ball.tx[t], ball.ty[t], ball.r * (0.35f + 0.55f * frac), ballPaint);
            }
            ballPaint.setColor(fireTimer > 0f ? 0xFFFFF3CC : Color.WHITE);
            canvas.drawCircle(ball.x, ball.y, ball.r, ballPaint);
        }

        // Proxima fase automatica!
        if (aliveCount <= 0) {
            int nextWave = wave + 1;
            score += 100;
            if (score > best) {
                best = score;
                prefs.edit().putInt("best_score", best).apply();
            }
            setupWave(nextWave);
            resetServe();
            launched = true;
            emitPopup(viewW * 0.5f, viewH * 0.55f, "FASE " + nextWave + "  +100", 0xFFE8BC66);
        } else if (activeBalls == 0) {
            // Reinicio suave sem interromper a espera
            score = 0;
            resetFlash = 1f;
            setupWave(1);
            resetServe();
            emitPopup(viewW * 0.5f, viewH * 0.58f, "NOVA RODADA", 0xFFCBD5E1);
        }

        // Capsulas de power-up caindo
        for (Capsule c : capsules) {
            if (!c.active) continue;
            c.y += c.vy * dt;
            if (c.y > viewH + 16f * dp) { c.active = false; continue; }

            if (c.y + 8f * dp >= paddleY - paddleH && c.y - 8f * dp <= paddleY + paddleH
                    && c.x >= paddleX - halfW - 12f * dp && c.x <= paddleX + halfW + 12f * dp) {
                c.active = false;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (c.type == PWR_MULTI) {
                    spawnExtraBalls();
                    emitPopup(c.x, paddleY - 16f * dp, "+BOLA!", 0xFF34D399);
                } else if (c.type == PWR_WIDE) {
                    wideTimer = 9f;
                    emitPopup(c.x, paddleY - 16f * dp, "BARRA LARGA!", 0xFFE8BC66);
                } else if (c.type == PWR_FIRE) {
                    fireTimer = 6f;
                    emitPopup(c.x, paddleY - 16f * dp, "BOLA DE FOGO!", 0xFFF59E0B);
                }
                continue;
            }

            float cw = 36f * dp;
            float ch = 15f * dp;
            tmpRect.set(c.x - cw * 0.5f, c.y - ch * 0.5f, c.x + cw * 0.5f, c.y + ch * 0.5f);
            capPaint.setColor(c.type == PWR_MULTI ? 0xFF34D399 : (c.type == PWR_WIDE ? 0xFFE8BC66 : 0xFFF59E0B));
            canvas.drawRoundRect(tmpRect, ch * 0.5f, ch * 0.5f, capPaint);
            String tag = c.type == PWR_MULTI ? "+BOLA" : (c.type == PWR_WIDE ? "LARGO" : "FOGO");
            canvas.drawText(tag, c.x, c.y + 3f * dp, capTextPaint);
        }

        // Desenha barra dourada com brilho
        tmpRect.set(paddleX - halfW - 2f * dp, paddleY - paddleH * 0.5f - 2f * dp,
                    paddleX + halfW + 2f * dp, paddleY + paddleH * 0.5f + 2f * dp);
        paddleGlowPaint.setColor(fireTimer > 0f ? Color.parseColor("#44F59E0B") : Color.parseColor("#38D9A441"));
        canvas.drawRoundRect(tmpRect, paddleH, paddleH, paddleGlowPaint);

        tmpRect.set(paddleX - halfW, paddleY - paddleH * 0.5f, paddleX + halfW, paddleY + paddleH * 0.5f);
        paddlePaint.setColor(fireTimer > 0f ? Color.parseColor("#F59E0B") : Color.parseColor("#E6B95E"));
        canvas.drawRoundRect(tmpRect, paddleH * 0.5f, paddleH * 0.5f, paddlePaint);

        // Particulas
        for (Particle p : parts) {
            if (!p.active) continue;
            p.life += dt;
            if (p.life >= p.maxLife) { p.active = false; continue; }
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            p.vx *= 0.95f;
            p.vy *= 0.95f;
            float a = 1f - (p.life / p.maxLife);
            partPaint.setColor((p.color & 0x00FFFFFF) | ((int) (255 * a) << 24));
            canvas.drawCircle(p.x, p.y, p.r * a, partPaint);
        }

        // Popups
        for (Popup p : popups) {
            if (!p.active) continue;
            p.age += dt;
            if (p.age >= 0.85f) { p.active = false; continue; }
            p.y -= 26f * dp * dt;
            float a = 1f - (p.age / 0.85f);
            popPaint.setColor((p.color & 0x00FFFFFF) | ((int) (255 * a) << 24));
            canvas.drawText(p.text, p.x, p.y, popPaint);
        }

        if (!launched) {
            canvas.drawText("Deslize o dedo para jogar enquanto preparamos tudo", viewW * 0.5f, viewH * 0.68f, hintPaint);
        }

        if (resetFlash > 0.02f) {
            paddleGlowPaint.setColor(Color.argb((int) (55 * resetFlash), 217, 164, 65));
            canvas.drawRoundRect(bounds, rad, rad, paddleGlowPaint);
        }

        canvas.restore();
        if (running) postInvalidateOnAnimation();
    }
}
