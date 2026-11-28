package app.surubim.player;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

/**
 * Tela de preparação cinematográfica pós-login (v2.2):
 * - Totalmente centralizada com aura dourada e emblema pulsante
 * - Card de etapas organizadas (sem vazar termos técnicos de carregamento)
 * - Sincroniza tudo em 1 passada para deixar todas as abas instantâneas
 */
public class SetupActivity extends AppCompatActivity {
    private static final String[] STEP_LABELS = {
            "Validando sua conta",
            "Configurando seu perfil",
            "Organizando sua biblioteca",
            "Personalizando recomendações"
    };

    private TextView tvHeadline, tvPct, tvSub;
    private ProgressBar pb;
    private Button btnRetry;
    private final ImageView[] stepIcons = new ImageView[STEP_LABELS.length];
    private final TextView[] stepTexts = new TextView[STEP_LABELS.length];
    private final View[] stepDots = new View[STEP_LABELS.length];
    private ObjectAnimator pulseAnim;
    private SetupMiniGameView miniGame;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int currentStep = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFormat(PixelFormat.RGBA_8888);
        buildUi();
        startUniversalSync();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pulseAnim != null) pulseAnim.cancel();
        if (miniGame != null) miniGame.stopGame();
        handler.removeCallbacksAndMessages(null);
    }

    private void buildUi() {
        FrameLayout outer = new FrameLayout(this);
        outer.addView(new CinemaBackdropView(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(22), dp(22), dp(22), dp(22));

        // Símbolo dourado S flutuante (sem moldura redonda, sem fundo preto, sem texto)
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo_mark);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(74), dp(74));
        elp.gravity = Gravity.CENTER_HORIZONTAL;
        elp.bottomMargin = dp(16);
        root.addView(logo, elp);

        pulseAnim = ObjectAnimator.ofFloat(logo, "alpha", 1f, 0.76f);
        pulseAnim.setDuration(1500);
        pulseAnim.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnim.start();

        // Card de etapas de preparação
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_glass_card);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));

        tvHeadline = new TextView(this);
        tvHeadline.setText("Preparando seu espaço");
        tvHeadline.setGravity(Gravity.CENTER);
        tvHeadline.setTextColor(Color.WHITE);
        tvHeadline.setTextSize(16);
        tvHeadline.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(16);
        card.addView(tvHeadline, hlp);

        for (int i = 0; i < STEP_LABELS.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(5), dp(4), dp(5));

            FrameLayout statusBox = new FrameLayout(this);
            View dot = new View(this);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(Color.parseColor("#2A3347"));
            dot.setBackground(dg);
            statusBox.addView(dot, new FrameLayout.LayoutParams(dp(10), dp(10), Gravity.CENTER));

            ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_check);
            check.setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
            check.setVisibility(View.GONE);
            statusBox.addView(check, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));

            stepDots[i] = dot;
            stepIcons[i] = check;

            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(dp(22), dp(22));
            sblp.rightMargin = dp(12);
            row.addView(statusBox, sblp);

            TextView st = new TextView(this);
            st.setText(STEP_LABELS[i]);
            st.setTextSize(13.5f);
            st.setTextColor(Color.parseColor("#6D778B"));
            stepTexts[i] = st;
            row.addView(st, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            card.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // Barra de progresso + porcentagem centralizados dentro do card
        pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(8);
        pb.getProgressDrawable().setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        plp.topMargin = dp(18);
        card.addView(pb, plp);

        tvPct = new TextView(this);
        tvPct.setText("8%");
        tvPct.setGravity(Gravity.CENTER);
        tvPct.setTextColor(Color.parseColor("#D9A441"));
        tvPct.setTextSize(12);
        tvPct.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        LinearLayout.LayoutParams pclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pclp.topMargin = dp(10);
        card.addView(tvPct, pclp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(card, clp);

        tvSub = new TextView(this);
        tvSub.setText("Isso acontece apenas uma vez para deixar tudo instantâneo.");
        tvSub.setGravity(Gravity.CENTER);
        tvSub.setTextColor(Color.parseColor("#7E889E"));
        tvSub.setTextSize(12);
        LinearLayout.LayoutParams sublp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sublp.topMargin = dp(12);
        root.addView(tvSub, sublp);

        // Banner elegante de convite antes de iniciar o mini-game ("Impacto Dourado")
        final LinearLayout inviteBanner = new LinearLayout(this);
        inviteBanner.setOrientation(LinearLayout.VERTICAL);
        inviteBanner.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable invBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{ Color.parseColor("#181611"), Color.parseColor("#0D1322") });
        invBg.setCornerRadius(dp(18));
        invBg.setStroke(dp(1), Color.parseColor("#55D9A441"));
        inviteBanner.setBackground(invBg);

        LinearLayout invTop = new LinearLayout(this);
        invTop.setOrientation(LinearLayout.HORIZONTAL);
        invTop.setGravity(Gravity.CENTER_VERTICAL);

        // Selo minimalista dourado do desafio
        FrameLayout badgeCircle = new FrameLayout(this);
        GradientDrawable bcBg = new GradientDrawable();
        bcBg.setShape(GradientDrawable.OVAL);
        bcBg.setColor(Color.parseColor("#24D9A441"));
        bcBg.setStroke(dp(1), Color.parseColor("#66D9A441"));
        badgeCircle.setBackground(bcBg);
        TextView badgeGlyph = new TextView(this);
        badgeGlyph.setText("◆");
        badgeGlyph.setTextColor(Color.parseColor("#E8BC66"));
        badgeGlyph.setTextSize(15f);
        badgeGlyph.setGravity(Gravity.CENTER);
        badgeCircle.addView(badgeGlyph, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams bclp = new LinearLayout.LayoutParams(dp(38), dp(38));
        bclp.rightMargin = dp(12);
        invTop.addView(badgeCircle, bclp);

        LinearLayout invTextCol = new LinearLayout(this);
        invTextCol.setOrientation(LinearLayout.VERTICAL);

        TextView invKicker = new TextView(this);
        invKicker.setText("ENQUANTO SUA SALA CARREGA");
        invKicker.setTextColor(Color.parseColor("#D9A441"));
        invKicker.setTextSize(9.5f);
        invKicker.setLetterSpacing(0.14f);
        invKicker.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        invTextCol.addView(invKicker);

        TextView invTitle = new TextView(this);
        invTitle.setText("Impacto Dourado");
        invTitle.setTextColor(Color.parseColor("#F4F6FA"));
        invTitle.setTextSize(15.5f);
        invTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        invTextCol.addView(invTitle);

        TextView invDesc = new TextView(this);
        invDesc.setText("Quebre blocos, ative +Bola e passe o tempo sem nem sentir.");
        invDesc.setTextColor(Color.parseColor("#94A3B8"));
        invDesc.setTextSize(12f);
        LinearLayout.LayoutParams idlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        idlp.topMargin = dp(2);
        invTextCol.addView(invDesc, idlp);

        invTop.addView(invTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        inviteBanner.addView(invTop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView btnStartGame = new TextView(this);
        btnStartGame.setText("Jogar enquanto carrega  ›");
        btnStartGame.setGravity(Gravity.CENTER);
        btnStartGame.setTextColor(Color.parseColor("#120E08"));
        btnStartGame.setTextSize(13.5f);
        btnStartGame.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        GradientDrawable ctaBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ Color.parseColor("#E8BC66"), Color.parseColor("#C99230") });
        ctaBg.setCornerRadius(dp(12));
        btnStartGame.setBackground(ctaBg);
        btnStartGame.setPadding(dp(16), dp(11), dp(16), dp(11));
        LinearLayout.LayoutParams ctalp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctalp.topMargin = dp(14);
        inviteBanner.addView(btnStartGame, ctalp);

        LinearLayout.LayoutParams invLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        invLp.topMargin = dp(18);
        root.addView(inviteBanner, invLp);

        // Container do mini-game (so inicia quando o usuario tocar em "Jogar enquanto carrega")
        final LinearLayout gameWrap = new LinearLayout(this);
        gameWrap.setOrientation(LinearLayout.VERTICAL);
        gameWrap.setVisibility(View.GONE);
        LinearLayout.LayoutParams gwlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gwlp.topMargin = dp(16);

        LinearLayout gameHeader = new LinearLayout(this);
        gameHeader.setOrientation(LinearLayout.HORIZONTAL);
        gameHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams ghlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ghlp.bottomMargin = dp(8);

        TextView tvGameTitle = new TextView(this);
        tvGameTitle.setText("IMPACTO DOURADO");
        tvGameTitle.setTextColor(Color.parseColor("#D9A441"));
        tvGameTitle.setTextSize(10.5f);
        tvGameTitle.setLetterSpacing(0.14f);
        tvGameTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        gameHeader.addView(tvGameTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView tvGameScore = new TextView(this);
        tvGameScore.setTextColor(Color.parseColor("#CBD5E1"));
        tvGameScore.setTextSize(11.5f);
        tvGameScore.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        gameHeader.addView(tvGameScore);
        gameWrap.addView(gameHeader, ghlp);

        miniGame = new SetupMiniGameView(this);
        miniGame.setScoreListener((sc, best, wave) -> {
            tvGameScore.setText("Fase " + wave + "  ·  " + sc + " pts  ·  Rec " + best);
        });
        gameWrap.addView(miniGame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(224)));
        root.addView(gameWrap, gwlp);

        View.OnClickListener openGame = v -> {
            inviteBanner.animate().alpha(0f).setDuration(140).withEndAction(() -> {
                inviteBanner.setVisibility(View.GONE);
                gameWrap.setAlpha(0f);
                gameWrap.setVisibility(View.VISIBLE);
                gameWrap.animate().alpha(1f).setDuration(200).start();
                if (miniGame != null) miniGame.startGame();
            }).start();
        };
        inviteBanner.setOnClickListener(openGame);
        btnStartGame.setOnClickListener(openGame);

        btnRetry = new Button(this);
        btnRetry.setText("Tentar novamente");
        btnRetry.setAllCaps(false);
        btnRetry.setTextColor(Color.parseColor("#14110A"));
        btnRetry.setTypeface(Typeface.DEFAULT_BOLD);
        btnRetry.setBackgroundResource(R.drawable.bg_gold_pill);
        btnRetry.setPadding(dp(28), 0, dp(28), 0);
        btnRetry.setVisibility(View.GONE);
        btnRetry.setOnClickListener(v -> startUniversalSync());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        rlp.gravity = Gravity.CENTER_HORIZONTAL;
        rlp.topMargin = dp(20);
        root.addView(btnRetry, rlp);

        updateStepVisuals(0);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        outer.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(outer);
    }

    private void updateStepVisuals(int activeIdx) {
        currentStep = activeIdx;
        for (int i = 0; i < STEP_LABELS.length; i++) {
            if (i < activeIdx) {
                stepDots[i].setVisibility(View.GONE);
                stepIcons[i].setVisibility(View.VISIBLE);
                stepTexts[i].setTextColor(Color.parseColor("#B8C2D6"));
                stepTexts[i].setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            } else if (i == activeIdx) {
                stepDots[i].setVisibility(View.VISIBLE);
                stepIcons[i].setVisibility(View.GONE);
                GradientDrawable dg = new GradientDrawable();
                dg.setShape(GradientDrawable.OVAL);
                dg.setColor(Color.parseColor("#D9A441"));
                stepDots[i].setBackground(dg);
                stepTexts[i].setTextColor(Color.WHITE);
                stepTexts[i].setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            } else {
                stepDots[i].setVisibility(View.VISIBLE);
                stepIcons[i].setVisibility(View.GONE);
                GradientDrawable dg = new GradientDrawable();
                dg.setShape(GradientDrawable.OVAL);
                dg.setColor(Color.parseColor("#2A3347"));
                stepDots[i].setBackground(dg);
                stepTexts[i].setTextColor(Color.parseColor("#656F84"));
                stepTexts[i].setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            }
        }
    }

    private void setProgressUi(int pct) {
        int p = Math.max(8, Math.min(100, pct));
        pb.setProgress(p);
        tvPct.setText(p + "%");
        int step = (p < 25) ? 0 : (p < 58 ? 1 : (p < 88 ? 2 : 3));
        if (step != currentStep) updateStepVisuals(step);
    }

    private void startUniversalSync() {
        btnRetry.setVisibility(View.GONE);
        tvHeadline.setText("Preparando seu espaço");
        tvSub.setText("Isso acontece apenas uma vez para deixar tudo instantâneo.");
        setProgressUi(8);
        updateStepVisuals(0);

        final SharedPreferences sp = ApiClient.prefs(this);
        final String tok = sp.getString("token", "");
        if (tok.isEmpty()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        new Thread(() -> {
            try {
                ApiClient.ApiResult res = ApiClient.getSignedUrls(this, tok);
                if (res.code == 401 || res.code == 403) {
                    runOnUiThread(() -> {
                        sp.edit().remove("token").apply();
                        Intent i = new Intent(this, LoginActivity.class);
                        i.putExtra("force_login", true);
                        startActivity(i);
                        finish();
                    });
                    return;
                }
                if (res.code != 200 || res.json == null) {
                    throw new Exception(res.error != null ? res.error : "Sem resposta do servidor");
                }
                runOnUiThread(() -> setProgressUi(26));
                JSONObject cat = res.json.getJSONObject("catalog");
                CatalogDb.get(this).importAllAtOnce(cat.getString("url"), cat.optLong("size", 0), (cnt, pct) -> runOnUiThread(() -> {
                    int mapped = 26 + Math.round(pct * 0.72f);
                    setProgressUi(mapped);
                }));
                sp.edit()
                        .putBoolean("catalog_ready", true)
                        .putBoolean("loaded_0", true)
                        .putBoolean("loaded_1", true)
                        .putBoolean("loaded_2", true)
                        .putInt("version", res.json.optInt("version", sp.getInt("version", 1)))
                        .apply();
                runOnUiThread(() -> {
                    pb.setProgress(100);
                    tvPct.setText("100%");
                    updateStepVisuals(STEP_LABELS.length);
                    tvHeadline.setText("Tudo pronto");
                    handler.postDelayed(() -> {
                        startActivity(new Intent(this, MainActivity.class));
                        finish();
                    }, 350);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    tvHeadline.setText("Não foi possível preparar seu perfil");
                    tvSub.setText(e.getMessage() != null ? e.getMessage() : "Verifique sua conexão e tente novamente.");
                    btnRetry.setVisibility(View.VISIBLE);
                });
            }
        }).start();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
