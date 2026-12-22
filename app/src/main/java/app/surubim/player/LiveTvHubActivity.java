package app.surubim.player;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * SURUBIM Mobile - Central de Canais ao Vivo (Cinema OLED v3).
 * - Hero full-bleed ponta-a-ponta com crossfade suave e foto real do BBB 27
 * - Zero poluição de bolhas redondas no topo
 * - Deduplicação inteligente de afiliadas (1 Globo SP, 1 SBT, 1 Record, 1 Band)
 * - Emblema tipográfico garantido sob o logo HTTP (nunca mais quadrado preto vazio)
 * - Fileiras reais por conteúdo (BBB 27, TV Aberta, Jogos & Lutas, Filmes na TV, Infantil, Notícias & Docs)
 * - Busca prática instantânea com histórico, favoritos e afiliadas completas
 */
public class LiveTvHubActivity extends AppCompatActivity {

    private static final int C_BG          = Color.parseColor("#000000");
    private static final int C_SURFACE     = Color.parseColor("#101116");
    private static final int C_CARD        = Color.parseColor("#14161D");
    private static final int C_STROKE      = Color.parseColor("#18FFFFFF");
    private static final int C_GOLD        = Color.parseColor("#E5B853");
    private static final int C_WHITE       = Color.WHITE;
    private static final int C_MUTED       = Color.parseColor("#9AA3B5");
    private static final int C_DIM         = Color.parseColor("#636B7E");
    private static final int C_LIVE        = Color.parseColor("#EF4444");

