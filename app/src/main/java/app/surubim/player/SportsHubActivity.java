package app.surubim.player;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Central de Esportes v10 — Tela Nativa Edge-to-Edge OLED (#000000):
 * - Zero jogos encerrados em qualquer aba (somente Ao Vivo e Próximos jogos)
 * - Nova aba dedicada "Agenda 7d" com seletor horizontal de dias (próximos 6–7 dias), contagem por dia e filtros
 * - Abas segmentadas com indicador deslizante: Hoje | Agenda 7d | Ligas | Canais
 * - Motor SportsChannelMatcher com pontuação multi-camadas e Bottom Sheet de 1 toque para o Player
 * - Blindagem 100% no Perfil Kids
 */
public class SportsHubActivity extends AppCompatActivity {

    private static final String PREFS_UI = "surubim_sports_ui_v9";
    private static final String KEY_GUIDE_DISMISSED = "guide_dismissed";

    private static final int C_BG = Color.parseColor("#000000");
    private static final int C_CARD = Color.parseColor("#111217");
    private static final int C_ELEV = Color.parseColor("#14151B");
    private static final int C_STROKE = Color.parseColor("#1AFFFFFF");
    private static final int C_GOLD = Color.parseColor("#E5B853");
    private static final int C_TEXT = Color.parseColor("#FFFFFF");
    private static final int C_MUTED = Color.parseColor("#9BA5B8");
    private static final int C_DIM = Color.parseColor("#646D80");
    private static final int C_LIVE = Color.parseColor("#EF4444");
    private static final int C_LIVE_BG = Color.parseColor("#24EF4444");
    private static final int C_LIVE_STROKE = Color.parseColor("#59EF4444");
    private static final int C_DIRECT = Color.parseColor("#10B981");

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Animator> activeAnimators = new ArrayList<>();

    private float density;
    private int activeTab = 0; // 0=Hoje, 1=Agenda 7d, 2=Ligas, 3=Canais
    private String activeSportFilter = "todos"; // todos, live, futebol, basquete, lutas
    private String selectedAgendaDay = "ALL";
    private int agendaRenderLimit = 18;
    private String searchQuery = "";
    private SportsGuideHelper.League selectedLeague = null;

    private SportsGuideHelper.GuideData currentData = null;
    private List<SportsGuideHelper.Match> weekMatches = Collections.emptyList();
    private volatile List<SportsChannelMatcher.IndexedChannel> indexedChannels = Collections.emptyList();
    private volatile boolean channelsReady = false;
    private boolean isLoadingData = true;
    private boolean isLoadingWeek = false;
    private boolean weekRequested = false;
    private boolean showOfflineBanner = false;
    private boolean guideVisible = false;
    private long lastPlayTapElapsed = 0L;

    // UI refs
    private LinearLayout rootCol, headerBar, guideCard, searchRow, chipsRow, contentBox, offlineBanner;
    private HorizontalScrollView chipsScroll;
    private View headerDivider, tabIndicator;
    private TextView tvLivePill, tvLiveDot, btnHelp, btnRefresh, btnClearSearch;
    private final TextView[] tabLabels = new TextView[4];
    private final Map<String, TextView> chipViews = new LinkedHashMap<>();
    private EditText etSearch;
    private ScrollView mainScroll;
    private ObjectAnimator refreshSpinAnim;
    private ValueAnimator shimmerAnimator;
    private Dialog activeSheet;
    private Runnable searchDebounce;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (ProfileManager.isKidsMode(this)) {
            finish();
            return;
        }

        density = getResources().getDisplayMetrics().density;
        activeTab = savedInstanceState != null
                ? savedInstanceState.getInt("active_tab", 0)
                : getIntent().getIntExtra("initial_tab", 0);
        if (activeTab < 0 || activeTab > 3) activeTab = 0;

        configureOledWindow();
        buildUi();
        setContentView(rootCol);

        loadLiveChannelsIndexAsync();
        fetchSportsData(false);
        fetchWeekAgendaData(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ProfileManager.isKidsMode(this)) {
            finish();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("active_tab", activeTab);
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        stopAllPulseAndShimmer();
        if (refreshSpinAnim != null) {
            refreshSpinAnim.cancel();
            refreshSpinAnim = null;
        }
        if (activeSheet != null) {
            if (activeSheet.isShowing()) {
                try { activeSheet.dismiss(); } catch (Exception ignored) {}
            }
            activeSheet = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (activeTab == 2 && selectedLeague != null) {
            selectedLeague = null;
            renderCurrentTab(true);
            return;
        }
        super.onBackPressed();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private void configureOledWindow() {
        Window w = getWindow();
        if (w == null) return;
        w.setFormat(PixelFormat.RGBA_8888);
        w.setBackgroundDrawable(new ColorDrawable(C_BG));
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(C_BG);
        w.setNavigationBarColor(C_BG);
        if (Build.VERSION.SDK_INT >= 21) {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    private int dp(int v) {
        return Math.round(v * density);
    }

    private GradientDrawable roundBg(int fill, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0 && strokeColor != 0) {
            g.setStroke(dp(strokeDp), strokeColor);
        }
        g.setDither(true);
        return g;
    }

    private RippleDrawable rippleCard(int fill, int radiusDp, int strokeColor, int strokeDp, int rippleColor) {
        GradientDrawable content = roundBg(fill, radiusDp, strokeColor, strokeDp);
        GradientDrawable mask = roundBg(Color.WHITE, radiusDp, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private void attachPressScale(View v, float downScale) {
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(downScale).scaleY(downScale).setDuration(85).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
            }
            return false;
        });
    }

    private void buildUi() {
        rootCol = new LinearLayout(this);
        rootCol.setOrientation(LinearLayout.VERTICAL);
        rootCol.setBackgroundColor(C_BG);

        // ===== [A] HEADER MINIMALISTA OLED =====
        headerBar = new LinearLayout(this);
        headerBar.setOrientation(LinearLayout.HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);
        headerBar.setBackgroundColor(C_BG);
        headerBar.setPadding(dp(8), dp(10), dp(10), dp(10));

        FrameLayout btnBack = new FrameLayout(this);
        btnBack.setBackground(rippleCard(Color.TRANSPARENT, 20, 0, 0, Color.parseColor("#24FFFFFF")));
        ImageView icBack = new ImageView(this);
        icBack.setImageResource(R.drawable.ic_back);
        icBack.setColorFilter(C_TEXT, PorterDuff.Mode.SRC_IN);
        btnBack.addView(icBack, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        btnBack.setOnClickListener(v -> onBackPressed());
        attachPressScale(btnBack, 0.90f);
        headerBar.addView(btnBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Esportes");
        tvTitle.setTextColor(C_TEXT);
        tvTitle.setTextSize(20f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setPadding(dp(4), 0, dp(8), 0);
        headerBar.addView(tvTitle);

        LinearLayout livePillWrap = new LinearLayout(this);
        livePillWrap.setOrientation(LinearLayout.HORIZONTAL);
        livePillWrap.setGravity(Gravity.CENTER_VERTICAL);
        livePillWrap.setBackground(roundBg(C_LIVE_BG, 99, C_LIVE_STROKE, 1));
        livePillWrap.setPadding(dp(9), dp(4), dp(9), dp(4));
        livePillWrap.setVisibility(View.GONE);
        livePillWrap.setTag("live_pill_wrap");

        tvLiveDot = new TextView(this);
        tvLiveDot.setText("●");
        tvLiveDot.setTextColor(C_LIVE);
        tvLiveDot.setTextSize(8.5f);
        livePillWrap.addView(tvLiveDot);

        tvLivePill = new TextView(this);
        tvLivePill.setText(" 0 AO VIVO");
        tvLivePill.setTextColor(C_LIVE);
        tvLivePill.setTextSize(10.5f);
        tvLivePill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvLivePill.setLetterSpacing(0.04f);
        livePillWrap.addView(tvLivePill);
        headerBar.addView(livePillWrap);

        headerBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        btnHelp = new TextView(this);
        btnHelp.setText("?");
        btnHelp.setTextSize(14f);
        btnHelp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnHelp.setGravity(Gravity.CENTER);
        btnHelp.setBackground(rippleCard(C_ELEV, 20, C_STROKE, 1, Color.parseColor("#24FFFFFF")));
        btnHelp.setOnClickListener(v -> toggleGuideCard(!guideVisible, true));
        attachPressScale(btnHelp, 0.90f);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(34), dp(34));
        hlp.rightMargin = dp(8);
        headerBar.addView(btnHelp, hlp);

        btnRefresh = new TextView(this);
        btnRefresh.setText("↻");
        btnRefresh.setTextColor(C_TEXT);
        btnRefresh.setTextSize(17.5f);
        btnRefresh.setTypeface(Typeface.DEFAULT_BOLD);
        btnRefresh.setGravity(Gravity.CENTER);
        btnRefresh.setBackground(rippleCard(C_ELEV, 20, C_STROKE, 1, Color.parseColor("#24FFFFFF")));
        btnRefresh.setOnClickListener(v -> fetchSportsData(true));
        attachPressScale(btnRefresh, 0.90f);
        headerBar.addView(btnRefresh, new LinearLayout.LayoutParams(dp(34), dp(34)));

        rootCol.addView(headerBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        headerDivider = new View(this);
        headerDivider.setBackgroundColor(C_STROKE);
        headerDivider.setAlpha(0f);
        rootCol.addView(headerDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        // ===== [B] GUIA INTELIGENTE RECOLHÍVEL =====
        SharedPreferences uiSp = getSharedPreferences(PREFS_UI, MODE_PRIVATE);
        guideVisible = !uiSp.getBoolean(KEY_GUIDE_DISMISSED, false);
        guideCard = buildGuideCard();
        guideCard.setVisibility(guideVisible ? View.VISIBLE : View.GONE);
        updateHelpButtonTint();
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.setMargins(dp(16), dp(6), dp(16), dp(4));
        rootCol.addView(guideCard, glp);

        offlineBanner = new LinearLayout(this);
        offlineBanner.setOrientation(LinearLayout.HORIZONTAL);
        offlineBanner.setGravity(Gravity.CENTER_VERTICAL);
        offlineBanner.setBackground(roundBg(Color.parseColor("#1AE5B853"), 10, Color.parseColor("#40E5B853"), 1));
        offlineBanner.setPadding(dp(12), dp(8), dp(12), dp(8));
        offlineBanner.setVisibility(View.GONE);
        TextView tvOff = new TextView(this);
        tvOff.setText("Sem conexão · exibindo última agenda salva");
        tvOff.setTextColor(C_GOLD);
        tvOff.setTextSize(11.5f);
        offlineBanner.addView(tvOff, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView btnRetrySmall = new TextView(this);
        btnRetrySmall.setText("Atualizar");
        btnRetrySmall.setTextColor(C_TEXT);
        btnRetrySmall.setTextSize(11.5f);
        btnRetrySmall.setTypeface(Typeface.DEFAULT_BOLD);
        btnRetrySmall.setOnClickListener(v -> fetchSportsData(true));
        offlineBanner.addView(btnRetrySmall);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.setMargins(dp(16), dp(4), dp(16), dp(2));
        rootCol.addView(offlineBanner, olp);

        // ===== [C] 4 ABAS SEGMENTADAS (Hoje | Agenda 7d | Ligas | Canais) =====
        FrameLayout tabContainer = new FrameLayout(this);
        tabContainer.setBackground(roundBg(C_ELEV, 12, C_STROKE, 1));
        tabContainer.setPadding(dp(3), dp(3), dp(3), dp(3));

        tabIndicator = new View(this);
        tabIndicator.setBackground(roundBg(Color.parseColor("#222530"), 9, Color.parseColor("#38E5B853"), 1));
        tabContainer.addView(tabIndicator, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] titles = {"Hoje", "Agenda 7d", "Ligas", "Canais"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(titles[i]);
            tv.setTextSize(12.2f);
            tv.setGravity(Gravity.CENTER);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tv.setOnClickListener(v -> switchTab(idx));
            tabLabels[i] = tv;
            tabRow.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        tabContainer.addView(tabRow, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        tlp.setMargins(dp(16), dp(8), dp(16), dp(0));
        rootCol.addView(tabContainer, tlp);

        tabContainer.post(() -> positionTabIndicator(activeTab, false));

        // ===== [D] BUSCA INLINE + CHIPS DE ESPORTES =====
        searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setBackground(roundBg(C_ELEV, 12, C_STROKE, 1));
        searchRow.setPadding(dp(12), 0, dp(8), 0);

        ImageView icSearch = new ImageView(this);
        icSearch.setImageResource(R.drawable.ic_search);
        icSearch.setColorFilter(C_MUTED, PorterDuff.Mode.SRC_IN);
        searchRow.addView(icSearch, new LinearLayout.LayoutParams(dp(16), dp(16)));

        etSearch = new EditText(this);
        etSearch.setHint("Buscar time, liga, canal ou horário...");
        etSearch.setHintTextColor(C_DIM);
        etSearch.setTextColor(C_TEXT);
        etSearch.setTextSize(13.5f);
        etSearch.setBackground(null);
        etSearch.setSingleLine(true);
        etSearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        etSearch.setPadding(dp(10), 0, dp(6), 0);
        etSearch.setOnFocusChangeListener((v, hasFocus) ->
                searchRow.setBackground(roundBg(C_ELEV, 12, hasFocus ? Color.parseColor("#55E5B853") : C_STROKE, 1)));
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                searchQuery = s != null ? s.toString().trim() : "";
                btnClearSearch.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                if (searchDebounce != null) mainHandler.removeCallbacks(searchDebounce);
                searchDebounce = () -> renderCurrentTab(false);
                mainHandler.postDelayed(searchDebounce, 120);
            }
        });
        etSearch.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                renderCurrentTab(false);
                return true;
            }
            return false;
        });
        searchRow.addView(etSearch, new LinearLayout.LayoutParams(0, dp(40), 1f));

        btnClearSearch = new TextView(this);
        btnClearSearch.setText("×");
        btnClearSearch.setTextColor(C_MUTED);
        btnClearSearch.setTextSize(18f);
        btnClearSearch.setGravity(Gravity.CENTER);
        btnClearSearch.setVisibility(View.GONE);
        btnClearSearch.setOnClickListener(v -> {
            etSearch.setText("");
            hideKeyboard();
        });
        searchRow.addView(btnClearSearch, new LinearLayout.LayoutParams(dp(30), dp(30)));

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(dp(16), dp(10), dp(16), dp(0));
        rootCol.addView(searchRow, slp);

        chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsScroll.setClipToPadding(false);
        chipsScroll.setPadding(dp(16), dp(10), dp(16), dp(4));

        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] chips = {
                {"todos", "Todos"},
                {"live", "● Ao Vivo"},
                {"futebol", "Futebol"},
                {"basquete", "Basquete"},
                {"lutas", "Lutas"}
        };
        for (String[] ch : chips) {
            final String key = ch[0];
            TextView tv = new TextView(this);
            tv.setText(ch[1]);
            tv.setTextSize(12f);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(14), dp(6), dp(14), dp(6));
            tv.setOnClickListener(v -> {
                activeSportFilter = key;
                agendaRenderLimit = 18;
                updateChipStyles();
                renderCurrentTab(false);
            });
            attachPressScale(tv, 0.94f);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
            clp.rightMargin = dp(8);
            chipsRow.addView(tv, clp);
            chipViews.put(key, tv);
        }
        chipsScroll.addView(chipsRow);
        rootCol.addView(chipsScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateChipStyles();

        // ===== [E] CONTEÚDO ROLÁVEL =====
        mainScroll = new ScrollView(this);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mainScroll.setClipToPadding(false);

        contentBox = new LinearLayout(this);
        contentBox.setOrientation(LinearLayout.VERTICAL);
        contentBox.setPadding(dp(16), dp(10), dp(16), dp(36));
        mainScroll.addView(contentBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rootCol.addView(mainScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        mainScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (mainScroll == null || headerDivider == null) return;
            float target = mainScroll.getScrollY() > dp(4) ? 1f : 0f;
            if (Math.abs(headerDivider.getAlpha() - target) > 0.05f) {
                headerDivider.animate().alpha(target).setDuration(140).start();
            }
        });

        ViewCompat.setOnApplyWindowInsetsListener(rootCol, (v, insets) -> {
            int top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top;
            int bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars() | WindowInsetsCompat.Type.ime()).bottom;
            headerBar.setPadding(dp(8), top + dp(8), dp(10), dp(10));
            contentBox.setPadding(dp(16), dp(10), dp(16), bottom + dp(32));
            return insets;
        });

        updateTabLabelColors();
    }

    private LinearLayout buildGuideCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundBg(C_CARD, 14, Color.parseColor("#33E5B853"), 1));
        card.setPadding(dp(14), dp(12), dp(12), dp(12));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(this);
        badge.setText("COMO ASSISTIR EM 1 TOQUE");
        badge.setTextColor(C_GOLD);
        badge.setTextSize(10.5f);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        badge.setLetterSpacing(0.06f);
        top.addView(badge, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView close = new TextView(this);
        close.setText("Entendi");
        close.setTextColor(C_MUTED);
        close.setTextSize(11.5f);
        close.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        close.setPadding(dp(8), dp(2), dp(4), dp(2));
        close.setOnClickListener(v -> {
            getSharedPreferences(PREFS_UI, MODE_PRIVATE).edit().putBoolean(KEY_GUIDE_DISMISSED, true).apply();
            toggleGuideCard(false, true);
        });
        top.addView(close);
        card.addView(top);

        TextView body = new TextView(this);
        body.setText("1. Escolha o jogo de hoje ou da Agenda 7d  ·  2. Toque no card para abrir os canais ranqueados em 4K/FHD/HD  ·  3. Clique no canal para abrir o player direto.");
        body.setTextColor(C_MUTED);
        body.setTextSize(12f);
        body.setLineSpacing(dp(2), 1f);
        body.setPadding(0, dp(6), 0, 0);
        card.addView(body);
        return card;
    }

    private void toggleGuideCard(boolean show, boolean animate) {
        guideVisible = show;
        updateHelpButtonTint();
        if (!animate) {
            guideCard.setVisibility(show ? View.VISIBLE : View.GONE);
            return;
        }
        if (show) {
            guideCard.setAlpha(0f);
            guideCard.setVisibility(View.VISIBLE);
            guideCard.animate().alpha(1f).setDuration(200).start();
        } else {
            guideCard.animate().alpha(0f).setDuration(160).withEndAction(() -> {
                if (!guideVisible) guideCard.setVisibility(View.GONE);
            }).start();
        }
    }

    private void updateHelpButtonTint() {
        if (btnHelp == null) return;
        btnHelp.setTextColor(guideVisible ? C_GOLD : C_MUTED);
        btnHelp.setBackground(rippleCard(C_ELEV, 20, guideVisible ? Color.parseColor("#55E5B853") : C_STROKE, 1, Color.parseColor("#24FFFFFF")));
    }

    private void switchTab(int idx) {
        if (idx == activeTab && selectedLeague == null) return;
        activeTab = idx;
        selectedLeague = null;
        if (idx == 1 && "live".equals(activeSportFilter)) {
            activeSportFilter = "todos";
            updateChipStyles();
        }
        positionTabIndicator(idx, true);
        updateTabLabelColors();
        if (mainScroll != null) mainScroll.scrollTo(0, 0);

        contentBox.animate().alpha(0f).setDuration(90).withEndAction(() -> {
            renderCurrentTab(true);
            contentBox.setTranslationY(dp(8));
            contentBox.animate().alpha(1f).translationY(0f).setDuration(170)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }).start();
    }

    private void positionTabIndicator(int idx, boolean animate) {
        if (tabIndicator == null || tabLabels[0] == null) return;
        View parent = (View) tabIndicator.getParent();
        int innerW = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
        if (innerW <= 0) return;
        int segW = innerW / 4;
        ViewGroup.LayoutParams lp = tabIndicator.getLayoutParams();
        if (lp.width != segW) {
            lp.width = segW;
            tabIndicator.setLayoutParams(lp);
        }
        float targetX = segW * idx;
        if (animate) {
            tabIndicator.animate().translationX(targetX).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        } else {
            tabIndicator.setTranslationX(targetX);
        }
    }

    private void updateTabLabelColors() {
        for (int i = 0; i < 4; i++) {
            if (tabLabels[i] != null) {
                tabLabels[i].setTextColor(i == activeTab ? C_TEXT : C_MUTED);
            }
        }
        if (chipsScroll != null) {
            boolean showChips = (activeTab == 0 || activeTab == 1);
            chipsScroll.setVisibility(showChips ? View.VISIBLE : View.GONE);
            TextView liveChip = chipViews.get("live");
            if (liveChip != null) {
                liveChip.setVisibility(activeTab == 0 ? View.VISIBLE : View.GONE);
            }
        }
    }

    private void updateChipStyles() {
        for (Map.Entry<String, TextView> e : chipViews.entrySet()) {
            boolean sel = e.getKey().equals(activeSportFilter);
            TextView tv = e.getValue();
            if ("live".equals(e.getKey())) {
                tv.setBackground(roundBg(sel ? C_LIVE_BG : C_ELEV, 99, sel ? C_LIVE : C_STROKE, 1));
                tv.setTextColor(sel ? C_TEXT : C_LIVE);
            } else {
                tv.setBackground(roundBg(sel ? Color.parseColor("#22E5B853") : C_ELEV, 99, sel ? C_GOLD : C_STROKE, 1));
                tv.setTextColor(sel ? C_GOLD : C_MUTED);
            }
        }
    }

    private void startRefreshSpin() {
        if (btnRefresh == null) return;
        btnRefresh.setTextColor(C_GOLD);
        if (refreshSpinAnim == null) {
            refreshSpinAnim = ObjectAnimator.ofFloat(btnRefresh, "rotation", 0f, 360f);
            refreshSpinAnim.setDuration(850);
            refreshSpinAnim.setRepeatCount(ValueAnimator.INFINITE);
            refreshSpinAnim.setInterpolator(new LinearInterpolator());
        }
        if (!refreshSpinAnim.isRunning()) refreshSpinAnim.start();
    }

    private void stopRefreshSpin() {
        if (refreshSpinAnim != null) refreshSpinAnim.cancel();
        if (btnRefresh != null) {
            btnRefresh.animate().rotation(0f).setDuration(200).start();
            btnRefresh.setTextColor(C_TEXT);
        }
    }

    private void loadLiveChannelsIndexAsync() {
        AppExecutors.io(() -> {
            try {
                CatalogDb db = CatalogDb.get(SportsHubActivity.this);
                List<CatalogDb.CategoryCount> cats = db.getLiveCategoryCounts();
                boolean hideAdult = ApiClient.prefs(SportsHubActivity.this).getBoolean("hide_adult", true);
                List<CatalogDb.Item> pool = new ArrayList<>();
                for (CatalogDb.CategoryCount cc : cats) {
                    if (hideAdult && AdultContentFilter.isAdultGroup(cc.name)) continue;
                    String bucket = SportsGuideHelper.bucketForGroup(cc.name);
                    if (SportsGuideHelper.BUCKET_SPORTS.equals(bucket)
                            || SportsGuideHelper.BUCKET_OPEN.equals(bucket)
                            || SportsGuideHelper.BUCKET_MOVIES.equals(bucket)) {
                        pool.addAll(db.getChannelsInGroup(cc.name, 350));
                    }
                }
                List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(pool);
                indexedChannels = SportsChannelMatcher.indexGroupedChannels(grouped);
                channelsReady = true;
                mainHandler.post(() -> {
                    if (!isFinishing() && !isDestroyed() && currentData != null) {
                        renderCurrentTab(false);
                    }
                });
            } catch (Exception ignored) {
                channelsReady = true;
            }
        });
    }

    private void fetchSportsData(boolean force) {
        if (force) {
            startRefreshSpin();
            fetchWeekAgendaData(true);
        }
        if (currentData == null) {
            isLoadingData = true;
            renderSkeletonShimmer();
        }

        SportsGuideHelper.fetchSmartAsync(this, force, new SportsGuideHelper.SmartCallback() {
            @Override
            public void onResult(SportsGuideHelper.GuideData data, boolean fromCache, boolean stale, boolean networkError) {
                if (isFinishing() || isDestroyed()) return;
                currentData = data;
                isLoadingData = false;
                showOfflineBanner = networkError && (data != null && (!data.matches.isEmpty() || !data.leagues.isEmpty()));
                if (!stale || !fromCache) stopRefreshSpin();
                updateLiveHeaderBadge();
                if (offlineBanner != null) {
                    offlineBanner.setVisibility(showOfflineBanner ? View.VISIBLE : View.GONE);
                }
                renderCurrentTab(!fromCache);
            }

            @Override
            public void onThrottled(long remainingMs) {
                if (isFinishing() || isDestroyed()) return;
                stopRefreshSpin();
                long sec = Math.max(1, (remainingMs + 999) / 1000);
                Toast.makeText(SportsHubActivity.this, "Agenda atualizada agora · aguarde " + sec + "s", Toast.LENGTH_SHORT).show();
            }
        });
    }


    private void fetchWeekAgendaData(boolean force) {
        weekRequested = true;
        isLoadingWeek = true;
        SportsGuideHelper.fetchUpcoming7DaysAsync(this, force, (matches, fromCache, loadingMore) -> {
            if (isFinishing() || isDestroyed()) return;
            if (matches != null && !matches.isEmpty()) {
                weekMatches = matches;
            }
            isLoadingWeek = loadingMore;
            if (activeTab == 1) {
                renderCurrentTab(!fromCache);
            }
        });
    }

    private void updateLiveHeaderBadge() {
        View pillWrap = headerBar != null ? headerBar.findViewWithTag("live_pill_wrap") : null;
        if (pillWrap == null || currentData == null) return;
        int live = 0;
        for (SportsGuideHelper.Match m : currentData.matches) {
            if (SportsGuideHelper.isLive(m)) live++;
        }
        if (live > 0) {
            tvLivePill.setText(" " + live + " AO VIVO");
            pillWrap.setVisibility(View.VISIBLE);
            startPulse(tvLiveDot);
        } else {
            pillWrap.setVisibility(View.GONE);
        }
    }

    private void stopAllPulseAndShimmer() {
        for (Animator a : activeAnimators) {
            try { a.cancel(); } catch (Exception ignored) {}
        }
        activeAnimators.clear();
        if (shimmerAnimator != null) {
            shimmerAnimator.cancel();
            shimmerAnimator = null;
        }
    }

    private void startPulse(View dot) {
        if (dot == null) return;
        ObjectAnimator anim = ObjectAnimator.ofPropertyValuesHolder(
                dot,
                PropertyValuesHolder.ofFloat("alpha", 1f, 0.35f, 1f),
                PropertyValuesHolder.ofFloat("scaleX", 1f, 1.28f, 1f),
                PropertyValuesHolder.ofFloat("scaleY", 1f, 1.28f, 1f)
        );
        anim.setDuration(1100);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.start();
        activeAnimators.add(anim);
    }

    private void renderSkeletonShimmer() {
        stopAllPulseAndShimmer();
        contentBox.removeAllViews();
        final List<View> bars = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            LinearLayout sk = new LinearLayout(this);
            sk.setOrientation(LinearLayout.VERTICAL);
            sk.setBackground(roundBg(C_CARD, 16, C_STROKE, 1));
            sk.setPadding(dp(14), dp(14), dp(14), dp(14));

            View topBar = new View(this);
            topBar.setBackground(roundBg(Color.parseColor("#1D1F28"), 6, 0, 0));
            sk.addView(topBar, new LinearLayout.LayoutParams(dp(140), dp(12)));
            bars.add(topBar);

            for (int r = 0; r < 2; r++) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                View circle = new View(this);
                circle.setBackground(roundBg(Color.parseColor("#222530"), 99, 0, 0));
                row.addView(circle, new LinearLayout.LayoutParams(dp(28), dp(28)));
                View line = new View(this);
                line.setBackground(roundBg(Color.parseColor("#1D1F28"), 6, 0, 0));
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(160 - r * 24), dp(14));
                llp.leftMargin = dp(10);
                row.addView(line, llp);
                bars.add(circle);
                bars.add(line);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = dp(12);
                sk.addView(row, rlp);
            }

            View foot = new View(this);
            foot.setBackground(roundBg(Color.parseColor("#191B24"), 8, 0, 0));
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28));
            flp.topMargin = dp(14);
            sk.addView(foot, flp);
            bars.add(foot);

            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            klp.bottomMargin = dp(10);
            contentBox.addView(sk, klp);
        }

        shimmerAnimator = ValueAnimator.ofFloat(0.45f, 1f, 0.45f);
        shimmerAnimator.setDuration(1100);
        shimmerAnimator.setRepeatCount(ValueAnimator.INFINITE);
        shimmerAnimator.addUpdateListener(a -> {
            float alpha = (float) a.getAnimatedValue();
            for (View b : bars) b.setAlpha(alpha);
        });
        shimmerAnimator.start();
    }

    private void renderCurrentTab(boolean animateEntrance) {
        if (isLoadingData && currentData == null) {
            renderSkeletonShimmer();
            return;
        }
        stopAllPulseAndShimmer();
        contentBox.removeAllViews();

        if (activeTab == 0) {
            renderTodayTab(animateEntrance);
        } else if (activeTab == 1) {
            renderAgenda7DaysTab(animateEntrance);
        } else if (activeTab == 2) {
            renderLeaguesTab(animateEntrance);
        } else {
            renderQuickChannelsTab(animateEntrance);
        }
    }

    // ==================== ABA 0: HOJE (ZERO ENCERRADOS) ====================
    private void renderTodayTab(boolean animateEntrance) {
        List<SportsGuideHelper.Match> all = currentData != null ? currentData.matches : Collections.emptyList();
        List<SportsGuideHelper.Match> filtered = new ArrayList<>();
        String qNorm = normSearch(searchQuery);

        for (SportsGuideHelper.Match m : all) {
            if (SportsGuideHelper.isEnded(m)) continue; // Nunca exibir jogos encerrados
            if ("live".equals(activeSportFilter) && !SportsGuideHelper.isLive(m)) continue;
            if ("futebol".equals(activeSportFilter) && !"futebol".equals(m.sport)) continue;
            if ("basquete".equals(activeSportFilter) && !"basquete".equals(m.sport)) continue;
            if ("lutas".equals(activeSportFilter) && !"lutas".equals(m.sport)) continue;

            if (!qNorm.isEmpty()) {
                String hay = normSearch(m.home + " " + m.away + " " + m.league + " " + m.channelsText() + " " + m.timeBrt);
                if (!hay.contains(qNorm)) continue;
            }
            filtered.add(m);
        }

        Collections.sort(filtered, (a, b) -> {
            boolean nfa = isNonFootballSport(a.sport, a.league);
            boolean nfb = isNonFootballSport(b.sport, b.league);
            if (nfa != nfb) return nfa ? 1 : -1;
            int sa = SportsGuideHelper.isLive(a) ? 0 : 1;
            int sb = SportsGuideHelper.isLive(b) ? 0 : 1;
            if (sa != sb) return Integer.compare(sa, sb);
            int ra = leaguePriorityRank(a.sport, a.league);
            int rb = leaguePriorityRank(b.sport, b.league);
            if (ra != rb) return Integer.compare(ra, rb);
            int ca = bigClubBoost(a.home, a.away);
            int cb = bigClubBoost(b.home, b.away);
            if (ca != cb) return Integer.compare(ca, cb);
            String ta = a.timeBrt != null ? a.timeBrt : "99:99";
            String tb = b.timeBrt != null ? b.timeBrt : "99:99";
            return ta.compareTo(tb);
        });

        if (filtered.isEmpty()) {
            renderEmptyState(
                    currentData != null && currentData.networkError && all.isEmpty()
                            ? "Sem conexão com o guia esportivo"
                            : (qNorm.isEmpty() ? "Sem jogos ao vivo ou pendentes hoje" : "Nenhum jogo encontrado para \"" + searchQuery + "\""),
                    "Confira os próximos jogos na Agenda 7d ou abra os Canais de Esportes diretamente.",
                    true
            );
            return;
        }

        int animIdx = 0;
        for (SportsGuideHelper.Match m : filtered) {
            View card = buildMatchCard(m, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(10);
            contentBox.addView(card, lp);
            if (animateEntrance && animIdx < 6) {
                card.setAlpha(0f);
                card.setTranslationY(dp(12));
                card.animate().alpha(1f).translationY(0f).setDuration(180)
                        .setStartDelay(animIdx * 30L)
                        .setInterpolator(new DecelerateInterpolator(1.6f)).start();
            }
            animIdx++;
        }
    }

    // ==================== ABA 1: AGENDA DOS PRÓXIMOS 6–7 DIAS ====================
    private void renderAgenda7DaysTab(boolean animateEntrance) {
        List<SportsGuideHelper.Match> pool = collectAllUpcoming7Days();
        String qNorm = normSearch(searchQuery);

        List<SportsGuideHelper.Match> filtered = new ArrayList<>();
        for (SportsGuideHelper.Match m : pool) {
            if (SportsGuideHelper.isEnded(m)) continue;
            if ("futebol".equals(activeSportFilter) && !"futebol".equals(m.sport)) continue;
            if ("basquete".equals(activeSportFilter) && !"basquete".equals(m.sport)) continue;
            if ("lutas".equals(activeSportFilter) && !"lutas".equals(m.sport)) continue;
            if (!qNorm.isEmpty()) {
                String hay = normSearch(m.home + " " + m.away + " " + m.league + " " + m.channelsText() + " " + m.dateBrt + " " + m.timeBrt);
                if (!hay.contains(qNorm)) continue;
            }
            filtered.add(m);
        }

        if (isLoadingWeek && filtered.isEmpty()) {
            renderSkeletonShimmer();
            return;
        }
        if (filtered.isEmpty()) {
            renderEmptyState(
                    "Nenhum jogo futuro encontrado nos próximos 7 dias",
                    "Toque em Atualizar para sincronizar a agenda ou explore os Canais de Esportes.",
                    false
            );
            return;
        }
        if (isLoadingWeek) {
            TextView tvSync = new TextView(this);
            tvSync.setText("Sincronizando próximos dias da semana...");
            tvSync.setTextColor(C_GOLD);
            tvSync.setTextSize(11.5f);
            tvSync.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvSync.setGravity(Gravity.CENTER);
            tvSync.setBackground(roundBg(Color.parseColor("#1AE5B853"), 10, Color.parseColor("#33E5B853"), 1));
            tvSync.setPadding(dp(12), dp(7), dp(12), dp(7));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.bottomMargin = dp(10);
            contentBox.addView(tvSync, slp);
        }

        // Agrupa por dia ordenado cronologicamente
        Map<String, List<SportsGuideHelper.Match>> byDay = new LinkedHashMap<>();
        for (SportsGuideHelper.Match m : filtered) {
            String dayKey = (m.dateBrt != null && !m.dateBrt.trim().isEmpty()) ? m.dateBrt.trim() : "Próximos jogos";
            List<SportsGuideHelper.Match> lst = byDay.get(dayKey);
            if (lst == null) {
                lst = new ArrayList<>();
                byDay.put(dayKey, lst);
            }
            lst.add(m);
        }

        if (!"ALL".equals(selectedAgendaDay) && !byDay.containsKey(selectedAgendaDay)) {
            selectedAgendaDay = "ALL";
        }

        // Seletor horizontal de dias da semana (6–7 dias)
        HorizontalScrollView dayScroll = new HorizontalScrollView(this);
        dayScroll.setHorizontalScrollBarEnabled(false);
        dayScroll.setClipToPadding(false);
        LinearLayout dayStrip = new LinearLayout(this);
        dayStrip.setOrientation(LinearLayout.HORIZONTAL);

        dayStrip.addView(buildDayPill("ALL", "Todos (" + filtered.size() + ")", "ALL".equals(selectedAgendaDay)));
        for (Map.Entry<String, List<SportsGuideHelper.Match>> e : byDay.entrySet()) {
            String dKey = e.getKey();
            String shortLabel = shortDayLabel(dKey) + " · " + e.getValue().size();
            dayStrip.addView(buildDayPill(dKey, shortLabel, dKey.equals(selectedAgendaDay)));
        }
        dayScroll.addView(dayStrip);
        LinearLayout.LayoutParams dslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dslp.bottomMargin = dp(12);
        contentBox.addView(dayScroll, dslp);

        int rendered = 0;
        int totalVisible = 0;
        for (Map.Entry<String, List<SportsGuideHelper.Match>> e : byDay.entrySet()) {
            if (!"ALL".equals(selectedAgendaDay) && !selectedAgendaDay.equals(e.getKey())) continue;
            totalVisible += e.getValue().size();
        }

        for (Map.Entry<String, List<SportsGuideHelper.Match>> e : byDay.entrySet()) {
            if (!"ALL".equals(selectedAgendaDay) && !selectedAgendaDay.equals(e.getKey())) continue;
            if (rendered >= agendaRenderLimit) break;

            LinearLayout dayHdrRow = new LinearLayout(this);
            dayHdrRow.setOrientation(LinearLayout.HORIZONTAL);
            dayHdrRow.setGravity(Gravity.CENTER_VERTICAL);
            dayHdrRow.setPadding(dp(2), dp(6), dp(2), dp(8));

            TextView tvDay = new TextView(this);
            tvDay.setText(friendlyDayHeader(e.getKey()).toUpperCase(Locale.ROOT));
            tvDay.setTextColor(C_GOLD);
            tvDay.setTextSize(11.5f);
            tvDay.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvDay.setLetterSpacing(0.06f);
            dayHdrRow.addView(tvDay, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvCnt = new TextView(this);
            int n = e.getValue().size();
            tvCnt.setText(n + (n == 1 ? " jogo" : " jogos"));
            tvCnt.setTextColor(C_DIM);
            tvCnt.setTextSize(11f);
            dayHdrRow.addView(tvCnt);
            contentBox.addView(dayHdrRow);

            for (SportsGuideHelper.Match m : e.getValue()) {
                if (rendered >= agendaRenderLimit) break;
                View card = buildMatchCard(m, true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(10);
                contentBox.addView(card, lp);
                rendered++;
            }
        }

        int remaining = totalVisible - rendered;
        if (remaining > 0) {
            TextView btnMore = new TextView(this);
            btnMore.setText("Carregar mais jogos (+" + remaining + ")");
            btnMore.setTextColor(C_GOLD);
            btnMore.setTextSize(12.5f);
            btnMore.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            btnMore.setGravity(Gravity.CENTER);
            btnMore.setBackground(rippleCard(C_ELEV, 12, Color.parseColor("#44E5B853"), 1, Color.parseColor("#24FFFFFF")));
            btnMore.setPadding(dp(16), dp(12), dp(16), dp(12));
            btnMore.setOnClickListener(v -> {
                agendaRenderLimit += 20;
                renderCurrentTab(false);
            });
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(4);
            mlp.bottomMargin = dp(12);
            contentBox.addView(btnMore, mlp);
        }
    }

    private View buildDayPill(final String dayKey, String label, boolean selected) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(11.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(selected ? Color.BLACK : C_MUTED);
        tv.setBackground(roundBg(selected ? C_GOLD : C_ELEV, 10, selected ? C_GOLD : C_STROKE, 1));
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        tv.setOnClickListener(v -> {
            selectedAgendaDay = dayKey;
            agendaRenderLimit = 18;
            renderCurrentTab(false);
        });
        attachPressScale(tv, 0.94f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private List<SportsGuideHelper.Match> collectAllUpcoming7Days() {
        List<SportsGuideHelper.Match> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        if (currentData != null) {
            for (SportsGuideHelper.Match m : currentData.matches) {
                if (m == null || SportsGuideHelper.isEnded(m)) continue;
                String k = dedupKey(m);
                if (seen.add(k)) out.add(m);
            }
            for (SportsGuideHelper.League lg : currentData.leagues) {
                if (lg == null || lg.upcoming == null) continue;
                for (SportsGuideHelper.Match m : lg.upcoming) {
                    if (m == null || SportsGuideHelper.isEnded(m)) continue;
                    String k = dedupKey(m);
                    if (seen.add(k)) out.add(m);
                }
            }
        }
        if (weekMatches != null) {
            for (SportsGuideHelper.Match m : weekMatches) {
                if (m == null || SportsGuideHelper.isEnded(m)) continue;
                String k = dedupKey(m);
                if (seen.add(k)) out.add(m);
            }
        }

        Collections.sort(out, (a, b) -> {
            int da = a.sortDate > 0 ? a.sortDate : dateSortKey(a.dateBrt);
            int db = b.sortDate > 0 ? b.sortDate : dateSortKey(b.dateBrt);
            if (da != db) return Integer.compare(da, db);
            boolean nfa = isNonFootballSport(a.sport, a.league);
            boolean nfb = isNonFootballSport(b.sport, b.league);
            if (nfa != nfb) return nfa ? 1 : -1;
            int la = SportsGuideHelper.isLive(a) ? 0 : 1;
            int lb = SportsGuideHelper.isLive(b) ? 0 : 1;
            if (la != lb) return Integer.compare(la, lb);
            int ra = leaguePriorityRank(a.sport, a.league);
            int rb = leaguePriorityRank(b.sport, b.league);
            if (ra != rb) return Integer.compare(ra, rb);
            int ca = bigClubBoost(a.home, a.away);
            int cb = bigClubBoost(b.home, b.away);
            if (ca != cb) return Integer.compare(ca, cb);
            String ta = a.timeBrt != null ? a.timeBrt : "99:99";
            String tb = b.timeBrt != null ? b.timeBrt : "99:99";
            return ta.compareTo(tb);
        });
        return out;
    }

    private static String dedupKey(SportsGuideHelper.Match m) {
        return normSearch((m.dateBrt != null ? m.dateBrt : "") + "|" + m.home + "|" + m.away);
    }

    private static int dateSortKey(String dateBrt) {
        if (dateBrt == null || dateBrt.trim().isEmpty()) return 99999999;
        String s = dateBrt.trim().toLowerCase(Locale.ROOT);
        java.util.TimeZone brt = java.util.TimeZone.getTimeZone("America/Sao_Paulo");
        java.util.Calendar now = java.util.Calendar.getInstance(brt);
        int curYear = now.get(java.util.Calendar.YEAR);
        int curMonth = now.get(java.util.Calendar.MONTH) + 1;
        if (s.contains("hoje")) {
            return curYear * 10000 + curMonth * 100 + now.get(java.util.Calendar.DAY_OF_MONTH);
        }
        if (s.contains("amanha") || s.contains("amanhã")) {
            now.add(java.util.Calendar.DAY_OF_YEAR, 1);
            return now.get(java.util.Calendar.YEAR) * 10000 + (now.get(java.util.Calendar.MONTH) + 1) * 100 + now.get(java.util.Calendar.DAY_OF_MONTH);
        }
        java.util.regex.Matcher iso = java.util.regex.Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})").matcher(s);
        if (iso.find()) {
            return Integer.parseInt(iso.group(1)) * 10000 + Integer.parseInt(iso.group(2)) * 100 + Integer.parseInt(iso.group(3));
        }
        java.util.regex.Matcher br = java.util.regex.Pattern.compile("(\\d{1,2})/(\\d{1,2})").matcher(s);
        if (br.find()) {
            int dd = Integer.parseInt(br.group(1));
            int mm = Integer.parseInt(br.group(2));
            int yr = (curMonth == 12 && mm == 1) ? (curYear + 1) : curYear;
            return yr * 10000 + mm * 100 + dd;
        }
        return 99999998;
    }

    private static String friendlyDayHeader(String ddMm) {
        if (ddMm == null || ddMm.trim().isEmpty()) return "Próximos jogos";
        java.util.regex.Matcher br = java.util.regex.Pattern.compile("^(\\d{1,2})/(\\d{1,2})$").matcher(ddMm.trim());
        if (!br.find()) return ddMm.trim();
        try {
            int dd = Integer.parseInt(br.group(1));
            int mm = Integer.parseInt(br.group(2));
            java.util.TimeZone brt = java.util.TimeZone.getTimeZone("America/Sao_Paulo");
            java.util.Calendar now = java.util.Calendar.getInstance(brt);
            int curYr = now.get(java.util.Calendar.YEAR);
            int curMo = now.get(java.util.Calendar.MONTH) + 1;
            int curDay = now.get(java.util.Calendar.DAY_OF_MONTH);
            if (dd == curDay && mm == curMo) return "Hoje · " + ddMm.trim();
            java.util.Calendar tom = (java.util.Calendar) now.clone();
            tom.add(java.util.Calendar.DAY_OF_YEAR, 1);
            if (dd == tom.get(java.util.Calendar.DAY_OF_MONTH) && mm == (tom.get(java.util.Calendar.MONTH) + 1)) {
                return "Amanhã · " + ddMm.trim();
            }
            java.util.Calendar target = java.util.Calendar.getInstance(brt);
            int yr = (curMo == 12 && mm == 1) ? (curYr + 1) : curYr;
            target.set(yr, mm - 1, dd);
            String[] wdays = {"", "Domingo", "Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado"};
            int dow = target.get(java.util.Calendar.DAY_OF_WEEK);
            String w = (dow >= 1 && dow <= 7) ? wdays[dow] : "";
            return w.isEmpty() ? ddMm.trim() : (w + " · " + ddMm.trim());
        } catch (Exception ignored) {
            return ddMm.trim();
        }
    }

    private static String shortDayLabel(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "Em breve";
        java.util.regex.Matcher br = java.util.regex.Pattern.compile("^(\\d{1,2})/(\\d{1,2})$").matcher(raw.trim());
        if (br.find()) {
            try {
                int dd = Integer.parseInt(br.group(1));
                int mm = Integer.parseInt(br.group(2));
                java.util.TimeZone brt = java.util.TimeZone.getTimeZone("America/Sao_Paulo");
                java.util.Calendar now = java.util.Calendar.getInstance(brt);
                int curYr = now.get(java.util.Calendar.YEAR);
                int curMo = now.get(java.util.Calendar.MONTH) + 1;
                if (dd == now.get(java.util.Calendar.DAY_OF_MONTH) && mm == curMo) return "Hoje";
                java.util.Calendar tom = (java.util.Calendar) now.clone();
                tom.add(java.util.Calendar.DAY_OF_YEAR, 1);
                if (dd == tom.get(java.util.Calendar.DAY_OF_MONTH) && mm == (tom.get(java.util.Calendar.MONTH) + 1)) return "Amanhã";
                java.util.Calendar target = java.util.Calendar.getInstance(brt);
                int yr = (curMo == 12 && mm == 1) ? (curYr + 1) : curYr;
                target.set(yr, mm - 1, dd);
                String[] wshort = {"", "Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb"};
                int dow = target.get(java.util.Calendar.DAY_OF_WEEK);
                return (dow >= 1 && dow <= 7 ? wshort[dow] + " " : "") + raw.trim();
            } catch (Exception ignored) {}
        }
        String s = raw.trim();
        return s.length() <= 12 ? s : s.substring(0, 12);
    }

    private View buildMatchCard(final SportsGuideHelper.Match m, boolean isAgendaMode) {
        final boolean isLive = SportsGuideHelper.isLive(m);
        final boolean showScores = isLive && SportsGuideHelper.shouldShowScores(m);
        final List<SportsChannelMatcher.MatchResult> previewMatches = (!isAgendaMode && channelsReady)
                ? SportsChannelMatcher.matchForMatch(m, indexedChannels, 6)
                : Collections.emptyList();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int border = isLive ? Color.parseColor("#44EF4444") : C_STROKE;
        card.setBackground(rippleCard(C_CARD, 16, border, 1, Color.parseColor("#1FFFFFFF")));
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        card.setOnClickListener(v -> openMatchChannelPicker(m));
        attachPressScale(card, 0.985f);

        // Row 1: Liga + Status Pill
        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);

        if (m.leagueLogo != null && m.leagueLogo.startsWith("http")) {
            ImageView ivLg = new ImageView(this);
            ivLg.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ImageLoader.get(this).load(m.leagueLogo, ivLg);
            LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(dp(16), dp(16));
            lglp.rightMargin = dp(6);
            metaRow.addView(ivLg, lglp);
        }

        TextView tvLeague = new TextView(this);
        tvLeague.setText(m.league != null ? m.league : "Esportes");
        tvLeague.setTextColor(C_MUTED);
        tvLeague.setTextSize(11.5f);
        tvLeague.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvLeague.setMaxLines(1);
        tvLeague.setEllipsize(TextUtils.TruncateAt.END);
        metaRow.addView(tvLeague, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout stPill = new LinearLayout(this);
        stPill.setOrientation(LinearLayout.HORIZONTAL);
        stPill.setGravity(Gravity.CENTER_VERTICAL);
        stPill.setPadding(dp(9), dp(3), dp(9), dp(3));

        if (isLive) {
            stPill.setBackground(roundBg(C_LIVE_BG, 99, C_LIVE_STROKE, 1));
            TextView dot = new TextView(this);
            dot.setText("● ");
            dot.setTextColor(C_LIVE);
            dot.setTextSize(8f);
            stPill.addView(dot);
            startPulse(dot);
            TextView tvSt = new TextView(this);
            tvSt.setText(SportsGuideHelper.formatStatusBadge(m));
            tvSt.setTextColor(C_LIVE);
            tvSt.setTextSize(10f);
            tvSt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            stPill.addView(tvSt);
        } else {
            stPill.setBackground(roundBg(Color.parseColor("#1AE5B853"), 99, Color.parseColor("#44E5B853"), 1));
            TextView tvSt = new TextView(this);
            String tm = m.timeBrt != null ? m.timeBrt.trim() : "";
            String badgeTxt;
            if (isAgendaMode) {
                String dayShort = shortDayLabel(m.dateBrt).toUpperCase(Locale.ROOT);
                if (!dayShort.isEmpty() && !tm.isEmpty()) {
                    badgeTxt = dayShort + " · " + tm;
                } else if (!dayShort.isEmpty()) {
                    badgeTxt = dayShort;
                } else {
                    badgeTxt = tm.isEmpty() ? "PROGRAMADO" : tm;
                }
            } else {
                badgeTxt = SportsGuideHelper.formatStatusBadge(m);
            }
            tvSt.setText(badgeTxt);
            tvSt.setTextColor(C_GOLD);
            tvSt.setTextSize(10f);
            tvSt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            stPill.addView(tvSt);
        }
        metaRow.addView(stPill);
        card.addView(metaRow);

        // Row 2 & 3: Times / Lutadores + Placar Tabular (apenas ao vivo)
        card.addView(buildTeamRow(m.home, m.homeLogo, showScores ? (m.homeScore.isEmpty() ? "—" : m.homeScore) : ""),
                marginTopLp(11));
        card.addView(buildTeamRow(m.away, m.awayLogo, showScores ? (m.awayScore.isEmpty() ? "—" : m.awayScore) : ""),
                marginTopLp(7));

        View div = new View(this);
        div.setBackgroundColor(C_STROKE);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(11);
        dlp.bottomMargin = dp(10);
        card.addView(div, dlp);

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvChs = new TextView(this);
        String chText = m.channels.isEmpty() ? "Canais sugeridos por inteligência" : m.channelsText();
        tvChs.setText(chText);
        tvChs.setTextColor(m.channels.isEmpty() ? C_DIM : C_MUTED);
        tvChs.setTextSize(11.5f);
        tvChs.setMaxLines(1);
        tvChs.setEllipsize(TextUtils.TruncateAt.END);
        foot.addView(tvChs, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView cta = new TextView(this);
        cta.setTextSize(11.5f);
        cta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        cta.setPadding(dp(12), dp(6), dp(12), dp(6));
        int foundCnt = previewMatches.size();
        if (isLive) {
            cta.setText(foundCnt > 0 ? ("Assistir (" + foundCnt + ")") : "Assistir agora");
            cta.setTextColor(Color.BLACK);
            cta.setBackground(roundBg(C_GOLD, 99, 0, 0));
        } else {
            cta.setText(foundCnt > 0 ? ("Ver canais (" + foundCnt + ")") : "Ver canais");
            cta.setTextColor(C_GOLD);
            cta.setBackground(roundBg(Color.parseColor("#1AE5B853"), 99, Color.parseColor("#44E5B853"), 1));
        }
        LinearLayout.LayoutParams ctalp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctalp.leftMargin = dp(10);
        foot.addView(cta, ctalp);
        card.addView(foot);

        return card;
    }

    private LinearLayout buildTeamRow(String name, String logoUrl, String score) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout crest = new FrameLayout(this);
        if (logoUrl != null && logoUrl.startsWith("http")) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ImageLoader.get(this).load(logoUrl, iv);
            crest.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            TextView mono = new TextView(this);
            mono.setText(initialsOf(name));
            mono.setTextColor(C_GOLD);
            mono.setTextSize(11f);
            mono.setTypeface(Typeface.DEFAULT_BOLD);
            mono.setGravity(Gravity.CENTER);
            crest.addView(mono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        row.addView(crest, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView tvName = new TextView(this);
        tvName.setText(name != null && !name.trim().isEmpty() ? name.trim() : "A definir");
        tvName.setTextColor(C_TEXT);
        tvName.setTextSize(14.5f);
        tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvName.setMaxLines(1);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        tvName.setPadding(dp(10), 0, dp(8), 0);
        row.addView(tvName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (score != null && !score.isEmpty()) {
            TextView tvSc = new TextView(this);
            tvSc.setText(score);
            tvSc.setTextColor(C_TEXT);
            tvSc.setTextSize(18f);
            tvSc.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            if (Build.VERSION.SDK_INT >= 21) tvSc.setFontFeatureSettings("tnum");
            tvSc.setGravity(Gravity.END);
            tvSc.setMinWidth(dp(28));
            row.addView(tvSc);
        }
        return row;
    }

    // ==================== ABA 2: LIGAS / CAMPEONATOS (ZERO ENCERRADOS) ====================
    private void renderLeaguesTab(boolean animateEntrance) {
        if (selectedLeague != null) {
            renderLeagueSchedule(selectedLeague);
            return;
        }
        List<SportsGuideHelper.League> leagues = currentData != null ? currentData.leagues : Collections.emptyList();
        String qNorm = normSearch(searchQuery);
        List<SportsGuideHelper.League> filtered = new ArrayList<>();
        for (SportsGuideHelper.League lg : leagues) {
            if (!qNorm.isEmpty()) {
                String hay = normSearch(lg.name + " " + lg.shortName + " " + lg.channelsText());
                if (!hay.contains(qNorm)) continue;
            }
            filtered.add(lg);
        }

        if (filtered.isEmpty()) {
            renderEmptyState("Nenhum campeonato disponível", "Toque em Atualizar ou explore a aba Canais.", false);
            return;
        }

        Collections.sort(filtered, (a, b) -> {
            int ra = leaguePriorityRank("", a.name + " " + a.shortName);
            int rb = leaguePriorityRank("", b.name + " " + b.shortName);
            if (ra != rb) return Integer.compare(ra, rb);
            if (a.liveCount != b.liveCount) return Integer.compare(b.liveCount, a.liveCount);
            return (a.shortName != null ? a.shortName : "").compareToIgnoreCase(b.shortName != null ? b.shortName : "");
        });

        for (int i = 0; i < filtered.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);

            View c1 = buildLeagueCard(filtered.get(i));
            LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp1.rightMargin = dp(5);
            row.addView(c1, lp1);

            if (i + 1 < filtered.size()) {
                View c2 = buildLeagueCard(filtered.get(i + 1));
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp2.leftMargin = dp(5);
                row.addView(c2, lp2);
            } else {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            }

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(10);
            contentBox.addView(row, rlp);
        }
    }

    private View buildLeagueCard(final SportsGuideHelper.League lg) {
        int activeUpcoming = 0;
        if (lg.upcoming != null) {
            for (SportsGuideHelper.Match m : lg.upcoming) {
                if (m != null && !SportsGuideHelper.isEnded(m)) activeUpcoming++;
            }
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rippleCard(C_CARD, 16, C_STROKE, 1, Color.parseColor("#1FFFFFFF")));
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setMinimumHeight(dp(118));
        card.setOnClickListener(v -> {
            selectedLeague = lg;
            if (mainScroll != null) mainScroll.scrollTo(0, 0);
            renderCurrentTab(true);
        });
        attachPressScale(card, 0.97f);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout med = new FrameLayout(this);
        if (lg.logo != null && lg.logo.startsWith("http")) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ImageLoader.get(this).load(lg.logo, iv);
            med.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            TextView mono = new TextView(this);
            mono.setText(initialsOf(lg.shortName));
            mono.setTextColor(C_GOLD);
            mono.setTextSize(12f);
            mono.setTypeface(Typeface.DEFAULT_BOLD);
            mono.setGravity(Gravity.CENTER);
            med.addView(mono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        top.addView(med, new LinearLayout.LayoutParams(dp(34), dp(34)));

        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        if (lg.liveCount > 0) {
            TextView lv = new TextView(this);
            lv.setText("● " + lg.liveCount);
            lv.setTextColor(C_LIVE);
            lv.setTextSize(10.5f);
            lv.setTypeface(Typeface.DEFAULT_BOLD);
            lv.setBackground(roundBg(C_LIVE_BG, 99, C_LIVE_STROKE, 1));
            lv.setPadding(dp(7), dp(2), dp(7), dp(2));
            top.addView(lv);
        }
        card.addView(top);

        TextView tvName = new TextView(this);
        tvName.setText(lg.shortName != null ? lg.shortName : lg.name);
        tvName.setTextColor(C_TEXT);
        tvName.setTextSize(13.5f);
        tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvName.setMaxLines(2);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        tvName.setPadding(0, dp(10), 0, dp(4));
        card.addView(tvName);

        TextView tvCnt = new TextView(this);
        tvCnt.setText(activeUpcoming > 0 ? (activeUpcoming + " jogos nos próximos 7d") : "Ver canais do torneio");
        tvCnt.setTextColor(C_MUTED);
        tvCnt.setTextSize(11f);
        card.addView(tvCnt);

        return card;
    }

    private void renderLeagueSchedule(SportsGuideHelper.League lg) {
        LinearLayout backRow = new LinearLayout(this);
        backRow.setOrientation(LinearLayout.HORIZONTAL);
        backRow.setGravity(Gravity.CENTER_VERTICAL);
        backRow.setBackground(rippleCard(C_ELEV, 12, C_STROKE, 1, Color.parseColor("#1FFFFFFF")));
        backRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        backRow.setOnClickListener(v -> {
            selectedLeague = null;
            renderCurrentTab(true);
        });

        TextView tvBack = new TextView(this);
        tvBack.setText("←  " + lg.name);
        tvBack.setTextColor(C_TEXT);
        tvBack.setTextSize(14f);
        tvBack.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        backRow.addView(tvBack, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvCh = new TextView(this);
        tvCh.setText("Canais");
        tvCh.setTextColor(C_GOLD);
        tvCh.setTextSize(12f);
        tvCh.setTypeface(Typeface.DEFAULT_BOLD);
        tvCh.setOnClickListener(v -> {
            String firstNet = lg.channels.isEmpty() ? lg.shortName : lg.channels.get(0);
            openNetworkChannelPicker(firstNet, lg.name);
        });
        backRow.addView(tvCh);

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = dp(12);
        contentBox.addView(backRow, blp);

        Map<String, List<SportsGuideHelper.Match>> byDay = new LinkedHashMap<>();
        for (SportsGuideHelper.Match m : lg.upcoming) {
            if (m == null || SportsGuideHelper.isEnded(m)) continue; // Zero encerrados
            String day = (m.dateBrt != null && !m.dateBrt.trim().isEmpty()) ? m.dateBrt.trim() : "Próximos jogos";
            List<SportsGuideHelper.Match> lst = byDay.get(day);
            if (lst == null) {
                lst = new ArrayList<>();
                byDay.put(day, lst);
            }
            lst.add(m);
        }

        if (byDay.isEmpty()) {
            renderEmptyState("Sem jogos pendentes nos próximos 7 dias", "Você ainda pode abrir os canais oficiais desta competição.", false);
            return;
        }

        for (Map.Entry<String, List<SportsGuideHelper.Match>> e : byDay.entrySet()) {
            TextView dayHdr = new TextView(this);
            dayHdr.setText(e.getKey().toUpperCase(Locale.ROOT));
            dayHdr.setTextColor(C_GOLD);
            dayHdr.setTextSize(11f);
            dayHdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            dayHdr.setLetterSpacing(0.06f);
            dayHdr.setPadding(dp(2), dp(8), 0, dp(6));
            contentBox.addView(dayHdr);

            for (SportsGuideHelper.Match m : e.getValue()) {
                View card = buildMatchCard(m, true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(10);
                contentBox.addView(card, lp);
            }
        }
    }

    // ==================== ABA 3: CANAIS RÁPIDOS ====================
    private void renderQuickChannelsTab(boolean animateEntrance) {
        String[][] networks = {
                {"Premiere", "PR", "Futebol BR"},
                {"SporTV", "STV", "Esportes 24h"},
                {"ESPN", "ESPN", "Europa & NBA"},
                {"CazéTV", "CZ", "Ao Vivo"},
                {"Combate", "CMB", "Lutas & UFC"},
                {"TNT Sports", "TNT", "Champions"},
                {"Globo", "GLB", "TV Aberta"},
                {"NBA League Pass", "NBA", "Basquete"},
                {"UFC Fight Pass", "UFC", "Octógono"}
        };

        String qNorm = normSearch(searchQuery);
        List<String[]> filtered = new ArrayList<>();
        for (String[] net : networks) {
            if (!qNorm.isEmpty() && !normSearch(net[0] + " " + net[2]).contains(qNorm)) continue;
            filtered.add(net);
        }

        for (int i = 0; i < filtered.size(); i += 3) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 3; col++) {
                if (i + col < filtered.size()) {
                    View tile = buildNetworkTile(filtered.get(i + col));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(96), 1f);
                    if (col > 0) lp.leftMargin = dp(8);
                    row.addView(tile, lp);
                } else {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
                }
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(10);
            contentBox.addView(row, rlp);
        }

        TextView btnAll = new TextView(this);
        btnAll.setText("Ver todos os canais de Esportes");
        btnAll.setTextColor(C_GOLD);
        btnAll.setTextSize(13f);
        btnAll.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnAll.setGravity(Gravity.CENTER);
        btnAll.setBackground(rippleCard(C_CARD, 14, Color.parseColor("#44E5B853"), 1, Color.parseColor("#24E5B853")));
        btnAll.setPadding(dp(16), dp(13), dp(16), dp(13));
        btnAll.setOnClickListener(v -> openFullLiveSportsList(null, "Canais de Esportes"));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(8);
        contentBox.addView(btnAll, alp);
    }

    private View buildNetworkTile(final String[] net) {
        final List<SportsChannelMatcher.MatchResult> found = channelsReady
                ? SportsChannelMatcher.matchForNetwork(net[0], indexedChannels, 8)
                : Collections.emptyList();

        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(rippleCard(C_CARD, 14, C_STROKE, 1, Color.parseColor("#24FFFFFF")));
        tile.setPadding(dp(8), dp(10), dp(8), dp(10));
        tile.setOnClickListener(v -> openNetworkChannelPicker(net[0], net[0]));
        attachPressScale(tile, 0.95f);

        TextView mono = new TextView(this);
        mono.setText(net[1]);
        mono.setTextColor(C_GOLD);
        mono.setTextSize(12.5f);
        mono.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mono.setGravity(Gravity.CENTER);
        mono.setBackground(roundBg(C_ELEV, 10, Color.parseColor("#33E5B853"), 1));
        tile.addView(mono, new LinearLayout.LayoutParams(dp(44), dp(30)));

        TextView name = new TextView(this);
        name.setText(net[0]);
        name.setTextColor(C_TEXT);
        name.setTextSize(11.5f);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(7), 0, dp(2));
        tile.addView(name);

        TextView sub = new TextView(this);
        sub.setText(found.isEmpty() ? net[2] : (found.size() + (found.size() == 1 ? " canal" : " canais")));
        sub.setTextColor(found.isEmpty() ? C_DIM : C_MUTED);
        sub.setTextSize(10f);
        sub.setMaxLines(1);
        tile.addView(sub);

        return tile;
    }

    // ==================== BOTTOM SHEET DE 1 TOQUE (PLAYER DIRETO) ====================
    private void openMatchChannelPicker(final SportsGuideHelper.Match m) {
        String title = m.home + " × " + m.away;
        String subtitle = (m.league != null ? m.league : "Esportes")
                + (m.channels.isEmpty() ? "" : (" · " + m.channelsText()));
        List<SportsChannelMatcher.MatchResult> results = SportsChannelMatcher.matchForMatch(m, indexedChannels, 12);
        List<String> fallbackKws = new ArrayList<>();
        for (String c : SportsGuideHelper.resolveSmartChannels(m)) fallbackKws.add(c.toLowerCase(Locale.ROOT));
        showDirectPlayBottomSheet(title, subtitle, results, fallbackKws);
    }

    private void openNetworkChannelPicker(String networkName, String displayTitle) {
        List<SportsChannelMatcher.MatchResult> results = SportsChannelMatcher.matchForNetwork(networkName, indexedChannels, 12);
        showDirectPlayBottomSheet(displayTitle, "Canais ordenados por precisão e qualidade (4K/FHD/HD)",
                results, Collections.singletonList(networkName.toLowerCase(Locale.ROOT)));
    }

    private void showDirectPlayBottomSheet(String title, String subtitle,
                                           List<SportsChannelMatcher.MatchResult> results,
                                           final List<String> fallbackKws) {
        if (isFinishing() || isDestroyed()) return;
        if (activeSheet != null && activeSheet.isShowing()) {
            try { activeSheet.dismiss(); } catch (Exception ignored) {}
        }

        final Dialog sheet = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        activeSheet = sheet;

        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(Color.parseColor("#CC000000"));
        backdrop.setOnClickListener(v -> sheet.dismiss());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable pBg = new GradientDrawable();
        pBg.setColor(C_ELEV);
        pBg.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0});
        pBg.setStroke(dp(1), C_STROKE);
        pBg.setDither(true);
        panel.setBackground(pBg);
        panel.setPadding(dp(18), dp(12), dp(18), dp(22));
        panel.setClickable(true);

        View handle = new View(this);
        handle.setBackground(roundBg(Color.parseColor("#38FFFFFF"), 99, 0, 0));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(14);
        panel.addView(handle, hlp);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(C_TEXT);
        tvT.setTextSize(17f);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvT.setMaxLines(2);
        tvT.setEllipsize(TextUtils.TruncateAt.END);
        panel.addView(tvT);

        TextView tvSub = new TextView(this);
        tvSub.setText(subtitle);
        tvSub.setTextColor(C_MUTED);
        tvSub.setTextSize(12f);
        tvSub.setPadding(0, dp(3), 0, dp(14));
        panel.addView(tvSub);

        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);

        if (results == null || results.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Nenhum canal exato encontrado na lista sincronizada agora. Use o botão abaixo para explorar todos os canais de Esportes.");
            empty.setTextColor(C_MUTED);
            empty.setTextSize(12.5f);
            empty.setPadding(dp(4), dp(8), dp(4), dp(12));
            listCol.addView(empty);
        } else {
            for (final SportsChannelMatcher.MatchResult mr : results) {
                listCol.addView(buildChannelResultRow(mr, () -> {
                    sheet.dismiss();
                    launchPlayerDirect(mr.channel);
                }), marginBottomLp(8));
            }
        }
        sc.addView(listCol);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                results != null && results.size() > 5 ? dp(310) : ViewGroup.LayoutParams.WRAP_CONTENT
        );
        panel.addView(sc, sclp);

        TextView btnAll = new TextView(this);
        btnAll.setText("Ver todos os canais de Esportes");
        btnAll.setTextColor(C_GOLD);
        btnAll.setTextSize(13f);
        btnAll.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnAll.setGravity(Gravity.CENTER);
        btnAll.setBackground(rippleCard(C_CARD, 12, Color.parseColor("#44E5B853"), 1, Color.parseColor("#24E5B853")));
        btnAll.setPadding(dp(14), dp(12), dp(14), dp(12));
        btnAll.setOnClickListener(v -> {
            sheet.dismiss();
            openFullLiveSportsList(fallbackKws, title);
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(10);
        panel.addView(btnAll, alp);

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        backdrop.addView(panel, plp);
        sheet.setContentView(backdrop);

        if (sheet.getWindow() != null) {
            sheet.getWindow().setFormat(PixelFormat.RGBA_8888);
            sheet.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        panel.setTranslationY(dp(220));
        sheet.show();
        panel.animate().translationY(0f).setDuration(220).setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    private View buildChannelResultRow(SportsChannelMatcher.MatchResult mr, Runnable onTap) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rippleCard(C_CARD, 14, C_STROKE, 1, Color.parseColor("#24FFFFFF")));
        row.setPadding(dp(12), dp(11), dp(12), dp(11));
        row.setOnClickListener(v -> onTap.run());
        attachPressScale(row, 0.98f);

        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(roundBg(C_ELEV, 10, C_STROKE, 1));
        TextView mono = new TextView(this);
        mono.setText(initialsOf(mr.channel.displayName));
        mono.setTextColor(C_GOLD);
        mono.setTextSize(11f);
        mono.setTypeface(Typeface.DEFAULT_BOLD);
        mono.setGravity(Gravity.CENTER);
        iconBox.addView(mono);
        if (mr.channel.primary != null && mr.channel.primary.logo != null && mr.channel.primary.logo.startsWith("http")) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(dp(4), dp(4), dp(4), dp(4));
            ImageLoader.get(this).load(mr.channel.primary.logo, iv);
            iconBox.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        row.addView(iconBox, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(11), 0, dp(8), 0);

        TextView tvName = new TextView(this);
        tvName.setText(mr.channel.displayName);
        tvName.setTextColor(C_TEXT);
        tvName.setTextSize(14f);
        tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvName.setMaxLines(1);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(tvName);

        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);
        subRow.setPadding(0, dp(3), 0, 0);

        TextView badge = new TextView(this);
        badge.setText(mr.badge);
        int bColor = SportsChannelMatcher.BADGE_DIRECT.equals(mr.badge) ? C_DIRECT
                : (SportsChannelMatcher.BADGE_OFFICIAL.equals(mr.badge) ? C_GOLD : C_MUTED);
        badge.setTextColor(bColor);
        badge.setTextSize(10.5f);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        subRow.addView(badge);

        if (mr.channel.summary != null && !mr.channel.summary.isEmpty()) {
            TextView q = new TextView(this);
            q.setText("  ·  " + mr.channel.summary);
            q.setTextColor(C_DIM);
            q.setTextSize(10.5f);
            q.setMaxLines(1);
            q.setEllipsize(TextUtils.TruncateAt.END);
            subRow.addView(q);
        }
        info.addView(subRow);
        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView playPill = new TextView(this);
        playPill.setText("▶");
        playPill.setTextColor(Color.BLACK);
        playPill.setTextSize(12f);
        playPill.setGravity(Gravity.CENTER);
        playPill.setBackground(roundBg(C_GOLD, 99, 0, 0));
        row.addView(playPill, new LinearLayout.LayoutParams(dp(30), dp(30)));

        return row;
    }

    private void launchPlayerDirect(ChannelGrouper.GroupedChannel gc) {
        if (gc == null || gc.primary == null || gc.primary.url == null || gc.primary.url.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastPlayTapElapsed < 600L) return;
        lastPlayTapElapsed = now;

        AppExecutors.io(() -> {
            try {
                CatalogDb.get(SportsHubActivity.this).recordLiveRecent(
                        gc.primary.url, gc.displayName, gc.primary.logo, gc.primary.grp);
            } catch (Exception ignored) {}
        });

        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", gc.displayName);
        i.putExtra("url", gc.primary.url);
        i.putExtra("type", 0);
        i.putExtra("group", gc.primary.grp);
        i.putExtra("logo", gc.primary.logo);
        if (gc.qualLabels != null && gc.qualUrls != null && gc.qualLabels.length > 1) {
            i.putExtra("qual_labels", gc.qualLabels);
            i.putExtra("qual_urls", gc.qualUrls);
        }
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private void openFullLiveSportsList(List<String> filterKws, String toastMsg) {
        SportsHubHelper.dispatchOpenSportsChannels(filterKws, toastMsg);
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private void renderEmptyState(String title, String sub, boolean showQuickJumps) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(roundBg(C_CARD, 16, C_STROKE, 1));
        box.setPadding(dp(20), dp(28), dp(20), dp(24));

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(C_TEXT);
        tvT.setTextSize(15f);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvT.setGravity(Gravity.CENTER);
        box.addView(tvT);

        TextView tvS = new TextView(this);
        tvS.setText(sub);
        tvS.setTextColor(C_MUTED);
        tvS.setTextSize(12.5f);
        tvS.setGravity(Gravity.CENTER);
        tvS.setPadding(0, dp(6), 0, dp(16));
        box.addView(tvS);

        if (showQuickJumps) {
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setGravity(Gravity.CENTER);

            TextView b1 = new TextView(this);
            b1.setText("Agenda 7 dias");
            b1.setTextColor(Color.BLACK);
            b1.setTextSize(12f);
            b1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            b1.setBackground(roundBg(C_GOLD, 99, 0, 0));
            b1.setPadding(dp(14), dp(8), dp(14), dp(8));
            b1.setOnClickListener(v -> switchTab(1));
            btns.addView(b1);

            TextView b2 = new TextView(this);
            b2.setText("Canais de Esportes");
            b2.setTextColor(C_TEXT);
            b2.setTextSize(12f);
            b2.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            b2.setBackground(roundBg(C_ELEV, 99, C_STROKE, 1));
            b2.setPadding(dp(14), dp(8), dp(14), dp(8));
            b2.setOnClickListener(v -> switchTab(3));
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp2.leftMargin = dp(8);
            btns.addView(b2, lp2);

            box.addView(btns);
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        contentBox.addView(box, lp);
    }

    private LinearLayout.LayoutParams marginTopLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout.LayoutParams marginBottomLp(int botDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(botDp);
        return lp;
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && etSearch != null) {
                imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
            }
        } catch (Exception ignored) {}
    }

    private static String initialsOf(String s) {
        if (s == null || s.trim().isEmpty()) return "SP";
        String[] parts = s.trim().replaceAll("[^A-Za-z0-9\\s]", "").split("\\s+");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        String clean = parts[0];
        return clean.substring(0, Math.min(2, clean.length())).toUpperCase(Locale.ROOT);
    }

    private static String normSearch(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private static boolean isNonFootballSport(String sport, String league) {
        String s = ((sport != null ? sport : "") + " " + (league != null ? league : "")).toLowerCase(Locale.ROOT);
        return s.contains("nba") || s.contains("basquet") || s.contains("basket") || s.contains("nbb")
                || s.contains("ufc") || s.contains("mma") || s.contains("luta") || s.contains("boxe")
                || s.contains("formula 1") || s.contains("f1") || s.contains("motogp") || s.contains("stock car")
                || s.contains("nfl") || s.contains("tenis") || s.contains("tênis") || s.contains("atp") || s.contains("wta")
                || s.contains("volei") || s.contains("vôlei") || s.contains("mlb") || s.contains("nhl");
    }

    private static int leaguePriorityRank(String sport, String league) {
        if (isNonFootballSport(sport, league)) {
            String s = ((sport != null ? sport : "") + " " + (league != null ? league : "")).toLowerCase(Locale.ROOT);
            if (s.contains("nba") || s.contains("basquet")) return 20;
            if (s.contains("ufc") || s.contains("mma") || s.contains("luta")) return 21;
            if (s.contains("formula 1") || s.contains("f1")) return 22;
            if (s.contains("nfl")) return 23;
            return 24;
        }
        String l = (league != null ? league : "").toLowerCase(Locale.ROOT);
        if (l.contains("champions") || l.contains("libertadores") || l.contains("copa do mundo")
                || l.contains("world cup") || l.contains("eurocopa") || l.contains("copa america")
                || l.contains("copa américa") || l.contains("eliminat")) return 0;
        if (l.contains("la liga") || l.contains("laliga") || l.contains("espanhol")
                || l.contains("premier league") || l.contains("ingles") || l.contains("inglês")
                || l.contains("brasileir") || l.contains("série a") || l.contains("serie a betano")
                || l.contains("copa do brasil")) {
            if (!l.contains("série b") && !l.contains("serie b") && !l.contains("série c") && !l.contains("serie c")) {
                return 1;
            }
        }
        if (l.contains("serie a") || l.contains("italiano") || l.contains("bundesliga") || l.contains("alem")
                || l.contains("ligue 1") || l.contains("franc") || l.contains("europa league")
                || l.contains("sul-americana") || l.contains("sul americana") || l.contains("sudamericana")
                || l.contains("conference")) return 2;
        if (l.contains("portugal") || l.contains("portugu") || l.contains("eredivisie") || l.contains("holand")
                || l.contains("copa do rei") || l.contains("copa del rey") || l.contains("fa cup")
                || l.contains("supercopa") || l.contains("série b") || l.contains("serie b")
                || l.contains("paulist") || l.contains("carioca") || l.contains("mineiro") || l.contains("gauch")
                || l.contains("saudi") || l.contains("mls")) return 3;
        return 4;
    }

    private static int bigClubBoost(String home, String away) {
        String h = ((home != null ? home : "") + " " + (away != null ? away : "")).toLowerCase(Locale.ROOT);
        String[] giants = {
                "real madrid", "barcelona", "atletico madrid", "atlético de madrid", "atlético madrid",
                "flamengo", "palmeiras", "corinthians", "são paulo", "sao paulo", "botafogo", "fluminense",
                "vasco", "grêmio", "gremio", "internacional", "atlético-mg", "atletico-mg", "atletico mineiro",
                "cruzeiro", "santos", "manchester city", "arsenal", "liverpool", "chelsea", "manchester united",
                "tottenham", "bayern", "dortmund", "paris saint", "psg", "inter de mil", "internazionale",
                "ac milan", "milan", "juventus", "napoli", "benfica", "porto", "sporting",
                "boca juniors", "river plate", "brasil", "argentina", "espanha", "frança", "inglaterra", "portugal"
        };
        int hits = 0;
        for (String g : giants) {
            if (h.contains(g)) hits++;
        }
        if (hits >= 2) return 0; // clássico entre gigantes
        if (hits == 1) return 1; // jogo com 1 gigante
        return 2;
    }

}
