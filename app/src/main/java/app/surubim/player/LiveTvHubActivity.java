package app.surubim.player;

import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Shader;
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
import android.util.SparseIntArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * SURUBIM Mobile - Central de Canais ao Vivo (Cinema OLED v4 — Paridade Total com a Home).
 * - Tela cheia edge-to-edge atrás da barra de status + AmbientHeroGlowView dinâmico (RGBA_8888)
 * - Hero Card enquadrado idêntico à Home (bg_netflix_hero_card, botões champanhe/glass empilhados, crossfade 380ms)
 * - Top bar transparente com fade no scroll + botão circular glass de busca (sem pílula genérica)
 * - Cards unificados 16:10 sem "logo dentro de caixa dentro de caixa" e sem barra de EPG falsa
 * - Sanitização limpa de nomes de canais (remove ARG |, PT:, USA:, [M], FHD/HD mantendo EPG/Player intactos)
 * - BBB 27 em proporções corretas (Hero 4:5 Tadeu + cards 16:9 Olho/RobBB/Casa)
 */
public class LiveTvHubActivity extends AppCompatActivity {

    private static final int C_BG          = Color.parseColor("#07090E");
    private static final int C_SURFACE     = Color.parseColor("#0E121B");
    private static final int C_CARD        = Color.parseColor("#111622");
    private static final int C_STROKE      = Color.parseColor("#1AFFFFFF");
    private static final int C_GOLD        = Color.parseColor("#E8BC66");
    private static final int C_GOLD_PILL   = Color.parseColor("#D9A441");
    private static final int C_WHITE       = Color.WHITE;
    private static final int C_SUB         = Color.parseColor("#E6ECF7");
    private static final int C_MUTED       = Color.parseColor("#8E98AB");
    private static final int C_DIM         = Color.parseColor("#5C6578");
    private static final int C_LIVE        = Color.parseColor("#EF4444");

    private static final String PREF_LIVE_HUB = "surubim_live_hub_prefs";
    private static final String KEY_BBB27_REMIND = "bbb27_remind_enabled";
    private static final long HERO_AUTO_MS = 6500L;

    private static final Pattern RX_COUNTRY_PREFIX = Pattern.compile(
            "(?i)^(?:ARG|BR|BRA|PT|POR|USA|US|MX|MEX|ES|ESP|CL|COL|CO|UK|GB|FR|IT|DE|LAT|LATAM|INT|NAC)\\s*[|:\\-–—]\\s*");
    private static final Pattern RX_BRACKET_TAGS = Pattern.compile(
            "(?i)\\s*[\\[\\(]\\s*(?:M|L|FHD|UHD|HD|SD|4K|8K|H\\.?265|HEVC|H\\.?264|ALT\\s*\\d*|OPC\\s*\\d*|OP\\s*\\d*|BKP|BACKUP|MULTIAUDIO|LEG|DUB|DUBLADO|LEGENDADO|\\d{3,4}P|60FPS|CAM)\\s*[\\]\\)]");
    private static final Pattern RX_QUALITY_WORDS = Pattern.compile(
            "(?i)\\b(?:4k|8k|uhd|fhd|full\\s*hd|hd|sd|h\\.?265|hevc|60fps|bkp|backup|alt\\s*\\d*|opc\\s*\\d*)\\b");

    private static final Set<String> UPPER_ACRONYMS = new HashSet<>();
    static {
        Collections.addAll(UPPER_ACRONYMS,
                "ESPN", "HBO", "CNN", "SBT", "TNT", "AXN", "MTV", "BBC", "GNT",
                "AMC", "FX", "ID", "UFC", "NBA", "NFL", "MLB", "NHL", "PPV", "TV",
                "SP", "RJ", "MG", "BA", "RS", "PR", "DF", "PE", "CE", "GO", "SC",
                "BBB", "TC", "H&H", "USA", "SYFY", "A&E", "BIS", "OFF", "GLOOB");
    }

    private static final class HeroSlide {
        final boolean isBbb27;
        final String kicker;
        final String title;
        final String subtitle;
        final int photoRes;
        final int fallbackColor;
        final ChannelGrouper.GroupedChannel channel;

        HeroSlide(boolean isBbb27, String kicker, String title, String subtitle,
                  int photoRes, int fallbackColor, ChannelGrouper.GroupedChannel channel) {
            this.isBbb27 = isBbb27;
            this.kicker = kicker;
            this.title = title;
            this.subtitle = subtitle;
            this.photoRes = photoRes;
            this.fallbackColor = fallbackColor;
            this.channel = channel;
        }
    }

    private static final class BbbCamSpec {
        final String title;
        final String subtitle;
        final int photoRes;

        BbbCamSpec(String title, String subtitle, int photoRes) {
            this.title = title;
            this.subtitle = subtitle;
            this.photoRes = photoRes;
        }
    }

    private static final BbbCamSpec[] BBB27_CAMS = new BbbCamSpec[] {
            new BbbCamSpec("Câmera Principal · 24h", "A casa mais vigiada ao vivo", R.drawable.bbb27_card_olho),
            new BbbCamSpec("Bastidores & RobBB", "Provas, paredão e flashes", R.drawable.bbb27_card_robbb),
            new BbbCamSpec("Sala Principal · 24h", "Convivência da casa ao vivo", R.drawable.art_real_bbb_sala),
            new BbbCamSpec("Quarto do Líder", "Estratégias e bastidores", R.drawable.art_real_bbb_lider),
            new BbbCamSpec("Área Externa & Piscina", "Festas, piscina e jardim", R.drawable.art_real_bbb_fachada)
    };

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SparseIntArray ambientColorCache = new SparseIntArray();
    private volatile boolean isDestroyedFlag = false;
    private boolean epgRefreshedOnce = false;
    private float density = 1f;
    private int lastStatusBarTop = 0;
    private int lastNavBarBottom = 0;

    // Views raiz & edge-to-edge
    private AmbientHeroGlowView ambientBg;
    private LinearLayout topBar;
    private View topDivider;
    private View topSpacer;
    private ScrollView mainScroll;
    private LinearLayout contentContainer;
    private LinearLayout railsContainer;
    private LinearLayout searchOverlay;
    private LinearLayout searchHeaderBar;
    private EditText searchInput;
    private TextView searchClearBtn;
    private LinearLayout searchResultsList;
    private ProgressBar loadingSpinner;

    // Hero Card (paridade exata com MainActivity)
    private FrameLayout heroContainer;
    private ImageView heroBgBack;
    private ImageView heroBgFront;
    private LinearLayout heroTextBlock;
    private View heroLiveDot;
    private ObjectAnimator heroLivePulse;
    private TextView heroKickerTv;
    private TextView heroTitleTv;
    private TextView heroSubTv;
    private LinearLayout heroPrimaryBtn;
    private ImageView heroPrimaryIcon;
    private TextView heroPrimaryLabel;
    private LinearLayout heroSecondaryBtn;
    private ImageView heroSecondaryIcon;
    private TextView heroSecondaryLabel;
    private LinearLayout heroDotsRow;

    private final List<HeroSlide> heroSlides = new ArrayList<>();
    private int currentHeroIdx = 0;
    private int currentHeroRes = 0;
    private float heroTouchStartX = 0f;
    private float heroTouchStartY = 0f;

    private final Runnable heroAutoTick = new Runnable() {
        @Override
        public void run() {
            if (isDestroyedFlag || heroSlides.size() <= 1) return;
            if (searchOverlay != null && searchOverlay.getVisibility() == View.VISIBLE) {
                mainHandler.postDelayed(this, HERO_AUTO_MS);
                return;
            }
            bindHeroSlide((currentHeroIdx + 1) % heroSlides.size(), true);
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
        try {
            if (ProfileManager.isKidsMode(ctx)) {
                Toast.makeText(ctx, "Canais ao vivo indisponíveis no Perfil Kids.", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent intent = new Intent(ctx, LiveTvHubActivity.class);
            if (!(ctx instanceof android.app.Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(intent);
        } catch (Throwable t) {
            android.util.Log.e("LiveTvHub", "Erro ao abrir Ao Vivo: " + t.getMessage(), t);
            try {
                Toast.makeText(ctx, "Não foi possível abrir os canais ao vivo agora.", Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            if (ProfileManager.isKidsMode(this)) {
                finish();
                return;
            }
            UiScale.applyTabletOrientation(this);
            getWindow().setFormat(PixelFormat.RGBA_8888);
            enableEdgeToEdge();
            density = getResources().getDisplayMetrics().density;
            if (density <= 0f) density = 1f;

            buildRootUi();
            loadLiveCatalogAsync();
            EpgHelper.ensureLoaded(() -> {
                if (isDestroyedFlag) return;
                mainHandler.post(() -> {
                    if (!isDestroyedFlag && !isFinishing() && !allGrouped.isEmpty() && !epgRefreshedOnce) {
                        epgRefreshedOnce = true;
                        safeRebuildHeroAndRails();
                    }
                });
            });
        } catch (Throwable t) {
            android.util.Log.e("LiveTvHub", "Falha em onCreate: " + t.getMessage(), t);
            try {
                Toast.makeText(this, "Erro ao carregar Ao Vivo. Tente novamente.", Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {}
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ProfileManager.isKidsMode(this)) {
            finish();
            return;
        }
        startHeroTicker();
        if (heroLivePulse != null && !heroLivePulse.isRunning()
                && heroLiveDot != null && heroLiveDot.getVisibility() == View.VISIBLE) {
            heroLivePulse.start();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        mainHandler.removeCallbacks(heroAutoTick);
        if (heroLivePulse != null && heroLivePulse.isRunning()) {
            heroLivePulse.cancel();
        }
    }

    @Override
    protected void onDestroy() {
        isDestroyedFlag = true;
        mainHandler.removeCallbacksAndMessages(null);
        if (heroLivePulse != null) heroLivePulse.cancel();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (searchOverlay != null && searchOverlay.getVisibility() == View.VISIBLE) {
            closeSearchOverlay();
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.cinema_fade_in, R.anim.cinema_fade_out);
    }

    private void startHeroTicker() {
        mainHandler.removeCallbacks(heroAutoTick);
        if (heroSlides.size() > 1) {
            mainHandler.postDelayed(heroAutoTick, HERO_AUTO_MS);
        }
    }

    // =========================================================================
    // EDGE-TO-EDGE FULLSCREEN (Idêntico ao MainActivity.java)
    // =========================================================================

    private void enableEdgeToEdge() {
        try {
            Window w = getWindow();
            if (w == null) return;
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                w.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false);
            } else {
                WindowCompat.setDecorFitsSystemWindows(w, false);
                w.getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            }
            WindowInsetsControllerCompat ctrl = WindowCompat.getInsetsController(w, w.getDecorView());
            if (ctrl != null) {
                ctrl.setAppearanceLightStatusBars(false);
                ctrl.setAppearanceLightNavigationBars(false);
            }
        } catch (Throwable ignored) {}
    }

    private int getStatusBarHeightFallback() {
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resId > 0) {
            int px = getResources().getDimensionPixelSize(resId);
            if (px > 0) return px;
        }
        return dp(28);
    }

    private int getNavBarHeightFallback() {
        int resId = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (resId > 0) {
            int px = getResources().getDimensionPixelSize(resId);
            if (px > 0) return px;
        }
        return dp(16);
    }

    private void applySystemInsets(int top, int bottom) {
        lastStatusBarTop = Math.max(0, top);
        lastNavBarBottom = Math.max(0, bottom);
        if (topBar != null) {
            topBar.setPadding(dp(14), lastStatusBarTop + dp(10), dp(16), dp(10));
        }
        if (topSpacer != null) {
            ViewGroup.LayoutParams lp = topSpacer.getLayoutParams();
            int targetH = lastStatusBarTop + dp(64);
            if (lp != null && lp.height != targetH) {
                lp.height = targetH;
                topSpacer.setLayoutParams(lp);
            }
        }
        if (contentContainer != null) {
            contentContainer.setPadding(0, 0, 0, dp(48) + lastNavBarBottom);
        }
        if (searchHeaderBar != null) {
            searchHeaderBar.setPadding(dp(12), lastStatusBarTop + dp(10), dp(14), dp(10));
        }
    }

    private int dp(int v) { return Math.round(v * density); }

    private GradientDrawable ditheredGrad(GradientDrawable.Orientation o, int[] colors) {
        GradientDrawable g = new GradientDrawable(o, colors);
        g.setDither(true);
        return g;
    }

    private Drawable rippleCard(int fillColor, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0 && strokeDp > 0) {
            bg.setStroke(dp(strokeDp), strokeColor);
        }
        if (Build.VERSION.SDK_INT >= 21) {
            return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#2EFFFFFF")), bg, null);
        }
        return bg;
    }

    private GradientDrawable roundBg(int fillColor, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0 && strokeDp > 0) {
            bg.setStroke(dp(strokeDp), strokeColor);
        }
        return bg;
    }

    private void attachPressScale(View v, float pressedScale) {
        if (v == null) return;
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(pressedScale).scaleY(pressedScale).setDuration(85)
                        .setInterpolator(new DecelerateInterpolator()).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(150)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
            return false;
        });
    }

    // =========================================================================
    // CONSTRUÇÃO DA INTERFACE OLED CINEMA (Paridade Home)
    // =========================================================================

    private void buildRootUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);

        // Camada 0: AmbientHeroGlowView idêntico à Home (sangra por trás da status bar)
        ambientBg = new AmbientHeroGlowView(this);
        root.addView(ambientBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(540), Gravity.TOP));

        // Camada 1: Conteúdo rolável
        mainScroll = new ScrollView(this);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mainScroll.setBackgroundColor(Color.TRANSPARENT);
        mainScroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(0, 0, 0, dp(48));

        // Espaçador sob a top bar transparente (igual homeTopSpacer na Home)
        topSpacer = new View(this);
        contentContainer.addView(topSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, getStatusBarHeightFallback() + dp(64)));

