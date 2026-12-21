package app.surubim.player;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * SURUBIM Mobile - Central de Canais ao Vivo (Cinema OLED v2).
 * Arquitetura enxuta focada em busca instantânea, artes editoriais exclusivas
 * (BBB 27 + 6 Universos ao Vivo), EPG real e blindagem total do Perfil Kids.
 */
public class LiveTvHubActivity extends AppCompatActivity {

    // Paleta Cinema OLED SURUBIM
    private static final int C_BG          = Color.parseColor("#000000");
    private static final int C_SURFACE     = Color.parseColor("#0D0E13");
    private static final int C_CARD        = Color.parseColor("#12131A");
    private static final int C_STROKE      = Color.parseColor("#1EFFFFFF");
    private static final int C_GOLD        = Color.parseColor("#E5B853");
    private static final int C_GOLD_SOFT   = Color.parseColor("#28E5B853");
    private static final int C_GOLD_STROKE = Color.parseColor("#66E5B853");
    private static final int C_WHITE       = Color.WHITE;
    private static final int C_MUTED       = Color.parseColor("#A1ABC0");
    private static final int C_DIM         = Color.parseColor("#6B7489");
    private static final int C_LIVE        = Color.parseColor("#EF4444");
    private static final int C_LIVE_BG     = Color.parseColor("#2AEF4444");
    private static final int C_LIVE_STROKE = Color.parseColor("#66EF4444");

    private static final String PREF_LIVE_HUB = "surubim_live_hub_prefs";
    private static final String KEY_BBB27_REMIND = "bbb27_remind_enabled";
    private static final long HERO_AUTO_MS = 7000L;

    private static final String[] QUICK_SEARCH_CHIPS = new String[] {
            "Globo", "SporTV", "Premiere", "ESPN", "HBO", "Telecine", "CNN", "Discovery", "Kids"
    };

    private static final class HeroSlide {
        final boolean isBbb27;
        final String badge;
        final String title;
        final String subtitle;
        final String categoryKey;
        final int artworkRes;
        final ChannelGrouper.GroupedChannel channel;

        HeroSlide(boolean isBbb27, String badge, String title, String subtitle,
                  String categoryKey, int artworkRes, ChannelGrouper.GroupedChannel channel) {
            this.isBbb27 = isBbb27;
            this.badge = badge;
            this.title = title;
            this.subtitle = subtitle;
            this.categoryKey = categoryKey;
            this.artworkRes = artworkRes;
            this.channel = channel;
        }
    }

    private static final class BbbCamSpec {
        final String code;
        final String title;
        final String subtitle;
        final int artworkRes;

        BbbCamSpec(String code, String title, String subtitle, int artworkRes) {
            this.code = code;
            this.title = title;
            this.subtitle = subtitle;
            this.artworkRes = artworkRes;
        }
    }

    private static final class UniverseSpec {
        final String key;
        final String title;
        final String subtitle;
        final int artworkRes;
        final int accentColor;

        UniverseSpec(String key, String title, String subtitle, int artworkRes, int accentColor) {
            this.key = key;
            this.title = title;
            this.subtitle = subtitle;
            this.artworkRes = artworkRes;
            this.accentColor = accentColor;
        }
    }

    private static final BbbCamSpec[] BBB27_CAMS = new BbbCamSpec[] {
            new BbbCamSpec("CAM 01", "Casa Principal", "Sinal 24h · Sala e convivência", R.drawable.art_bbb27_sala),
            new BbbCamSpec("CAM 02", "Quarto do Líder", "Bastidores, alianças e estratégias", R.drawable.art_bbb27_lider),
            new BbbCamSpec("CAM 03", "Festa & Piscina", "Área externa e shows ao vivo", R.drawable.art_bbb27_festa),
            new BbbCamSpec("CAM 04", "Confessionário", "Paredão, votos e Raio-X", R.drawable.art_bbb27_confessionario)
    };

    private static final UniverseSpec[] UNIVERSES = new UniverseSpec[] {
            new UniverseSpec("esportes", "Esportes ao Vivo", "Futebol, lutas e torneios", R.drawable.art_live_esportes, Color.parseColor("#22C55E")),
            new UniverseSpec("cinema", "Cinema & Séries", "HBO, Telecine e sucessos", R.drawable.art_live_cinema, Color.parseColor("#E5B853")),
            new UniverseSpec("aberta", "TV Aberta", "Globo, SBT, Record e Band", R.drawable.art_live_tv_aberta, Color.parseColor("#38BDF8")),
            new UniverseSpec("noticias", "Notícias 24h", "Jornalismo ao vivo", R.drawable.art_live_noticias, Color.parseColor("#EF4444")),
            new UniverseSpec("docs", "Documentários", "Ciência, história e natureza", R.drawable.art_live_docs, Color.parseColor("#14B8A6")),
            new UniverseSpec("infantil", "Infantil & Família", "Desenhos e animações", R.drawable.art_live_kids, Color.parseColor("#A855F7"))
    };

    // Estado & UI
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean isDestroyedFlag = false;
    private float density = 1f;

    private ScrollView mainScroll;
    private LinearLayout contentContainer;
    private LinearLayout searchResultsContainer;
    private EditText searchInput;
    private TextView searchClearBtn;
    private TextView topCountPill;
    private ProgressBar loadingSpinner;
    private LinearLayout quickChipsRow;
    private String activeQuickChip = "";

    // Hero Views
    private FrameLayout heroCardRoot;
    private ImageView heroBackdropIv;
    private View heroLogoWrap;
    private ImageView heroLogoIv;
    private TextView heroLogoFallback;
    private TextView heroBadgeTv;
    private TextView heroTitleTv;
    private TextView heroSubTv;
    private TextView heroPrimaryBtn;
    private TextView heroSecondaryBtn;
    private LinearLayout heroDotsRow;
    private final List<HeroSlide> heroSlides = new ArrayList<>();
    private int currentHeroIdx = 0;
    private float heroTouchStartX = 0f;
    private float heroTouchStartY = 0f;
    private ObjectAnimator liveDotPulse;

    private final Runnable heroAutoTick = new Runnable() {
        @Override
        public void run() {
            if (isDestroyedFlag || heroSlides.size() <= 1) return;
            if (searchInput != null && !TextUtils.isEmpty(searchInput.getText())) {
                mainHandler.postDelayed(this, HERO_AUTO_MS);
                return;
            }
            bindHeroSlide((currentHeroIdx + 1) % heroSlides.size());
            mainHandler.postDelayed(this, HERO_AUTO_MS);
        }
    };

    // Dados carregados em background
    private List<ChannelGrouper.GroupedChannel> allGrouped = new ArrayList<>();
    private List<CatalogDb.Item> recentItems = new ArrayList<>();
    private List<CatalogDb.Item> favItems = new ArrayList<>();
    private List<CatalogDb.CategoryCount> rawCategories = new ArrayList<>();
    private final Map<String, List<ChannelGrouper.GroupedChannel>> buckets = new LinkedHashMap<>();
    private List<ChannelGrouper.GroupedChannel> realBbbChannels = new ArrayList<>();

    public static void open(Context ctx) {
        if (ctx == null) return;
        if (ProfileManager.isKidsMode(ctx)) {
            Toast.makeText(ctx, "Canais ao vivo indisponíveis no Perfil Kids.", Toast.LENGTH_SHORT).show();
            return;
        }
        ctx.startActivity(new Intent(ctx, LiveTvHubActivity.class));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (ProfileManager.isKidsMode(this)) {
            finish();
            return;
        }
        density = getResources().getDisplayMetrics().density;
        configureOledWindow();
        buildRootUi();
        loadLiveCatalogAsync();
        EpgHelper.ensureLoaded(() -> {
            if (isDestroyedFlag) return;
            mainHandler.post(() -> {
                if (!isDestroyedFlag && !allGrouped.isEmpty()) {
                    rebuildHeroAndContent();
                }
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ProfileManager.isKidsMode(this)) {
            finish();
            return;
        }
        startHeroTicker();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mainHandler.removeCallbacks(heroAutoTick);
    }

    @Override
    protected void onDestroy() {
        isDestroyedFlag = true;
        mainHandler.removeCallbacksAndMessages(null);
        if (liveDotPulse != null) {
            liveDotPulse.cancel();
            liveDotPulse = null;
        }
        super.onDestroy();
    }

    private void startHeroTicker() {
        mainHandler.removeCallbacks(heroAutoTick);
        if (heroSlides.size() > 1) {
            mainHandler.postDelayed(heroAutoTick, HERO_AUTO_MS);
        }
    }

    private void configureOledWindow() {
        Window w = getWindow();
        if (w == null) return;
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(C_BG);
        w.setNavigationBarColor(C_BG);
        WindowCompat.setDecorFitsSystemWindows(w, true);
        WindowInsetsControllerCompat ctrl = WindowCompat.getInsetsController(w, w.getDecorView());
        if (ctrl != null) {
            ctrl.setAppearanceLightStatusBars(false);
            ctrl.setAppearanceLightNavigationBars(false);
        }
    }

    private int dp(int v) {
        return Math.round(v * density);
    }

    private GradientDrawable roundBg(int fill, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(dp(radiusDp));
        gd.setColor(fill);
        if (strokeDp > 0 && strokeColor != 0) {
            gd.setStroke(dp(strokeDp), strokeColor);
        }
        return gd;
    }

    private Drawable rippleCard(int fill, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable content = roundBg(fill, radiusDp, strokeColor, strokeDp);
        if (Build.VERSION.SDK_INT >= 21) {
            return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#2AFFFFFF")), content, null);
        }
        return content;
    }

    private GradientDrawable ditheredGrad(GradientDrawable.Orientation o, int[] colors) {
        GradientDrawable g = new GradientDrawable(o, colors);
        g.setDither(true);
        return g;
    }

    private void attachPressScale(View v, float downScale) {
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(downScale).scaleY(downScale).setDuration(90).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(140)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
            return false;
        });
    }

    private void buildRootUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Cabeçalho limpo
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(14), dp(10), dp(14), dp(8));
        topBar.setBackgroundColor(C_BG);