    private static final String PREF_LIVE_HUB = "surubim_live_hub_prefs";
    private static final String KEY_BBB27_REMIND = "bbb27_remind_enabled";
    private static final long HERO_AUTO_MS = 7500L;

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
            new BbbCamSpec("Sala Principal · 24h", "Convivência da casa ao vivo", R.drawable.art_real_bbb_sala),
            new BbbCamSpec("Quarto do Líder", "Estratégias e bastidores", R.drawable.art_real_bbb_lider),
            new BbbCamSpec("Casa & Área Externa", "Piscina, jardim e festas", R.drawable.art_real_bbb_fachada)
    };

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean isDestroyedFlag = false;
    private boolean epgRefreshedOnce = false;
    private float density = 1f;

    // Views raiz
    private ScrollView mainScroll;
    private LinearLayout contentContainer;
    private LinearLayout searchOverlay;
    private EditText searchInput;
    private TextView searchClearBtn;
    private LinearLayout searchResultsList;
    private ProgressBar loadingSpinner;

    // Hero Full-Bleed com crossfade suave
    private FrameLayout heroContainer;
    private ImageView heroBgBack;
    private ImageView heroBgFront;
    private LinearLayout heroTextBlock;
    private TextView heroKickerTv;
    private TextView heroTitleTv;
    private TextView heroSubTv;
    private TextView heroPrimaryBtn;
    private TextView heroSecondaryBtn;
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
            density = getResources().getDisplayMetrics().density;
            if (density <= 0f) density = 1f;
            buildRootUi();
            configureOledWindow();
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

    private void startHeroTicker() {
        mainHandler.removeCallbacks(heroAutoTick);
        if (heroSlides.size() > 1) {
            mainHandler.postDelayed(heroAutoTick, HERO_AUTO_MS);
        }
    }

    private void configureOledWindow() {
        try {
            Window w = getWindow();
            if (w == null) return;
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(C_BG);
            w.setNavigationBarColor(C_BG);
            WindowCompat.setDecorFitsSystemWindows(w, true);
            View decor = w.getDecorView();
            if (decor != null) {
                WindowInsetsControllerCompat ctrl = WindowCompat.getInsetsController(w, decor);
                if (ctrl != null) {
                    ctrl.setAppearanceLightStatusBars(false);
                    ctrl.setAppearanceLightNavigationBars(false);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void safeSetImageResource(ImageView iv, int resId) {
        if (iv == null || resId == 0) return;
        try {
            safeSetImageResource(iv, resId);
        } catch (Throwable t) {
            android.util.Log.w("LiveTvHub", "Falha ao carregar drawable " + resId + ": " + t.getMessage());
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
            return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#26FFFFFF")), content, null);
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

    // =========================================================================
    // UI RAIZ (Sem poluição de bolhas, Hero full-bleed + Busca instantânea)
    // =========================================================================

    private void buildRootUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Scroll principal (Hero sangra até o topo sob a barra transparente)
        mainScroll = new ScrollView(this);
        mainScroll.setFillViewport(true);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mainScroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(0, 0, 0, dp(40));
        contentContainer.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentContainer.addView(buildFullBleedHero());

        loadingSpinner = new ProgressBar(this);
        loadingSpinner.setIndeterminate(true);
        if (Build.VERSION.SDK_INT >= 21) {
            loadingSpinner.setIndeterminateTintList(ColorStateList.valueOf(C_GOLD));
        }
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        spLp.gravity = Gravity.CENTER_HORIZONTAL;
        spLp.topMargin = dp(24);
        loadingSpinner.setLayoutParams(spLp);
        contentContainer.addView(loadingSpinner);

        mainScroll.addView(contentContainer);
        root.addView(mainScroll);

        // 2. Barra superior minimalista flutuante (apenas Voltar + Ao Vivo + Buscar)
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(10), dp(14), dp(14));
        topBar.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                Color.parseColor("#CC000000"), Color.parseColor("#00000000")
        }));
        topBar.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        ImageView backBtn = new ImageView(this);
        safeSetImageResource(backBtn, R.drawable.ic_back);
        backBtn.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        backBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        backBtn.setBackground(rippleCard(Color.TRANSPARENT, 20, 0, 0));
        backBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        backBtn.setOnClickListener(v -> finish());
        topBar.addView(backBtn);

        TextView titleTv = new TextView(this);
        titleTv.setText("Ao Vivo");
        titleTv.setTextColor(C_WHITE);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setShadowLayer(6f, 0f, 1f, Color.BLACK);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.leftMargin = dp(6);
        titleTv.setLayoutParams(tLp);
        topBar.addView(titleTv);

        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        topBar.addView(spacer);

        // Botão prático de busca no topo (1 toque abre busca com teclado + histórico)
        LinearLayout searchTrigger = new LinearLayout(this);
        searchTrigger.setOrientation(LinearLayout.HORIZONTAL);
        searchTrigger.setGravity(Gravity.CENTER_VERTICAL);
        searchTrigger.setPadding(dp(12), dp(7), dp(14), dp(7));
        searchTrigger.setBackground(rippleCard(Color.parseColor("#990C0D12"), 20, Color.parseColor("#2AFFFFFF"), 1));
        searchTrigger.setOnClickListener(v -> openSearchOverlay());

        ImageView icS = new ImageView(this);
        safeSetImageResource(icS, R.drawable.ic_search);
        icS.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        icS.setLayoutParams(new LinearLayout.LayoutParams(dp(16), dp(16)));
        searchTrigger.addView(icS);

        TextView sLbl = new TextView(this);
        sLbl.setText("Buscar canal");
        sLbl.setTextColor(Color.parseColor("#E2E8F0"));
        sLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sLbl.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slLp.leftMargin = dp(7);
        sLbl.setLayoutParams(slLp);
        searchTrigger.addView(sLbl);

        topBar.addView(searchTrigger);
        root.addView(topBar);

        // 3. Overlay de Busca Tela Cheia (prático, instantâneo, com recentes e favoritos)
        searchOverlay = buildSearchOverlay();
        searchOverlay.setVisibility(View.GONE);
        root.addView(searchOverlay);

        setContentView(root);
    }

    private LinearLayout buildSearchOverlay() {
        LinearLayout ov = new LinearLayout(this);
        ov.setOrientation(LinearLayout.VERTICAL);
        ov.setBackgroundColor(C_BG);
        ov.setClickable(true);
        ov.setFocusable(true);
        ov.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(10), dp(14), dp(10));

        ImageView back = new ImageView(this);
        safeSetImageResource(back, R.drawable.ic_back);
        back.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        back.setPadding(dp(8), dp(8), dp(8), dp(8));
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        back.setOnClickListener(v -> closeSearchOverlay());
        bar.addView(back);

        LinearLayout field = new LinearLayout(this);
        field.setOrientation(LinearLayout.HORIZONTAL);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setPadding(dp(14), 0, dp(8), 0);
        field.setBackground(roundBg(C_CARD, 12, Color.parseColor("#28FFFFFF"), 1));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        flp.leftMargin = dp(4);
        field.setLayoutParams(flp);

        searchInput = new EditText(this);
        searchInput.setHint("Nome do canal, jogo ou programa...");
        searchInput.setHintTextColor(C_DIM);
        searchInput.setTextColor(C_WHITE);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                String q = s == null ? "" : s.toString();
                searchClearBtn.setVisibility(TextUtils.isEmpty(q) ? View.GONE : View.VISIBLE);
                renderSearchContent(q);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        field.addView(searchInput);

        searchClearBtn = new TextView(this);
        searchClearBtn.setText("✕");
        searchClearBtn.setTextColor(C_MUTED);
        searchClearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchClearBtn.setPadding(dp(10), dp(8), dp(8), dp(8));
        searchClearBtn.setVisibility(View.GONE);
        searchClearBtn.setOnClickListener(v -> searchInput.setText(""));
        field.addView(searchClearBtn);

        bar.addView(field);
        ov.addView(bar);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        searchResultsList = new LinearLayout(this);
        searchResultsList.setOrientation(LinearLayout.VERTICAL);
        searchResultsList.setPadding(dp(16), dp(6), dp(16), dp(36));
        sv.addView(searchResultsList);
        ov.addView(sv);

        return ov;
    }

    private void openSearchOverlay() {
        searchOverlay.setAlpha(0f);
        searchOverlay.setVisibility(View.VISIBLE);
        searchOverlay.animate().alpha(1f).setDuration(180).start();
        renderSearchContent(searchInput.getText() == null ? "" : searchInput.getText().toString());
        searchInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
    }

    private void closeSearchOverlay() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && searchInput != null) {
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
        searchOverlay.setVisibility(View.GONE);
    }

    // =========================================================================
    // HERO FULL-BLEED SUAVE (Ponta-a-ponta, crossfade real, foto real BBB 27)
    // =========================================================================

    private View buildFullBleedHero() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        heroContainer = new FrameLayout(this);
        heroContainer.setBackgroundColor(C_BG);
        heroContainer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(420)));

        // Camada traseira + frontal para crossfade suave real (sem travar nem piscar)
        heroBgBack = new ImageView(this);
        heroBgBack.setScaleType(ImageView.ScaleType.CENTER_CROP);
        safeSetImageResource(heroBgBack, R.drawable.art_real_bbb_piscina);
        heroBgBack.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        heroContainer.addView(heroBgBack);

        heroBgFront = new ImageView(this);
        heroBgFront.setScaleType(ImageView.ScaleType.CENTER_CROP);
        safeSetImageResource(heroBgFront, R.drawable.art_real_bbb_piscina);
        heroBgFront.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        heroContainer.addView(heroBgFront);
        currentHeroRes = R.drawable.art_real_bbb_piscina;

        // Scrim cinematográfico contínuo que funde perfeitamente no preto OLED #000000
        View bottomScrim = new View(this);
        bottomScrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                Color.parseColor("#18000000"),
                Color.parseColor("#33000000"),
                Color.parseColor("#B8000000"),
                Color.parseColor("#F5000000"),
                Color.parseColor("#FF000000")
        }));
        bottomScrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(290), Gravity.BOTTOM));
        heroContainer.addView(bottomScrim);

        // Bloco tipográfico limpo na base (zero bolhas redondas!)
        heroTextBlock = new LinearLayout(this);
        heroTextBlock.setOrientation(LinearLayout.VERTICAL);
        heroTextBlock.setPadding(dp(18), 0, dp(18), dp(14));
        heroTextBlock.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        heroKickerTv = new TextView(this);
        heroKickerTv.setText("EXCLUSIVO  ·  EM BREVE");
        heroKickerTv.setTextColor(C_GOLD);
        heroKickerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        heroKickerTv.setTypeface(null, Typeface.BOLD);
        heroKickerTv.setLetterSpacing(0.12f);
        heroTextBlock.addView(heroKickerTv);

        heroTitleTv = new TextView(this);
        heroTitleTv.setText("BBB 27");
        heroTitleTv.setTextColor(C_WHITE);
        heroTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        heroTitleTv.setTypeface(null, Typeface.BOLD);
        heroTitleTv.setMaxLines(1);
        heroTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        heroTitleTv.setShadowLayer(10f, 0f, 2f, Color.BLACK);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        htLp.topMargin = dp(2);
        heroTitleTv.setLayoutParams(htLp);
        heroTextBlock.addView(heroTitleTv);

        heroSubTv = new TextView(this);
        heroSubTv.setText("A casa mais vigiada · Câmeras 24h exclusivas");
        heroSubTv.setTextColor(Color.parseColor("#CBD5E1"));
        heroSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        heroSubTv.setMaxLines(1);
        heroSubTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsLp.topMargin = dp(3);
        hsLp.bottomMargin = dp(16);
        heroSubTv.setLayoutParams(hsLp);
        heroTextBlock.addView(heroSubTv);

        // Linha de ação enxuta e elegante
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        heroPrimaryBtn = new TextView(this);
        heroPrimaryBtn.setText("Lembrar estreia");
        heroPrimaryBtn.setTextColor(Color.BLACK);
        heroPrimaryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        heroPrimaryBtn.setTypeface(null, Typeface.BOLD);
        heroPrimaryBtn.setGravity(Gravity.CENTER);
        heroPrimaryBtn.setPadding(dp(22), 0, dp(22), 0);
        heroPrimaryBtn.setBackground(rippleCard(C_GOLD, 10, 0, 0));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        pLp.rightMargin = dp(12);
        heroPrimaryBtn.setLayoutParams(pLp);
        heroPrimaryBtn.setOnClickListener(v -> onHeroPrimaryClick());
        attachPressScale(heroPrimaryBtn, 0.97f);
        actions.addView(heroPrimaryBtn);

        heroSecondaryBtn = new TextView(this);
        heroSecondaryBtn.setText("Ver câmeras");
        heroSecondaryBtn.setTextColor(C_WHITE);
        heroSecondaryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        heroSecondaryBtn.setTypeface(null, Typeface.BOLD);
        heroSecondaryBtn.setGravity(Gravity.CENTER);
        heroSecondaryBtn.setPadding(dp(16), 0, dp(16), 0);
        heroSecondaryBtn.setBackground(rippleCard(Color.parseColor("#33FFFFFF"), 10, 0, 0));
        heroSecondaryBtn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)));
        heroSecondaryBtn.setOnClickListener(v -> onHeroSecondaryClick());
        attachPressScale(heroSecondaryBtn, 0.97f);
        actions.addView(heroSecondaryBtn);

        heroTextBlock.addView(actions);
        heroContainer.addView(heroTextBlock);

        // Swipe suave no Hero
        heroContainer.setOnTouchListener((v, ev) -> {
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
                        bindHeroSlide(next, true);
                        startHeroTicker();
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        });

        wrap.addView(heroContainer);

        // Indicadores finos minimalistas
        heroDotsRow = new LinearLayout(this);
        heroDotsRow.setOrientation(LinearLayout.HORIZONTAL);
        heroDotsRow.setGravity(Gravity.CENTER_VERTICAL);
        heroDotsRow.setPadding(dp(18), dp(2), dp(18), dp(8));
        wrap.addView(heroDotsRow);

        return wrap;
    }

    // =========================================================================
    // CARREGAMENTO + DEDUPLICAÇÃO INTELIGENTE DE AFILIADAS REGIONAIS
    // =========================================================================

    private void loadLiveCatalogAsync() {
        AppExecutors.io(() -> {
            try {
                CatalogDb db = CatalogDb.get(getApplicationContext());
                List<CatalogDb.Item> rawLive = (db != null) ? db.queryPage(0, null, 2000, 0) : null;
                List<CatalogDb.Item> safeLive = new ArrayList<>();
                if (rawLive != null) {
                    for (CatalogDb.Item it : rawLive) {
                        if (it == null) continue;
                        if (AdultContentFilter.isAdultItem(it)) continue;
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
                        safeCats.add(cc);
                    }
                }

                List<CatalogDb.Item> recents = new ArrayList<>();
                List<CatalogDb.Item> rawRecents = (db != null) ? db.getLiveRecent(10) : null;
                if (rawRecents != null) {
                    for (CatalogDb.Item it : rawRecents) {
                        if (it != null && !AdultContentFilter.isAdultItem(it)) recents.add(it);
                    }
                }
                List<CatalogDb.Item> favs = new ArrayList<>();
                List<CatalogDb.Item> rawFavs = (db != null) ? db.getFavoritesByType(0) : null;
                if (rawFavs != null) {
                    for (CatalogDb.Item it : rawFavs) {
                        if (it != null && !AdultContentFilter.isAdultItem(it)) favs.add(it);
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

    /**
     * Identifica se o canal pertence a uma grande rede aberta com múltiplas afiliadas regionais
     * (ex.: Globo SP / Globo Bahia / Globo RJ / EPTV / RBS / TV Bahia -> todas colapsam em "globo").
     */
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

    /**
     * Pontuação para escolher a melhor matriz nacional (prioriza São Paulo / sinal principal).
     */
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

        // Melhor representante único por rede aberta (1 Globo SP, 1 SBT SP, 1 Record SP, 1 Band SP...)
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

        // Adiciona os canais abertos principais deduplicados no topo da TV Aberta
        List<ChannelGrouper.GroupedChannel> aberta = map.get("aberta");
        int insertPos = 0;
        for (String netKey : new String[] { "net_globo", "net_sbt", "net_record", "net_band", "net_redetv", "net_cultura" }) {
            ChannelGrouper.GroupedChannel best = bestAffiliate.get(netKey);
            if (best != null) {
                aberta.add(insertPos++, best);
            }
        }

        // Pré-calcula scores em snapshot estável antes do TimSort (evita IllegalArgumentException se EPG carregar no meio)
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
    // HERO & FILEIRAS CURADAS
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

        // Slide 1: BBB 27 com foto REAL da casa do BBB
        boolean unlocked = !realBbbChannels.isEmpty();
        heroSlides.add(new HeroSlide(
                true,
                unlocked ? "AO VIVO  ·  BBB 27" : "EXCLUSIVO  ·  EM BREVE",
                "BBB 27",
                unlocked ? "Câmeras 24h liberadas · Acompanhe a casa agora"
                        : "A casa mais vigiada · Câmeras 24h exclusivas",
                R.drawable.art_real_bbb_piscina,
                Color.parseColor("#11131A"),
                unlocked ? realBbbChannels.get(0) : null
        ));

        // Slide 2: Esportes ao Vivo (foto real do Maracanã lotado à noite)
        List<ChannelGrouper.GroupedChannel> sports = buckets.get("esportes");
        if (sports != null && !sports.isEmpty()) {
            ChannelGrouper.GroupedChannel best = sports.get(0);
            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(best.displayName);
            heroSlides.add(new HeroSlide(
                    false,
                    "AO VIVO  ·  ESPORTES",
                    best.displayName,
                    epg != null && !TextUtils.isEmpty(epg.title) ? "Agora: " + epg.title : "Transmissão esportiva ao vivo",
                    R.drawable.art_real_maracana,
                    Color.parseColor("#0C1A12"),
                    best
            ));
        }

        // Slide 3: Principal canal da TV Aberta (Globo SP deduplicada)
        List<ChannelGrouper.GroupedChannel> open = buckets.get("aberta");
        if (open != null && !open.isEmpty()) {
            ChannelGrouper.GroupedChannel best = open.get(0);
            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(best.displayName);
            heroSlides.add(new HeroSlide(
                    false,
                    "AO VIVO  ·  TV ABERTA",
                    cleanChannelLabel(best.displayName),
                    epg != null && !TextUtils.isEmpty(epg.title) ? "Agora: " + epg.title : "Sinal principal ao vivo",
                    R.drawable.art_real_bbb_sala,
                    Color.parseColor("#0D1522"),
                    best
            ));
        }
    }

    private void bindHeroSlide(int idx, boolean animate) {
        if (idx < 0 || idx >= heroSlides.size()) return;
        currentHeroIdx = idx;
        HeroSlide s = heroSlides.get(idx);

        // Crossfade suave real entre a foto anterior e a nova
        if (animate && currentHeroRes != s.photoRes) {
            safeSetImageResource(heroBgBack, currentHeroRes != 0 ? currentHeroRes : s.photoRes);
            heroBgFront.animate().cancel();
            heroBgFront.setAlpha(0f);
            safeSetImageResource(heroBgFront, s.photoRes);
            heroBgFront.animate().alpha(1f).setDuration(460)
                    .setInterpolator(new DecelerateInterpolator()).start();

            heroTextBlock.animate().cancel();
            heroTextBlock.setAlpha(0.35f);
            heroTextBlock.setTranslationY(dp(6));
            heroTextBlock.animate().alpha(1f).translationY(0f).setDuration(360)
                    .setInterpolator(new DecelerateInterpolator()).start();
        } else {
            safeSetImageResource(heroBgBack, s.photoRes);
            heroBgFront.setAlpha(1f);
            safeSetImageResource(heroBgFront, s.photoRes);
        }
        currentHeroRes = s.photoRes;

        heroKickerTv.setText(s.kicker);
        heroKickerTv.setTextColor(s.isBbb27 && s.channel == null ? C_GOLD : Color.parseColor("#F87171"));
        heroTitleTv.setText(s.title);
        heroSubTv.setText(s.subtitle);

        if (s.isBbb27) {
            if (s.channel != null) {
                heroPrimaryBtn.setText("▶ Assistir BBB 27");
            } else {
                heroPrimaryBtn.setText(isBbbReminded() ? "✓ Lembrete ativo" : "Lembrar estreia");
            }
            heroSecondaryBtn.setText("Ver câmeras");
        } else {
            heroPrimaryBtn.setText("▶ Assistir");
            heroSecondaryBtn.setText("+ Minha lista");
        }

        // Indicadores finos limpos
        heroDotsRow.removeAllViews();
        for (int i = 0; i < heroSlides.size(); i++) {
            final int target = i;
            View bar = new View(this);
            boolean active = (i == idx);
            bar.setBackground(roundBg(active ? C_GOLD : Color.parseColor("#38FFFFFF"), 2, 0, 0));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    active ? dp(24) : dp(8), dp(3));
            blp.rightMargin = dp(6);
            bar.setLayoutParams(blp);
            bar.setOnClickListener(v -> {
                bindHeroSlide(target, true);
                startHeroTicker();
            });
            heroDotsRow.addView(bar);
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
                bindHeroSlide(currentHeroIdx, false);
                Toast.makeText(this,
                        next ? "Lembrete ativado para a estreia do BBB 27."
                                : "Lembrete desativado.",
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
                            added ? "Salvo nos seus favoritos." : "Removido dos favoritos.",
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

    private void renderAllRails() {
        while (contentContainer.getChildCount() > 1) {
            contentContainer.removeViewAt(1);
        }

        // 1. Continuar na TV (só se houver histórico ou favoritos)
        if (!recentItems.isEmpty() || !favItems.isEmpty()) {
            contentContainer.addView(buildRecentRail());
        }

        // 2. BBB 27 · Câmeras 24h (fotos reais oficiais, sem excesso de pílulas)
        contentContainer.addView(buildBbb27Rail());

        // 3. TV Aberta (deduplicada: 1 Globo SP, 1 SBT, 1 Record, 1 Band...)
        List<ChannelGrouper.GroupedChannel> aberta = buckets.get("aberta");
        if (aberta != null && !aberta.isEmpty()) {
            contentContainer.addView(buildLiveProgressRail("TV Aberta", aberta, null, null));
        }

        // 4. Jogos & Lutas ao Vivo + atalho limpo para Central de Esportes
        List<ChannelGrouper.GroupedChannel> esportes = buckets.get("esportes");
        if (esportes != null && !esportes.isEmpty()) {
            contentContainer.addView(buildLiveProgressRail(
                    "Jogos & Lutas ao Vivo",
                    esportes,
                    "Central de Esportes ›",
                    v -> startActivity(new Intent(this, SportsHubActivity.class))
            ));
        }

        // 5. Filmes & Séries na TV (cards estilo pôster limpo 2:3)
        List<ChannelGrouper.GroupedChannel> cinema = buckets.get("cinema");
        if (cinema != null && !cinema.isEmpty()) {
            contentContainer.addView(buildCinemaPosterRail("Filmes & Séries na TV", cinema));
        }

        // 6. Infantil & Desenhos
        List<ChannelGrouper.GroupedChannel> infantil = buckets.get("infantil");
        if (infantil != null && !infantil.isEmpty()) {
            contentContainer.addView(buildCompactRail("Infantil & Desenhos", infantil));
        }

        // 7. Notícias 24h
        List<ChannelGrouper.GroupedChannel> noticias = buckets.get("noticias");
        if (noticias != null && !noticias.isEmpty()) {
            contentContainer.addView(buildLiveProgressRail("Notícias 24h", noticias, null, null));
        }

        // 8. Documentários & Conhecimento
        List<ChannelGrouper.GroupedChannel> docs = buckets.get("docs");
        if (docs != null && !docs.isEmpty()) {
            contentContainer.addView(buildCompactRail("Documentários", docs));
        }

        // 9. Rodapé discreto para ver todas as categorias brutas
        if (!rawCategories.isEmpty()) {
            contentContainer.addView(buildFooterAllCategories());
        }
    }

    private LinearLayout makeRailHeader(String title, String actionText, View.OnClickListener actionClick) {
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(18), dp(22), dp(18), dp(10));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(C_WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tv.setTypeface(null, Typeface.BOLD);
        hdr.addView(tv);

        View sp = new View(this);
        sp.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        hdr.addView(sp);

        if (!TextUtils.isEmpty(actionText) && actionClick != null) {
            TextView act = new TextView(this);
            act.setText(actionText);
            act.setTextColor(C_GOLD);
            act.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            act.setTypeface(null, Typeface.BOLD);
            act.setPadding(dp(8), dp(4), 0, dp(4));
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
        rowOut.setPadding(dp(18), 0, dp(18), dp(4));
        hs.addView(rowOut);
        return hs;
    }

    // =========================================================================
    // FILEIRA: CONTINUAR NA TV
    // =========================================================================

    private View buildRecentRail() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader("Continuar na TV", null, null));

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
            card.setBackground(rippleCard(C_CARD, 12, C_STROKE, 1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(206), dp(64));
            lp.rightMargin = dp(10);
            card.setLayoutParams(lp);

            card.addView(makeNetworkEmblem(it.logo, it.name, 44));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.leftMargin = dp(10);
            col.setLayoutParams(clp);

            TextView name = new TextView(this);
            name.setText(cleanChannelLabel(it.name));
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
    // FILEIRA: BBB 27 · CÂMERAS 24H (Fotos reais da casa, visual editorial limpo)
    // =========================================================================

    private View buildBbb27Rail() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader("BBB 27 · Câmeras 24h", "Sobre ›", v -> showBbb27ComingSoonSheet(BBB27_CAMS[0])));

        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < BBB27_CAMS.length; i++) {
            final BbbCamSpec cam = BBB27_CAMS[i];
            final ChannelGrouper.GroupedChannel realCam = (i < realBbbChannels.size()) ? realBbbChannels.get(i) : null;

            FrameLayout card = new FrameLayout(this);
            card.setBackground(roundBg(C_CARD, 14, C_STROKE, 1));
            if (Build.VERSION.SDK_INT >= 21) card.setClipToOutline(true);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(248), dp(138));
            clp.rightMargin = dp(12);
            card.setLayoutParams(clp);

            ImageView iv = new ImageView(this);
            safeSetImageResource(iv, cam.photoRes);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            card.addView(iv);

            View scrim = new View(this);
            scrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                    Color.parseColor("#18000000"),
                    Color.parseColor("#44000000"),
                    Color.parseColor("#EB050609")
            }));
            scrim.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            card.addView(scrim);

            // Base limpa (sem bolhas espalhadas nos 4 cantos!)
            LinearLayout bottom = new LinearLayout(this);
            bottom.setOrientation(LinearLayout.VERTICAL);
            bottom.setPadding(dp(12), 0, dp(12), dp(10));
            bottom.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            LinearLayout stateRow = new LinearLayout(this);
            stateRow.setOrientation(LinearLayout.HORIZONTAL);
            stateRow.setGravity(Gravity.CENTER_VERTICAL);

            if (realCam == null) {
                ImageView lock = new ImageView(this);
                safeSetImageResource(lock, R.drawable.ic_lock_minimal);
                lock.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(11), dp(11));
                llp.rightMargin = dp(4);
                lock.setLayoutParams(llp);
                stateRow.addView(lock);
            }

            TextView st = new TextView(this);
            st.setText(realCam != null ? "AO VIVO" : "EM BREVE");
            st.setTextColor(realCam != null ? Color.parseColor("#F87171") : C_GOLD);
            st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            st.setTypeface(null, Typeface.BOLD);
            st.setLetterSpacing(0.08f);
            stateRow.addView(st);
            bottom.addView(stateRow);

            TextView title = new TextView(this);
            title.setText(cam.title);
            title.setTextColor(C_WHITE);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            title.setTypeface(null, Typeface.BOLD);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            bottom.addView(title);

            TextView sub = new TextView(this);
            sub.setText(cam.subtitle);
            sub.setTextColor(Color.parseColor("#CBD5E1"));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            bottom.addView(sub);

            card.addView(bottom);

            card.setOnClickListener(v -> {
                if (realCam != null) playGroupedChannel(realCam);
                else showBbb27ComingSoonSheet(cam);
            });
            attachPressScale(card, 0.97f);
            row.addView(card);
        }

        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // =========================================================================
    // FILEIRA WIDE COM EPG + PROGRESSO (TV Aberta, Jogos & Lutas, Notícias)
    // =========================================================================

    private View buildLiveProgressRail(String title, List<ChannelGrouper.GroupedChannel> list,
                                       String customAction, View.OnClickListener customClick) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        String actionTxt = customAction != null ? customAction : "Ver todos ›";
        View.OnClickListener click = customClick != null ? customClick
                : v -> showCategorySheet(title, list);
        sec.addView(makeRailHeader(title, actionTxt, click));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(14, list.size());
        for (int i = 0; i < limit; i++) {
            row.addView(buildEpgCard(list.get(i), dp(246)));
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    private View buildEpgCard(ChannelGrouper.GroupedChannel gc, int widthPx) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setBackground(rippleCard(C_CARD, 14, C_STROKE, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(10);
        card.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        top.addView(makeNetworkEmblem(gcLogo(gc), gc.displayName, 44));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(11);
        col.setLayoutParams(clp);

        TextView name = new TextView(this);
        name.setText(cleanChannelLabel(gc.displayName));
        name.setTextColor(C_WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        name.setTypeface(null, Typeface.BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);

        EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
        TextView nowTv = new TextView(this);
        nowTv.setText(epg != null && !TextUtils.isEmpty(epg.title) ? epg.title : "Ao vivo");
        nowTv.setTextColor(C_MUTED);
        nowTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        nowTv.setMaxLines(1);
        nowTv.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(nowTv);

        top.addView(col);
        card.addView(top);

        // Barra fina de progresso do programa
        FrameLayout track = new FrameLayout(this);
        track.setBackground(roundBg(Color.parseColor("#22FFFFFF"), 2, 0, 0));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2));
        tLp.topMargin = dp(10);
        track.setLayoutParams(tLp);

        int pct = (epg != null && epg.progressPct > 0) ? Math.min(100, epg.progressPct) : 35;
        View fill = new View(this);
        fill.setBackground(roundBg(C_GOLD, 2, 0, 0));
        int fillW = Math.max(dp(12), (int) ((widthPx - dp(24)) * (pct / 100f)));
        fill.setLayoutParams(new FrameLayout.LayoutParams(fillW, ViewGroup.LayoutParams.MATCH_PARENT));
        track.addView(fill);
        card.addView(track);

        if (epg != null && !TextUtils.isEmpty(epg.nextTitle)) {
            TextView next = new TextView(this);
            next.setText("A seguir: " + epg.nextTitle);
            next.setTextColor(C_DIM);
            next.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            next.setMaxLines(1);
            next.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nLp.topMargin = dp(5);
            next.setLayoutParams(nLp);
            card.addView(next);
        }

        card.setOnClickListener(v -> playGroupedChannel(gc));
        attachPressScale(card, 0.97f);
        return card;
    }

    // =========================================================================
    // FILEIRA PÔSTER VERTICAL (Filmes & Séries na TV)
    // =========================================================================

    private View buildCinemaPosterRail(String title, List<ChannelGrouper.GroupedChannel> list) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader(title, "Ver todos ›", v -> showCategorySheet(title, list)));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(16, list.size());
        for (int i = 0; i < limit; i++) {
            final ChannelGrouper.GroupedChannel gc = list.get(i);
            int brand = pickBrandColor(gc.displayName);

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                    adjustAlpha(brand, 0.42f), C_CARD
            });
            bg.setCornerRadius(dp(14));
            bg.setStroke(dp(1), C_STROKE);
            card.setBackground(bg);
            card.setPadding(dp(12), dp(14), dp(12), dp(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(136), dp(164));
            lp.rightMargin = dp(10);
            card.setLayoutParams(lp);

            View emblem = makeNetworkEmblem(gcLogo(gc), gc.displayName, 54);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(54), dp(54));
            elp.gravity = Gravity.CENTER_HORIZONTAL;
            elp.topMargin = dp(6);
            elp.bottomMargin = dp(12);
            emblem.setLayoutParams(elp);
            card.addView(emblem);

            View sp = new View(this);
            sp.setLayoutParams(new LinearLayout.LayoutParams(1, 0, 1f));
            card.addView(sp);

            TextView name = new TextView(this);
            name.setText(cleanChannelLabel(gc.displayName));
            name.setTextColor(C_WHITE);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            name.setTypeface(null, Typeface.BOLD);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(name);

            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
            TextView sub = new TextView(this);
            sub.setText(epg != null && !TextUtils.isEmpty(epg.title) ? epg.title : "Filme ao vivo");
            sub.setTextColor(C_MUTED);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            sub.setGravity(Gravity.CENTER);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(2);
            sub.setLayoutParams(slp);
            card.addView(sub);

            card.setOnClickListener(v -> playGroupedChannel(gc));
            attachPressScale(card, 0.96f);
            row.addView(card);
        }

        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // =========================================================================
    // FILEIRA COMPACTA (Infantil & Documentários)
    // =========================================================================

    private View buildCompactRail(String title, List<ChannelGrouper.GroupedChannel> list) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader(title, "Ver todos ›", v -> showCategorySheet(title, list)));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(14, list.size());
        for (int i = 0; i < limit; i++) {
            final ChannelGrouper.GroupedChannel gc = list.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(dp(10), dp(12), dp(10), dp(10));
            card.setBackground(rippleCard(C_CARD, 14, C_STROKE, 1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(124), dp(116));
            lp.rightMargin = dp(10);
            card.setLayoutParams(lp);

            View emblem = makeNetworkEmblem(gcLogo(gc), gc.displayName, 46);
            card.addView(emblem);

            TextView name = new TextView(this);
            name.setText(cleanChannelLabel(gc.displayName));
            name.setTextColor(C_WHITE);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            name.setTypeface(null, Typeface.BOLD);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(8);
            name.setLayoutParams(nlp);
            card.addView(name);

            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
            TextView sub = new TextView(this);
            sub.setText(epg != null && !TextUtils.isEmpty(epg.title) ? epg.title : "Ao vivo");
            sub.setTextColor(C_DIM);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            sub.setGravity(Gravity.CENTER);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(sub);

            card.setOnClickListener(v -> playGroupedChannel(gc));
            attachPressScale(card, 0.96f);
            row.addView(card);
        }

        sec.addView(makeHScrollRow(row));
        return sec;
    }

    private View buildFooterAllCategories() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        wrap.setPadding(dp(18), dp(24), dp(18), dp(8));

        TextView btn = new TextView(this);
        btn.setText("Explorar todas as " + rawCategories.size() + " categorias da lista  ›");
        btn.setTextColor(C_MUTED);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(16), dp(13), dp(16), dp(13));
        btn.setBackground(rippleCard(C_SURFACE, 12, C_STROKE, 1));
        btn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btn.setOnClickListener(v -> showRawCategoriesSheet());
        wrap.addView(btn);
        return wrap;
    }

    // =========================================================================
    // EMBLEMA DE EMISSORA GARANTIDO (NUNCA MAIS QUADRADO PRETO VAZIO!)
    // =========================================================================

    /**
     * Renderiza sempre o emblema tipográfico colorido da rede por baixo e carrega
     * o logo HTTP por cima via callback: se a URL falhar ou demorar, o emblema limpo
     * da emissora permanece visível com 100% de nitidez.
     */
    private View makeNetworkEmblem(String logoUrl, String channelName, int sizeDp) {
        FrameLayout box = new FrameLayout(this);
        int brandColor = pickBrandColor(channelName);
        GradientDrawable bg = ditheredGrad(GradientDrawable.Orientation.TL_BR, new int[] {
                brandColor, Color.parseColor("#13151C")
        });
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), Color.parseColor("#24FFFFFF"));
        box.setBackground(bg);
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));

        // Camada 1 (sempre visível como fallback imediato): marca tipográfica curta da rede
        TextView brandTv = new TextView(this);
        brandTv.setText(shortBrandMark(channelName));
        brandTv.setTextColor(C_WHITE);
        brandTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeDp >= 50 ? 11 : 9.5f);
        brandTv.setTypeface(null, Typeface.BOLD);
        brandTv.setGravity(Gravity.CENTER);
        brandTv.setPadding(dp(3), dp(2), dp(3), dp(2));
        brandTv.setMaxLines(2);
        brandTv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.addView(brandTv);

        // Camada 2: Logo real carregado via callback (só aparece se bmp != null!)
        if (!TextUtils.isEmpty(logoUrl) && logoUrl.trim().startsWith("http")) {
            final ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(dp(5), dp(5), dp(5), dp(5));
            iv.setVisibility(View.INVISIBLE);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            box.addView(iv);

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
                        brandTv.setVisibility(View.GONE);
                        // Fundo neutro suave para logos PNG/JPG
                        box.setBackground(roundBg(Color.parseColor("#1A1D26"), 10, Color.parseColor("#22FFFFFF"), 1));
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

    private static String cleanChannelLabel(String raw) {
        if (TextUtils.isEmpty(raw)) return "Canal";
        String c = raw.replaceAll("(?i)\\b(fhd|uhd|4k|hd|sd|h265|hevc)\\b", "").replaceAll("\\s+", " ").trim();
        return c.isEmpty() ? raw : c;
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

        if (TextUtils.isEmpty(q)) {
            if (!recentItems.isEmpty()) {
                addSearchSectionTitle("Assistidos recentemente");
                for (int i = 0; i < Math.min(6, recentItems.size()); i++) {
                    searchResultsList.addView(makeRawItemSearchRow(recentItems.get(i)));
                }
            }
            if (!favItems.isEmpty()) {
                addSearchSectionTitle("Seus favoritos");
                for (int i = 0; i < Math.min(8, favItems.size()); i++) {
                    searchResultsList.addView(makeRawItemSearchRow(favItems.get(i)));
                }
            }
            if (recentItems.isEmpty() && favItems.isEmpty()) {
                TextView hint = new TextView(this);
                hint.setText("Digite o nome de qualquer canal, jogo ou programa.\nEx.: Globo, SporTV, Premiere, HBO, Telecine, CNN...");
                hint.setTextColor(C_MUTED);
                hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                hint.setLineSpacing(0f, 1.3f);
                hint.setPadding(dp(4), dp(18), dp(4), dp(18));
                searchResultsList.addView(hint);
            }
            return;
        }

        List<ChannelGrouper.GroupedChannel> matches = new ArrayList<>();
        for (ChannelGrouper.GroupedChannel gc : allGrouped) {
            if (norm(gc.displayName).contains(q) || norm(gcGroup(gc)).contains(q)) {
                matches.add(gc);
            } else {
                EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
                if (epg != null && norm(epg.title).contains(q)) matches.add(gc);
            }
            if (matches.size() >= 80) break;
        }

        Map<ChannelGrouper.GroupedChannel, Integer> searchScores = new HashMap<>();
        for (ChannelGrouper.GroupedChannel gc : matches) {
            if (gc != null) searchScores.put(gc, scoreChannel(gc));
        }
        Collections.sort(matches, (a, b) -> {
            if (a == b) return 0;
            if (a == null) return 1;
            if (b == null) return -1;
            boolean as = norm(a.displayName).startsWith(q);
            boolean bs = norm(b.displayName).startsWith(q);
            if (as != bs) return as ? -1 : 1;
            Integer saObj = searchScores.get(a);
            Integer sbObj = searchScores.get(b);
            return Integer.compare(sbObj != null ? sbObj : 0, saObj != null ? saObj : 0);
        });

        addSearchSectionTitle(matches.isEmpty()
                ? "Nenhum resultado para \"" + raw.trim() + "\""
                : matches.size() + (matches.size() == 1 ? " canal" : " canais"));

        for (ChannelGrouper.GroupedChannel gc : matches) {
            searchResultsList.addView(makeChannelListRow(gc, null));
        }
    }

    private void addSearchSectionTitle(String title) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(C_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(dp(2), dp(12), dp(2), dp(8));
        searchResultsList.addView(tv);
    }

    private View makeRawItemSearchRow(CatalogDb.Item it) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(9), dp(12), dp(9));
        row.setBackground(rippleCard(C_CARD, 12, C_STROKE, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);

        row.addView(makeNetworkEmblem(it.logo, it.name, 42));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(12);
        col.setLayoutParams(clp);

        TextView name = new TextView(this);
        name.setText(cleanChannelLabel(it.name));
        name.setTextColor(C_WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        name.setTypeface(null, Typeface.BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);

        EpgHelper.NowInfo epg = EpgHelper.getNowInfo(it.name);
        TextView sub = new TextView(this);
        sub.setText(epg != null && !TextUtils.isEmpty(epg.title) ? epg.title : "Ao vivo");
        sub.setTextColor(C_MUTED);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(sub);

        row.addView(col);
        row.setOnClickListener(v -> playRawItem(it));
        return row;
    }

    private View makeChannelListRow(ChannelGrouper.GroupedChannel gc, Dialog parentDialog) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(9), dp(12), dp(9));
        row.setBackground(rippleCard(C_CARD, 12, C_STROKE, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);

        row.addView(makeNetworkEmblem(gcLogo(gc), gc.displayName, 42));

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
                ? epg.title
                : (TextUtils.isEmpty(gcGroup(gc)) ? "Ao vivo" : gcGroup(gc)));
        sub.setTextColor(C_MUTED);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(sub);

        row.addView(col);

        TextView play = new TextView(this);
        play.setText("▶");
        play.setTextColor(C_GOLD);
        play.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        play.setPadding(dp(8), dp(6), dp(4), dp(6));
        row.addView(play);

        row.setOnClickListener(v -> {
            if (parentDialog != null) parentDialog.dismiss();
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
            w.setDimAmount(0.80f);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundBg(Color.parseColor("#0E0F14"), 22, C_STROKE, 1));
        sheet.setPadding(dp(20), dp(12), dp(20), dp(24));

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
                ViewGroup.LayoutParams.MATCH_PARENT, dp(156));
        bLp.bottomMargin = dp(14);
        banner.setLayoutParams(bLp);

        ImageView art = new ImageView(this);
        safeSetImageResource(art, cam != null ? cam.photoRes : R.drawable.art_real_bbb_piscina);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        banner.addView(art);
        sheet.addView(banner);

        TextView kicker = new TextView(this);
        kicker.setText("EM BREVE  ·  CÂMERAS 24H");
        kicker.setTextColor(C_GOLD);
        kicker.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        kicker.setTypeface(null, Typeface.BOLD);
        kicker.setLetterSpacing(0.10f);
        sheet.addView(kicker);

        TextView title = new TextView(this);
        title.setText(cam != null ? "BBB 27 · " + cam.title : "BBB 27");
        title.setTextColor(C_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(null, Typeface.BOLD);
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
        remindBtn.setTextColor(Color.BLACK);
        remindBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        remindBtn.setTypeface(null, Typeface.BOLD);
        remindBtn.setGravity(Gravity.CENTER);
        remindBtn.setBackground(rippleCard(C_GOLD, 10, 0, 0));
        remindBtn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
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
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        closeBtn.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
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
            w.setDimAmount(0.80f);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundBg(Color.parseColor("#0B0C10"), 22, C_STROKE, 1));
        sheet.setPadding(dp(16), dp(14), dp(16), dp(18));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(2), 0, dp(2), dp(10));

        TextView tTv = new TextView(this);
        tTv.setText(title + " (" + list.size() + ")");
        tTv.setTextColor(C_WHITE);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tTv.setTypeface(null, Typeface.BOLD);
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
        filterEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        filterEt.setSingleLine(true);
        filterEt.setPadding(dp(14), dp(10), dp(14), dp(10));
        filterEt.setBackground(roundBg(C_CARD, 12, C_STROKE, 1));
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
                if (!TextUtils.isEmpty(q) && !norm(gc.displayName).contains(q)) continue;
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
            w.setDimAmount(0.80f);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundBg(Color.parseColor("#0B0C10"), 22, C_STROKE, 1));
        sheet.setPadding(dp(16), dp(14), dp(16), dp(18));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(2), 0, dp(2), dp(12));

        TextView tTv = new TextView(this);
        tTv.setText("Todas as categorias");
        tTv.setTextColor(C_WHITE);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tTv.setTypeface(null, Typeface.BOLD);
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