        // Hero Card enquadrado idêntico à Home
        contentContainer.addView(buildFramedHomeHero());

        // Indicadores de slide centralizados abaixo do Hero (igual heroDots na Home)
        heroDotsRow = new LinearLayout(this);
        heroDotsRow.setOrientation(LinearLayout.HORIZONTAL);
        heroDotsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(12);
        dLp.bottomMargin = dp(6);
        contentContainer.addView(heroDotsRow, dLp);

        // Container dedicado para as prateleiras (evita remover Hero ao reconstruir)
        railsContainer = new LinearLayout(this);
        railsContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.addView(railsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mainScroll.addView(contentContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(mainScroll);

        // Spinner inicial discreto
        loadingSpinner = new ProgressBar(this);
        loadingSpinner.setIndeterminate(true);
        if (loadingSpinner.getIndeterminateDrawable() != null) {
            loadingSpinner.getIndeterminateDrawable().setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
        }
        FrameLayout.LayoutParams spLp = new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER);
        loadingSpinner.setLayoutParams(spLp);
        root.addView(loadingSpinner);

        // Camada 2: Top Bar nativa transparente -> escurece no scroll (idêntica à Home)
        LinearLayout topOverlayWrap = new LinearLayout(this);
        topOverlayWrap.setOrientation(LinearLayout.VERTICAL);
        if (Build.VERSION.SDK_INT >= 21) topOverlayWrap.setElevation(dp(8));

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.TRANSPARENT);
        topBar.setPadding(dp(14), getStatusBarHeightFallback() + dp(10), dp(16), dp(10));

        // Botão voltar limpo
        FrameLayout backWrap = new FrameLayout(this);
        backWrap.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        ImageView backBtn = new ImageView(this);
        backBtn.setImageResource(R.drawable.ic_back);
        backBtn.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        backBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        backWrap.addView(backBtn, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        attachPressScale(backWrap, 0.90f);
        backWrap.setOnClickListener(v -> finish());
        topBar.addView(backWrap);

        TextView titleTv = new TextView(this);
        titleTv.setText("Ao Vivo");
        titleTv.setTextColor(C_WHITE);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleTv.setPadding(dp(8), 0, 0, 0);
        titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(titleTv);

        // Botão circular glass de busca (nativo do app, sem pílula genérica "Buscar canal")
        FrameLayout searchBtn = new FrameLayout(this);
        searchBtn.setBackgroundResource(R.drawable.bg_glass_btn);
        searchBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        ImageView searchIc = new ImageView(this);
        searchIc.setImageResource(R.drawable.ic_search);
        searchIc.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        searchIc.setScaleType(ImageView.ScaleType.FIT_CENTER);
        searchBtn.addView(searchIc, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        attachPressScale(searchBtn, 0.90f);
        searchBtn.setOnClickListener(v -> openSearchOverlay());
        topBar.addView(searchBtn);

        topOverlayWrap.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        topDivider = new View(this);
        topDivider.setBackgroundColor(Color.parseColor("#24FFFFFF"));
        topDivider.setAlpha(0f);
        topOverlayWrap.addView(topDivider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        root.addView(topOverlayWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Scroll listener: fade da top bar + parallax suave do AmbientHeroGlowView (igual MainActivity)
        mainScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (isDestroyedFlag || mainScroll == null) return;
            int sy = mainScroll.getScrollY();
            float t = Math.min(1f, Math.max(0f, sy / (float) Math.max(1, dp(130))));
            topBar.setBackgroundColor(Color.argb(Math.round(t * 232f), 7, 9, 14));
            topDivider.setAlpha(t * 0.85f);
            if (ambientBg != null) {
                ambientBg.setTranslationY(-sy * 0.28f);
                ambientBg.setAlpha(1f - t * 0.42f);
            }
        });

        // Camada 3: Overlay de Busca
        searchOverlay = buildSearchOverlay();
        searchOverlay.setVisibility(View.GONE);
        root.addView(searchOverlay);

        // Insets dinâmicos de status bar & navigation bar (edge-to-edge)
        applySystemInsets(getStatusBarHeightFallback(), getNavBarHeightFallback());
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                top = sys.top;
                bottom = sys.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            applySystemInsets(top, bottom);
            return insets;
        });