        ImageView backBtn = new ImageView(this);
        backBtn.setImageResource(R.drawable.ic_back);
        backBtn.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        backBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        backBtn.setBackground(rippleCard(Color.TRANSPARENT, 20, 0, 0));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        backBtn.setLayoutParams(backLp);
        backBtn.setOnClickListener(v -> finish());
        topBar.addView(backBtn);

        ImageView brandLogo = new ImageView(this);
        brandLogo.setImageResource(R.drawable.logo_mark);
        brandLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        logoLp.setMargins(dp(4), 0, dp(8), 0);
        brandLogo.setLayoutParams(logoLp);
        topBar.addView(brandLogo);

        TextView titleTv = new TextView(this);
        titleTv.setText("Ao Vivo");
        titleTv.setTextColor(C_WHITE);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleTv.setTypeface(null, Typeface.BOLD);
        topBar.addView(titleTv);

        // Pill ao vivo discreta
        LinearLayout livePill = new LinearLayout(this);
        livePill.setOrientation(LinearLayout.HORIZONTAL);
        livePill.setGravity(Gravity.CENTER_VERTICAL);
        livePill.setPadding(dp(9), dp(4), dp(9), dp(4));
        livePill.setBackground(roundBg(C_LIVE_BG, 20, C_LIVE_STROKE, 1));
        LinearLayout.LayoutParams lpPill = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpPill.setMargins(dp(10), 0, 0, 0);
        livePill.setLayoutParams(lpPill);

        View pulseDot = new View(this);
        pulseDot.setBackground(roundBg(C_LIVE, 6, 0, 0));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dotLp.setMargins(0, 0, dp(6), 0);
        pulseDot.setLayoutParams(dotLp);
        livePill.addView(pulseDot);

        liveDotPulse = ObjectAnimator.ofFloat(pulseDot, "alpha", 1f, 0.25f, 1f);
        liveDotPulse.setDuration(1400);
        liveDotPulse.setRepeatCount(ValueAnimator.INFINITE);
        liveDotPulse.start();

        topCountPill = new TextView(this);
        topCountPill.setText("AO VIVO");
        topCountPill.setTextColor(Color.parseColor("#FCA5A5"));
        topCountPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        topCountPill.setTypeface(null, Typeface.BOLD);
        livePill.addView(topCountPill);
        topBar.addView(livePill);

        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        topBar.addView(spacer);

        // Atalho discreto para Central de Esportes no topo
        TextView sportsQuickBtn = new TextView(this);
        sportsQuickBtn.setText("Esportes ›");
        sportsQuickBtn.setTextColor(C_GOLD);
        sportsQuickBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sportsQuickBtn.setTypeface(null, Typeface.BOLD);
        sportsQuickBtn.setPadding(dp(11), dp(6), dp(11), dp(6));
        sportsQuickBtn.setBackground(rippleCard(C_GOLD_SOFT, 18, C_GOLD_STROKE, 1));
        sportsQuickBtn.setOnClickListener(v -> startActivity(new Intent(this, SportsHubActivity.class)));
        topBar.addView(sportsQuickBtn);

        root.addView(topBar);

        // 2. Barra de Busca Premium SEMPRE VISÍVEL (foco principal do usuário)
        LinearLayout searchDock = new LinearLayout(this);
        searchDock.setOrientation(LinearLayout.VERTICAL);
        searchDock.setBackgroundColor(C_BG);
        searchDock.setPadding(dp(16), dp(4), dp(16), dp(8));

        LinearLayout searchBox = new LinearLayout(this);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(dp(14), dp(4), dp(10), dp(4));
        searchBox.setBackground(roundBg(C_CARD, 24, Color.parseColor("#2BFFFFFF"), 1));
        searchBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        ImageView icSearch = new ImageView(this);
        icSearch.setImageResource(R.drawable.ic_search);
        icSearch.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
        icSearch.setLayoutParams(new LinearLayout.LayoutParams(dp(18), dp(18)));
        searchBox.addView(icSearch);

        searchInput = new EditText(this);
        searchInput.setHint("Pesquisar canal, jogo ou programa...");
        searchInput.setHintTextColor(C_DIM);
        searchInput.setTextColor(C_WHITE);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setPadding(dp(10), dp(6), dp(8), dp(6));
        searchInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        searchInput.setOnFocusChangeListener((v, hasFocus) ->
                searchBox.setBackground(roundBg(C_CARD, 24,
                        hasFocus ? C_GOLD_STROKE : Color.parseColor("#2BFFFFFF"), 1)));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                String q = s == null ? "" : s.toString();
                searchClearBtn.setVisibility(TextUtils.isEmpty(q) ? View.GONE : View.VISIBLE);
                if (!q.equalsIgnoreCase(activeQuickChip)) {
                    activeQuickChip = "";
                    refreshQuickChipsStyle();
                }
                renderSearchQuery(q);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchBox.addView(searchInput);

        searchClearBtn = new TextView(this);
        searchClearBtn.setText("✕");
        searchClearBtn.setTextColor(C_MUTED);
        searchClearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchClearBtn.setPadding(dp(10), dp(6), dp(8), dp(6));
        searchClearBtn.setVisibility(View.GONE);
        searchClearBtn.setOnClickListener(v -> {
            activeQuickChip = "";
            searchInput.setText("");
            searchInput.clearFocus();
            hideKeyboard();
            refreshQuickChipsStyle();
        });
        searchBox.addView(searchClearBtn);
        searchDock.addView(searchBox);

        // Chips de busca rápida 1-toque
        HorizontalScrollView chipsHs = new HorizontalScrollView(this);
        chipsHs.setHorizontalScrollBarEnabled(false);
        chipsHs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout.LayoutParams chipsHsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipsHsLp.topMargin = dp(10);
        chipsHs.setLayoutParams(chipsHsLp);

        quickChipsRow = new LinearLayout(this);
        quickChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (String term : QUICK_SEARCH_CHIPS) {
            TextView chip = new TextView(this);
            chip.setTag(term);
            chip.setText(term);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setTypeface(null, Typeface.BOLD);
            chip.setPadding(dp(13), dp(6), dp(13), dp(6));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMargins(0, 0, dp(8), 0);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(v -> {
                if (term.equalsIgnoreCase(activeQuickChip)) {
                    activeQuickChip = "";
                    searchInput.setText("");
                } else {
                    activeQuickChip = term;
                    searchInput.setText(term);
                    searchInput.setSelection(term.length());
                    hideKeyboard();
                }
                refreshQuickChipsStyle();
            });
            quickChipsRow.addView(chip);
        }
        refreshQuickChipsStyle();
        chipsHs.addView(quickChipsRow);
        searchDock.addView(chipsHs);
        root.addView(searchDock);

        // 3. Scroll principal
        mainScroll = new ScrollView(this);
        mainScroll.setFillViewport(true);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mainScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout scrollStack = new FrameLayout(this);
        scrollStack.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(0, dp(4), 0, dp(36));
        contentContainer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentContainer.addView(buildHeroSection());

        loadingSpinner = new ProgressBar(this);
        loadingSpinner.setIndeterminate(true);
        if (Build.VERSION.SDK_INT >= 21) {
            loadingSpinner.setIndeterminateTintList(ColorStateList.valueOf(C_GOLD));
        }
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        spLp.gravity = Gravity.CENTER_HORIZONTAL;
        spLp.topMargin = dp(24);
        loadingSpinner.setLayoutParams(spLp);
        contentContainer.addView(loadingSpinner);

        scrollStack.addView(contentContainer);

        searchResultsContainer = new LinearLayout(this);
        searchResultsContainer.setOrientation(LinearLayout.VERTICAL);
        searchResultsContainer.setPadding(dp(16), dp(6), dp(16), dp(36));
        searchResultsContainer.setVisibility(View.GONE);
        scrollStack.addView(searchResultsContainer);

        mainScroll.addView(scrollStack);
        root.addView(mainScroll);

