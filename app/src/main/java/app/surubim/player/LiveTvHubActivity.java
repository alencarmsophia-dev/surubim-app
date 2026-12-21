package app.surubim.player;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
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
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Central de Canais ao Vivo (OLED #000000) — Arquitetura Cinema SURUBIM.
 *
 * - Hero moderno no mesmo padrao do Inicio (com banner exclusivo BBB 27 + canais destaque no ar)
 * - Fileira dedicada BBB 27 Cameras 24h (estado trancado "Em breve", desbloqueio automatico se houver canais)
 * - Fileiras organizadas com ritmos visuais distintos (TV Aberta com barra EPG, Esportes + atalho Central,
 *   Cinema & Series vertical, Noticias 24h estilo bancada, Documentarios, Infantil, Variedades e Grade Completa)
 * - Busca instantanea por canal/categoria/programa + Blindagem absoluta do Perfil Kids
 */
public class LiveTvHubActivity extends AppCompatActivity {

    // Paleta OLED oficial SURUBIM
    private static final int C_BG          = Color.parseColor("#000000");
    private static final int C_CARD        = Color.parseColor("#111217");
    private static final int C_ELEV        = Color.parseColor("#14151B");
    private static final int C_STROKE      = Color.parseColor("#1CFFFFFF");
    private static final int C_GOLD        = Color.parseColor("#E5B853");
    private static final int C_GOLD_SOFT   = Color.parseColor("#29E5B853");
    private static final int C_GOLD_STROKE = Color.parseColor("#55E5B853");
    private static final int C_TEXT        = Color.WHITE;
    private static final int C_MUTED       = Color.parseColor("#9BA5B8");
    private static final int C_DIM         = Color.parseColor("#646D80");
    private static final int C_LIVE        = Color.parseColor("#EF4444");
    private static final int C_LIVE_BG     = Color.parseColor("#26EF4444");
    private static final int C_LIVE_STROKE = Color.parseColor("#59EF4444");
    private static final int C_BBB_ACCENT  = Color.parseColor("#A855F7");

    private static final String PREF_BBB27_REMIND = "bbb27_launch_remind_v1";

    private static final class HeroSlide {
        final boolean isBbb27;
        final String eyebrow;
        final String title;
        final String meta;
        final String badge;
        final ChannelGrouper.GroupedChannel channel;
        final int accentColor;

        HeroSlide(boolean isBbb27, String eyebrow, String title, String meta, String badge,
                  ChannelGrouper.GroupedChannel channel, int accentColor) {
            this.isBbb27 = isBbb27;
            this.eyebrow = eyebrow;
            this.title = title;
            this.meta = meta;
            this.badge = badge;
            this.channel = channel;
            this.accentColor = accentColor;
        }
    }

    private static final class BbbCamSpec {
        final String code;
        final String title;
        final String subtitle;
        final int accentA;
        final int accentB;

        BbbCamSpec(String code, String title, String subtitle, int accentA, int accentB) {
            this.code = code;
            this.title = title;
            this.subtitle = subtitle;
            this.accentA = accentA;
            this.accentB = accentB;
        }
    }

    private static final BbbCamSpec[] BBB27_CAMS = new BbbCamSpec[] {
            new BbbCamSpec("CAM 01", "Camera Principal · 24h", "Sinal principal da casa ao vivo", Color.parseColor("#3B1C54"), Color.parseColor("#18121E")),
            new BbbCamSpec("CAM 02", "Quarto do Lider", "Bastidores e estrategias", Color.parseColor("#473210"), Color.parseColor("#181410")),
            new BbbCamSpec("CAM 03", "Piscina & Area Externa", "Provas, festas e convivio", Color.parseColor("#103A4F"), Color.parseColor("#0F171F")),
            new BbbCamSpec("CAM 04", "Cozinha & Sala", "Dia a dia completo da casa", Color.parseColor("#3A1A28"), Color.parseColor("#171117")),
            new BbbCamSpec("CAM 05", "Confessionario & Festas", "Momentos decisivos ao vivo", Color.parseColor("#2B1C4A"), Color.parseColor("#13121E")),
            new BbbCamSpec("CAM 06", "Mosaico da Casa", "Acompanhe multiplos ambientes", Color.parseColor("#1B3832"), Color.parseColor("#101918"))
    };

    private float density = 1f;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ScrollView mainScroll;
    private LinearLayout topHeader;
    private View topDivider;
    private View topSpacer;
    private TextView tvCountPill;
    private LinearLayout searchBarWrap;
    private EditText etSearch;
    private LinearLayout contentCol;
    private LinearLayout searchResultsWrap;

    // Hero state
    private final List<HeroSlide> heroSlides = new ArrayList<>();
    private int heroIndex = 0;
    private Bbb27HeroCanvasView heroBbbCanvas;
    private FrameLayout heroLiveArtBox;
    private ImageView ivHeroChannelLogo;
    private TextView tvHeroChannelMono;
    private TextView tvHeroPill;
    private TextView tvHeroTitle;
    private TextView tvHeroMeta;
    private TextView tvHeroPrimaryLabel;
    private ImageView ivHeroPrimaryIcon;
    private LinearLayout heroPrimaryBtn;
    private TextView tvHeroSecondaryLabel;
    private ImageView ivHeroSecondaryIcon;
    private LinearLayout heroSecondaryBtn;
    private LinearLayout heroDots;
    private float heroDownX, heroDownY;
    private boolean heroSwiping;

    private final Runnable heroAutoTick = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            if (heroSlides.size() > 1) {
                heroIndex = (heroIndex + 1) % heroSlides.size();
                bindHeroSlide(heroIndex);
            }
            mainHandler.postDelayed(this, 6500);
        }
    };

    // Catalogo agrupado em memoria
    private List<ChannelGrouper.GroupedChannel> allGrouped = new ArrayList<>();
    private List<CatalogDb.Item> recentItems = new ArrayList<>();
    private List<CatalogDb.Item> favItems = new ArrayList<>();
    private List<CatalogDb.CategoryCount> rawCategories = new ArrayList<>();
    private final Map<String, List<ChannelGrouper.GroupedChannel>> buckets = new LinkedHashMap<>();
    private List<ChannelGrouper.GroupedChannel> realBbbChannels = new ArrayList<>();
    private int loadEpoch = 0;

    public static void open(Context ctx) {
        if (ctx == null) return;
        if (ProfileManager.isKidsMode(ctx)) return;
        Intent i = new Intent(ctx, LiveTvHubActivity.class);
        ctx.startActivity(i);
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
            if (!isFinishing() && !isDestroyed() && !allGrouped.isEmpty()) {
                rebuildHeroAndRails();
            }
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
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void startHeroTicker() {
        mainHandler.removeCallbacks(heroAutoTick);
        if (heroSlides.size() > 1) {
            mainHandler.postDelayed(heroAutoTick, 6500);
        }
    }

    private void configureOledWindow() {
        Window w = getWindow();
        w.setFormat(PixelFormat.RGBA_8888);
        w.setBackgroundDrawable(new ColorDrawable(C_BG));
        w.setStatusBarColor(C_BG);
        w.setNavigationBarColor(C_BG);
        View decor = w.getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    private int dp(int v) {
        return Math.round(v * density);
    }

    private GradientDrawable roundBg(int fill, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0 && strokeColor != 0) d.setStroke(dp(strokeDp), strokeColor);
        d.setDither(true);
        return d;
    }

    private Drawable rippleCard(int fill, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable bg = roundBg(fill, radiusDp, strokeColor, strokeDp);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#24FFFFFF")), bg, mask);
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
                view.animate().scaleX(downScale).scaleY(downScale).setDuration(85).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
            }
            return false;
        });
    }

    private void buildRootUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);

        mainScroll = new ScrollView(this);
        mainScroll.setBackgroundColor(C_BG);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout scrollBody = new LinearLayout(this);
        scrollBody.setOrientation(LinearLayout.VERTICAL);
        scrollBody.setPadding(0, 0, 0, dp(36));

        topSpacer = new View(this);
        scrollBody.addView(topSpacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        // Hero Carousel (mesmo modelo moderno do Inicio)
        scrollBody.addView(buildHeroSection());

        // Resultados da busca (oculto ate digitar)
        searchResultsWrap = new LinearLayout(this);
        searchResultsWrap.setOrientation(LinearLayout.VERTICAL);
        searchResultsWrap.setVisibility(View.GONE);
        searchResultsWrap.setPadding(dp(16), dp(12), dp(16), dp(16));
        scrollBody.addView(searchResultsWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Coluna das fileiras organizadas
        contentCol = new LinearLayout(this);
        contentCol.setOrientation(LinearLayout.VERTICAL);
        scrollBody.addView(contentCol, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mainScroll.addView(scrollBody, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(mainScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Barra superior Sticky Edge-to-Edge
        LinearLayout topOverlay = new LinearLayout(this);
        topOverlay.setOrientation(LinearLayout.VERTICAL);
        topOverlay.setElevation(dp(10));

        topHeader = new LinearLayout(this);
        topHeader.setOrientation(LinearLayout.HORIZONTAL);
        topHeader.setGravity(Gravity.CENTER_VERTICAL);
        topHeader.setPadding(dp(8), dp(10), dp(12), dp(10));
        topHeader.setBackgroundColor(Color.parseColor("#CC000000"));

        FrameLayout btnBack = new FrameLayout(this);
        btnBack.setBackground(rippleCard(Color.TRANSPARENT, 20, 0, 0));
        ImageView icBack = new ImageView(this);
        icBack.setImageResource(R.drawable.ic_back);
        icBack.setColorFilter(C_TEXT, PorterDuff.Mode.SRC_IN);
        btnBack.addView(icBack, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        btnBack.setOnClickListener(v -> finish());
        topHeader.addView(btnBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.logo_mark);
        mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(26), dp(26));
        mlp.leftMargin = dp(2);
        topHeader.addView(mark, mlp);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Ao Vivo");
        tvTitle.setTextColor(C_TEXT);
        tvTitle.setTextSize(19.5f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setPadding(dp(8), 0, dp(8), 0);
        topHeader.addView(tvTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tvCountPill = new TextView(this);
        tvCountPill.setText("● AO VIVO");
        tvCountPill.setTextColor(Color.parseColor("#FF7A7A"));
        tvCountPill.setTextSize(10.5f);
        tvCountPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvCountPill.setPadding(dp(9), dp(4), dp(9), dp(4));
        tvCountPill.setBackground(roundBg(C_LIVE_BG, 99, C_LIVE_STROKE, 1));
        topHeader.addView(tvCountPill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View spacer = new View(this);
        topHeader.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        FrameLayout btnSearch = new FrameLayout(this);
        btnSearch.setBackground(rippleCard(C_ELEV, 18, C_STROKE, 1));
        ImageView icSearch = new ImageView(this);
        icSearch.setImageResource(R.drawable.ic_nav_search_modern);
        icSearch.setColorFilter(C_TEXT, PorterDuff.Mode.SRC_IN);
        btnSearch.addView(icSearch, new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER));
        btnSearch.setOnClickListener(v -> toggleSearchBar());
        topHeader.addView(btnSearch, new LinearLayout.LayoutParams(dp(36), dp(36)));

        topOverlay.addView(topHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Barra de busca retratil
        searchBarWrap = new LinearLayout(this);
        searchBarWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchBarWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchBarWrap.setBackgroundColor(Color.parseColor("#F0000000"));
        searchBarWrap.setPadding(dp(16), dp(2), dp(16), dp(10));
        searchBarWrap.setVisibility(View.GONE);

        LinearLayout searchBox = new LinearLayout(this);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackground(roundBg(C_ELEV, 12, C_STROKE, 1));
        searchBox.setPadding(dp(12), dp(2), dp(8), dp(2));

        ImageView icS2 = new ImageView(this);
        icS2.setImageResource(R.drawable.ic_nav_search_modern);
        icS2.setColorFilter(C_MUTED, PorterDuff.Mode.SRC_IN);
        searchBox.addView(icS2, new LinearLayout.LayoutParams(dp(16), dp(16)));

        etSearch = new EditText(this);
        etSearch.setHint("Buscar canal, categoria ou programa...");
        etSearch.setHintTextColor(C_DIM);
        etSearch.setTextColor(C_TEXT);
        etSearch.setTextSize(13.5f);
        etSearch.setSingleLine(true);
        etSearch.setBackground(null);
        etSearch.setPadding(dp(10), dp(9), dp(8), dp(9));
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                renderSearchQuery(s == null ? "" : s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchBox.addView(etSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnClear = new TextView(this);
        btnClear.setText("✕");
        btnClear.setTextColor(C_MUTED);
        btnClear.setTextSize(14f);
        btnClear.setPadding(dp(8), dp(6), dp(8), dp(6));
        btnClear.setOnClickListener(v -> {
            if (etSearch.getText().length() > 0) {
                etSearch.setText("");
            } else {
                toggleSearchBar();
            }
        });
        searchBox.addView(btnClear);

        searchBarWrap.addView(searchBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        topOverlay.addView(searchBarWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        topDivider = new View(this);
        topDivider.setBackgroundColor(C_STROKE);
        topDivider.setAlpha(0f);
        topOverlay.addView(topDivider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        root.addView(topOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        mainScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            int sy = mainScroll.getScrollY();
            float t = Math.min(1f, Math.max(0f, sy / (float) Math.max(1, dp(100))));
            topHeader.setBackgroundColor(Color.argb(Math.round(204 + t * 51), 0, 0, 0));
            topDivider.setAlpha(t * 0.9f);
        });

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            topHeader.setPadding(dp(8), bars.top + dp(8), dp(12), dp(10));
            ViewGroup.LayoutParams spLp = topSpacer.getLayoutParams();
            if (spLp != null) {
                spLp.height = bars.top + dp(60);
                topSpacer.setLayoutParams(spLp);
            }
            scrollBody.setPadding(0, 0, 0, bars.bottom + dp(32));
            return insets;
        });

        setContentView(root);
    }

    private View buildHeroSection() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        FrameLayout hero = new FrameLayout(this);
        hero.setBackgroundResource(R.drawable.bg_netflix_hero_card);
        hero.setClipToOutline(true);
        hero.setElevation(dp(8));

        // Camada 1: Arte cinematografica nativa do BBB 27 (zero alocacao em onDraw, nitidez infinita)
        heroBbbCanvas = new Bbb27HeroCanvasView(this);
        hero.addView(heroBbbCanvas, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Camada 2: Arte de destaque para canais ao vivo reais (gradient + logo gigante estilizado)
        heroLiveArtBox = new FrameLayout(this);
        heroLiveArtBox.setVisibility(View.GONE);
        FrameLayout logoHalo = new FrameLayout(this);
        logoHalo.setBackground(roundBg(Color.parseColor("#24FFFFFF"), 24, Color.parseColor("#33FFFFFF"), 1));
        ivHeroChannelLogo = new ImageView(this);
        ivHeroChannelLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivHeroChannelLogo.setPadding(dp(18), dp(18), dp(18), dp(18));
        logoHalo.addView(ivHeroChannelLogo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        tvHeroChannelMono = new TextView(this);
        tvHeroChannelMono.setTextColor(C_GOLD);
        tvHeroChannelMono.setTextSize(34f);
        tvHeroChannelMono.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        tvHeroChannelMono.setGravity(Gravity.CENTER);
        tvHeroChannelMono.setVisibility(View.GONE);
        logoHalo.addView(tvHeroChannelMono, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams haloLp = new FrameLayout.LayoutParams(dp(132), dp(132), Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        haloLp.topMargin = dp(78);
        heroLiveArtBox.addView(logoHalo, haloLp);
        hero.addView(heroLiveArtBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Gradiente inferior cinematografico identico ao Hero do Inicio
        View botFade = new View(this);
        botFade.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                Color.parseColor("#00000000"),
                Color.parseColor("#6607090E"),
                Color.parseColor("#E007090E"),
                Color.parseColor("#FA07090E")
        }));
        hero.addView(botFade, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(260), Gravity.BOTTOM));

        // Selo S no canto superior esquerdo (identico ao Hero do Inicio)
        ImageView cardMark = new ImageView(this);
        cardMark.setImageResource(R.drawable.logo_mark);
        cardMark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams cmlp = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.START);
        cmlp.setMargins(dp(14), dp(14), 0, 0);
        hero.addView(cardMark, cmlp);

        // Pilula superior direita (EM BREVE / NO AR AGORA)
        tvHeroPill = new TextView(this);
        tvHeroPill.setTextColor(C_GOLD);
        tvHeroPill.setTextSize(10.5f);
        tvHeroPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        tvHeroPill.setBackground(roundBg(Color.parseColor("#A612141C"), 99, C_GOLD_STROKE, 1));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        plp.setMargins(0, dp(14), dp(14), 0);
        hero.addView(tvHeroPill, plp);

        // Stack inferior (Titulo, Metadados, Botao Dourado, Botao Glass)
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER_HORIZONTAL);
        info.setPadding(dp(16), 0, dp(16), dp(16));

        tvHeroTitle = new TextView(this);
        tvHeroTitle.setTextColor(C_TEXT);
        tvHeroTitle.setTextSize(26f);
        tvHeroTitle.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        tvHeroTitle.setGravity(Gravity.CENTER);
        tvHeroTitle.setMaxLines(2);
        tvHeroTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroTitle.setShadowLayer(10f, 0f, 2f, Color.parseColor("#DD000000"));
        tvHeroTitle.setPadding(dp(6), dp(2), dp(6), dp(6));
        info.addView(tvHeroTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tvHeroMeta = new TextView(this);
        tvHeroMeta.setTextColor(Color.parseColor("#E6ECF7"));
        tvHeroMeta.setTextSize(13f);
        tvHeroMeta.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvHeroMeta.setGravity(Gravity.CENTER);
        tvHeroMeta.setMaxLines(1);
        tvHeroMeta.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroMeta.setPadding(dp(6), 0, dp(6), dp(14));
        info.addView(tvHeroMeta, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Botao primario dourado (mesmo drawable bg_netflix_btn_primary)
        heroPrimaryBtn = new LinearLayout(this);
        heroPrimaryBtn.setOrientation(LinearLayout.HORIZONTAL);
        heroPrimaryBtn.setGravity(Gravity.CENTER);
        heroPrimaryBtn.setBackgroundResource(R.drawable.bg_netflix_btn_primary);
        ivHeroPrimaryIcon = new ImageView(this);
        ivHeroPrimaryIcon.setImageResource(R.drawable.ic_lock_minimal);
        ivHeroPrimaryIcon.setColorFilter(Color.parseColor("#0D1017"), PorterDuff.Mode.SRC_IN);
        heroPrimaryBtn.addView(ivHeroPrimaryIcon, new LinearLayout.LayoutParams(dp(16), dp(16)));
        tvHeroPrimaryLabel = new TextView(this);
        tvHeroPrimaryLabel.setText("Em breve — Ver detalhes");
        tvHeroPrimaryLabel.setTextColor(Color.parseColor("#0D1017"));
        tvHeroPrimaryLabel.setTextSize(14.5f);
        tvHeroPrimaryLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroPrimaryLabel.setPadding(dp(8), 0, 0, 0);
        heroPrimaryBtn.addView(tvHeroPrimaryLabel);
        attachPressScale(heroPrimaryBtn, 0.97f);
        heroPrimaryBtn.setOnClickListener(v -> onHeroPrimaryClick());
        info.addView(heroPrimaryBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        // Botao secundario glass (mesmo drawable bg_netflix_btn_secondary)
        heroSecondaryBtn = new LinearLayout(this);
        heroSecondaryBtn.setOrientation(LinearLayout.HORIZONTAL);
        heroSecondaryBtn.setGravity(Gravity.CENTER);
        heroSecondaryBtn.setBackgroundResource(R.drawable.bg_netflix_btn_secondary);
        ivHeroSecondaryIcon = new ImageView(this);
        ivHeroSecondaryIcon.setImageResource(R.drawable.ic_plus);
        ivHeroSecondaryIcon.setColorFilter(C_TEXT, PorterDuff.Mode.SRC_IN);
        heroSecondaryBtn.addView(ivHeroSecondaryIcon, new LinearLayout.LayoutParams(dp(16), dp(16)));
        tvHeroSecondaryLabel = new TextView(this);
        tvHeroSecondaryLabel.setText("Avisar na estreia");
        tvHeroSecondaryLabel.setTextColor(C_TEXT);
        tvHeroSecondaryLabel.setTextSize(14f);
        tvHeroSecondaryLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroSecondaryLabel.setPadding(dp(8), 0, 0, 0);
        heroSecondaryBtn.addView(tvHeroSecondaryLabel);
        attachPressScale(heroSecondaryBtn, 0.97f);
        heroSecondaryBtn.setOnClickListener(v -> onHeroSecondaryClick());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        slp.topMargin = dp(10);
        info.addView(heroSecondaryBtn, slp);

        hero.addView(info, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // Swipe horizontal no Hero (identico ao Inicio)
        hero.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                heroDownX = ev.getX();
                heroDownY = ev.getY();
                heroSwiping = false;
            } else if (act == MotionEvent.ACTION_MOVE) {
                float dx = Math.abs(ev.getX() - heroDownX);
                float dy = Math.abs(ev.getY() - heroDownY);
                if (dx > dp(12) && dx > dy * 1.2f) {
                    heroSwiping = true;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                }
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (heroSwiping && heroSlides.size() > 1) {
                    float dx = ev.getX() - heroDownX;
                    if (Math.abs(dx) > dp(36)) {
                        heroIndex = dx < 0
                                ? (heroIndex + 1) % heroSlides.size()
                                : (heroIndex - 1 + heroSlides.size()) % heroSlides.size();
                        bindHeroSlide(heroIndex);
                        startHeroTicker();
                    }
                    heroSwiping = false;
                    return true;
                }
            }
            return false;
        });

        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(432));
        hlp.setMargins(dp(16), dp(4), dp(16), 0);
        wrap.addView(hero, hlp);

        // Dots de paginacao
        heroDots = new LinearLayout(this);
        heroDots.setOrientation(LinearLayout.HORIZONTAL);
        heroDots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.setMargins(0, dp(12), 0, dp(6));
        wrap.addView(heroDots, dlp);

        return wrap;
    }

    private void loadLiveCatalogAsync() {
        final int ep = ++loadEpoch;
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            boolean hideAdult = AdultContentFilter.isEnabled(this);

            List<CatalogDb.Item> raw = db.queryPage(0, "Todos", 3500, 0);
            List<CatalogDb.Item> clean = new ArrayList<>(raw.size());
            for (CatalogDb.Item it : raw) {
                if (it == null) continue;
                if (hideAdult && AdultContentFilter.isAdultItem(it)) continue;
                clean.add(it);
            }
            List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(clean);

            List<CatalogDb.Item> rec = db.getLiveRecent(12);
            List<CatalogDb.Item> fav = db.getFavoritesByType(0);
            List<CatalogDb.CategoryCount> cats = db.getLiveCategoryCounts();
            List<CatalogDb.CategoryCount> cleanCats = new ArrayList<>();
            for (CatalogDb.CategoryCount cc : cats) {
                if (cc == null || cc.name == null) continue;
                if (hideAdult && AdultContentFilter.isAdultGroup(cc.name)) continue;
                cleanCats.add(cc);
            }

            Map<String, List<ChannelGrouper.GroupedChannel>> map = categorizeChannels(grouped);
            List<ChannelGrouper.GroupedChannel> bbbFound = findRealBbbChannels(grouped);

            mainHandler.post(() -> {
                if (ep != loadEpoch || isFinishing() || isDestroyed()) return;
                allGrouped = grouped;
                recentItems = rec;
                favItems = fav;
                rawCategories = cleanCats;
                buckets.clear();
                buckets.putAll(map);
                realBbbChannels = bbbFound;
                if (tvCountPill != null) {
                    tvCountPill.setText("● " + grouped.size() + " CANAIS");
                }
                rebuildHeroAndRails();
            });
        });
    }

    private static String norm(String raw) {
        if (raw == null) return "";
        return Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    private List<ChannelGrouper.GroupedChannel> findRealBbbChannels(List<ChannelGrouper.GroupedChannel> all) {
        List<ChannelGrouper.GroupedChannel> out = new ArrayList<>();
        for (ChannelGrouper.GroupedChannel gc : all) {
            String n = norm(gc.displayName + " " + (gc.primary != null ? gc.primary.grp : ""));
            if (n.contains("bbb 27") || n.contains("bbb27") || n.contains("big brother brasil 27")) {
                out.add(gc);
            }
        }
        return out;
    }

    private Map<String, List<ChannelGrouper.GroupedChannel>> categorizeChannels(List<ChannelGrouper.GroupedChannel> all) {
        Map<String, List<ChannelGrouper.GroupedChannel>> map = new LinkedHashMap<>();
        String[] keys = new String[] {
                "TV Aberta", "Esportes", "Filmes & Series", "Noticias",
                "Documentarios", "Infantil", "Variedades", "24h & Musica"
        };
        for (String k : keys) map.put(k, new ArrayList<>());

        for (ChannelGrouper.GroupedChannel gc : all) {
            if (gc == null || gc.primary == null) continue;
            String n = norm(gc.displayName);
            String g = norm(gc.primary.grp);
            String comb = n + " " + g;

            if (g.contains("esport") || g.contains("sport") || g.contains("futebol")
                    || n.contains("sportv") || n.contains("premiere") || n.contains("espn")
                    || n.contains("combate") || n.contains("cazetv") || n.contains("caze tv")
                    || n.contains("bandsports") || n.contains("tnt sports") || n.contains("ufc")
                    || n.contains("nba") || n.contains("nosso futebol") || n.contains("paramount esporte")) {
                map.get("Esportes").add(gc);
            } else if (g.contains("abert") || n.startsWith("globo") || n.startsWith("tv globo")
                    || n.startsWith("sbt") || n.startsWith("record") || n.startsWith("band ")
                    || n.equals("band") || n.contains("redetv") || n.contains("tv cultura")
                    || n.contains("tv brasil") || n.contains("gazeta")) {
                map.get("TV Aberta").add(gc);
            } else if (g.contains("noticia") || g.contains("jornal") || g.contains("news")
                    || n.contains("globonews") || n.contains("cnn") || n.contains("bandnews")
                    || n.contains("jovem pan") || n.contains("record news") || n.contains("bbc")
                    || n.contains("bloomberg")) {
                map.get("Noticias").add(gc);
            } else if (g.contains("filme") || g.contains("serie") || g.contains("cinema")
                    || n.contains("hbo") || n.contains("telecine") || n.contains("megapix")
                    || n.contains("cinemax") || n.contains("warner") || n.contains("axn")
                    || n.contains("space") || n.contains("universal") || n.contains("paramount")
                    || n.contains("tnt") || n.contains("studio universal") || n.contains("sony")
                    || n.contains("star channel") || n.contains("amc") || n.contains("fx")) {
                map.get("Filmes & Series").add(gc);
            } else if (g.contains("doc") || g.contains("conhec") || g.contains("cienc")
                    || n.contains("discovery") || n.contains("nat geo") || n.contains("national geographic")
                    || n.contains("history") || n.contains("animal planet") || n.contains("hgtv")
                    || n.contains("tlc") || n.contains("investigacao") || n.contains("curta")) {
                map.get("Documentarios").add(gc);
            } else if (g.contains("infant") || g.contains("kids") || g.contains("desenh")
                    || n.contains("cartoon") || n.contains("gloob") || n.contains("nickelodeon")
                    || n.contains("nick jr") || n.contains("disney") || n.contains("discovery kids")
                    || n.contains("dreamworks") || n.contains("zoo moo")) {
                map.get("Infantil").add(gc);
            } else if (g.contains("24h") || g.contains("24 h") || g.contains("music") || g.contains("show")
                    || n.startsWith("24h") || n.contains("multishow") || n.contains("bis")
                    || n.contains("mtv") || n.contains("music box")) {
                map.get("24h & Musica").add(gc);
            } else if (comb.contains("varied") || comb.contains("humor") || comb.contains("gnt")
                    || comb.contains("viva") || comb.contains("comedy") || comb.contains("food")
                    || comb.contains("e!") || comb.contains("arte 1")) {
                map.get("Variedades").add(gc);
            }
        }
        return map;
    }

    private void rebuildHeroAndRails() {
        buildHeroSlidesData();
        if (heroIndex >= heroSlides.size()) heroIndex = 0;
        bindHeroSlide(heroIndex);
        startHeroTicker();
        renderAllRails();
    }

    private void buildHeroSlidesData() {
        heroSlides.clear();

        // Slide 1: Banner exclusivo BBB 27 (sempre em destaque no topo da Central Ao Vivo)
        boolean bbbUnlocked = !realBbbChannels.isEmpty();
        heroSlides.add(new HeroSlide(
                true,
                bbbUnlocked ? "AO VIVO AGORA · EXCLUSIVO" : "EM BREVE · EXCLUSIVO 2027",
                "BBB 27 · Cameras 24h",
                bbbUnlocked
                        ? "Reality Show  •  2027  •  " + realBbbChannels.size() + " cameras no ar"
                        : "Reality Show  •  2027  •  6 Cameras ao Vivo 24h",
                bbbUnlocked ? "● NO AR AGORA" : "EM BREVE · 2027",
                bbbUnlocked ? realBbbChannels.get(0) : null,
                C_BBB_ACCENT
        ));

        // Slides 2..5: Destaques reais de diferentes categorias (TV Aberta, Filmes, Esportes, Noticias)
        String[] pickOrder = new String[] { "TV Aberta", "Filmes & Series", "Esportes", "Noticias" };
        int[] accents = new int[] {
                Color.parseColor("#1A355E"),
                Color.parseColor("#472B12"),
                Color.parseColor("#123F2A"),
                Color.parseColor("#4A161C")
        };
        for (int i = 0; i < pickOrder.length; i++) {
            List<ChannelGrouper.GroupedChannel> list = buckets.get(pickOrder[i]);
            if (list == null || list.isEmpty()) continue;
            ChannelGrouper.GroupedChannel best = pickBestHeroChannel(list);
            if (best == null) continue;
            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(best.displayName);
            String meta = (epg != null && !epg.title.isEmpty())
                    ? (pickOrder[i].replace("Series", "Séries").replace("Noticias", "Notícias") + "  •  Agora: " + epg.title)
                    : (pickOrder[i].replace("Series", "Séries").replace("Noticias", "Notícias") + "  •  Transmissão ao vivo  •  " + best.summary);
            heroSlides.add(new HeroSlide(
                    false,
                    "NO AR AGORA",
                    best.displayName,
                    meta,
                    "● AO VIVO",
                    best,
                    accents[i]
            ));
        }
    }

    private ChannelGrouper.GroupedChannel pickBestHeroChannel(List<ChannelGrouper.GroupedChannel> list) {
        // Prioriza canais com EPG ativo e logo valida
        for (ChannelGrouper.GroupedChannel gc : list) {
            if (gc.primary != null && !TextUtils.isEmpty(gc.primary.logo) && EpgHelper.getNowInfo(gc.displayName) != null) {
                return gc;
            }
        }
        for (ChannelGrouper.GroupedChannel gc : list) {
            if (gc.primary != null && !TextUtils.isEmpty(gc.primary.logo)) return gc;
        }
        return list.get(0);
    }

    private void bindHeroSlide(int idx) {
        if (heroSlides.isEmpty()) return;
        HeroSlide s = heroSlides.get(Math.max(0, Math.min(idx, heroSlides.size() - 1)));

        tvHeroTitle.setText(s.title);
        tvHeroMeta.setText(s.meta);

        if (s.isBbb27) {
            heroBbbCanvas.setVisibility(View.VISIBLE);
            heroLiveArtBox.setVisibility(View.GONE);
            tvHeroPill.setText(s.badge);
            tvHeroPill.setTextColor(s.channel != null ? Color.parseColor("#FF7A7A") : C_GOLD);
            tvHeroPill.setBackground(roundBg(
                    Color.parseColor("#B0111218"), 99,
                    s.channel != null ? C_LIVE_STROKE : C_GOLD_STROKE, 1));

            if (s.channel != null) {
                ivHeroPrimaryIcon.setImageResource(R.drawable.ic_play_dark);
                tvHeroPrimaryLabel.setText("Assistir agora");
                ivHeroSecondaryIcon.setImageResource(R.drawable.ic_live_broadcast);
                tvHeroSecondaryLabel.setText("Ver todas as câmeras");
            } else {
                ivHeroPrimaryIcon.setImageResource(R.drawable.ic_lock_minimal);
                tvHeroPrimaryLabel.setText("Em breve — Ver câmeras");
                boolean reminded = isBbbReminded();
                ivHeroSecondaryIcon.setImageResource(reminded ? R.drawable.ic_check : R.drawable.ic_plus);
                ivHeroSecondaryIcon.setColorFilter(reminded ? C_GOLD : C_TEXT, PorterDuff.Mode.SRC_IN);
                tvHeroSecondaryLabel.setText(reminded ? "Lembrete ativado" : "Avisar na estreia");
            }
        } else {
            heroBbbCanvas.setVisibility(View.GONE);
            heroLiveArtBox.setVisibility(View.VISIBLE);
            heroLiveArtBox.setBackground(ditheredGrad(GradientDrawable.Orientation.TL_BR, new int[] {
                    s.accentColor,
                    Color.parseColor("#11131B"),
                    Color.parseColor("#07090E")
            }));
            tvHeroPill.setText(s.badge);
            tvHeroPill.setTextColor(Color.parseColor("#FF7A7A"));
            tvHeroPill.setBackground(roundBg(C_LIVE_BG, 99, C_LIVE_STROKE, 1));

            String logo = (s.channel != null && s.channel.primary != null) ? s.channel.primary.logo : "";
            if (!TextUtils.isEmpty(logo)) {
                ivHeroChannelLogo.setVisibility(View.VISIBLE);
                tvHeroChannelMono.setVisibility(View.GONE);
                ImageLoader.get(this).load(logo, ivHeroChannelLogo);
            } else {
                ivHeroChannelLogo.setVisibility(View.GONE);
                tvHeroChannelMono.setVisibility(View.VISIBLE);
                tvHeroChannelMono.setText(initials(s.title));
            }

            ivHeroPrimaryIcon.setImageResource(R.drawable.ic_play_dark);
            tvHeroPrimaryLabel.setText("Assistir agora");
            ivHeroSecondaryIcon.setImageResource(R.drawable.ic_plus);
            ivHeroSecondaryIcon.setColorFilter(C_TEXT, PorterDuff.Mode.SRC_IN);
            tvHeroSecondaryLabel.setText("Favoritar canal");
        }

        // Atualiza dots de paginacao
        heroDots.removeAllViews();
        for (int i = 0; i < heroSlides.size(); i++) {
            View dot = new View(this);
            boolean active = (i == idx);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(4));
            bg.setColor(active ? C_GOLD : Color.parseColor("#55FFFFFF"));
            dot.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(active ? 24 : 7), dp(5));
            lp.setMargins(dp(3), 0, dp(3), 0);
            heroDots.addView(dot, lp);
        }
    }

    private void onHeroPrimaryClick() {
        if (heroSlides.isEmpty()) return;
        HeroSlide s = heroSlides.get(heroIndex);
        if (s.isBbb27) {
            if (s.channel != null) {
                playGroupedChannel(s.channel);
            } else {
                showBbb27ComingSoonSheet(null);
            }
        } else if (s.channel != null) {
            playGroupedChannel(s.channel);
        }
    }

    private void onHeroSecondaryClick() {
        if (heroSlides.isEmpty()) return;
        HeroSlide s = heroSlides.get(heroIndex);
        if (s.isBbb27) {
            if (s.channel != null) {
                showCategorySheet("BBB 27 · Câmeras 24h", realBbbChannels);
            } else {
                boolean next = !isBbbReminded();
                setBbbReminded(next);
                bindHeroSlide(heroIndex);
                Toast.makeText(this,
                        next ? "Aviso ativado! As câmeras do BBB 27 aparecerão aqui na estreia."
                                : "Lembrete do BBB 27 desativado.",
                        Toast.LENGTH_SHORT).show();
            }
        } else if (s.channel != null && s.channel.primary != null) {
            final CatalogDb.Item target = s.channel.primary;
            AppExecutors.io(() -> {
                boolean added = CatalogDb.get(this).toggleFavorite(target);
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    ivHeroSecondaryIcon.setImageResource(added ? R.drawable.ic_check : R.drawable.ic_plus);
                    ivHeroSecondaryIcon.setColorFilter(added ? C_GOLD : C_TEXT, PorterDuff.Mode.SRC_IN);
                    tvHeroSecondaryLabel.setText(added ? "Nos favoritos" : "Favoritar canal");
                });
            });
        }
    }

    private boolean isBbbReminded() {
        SharedPreferences p = ApiClient.prefs(this);
        return p != null && p.getBoolean(PREF_BBB27_REMIND, false);
    }

    private void setBbbReminded(boolean on) {
        SharedPreferences p = ApiClient.prefs(this);
        if (p != null) p.edit().putBoolean(PREF_BBB27_REMIND, on).apply();
    }

    // =========================================================================
    // FILEIRAS ORGANIZADAS COM RITMOS VISUAIS DISTINTOS
    // =========================================================================
    private void renderAllRails() {
        contentCol.removeAllViews();

        // 1. Fileira Editorial BBB 27 · Cameras 24h (Cards largos 16:9 trancados "Em breve")
        contentCol.addView(buildBbb27Rail());

        // 2. Pilulas de Exploracao Rapida por Categoria
        contentCol.addView(buildCategoryPillsRail());

        // 3. Continuar na TV (Recentes + Favoritos, se houver)
        View recentRail = buildRecentAndFavRail();
        if (recentRail != null) contentCol.addView(recentRail);

        // 4. TV Aberta · Agora no Ar (Cards largos com Logo + EPG + Barra de progresso dourada)
        List<ChannelGrouper.GroupedChannel> aberta = buckets.get("TV Aberta");
        if (aberta != null && !aberta.isEmpty()) {
            contentCol.addView(buildEpgProgressRail("TV Aberta · Agora no Ar", aberta));
        }

        // 5. Esportes ao Vivo (Cards broadcast + link direto para Central de Esportes)
        List<ChannelGrouper.GroupedChannel> esportes = buckets.get("Esportes");
        if (esportes != null && !esportes.isEmpty()) {
            contentCol.addView(buildSportsRail(esportes));
        }

        // 6. Cinema & Series na TV (Cards VERTICAIS editoriais — quebra monotonia horizontal)
        List<ChannelGrouper.GroupedChannel> cinema = buckets.get("Filmes & Series");
        if (cinema != null && !cinema.isEmpty()) {
            contentCol.addView(buildVerticalCinemaRail("Cinema & Séries na TV", cinema));
        }

        // 7. Noticias 24h (Cards estilo bancada/ticker com ponto vermelho e botao play dourado)
        List<ChannelGrouper.GroupedChannel> news = buckets.get("Noticias");
        if (news != null && !news.isEmpty()) {
            contentCol.addView(buildNewsDeskRail("Notícias 24h", news));
        }

        // 8. Documentarios & Conhecimento (Cards compactos elegantes)
        List<ChannelGrouper.GroupedChannel> docs = buckets.get("Documentarios");
        if (docs != null && !docs.isEmpty()) {
            contentCol.addView(buildCompactNetworkRail("Documentários & Conhecimento", docs, "#15363E"));
        }

        // 9. Infantil & Familia
        List<ChannelGrouper.GroupedChannel> kids = buckets.get("Infantil");
        if (kids != null && !kids.isEmpty()) {
            contentCol.addView(buildCompactNetworkRail("Infantil & Família", kids, "#142D4C"));
        }

        // 10. Variedades & 24h
        List<ChannelGrouper.GroupedChannel> varList = new ArrayList<>();
        List<ChannelGrouper.GroupedChannel> v1 = buckets.get("Variedades");
        List<ChannelGrouper.GroupedChannel> v2 = buckets.get("24h & Musica");
        if (v1 != null) varList.addAll(v1);
        if (v2 != null) varList.addAll(v2);
        if (!varList.isEmpty()) {
            contentCol.addView(buildCompactNetworkRail("Variedades, Música & 24h", varList, "#321C3D"));
        }

        // 11. Grade Completa de Todas as Categorias do Catalogo (2 colunas OLED organizadas)
        if (!rawCategories.isEmpty()) {
            contentCol.addView(buildAllCategoriesGrid());
        }
    }

    private LinearLayout makeRailHeader(String title, String badgeText, String actionText, View.OnClickListener actionClick) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(20), dp(16), dp(10));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(C_TEXT);
        tv.setTextSize(16.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        head.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (!TextUtils.isEmpty(badgeText)) {
            TextView bd = new TextView(this);
            bd.setText(badgeText);
            bd.setTextColor(C_GOLD);
            bd.setTextSize(9.5f);
            bd.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            bd.setPadding(dp(7), dp(2), dp(7), dp(2));
            bd.setBackground(roundBg(C_GOLD_SOFT, 99, C_GOLD_STROKE, 1));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = dp(8);
            head.addView(bd, blp);
        }

        View sp = new View(this);
        head.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

        if (!TextUtils.isEmpty(actionText) && actionClick != null) {
            TextView act = new TextView(this);
            act.setText(actionText);
            act.setTextColor(C_GOLD);
            act.setTextSize(12.5f);
            act.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            act.setPadding(dp(6), dp(4), 0, dp(4));
            act.setOnClickListener(actionClick);
            head.addView(act);
        }
        return head;
    }

    private HorizontalScrollView makeHScrollRow(LinearLayout rowOut) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rowOut.setOrientation(LinearLayout.HORIZONTAL);
        rowOut.setPadding(dp(16), 0, dp(16), 0);
        hsv.addView(rowOut, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return hsv;
    }

    // RAIL 1: BBB 27 · Cameras 24h (Locked Editorial Showcase)
    private View buildBbb27Rail() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);

        boolean unlocked = !realBbbChannels.isEmpty();
        sec.addView(makeRailHeader(
                "BBB 27 · Câmeras 24h",
                unlocked ? "NO AR" : "EM BREVE",
                unlocked ? "Ver todas ›" : "Sobre ›",
                v -> {
                    if (unlocked) showCategorySheet("BBB 27 · Câmeras 24h", realBbbChannels);
                    else showBbb27ComingSoonSheet(null);
                }
        ));

        LinearLayout row = new LinearLayout(this);
        if (unlocked) {
            for (ChannelGrouper.GroupedChannel gc : realBbbChannels) {
                row.addView(buildEpgChannelCard(gc, dp(224)));
            }
        } else {
            for (int i = 0; i < BBB27_CAMS.length; i++) {
                final BbbCamSpec cam = BBB27_CAMS[i];
                FrameLayout card = new FrameLayout(this);
                GradientDrawable bg = ditheredGrad(GradientDrawable.Orientation.TL_BR, new int[] {
                        cam.accentA, cam.accentB, Color.parseColor("#0D0E13")
                });
                bg.setCornerRadius(dp(15));
                bg.setStroke(dp(1), Color.parseColor("#30E5B853"));
                card.setBackground(bg);
                card.setClipToOutline(true);

                // Tag CAM 01 no canto superior esquerdo
                TextView tvCam = new TextView(this);
                tvCam.setText(cam.code);
                tvCam.setTextColor(Color.parseColor("#E5E7EB"));
                tvCam.setTextSize(10f);
                tvCam.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                tvCam.setPadding(dp(8), dp(3), dp(8), dp(3));
                tvCam.setBackground(roundBg(Color.parseColor("#66000000"), 99, C_STROKE, 1));
                FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
                clp.setMargins(dp(12), dp(11), 0, 0);
                card.addView(tvCam, clp);

                // Pilula de cadeado "Em breve" no canto superior direito
                LinearLayout lockPill = new LinearLayout(this);
                lockPill.setOrientation(LinearLayout.HORIZONTAL);
                lockPill.setGravity(Gravity.CENTER_VERTICAL);
                lockPill.setPadding(dp(8), dp(4), dp(9), dp(4));
                lockPill.setBackground(roundBg(Color.parseColor("#990A0B10"), 99, C_GOLD_STROKE, 1));
                ImageView icLock = new ImageView(this);
                icLock.setImageResource(R.drawable.ic_lock_minimal);
                icLock.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
                lockPill.addView(icLock, new LinearLayout.LayoutParams(dp(11), dp(11)));
                TextView tvLock = new TextView(this);
                tvLock.setText("Em breve");
                tvLock.setTextColor(C_GOLD);
                tvLock.setTextSize(10f);
                tvLock.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                tvLock.setPadding(dp(5), 0, 0, 0);
                lockPill.addView(tvLock);
                FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
                llp.setMargins(0, dp(11), dp(12), 0);
                card.addView(lockPill, llp);

                // Titulo e subtitulo na base
                LinearLayout bot = new LinearLayout(this);
                bot.setOrientation(LinearLayout.VERTICAL);
                bot.setPadding(dp(12), dp(8), dp(12), dp(12));
                TextView tvNm = new TextView(this);
                tvNm.setText(cam.title.replace("Camera", "Câmera").replace("Lider", "Líder").replace("Area", "Área").replace("Confessionario", "Confessionário"));
                tvNm.setTextColor(C_TEXT);
                tvNm.setTextSize(13.5f);
                tvNm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                tvNm.setMaxLines(1);
                tvNm.setEllipsize(TextUtils.TruncateAt.END);
                bot.addView(tvNm);

                TextView tvSub = new TextView(this);
                tvSub.setText(cam.subtitle.replace("estrategias", "estratégias").replace("convivio", "convívio").replace("multiplos", "múltiplos"));
                tvSub.setTextColor(C_MUTED);
                tvSub.setTextSize(11f);
                tvSub.setMaxLines(1);
                tvSub.setEllipsize(TextUtils.TruncateAt.END);
                bot.addView(tvSub);

                card.addView(bot, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

                attachPressScale(card, 0.96f);
                card.setOnClickListener(v -> showBbb27ComingSoonSheet(cam));

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(232), dp(128));
                if (i > 0) lp.leftMargin = dp(10);
                row.addView(card, lp);
            }
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // RAIL 2: Pilulas de Categorias (Acesso rapido em 1 toque)
    private View buildCategoryPillsRail() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setPadding(0, dp(14), 0, 0);

        LinearLayout row = new LinearLayout(this);
        boolean first = true;
        for (Map.Entry<String, List<ChannelGrouper.GroupedChannel>> e : buckets.entrySet()) {
            final String rawKey = e.getKey();
            final List<ChannelGrouper.GroupedChannel> list = e.getValue();
            if (list == null || list.isEmpty()) continue;

            final String label = prettyBucketName(rawKey);
            TextView pill = new TextView(this);
            pill.setText(label + " · " + list.size());
            pill.setTextColor(C_TEXT);
            pill.setTextSize(12.2f);
            pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            pill.setPadding(dp(14), dp(8), dp(14), dp(8));
            pill.setBackground(rippleCard(C_ELEV, 99, C_STROKE, 1));
            attachPressScale(pill, 0.95f);
            pill.setOnClickListener(v -> showCategorySheet(label, list));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!first) lp.leftMargin = dp(8);
            first = false;
            row.addView(pill, lp);
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // RAIL 3: Continuar na TV (Recentes + Favoritos)
    private View buildRecentAndFavRail() {
        List<CatalogDb.Item> merged = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (CatalogDb.Item it : recentItems) {
            if (it == null || TextUtils.isEmpty(it.url)) continue;
            if (!seen.contains(it.url)) { seen.add(it.url); merged.add(it); }
        }
        for (CatalogDb.Item it : favItems) {
            if (it == null || TextUtils.isEmpty(it.url)) continue;
            if (!seen.contains(it.url)) { seen.add(it.url); merged.add(it); }
        }
        if (merged.isEmpty()) return null;

        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader("Continuar na TV", null, null, null));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(12, merged.size());
        for (int i = 0; i < limit; i++) {
            final CatalogDb.Item it = merged.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(10), dp(10), dp(12), dp(10));
            card.setBackground(rippleCard(C_CARD, 14, C_STROKE, 1));

            card.addView(makeLogoBox(it.logo, it.name, 42));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(10), 0, 0, 0);
            TextView tvNm = new TextView(this);
            tvNm.setText(ChannelGrouper.normalizeBase(it.name));
            tvNm.setTextColor(C_TEXT);
            tvNm.setTextSize(13f);
            tvNm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvNm.setMaxLines(1);
            tvNm.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(tvNm);

            TextView tvSub = new TextView(this);
            String epg = EpgHelper.getNow(it.name);
            tvSub.setText(!epg.isEmpty() ? epg.replace("Agora: ", "") : (TextUtils.isEmpty(it.grp) ? "Ao vivo" : it.grp));
            tvSub.setTextColor(C_MUTED);
            tvSub.setTextSize(11f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(tvSub);

            card.addView(col, new LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT));
            attachPressScale(card, 0.96f);
            card.setOnClickListener(v -> playRawItem(it));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(10);
            row.addView(card, lp);
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // RAIL 4: TV Aberta · Agora no Ar (Cards largos com EPG e barra de progresso dourada)
    private View buildEpgProgressRail(String title, List<ChannelGrouper.GroupedChannel> list) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader(title, null, "Ver todos (" + list.size() + ") ›",
                v -> showCategorySheet(title, list)));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(14, list.size());
        for (int i = 0; i < limit; i++) {
            View card = buildEpgChannelCard(list.get(i), dp(228));
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
            if (i > 0) lp.leftMargin = dp(10);
            row.addView(card);
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    private View buildEpgChannelCard(ChannelGrouper.GroupedChannel gc, int widthPx) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setBackground(rippleCard(C_CARD, 16, C_STROKE, 1));
        card.setLayoutParams(new LinearLayout.LayoutParams(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        String logo = gc.primary != null ? gc.primary.logo : "";
        top.addView(makeLogoBox(logo, gc.displayName, 44));

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setPadding(dp(10), 0, 0, 0);

        LinearLayout nmRow = new LinearLayout(this);
        nmRow.setOrientation(LinearLayout.HORIZONTAL);
        nmRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvNm = new TextView(this);
        tvNm.setText(gc.displayName);
        tvNm.setTextColor(C_TEXT);
        tvNm.setTextSize(13.5f);
        tvNm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvNm.setMaxLines(1);
        tvNm.setEllipsize(TextUtils.TruncateAt.END);
        nmRow.addView(tvNm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvLive = new TextView(this);
        tvLive.setText("●");
        tvLive.setTextColor(C_LIVE);
        tvLive.setTextSize(10f);
        tvLive.setPadding(dp(4), 0, 0, 0);
        nmRow.addView(tvLive);
        meta.addView(nmRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
        TextView tvProg = new TextView(this);
        tvProg.setText(epg != null ? epg.title : "Transmissão ao vivo");
        tvProg.setTextColor(epg != null ? Color.parseColor("#DDE3EE") : C_MUTED);
        tvProg.setTextSize(11.5f);
        tvProg.setMaxLines(1);
        tvProg.setEllipsize(TextUtils.TruncateAt.END);
        tvProg.setPadding(0, dp(2), 0, 0);
        meta.addView(tvProg);

        top.addView(meta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Barra de progresso EPG dourada
        FrameLayout barBg = new FrameLayout(this);
        barBg.setBackground(roundBg(Color.parseColor("#22FFFFFF"), 99, 0, 0));
        View barFill = new View(this);
        barFill.setBackground(roundBg(C_GOLD, 99, 0, 0));
        int pct = (epg != null && epg.progressPct > 0) ? epg.progressPct : 42;
        int fillW = Math.max(dp(12), Math.round((widthPx - dp(24)) * (pct / 100f)));
        barBg.addView(barFill, new FrameLayout.LayoutParams(fillW, dp(3)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
        blp.topMargin = dp(10);
        card.addView(barBg, blp);

        TextView tvFoot = new TextView(this);
        String foot = (epg != null && !epg.nextTitle.isEmpty())
                ? ("A seguir: " + epg.nextTitle)
                : (!TextUtils.isEmpty(gc.summary) ? gc.summary : "HD · Ao vivo");
        tvFoot.setText(foot);
        tvFoot.setTextColor(C_DIM);
        tvFoot.setTextSize(10.5f);
        tvFoot.setMaxLines(1);
        tvFoot.setEllipsize(TextUtils.TruncateAt.END);
        tvFoot.setPadding(0, dp(6), 0, 0);
        card.addView(tvFoot);

        attachPressScale(card, 0.96f);
        card.setOnClickListener(v -> playGroupedChannel(gc));
        return card;
    }

    // RAIL 5: Esportes ao Vivo (+ Link direto para a Central de Esportes)
    private View buildSportsRail(List<ChannelGrouper.GroupedChannel> list) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader("Esportes ao Vivo", null, "Central de Esportes ›", v -> {
            Intent i = new Intent(this, SportsHubActivity.class);
            i.putExtra("initial_tab", 0);
            startActivity(i);
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        }));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(14, list.size());
        for (int i = 0; i < limit; i++) {
            final ChannelGrouper.GroupedChannel gc = list.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12), dp(12), dp(12), dp(11));
            GradientDrawable bg = ditheredGrad(GradientDrawable.Orientation.TL_BR, new int[] {
                    Color.parseColor("#13251D"), C_CARD
            });
            bg.setCornerRadius(dp(15));
            bg.setStroke(dp(1), Color.parseColor("#2A10B981"));
            card.setBackground(bg);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(makeLogoBox(gc.primary != null ? gc.primary.logo : "", gc.displayName, 40));

            View sp = new View(this);
            top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

            String q = (gc.qualLabels != null && gc.qualLabels.length > 0) ? gc.qualLabels[0] : "HD";
            TextView tvQ = new TextView(this);
            tvQ.setText(q);
            tvQ.setTextColor(Color.parseColor("#34D399"));
            tvQ.setTextSize(9.5f);
            tvQ.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvQ.setPadding(dp(7), dp(3), dp(7), dp(3));
            tvQ.setBackground(roundBg(Color.parseColor("#2010B981"), 99, Color.parseColor("#4410B981"), 1));
            top.addView(tvQ);
            card.addView(top, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView tvNm = new TextView(this);
            tvNm.setText(gc.displayName);
            tvNm.setTextColor(C_TEXT);
            tvNm.setTextSize(13.2f);
            tvNm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvNm.setMaxLines(1);
            tvNm.setEllipsize(TextUtils.TruncateAt.END);
            tvNm.setPadding(0, dp(10), 0, 0);
            card.addView(tvNm);

            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
            TextView tvSub = new TextView(this);
            tvSub.setText(epg != null ? epg.title : "Esportes · Ao vivo");
            tvSub.setTextColor(C_MUTED);
            tvSub.setTextSize(11f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            tvSub.setPadding(0, dp(2), 0, 0);
            card.addView(tvSub);

            attachPressScale(card, 0.96f);
            card.setOnClickListener(v -> playGroupedChannel(gc));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(178), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(10);
            row.addView(card, lp);
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // RAIL 6: Cinema & Series na TV (Cards VERTICAIS editoriais — ritmo visual diferente)
    private View buildVerticalCinemaRail(String title, List<ChannelGrouper.GroupedChannel> list) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader(title, null, "Ver todos (" + list.size() + ") ›",
                v -> showCategorySheet(title, list)));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(14, list.size());
        for (int i = 0; i < limit; i++) {
            final ChannelGrouper.GroupedChannel gc = list.get(i);
            FrameLayout card = new FrameLayout(this);
            GradientDrawable bg = ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                    Color.parseColor("#1D1924"), Color.parseColor("#111217"), Color.parseColor("#0B0C10")
            });
            bg.setCornerRadius(dp(16));
            bg.setStroke(dp(1), C_STROKE);
            card.setBackground(bg);

            // Qualidade no canto superior direito
            String q = (gc.qualLabels != null && gc.qualLabels.length > 0) ? gc.qualLabels[0] : "HD";
            TextView tvQ = new TextView(this);
            tvQ.setText(q);
            tvQ.setTextColor(C_GOLD);
            tvQ.setTextSize(9.5f);
            tvQ.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvQ.setPadding(dp(7), dp(2), dp(7), dp(2));
            tvQ.setBackground(roundBg(C_GOLD_SOFT, 99, C_GOLD_STROKE, 1));
            FrameLayout.LayoutParams qlp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            qlp.setMargins(0, dp(10), dp(10), 0);
            card.addView(tvQ, qlp);

            // Logo centralizado em destaque
            View logoBox = makeLogoBox(gc.primary != null ? gc.primary.logo : "", gc.displayName, 64);
            FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER_HORIZONTAL | Gravity.TOP);
            llp.topMargin = dp(40);
            card.addView(logoBox, llp);

            // Base com nome e programa atual
            LinearLayout bot = new LinearLayout(this);
            bot.setOrientation(LinearLayout.VERTICAL);
            bot.setGravity(Gravity.CENTER_HORIZONTAL);
            bot.setPadding(dp(10), dp(6), dp(10), dp(12));

            TextView tvNm = new TextView(this);
            tvNm.setText(gc.displayName);
            tvNm.setTextColor(C_TEXT);
            tvNm.setTextSize(13f);
            tvNm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvNm.setGravity(Gravity.CENTER);
            tvNm.setMaxLines(1);
            tvNm.setEllipsize(TextUtils.TruncateAt.END);
            bot.addView(tvNm);

            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
            TextView tvSub = new TextView(this);
            tvSub.setText(epg != null ? epg.title : "Filmes & Séries");
            tvSub.setTextColor(C_MUTED);
            tvSub.setTextSize(10.5f);
            tvSub.setGravity(Gravity.CENTER);
            tvSub.setMaxLines(2);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            tvSub.setPadding(0, dp(3), 0, 0);
            bot.addView(tvSub);

            card.addView(bot, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            attachPressScale(card, 0.96f);
            card.setOnClickListener(v -> playGroupedChannel(gc));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(146), dp(184));
            if (i > 0) lp.leftMargin = dp(10);
            row.addView(card, lp);
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // RAIL 7: Noticias 24h (Cards horizontais estilo bancada com botao play dourado)
    private View buildNewsDeskRail(String title, List<ChannelGrouper.GroupedChannel> list) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader(title, "24H", "Ver todos (" + list.size() + ") ›",
                v -> showCategorySheet(title, list)));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(12, list.size());
        for (int i = 0; i < limit; i++) {
            final ChannelGrouper.GroupedChannel gc = list.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(12), dp(12), dp(12), dp(12));
            card.setBackground(rippleCard(C_CARD, 14, Color.parseColor("#28EF4444"), 1));

            card.addView(makeLogoBox(gc.primary != null ? gc.primary.logo : "", gc.displayName, 44));

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(11), 0, dp(10), 0);

            TextView tvTag = new TextView(this);
            tvTag.setText("● AO VIVO · NOTÍCIAS");
            tvTag.setTextColor(Color.parseColor("#FF7A7A"));
            tvTag.setTextSize(9.5f);
            tvTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            info.addView(tvTag);

            TextView tvNm = new TextView(this);
            tvNm.setText(gc.displayName);
            tvNm.setTextColor(C_TEXT);
            tvNm.setTextSize(13.8f);
            tvNm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvNm.setMaxLines(1);
            tvNm.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(tvNm);

            EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
            TextView tvSub = new TextView(this);
            tvSub.setText(epg != null ? epg.title : "Jornalismo 24 horas");
            tvSub.setTextColor(C_MUTED);
            tvSub.setTextSize(11f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(tvSub);

            card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            FrameLayout playDot = new FrameLayout(this);
            playDot.setBackground(roundBg(C_GOLD, 99, 0, 0));
            ImageView icP = new ImageView(this);
            icP.setImageResource(R.drawable.ic_play_dark);
            playDot.addView(icP, new FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER));
            card.addView(playDot, new LinearLayout.LayoutParams(dp(32), dp(32)));

            attachPressScale(card, 0.96f);
            card.setOnClickListener(v -> playGroupedChannel(gc));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(276), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(10);
            row.addView(card, lp);
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // RAIL 8-10: Documentarios, Infantil, Variedades (Cards compactos com acento sutil)
    private View buildCompactNetworkRail(String title, List<ChannelGrouper.GroupedChannel> list, String accentHex) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader(title, null, "Ver todos (" + list.size() + ") ›",
                v -> showCategorySheet(title, list)));

        LinearLayout row = new LinearLayout(this);
        int limit = Math.min(14, list.size());
        int accent = Color.parseColor(accentHex);
        for (int i = 0; i < limit; i++) {
            final ChannelGrouper.GroupedChannel gc = list.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(dp(10), dp(12), dp(10), dp(11));
            GradientDrawable bg = ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                    accent, C_CARD
            });
            bg.setCornerRadius(dp(14));
            bg.setStroke(dp(1), C_STROKE);
            card.setBackground(bg);

            card.addView(makeLogoBox(gc.primary != null ? gc.primary.logo : "", gc.displayName, 46));

            TextView tvNm = new TextView(this);
            tvNm.setText(gc.displayName);
            tvNm.setTextColor(C_TEXT);
            tvNm.setTextSize(12.5f);
            tvNm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvNm.setGravity(Gravity.CENTER);
            tvNm.setMaxLines(1);
            tvNm.setEllipsize(TextUtils.TruncateAt.END);
            tvNm.setPadding(0, dp(8), 0, 0);
            card.addView(tvNm);

            TextView tvSub = new TextView(this);
            String epg = EpgHelper.getNow(gc.displayName);
            tvSub.setText(!epg.isEmpty() ? epg.replace("Agora: ", "") : (!TextUtils.isEmpty(gc.summary) ? gc.summary : "Ao vivo"));
            tvSub.setTextColor(C_MUTED);
            tvSub.setTextSize(10.5f);
            tvSub.setGravity(Gravity.CENTER);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(tvSub);

            attachPressScale(card, 0.96f);
            card.setOnClickListener(v -> playGroupedChannel(gc));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(148), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(10);
            row.addView(card, lp);
        }
        sec.addView(makeHScrollRow(row));
        return sec;
    }

    // RAIL 11: Grade 2 colunas de Todas as Categorias do Catalogo
    private View buildAllCategoriesGrid() {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeRailHeader("Todas as Categorias", String.valueOf(rawCategories.size()), null, null));

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(16), 0, dp(16), 0);

        for (int i = 0; i < rawCategories.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);

            row.addView(makeCategoryGridTile(rawCategories.get(i)),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            View gap = new View(this);
            row.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));

            if (i + 1 < rawCategories.size()) {
                row.addView(makeCategoryGridTile(rawCategories.get(i + 1)),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                View empty = new View(this);
                row.addView(empty, new LinearLayout.LayoutParams(0, 1, 1f));
            }

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = dp(10);
            grid.addView(row, rlp);
        }

        sec.addView(grid);
        return sec;
    }

    private View makeCategoryGridTile(CatalogDb.CategoryCount cc) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(13), dp(13), dp(13), dp(13));
        tile.setBackground(rippleCard(C_CARD, 14, C_STROKE, 1));

        TextView tvNm = new TextView(this);
        tvNm.setText(cc.name);
        tvNm.setTextColor(C_TEXT);
        tvNm.setTextSize(13f);
        tvNm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvNm.setMaxLines(1);
        tvNm.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(tvNm);

        TextView tvCnt = new TextView(this);
        tvCnt.setText(cc.count + (cc.count == 1 ? " canal" : " canais"));
        tvCnt.setTextColor(C_MUTED);
        tvCnt.setTextSize(11f);
        tvCnt.setPadding(0, dp(3), 0, 0);
        tile.addView(tvCnt);

        attachPressScale(tile, 0.96f);
        tile.setOnClickListener(v -> openRawCategorySheet(cc.name));
        return tile;
    }

    // =========================================================================
    // BUSCA INSTANTANEA
    // =========================================================================
    private void toggleSearchBar() {
        boolean show = searchBarWrap.getVisibility() != View.VISIBLE;
        searchBarWrap.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            etSearch.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT);
        } else {
            etSearch.setText("");
            searchResultsWrap.setVisibility(View.GONE);
            contentCol.setVisibility(View.VISIBLE);
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
        }
    }

    private void renderSearchQuery(String raw) {
        String q = norm(raw);
        if (q.isEmpty()) {
            searchResultsWrap.setVisibility(View.GONE);
            contentCol.setVisibility(View.VISIBLE);
            return;
        }
        contentCol.setVisibility(View.GONE);
        searchResultsWrap.setVisibility(View.VISIBLE);
        searchResultsWrap.removeAllViews();

        List<ChannelGrouper.GroupedChannel> hits = new ArrayList<>();
        for (ChannelGrouper.GroupedChannel gc : allGrouped) {
            String hay = norm(gc.displayName + " " + (gc.primary != null ? gc.primary.grp : "")
                    + " " + EpgHelper.getNow(gc.displayName));
            if (hay.contains(q)) {
                hits.add(gc);
                if (hits.size() >= 60) break;
            }
        }

        TextView header = new TextView(this);
        header.setText(hits.isEmpty()
                ? "Nenhum canal encontrado para \"" + raw.trim() + "\""
                : hits.size() + " resultados para \"" + raw.trim() + "\"");
        header.setTextColor(C_MUTED);
        header.setTextSize(12.5f);
        header.setPadding(0, 0, 0, dp(10));
        searchResultsWrap.addView(header);

        for (ChannelGrouper.GroupedChannel gc : hits) {
            searchResultsWrap.addView(makeSheetChannelRow(gc, null));
        }
    }

    // =========================================================================
    // MODAIS OLED: BBB 27 EM BREVE + EXPLORADOR DE CATEGORIA
    // =========================================================================
    private void showBbb27ComingSoonSheet(BbbCamSpec cam) {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dlg.getWindow().setGravity(Gravity.BOTTOM);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(C_ELEV);
        sbg.setCornerRadii(new float[] { dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0 });
        sbg.setStroke(dp(1), C_GOLD_STROKE);
        sheet.setBackground(sbg);
        sheet.setPadding(dp(20), dp(12), dp(20), dp(26));

        View handle = new View(this);
        handle.setBackground(roundBg(Color.parseColor("#3DFFFFFF"), 99, 0, 0));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(16);
        sheet.addView(handle, hlp);

        LinearLayout badgeRow = new LinearLayout(this);
        badgeRow.setOrientation(LinearLayout.HORIZONTAL);
        badgeRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icL = new ImageView(this);
        icL.setImageResource(R.drawable.ic_lock_minimal);
        icL.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
        badgeRow.addView(icL, new LinearLayout.LayoutParams(dp(15), dp(15)));
        TextView tvK = new TextView(this);
        tvK.setText("EM BREVE · EXCLUSIVO SURUBIM");
        tvK.setTextColor(C_GOLD);
        tvK.setTextSize(11f);
        tvK.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvK.setPadding(dp(6), 0, 0, 0);
        badgeRow.addView(tvK);
        sheet.addView(badgeRow);

        TextView tvT = new TextView(this);
        tvT.setText(cam != null
                ? ("BBB 27 · " + cam.title.replace("Camera", "Câmera").replace("Lider", "Líder").replace("Area", "Área").replace("Confessionario", "Confessionário"))
                : "BBB 27 · Câmeras 24h ao Vivo");
        tvT.setTextColor(C_TEXT);
        tvT.setTextSize(20f);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvT.setPadding(0, dp(8), 0, dp(8));
        sheet.addView(tvT);

        TextView tvDesc = new TextView(this);
        tvDesc.setText("Esta área exclusiva já está preparada para a estreia do Big Brother Brasil 27. Assim que os sinais oficiais das câmeras 24h entrarem no ar, todas as 6 câmeras serão destravadas automaticamente aqui na Central Ao Vivo.");
        tvDesc.setTextColor(C_MUTED);
        tvDesc.setTextSize(13.5f);
        tvDesc.setLineSpacing(dp(3), 1f);
        tvDesc.setPadding(0, 0, 0, dp(18));
        sheet.addView(tvDesc);

        boolean reminded = isBbbReminded();
        TextView btnRemind = new TextView(this);
        btnRemind.setText(reminded ? "✓ Lembrete de estreia ativado" : "Avisar quando liberar");
        btnRemind.setTextColor(Color.parseColor("#0D1017"));
        btnRemind.setTextSize(14f);
        btnRemind.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnRemind.setGravity(Gravity.CENTER);
        btnRemind.setBackgroundResource(R.drawable.bg_netflix_btn_primary);
        btnRemind.setOnClickListener(v -> {
            boolean next = !isBbbReminded();
            setBbbReminded(next);
            bindHeroSlide(heroIndex);
            dlg.dismiss();
            Toast.makeText(this,
                    next ? "Perfeito! O BBB 27 ficará em destaque aqui assim que estrear."
                            : "Lembrete removido.",
                    Toast.LENGTH_SHORT).show();
        });
        sheet.addView(btnRemind, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        TextView btnClose = new TextView(this);
        btnClose.setText("Fechar");
        btnClose.setTextColor(C_MUTED);
        btnClose.setTextSize(13.5f);
        btnClose.setGravity(Gravity.CENTER);
        btnClose.setPadding(0, dp(12), 0, dp(4));
        btnClose.setOnClickListener(v -> dlg.dismiss());
        sheet.addView(btnClose);

        dlg.setContentView(sheet);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
    }

    private void openRawCategorySheet(String grpName) {
        AppExecutors.io(() -> {
            List<CatalogDb.Item> raw = CatalogDb.get(this).getChannelsInGroup(grpName, 400);
            List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(raw);
            mainHandler.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    showCategorySheet(grpName, grouped);
                }
            });
        });
    }

    private void showCategorySheet(String title, List<ChannelGrouper.GroupedChannel> list) {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dlg.getWindow().setGravity(Gravity.BOTTOM);
        }

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(C_ELEV);
        sbg.setCornerRadii(new float[] { dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0 });
        sbg.setStroke(dp(1), C_STROKE);
        sheet.setBackground(sbg);
        sheet.setPadding(dp(16), dp(12), dp(16), dp(20));

        View handle = new View(this);
        handle.setBackground(roundBg(Color.parseColor("#3DFFFFFF"), 99, 0, 0));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        sheet.addView(handle, hlp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(2), 0, dp(2), dp(10));

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(C_TEXT);
        tvT.setTextSize(18f);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        head.addView(tvT, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvC = new TextView(this);
        tvC.setText(list.size() + " canais");
        tvC.setTextColor(C_GOLD);
        tvC.setTextSize(12f);
        tvC.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        head.addView(tvC);
        sheet.addView(head);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (ChannelGrouper.GroupedChannel gc : list) {
            col.addView(makeSheetChannelRow(gc, dlg));
        }
        sv.addView(col);

        int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.62f);
        sheet.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        dlg.setContentView(sheet);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
    }

    private View makeSheetChannelRow(ChannelGrouper.GroupedChannel gc, Dialog parentDialog) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(11), dp(10), dp(11), dp(10));
        row.setBackground(rippleCard(C_CARD, 14, C_STROKE, 1));

        row.addView(makeLogoBox(gc.primary != null ? gc.primary.logo : "", gc.displayName, 40));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(11), 0, dp(8), 0);

        TextView tvNm = new TextView(this);
        tvNm.setText(gc.displayName);
        tvNm.setTextColor(C_TEXT);
        tvNm.setTextSize(14f);
        tvNm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvNm.setMaxLines(1);
        tvNm.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(tvNm);

        EpgHelper.NowInfo epg = EpgHelper.getNowInfo(gc.displayName);
        TextView tvSub = new TextView(this);
        tvSub.setText(epg != null
                ? ("Agora: " + epg.title)
                : (!TextUtils.isEmpty(gc.summary) ? gc.summary : "Ao vivo"));
        tvSub.setTextColor(epg != null ? C_GOLD : C_MUTED);
        tvSub.setTextSize(11.5f);
        tvSub.setMaxLines(1);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(tvSub);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout playBtn = new FrameLayout(this);
        playBtn.setBackground(roundBg(C_GOLD, 99, 0, 0));
        ImageView ic = new ImageView(this);
        ic.setImageResource(R.drawable.ic_play_dark);
        playBtn.addView(ic, new FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER));
        row.addView(playBtn, new LinearLayout.LayoutParams(dp(32), dp(32)));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        attachPressScale(row, 0.98f);
        row.setOnClickListener(v -> {
            if (parentDialog != null) parentDialog.dismiss();
            playGroupedChannel(gc);
        });
        return row;
    }

    // =========================================================================
    // HELPERS VISUAIS E REPRODUCAO
    // =========================================================================
    private View makeLogoBox(String logoUrl, String name, int sizeDp) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(roundBg(Color.parseColor("#181B24"), 11, C_STROKE, 1));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));

        TextView mono = new TextView(this);
        mono.setText(initials(name));
        mono.setTextColor(C_GOLD);
        mono.setTextSize(sizeDp >= 56 ? 16f : 12.5f);
        mono.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mono.setGravity(Gravity.CENTER);
        box.addView(mono, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (!TextUtils.isEmpty(logoUrl)) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int pad = dp(sizeDp >= 56 ? 8 : 5);
            iv.setPadding(pad, pad, pad, pad);
            box.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ImageLoader.get(this).load(logoUrl, iv);
        }
        return box;
    }

    private static String initials(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "TV";
        String[] parts = raw.trim().split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.ROOT);
        }
        String a = parts[0].isEmpty() ? "" : parts[0].substring(0, 1);
        String b = parts[1].isEmpty() ? "" : parts[1].substring(0, 1);
        return (a + b).toUpperCase(Locale.ROOT);
    }

    private static String prettyBucketName(String key) {
        if ("Filmes & Series".equals(key)) return "Filmes & Séries";
        if ("Noticias".equals(key)) return "Notícias";
        if ("Documentarios".equals(key)) return "Documentários";
        if ("24h & Musica".equals(key)) return "24h & Música";
        return key;
    }

    private void playGroupedChannel(ChannelGrouper.GroupedChannel gc) {
        if (gc == null || gc.primary == null) return;
        if (ProfileManager.isKidsMode(this)) return;
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", gc.displayName);
        i.putExtra("url", gc.primary.url);
        i.putExtra("type", 0);
        i.putExtra("group", gc.primary.grp != null ? gc.primary.grp : "");
        i.putExtra("logo", gc.primary.logo != null ? gc.primary.logo : "");
        if (gc.qualLabels != null && gc.qualUrls != null && gc.qualLabels.length > 1) {
            i.putExtra("qual_labels", gc.qualLabels);
            i.putExtra("qual_urls", gc.qualUrls);
        }
        startActivity(i);
    }

    private void playRawItem(CatalogDb.Item it) {
        if (it == null || TextUtils.isEmpty(it.url)) return;
        if (ProfileManager.isKidsMode(this)) return;
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", ChannelGrouper.normalizeBase(it.name));
        i.putExtra("url", it.url);
        i.putExtra("type", 0);
        i.putExtra("group", it.grp != null ? it.grp : "");
        i.putExtra("logo", it.logo != null ? it.logo : "");
        startActivity(i);
    }

    // =========================================================================
    // ARTE EDITORIAL NATIVA BBB 27 (ZERO ALOCACAO EM onDraw, 60 FPS OLED)
    // =========================================================================
    private static final class Bbb27HeroCanvasView extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint glowGoldPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint glowVioletPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint irisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private float cx, cy, baseR;

        Bbb27HeroCanvasView(Context ctx) {
            super(ctx);
            ringPaint.setStyle(Paint.Style.STROKE);
            irisPaint.setStyle(Paint.Style.FILL);
            titlePaint.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
            titlePaint.setTextAlign(Paint.Align.CENTER);
            subPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            subPaint.setTextAlign(Paint.Align.CENTER);
            subPaint.setColor(Color.parseColor("#B8E5B853"));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            cx = w * 0.5f;
            cy = h * 0.34f;
            baseR = Math.min(w, h) * 0.24f;

            bgPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[] { Color.parseColor("#1D1030"), Color.parseColor("#10121B"), Color.parseColor("#07080D") },
                    new float[] { 0f, 0.52f, 1f },
                    Shader.TileMode.CLAMP));

            glowVioletPaint.setShader(new RadialGradient(
                    w * 0.22f, h * 0.18f, w * 0.72f,
                    new int[] { Color.parseColor("#669333EA"), Color.parseColor("#00000000") },
                    null, Shader.TileMode.CLAMP));

            glowGoldPaint.setShader(new RadialGradient(
                    w * 0.78f, h * 0.28f, w * 0.65f,
                    new int[] { Color.parseColor("#55E5B853"), Color.parseColor("#00000000") },
                    null, Shader.TileMode.CLAMP));

            titlePaint.setTextSize(w * 0.145f);
            titlePaint.setShader(new LinearGradient(
                    cx - w * 0.26f, cy, cx + w * 0.26f, cy,
                    new int[] { Color.parseColor("#FFF4D2"), Color.parseColor("#E5B853"), Color.parseColor("#F59E0B") },
                    null, Shader.TileMode.CLAMP));

            subPaint.setTextSize(w * 0.033f);
            subPaint.setLetterSpacing(0.22f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            canvas.drawRect(0, 0, w, h, bgPaint);
            canvas.drawRect(0, 0, w, h, glowVioletPaint);
            canvas.drawRect(0, 0, w, h, glowGoldPaint);

            // Aneis futuristicos de lente/camera 24h ao redor do emblema BBB 27
            ringPaint.setStrokeWidth(Math.max(2f, w * 0.004f));
            ringPaint.setColor(Color.parseColor("#33E5B853"));
            canvas.drawCircle(cx, cy, baseR * 1.48f, ringPaint);

            ringPaint.setStrokeWidth(Math.max(1.5f, w * 0.003f));
            ringPaint.setColor(Color.parseColor("#22FFFFFF"));
            canvas.drawCircle(cx, cy, baseR * 1.15f, ringPaint);

            irisPaint.setColor(Color.parseColor("#550B0C12"));
            canvas.drawCircle(cx, cy, baseR * 0.92f, irisPaint);

            ringPaint.setStrokeWidth(Math.max(2.5f, w * 0.005f));
            ringPaint.setColor(Color.parseColor("#66A855F7"));
            canvas.drawCircle(cx, cy, baseR * 0.92f, ringPaint);

            // Emblema tipografico BBB 27
            canvas.drawText("BBB 27", cx, cy + titlePaint.getTextSize() * 0.28f, titlePaint);
            canvas.drawText("BIG BROTHER BRASIL · 24H", cx, cy + baseR * 1.18f, subPaint);
        }
    }
}