        setContentView(root);
    }

    private LinearLayout buildSearchOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setBackgroundColor(C_BG);
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        searchHeaderBar = new LinearLayout(this);
        searchHeaderBar.setOrientation(LinearLayout.HORIZONTAL);
        searchHeaderBar.setGravity(Gravity.CENTER_VERTICAL);
        searchHeaderBar.setPadding(dp(12), getStatusBarHeightFallback() + dp(10), dp(14), dp(10));

        FrameLayout closeWrap = new FrameLayout(this);
        closeWrap.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        ImageView closeBtn = new ImageView(this);
        closeBtn.setImageResource(R.drawable.ic_back);
        closeBtn.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        closeWrap.addView(closeBtn, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        attachPressScale(closeWrap, 0.90f);
        closeWrap.setOnClickListener(v -> closeSearchOverlay());
        searchHeaderBar.addView(closeWrap);

        LinearLayout inputBox = new LinearLayout(this);
        inputBox.setOrientation(LinearLayout.HORIZONTAL);
        inputBox.setGravity(Gravity.CENTER_VERTICAL);
        inputBox.setBackgroundResource(R.drawable.bg_search_pill);
        inputBox.setPadding(dp(14), 0, dp(10), 0);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        ibLp.leftMargin = dp(8);
        inputBox.setLayoutParams(ibLp);

        ImageView sIc = new ImageView(this);
        sIc.setImageResource(R.drawable.ic_search);
        sIc.setColorFilter(C_MUTED, PorterDuff.Mode.SRC_IN);
        sIc.setLayoutParams(new LinearLayout.LayoutParams(dp(17), dp(17)));
        inputBox.addView(sIc);

        searchInput = new EditText(this);
        searchInput.setHint("Nome do canal, jogo ou programa...");
        searchInput.setHintTextColor(C_DIM);
        searchInput.setTextColor(C_WHITE);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchInput.setBackground(null);
        searchInput.setSingleLine(true);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setPadding(dp(10), 0, dp(6), 0);
        searchInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        inputBox.addView(searchInput);

        searchClearBtn = new TextView(this);
        searchClearBtn.setText("✕");
        searchClearBtn.setTextColor(C_MUTED);
        searchClearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchClearBtn.setPadding(dp(8), dp(6), dp(8), dp(6));
        searchClearBtn.setVisibility(View.GONE);
        searchClearBtn.setOnClickListener(v -> searchInput.setText(""));
        inputBox.addView(searchClearBtn);

        searchHeaderBar.addView(inputBox);
        overlay.addView(searchHeaderBar);

        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#18FFFFFF"));
        overlay.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        ScrollView resScroll = new ScrollView(this);
        resScroll.setVerticalScrollBarEnabled(false);
        resScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        searchResultsList = new LinearLayout(this);
        searchResultsList.setOrientation(LinearLayout.VERTICAL);
        searchResultsList.setPadding(dp(16), dp(12), dp(16), dp(48));
        resScroll.addView(searchResultsList);
        overlay.addView(resScroll);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                String q = (s == null) ? "" : s.toString();
                searchClearBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                renderSearchContent(q);
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        return overlay;
    }

    private void openSearchOverlay() {
        searchOverlay.setAlpha(0f);
        searchOverlay.setTranslationY(dp(14));
        searchOverlay.setVisibility(View.VISIBLE);
        searchOverlay.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(new DecelerateInterpolator()).start();
        searchInput.setText("");
        renderSearchContent("");
        searchInput.requestFocus();
        mainHandler.postDelayed(() -> {
            try {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
            } catch (Throwable ignored) {}
        }, 80);
    }

    private void closeSearchOverlay() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && searchInput != null) {
                imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {}
        searchOverlay.animate().alpha(0f).setDuration(150).withEndAction(() -> {
            if (searchOverlay != null) searchOverlay.setVisibility(View.GONE);
        }).start();
    }

    // =========================================================================
    // HERO CARD ENQUADRADO (Paridade 1:1 com MainActivity.java)
    // =========================================================================

    private View buildFramedHomeHero() {
        heroContainer = new FrameLayout(this);
        heroContainer.setBackgroundResource(R.drawable.bg_netflix_hero_card);
        if (Build.VERSION.SDK_INT >= 21) {
            heroContainer.setClipToOutline(true);
            heroContainer.setElevation(dp(8));
        }
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiScale.heroHeightPx(this, 465));
        hLp.setMargins(dp(16), 0, dp(16), 0);
        heroContainer.setLayoutParams(hLp);

        heroBgBack = new ImageView(this);
        heroBgBack.setScaleType(ImageView.ScaleType.CENTER_CROP);
        heroBgBack.setBackgroundColor(Color.parseColor("#0D121D"));
        safeSetImageResource(heroBgBack, R.drawable.hero_bbb27_tadeu);
        heroContainer.addView(heroBgBack, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        heroBgFront = new ImageView(this);
        heroBgFront.setScaleType(ImageView.ScaleType.CENTER_CROP);
        safeSetImageResource(heroBgFront, R.drawable.hero_bbb27_tadeu);
        heroContainer.addView(heroBgFront, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Scrim inferior exato da Home (MainActivity.java:872-875)
        View botScrim = new View(this);
        botScrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                Color.TRANSPARENT,
                Color.parseColor("#6607090E"),
                Color.parseColor("#DB07090E"),
                Color.parseColor("#F507090E")
        }));
        heroContainer.addView(botScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(260), Gravity.BOTTOM));

        // Marca SURUBIM no canto superior esquerdo do card (idêntico à Home)
        ImageView cardMark = new ImageView(this);
        cardMark.setImageResource(R.drawable.logo_mark);
        cardMark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams cmLp = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.START);
        cmLp.setMargins(dp(14), dp(14), 0, 0);
        heroContainer.addView(cardMark, cmLp);

        // Pilha editorial centralizada na base (idêntica à Home)
        heroTextBlock = new LinearLayout(this);
        heroTextBlock.setOrientation(LinearLayout.VERTICAL);
        heroTextBlock.setGravity(Gravity.CENTER_HORIZONTAL);
        heroTextBlock.setPadding(dp(16), 0, dp(16), dp(16));
        heroContainer.addView(heroTextBlock, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // Linha do kicker com pontinho ao vivo pulsante
        LinearLayout kickerRow = new LinearLayout(this);
        kickerRow.setOrientation(LinearLayout.HORIZONTAL);
        kickerRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krLp.bottomMargin = dp(4);
        kickerRow.setLayoutParams(krLp);

        heroLiveDot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(C_LIVE);
        heroLiveDot.setBackground(dotBg);
        LinearLayout.LayoutParams ldLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        ldLp.rightMargin = dp(6);
        heroLiveDot.setLayoutParams(ldLp);
        heroLiveDot.setVisibility(View.GONE);
        kickerRow.addView(heroLiveDot);

        heroLivePulse = ObjectAnimator.ofFloat(heroLiveDot, "alpha", 1f, 0.30f);
        heroLivePulse.setDuration(1050);
        heroLivePulse.setRepeatCount(ValueAnimator.INFINITE);
        heroLivePulse.setRepeatMode(ValueAnimator.REVERSE);

        heroKickerTv = new TextView(this);
        heroKickerTv.setTextColor(C_GOLD);
        heroKickerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        heroKickerTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        heroKickerTv.setLetterSpacing(0.14f);
        heroKickerTv.setShadowLayer(6f, 0f, 1f, Color.parseColor("#CC000000"));
        kickerRow.addView(heroKickerTv);
        heroTextBlock.addView(kickerRow);

        heroTitleTv = new TextView(this);
        heroTitleTv.setTextColor(C_WHITE);
        heroTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        heroTitleTv.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        heroTitleTv.setGravity(Gravity.CENTER);
        heroTitleTv.setMaxLines(2);
        heroTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        heroTitleTv.setShadowLayer(10f, 0f, 2f, Color.parseColor("#DD000000"));
        heroTitleTv.setPadding(dp(8), dp(2), dp(8), dp(4));
        heroTextBlock.addView(heroTitleTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        heroSubTv = new TextView(this);
        heroSubTv.setTextColor(C_SUB);
        heroSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        heroSubTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heroSubTv.setGravity(Gravity.CENTER);
        heroSubTv.setMaxLines(1);
        heroSubTv.setEllipsize(TextUtils.TruncateAt.END);
        heroSubTv.setPadding(dp(8), 0, dp(8), dp(14));
        heroTextBlock.addView(heroSubTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Botão Primário full-width 44dp (idêntico ao heroPlayBtn da Home)
        heroPrimaryBtn = new LinearLayout(this);
        heroPrimaryBtn.setOrientation(LinearLayout.HORIZONTAL);
        heroPrimaryBtn.setGravity(Gravity.CENTER);
        heroPrimaryBtn.setBackgroundResource(R.drawable.bg_netflix_btn_primary);
        heroPrimaryBtn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        attachPressScale(heroPrimaryBtn, 0.97f);

        heroPrimaryIcon = new ImageView(this);
        heroPrimaryIcon.setImageResource(R.drawable.ic_play_dark);
        heroPrimaryIcon.setLayoutParams(new LinearLayout.LayoutParams(dp(16), dp(16)));
        heroPrimaryBtn.addView(heroPrimaryIcon);

        heroPrimaryLabel = new TextView(this);
        heroPrimaryLabel.setTextColor(Color.parseColor("#0D1017"));
        heroPrimaryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        heroPrimaryLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        heroPrimaryLabel.setPadding(dp(8), 0, 0, 0);
        heroPrimaryBtn.addView(heroPrimaryLabel);
        heroTextBlock.addView(heroPrimaryBtn);

        // Botão Secundário full-width 44dp (idêntico ao heroFavBtn da Home)
        heroSecondaryBtn = new LinearLayout(this);
        heroSecondaryBtn.setOrientation(LinearLayout.HORIZONTAL);
        heroSecondaryBtn.setGravity(Gravity.CENTER);
        heroSecondaryBtn.setBackgroundResource(R.drawable.bg_netflix_btn_secondary);
        LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        secLp.topMargin = dp(10);
        heroSecondaryBtn.setLayoutParams(secLp);
        attachPressScale(heroSecondaryBtn, 0.97f);

        heroSecondaryIcon = new ImageView(this);
        heroSecondaryIcon.setImageResource(R.drawable.ic_plus);
        heroSecondaryIcon.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        heroSecondaryIcon.setLayoutParams(new LinearLayout.LayoutParams(dp(17), dp(17)));
        heroSecondaryBtn.addView(heroSecondaryIcon);

        heroSecondaryLabel = new TextView(this);
        heroSecondaryLabel.setTextColor(C_WHITE);
        heroSecondaryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        heroSecondaryLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        heroSecondaryLabel.setPadding(dp(8), 0, 0, 0);
        heroSecondaryBtn.addView(heroSecondaryLabel);
        heroTextBlock.addView(heroSecondaryBtn);

        // Swipe horizontal fluido no Hero (mesmo limiar 36dp da Home)
        heroContainer.setOnTouchListener((v, ev) -> {
            if (heroSlides.size() <= 1) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    heroTouchStartX = ev.getX();
                    heroTouchStartY = ev.getY();
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float mx = Math.abs(ev.getX() - heroTouchStartX);
                    float my = Math.abs(ev.getY() - heroTouchStartY);
                    if (mx > dp(12) && mx > my * 1.15f && v.getParent() != null) {
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return false;
                case MotionEvent.ACTION_UP:
                    float dx = ev.getX() - heroTouchStartX;
                    float dy = Math.abs(ev.getY() - heroTouchStartY);
                    if (Math.abs(dx) > dp(36) && Math.abs(dx) > dy * 1.15f) {
                        int next = dx < 0
                                ? (currentHeroIdx + 1) % heroSlides.size()
                                : (currentHeroIdx - 1 + heroSlides.size()) % heroSlides.size();
                        bindHeroSlide(next, true);
                        startHeroTicker();
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        });

        return heroContainer;
    }

    // =========================================================================
    // CARREGAMENTO + DEDUPLICAÇÃO INTELIGENTE DE AFILIADAS REGIONAIS
    // =========================================================================

    private void loadLiveCatalogAsync() {
        AppExecutors.io(() -> {
            try {
                CatalogDb db = CatalogDb.get(getApplicationContext());
                if (db != null) {
                    db.purgeBlockedContentOnce(getApplicationContext());
                }
                List<CatalogDb.Item> rawLive = (db != null) ? db.queryPage(0, null, 2000, 0) : null;
                List<CatalogDb.Item> safeLive = new ArrayList<>();
                if (rawLive != null) {
                    for (CatalogDb.Item it : rawLive) {
                        if (it == null) continue;
                        if (AdultContentFilter.isAdultItem(it)) continue;
                        if (ContentFilter.isItemBlocked(0, it.name, it.seriesName, it.grp)) continue;
                        safeLive.add(it);
                    }
                }
                List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(safeLive);
                if (grouped == null) grouped = new ArrayList<>();

                List<CatalogDb.CategoryCount> cats = (db != null) ? db.getLiveCategoryCounts() : null;
                List<CatalogDb.CategoryCount> safeCats = new ArrayList<>();
                if (cats != null) {
                    for (CatalogDb.CategoryCount cc : cats) {
                        if (cc == null || TextUtils.isEmpty(cc.name)) continue;
                        if (AdultContentFilter.isAdultGroup(cc.name)) continue;
                        if (ContentFilter.isGroupBlocked(0, cc.name)) continue;
                        safeCats.add(cc);
                    }
                }

                List<CatalogDb.Item> recents = new ArrayList<>();
                List<CatalogDb.Item> rawRecents = (db != null) ? db.getLiveRecent(10) : null;
                if (rawRecents != null) {
                    for (CatalogDb.Item it : rawRecents) {
                        if (it != null && !AdultContentFilter.isAdultItem(it)
                                && !ContentFilter.isItemBlocked(0, it.name, it.seriesName, it.grp)) {
                            recents.add(it);
                        }
                    }
                }
                List<CatalogDb.Item> favs = new ArrayList<>();
                List<CatalogDb.Item> rawFavs = (db != null) ? db.getFavoritesByType(0) : null;
                if (rawFavs != null) {
                    for (CatalogDb.Item it : rawFavs) {
                        if (it != null && !AdultContentFilter.isAdultItem(it)
                                && !ContentFilter.isItemBlocked(0, it.name, it.seriesName, it.grp)) {
                            favs.add(it);
                        }
                    }
                }

                List<ChannelGrouper.GroupedChannel> bbbFound = findRealBbbChannels(grouped);
                Map<String, List<ChannelGrouper.GroupedChannel>> map = categorizeAndDedupe(grouped);

                final List<ChannelGrouper.GroupedChannel> finalGrouped = grouped;
                mainHandler.post(() -> {
                    if (isDestroyedFlag || isFinishing()) return;
                    allGrouped = finalGrouped;
                    rawCategories = safeCats;
                    recentItems = recents;
                    favItems = favs;
                    realBbbChannels = bbbFound;
                    buckets.clear();
                    buckets.putAll(map);

                    if (loadingSpinner != null) loadingSpinner.setVisibility(View.GONE);
                    safeRebuildHeroAndRails();
                    startHeroTicker();
                });
            } catch (Throwable t) {
                android.util.Log.e("LiveTvHub", "Falha ao carregar catálogo ao vivo: " + t.getMessage(), t);
                mainHandler.post(() -> {
                    if (isDestroyedFlag || isFinishing()) return;
                    if (loadingSpinner != null) loadingSpinner.setVisibility(View.GONE);
                    safeRebuildHeroAndRails();
                });
            }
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

    private static boolean containsAny(String hay, String... needles) {
        if (TextUtils.isEmpty(hay)) return false;
        for (String nd : needles) {
            if (hay.contains(nd)) return true;
        }
        return false;
    }

    private static boolean isReligiousOrNoise(String n, String g) {
        return containsAny(n, "igreja", "universal do reino", "tv aparecida", "cancao nova",
                "novo tempo", "rede vida", "rit tv", "evangelizar", "gospel", "boas novas",
                "pai eterno", "seculo 21", "rede familia", "tv verdade", "tv mundial",
                "tv camara", "tv senado", "tv justica", "polishop", "shoptime")
                || containsAny(g, "religios", "gospel", "igreja", "radio");
    }

    private static String affiliateNetworkKey(String displayName) {
        String n = norm(displayName);
        if (n.contains("globonews") || n.contains("globoplay") || n.contains("gloob")) return null;
        if (n.contains("globo") || n.contains("eptv") || n.contains("rbs tv") || n.contains("rpc ")
                || n.contains("nsc tv") || n.contains("tv bahia") || n.contains("tv anhanguera")
                || n.contains("verdes mares") || n.contains("tv mirante") || n.contains("tv liberal")
                || n.contains("inter tv") || n.contains("tv vanguarda") || n.contains("tv tribuna")) {
            return "net_globo";
        }
        if (n.startsWith("sbt") || n.contains(" sbt")) return "net_sbt";
        if (n.contains("record news")) return null;
        if (n.startsWith("record") || n.contains("tv record")) return "net_record";
        if (n.contains("bandnews") || n.contains("bandsports")) return null;
        if (n.equals("band") || n.startsWith("band ") || n.contains("tv band")) return "net_band";
        if (n.contains("redetv")) return "net_redetv";
        if (n.contains("tv cultura") || n.equals("cultura")) return "net_cultura";
        return null;
    }

    private static int affiliatePriority(ChannelGrouper.GroupedChannel gc) {
        String n = norm(gc.displayName);
        int score = 0;
        if (containsAny(n, " sp", "sao paulo", "paulista", "nacional")) score += 200;
        else if (containsAny(n, " rj", "rio de janeiro")) score += 120;
        else if (n.equals("globo") || n.equals("sbt") || n.equals("record") || n.equals("band") || n.equals("redetv")) score += 160;
        if (gc.qualLabels != null && gc.qualLabels.length > 0) {
            String q = norm(gc.qualLabels[0]);
            if (q.contains("4k") || q.contains("fhd")) score += 40;
            else if (q.contains("hd")) score += 20;
        }
        if (EpgHelper.getNowInfo(gc.displayName) != null) score += 25;
        return score;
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

    private Map<String, List<ChannelGrouper.GroupedChannel>> categorizeAndDedupe(List<ChannelGrouper.GroupedChannel> all) {
        Map<String, List<ChannelGrouper.GroupedChannel>> map = new LinkedHashMap<>();
        map.put("aberta", new ArrayList<>());
        map.put("esportes", new ArrayList<>());
        map.put("cinema", new ArrayList<>());
        map.put("infantil", new ArrayList<>());
        map.put("noticias", new ArrayList<>());
        map.put("docs", new ArrayList<>());

        Map<String, ChannelGrouper.GroupedChannel> bestAffiliate = new LinkedHashMap<>();

        for (ChannelGrouper.GroupedChannel gc : all) {
            String n = norm(gc.displayName);
            String g = norm(gcGroup(gc));
            if (n.contains("bbb") || g.contains("bbb")) continue;

            String affKey = affiliateNetworkKey(gc.displayName);
            if (affKey != null) {
                ChannelGrouper.GroupedChannel prev = bestAffiliate.get(affKey);
                if (prev == null || affiliatePriority(gc) > affiliatePriority(prev)) {
                    bestAffiliate.put(affKey, gc);
                }
                continue;
            }

            if (containsAny(g, "esport", "sport", "futebol", "premiere", "combate", "dazn", "nba", "nfl", "ufc", "ppv")
                    || containsAny(n, "sportv", "espn", "premiere", "combate", "ufc", "caze", "bandsports",
                    "nosso futebol", "tnt sports", "fox sports", "goat")) {
                map.get("esportes").add(gc);
            } else if (containsAny(g, "noticia", "news", "jornal")
                    || containsAny(n, "globonews", "cnn", "jovem pan", "bandnews", "record news", "bbc news", "bloomberg")) {
                map.get("noticias").add(gc);
            } else if (containsAny(g, "infantil", "kids", "desenho", "crianca")
                    || containsAny(n, "cartoon", "discovery kids", "gloob", "disney", "nickelodeon", "nick jr", "tooncast", "dreamworks", "baby tv")) {
                map.get("infantil").add(gc);
            } else if (containsAny(g, "document", "conhecimento", "ciencia", "natureza", "historia")
                    || containsAny(n, "discovery", "national geographic", "nat geo", "history", "animal planet", "h&h", "arte 1", "arte1", "curta")) {
                map.get("docs").add(gc);
            } else if (!isReligiousOrNoise(n, g) && (
                    containsAny(g, "filme", "cinema", "serie", "telecine", "hbo", "paramount", "star")
                    || containsAny(n, "hbo", "telecine", "megapix", "cinemax", "tnt ", "tnt novelas",
                    "tnt series", "space", "warner", "axn", "sony channel", "sony movies", "star channel",
                    "fx ", "amc", "studio universal", "universal tv", "universal premiere", "usa network",
                    "syfy", "paramount network", "tc action", "tc premium", "tc pipoca", "tc fun", "tc touch", "tc cult"))) {
                map.get("cinema").add(gc);
            } else if (!isReligiousOrNoise(n, g) && containsAny(n, "multishow", "gnt", "viva", "mtv", "comedy central", "bis")) {
                map.get("aberta").add(gc);
            }
        }

        List<ChannelGrouper.GroupedChannel> aberta = map.get("aberta");
        int insertPos = 0;
        for (String netKey : new String[] { "net_globo", "net_sbt", "net_record", "net_band", "net_redetv", "net_cultura" }) {
            ChannelGrouper.GroupedChannel best = bestAffiliate.get(netKey);
            if (best != null) {
                aberta.add(insertPos++, best);
            }
        }

        Map<ChannelGrouper.GroupedChannel, Integer> scoreSnapshot = new HashMap<>();
        for (Map.Entry<String, List<ChannelGrouper.GroupedChannel>> e : map.entrySet()) {
            if (!"aberta".equals(e.getKey())) {
                for (ChannelGrouper.GroupedChannel gc : e.getValue()) {
                    if (gc != null) scoreSnapshot.put(gc, scoreChannel(gc));
                }
            }
        }
        Comparator<ChannelGrouper.GroupedChannel> rankSort = (a, b) -> {
            if (a == b) return 0;
            if (a == null) return 1;
            if (b == null) return -1;
            Integer saObj = scoreSnapshot.get(a);
            Integer sbObj = scoreSnapshot.get(b);
            int sa = (saObj != null) ? saObj : 0;
            int sb = (sbObj != null) ? sbObj : 0;
            if (sb != sa) return Integer.compare(sb, sa);
            String na = (a.displayName != null) ? a.displayName : "";
            String nb = (b.displayName != null) ? b.displayName : "";
            return na.compareToIgnoreCase(nb);
        };
        for (Map.Entry<String, List<ChannelGrouper.GroupedChannel>> e : map.entrySet()) {
            if (!"aberta".equals(e.getKey())) {
                Collections.sort(e.getValue(), rankSort);
            }
        }
        return map;
    }

    private int scoreChannel(ChannelGrouper.GroupedChannel gc) {
        int s = 0;
        if (EpgHelper.getNowInfo(gc.displayName) != null) s += 45;
        String n = norm(gc.displayName);
        if (containsAny(n, "sportv", "premiere", "espn", "caze", "combate", "hbo", "telecine",
                "megapix", "tnt", "globonews", "cnn", "discovery", "cartoon", "gloob", "disney")) {
            s += 35;
        }
        if (gc.qualLabels != null && gc.qualLabels.length > 1) s += 10;
        return s;
    }

    // =========================================================================
    // HERO & PRATELEIRAS UNIFICADAS
    // =========================================================================

    private void safeRebuildHeroAndRails() {
        try {
            rebuildHeroAndRails();
        } catch (Throwable t) {
            android.util.Log.e("LiveTvHub", "Falha ao montar trilhos Ao Vivo: " + t.getMessage(), t);
        }
    }

    private void rebuildHeroAndRails() {
        buildHeroSlidesData();
        if (!heroSlides.isEmpty()) {
            bindHeroSlide(Math.min(currentHeroIdx, heroSlides.size() - 1), false);
        }
        renderAllRails();
    }

    private void buildHeroSlidesData() {
        heroSlides.clear();
        boolean bbbUnlocked = !realBbbChannels.isEmpty();

        // Slide 1: BBB 27 com arte limpa 4:5 do Tadeu Schmidt
        heroSlides.add(new HeroSlide(
                true,
                bbbUnlocked ? "AO VIVO  ·  BBB 27" : "EXCLUSIVO  ·  EM BREVE",
                "BBB 27",
                bbbUnlocked ? "Câmeras 24h da casa liberadas" : "A casa mais vigiada  ·  Câmeras 24h",
                R.drawable.hero_bbb27_tadeu,
                Color.parseColor("#8C4A0E"),
                bbbUnlocked ? realBbbChannels.get(0) : null
        ));

        // Slide 2: Esportes ao Vivo com arte 4:5 cinematográfica de estádio noturno
        List<ChannelGrouper.GroupedChannel> sports = buckets.get("esportes");
        if (sports != null && !sports.isEmpty()) {
            ChannelGrouper.GroupedChannel best = sports.get(0);
            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(best.displayName);
            heroSlides.add(new HeroSlide(
                    false,
                    "AO VIVO  ·  ESPORTES",
                    cleanChannelLabel(best.displayName),
                    (epg != null && !TextUtils.isEmpty(epg.title))
                            ? ("Agora: " + epg.title) : "Transmissão esportiva ao vivo",
                    R.drawable.hero_live_sports,
                    Color.parseColor("#13382C"),
                    best
            ));
        }

        // Slide 3: TV Aberta com arte 4:5 cinematográfica dedicada (sem sala do BBB)
        List<ChannelGrouper.GroupedChannel> aberta = buckets.get("aberta");
        if (aberta != null && !aberta.isEmpty()) {
            ChannelGrouper.GroupedChannel best = aberta.get(0);
            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(best.displayName);
            heroSlides.add(new HeroSlide(
                    false,
                    "AO VIVO  ·  TV ABERTA",
                    cleanChannelLabel(best.displayName),
                    (epg != null && !TextUtils.isEmpty(epg.title))
                            ? ("Agora: " + epg.title) : "Sinal principal ao vivo",
                    R.drawable.hero_live_tv_cinema,
                    Color.parseColor("#16305A"),
                    best
            ));
        }
    }

    private void bindHeroSlide(int index, boolean animate) {
        if (heroSlides.isEmpty()) return;
        currentHeroIdx = Math.max(0, Math.min(index, heroSlides.size() - 1));
        HeroSlide s = heroSlides.get(currentHeroIdx);

        // Crossfade 380ms idêntico à Home
        if (s.photoRes != currentHeroRes) {
            if (animate && currentHeroRes != 0) {
                safeSetImageResource(heroBgBack, currentHeroRes);
                heroBgFront.animate().cancel();
                heroBgFront.setAlpha(0f);
                safeSetImageResource(heroBgFront, s.photoRes);
                heroBgFront.animate().alpha(1f).setDuration(380)
                        .setInterpolator(new DecelerateInterpolator()).start();
            } else {
                safeSetImageResource(heroBgBack, s.photoRes);
                safeSetImageResource(heroBgFront, s.photoRes);
                heroBgFront.setAlpha(1f);
            }
            currentHeroRes = s.photoRes;
        }

        // Ambient glow dinâmico extraído do banner (igual MainActivity)
        int glowColor = resolveAmbientColorForDrawable(s.photoRes, s.fallbackColor);
        if (ambientBg != null) {
            ambientBg.setGlowColor(glowColor, animate);
        }

        boolean showLiveDot = !s.isBbb27 || s.channel != null;
        if (heroLiveDot != null) {
            heroLiveDot.setVisibility(showLiveDot ? View.VISIBLE : View.GONE);
            if (showLiveDot && heroLivePulse != null && !heroLivePulse.isRunning()) {
                heroLivePulse.start();
            } else if (!showLiveDot && heroLivePulse != null && heroLivePulse.isRunning()) {
                heroLivePulse.cancel();
            }
        }

        if (animate && heroTextBlock != null) {
            heroTextBlock.animate().cancel();
            heroTextBlock.setAlpha(0.25f);
            heroTextBlock.setTranslationY(dp(8));
            heroTextBlock.animate().alpha(1f).translationY(0f).setDuration(300)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }

        heroKickerTv.setText(s.kicker);
        heroKickerTv.setTextColor(s.isBbb27 && s.channel == null ? C_GOLD : Color.parseColor("#F87171"));
        heroTitleTv.setText(s.title);
        heroSubTv.setText(s.subtitle);

        if (s.isBbb27 && s.channel == null) {
            boolean reminded = isBbbReminded();
            heroPrimaryIcon.setImageResource(reminded ? R.drawable.ic_check : R.drawable.ic_plus);
            heroPrimaryIcon.setColorFilter(Color.parseColor("#0D1017"), PorterDuff.Mode.SRC_IN);
            heroPrimaryLabel.setText(reminded ? "Lembrete ativado" : "Lembrar estreia");
            heroPrimaryBtn.setOnClickListener(v -> {
                boolean next = !isBbbReminded();
                setBbbReminded(next);
                bindHeroSlide(currentHeroIdx, false);
                Toast.makeText(this,
                        next ? "Lembrete ativado para o BBB 27." : "Lembrete desativado.",
                        Toast.LENGTH_SHORT).show();
            });

            heroSecondaryIcon.setImageResource(R.drawable.ic_channels);
            heroSecondaryIcon.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
            heroSecondaryLabel.setText("Ver câmeras");
            heroSecondaryBtn.setOnClickListener(v -> showBbb27ComingSoonSheet(BBB27_CAMS[0]));
        } else {
            heroPrimaryIcon.setImageResource(R.drawable.ic_play_dark);
            heroPrimaryIcon.clearColorFilter();
            heroPrimaryLabel.setText(s.isBbb27 ? "Assistir BBB 27" : "Assistir");
            heroPrimaryBtn.setOnClickListener(v -> playGroupedChannel(s.channel));

            boolean isFav = isChannelInFavorites(s.channel);
            heroSecondaryIcon.setImageResource(isFav ? R.drawable.ic_check : R.drawable.ic_plus);
            heroSecondaryIcon.setColorFilter(isFav ? C_GOLD : C_WHITE, PorterDuff.Mode.SRC_IN);
            heroSecondaryLabel.setText(isFav ? "Na lista" : "Minha lista");
            heroSecondaryBtn.setOnClickListener(v -> {
                if (s.channel != null && s.channel.primary != null) {
                    AppExecutors.io(() -> {
                        CatalogDb db = CatalogDb.get(getApplicationContext());
                        if (db != null) db.toggleFavorite(s.channel.primary);
                        List<CatalogDb.Item> updatedFavs = (db != null) ? db.getFavoritesByType(0) : null;
                        mainHandler.post(() -> {
                            if (isDestroyedFlag || isFinishing()) return;
                            favItems = new ArrayList<>();
                            if (updatedFavs != null) {
                                for (CatalogDb.Item it : updatedFavs) {
                                    if (it != null && !AdultContentFilter.isAdultItem(it) && !ContentFilter.isItemBlocked(0, it.name, it.seriesName, it.grp)) favItems.add(it);
                                }
                            }
                            bindHeroSlide(currentHeroIdx, false);
                            Toast.makeText(this,
                                    isChannelInFavorites(s.channel) ? "Adicionado à sua lista" : "Removido da sua lista",
                                    Toast.LENGTH_SHORT).show();
                        });
                    });
                }
            });
        }

        renderHeroDots();
    }

    private boolean isChannelInFavorites(ChannelGrouper.GroupedChannel gc) {
        if (gc == null || gc.primary == null || TextUtils.isEmpty(gc.primary.url) || favItems == null) return false;
        for (CatalogDb.Item it : favItems) {
            if (it != null && gc.primary.url.equals(it.url)) return true;
        }
        return false;
    }

    private void renderHeroDots() {
        if (heroDotsRow == null) return;
        heroDotsRow.removeAllViews();
        if (heroSlides.size() <= 1) return;
        for (int i = 0; i < heroSlides.size(); i++) {
            final int target = i;
            boolean active = (i == currentHeroIdx);
            View dot = new View(this);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(4));
            bg.setColor(active ? C_GOLD_PILL : Color.parseColor("#55FFFFFF"));
            dot.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    dp(active ? 24 : 7), dp(5));
            lp.setMargins(dp(3), 0, dp(3), 0);
            dot.setLayoutParams(lp);
            dot.setOnClickListener(v -> {
                bindHeroSlide(target, true);
                startHeroTicker();
            });
            heroDotsRow.addView(dot);
        }
    }

    private boolean isBbbReminded() {
        return getSharedPreferences(PREF_LIVE_HUB, MODE_PRIVATE).getBoolean(KEY_BBB27_REMIND, false);
    }

    private void setBbbReminded(boolean on) {
        getSharedPreferences(PREF_LIVE_HUB, MODE_PRIVATE).edit().putBoolean(KEY_BBB27_REMIND, on).apply();
    }

    private void renderAllRails() {
        if (railsContainer == null) return;
        railsContainer.removeAllViews();

        // 1. Continuar na TV (unificado no padrão 16:10)
        if (!recentItems.isEmpty() || !favItems.isEmpty()) {
            railsContainer.addView(buildRecentRail());
        }

        // 2. BBB 27 · Câmeras 24h (cards 16:9 cinematográficos)
        railsContainer.addView(buildBbb27Rail());

        // 3. TV Aberta (16:10 unificado)
        List<ChannelGrouper.GroupedChannel> aberta = buckets.get("aberta");
        if (aberta != null && !aberta.isEmpty()) {
            railsContainer.addView(buildUnifiedChannelRail("TV Aberta", ThematicCardArtView.THEME_ABERTA, aberta, 14, "Ver todos ›",
                    v -> showCategorySheet("TV Aberta", aberta)));
        }

        // 4. Jogos & Lutas ao Vivo (16:10 unificado + atalho Central de Esportes)
        List<ChannelGrouper.GroupedChannel> esportes = buckets.get("esportes");
        if (esportes != null && !esportes.isEmpty()) {
            railsContainer.addView(buildUnifiedChannelRail("Jogos & Lutas ao Vivo", ThematicCardArtView.THEME_ESPORTES, esportes, 14, "Central de Esportes ›",
                    v -> {
                        try {
                            startActivity(new Intent(this, SportsHubActivity.class));
                        } catch (Throwable ignored) {}
                    }));
        }

        // 5. Filmes & Séries na TV (16:10 unificado)
        List<ChannelGrouper.GroupedChannel> cinema = buckets.get("cinema");
        if (cinema != null && !cinema.isEmpty()) {
            railsContainer.addView(buildUnifiedChannelRail("Filmes & Séries na TV", ThematicCardArtView.THEME_CINEMA, cinema, 16, "Ver todos ›",
                    v -> showCategorySheet("Filmes & Séries na TV", cinema)));
        }

        // 6. Infantil & Desenhos (16:10 unificado)
        List<ChannelGrouper.GroupedChannel> infantil = buckets.get("infantil");
        if (infantil != null && !infantil.isEmpty()) {
            railsContainer.addView(buildUnifiedChannelRail("Infantil & Desenhos", ThematicCardArtView.THEME_INFANTIL, infantil, 14, "Ver todos ›",
                    v -> showCategorySheet("Infantil & Desenhos", infantil)));
        }

        // 7. Notícias 24h (16:10 unificado)
        List<ChannelGrouper.GroupedChannel> noticias = buckets.get("noticias");
        if (noticias != null && !noticias.isEmpty()) {
            railsContainer.addView(buildUnifiedChannelRail("Notícias 24h", ThematicCardArtView.THEME_NOTICIAS, noticias, 14, "Ver todos ›",
                    v -> showCategorySheet("Notícias 24h", noticias)));
        }

        // 8. Documentários (16:10 unificado)
        List<ChannelGrouper.GroupedChannel> docs = buckets.get("docs");
        if (docs != null && !docs.isEmpty()) {
            railsContainer.addView(buildUnifiedChannelRail("Documentários", ThematicCardArtView.THEME_DOCS, docs, 14, "Ver todos ›",
                    v -> showCategorySheet("Documentários", docs)));
        }

        // 9. Explorar todas as categorias
        if (!rawCategories.isEmpty()) {
            railsContainer.addView(buildFooterAllCategories());
        }
    }

    private LinearLayout makeRailHeader(String title, String actionText, View.OnClickListener onAction) {
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(16), dp(22), dp(16), dp(10));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(C_WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, UiScale.ssp(this, 17));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(tv);

        if (!TextUtils.isEmpty(actionText) && onAction != null) {
            TextView act = new TextView(this);
            act.setText(actionText);
            act.setTextColor(C_GOLD);
            act.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            act.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            act.setPadding(dp(10), dp(4), 0, dp(4));
            act.setOnClickListener(onAction);
            hdr.addView(act);
        }
        return hdr;
    }

    private HorizontalScrollView makeRailScroller(LinearLayout innerRow) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setClipToPadding(false);
        innerRow.setOrientation(LinearLayout.HORIZONTAL);
        innerRow.setPadding(dp(16), 0, dp(16), dp(4));
        hsv.addView(innerRow);
        return hsv;
    }

    // =========================================================================
    // CARD UNIFICADO 16:10 (ZERO "LOGO DENTRO DE CAIXA DENTRO DE CAIXA")
    // =========================================================================

    private View buildUnifiedChannelTile(String rawName, String logoUrl, EpgHelper.NowInfo epg,
                                         int cardTheme, boolean accentGoldTop, View.OnClickListener onClick) {
        int cardW = UiScale.sdp(this, 162);
        int canvasH = UiScale.sdp(this, 98);
        String cleanName = cleanChannelLabel(rawName);
        int brand = pickBrandColor(cleanName);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
        colLp.rightMargin = dp(12);
        col.setLayoutParams(colLp);

        // Canvas 16:10 com gradiente tonal suave (sem caixa interna ao redor do logo!)
        FrameLayout canvas = new FrameLayout(this);
        GradientDrawable canvasBg = ditheredGrad(GradientDrawable.Orientation.TL_BR, new int[] {
                adjustAlpha(brand, 0.30f),
                Color.parseColor("#0E121C"),
                Color.parseColor("#0A0D14")
        });
        canvasBg.setCornerRadius(dp(14));
        canvasBg.setStroke(dp(1), accentGoldTop ? Color.parseColor("#44E8BC66") : C_STROKE);
        if (Build.VERSION.SDK_INT >= 21) {
            canvas.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#2AFFFFFF")), canvasBg, null));
            canvas.setClipToOutline(true);
        } else {
            canvas.setBackground(canvasBg);
        }
        canvas.setLayoutParams(new LinearLayout.LayoutParams(cardW, canvasH));

        // Arte temática sutil por categoria (Ideia 7 — 60 fps em Canvas nativo, zero alocação em onDraw)
        ThematicCardArtView artView = new ThematicCardArtView(this, cardTheme);
        canvas.addView(artView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Fallback tipográfico limpo flutuando direto no canvas (sem caixinha)
        TextView wordmark = new TextView(this);
        wordmark.setText(shortBrandMark(cleanName));
        wordmark.setTextColor(C_WHITE);
        wordmark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        wordmark.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        wordmark.setLetterSpacing(0.06f);
        wordmark.setGravity(Gravity.CENTER);
        wordmark.setMaxLines(2);
        wordmark.setShadowLayer(8f, 0f, 2f, Color.parseColor("#AA000000"));
        wordmark.setPadding(dp(16), dp(10), dp(16), dp(10));
        canvas.addView(wordmark, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Logo real flutuando livre com respiro generoso (ZERO fundo/borda extra!)
        if (!TextUtils.isEmpty(logoUrl) && logoUrl.trim().startsWith("http")) {
            final ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(dp(22), dp(18), dp(22), dp(18));
            iv.setVisibility(View.INVISIBLE);
            canvas.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            final String reqUrl = logoUrl.trim();
            iv.setTag(reqUrl);
            ImageLoader.get(this).loadLogoWithCallback(reqUrl, bmp -> {
                if (isDestroyedFlag || isFinishing()) return;
                try {
                    if (bmp != null && !bmp.isRecycled() && reqUrl.equals(iv.getTag())) {
                        iv.setImageBitmap(bmp);
                        iv.setAlpha(0f);
                        iv.setVisibility(View.VISIBLE);
                        iv.animate().alpha(1f).setDuration(180).start();
                        wordmark.setVisibility(View.GONE);
                    }
                } catch (Throwable ignored) {}
            });
        }

        // Pontinho discreto Ao Vivo no canto superior esquerdo
        View liveDot = new View(this);
        GradientDrawable dotShape = new GradientDrawable();
        dotShape.setShape(GradientDrawable.OVAL);
        dotShape.setColor(C_LIVE);
        liveDot.setBackground(dotShape);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dp(6), dp(6), Gravity.TOP | Gravity.START);
        dotLp.setMargins(dp(10), dp(10), 0, 0);
        canvas.addView(liveDot, dotLp);

        // Barra de progresso fina na base SOMENTE quando existe progresso real do EPG
        if (epg != null && epg.progressPct > 0) {
            int pct = Math.max(4, Math.min(100, epg.progressPct));
            FrameLayout track = new FrameLayout(this);
            track.setBackgroundColor(Color.parseColor("#24FFFFFF"));
            View fill = new View(this);
            fill.setBackgroundColor(C_GOLD);
            int fillW = Math.round(cardW * (pct / 100f));
            track.addView(fill, new FrameLayout.LayoutParams(fillW, ViewGroup.LayoutParams.MATCH_PARENT));
            canvas.addView(track, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(2), Gravity.BOTTOM));
        }

        col.addView(canvas);

        // Legenda editorial FORA do card (direto no fundo #07090E)
        TextView nameTv = new TextView(this);
        nameTv.setText(cleanName);
        nameTv.setTextColor(C_WHITE);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nameTv.setMaxLines(1);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = dp(8);
        nameTv.setLayoutParams(nLp);
        col.addView(nameTv);

        TextView subTv = new TextView(this);
        String subText = (epg != null && !TextUtils.isEmpty(epg.title)) ? epg.title : "Ao vivo";
        subTv.setText(subText);
        subTv.setTextColor(C_MUTED);
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        subTv.setMaxLines(1);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        subTv.setLayoutParams(sLp);
        col.addView(subTv);

        attachPressScale(col, 0.96f);
        col.setOnClickListener(onClick);
        return col;
    }

    private View buildRecentRail() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader("Continuar na TV", null, null));

        LinearLayout row = new LinearLayout(this);
        Set<String> seen = new HashSet<>();
        List<CatalogDb.Item> merged = new ArrayList<>();
        for (CatalogDb.Item it : recentItems) {
            if (it != null && !TextUtils.isEmpty(it.url) && seen.add(it.url)) merged.add(it);
        }
        for (CatalogDb.Item it : favItems) {
            if (it != null && !TextUtils.isEmpty(it.url) && seen.add(it.url)) merged.add(it);
        }

        int lim = Math.min(10, merged.size());
        for (int i = 0; i < lim; i++) {
            final CatalogDb.Item it = merged.get(i);
            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(it.name);
            row.addView(buildUnifiedChannelTile(it.name, it.logo, epg, inferCardTheme(it.name, it.grp), true, v -> playRawItem(it)));
        }
        sec.addView(makeRailScroller(row));
        return sec;
    }

    private View buildUnifiedChannelRail(String title, int cardTheme, List<ChannelGrouper.GroupedChannel> list,
                                         int limit, String actionText, View.OnClickListener onAction) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader(title, actionText, onAction));

        LinearLayout row = new LinearLayout(this);
        int lim = Math.min(limit, list.size());
        for (int i = 0; i < lim; i++) {
            final ChannelGrouper.GroupedChannel gc = list.get(i);
            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
            row.addView(buildUnifiedChannelTile(gc.displayName, gcLogo(gc), epg, cardTheme, false,
                    v -> playGroupedChannel(gc)));
        }
        sec.addView(makeRailScroller(row));
        return sec;
    }

    private static int inferCardTheme(String name, String grp) {
        String s = ((name != null ? name : "") + " " + (grp != null ? grp : "")).toLowerCase(Locale.ROOT);
        if (s.contains("esport") || s.contains("sport") || s.contains("espn") || s.contains("premiere")
                || s.contains("combate") || s.contains("ufc") || s.contains("futebol") || s.contains("caze")) {
            return ThematicCardArtView.THEME_ESPORTES;
        }
        if (s.contains("infantil") || s.contains("kids") || s.contains("cartoon") || s.contains("gloob")
                || s.contains("disney") || s.contains("nick") || s.contains("boomerang") || s.contains("discovery kids")) {
            return ThematicCardArtView.THEME_INFANTIL;
        }
        if (s.contains("hbo") || s.contains("telecine") || s.contains("cine") || s.contains("filme")
                || s.contains("tnt") || s.contains("warner") || s.contains("universal") || s.contains("axn")
                || s.contains("sony") || s.contains("space") || s.contains("megapix") || s.contains("paramount")) {
            return ThematicCardArtView.THEME_CINEMA;
        }
        if (s.contains("news") || s.contains("notic") || s.contains("cnn") || s.contains("jovem pan")
                || s.contains("jornal")) {
            return ThematicCardArtView.THEME_NOTICIAS;
        }
        if (s.contains("doc") || s.contains("discovery") || s.contains("history") || s.contains("natgeo")
                || s.contains("national geographic") || s.contains("animal planet")) {
            return ThematicCardArtView.THEME_DOCS;
        }
        return ThematicCardArtView.THEME_ABERTA;
    }

    /**
     * Ideia 7: Arte temática sutil por categoria em Canvas nativo (60 fps, hardware-accelerated,
     * zero alocação em onDraw). Mantém o centro escuro/neutro para contraste universal de logos.
     */
    private static final class ThematicCardArtView extends View {
        static final int THEME_ABERTA = 0;
        static final int THEME_ESPORTES = 1;
        static final int THEME_CINEMA = 2;
        static final int THEME_INFANTIL = 3;
        static final int THEME_NOTICIAS = 4;
        static final int THEME_DOCS = 5;

        private final int theme;
        private final float density;
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint beamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint[] bokehPaints = new Paint[5];
        private final float[] bokehX = new float[5];
        private final float[] bokehY = new float[5];
        private final float[] bokehR = new float[5];
        private final Path beamLeft = new Path();
        private final Path beamRight = new Path();
        private final Path[] docPaths = new Path[3];
        private final RectF arcRect = new RectF();
        private int vw, vh;

        ThematicCardArtView(Context ctx, int theme) {
            super(ctx);
            this.theme = theme;
            this.density = ctx.getResources().getDisplayMetrics().density;
            strokePaint.setStyle(Paint.Style.STROKE);
            beamPaint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < bokehPaints.length; i++) {
                bokehPaints[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
            }
            for (int i = 0; i < docPaths.length; i++) {
                docPaths[i] = new Path();
            }
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            vw = w;
            vh = h;
            if (w <= 0 || h <= 0) return;

            switch (theme) {
                case THEME_ABERTA: {
                    glowPaint.setShader(new RadialGradient(
                            w * 0.50f, h * 0.98f, Math.max(w, h) * 0.72f,
                            Color.argb(46, 48, 122, 240), Color.TRANSPARENT, Shader.TileMode.CLAMP));
                    strokePaint.setColor(Color.argb(34, 150, 198, 255));
                    strokePaint.setStrokeWidth(Math.max(1f, density * 1.1f));
                    break;
                }
                case THEME_ESPORTES: {
                    glowPaint.setShader(new RadialGradient(
                            w * 0.50f, 0f, Math.max(w, h) * 0.78f,
                            Color.argb(44, 210, 44, 48), Color.TRANSPARENT, Shader.TileMode.CLAMP));
                    beamPaint.setShader(new LinearGradient(
                            0f, 0f, 0f, h,
                            new int[]{Color.argb(32, 255, 205, 205), Color.argb(12, 255, 190, 190), Color.TRANSPARENT},
                            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                    beamLeft.reset();
                    beamLeft.moveTo(0f, 0f);
                    beamLeft.lineTo(w * 0.22f, 0f);
                    beamLeft.lineTo(w * 0.68f, h);
                    beamLeft.lineTo(w * 0.26f, h);
                    beamLeft.close();
                    beamRight.reset();
                    beamRight.moveTo(w, 0f);
                    beamRight.lineTo(w * 0.78f, 0f);
                    beamRight.lineTo(w * 0.32f, h);
                    beamRight.lineTo(w * 0.74f, h);
                    beamRight.close();
                    break;
                }
                case THEME_CINEMA: {
                    glowPaint.setShader(new RadialGradient(
                            w * 0.84f, h * 0.18f, Math.max(w, h) * 0.70f,
                            Color.argb(42, 134, 78, 232), Color.TRANSPARENT, Shader.TileMode.CLAMP));
                    float[][] specs = {
                            {0.15f, 0.22f, 0.18f},
                            {0.86f, 0.24f, 0.22f},
                            {0.76f, 0.78f, 0.16f},
                            {0.22f, 0.82f, 0.19f},
                            {0.92f, 0.62f, 0.13f}
                    };
                    float baseR = Math.min(w, h);
                    for (int i = 0; i < specs.length; i++) {
                        bokehX[i] = w * specs[i][0];
                        bokehY[i] = h * specs[i][1];
                        bokehR[i] = Math.max(4f, baseR * specs[i][2]);
                        bokehPaints[i].setShader(new RadialGradient(
                                bokehX[i], bokehY[i], bokehR[i],
                                new int[]{Color.argb(30, 204, 178, 255), Color.argb(14, 186, 152, 255), Color.TRANSPARENT},
                                new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
                    }
                    break;
                }
                case THEME_INFANTIL: {
                    glowPaint.setShader(new RadialGradient(
                            w * 0.18f, h * 0.86f, Math.max(w, h) * 0.72f,
                            Color.argb(44, 32, 192, 162), Color.TRANSPARENT, Shader.TileMode.CLAMP));
                    strokePaint.setColor(Color.argb(40, 148, 242, 224));
                    strokePaint.setStrokeWidth(Math.max(1f, density * 1.2f));
                    float[][] rings = {
                            {0.14f, 0.24f, 0.11f},
                            {0.88f, 0.20f, 0.13f},
                            {0.85f, 0.80f, 0.09f},
                            {0.16f, 0.80f, 0.12f},
                            {0.52f, 0.14f, 0.06f}
                    };
                    float baseR = Math.min(w, h);
                    for (int i = 0; i < rings.length; i++) {
                        bokehX[i] = w * rings[i][0];
                        bokehY[i] = h * rings[i][1];
                        bokehR[i] = Math.max(3f, baseR * rings[i][2]);
                    }
                    break;
                }
                case THEME_NOTICIAS: {
                    glowPaint.setShader(new RadialGradient(
                            w * 0.88f, h * 0.50f, Math.max(w, h) * 0.68f,
                            Color.argb(40, 74, 148, 220), Color.TRANSPARENT, Shader.TileMode.CLAMP));
                    strokePaint.setColor(Color.argb(30, 175, 212, 250));
                    strokePaint.setStrokeWidth(Math.max(1f, density * 1.0f));
                    break;
                }
                case THEME_DOCS:
                default: {
                    glowPaint.setShader(new RadialGradient(
                            w * 0.20f, h * 0.22f, Math.max(w, h) * 0.70f,
                            Color.argb(38, 196, 152, 74), Color.TRANSPARENT, Shader.TileMode.CLAMP));
                    strokePaint.setColor(Color.argb(28, 226, 206, 162));
                    strokePaint.setStrokeWidth(Math.max(1f, density * 1.0f));
                    for (int k = 0; k < docPaths.length; k++) {
                        Path dp = docPaths[k];
                        dp.reset();
                        float y0 = h * (0.18f + k * 0.30f);
                        dp.moveTo(0f, y0);
                        dp.cubicTo(w * 0.33f, y0 - h * 0.14f, w * 0.66f, y0 + h * 0.14f, w, y0 - h * 0.05f);
                    }
                    break;
                }
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (vw <= 0 || vh <= 0) return;
            canvas.drawRect(0f, 0f, vw, vh, glowPaint);

            switch (theme) {
                case THEME_ABERTA: {
                    float cx = vw * 0.50f;
                    float cy = vh * 1.04f;
                    float minDim = Math.min(vw, vh);
                    for (int i = 1; i <= 4; i++) {
                        float r = minDim * (0.34f + i * 0.24f);
                        arcRect.set(cx - r, cy - r, cx + r, cy + r);
                        canvas.drawArc(arcRect, 180f, 180f, false, strokePaint);
                    }
                    break;
                }
                case THEME_ESPORTES: {
                    canvas.drawPath(beamLeft, beamPaint);
                    canvas.drawPath(beamRight, beamPaint);
                    break;
                }
                case THEME_CINEMA: {
                    for (int i = 0; i < bokehPaints.length; i++) {
                        canvas.drawCircle(bokehX[i], bokehY[i], bokehR[i], bokehPaints[i]);
                    }
                    break;
                }
                case THEME_INFANTIL: {
                    for (int i = 0; i < bokehX.length; i++) {
                        canvas.drawCircle(bokehX[i], bokehY[i], bokehR[i], strokePaint);
                    }
                    break;
                }
                case THEME_NOTICIAS: {
                    float cx = vw * 0.96f;
                    float cy = vh * 0.50f;
                    float r = vh * 0.62f;
                    canvas.drawCircle(cx, cy, r, strokePaint);
                    arcRect.set(cx - r * 0.55f, cy - r, cx + r * 0.55f, cy + r);
                    canvas.drawOval(arcRect, strokePaint);
                    canvas.drawLine(cx - r, cy, cx + r, cy, strokePaint);
                    break;
                }
                case THEME_DOCS:
                default: {
                    for (Path dp : docPaths) {
                        canvas.drawPath(dp, strokePaint);
                    }
                    break;
                }
            }
        }
    }

    // =========================================================================
    // BBB 27 · CÂMERAS 24H (Cards 16:9 cinematográficos com artes limpas)
    // =========================================================================

    private View buildBbb27Rail() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader("BBB 27 · Câmeras 24h", "Sobre ›", v -> showBbb27ComingSoonSheet(BBB27_CAMS[0])));

        LinearLayout row = new LinearLayout(this);
        int cardW = UiScale.sdp(this, 236);
        int cardH = UiScale.sdp(this, 132);

        for (int i = 0; i < BBB27_CAMS.length; i++) {
            final BbbCamSpec cam = BBB27_CAMS[i];
            final ChannelGrouper.GroupedChannel realCh = (i < realBbbChannels.size()) ? realBbbChannels.get(i) : null;

            FrameLayout card = new FrameLayout(this);
            card.setBackground(roundBg(C_CARD, 14, Color.parseColor("#24FFFFFF"), 1));
            if (Build.VERSION.SDK_INT >= 21) card.setClipToOutline(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, cardH);
            lp.rightMargin = dp(12);
            card.setLayoutParams(lp);

            ImageView bg = new ImageView(this);
            safeSetImageResource(bg, cam.photoRes);
            bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(bg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View scrim = new View(this);
            scrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                    Color.TRANSPARENT, Color.parseColor("#3307090E"), Color.parseColor("#E607090E")
            }));
            card.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(12), dp(8), dp(12), dp(10));
            card.addView(info, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            TextView badge = new TextView(this);
            badge.setText(realCh != null ? "AO VIVO" : "EM BREVE");
            badge.setTextColor(realCh != null ? Color.parseColor("#F87171") : C_GOLD);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            badge.setLetterSpacing(0.12f);
            info.addView(badge);

            TextView titleTv = new TextView(this);
            titleTv.setText(cam.title);
            titleTv.setTextColor(C_WHITE);
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            titleTv.setMaxLines(1);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(titleTv);

            TextView subTv = new TextView(this);
            subTv.setText(cam.subtitle);
            subTv.setTextColor(Color.parseColor("#C7CFDE"));
            subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            subTv.setMaxLines(1);
            subTv.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(subTv);

            attachPressScale(card, 0.96f);
            card.setOnClickListener(v -> {
                if (realCh != null) playGroupedChannel(realCh);
                else showBbb27ComingSoonSheet(cam);
            });
            row.addView(card);
        }

        sec.addView(makeRailScroller(row));
        return sec;
    }

    private View buildFooterAllCategories() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(16), dp(26), dp(16), dp(8));

        TextView btn = new TextView(this);
        btn.setText("Explorar todas as " + rawCategories.size() + " categorias  ›");
        btn.setTextColor(C_WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(rippleCard(C_SURFACE, 14, C_STROKE, 1));
        btn.setPadding(dp(18), dp(14), dp(18), dp(14));
        attachPressScale(btn, 0.97f);
        btn.setOnClickListener(v -> showRawCategoriesSheet());
        wrap.addView(btn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    // =========================================================================
    // AMBIENT HERO GLOW VIEW & EXTRAÇÃO DE COR (Idêntico ao MainActivity.java)
    // =========================================================================

    private int resolveAmbientColorForDrawable(int resId, int fallbackColor) {
        if (resId == 0) return fallbackColor;
        int cached = ambientColorCache.get(resId, 0);
        if (cached != 0) return cached;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 4;
            Bitmap bmp = BitmapFactory.decodeResource(getResources(), resId, opts);
            if (bmp != null) {
                int extracted = extractAmbientColor(bmp);
                bmp.recycle();
                ambientColorCache.put(resId, extracted);
                return extracted;
            }
        } catch (Throwable ignored) {}
        ambientColorCache.put(resId, fallbackColor);
        return fallbackColor;
    }

    private static int extractAmbientColor(Bitmap bmp) {
        if (bmp == null || bmp.isRecycled()) return Color.parseColor("#1B2D45");
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w <= 0 || h <= 0) return Color.parseColor("#1B2D45");
        int maxY = Math.max(1, (int) (h * 0.72f));
        int stepX = Math.max(1, w / 12);
        int stepY = Math.max(1, maxY / 12);
        double sumR = 0, sumG = 0, sumB = 0, sumW = 0;
        float[] hsv = new float[3];
        for (int y = 0; y < maxY; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int px = bmp.getPixel(x, y);
                int r = Color.red(px), g = Color.green(px), b = Color.blue(px);
                Color.RGBToHSV(r, g, b, hsv);
                if (hsv[2] < 0.12f || (hsv[2] > 0.94f && hsv[1] < 0.12f)) continue;
                double weight = 0.35 + (hsv[1] * 2.4);
                sumR += r * weight;
                sumG += g * weight;
                sumB += b * weight;
                sumW += weight;
            }
        }
        if (sumW <= 0.001) return Color.parseColor("#1B2D45");
        int avgR = Math.min(255, Math.max(0, (int) Math.round(sumR / sumW)));
        int avgG = Math.min(255, Math.max(0, (int) Math.round(sumG / sumW)));
        int avgB = Math.min(255, Math.max(0, (int) Math.round(sumB / sumW)));
        Color.RGBToHSV(avgR, avgG, avgB, hsv);
        hsv[1] = Math.max(0.28f, Math.min(0.72f, hsv[1] * 1.18f));
        hsv[2] = Math.max(0.24f, Math.min(0.42f, hsv[2] * 0.62f));
        return Color.HSVToColor(hsv);
    }

    private static final class AmbientHeroGlowView extends View {
        private static final int BASE_DARK = 0xFF07090E;
        private int glowColor = 0xFF8C4A0E;
        private ValueAnimator colorAnim;
        private final Paint topWashPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint coreAuraPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint edgeVignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private int lastW = 0, lastH = 0, lastColor = 0;

        AmbientHeroGlowView(Context ctx) {
            super(ctx);
            setLayerType(LAYER_TYPE_HARDWARE, null);
        }

        void setGlowColor(int targetColor, boolean animate) {
            if (colorAnim != null) colorAnim.cancel();
            if (!animate || glowColor == targetColor) {
                glowColor = targetColor;
                invalidate();
                return;
            }
            int start = glowColor;
            colorAnim = ValueAnimator.ofObject(new ArgbEvaluator(), start, targetColor);
            colorAnim.setDuration(420);
            colorAnim.addUpdateListener(a -> {
                glowColor = (Integer) a.getAnimatedValue();
                invalidate();
            });
            colorAnim.start();
        }

        private void rebuildShaders(int w, int h) {
            lastW = w;
            lastH = h;
            lastColor = glowColor;
            int r = Color.red(glowColor);
            int g = Color.green(glowColor);
            int b = Color.blue(glowColor);

            topWashPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h * 0.78f,
                    new int[] {
                            Color.argb(215, r, g, b),
                            Color.argb(175, r, g, b),
                            Color.argb(115, r, g, b),
                            Color.argb(52, r, g, b),
                            Color.argb(14, r, g, b),
                            0x0007090E
                    },
                    new float[] { 0f, 0.22f, 0.46f, 0.70f, 0.88f, 1f },
                    Shader.TileMode.CLAMP));

            int hr = Math.min(255, Math.round(r * 1.18f));
            int hg = Math.min(255, Math.round(g * 1.18f));
            int hb = Math.min(255, Math.round(b * 1.18f));
            float radius = Math.max(w * 0.86f, h * 0.56f);
            coreAuraPaint.setShader(new RadialGradient(
                    w * 0.50f, h * 0.30f, Math.max(1f, radius),
                    new int[] {
                            Color.argb(190, hr, hg, hb),
                            Color.argb(145, r, g, b),
                            Color.argb(88, r, g, b),
                            Color.argb(36, r, g, b),
                            Color.argb(10, r, g, b),
                            0x0007090E
                    },
                    new float[] { 0f, 0.24f, 0.48f, 0.70f, 0.88f, 1f },
                    Shader.TileMode.CLAMP));

            edgeVignettePaint.setShader(new LinearGradient(
                    0f, h * 0.48f, 0f, h,
                    new int[] { 0x0007090E, 0x6607090E, 0xCC07090E, BASE_DARK },
                    new float[] { 0f, 0.42f, 0.78f, 1f },
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (w != lastW || h != lastH || glowColor != lastColor) {
                rebuildShaders(w, h);
            }
            canvas.drawColor(BASE_DARK);
            canvas.drawRect(0f, 0f, w, h, topWashPaint);
            canvas.drawRect(0f, 0f, w, h, coreAuraPaint);
            canvas.drawRect(0f, 0f, w, h, edgeVignettePaint);
        }
    }

    // =========================================================================
    // CORES DE MARCA, LOGOS LIMPOS PARA LISTAS & SANITIZAÇÃO DE NOMES
    // =========================================================================

    private void safeSetImageResource(ImageView iv, int resId) {
        if (iv == null || resId == 0) return;
        try {
            iv.setImageResource(resId);
        } catch (Throwable ignored) {}
    }

    /**
     * Logo limpo para linhas de Busca e Sheets de Categorias (sem borda/caixa dupla).
     */
    private View makeCleanRowLogo(String logoUrl, String cleanName, int sizeDp) {
        FrameLayout box = new FrameLayout(this);
        int brand = pickBrandColor(cleanName);
        GradientDrawable bg = ditheredGrad(GradientDrawable.Orientation.TL_BR, new int[] {
                adjustAlpha(brand, 0.30f), Color.parseColor("#0D1018")
        });
        bg.setCornerRadius(dp(10));
        box.setBackground(bg);
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));

        TextView brandTv = new TextView(this);
        brandTv.setText(shortBrandMark(cleanName));
        brandTv.setTextColor(C_WHITE);
        brandTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        brandTv.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        brandTv.setGravity(Gravity.CENTER);
        brandTv.setMaxLines(2);
        box.addView(brandTv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (!TextUtils.isEmpty(logoUrl) && logoUrl.trim().startsWith("http")) {
            final ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(dp(5), dp(5), dp(5), dp(5));
            iv.setVisibility(View.INVISIBLE);
            box.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            final String reqUrl = logoUrl.trim();
            iv.setTag(reqUrl);
            ImageLoader.get(this).loadLogoWithCallback(reqUrl, bmp -> {
                if (isDestroyedFlag || isFinishing()) return;
                try {
                    if (bmp != null && !bmp.isRecycled() && reqUrl.equals(iv.getTag())) {
                        iv.setImageBitmap(bmp);
                        iv.setAlpha(0f);
                        iv.setVisibility(View.VISIBLE);
                        iv.animate().alpha(1f).setDuration(160).start();
                        brandTv.setVisibility(View.GONE);
                    }
                } catch (Throwable ignored) {}
            });
        }
        return box;
    }

    private static int pickBrandColor(String raw) {
        String n = norm(raw);
        if (n.contains("globonews")) return Color.parseColor("#8B1A24");
        if (n.contains("globo")) return Color.parseColor("#1D4ED8");
        if (n.contains("sportv")) return Color.parseColor("#166534");
        if (n.contains("premiere")) return Color.parseColor("#15803D");
        if (n.contains("espn")) return Color.parseColor("#B91C1C");
        if (n.contains("caze")) return Color.parseColor("#B45309");
        if (n.contains("combate") || n.contains("ufc")) return Color.parseColor("#991B1B");
        if (n.contains("hbo")) return Color.parseColor("#4C1D95");
        if (n.contains("telecine") || n.contains("tc ")) return Color.parseColor("#9F1239");
        if (n.contains("tnt")) return Color.parseColor("#6D28D9");
        if (n.contains("cnn") || n.contains("jovem pan")) return Color.parseColor("#991B1B");
        if (n.contains("sbt")) return Color.parseColor("#1E40AF");
        if (n.contains("record")) return Color.parseColor("#0369A1");
        if (n.contains("band")) return Color.parseColor("#0F766E");
        if (n.contains("discovery") || n.contains("animal")) return Color.parseColor("#0F766E");
        if (n.contains("nat geo") || n.contains("national")) return Color.parseColor("#A16207");
        if (n.contains("cartoon") || n.contains("gloob") || n.contains("disney")) return Color.parseColor("#7E22CE");
        int[] palette = new int[] {
                Color.parseColor("#1E3A5F"), Color.parseColor("#3B1D5E"),
                Color.parseColor("#1B4332"), Color.parseColor("#5C1922"),
                Color.parseColor("#4A2511")
        };
        return palette[(n.hashCode() & 0x7fffffff) % palette.length];
    }

    private static String shortBrandMark(String raw) {
        String n = norm(raw);
        if (n.contains("globonews")) return "GNEWS";
        if (n.contains("globo")) return "GLOBO";
        if (n.contains("sportv")) return "SPORTV";
        if (n.contains("premiere")) return "PREM";
        if (n.contains("espn")) return "ESPN";
        if (n.contains("caze")) return "CAZÉ";
        if (n.contains("combate")) return "COMB";
        if (n.contains("hbo")) return "HBO";
        if (n.contains("telecine") || n.contains("tc ")) return "TC";
        if (n.contains("megapix")) return "MPIX";
        if (n.contains("tnt")) return "TNT";
        if (n.contains("cnn")) return "CNN";
        if (n.contains("jovem pan")) return "JP";
        if (n.contains("sbt")) return "SBT";
        if (n.contains("record")) return "REC";
        if (n.contains("band")) return "BAND";
        if (n.contains("discovery")) return "DISC";
        if (n.contains("cartoon")) return "CN";
        if (n.contains("gloob")) return "GLOOB";
        if (n.contains("disney")) return "DISNEY";
        String clean = (raw == null ? "TV" : raw).replaceAll("[^A-Za-z0-9 ]", " ").trim();
        if (clean.length() <= 5) return clean.toUpperCase(Locale.ROOT);
        String[] parts = clean.split("\\s+");
        if (parts[0].length() <= 5) return parts[0].toUpperCase(Locale.ROOT);
        return clean.substring(0, 4).toUpperCase(Locale.ROOT);
    }

    /**
     * Sanitiza o nome para exibição visual limpa (remove ARG |, PT:, USA:, [M], FHD/HD)
     * sem alterar o nome bruto usado em EpgHelper e PlayerActivity.
     */
    private static String cleanChannelLabel(String raw) {
        if (TextUtils.isEmpty(raw)) return "Canal";
        String c = raw.trim();
        c = RX_COUNTRY_PREFIX.matcher(c).replaceFirst("");
        c = RX_BRACKET_TAGS.matcher(c).replaceAll(" ");
        c = c.replace('|', ' ');
        c = RX_QUALITY_WORDS.matcher(c).replaceAll(" ");
        c = c.replaceAll("\\s+", " ").replaceAll("^[\\s\\-:]+|[\\s\\-:]+$", "").trim();
        if (c.isEmpty()) return raw.trim();

        String[] words = c.split("\\s+");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            if (w.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            String up = w.toUpperCase(Locale.ROOT);
            if (UPPER_ACRONYMS.contains(up)) {
                out.append(up);
            } else if ("SPORTV".equals(up)) {
                out.append("SporTV");
            } else if ("GLOBONEWS".equals(up)) {
                out.append("GloboNews");
            } else if ("BANDNEWS".equals(up)) {
                out.append("BandNews");
            } else if ("BANDSPORTS".equals(up)) {
                out.append("BandSports");
            } else if ("REDETV".equals(up) || "REDETV!".equals(up)) {
                out.append("RedeTV");
            } else if ("CARTOONITO".equals(up)) {
                out.append("Cartoonito");
            } else if ("DE".equals(up) || "DA".equals(up) || "DO".equals(up) || "E".equals(up)) {
                out.append(i == 0 ? (up.substring(0, 1) + up.substring(1).toLowerCase(Locale.ROOT)) : up.toLowerCase(Locale.ROOT));
            } else if (w.length() == 1) {
                out.append(up);
            } else {
                out.append(Character.toUpperCase(w.charAt(0)))
                        .append(w.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        String res = out.toString().trim();
        return res.isEmpty() ? raw.trim() : res;
    }

    private static int adjustAlpha(int color, float factor) {
        int alpha = Math.round(255 * factor);
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    // =========================================================================
    // BUSCA INTELIGENTE (Histórico + Favoritos + Todas as afiliadas e EPG)
    // =========================================================================

    private void renderSearchContent(String raw) {
        searchResultsList.removeAllViews();
        String q = norm(raw);

        if (q.isEmpty()) {
            if (!recentItems.isEmpty()) {
                searchResultsList.addView(makeSearchSectionTitle("Assistidos recentemente"));
                int lim = Math.min(6, recentItems.size());
                for (int i = 0; i < lim; i++) {
                    searchResultsList.addView(makeRawItemSearchRow(recentItems.get(i)));
                }
            }
            if (!favItems.isEmpty()) {
                searchResultsList.addView(makeSearchSectionTitle("Seus favoritos"));
                int lim = Math.min(8, favItems.size());
                for (int i = 0; i < lim; i++) {
                    searchResultsList.addView(makeRawItemSearchRow(favItems.get(i)));
                }
            }
            if (recentItems.isEmpty() && favItems.isEmpty()) {
                TextView hint = new TextView(this);
                hint.setText("Digite o nome de qualquer canal, afiliada regional (ex: Globo Bahia, SporTV, ESPN) ou programa ao vivo.");
                hint.setTextColor(C_MUTED);
                hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                hint.setPadding(dp(4), dp(18), dp(4), dp(12));
                searchResultsList.addView(hint);
            }
            return;
        }

        List<ChannelGrouper.GroupedChannel> matches = new ArrayList<>();
        for (ChannelGrouper.GroupedChannel gc : allGrouped) {
            String n = norm(gc.displayName);
            String cn = norm(cleanChannelLabel(gc.displayName));
            String g = norm(gcGroup(gc));
            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
            String prog = (epg != null && epg.title != null) ? norm(epg.title) : "";
            if (n.contains(q) || cn.contains(q) || g.contains(q) || prog.contains(q)) {
                matches.add(gc);
                if (matches.size() >= 80) break;
            }
        }

        if (matches.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Nenhum canal encontrado para \"" + raw.trim() + "\".");
            empty.setTextColor(C_MUTED);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            empty.setPadding(dp(4), dp(24), dp(4), dp(12));
            searchResultsList.addView(empty);
            return;
        }

        Map<ChannelGrouper.GroupedChannel, Integer> matchScores = new HashMap<>();
        for (ChannelGrouper.GroupedChannel gc : matches) {
            if (gc != null) matchScores.put(gc, scoreChannel(gc));
        }
        Collections.sort(matches, (a, b) -> {
            if (a == b) return 0;
            if (a == null) return 1;
            if (b == null) return -1;
            boolean ap = norm(cleanChannelLabel(a.displayName)).startsWith(q);
            boolean bp = norm(cleanChannelLabel(b.displayName)).startsWith(q);
            if (ap != bp) return ap ? -1 : 1;
            Integer saObj = matchScores.get(a);
            Integer sbObj = matchScores.get(b);
            int sa = (saObj != null) ? saObj : 0;
            int sb = (sbObj != null) ? sbObj : 0;
            if (sb != sa) return Integer.compare(sb, sa);
            String na = (a.displayName != null) ? a.displayName : "";
            String nb = (b.displayName != null) ? b.displayName : "";
            return na.compareToIgnoreCase(nb);
        });

        searchResultsList.addView(makeSearchSectionTitle("Resultados (" + matches.size() + ")"));
        for (ChannelGrouper.GroupedChannel gc : matches) {
            searchResultsList.addView(makeChannelListRow(gc, null));
        }
    }

    private TextView makeSearchSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(C_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(dp(2), dp(12), dp(2), dp(8));
        return tv;
    }

    private View makeRawItemSearchRow(CatalogDb.Item item) {
        String cleanName = cleanChannelLabel(item.name);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rippleCard(C_SURFACE, 12, C_STROKE, 1));
        row.setPadding(dp(10), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(8);
        row.setLayoutParams(rlp);

        row.addView(makeCleanRowLogo(item.logo, cleanName, 42));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        txt.setLayoutParams(tlp);

        TextView nameTv = new TextView(this);
        nameTv.setText(cleanName);
        nameTv.setTextColor(C_WHITE);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nameTv.setMaxLines(1);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(nameTv);

        EpgHelper.NowInfo epg = EpgHelper.getNowInfo(item.name);
        TextView subTv = new TextView(this);
        subTv.setText(epg != null && !TextUtils.isEmpty(epg.title) ? epg.title : (item.grp != null ? item.grp : "Ao vivo"));
        subTv.setTextColor(C_MUTED);
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subTv.setMaxLines(1);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(subTv);
        row.addView(txt);

        attachPressScale(row, 0.98f);
        row.setOnClickListener(v -> {
            closeSearchOverlay();
            playRawItem(item);
        });
        return row;
    }

    private View makeChannelListRow(ChannelGrouper.GroupedChannel gc, Dialog dismissTarget) {
        String cleanName = cleanChannelLabel(gc.displayName);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rippleCard(C_SURFACE, 12, C_STROKE, 1));
        row.setPadding(dp(10), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(8);
        row.setLayoutParams(rlp);

        row.addView(makeCleanRowLogo(gcLogo(gc), cleanName, 42));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        txt.setLayoutParams(tlp);

        TextView nameTv = new TextView(this);
        nameTv.setText(cleanName);
        nameTv.setTextColor(C_WHITE);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nameTv.setMaxLines(1);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(nameTv);

        EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
        TextView subTv = new TextView(this);
        subTv.setText(epg != null && !TextUtils.isEmpty(epg.title)
                ? epg.title
                : (TextUtils.isEmpty(gcGroup(gc)) ? "Ao vivo" : gcGroup(gc)));
        subTv.setTextColor(C_MUTED);
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subTv.setMaxLines(1);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(subTv);
        row.addView(txt);

        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextColor(C_DIM);
        chev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        chev.setPadding(dp(8), 0, 0, 0);
        row.addView(chev);

        attachPressScale(row, 0.98f);
        row.setOnClickListener(v -> {
            if (dismissTarget != null) dismissTarget.dismiss();
            else if (searchOverlay != null && searchOverlay.getVisibility() == View.VISIBLE) closeSearchOverlay();
            playGroupedChannel(gc);
        });
        return row;
    }

    // =========================================================================
    // MODAIS OLED (BBB 27 Em breve, Ver todos da categoria, Todas as categorias)
    // =========================================================================

    private void showBbb27ComingSoonSheet(BbbCamSpec cam) {
        Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.82f);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundBg(Color.parseColor("#0D1018"), 22, C_STROKE, 1));
        sheet.setPadding(dp(20), dp(12), dp(20), dp(24) + lastNavBarBottom);

        View handle = new View(this);
        handle.setBackground(roundBg(Color.parseColor("#44FFFFFF"), 3, 0, 0));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(14);
        handle.setLayoutParams(hLp);
        sheet.addView(handle);

        FrameLayout banner = new FrameLayout(this);
        banner.setBackground(roundBg(C_CARD, 14, C_STROKE, 1));
        if (Build.VERSION.SDK_INT >= 21) banner.setClipToOutline(true);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(168));
        bLp.bottomMargin = dp(14);
        banner.setLayoutParams(bLp);

        ImageView art = new ImageView(this);
        safeSetImageResource(art, cam != null ? cam.photoRes : R.drawable.bbb27_card_olho);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        banner.addView(art, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sheet.addView(banner);

        TextView kicker = new TextView(this);
        kicker.setText("EM BREVE  ·  CÂMERAS 24H");
        kicker.setTextColor(C_GOLD);
        kicker.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        kicker.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        kicker.setLetterSpacing(0.12f);
        sheet.addView(kicker);

        TextView title = new TextView(this);
        title.setText(cam != null ? "BBB 27 · " + cam.title : "BBB 27");
        title.setTextColor(C_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        sheet.addView(title);

        TextView desc = new TextView(this);
        desc.setText("Assim que os sinais do BBB 27 entrarem no ar, todas as câmeras 24h serão liberadas automaticamente aqui.");
        desc.setTextColor(C_MUTED);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        desc.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(6);
        dLp.bottomMargin = dp(18);
        desc.setLayoutParams(dLp);
        sheet.addView(desc);

        TextView remindBtn = new TextView(this);
        remindBtn.setText(isBbbReminded() ? "✓ Lembrete ativado" : "Avisar na estreia");
        remindBtn.setTextColor(Color.parseColor("#0D1017"));
        remindBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        remindBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        remindBtn.setGravity(Gravity.CENTER);
        remindBtn.setBackgroundResource(R.drawable.bg_netflix_btn_primary);
        remindBtn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        attachPressScale(remindBtn, 0.97f);
        remindBtn.setOnClickListener(v -> {
            boolean next = !isBbbReminded();
            setBbbReminded(next);
            remindBtn.setText(next ? "✓ Lembrete ativado" : "Avisar na estreia");
            if (!heroSlides.isEmpty() && heroSlides.get(currentHeroIdx).isBbb27) {
                bindHeroSlide(currentHeroIdx, false);
            }
            Toast.makeText(this,
                    next ? "Lembrete ativado para o BBB 27." : "Lembrete desativado.",
                    Toast.LENGTH_SHORT).show();
        });
        sheet.addView(remindBtn);

        TextView closeBtn = new TextView(this);
        closeBtn.setText("Fechar");
        closeBtn.setTextColor(C_MUTED);
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        closeBtn.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        cLp.topMargin = dp(6);
        closeBtn.setLayoutParams(cLp);
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        sheet.addView(closeBtn);

        dlg.setContentView(sheet);
        dlg.show();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
    }

    private void showCategorySheet(String title, List<ChannelGrouper.GroupedChannel> list) {
        Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.82f));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.82f);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundBg(Color.parseColor("#0A0D14"), 22, C_STROKE, 1));
        sheet.setPadding(dp(16), dp(14), dp(16), dp(18) + lastNavBarBottom);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(2), 0, dp(2), dp(10));

        TextView tTv = new TextView(this);
        tTv.setText(title + " (" + list.size() + ")");
        tTv.setTextColor(C_WHITE);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(tTv);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(C_MUTED);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        close.setPadding(dp(10), dp(4), dp(4), dp(4));
        close.setOnClickListener(v -> dlg.dismiss());
        hdr.addView(close);
        sheet.addView(hdr);

        EditText filterEt = new EditText(this);
        filterEt.setHint("Filtrar em " + title + "...");
        filterEt.setHintTextColor(C_DIM);
        filterEt.setTextColor(C_WHITE);
        filterEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        filterEt.setSingleLine(true);
        filterEt.setPadding(dp(14), dp(10), dp(14), dp(10));
        filterEt.setBackgroundResource(R.drawable.bg_search_pill);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        fLp.bottomMargin = dp(10);
        filterEt.setLayoutParams(fLp);
        sheet.addView(filterEt);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        sv.addView(rows);
        sheet.addView(sv);

        Runnable render = () -> {
            rows.removeAllViews();
            String q = norm(filterEt.getText() == null ? "" : filterEt.getText().toString());
            int shown = 0;
            for (ChannelGrouper.GroupedChannel gc : list) {
                if (!TextUtils.isEmpty(q)
                        && !norm(gc.displayName).contains(q)
                        && !norm(cleanChannelLabel(gc.displayName)).contains(q)) continue;
                rows.addView(makeChannelListRow(gc, dlg));
                if (++shown >= 120) break;
            }
        };
        render.run();
        filterEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { render.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        dlg.setContentView(sheet);
        dlg.show();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (int) (getResources().getDisplayMetrics().heightPixels * 0.82f));
            w.setGravity(Gravity.BOTTOM);
        }
    }

    private void showRawCategoriesSheet() {
        Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.78f));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.82f);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundBg(Color.parseColor("#0A0D14"), 22, C_STROKE, 1));
        sheet.setPadding(dp(16), dp(14), dp(16), dp(18) + lastNavBarBottom);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(2), 0, dp(2), dp(12));

        TextView tTv = new TextView(this);
        tTv.setText("Todas as categorias");
        tTv.setTextColor(C_WHITE);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(tTv);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(C_MUTED);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        close.setPadding(dp(10), dp(4), dp(4), dp(4));
        close.setOnClickListener(v -> dlg.dismiss());
        hdr.addView(close);
        sheet.addView(hdr);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (CatalogDb.CategoryCount cc : rawCategories) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(13), dp(14), dp(13));
            row.setBackground(rippleCard(C_SURFACE, 12, C_STROKE, 1));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(8);
            row.setLayoutParams(rlp);

            TextView name = new TextView(this);
            name.setText(cc.name);
            name.setTextColor(C_WHITE);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            name.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(name);

            TextView cnt = new TextView(this);
            cnt.setText(cc.count + " ›");
            cnt.setTextColor(C_GOLD);
            cnt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            cnt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            row.addView(cnt);

            row.setOnClickListener(v -> {
                dlg.dismiss();
                List<ChannelGrouper.GroupedChannel> filtered = new ArrayList<>();
                for (ChannelGrouper.GroupedChannel gc : allGrouped) {
                    if (cc.name.equalsIgnoreCase(gcGroup(gc))) filtered.add(gc);
                }
                showCategorySheet(cc.name, filtered);
            });
            col.addView(row);
        }
        sv.addView(col);
        sheet.addView(sv);

        dlg.setContentView(sheet);
        dlg.show();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (int) (getResources().getDisplayMetrics().heightPixels * 0.78f));
            w.setGravity(Gravity.BOTTOM);
        }
    }

    // =========================================================================
    // REPRODUÇÃO SEGURA (Compatível com PlayerActivity + Trava Kids)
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