        setContentView(root);
    }

    private void refreshQuickChipsStyle() {
        if (quickChipsRow == null) return;
        for (int i = 0; i < quickChipsRow.getChildCount(); i++) {
            View child = quickChipsRow.getChildAt(i);
            if (!(child instanceof TextView)) continue;
            TextView tv = (TextView) child;
            String tag = String.valueOf(tv.getTag());
            boolean sel = !TextUtils.isEmpty(activeQuickChip) && tag.equalsIgnoreCase(activeQuickChip);
            tv.setTextColor(sel ? Color.BLACK : Color.parseColor("#D5DCE8"));
            tv.setBackground(rippleCard(
                    sel ? C_GOLD : C_SURFACE,
                    18,
                    sel ? C_GOLD : C_STROKE,
                    1));
        }
    }

    private void hideKeyboard() {
        if (searchInput == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
    }

    // =========================================================================
    // HERO CINEMA EDITORIAL (Com arte real BBB 27 + artes de estúdio por universo)
    // =========================================================================

    private View buildHeroSection() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(16), dp(4), dp(16), dp(6));

        heroCardRoot = new FrameLayout(this);
        heroCardRoot.setBackground(roundBg(C_CARD, 22, Color.parseColor("#2AFFFFFF"), 1));
        if (Build.VERSION.SDK_INT >= 21) {
            heroCardRoot.setClipToOutline(true);
        }
        int heroH = dp(390);
        heroCardRoot.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heroH));

        // 1. Arte de fundo cinematográfica (real WebP)
        heroBackdropIv = new ImageView(this);
        heroBackdropIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        heroBackdropIv.setImageResource(R.drawable.art_hero_bbb27);
        heroBackdropIv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        heroCardRoot.addView(heroBackdropIv);

        // 2. Scrim cinema suave (topo leve + base OLED profunda para leitura perfeita)
        View topScrim = new View(this);
        topScrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                Color.parseColor("#99000000"), Color.parseColor("#00000000")
        }));
        topScrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(96), Gravity.TOP));
        heroCardRoot.addView(topScrim);

        View bottomScrim = new View(this);
        bottomScrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                Color.parseColor("#00000000"),
                Color.parseColor("#6606070B"),
                Color.parseColor("#E606070B"),
                Color.parseColor("#FF06070B")
        }));
        bottomScrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(245), Gravity.BOTTOM));
        heroCardRoot.addView(bottomScrim);

        // 3. Marca S no canto superior esquerdo
        ImageView heroS = new ImageView(this);
        heroS.setImageResource(R.drawable.logo_mark);
        heroS.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams hsLp = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.START);
        hsLp.setMargins(dp(16), dp(15), 0, 0);
        heroS.setLayoutParams(hsLp);
        heroCardRoot.addView(heroS);

        // 4. Selo no canto superior direito
        heroBadgeTv = new TextView(this);
        heroBadgeTv.setText("EXCLUSIVO · EM BREVE");
        heroBadgeTv.setTextColor(C_GOLD);
        heroBadgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        heroBadgeTv.setTypeface(null, Typeface.BOLD);
        heroBadgeTv.setPadding(dp(11), dp(5), dp(11), dp(5));
        heroBadgeTv.setBackground(roundBg(Color.parseColor("#B30B0C12"), 18, C_GOLD_STROKE, 1));
        FrameLayout.LayoutParams hbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        hbLp.setMargins(0, dp(14), dp(14), 0);
        heroBadgeTv.setLayoutParams(hbLp);
        heroCardRoot.addView(heroBadgeTv);

        // 5. Cápsula do logo do canal (só aparece em slides de canais reais; oculta no BBB 27 para a arte brilhar)
        FrameLayout logoBox = new FrameLayout(this);
        logoBox.setBackground(roundBg(Color.parseColor("#CC11131A"), 18, Color.parseColor("#38FFFFFF"), 1));
        logoBox.setPadding(dp(10), dp(10), dp(10), dp(10));
        FrameLayout.LayoutParams lbLp = new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.TOP | Gravity.START);
        lbLp.setMargins(dp(16), dp(56), 0, 0);
        logoBox.setLayoutParams(lbLp);
        logoBox.setVisibility(View.GONE);
        heroLogoWrap = logoBox;

        heroLogoIv = new ImageView(this);
        heroLogoIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        heroLogoIv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        logoBox.addView(heroLogoIv);

        heroLogoFallback = new TextView(this);
        heroLogoFallback.setGravity(Gravity.CENTER);
        heroLogoFallback.setTextColor(C_GOLD);
        heroLogoFallback.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        heroLogoFallback.setTypeface(null, Typeface.BOLD);
        heroLogoFallback.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        logoBox.addView(heroLogoFallback);
        heroCardRoot.addView(logoBox);

        // 6. Bloco editorial na base
        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        infoCol.setPadding(dp(18), 0, dp(18), dp(18));
        infoCol.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        heroTitleTv = new TextView(this);
        heroTitleTv.setText("BBB 27");
        heroTitleTv.setTextColor(C_WHITE);
        heroTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        heroTitleTv.setTypeface(null, Typeface.BOLD);
        heroTitleTv.setMaxLines(1);
        heroTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        heroTitleTv.setShadowLayer(8f, 0f, 2f, Color.BLACK);
        infoCol.addView(heroTitleTv);

        heroSubTv = new TextView(this);
        heroSubTv.setText("A casa mais vigiada · Câmeras 24h exclusivas");
        heroSubTv.setTextColor(Color.parseColor("#D5DCE8"));
        heroSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        heroSubTv.setMaxLines(1);
        heroSubTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(3);
        subLp.bottomMargin = dp(14);
        heroSubTv.setLayoutParams(subLp);
        infoCol.addView(heroSubTv);

        // Botões lado a lado elegantes (compacto, não ocupa metade do card)
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        heroPrimaryBtn = new TextView(this);
        heroPrimaryBtn.setText("Lembrar estreia");
        heroPrimaryBtn.setTextColor(Color.BLACK);
        heroPrimaryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        heroPrimaryBtn.setTypeface(null, Typeface.BOLD);
        heroPrimaryBtn.setGravity(Gravity.CENTER);
        heroPrimaryBtn.setBackground(rippleCard(C_GOLD, 12, 0, 0));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, dp(44), 1.15f);
        pLp.rightMargin = dp(8);
        heroPrimaryBtn.setLayoutParams(pLp);
        heroPrimaryBtn.setOnClickListener(v -> onHeroPrimaryClick());
        attachPressScale(heroPrimaryBtn, 0.97f);
        btnRow.addView(heroPrimaryBtn);

        heroSecondaryBtn = new TextView(this);
        heroSecondaryBtn.setText("Câmeras 24h");
        heroSecondaryBtn.setTextColor(C_WHITE);
        heroSecondaryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        heroSecondaryBtn.setTypeface(null, Typeface.BOLD);
        heroSecondaryBtn.setGravity(Gravity.CENTER);
        heroSecondaryBtn.setBackground(rippleCard(Color.parseColor("#B3161822"), 12, Color.parseColor("#38FFFFFF"), 1));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, dp(44), 0.85f);
        heroSecondaryBtn.setLayoutParams(sLp);
        heroSecondaryBtn.setOnClickListener(v -> onHeroSecondaryClick());
        attachPressScale(heroSecondaryBtn, 0.97f);
        btnRow.addView(heroSecondaryBtn);

        infoCol.addView(btnRow);
        heroCardRoot.addView(infoCol);

        // Swipe horizontal no Hero
        heroCardRoot.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    heroTouchStartX = ev.getX();
                    heroTouchStartY = ev.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                    float dx = ev.getX() - heroTouchStartX;
                    float dy = ev.getY() - heroTouchStartY;
                    if (Math.abs(dx) > dp(42) && Math.abs(dx) > Math.abs(dy) && heroSlides.size() > 1) {
                        int next = dx < 0
                                ? (currentHeroIdx + 1) % heroSlides.size()
                                : (currentHeroIdx - 1 + heroSlides.size()) % heroSlides.size();
                        bindHeroSlide(next);
                        startHeroTicker();
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        });

        wrap.addView(heroCardRoot);

        heroDotsRow = new LinearLayout(this);
        heroDotsRow.setOrientation(LinearLayout.HORIZONTAL);
        heroDotsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dotsLp.topMargin = dp(10);
        heroDotsRow.setLayoutParams(dotsLp);
        wrap.addView(heroDotsRow);

        return wrap;
    }

    // =========================================================================
    // CARREGAMENTO ASSÍNCRONO E CLASSIFICAÇÃO RIGOROSA (SEM BUG RELIGIOSO)
    // =========================================================================

    private void loadLiveCatalogAsync() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(getApplicationContext());
            List<CatalogDb.Item> rawLive = db.queryPage(0, null, 2000, 0);
            List<CatalogDb.Item> safeLive = new ArrayList<>();
            for (CatalogDb.Item it : rawLive) {
                if (it == null) continue;
                if (AdultContentFilter.isAdultItem(it)) continue;
                safeLive.add(it);
            }
            List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(safeLive);
            List<CatalogDb.CategoryCount> cats = db.getLiveCategoryCounts();
            List<CatalogDb.CategoryCount> safeCats = new ArrayList<>();
            for (CatalogDb.CategoryCount cc : cats) {
                if (cc == null || TextUtils.isEmpty(cc.name)) continue;
                if (AdultContentFilter.isAdultGroup(cc.name)) continue;
                safeCats.add(cc);
            }

            List<CatalogDb.Item> recents = new ArrayList<>();
            for (CatalogDb.Item it : db.getLiveRecent(12)) {
                if (it != null && !AdultContentFilter.isAdultItem(it)) recents.add(it);
            }
            List<CatalogDb.Item> favs = new ArrayList<>();
            for (CatalogDb.Item it : db.getFavoritesByType(0)) {
                if (it != null && !AdultContentFilter.isAdultItem(it)) favs.add(it);
            }

            List<ChannelGrouper.GroupedChannel> bbbFound = findRealBbbChannels(grouped);
            Map<String, List<ChannelGrouper.GroupedChannel>> map = categorizeChannels(grouped);

            mainHandler.post(() -> {
                if (isDestroyedFlag) return;
                allGrouped = grouped;
                rawCategories = safeCats;
                recentItems = recents;
                favItems = favs;
                realBbbChannels = bbbFound;
                buckets.clear();
                buckets.putAll(map);

                if (loadingSpinner != null) loadingSpinner.setVisibility(View.GONE);
                if (topCountPill != null) {
                    topCountPill.setText(allGrouped.size() + " CANAIS");
                }
                if (searchInput != null) {
                    searchInput.setHint("Pesquisar entre " + allGrouped.size() + " canais ao vivo...");
                }
                rebuildHeroAndContent();
                startHeroTicker();
            });
        });
    }

    private static String gcLogo(ChannelGrouper.GroupedChannel gc) {
        return (gc != null && gc.primary != null && gc.primary.logo != null) ? gc.primary.logo : "";
    }

    private static String gcGroup(ChannelGrouper.GroupedChannel gc) {
        return (gc != null && gc.primary != null && gc.primary.grp != null) ? gc.primary.grp : "";
    }

    private static String norm(String raw) {
        if (raw == null) return "";
        String n = Normalizer.normalize(raw, Normalizer.Form.NFD);
        n = n.replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return n.toLowerCase(Locale.ROOT).trim();
    }

    private static boolean hasValidLogo(String logo) {
        if (TextUtils.isEmpty(logo)) return false;
        String l = logo.trim().toLowerCase(Locale.ROOT);
        return l.startsWith("http://") || l.startsWith("https://");
    }

    private static boolean isReligiousOrLocalNoise(String n, String g) {
        return containsAny(n, "igreja", "universal do reino", "tv aparecida", "cancao nova",
                "novo tempo", "rede vida", "rit tv", "evangelizar", "gospel", "boas novas",
                "pai eterno", "seculo 21", "rede familia", "tv verdade", "tv mundial",
                "tv camara", "tv senado", "tv justica", "polishop", "shoptime")
                || containsAny(g, "religios", "gospel", "igreja", "radio", "24h");
    }

    private List<ChannelGrouper.GroupedChannel> findRealBbbChannels(List<ChannelGrouper.GroupedChannel> all) {
        List<ChannelGrouper.GroupedChannel> out = new ArrayList<>();
        for (ChannelGrouper.GroupedChannel gc : all) {
            String n = norm(gc.displayName);
            String g = norm(gcGroup(gc));
            if (n.contains("bbb 27") || n.contains("bbb27") || n.contains("big brother brasil 27")
                    || g.contains("bbb 27") || g.contains("bbb27")) {
                out.add(gc);
            }
        }
        return out;
    }

    private Map<String, List<ChannelGrouper.GroupedChannel>> categorizeChannels(List<ChannelGrouper.GroupedChannel> all) {
        Map<String, List<ChannelGrouper.GroupedChannel>> map = new LinkedHashMap<>();
        map.put("esportes", new ArrayList<>());
        map.put("cinema", new ArrayList<>());
        map.put("aberta", new ArrayList<>());
        map.put("noticias", new ArrayList<>());
        map.put("docs", new ArrayList<>());
        map.put("infantil", new ArrayList<>());

        for (ChannelGrouper.GroupedChannel gc : all) {
            String n = norm(gc.displayName);
            String g = norm(gcGroup(gc));
            if (n.contains("bbb") || g.contains("bbb")) continue;

            if (containsAny(g, "esport", "sport", "futebol", "premiere", "combate", "dazn", "nba", "nfl", "ufc", "ppv")
                    || containsAny(n, "sportv", "espn", "premiere", "combate", "caze", "bandsports",
                    "nosso futebol", "paramount+", "tnt sports", "fox sports", "goat", "sport ")) {
                map.get("esportes").add(gc);
            } else if (containsAny(g, "noticia", "news", "jornal")
                    || containsAny(n, "globonews", "cnn", "jovem pan", "bandnews", "record news", "bbc news", "bloomberg", "cnbc")) {
                map.get("noticias").add(gc);
            } else if (containsAny(g, "infantil", "kids", "desenho", "crianca")
                    || containsAny(n, "cartoon", "discovery kids", "gloob", "disney", "nickelodeon", "nick jr", "tooncast", "dreamworks", "baby tv")) {
                map.get("infantil").add(gc);
            } else if (containsAny(g, "document", "conhecimento", "ciencia", "natureza", "historia")
                    || containsAny(n, "discovery", "national geographic", "nat geo", "history", "animal planet", "h&h", "arte 1", "arte1", "curta", "smithsonian")) {
                map.get("docs").add(gc);
            } else if (!isReligiousOrLocalNoise(n, g) && (
                    containsAny(g, "filme", "cinema", "serie", "telecine", "hbo", "paramount", "star")
                    || containsAny(n, "hbo", "telecine", "megapix", "cinemax", "tnt ", "tnt novelas",
                    "tnt series", "space", "warner", "axn", "sony channel", "sony movies", "star channel",
                    "fx ", "amc", "studio universal", "universal tv", "universal premiere", "usa network",
                    "syfy", "paramount network", "tc action", "tc premium", "tc pipoca", "tc fun", "tc touch", "tc cult"))) {
                map.get("cinema").add(gc);
            } else if (!isReligiousOrLocalNoise(n, g) && (
                    containsAny(g, "aberta", "abertos", "globo", "sbt", "record", "band", "variedad", "entretenimento")
                    || containsAny(n, "globo", "sbt", "record", "band ", "redetv", "cultura", "multishow", "gnt", "viva", "mtv", "comedy central"))) {
                map.get("aberta").add(gc);
            }
        }

        // Ordena cada universo priorizando canais com logo válido + EPG ativo
        Comparator<ChannelGrouper.GroupedChannel> qualitySort = (a, b) -> {
            int sa = scoreChannel(a);
            int sb = scoreChannel(b);
            if (sb != sa) return Integer.compare(sb, sa);
            return a.displayName.compareToIgnoreCase(b.displayName);
        };
        for (List<ChannelGrouper.GroupedChannel> lst : map.values()) {
            Collections.sort(lst, qualitySort);
        }
        return map;
    }

    private int scoreChannel(ChannelGrouper.GroupedChannel gc) {
        int s = 0;
        if (hasValidLogo(gcLogo(gc))) s += 50;
        if (EpgHelper.getNowInfo(gc.displayName) != null) s += 35;
        String n = norm(gc.displayName);
        if (containsAny(n, "globo", "sportv", "premiere", "espn", "hbo", "telecine", "cnn", "globonews", "discovery", "tnt", "multishow", "sbt", "record")) {
            s += 25;
        }
        if (gc.qualLabels != null && gc.qualLabels.length > 1) s += 5;
        return s;
    }

    private static boolean containsAny(String hay, String... needles) {
        if (TextUtils.isEmpty(hay)) return false;
        for (String nd : needles) {
            if (hay.contains(nd)) return true;
        }
        return false;
    }

    // =========================================================================
    // RENDERIZAÇÃO DO HERO + CONTEÚDO ENXUTO E CURADO
    // =========================================================================

    private void rebuildHeroAndContent() {
        buildHeroSlidesData();
        if (!heroSlides.isEmpty()) {
            bindHeroSlide(Math.min(currentHeroIdx, heroSlides.size() - 1));
        }
        renderCuratedSections();
    }

    private void buildHeroSlidesData() {
        heroSlides.clear();

        // Slide 1: SEMPRE BBB 27 com arte exclusiva real
        boolean unlocked = !realBbbChannels.isEmpty();
        heroSlides.add(new HeroSlide(
                true,
                unlocked ? "● AO VIVO · BBB 27" : "EXCLUSIVO · EM BREVE",
                "BBB 27",
                unlocked ? "Câmeras 24h liberadas · Acompanhe a casa agora"
                        : "A casa mais vigiada · Câmeras 24h exclusivas",
                "bbb27",
                R.drawable.art_hero_bbb27,
                unlocked ? realBbbChannels.get(0) : null
        ));

        // Slides 2 a 4: 1 destaque real premium de Esportes, Cinema e TV Aberta/Notícias
        addHeroFromBucket("esportes", "● AO VIVO · ESPORTES", R.drawable.art_live_esportes);
        addHeroFromBucket("cinema", "● AO VIVO · CINEMA & SÉRIES", R.drawable.art_live_cinema);
        addHeroFromBucket("aberta", "● AO VIVO · TV ABERTA", R.drawable.art_live_tv_aberta);
        if (heroSlides.size() < 4) {
            addHeroFromBucket("noticias", "● AO VIVO · NOTÍCIAS 24H", R.drawable.art_live_noticias);
        }
    }

    private void addHeroFromBucket(String key, String badge, int artworkRes) {
        List<ChannelGrouper.GroupedChannel> list = buckets.get(key);
        if (list == null || list.isEmpty()) return;
        ChannelGrouper.GroupedChannel best = list.get(0);
        EpgHelper.NowInfo epg = EpgHelper.getNowInfo(best.displayName);
        String sub = (epg != null && !TextUtils.isEmpty(epg.title))
                ? "Agora: " + epg.title
                : prettyUniverseName(key) + " · Transmissão ao vivo";
        heroSlides.add(new HeroSlide(false, badge, best.displayName, sub, key, artworkRes, best));
    }

    private void bindHeroSlide(int idx) {
        if (idx < 0 || idx >= heroSlides.size()) return;
        currentHeroIdx = idx;
        HeroSlide s = heroSlides.get(idx);

        heroBackdropIv.setImageResource(s.artworkRes);
        heroBadgeTv.setText(s.badge);
        heroTitleTv.setText(s.title);
        heroSubTv.setText(s.subtitle);

        if (s.isBbb27) {
            heroLogoWrap.setVisibility(View.GONE);
            boolean unlocked = s.channel != null;
            heroBadgeTv.setTextColor(unlocked ? Color.parseColor("#FCA5A5") : C_GOLD);
            heroBadgeTv.setBackground(roundBg(
                    Color.parseColor("#CC0A0B10"), 18,
                    unlocked ? C_LIVE_STROKE : C_GOLD_STROKE, 1));
            if (unlocked) {
                heroPrimaryBtn.setText("▶ Assistir BBB 27");
            } else {
                heroPrimaryBtn.setText(isBbbReminded() ? "✓ Lembrete ativo" : "Lembrar estreia");
            }
            heroSecondaryBtn.setText("Câmeras 24h");
        } else {
            heroBadgeTv.setTextColor(Color.parseColor("#FCA5A5"));
            heroBadgeTv.setBackground(roundBg(Color.parseColor("#CC0A0B10"), 18, C_LIVE_STROKE, 1));
            heroPrimaryBtn.setText("▶ Assistir agora");
            heroSecondaryBtn.setText("+ Favoritar");

            if (s.channel != null && hasValidLogo(gcLogo(s.channel))) {
                heroLogoWrap.setVisibility(View.VISIBLE);
                heroLogoIv.setVisibility(View.VISIBLE);
                heroLogoFallback.setVisibility(View.GONE);
                ImageLoader.get(this).load(gcLogo(s.channel), heroLogoIv);
            } else {
                heroLogoWrap.setVisibility(View.GONE);
            }
        }

        // Indicadores (bolinhas)
        heroDotsRow.removeAllViews();
        for (int i = 0; i < heroSlides.size(); i++) {
            final int target = i;
            View dot = new View(this);
            boolean active = (i == idx);
            dot.setBackground(roundBg(active ? C_GOLD : Color.parseColor("#44FFFFFF"), 4, 0, 0));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    active ? dp(22) : dp(6), dp(5));
            dlp.setMargins(dp(3), 0, dp(3), 0);
            dot.setLayoutParams(dlp);
            dot.setOnClickListener(v -> {
                bindHeroSlide(target);
                startHeroTicker();
            });
            heroDotsRow.addView(dot);
        }
    }

    private void onHeroPrimaryClick() {
        if (currentHeroIdx < 0 || currentHeroIdx >= heroSlides.size()) return;
        HeroSlide s = heroSlides.get(currentHeroIdx);
        if (s.isBbb27) {
            if (s.channel != null) {
                playGroupedChannel(s.channel);
            } else {
                boolean next = !isBbbReminded();
                setBbbReminded(next);
                bindHeroSlide(currentHeroIdx);
                Toast.makeText(this,
                        next ? "Lembrete ativado para a estreia do BBB 27."
                                : "Lembrete do BBB 27 desativado.",
                        Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (s.channel != null) playGroupedChannel(s.channel);
    }

    private void onHeroSecondaryClick() {
        if (currentHeroIdx < 0 || currentHeroIdx >= heroSlides.size()) return;
        HeroSlide s = heroSlides.get(currentHeroIdx);
        if (s.isBbb27) {
            showBbb27ComingSoonSheet(BBB27_CAMS[0]);
            return;
        }
        if (s.channel != null && s.channel.primary != null) {
            final CatalogDb.Item primary = s.channel.primary;
            AppExecutors.io(() -> {
                boolean added = CatalogDb.get(getApplicationContext()).toggleFavorite(primary);
                mainHandler.post(() -> {
                    if (isDestroyedFlag) return;
                    Toast.makeText(this,
                            added ? "Adicionado aos favoritos ao vivo." : "Removido dos favoritos.",
                            Toast.LENGTH_SHORT).show();
                });
            });
        }
    }

    private boolean isBbbReminded() {
        return getSharedPreferences(PREF_LIVE_HUB, MODE_PRIVATE).getBoolean(KEY_BBB27_REMIND, false);
    }

    private void setBbbReminded(boolean on) {
        getSharedPreferences(PREF_LIVE_HUB, MODE_PRIVATE).edit().putBoolean(KEY_BBB27_REMIND, on).apply();
    }

    private void renderCuratedSections() {
        while (contentContainer.getChildCount() > 1) {
            contentContainer.removeViewAt(1);
        }

        // 1. BBB 27 · Câmeras 24h (4 câmeras com artes reais exclusivas)
        contentContainer.addView(buildBbb27Rail());

        // 2. Continuar na TV (só aparece se houver recentes ou favoritos)
        if (!recentItems.isEmpty() || !favItems.isEmpty()) {
            contentContainer.addView(buildRecentAndFavRail());
        }

        // 3. Explorar por Universo (Grade visual 2 colunas com 6 artes cinematográficas)
        contentContainer.addView(buildUniversesGrid());

        // 4. Agora no Ar · Destaques (1 fileira curada apenas com os melhores canais com logo/EPG)
        List<ChannelGrouper.GroupedChannel> featuredNow = buildCuratedNowPlayingList();
        if (!featuredNow.isEmpty()) {
            contentContainer.addView(buildNowPlayingRail(featuredNow));
        }

        // 5. Rodapé discreto para navegar nas categorias brutas se quiser
        if (!rawCategories.isEmpty()) {
            contentContainer.addView(buildAllRawCategoriesFooter());
        }
    }

    private List<ChannelGrouper.GroupedChannel> buildCuratedNowPlayingList() {
        List<ChannelGrouper.GroupedChannel> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String[] order = new String[] { "aberta", "esportes", "cinema", "noticias", "docs" };
        // Pega os top 3 de cada universo que tenham logo válido ou EPG ativo
        for (String key : order) {
            List<ChannelGrouper.GroupedChannel> list = buckets.get(key);
            if (list == null) continue;
            int picked = 0;
            for (ChannelGrouper.GroupedChannel gc : list) {
                if (picked >= 3) break;
                if (!hasValidLogo(gcLogo(gc)) && EpgHelper.getNowInfo(gc.displayName) == null) continue;
                String k = norm(gc.displayName);
                if (seen.add(k)) {
                    out.add(gc);
                    picked++;
                }
            }
        }
        return out;
    }

    private LinearLayout makeSectionHeader(String title, String badgeText, String actionText, View.OnClickListener actionClick) {
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(16), dp(18), dp(16), dp(10));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(C_WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tv.setTypeface(null, Typeface.BOLD);
        hdr.addView(tv);

        if (!TextUtils.isEmpty(badgeText)) {
            TextView badge = new TextView(this);
            badge.setText(badgeText);
            badge.setTextColor(C_GOLD);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setPadding(dp(7), dp(3), dp(7), dp(3));
            badge.setBackground(roundBg(C_GOLD_SOFT, 10, C_GOLD_STROKE, 1));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = dp(8);
            badge.setLayoutParams(blp);
            hdr.addView(badge);
        }

        View sp = new View(this);
        sp.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        hdr.addView(sp);

        if (!TextUtils.isEmpty(actionText) && actionClick != null) {
            TextView act = new TextView(this);
            act.setText(actionText);
            act.setTextColor(C_GOLD);
            act.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            act.setTypeface(null, Typeface.BOLD);
            act.setPadding(dp(8), dp(4), dp(2), dp(4));
            act.setOnClickListener(actionClick);
            hdr.addView(act);
        }
        return hdr;
    }

    private HorizontalScrollView makeHScrollRow(LinearLayout rowOut) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rowOut.setOrientation(LinearLayout.HORIZONTAL);
        rowOut.setPadding(dp(16), 0, dp(16), dp(4));
        hs.addView(rowOut);
        return hs;
    }

    // =========================================================================
    // SEÇÃO 1: BBB 27 · CÂMERAS 24H (Com 4 artes cinematográficas reais)
    // =========================================================================

    private View buildBbb27Rail() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);

        boolean unlocked = !realBbbChannels.isEmpty();
        sec.addView(makeSectionHeader(
                "BBB 27 · Câmeras 24h",
                unlocked ? "AO VIVO" : "EM BREVE",
                "Sobre ›",
                v -> showBbb27ComingSoonSheet(BBB27_CAMS[0])
        ));

        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < BBB27_CAMS.length; i++) {
            final BbbCamSpec cam = BBB27_CAMS[i];
            final ChannelGrouper.GroupedChannel realCam = (i < realBbbChannels.size()) ? realBbbChannels.get(i) : null;

            FrameLayout card = new FrameLayout(this);
            card.setBackground(roundBg(C_CARD, 16, Color.parseColor("#2EFFFFFF"), 1));
            if (Build.VERSION.SDK_INT >= 21) card.setClipToOutline(true);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(236), dp(136));
            clp.rightMargin = dp(12);
            card.setLayoutParams(clp);

            // Arte real da câmera
            ImageView artIv = new ImageView(this);
            artIv.setImageResource(cam.artworkRes);
            artIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            artIv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            card.addView(artIv);

            // Scrim elegante para leitura
            View scrim = new View(this);
            scrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                    Color.parseColor("#55000000"),
                    Color.parseColor("#18000000"),
                    Color.parseColor("#DF06070B")
            }));
            scrim.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            card.addView(scrim);

            // Selo CAM 01
            TextView codePill = new TextView(this);
            codePill.setText(cam.code);
            codePill.setTextColor(C_WHITE);
            codePill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            codePill.setTypeface(null, Typeface.BOLD);
            codePill.setPadding(dp(8), dp(3), dp(8), dp(3));
            codePill.setBackground(roundBg(Color.parseColor("#B30B0C12"), 10, Color.parseColor("#35FFFFFF"), 1));
            FrameLayout.LayoutParams cpLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
            cpLp.setMargins(dp(10), dp(10), 0, 0);
            codePill.setLayoutParams(cpLp);
            card.addView(codePill);

            // Cadeado / Ao vivo
            LinearLayout statePill = new LinearLayout(this);
            statePill.setOrientation(LinearLayout.HORIZONTAL);
            statePill.setGravity(Gravity.CENTER_VERTICAL);
            statePill.setPadding(dp(8), dp(3), dp(8), dp(3));
            statePill.setBackground(roundBg(
                    Color.parseColor("#B30B0C12"), 10,
                    realCam != null ? C_LIVE_STROKE : C_GOLD_STROKE, 1));
            FrameLayout.LayoutParams stLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            stLp.setMargins(0, dp(10), dp(10), 0);
            statePill.setLayoutParams(stLp);

            if (realCam == null) {
                ImageView lockIv = new ImageView(this);
                lockIv.setImageResource(R.drawable.ic_lock_minimal);
                lockIv.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
                LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(dp(11), dp(11));
                lLp.rightMargin = dp(4);
                lockIv.setLayoutParams(lLp);
                statePill.addView(lockIv);
            }

            TextView stTv = new TextView(this);
            stTv.setText(realCam != null ? "● AO VIVO" : "Em breve");
            stTv.setTextColor(realCam != null ? Color.parseColor("#FCA5A5") : C_GOLD);
            stTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            stTv.setTypeface(null, Typeface.BOLD);
            statePill.addView(stTv);
            card.addView(statePill);

            // Título + descrição na base
            LinearLayout bottom = new LinearLayout(this);
            bottom.setOrientation(LinearLayout.VERTICAL);
            bottom.setPadding(dp(12), 0, dp(12), dp(10));
            bottom.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            TextView tTv = new TextView(this);
            tTv.setText(cam.title);
            tTv.setTextColor(C_WHITE);
            tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tTv.setTypeface(null, Typeface.BOLD);
            tTv.setMaxLines(1);
            tTv.setEllipsize(TextUtils.TruncateAt.END);
            bottom.addView(tTv);

            TextView sTv = new TextView(this);
            sTv.setText(cam.subtitle);
            sTv.setTextColor(Color.parseColor("#CBD5E1"));
            sTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            sTv.setMaxLines(1);
            sTv.setEllipsize(TextUtils.TruncateAt.END);
            bottom.addView(sTv);

            card.addView(bottom);

            card.setOnClickListener(v -> {
                if (realCam != null) {
                    playGroupedChannel(realCam);
                } else {
                    showBbb27ComingSoonSheet(cam);
                }
            });
            attachPressScale(card, 0.96f);
            row.addView(card);
        }

        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // =========================================================================
    // SEÇÃO 2: CONTINUAR NA TV (Compacto, só aparece se houver histórico/favoritos)
    // =========================================================================

    private View buildRecentAndFavRail() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeSectionHeader("Continuar na TV", null, null, null));

        List<CatalogDb.Item> merged = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (CatalogDb.Item it : recentItems) {
            if (it != null && it.url != null && seen.add(it.url)) merged.add(it);
        }
        for (CatalogDb.Item it : favItems) {
            if (it != null && it.url != null && seen.add(it.url)) merged.add(it);
        }

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(10, merged.size());
        for (int i = 0; i < limit; i++) {
            final CatalogDb.Item it = merged.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(10), dp(10), dp(14), dp(10));
            card.setBackground(rippleCard(C_CARD, 14, C_STROKE, 1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(198), dp(62));
            lp.rightMargin = dp(10);
            card.setLayoutParams(lp);

            card.addView(makeLogoBadge(it.logo, it.name, 40, C_GOLD));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.leftMargin = dp(10);
            col.setLayoutParams(clp);

            TextView name = new TextView(this);
            name.setText(it.name);
            name.setTextColor(C_WHITE);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            name.setTypeface(null, Typeface.BOLD);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(name);

            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(it.name);
            TextView sub = new TextView(this);
            sub.setText(epg != null && !TextUtils.isEmpty(epg.title) ? epg.title : "Ao vivo");
            sub.setTextColor(C_MUTED);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sub);

            card.addView(col);
            card.setOnClickListener(v -> playRawItem(it));
            attachPressScale(card, 0.97f);
            row.addView(card);
        }

        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // =========================================================================
    // SEÇÃO 3: EXPLORAR POR UNIVERSO (Grade 2 colunas com 6 artes exclusivas)
    // =========================================================================

    private View buildUniversesGrid() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeSectionHeader("Explorar por Universo", null, null, null));

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(16), 0, dp(16), dp(4));

        for (int i = 0; i < UNIVERSES.length; i += 2) {
            LinearLayout pair = new LinearLayout(this);
            pair.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.bottomMargin = dp(10);
            pair.setLayoutParams(plp);

            pair.addView(makeUniverseCard(UNIVERSES[i], true));
            if (i + 1 < UNIVERSES.length) {
                pair.addView(makeUniverseCard(UNIVERSES[i + 1], false));
            } else {
                View empty = new View(this);
                empty.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
                pair.addView(empty);
            }
            grid.addView(pair);
        }

        sec.addView(grid);
        return sec;
    }

    private View makeUniverseCard(UniverseSpec spec, boolean isLeft) {
        List<ChannelGrouper.GroupedChannel> list = buckets.get(spec.key);
        int count = list == null ? 0 : list.size();

        FrameLayout card = new FrameLayout(this);
        card.setBackground(roundBg(C_CARD, 16, Color.parseColor("#28FFFFFF"), 1));
        if (Build.VERSION.SDK_INT >= 21) card.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(112), 1f);
        if (isLeft) lp.rightMargin = dp(10);
        card.setLayoutParams(lp);

        // Arte exclusiva do universo
        ImageView art = new ImageView(this);
        art.setImageResource(spec.artworkRes);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(art);

        // Scrim cinematográfico
        View scrim = new View(this);
        scrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                Color.parseColor("#33000000"),
                Color.parseColor("#6605060A"),
                Color.parseColor("#E805060A")
        }));
        scrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(scrim);

        // Contador discreto no topo direito
        if (count > 0) {
            TextView cnt = new TextView(this);
            cnt.setText(String.valueOf(count));
            cnt.setTextColor(C_WHITE);
            cnt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            cnt.setTypeface(null, Typeface.BOLD);
            cnt.setPadding(dp(7), dp(2), dp(7), dp(2));
            cnt.setBackground(roundBg(Color.parseColor("#99000000"), 10, Color.parseColor("#33FFFFFF"), 1));
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            clp.setMargins(0, dp(9), dp(9), 0);
            cnt.setLayoutParams(clp);
            card.addView(cnt);
        }

        // Texto na base com linha de cor sutil
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(12), 0, dp(12), dp(10));
        bottom.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        View accentBar = new View(this);
        accentBar.setBackground(roundBg(spec.accentColor, 2, 0, 0));
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(dp(20), dp(3));
        abLp.bottomMargin = dp(5);
        accentBar.setLayoutParams(abLp);
        bottom.addView(accentBar);

        TextView title = new TextView(this);
        title.setText(spec.title);
        title.setTextColor(C_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        title.setTypeface(null, Typeface.BOLD);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        bottom.addView(title);

        TextView sub = new TextView(this);
        sub.setText(spec.subtitle);
        sub.setTextColor(Color.parseColor("#CBD5E1"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        bottom.addView(sub);

        card.addView(bottom);

        card.setOnClickListener(v -> {
            if ("esportes".equals(spec.key) && (list == null || list.isEmpty())) {
                startActivity(new Intent(this, SportsHubActivity.class));
            } else {
                showCategorySheet(spec.title, list != null ? list : new ArrayList<>(), spec.artworkRes);
            }
        });
        attachPressScale(card, 0.96f);
        return card;
    }

    // =========================================================================
    // SEÇÃO 4: AGORA NO AR · DESTAQUES (1 única fileira curada, limpa e com EPG)
    // =========================================================================

    private View buildNowPlayingRail(List<ChannelGrouper.GroupedChannel> list) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeSectionHeader(
                "Agora no Ar · Destaques",
                "EPG",
                "Ver todos ›",
                v -> showCategorySheet("Todos os Canais ao Vivo", allGrouped, R.drawable.art_live_tv_aberta)
        ));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(12, list.size());
        for (int i = 0; i < limit; i++) {
            row.addView(buildEpgChannelCard(list.get(i), dp(244)));
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    private View buildEpgChannelCard(ChannelGrouper.GroupedChannel gc, int widthPx) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setBackground(rippleCard(C_CARD, 16, C_STROKE, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(10);
        card.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        top.addView(makeLogoBadge(gcLogo(gc), gc.displayName, 44, C_GOLD));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(10);
        col.setLayoutParams(clp);

        TextView name = new TextView(this);
        name.setText(gc.displayName);
        name.setTextColor(C_WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        name.setTypeface(null, Typeface.BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);

        EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
        TextView nowTv = new TextView(this);
        nowTv.setText(epg != null && !TextUtils.isEmpty(epg.title) ? epg.title : "Transmissão ao vivo");
        nowTv.setTextColor(C_MUTED);
        nowTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        nowTv.setMaxLines(1);
        nowTv.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(nowTv);

        top.addView(col);

        View dot = new View(this);
        dot.setBackground(roundBg(C_LIVE, 4, 0, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dlp.leftMargin = dp(6);
        dot.setLayoutParams(dlp);
        top.addView(dot);

        card.addView(top);

        // Barra de progresso real do EPG
        FrameLayout barTrack = new FrameLayout(this);
        barTrack.setBackground(roundBg(Color.parseColor("#24FFFFFF"), 3, 0, 0));
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
        btLp.topMargin = dp(10);
        barTrack.setLayoutParams(btLp);

        int pct = (epg != null && epg.progressPct > 0) ? Math.min(100, epg.progressPct) : 30;
        View barFill = new View(this);
        barFill.setBackground(roundBg(C_GOLD, 3, 0, 0));
        int fillW = Math.max(dp(12), (int) ((widthPx - dp(24)) * (pct / 100f)));
        barFill.setLayoutParams(new FrameLayout.LayoutParams(fillW, ViewGroup.LayoutParams.MATCH_PARENT));
        barTrack.addView(barFill);
        card.addView(barTrack);

        if (epg != null && !TextUtils.isEmpty(epg.nextTitle)) {
            TextView nextTv = new TextView(this);
            nextTv.setText("A seguir: " + epg.nextTitle);
            nextTv.setTextColor(C_DIM);
            nextTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            nextTv.setMaxLines(1);
            nextTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nLp.topMargin = dp(6);
            nextTv.setLayoutParams(nLp);
            card.addView(nextTv);
        }

        card.setOnClickListener(v -> playGroupedChannel(gc));
        attachPressScale(card, 0.97f);
        return card;
    }

    // =========================================================================
    // SEÇÃO 5: RODAPÉ DISCRETO PARA TODAS AS CATEGORIAS DA LISTA
    // =========================================================================

    private View buildAllRawCategoriesFooter() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(16), dp(18), dp(16), dp(8));

        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER_VERTICAL);
        btn.setPadding(dp(16), dp(14), dp(16), dp(14));
        btn.setBackground(rippleCard(C_SURFACE, 14, C_STROKE, 1));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(this);
        t.setText("Todas as categorias da lista");
        t.setTextColor(C_WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(null, Typeface.BOLD);
        col.addView(t);

        TextView s = new TextView(this);
        s.setText(rawCategories.size() + " grupos · " + allGrouped.size() + " canais disponíveis");
        s.setTextColor(C_MUTED);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        col.addView(s);

        btn.addView(col);

        TextView chev = new TextView(this);
        chev.setText("Abrir ›");
        chev.setTextColor(C_GOLD);
        chev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        chev.setTypeface(null, Typeface.BOLD);
        btn.addView(chev);

        btn.setOnClickListener(v -> showRawCategoriesDirectorySheet());
        attachPressScale(btn, 0.98f);
        wrap.addView(btn);
        return wrap;
    }

    // =========================================================================
    // BUSCA INSTANTÂNEA (Principal fluxo do usuário)
    // =========================================================================

    private void renderSearchQuery(String raw) {
        String q = norm(raw);
        if (TextUtils.isEmpty(q)) {
            searchResultsContainer.setVisibility(View.GONE);
            contentContainer.setVisibility(View.VISIBLE);
            return;
        }
        contentContainer.setVisibility(View.GONE);
        searchResultsContainer.setVisibility(View.VISIBLE);
        searchResultsContainer.removeAllViews();

        List<ChannelGrouper.GroupedChannel> matches = new ArrayList<>();
        for (ChannelGrouper.GroupedChannel gc : allGrouped) {
            if (norm(gc.displayName).contains(q) || norm(gcGroup(gc)).contains(q)) {
                matches.add(gc);
            } else {
                EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
                if (epg != null && norm(epg.title).contains(q)) {
                    matches.add(gc);
                }
            }
            if (matches.size() >= 80) break;
        }

        // Ordena resultados com match exato/início + logo válido no topo
        Collections.sort(matches, (a, b) -> {
            boolean aStarts = norm(a.displayName).startsWith(q);
            boolean bStarts = norm(b.displayName).startsWith(q);
            if (aStarts != bStarts) return aStarts ? -1 : 1;
            return Integer.compare(scoreChannel(b), scoreChannel(a));
        });

        TextView hdr = new TextView(this);
        hdr.setText(matches.isEmpty()
                ? "Nenhum canal encontrado para \"" + raw.trim() + "\""
                : matches.size() + (matches.size() == 1 ? " canal encontrado" : " canais encontrados"));
        hdr.setTextColor(C_MUTED);
        hdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hdr.setPadding(dp(2), dp(2), dp(2), dp(12));
        searchResultsContainer.addView(hdr);

        for (ChannelGrouper.GroupedChannel gc : matches) {
            searchResultsContainer.addView(makeChannelListRow(gc, null));
        }
    }

    // =========================================================================
    // MODAIS OLED (BBB 27 Em breve, Universo e Diretório de Categorias)
    // =========================================================================

    private void showBbb27ComingSoonSheet(BbbCamSpec cam) {
        Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.78f);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundBg(Color.parseColor("#0F1016"), 24, Color.parseColor("#2CFFFFFF"), 1));
        sheet.setPadding(dp(20), dp(12), dp(20), dp(24));

        View handle = new View(this);
        handle.setBackground(roundBg(Color.parseColor("#44FFFFFF"), 3, 0, 0));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(42), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(14);
        handle.setLayoutParams(hLp);
        sheet.addView(handle);

        // Banner real da câmera no topo do modal
        FrameLayout banner = new FrameLayout(this);
        banner.setBackground(roundBg(C_CARD, 16, C_GOLD_STROKE, 1));
        if (Build.VERSION.SDK_INT >= 21) banner.setClipToOutline(true);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(148));
        bLp.bottomMargin = dp(14);
        banner.setLayoutParams(bLp);

        ImageView art = new ImageView(this);
        art.setImageResource(cam != null ? cam.artworkRes : R.drawable.art_hero_bbb27);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        banner.addView(art);

        View scrim = new View(this);
        scrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                Color.parseColor("#33000000"), Color.parseColor("#CC06070B")
        }));
        scrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        banner.addView(scrim);

        TextView pill = new TextView(this);
        pill.setText((cam != null ? cam.code + " · " : "") + "EM BREVE");
        pill.setTextColor(C_GOLD);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        pill.setTypeface(null, Typeface.BOLD);
        pill.setPadding(dp(10), dp(4), dp(10), dp(4));
        pill.setBackground(roundBg(Color.parseColor("#CC0A0B10"), 12, C_GOLD_STROKE, 1));
        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        pLp.setMargins(dp(12), 0, 0, dp(12));
        pill.setLayoutParams(pLp);
        banner.addView(pill);

        sheet.addView(banner);

        TextView title = new TextView(this);
        title.setText(cam != null ? "BBB 27 · " + cam.title : "BBB 27 · Câmeras 24h");
        title.setTextColor(C_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(null, Typeface.BOLD);
        sheet.addView(title);

        TextView desc = new TextView(this);
        desc.setText("As câmeras ao vivo 24h do BBB 27 serão liberadas automaticamente aqui assim que a temporada estrear. Nenhuma atualização manual será necessária.");
        desc.setTextColor(C_MUTED);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        desc.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(8);
        dLp.bottomMargin = dp(18);
        desc.setLayoutParams(dLp);
        sheet.addView(desc);

        TextView remindBtn = new TextView(this);
        remindBtn.setText(isBbbReminded() ? "✓ Lembrete de estreia ativado" : "Avisar quando liberar");
        remindBtn.setTextColor(Color.BLACK);
        remindBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        remindBtn.setTypeface(null, Typeface.BOLD);
        remindBtn.setGravity(Gravity.CENTER);
        remindBtn.setBackground(rippleCard(C_GOLD, 12, 0, 0));
        remindBtn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
        remindBtn.setOnClickListener(v -> {
            boolean next = !isBbbReminded();
            setBbbReminded(next);
            remindBtn.setText(next ? "✓ Lembrete de estreia ativado" : "Avisar quando liberar");
            if (!heroSlides.isEmpty() && heroSlides.get(currentHeroIdx).isBbb27) {
                bindHeroSlide(currentHeroIdx);
            }
            Toast.makeText(this,
                    next ? "Lembrete ativado para o BBB 27." : "Lembrete desativado.",
                    Toast.LENGTH_SHORT).show();
        });
        sheet.addView(remindBtn);

        TextView closeBtn = new TextView(this);
        closeBtn.setText("Fechar");
        closeBtn.setTextColor(C_MUTED);
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        closeBtn.setTypeface(null, Typeface.BOLD);
        closeBtn.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        cLp.topMargin = dp(8);
        closeBtn.setLayoutParams(cLp);
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        sheet.addView(closeBtn);

        dlg.setContentView(sheet);
        dlg.show();
    }

    private void showCategorySheet(String title, List<ChannelGrouper.GroupedChannel> list, int bannerArtRes) {
        Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.85f));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.80f);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundBg(Color.parseColor("#0B0C10"), 24, Color.parseColor("#2AFFFFFF"), 1));

        // Cabeçalho com arte de fundo do universo
        FrameLayout heroHdr = new FrameLayout(this);
        heroHdr.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(104)));
        if (Build.VERSION.SDK_INT >= 21) heroHdr.setClipToOutline(true);

        ImageView bg = new ImageView(this);
        bg.setImageResource(bannerArtRes);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bg.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        heroHdr.addView(bg);

        View scrim = new View(this);
        scrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                Color.parseColor("#66000000"), Color.parseColor("#FF0B0C10")
        }));
        scrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        heroHdr.addView(scrim);

        LinearLayout hdrText = new LinearLayout(this);
        hdrText.setOrientation(LinearLayout.HORIZONTAL);
        hdrText.setGravity(Gravity.CENTER_VERTICAL);
        hdrText.setPadding(dp(18), dp(12), dp(14), dp(12));
        hdrText.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        LinearLayout tCol = new LinearLayout(this);
        tCol.setOrientation(LinearLayout.VERTICAL);
        tCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(C_WHITE);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        tTv.setTypeface(null, Typeface.BOLD);
        tCol.addView(tTv);

        TextView sTv = new TextView(this);
        sTv.setText(list.size() + " canais disponíveis");
        sTv.setTextColor(C_MUTED);
        sTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tCol.addView(sTv);
        hdrText.addView(tCol);

        TextView closeTv = new TextView(this);
        closeTv.setText("✕");
        closeTv.setTextColor(C_WHITE);
        closeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        closeTv.setPadding(dp(12), dp(6), dp(12), dp(6));
        closeTv.setBackground(roundBg(Color.parseColor("#88000000"), 18, Color.parseColor("#33FFFFFF"), 1));
        closeTv.setOnClickListener(v -> dlg.dismiss());
        hdrText.addView(closeTv);

        heroHdr.addView(hdrText);
        sheet.addView(heroHdr);

        // Busca interna do universo
        EditText filterEt = new EditText(this);
        filterEt.setHint("Filtrar em " + title + "...");
        filterEt.setHintTextColor(C_DIM);
        filterEt.setTextColor(C_WHITE);
        filterEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        filterEt.setSingleLine(true);
        filterEt.setPadding(dp(14), dp(10), dp(14), dp(10));
        filterEt.setBackground(roundBg(C_CARD, 14, C_STROKE, 1));
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        fLp.setMargins(dp(16), dp(4), dp(16), dp(10));
        filterEt.setLayoutParams(fLp);
        sheet.addView(filterEt);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(16), 0, dp(16), dp(24));
        sv.addView(rows);
        sheet.addView(sv);

        Runnable renderFiltered = () -> {
            rows.removeAllViews();
            String q = norm(filterEt.getText() == null ? "" : filterEt.getText().toString());
            int shown = 0;
            for (ChannelGrouper.GroupedChannel gc : list) {
                if (!TextUtils.isEmpty(q) && !norm(gc.displayName).contains(q)) continue;
                rows.addView(makeChannelListRow(gc, dlg));
                if (++shown >= 120) break;
            }
            if (shown == 0) {
                TextView empty = new TextView(this);
                empty.setText("Nenhum canal encontrado.");
                empty.setTextColor(C_MUTED);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, dp(32), 0, dp(32));
                rows.addView(empty);
            }
        };
        renderFiltered.run();

        filterEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { renderFiltered.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        dlg.setContentView(sheet);
        dlg.show();
    }

    private void showRawCategoriesDirectorySheet() {
        Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.80f));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.80f);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundBg(Color.parseColor("#0B0C10"), 24, Color.parseColor("#2AFFFFFF"), 1));
        sheet.setPadding(dp(16), dp(14), dp(16), dp(18));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(4), 0, dp(4), dp(12));

        TextView title = new TextView(this);
        title.setText("Todas as categorias (" + rawCategories.size() + ")");
        title.setTextColor(C_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(null, Typeface.BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(title);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(C_MUTED);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        close.setPadding(dp(10), dp(4), dp(6), dp(4));
        close.setOnClickListener(v -> dlg.dismiss());
        hdr.addView(close);
        sheet.addView(hdr);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        for (CatalogDb.CategoryCount cc : rawCategories) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(13), dp(14), dp(13));
            row.setBackground(rippleCard(C_CARD, 12, C_STROKE, 1));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(8);
            row.setLayoutParams(rlp);

            TextView name = new TextView(this);
            name.setText(cc.name);
            name.setTextColor(C_WHITE);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            name.setTypeface(null, Typeface.BOLD);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(name);

            TextView cnt = new TextView(this);
            cnt.setText(cc.count + " ›");
            cnt.setTextColor(C_GOLD);
            cnt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            cnt.setTypeface(null, Typeface.BOLD);
            row.addView(cnt);

            row.setOnClickListener(v -> {
                dlg.dismiss();
                openRawCategorySheet(cc.name);
            });
            listCol.addView(row);
        }
        sv.addView(listCol);
        sheet.addView(sv);

        dlg.setContentView(sheet);
        dlg.show();
    }

    private void openRawCategorySheet(String grpName) {
        List<ChannelGrouper.GroupedChannel> filtered = new ArrayList<>();
        for (ChannelGrouper.GroupedChannel gc : allGrouped) {
            if (grpName.equalsIgnoreCase(gcGroup(gc))) filtered.add(gc);
        }
        showCategorySheet(grpName, filtered, R.drawable.art_live_tv_aberta);
    }

    // =========================================================================
    // COMPONENTES REUTILIZÁVEIS (Lista limpa + Badge de emissora elegante)
    // =========================================================================

    private View makeChannelListRow(ChannelGrouper.GroupedChannel gc, Dialog parentDialog) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setBackground(rippleCard(C_CARD, 14, C_STROKE, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);

        row.addView(makeLogoBadge(gcLogo(gc), gc.displayName, 44, C_GOLD));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(12);
        clp.rightMargin = dp(8);
        col.setLayoutParams(clp);

        TextView name = new TextView(this);
        name.setText(gc.displayName);
        name.setTextColor(C_WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        name.setTypeface(null, Typeface.BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);

        EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
        TextView sub = new TextView(this);
        sub.setText(epg != null && !TextUtils.isEmpty(epg.title)
                ? "Agora: " + epg.title
                : (TextUtils.isEmpty(gcGroup(gc)) ? "Ao vivo" : gcGroup(gc)));
        sub.setTextColor(C_MUTED);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(sub);

        row.addView(col);

        if (gc.qualLabels != null && gc.qualLabels.length > 0) {
            String bestQ = gc.qualLabels[0];
            if (!TextUtils.isEmpty(bestQ)) {
                TextView qBadge = new TextView(this);
                qBadge.setText(bestQ);
                qBadge.setTextColor(C_GOLD);
                qBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                qBadge.setTypeface(null, Typeface.BOLD);
                qBadge.setPadding(dp(7), dp(3), dp(7), dp(3));
                qBadge.setBackground(roundBg(C_GOLD_SOFT, 8, C_GOLD_STROKE, 1));
                LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                qLp.rightMargin = dp(8);
                qBadge.setLayoutParams(qLp);
                row.addView(qBadge);
            }
        }

        TextView play = new TextView(this);
        play.setText("▶");
        play.setTextColor(Color.BLACK);
        play.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        play.setGravity(Gravity.CENTER);
        play.setBackground(roundBg(C_GOLD, 16, 0, 0));
        play.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
        row.addView(play);

        row.setOnClickListener(v -> {
            if (parentDialog != null) parentDialog.dismiss();
            playGroupedChannel(gc);
        });
        attachPressScale(row, 0.98f);
        return row;
    }

    /**
     * Badge elegante da emissora: usa logo real quando existe, ou gradiente de marca
     * sutil com ícone de sinal ao vivo + iniciais limpas (nunca caixa cinza genérica).
     */
    private View makeLogoBadge(String logoUrl, String name, int sizeDp, int accent) {
        FrameLayout box = new FrameLayout(this);
        boolean hasLogo = hasValidLogo(logoUrl);
        if (hasLogo) {
            box.setBackground(roundBg(Color.parseColor("#181B24"), 12, Color.parseColor("#26FFFFFF"), 1));
        } else {
            int hashColor = pickBrandTint(name);
            GradientDrawable g = ditheredGrad(GradientDrawable.Orientation.TL_BR, new int[] {
                    hashColor, Color.parseColor("#14151D")
            });
            g.setCornerRadius(dp(12));
            g.setStroke(dp(1), Color.parseColor("#28FFFFFF"));
            box.setBackground(g);
        }
        box.setPadding(dp(6), dp(6), dp(6), dp(6));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));

        if (hasLogo) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ImageLoader.get(this).load(logoUrl, iv);
            box.addView(iv);
        } else {
            TextView tv = new TextView(this);
            tv.setText(initials(name));
            tv.setTextColor(C_WHITE);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeDp >= 44 ? 13 : 11);
            tv.setTypeface(null, Typeface.BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            box.addView(tv);
        }
        return box;
    }

    private static int pickBrandTint(String name) {
        String n = norm(name);
        if (n.contains("globo")) return Color.parseColor("#1E3A5F");
        if (n.contains("sportv") || n.contains("premiere")) return Color.parseColor("#14532D");
        if (n.contains("espn") || n.contains("cnn") || n.contains("telecine")) return Color.parseColor("#5C1922");
        if (n.contains("hbo") || n.contains("tnt")) return Color.parseColor("#3B1D5E");
        if (n.contains("discovery") || n.contains("nat") || n.contains("animal")) return Color.parseColor("#134E4A");
        int[] palette = new int[] {
                Color.parseColor("#272343"), Color.parseColor("#1E3A5F"),
                Color.parseColor("#3B2549"), Color.parseColor("#1B4332"),
                Color.parseColor("#4A2511")
        };
        int h = Math.abs((name == null ? "" : name).hashCode());
        return palette[h % palette.length];
    }

    private static String initials(String raw) {
        if (TextUtils.isEmpty(raw)) return "TV";
        String clean = raw.replaceAll("[^A-Za-z0-9 ]", " ").trim();
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        return clean.length() >= 2 ? clean.substring(0, 2).toUpperCase(Locale.ROOT) : clean.toUpperCase(Locale.ROOT);
    }

    private static String prettyUniverseName(String key) {
        for (UniverseSpec u : UNIVERSES) {
            if (u.key.equals(key)) return u.title;
        }
        return "Ao Vivo";
    }

    // =========================================================================
    // REPRODUÇÃO SEGURA (Compatível 100% com PlayerActivity + Trava Kids)
    // =========================================================================

    private void playGroupedChannel(ChannelGrouper.GroupedChannel gc) {
        if (gc == null || gc.primary == null || ProfileManager.isKidsMode(this)) return;
        Intent it = new Intent(this, PlayerActivity.class);
        it.putExtra("title", gc.displayName);
        it.putExtra("url", gc.primary.url);
        it.putExtra("type", 0);
        it.putExtra("group", gcGroup(gc));
        it.putExtra("logo", gcLogo(gc));
        if (gc.qualLabels != null && gc.qualUrls != null && gc.qualLabels.length > 1) {
            it.putExtra("qual_labels", gc.qualLabels);
            it.putExtra("qual_urls", gc.qualUrls);
        }
        startActivity(it);
    }

    private void playRawItem(CatalogDb.Item item) {
        if (item == null || TextUtils.isEmpty(item.url) || ProfileManager.isKidsMode(this)) return;
        Intent it = new Intent(this, PlayerActivity.class);
        it.putExtra("title", item.name);
        it.putExtra("url", item.url);
        it.putExtra("type", 0);
        it.putExtra("group", item.grp);
        it.putExtra("logo", item.logo);
        startActivity(it);
    }
}
