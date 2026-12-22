package app.surubim.player;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Tela de Detalhes de Filme (Max OLED Cinema Edition):
 * - Fundo OLED #000000, barra superior transparente (< Voltar, Transmitir, Compartilhar)
 * - Hero vertical full-bleed com logo oficial PNG do TMDB (fallback tipografico cinema)
 * - Metadados compactos (classificacao BR, duracao, ano, selo 4K/HD)
 * - Botoes empilhados largura total: Assistir agora (branco alto contraste) + Download (cinza escuro)
 * - Barra horizontal limpa de 3 acoes: Minha lista, Avaliar (sheet persistente), Trailer (YouTube)
 * - Sinopse + Generos acima das abas (sem repetir sinopse na aba Detalhes)
 * - 2 abas alinhadas a esquerda: "Voce tambem pode gostar" (fila horizontal 2:3 confortavel + menu ⋮) e "Detalhes"
 */
public class MovieDetailActivity extends AppCompatActivity implements DownloadManagerHelper.Listener {

    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");
    private static final Pattern CAT_PREFIX_RE = Pattern.compile(
            "(?i)^(?:canais|canal|filmes|filme|s[eé]ries|s[eé]rie|tv|ao\\s+vivo)\\s*(?:[|\\-–—:•·/]+\\s*)+");
    private static final Pattern QUALITY_4K_RE = Pattern.compile("(?i)\\b(4k|uhd|2160p)\\b");
    private static final Pattern QUALITY_HD_RE = Pattern.compile("(?i)\\b(fhd|1080p|hd|720p|bluray)\\b");
    private static final Pattern TAG_DUB_RE = Pattern.compile("(?i)\\b(dublado|dub|dual|nacional)\\b");
    private static final Pattern TAG_LEG_RE = Pattern.compile("(?i)\\b(legendado|leg|dual)\\b");

    private static final int C_BG_OLED      = Color.parseColor("#000000");
    private static final int C_SURFACE_DARK = Color.parseColor("#14151B");
    private static final int C_SHEET_BG     = Color.parseColor("#121318");
    private static final int C_BTN_PRIMARY  = Color.parseColor("#E6E8EC");
    private static final int C_BTN_SECOND   = Color.parseColor("#2A2B31");
    private static final int C_TEXT_PRIMARY = Color.WHITE;
    private static final int C_TEXT_BODY    = Color.parseColor("#E5E7EB");
    private static final int C_TEXT_MUTED   = Color.parseColor("#9CA3AF");
    private static final int C_DIVIDER      = Color.parseColor("#1FFFFFFF");
    private static final int C_GOLD         = Color.parseColor("#E5B853");

    private static final String PREF_RATINGS = "surubim_title_ratings";

    private String movieTitle = "Filme";
    private String movieUrl = "";
    private String movieLogo = "";
    private String movieGroup = "";

    private FrameLayout entryCurtain;
    private LinearLayout topBar;
    private ScrollView mainScroll;
    private ImageView ivHeroArt;
    private ImageView ivTitleLogo;
    private TextView tvTitleFallback;
    private LinearLayout metaRow;
    private TextView tvPlayLabel;
    private ImageView ivDlIcon;
    private TextView tvDlLabel;
    private TextView tvRestart;
    private ImageView ivFavIcon;
    private TextView tvFavLabel;
    private ImageView ivRateIcon;
    private TextView tvRateLabel;
    private TextView tvOverview;
    private TextView tvGenres;

    private TextView tabRecTxt;
    private View tabRecLine;
    private TextView tabDetTxt;
    private View tabDetLine;
    private LinearLayout paneRec;
    private LinearLayout paneDet;
    private RecyclerView rvRelated;
    private TextView tvRecEmpty;
    private RelatedPosterAdapter relatedAdapter;

    private boolean curtainHidden = false;
    private boolean heroArtLoaded = false;
    private boolean overviewExpanded = false;
    private boolean relatedLoaded = false;
    private long lastSavedProgressMs = 0L;
    private boolean lastOfflineReady = false;

    private String resolvedTrailerKey = "";
    private CatalogDb.TmdbEntry cachedBasicEntry = null;
    private TmdbClient.RichDetails cachedRichDetails = null;

    private Dialog activeDialog = null;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFormat(PixelFormat.RGBA_8888);
        configureEdgeToEdge();

        String t = getIntent().getStringExtra("title");
        if (t != null && !t.trim().isEmpty()) movieTitle = t.trim();
        movieUrl = getIntent().getStringExtra("url");
        movieLogo = getIntent().getStringExtra("logo");
        movieGroup = getIntent().getStringExtra("group");
        if (movieUrl == null || movieUrl.trim().isEmpty()) {
            finish();
            return;
        }
        if (movieLogo == null) movieLogo = "";
        if (movieGroup == null) movieGroup = "";
        if (ProfileManager.isKidsMode(this) && !KidsContentFilter.isAllowed(buildCurrentItem())) {
            Toast.makeText(this, "Conteúdo bloqueado no Perfil Kids.", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(C_BG_OLED);

        mainScroll = new ScrollView(this);
        mainScroll.setFillViewport(true);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG_OLED);
        mainScroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1. Hero vertical full-bleed (~50% da altura da tela, estilo Max)
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int heroH = Math.max(dp(370), Math.min(dp(500), Math.round(screenH * 0.50f)));

        FrameLayout hero = new FrameLayout(this);
        hero.setBackgroundColor(C_BG_OLED);

        ivHeroArt = new ImageView(this);
        ivHeroArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivHeroArt.setBackgroundColor(C_SURFACE_DARK);
        hero.addView(ivHeroArt, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Scrim superior para contraste dos icones transparentes
        View topScrim = new View(this);
        topScrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#B8000000"), Color.parseColor("#44000000"), Color.TRANSPARENT}));
        hero.addView(topScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(112), Gravity.TOP));

        // Scrim inferior suave fundindo no OLED #000000
        View botScrim = new View(this);
        botScrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        Color.TRANSPARENT,
                        Color.parseColor("#40000000"),
                        Color.parseColor("#B8000000"),
                        Color.parseColor("#F2000000"),
                        C_BG_OLED
                }));
        hero.addView(botScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(heroH * 0.58f), Gravity.BOTTOM));

        // Container do Logo oficial PNG / Fallback de titulo centralizado na base do Hero
        FrameLayout logoHolder = new FrameLayout(this);
        logoHolder.setPadding(dp(26), dp(8), dp(26), dp(14));

        ivTitleLogo = new ImageView(this);
        ivTitleLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivTitleLogo.setAdjustViewBounds(true);
        ivTitleLogo.setVisibility(View.GONE);
        FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(88), Gravity.CENTER);
        logoHolder.addView(ivTitleLogo, logoLp);

        tvTitleFallback = new TextView(this);
        tvTitleFallback.setText(cleanDisplayTitle(movieTitle));
        tvTitleFallback.setTextColor(C_TEXT_PRIMARY);
        tvTitleFallback.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        tvTitleFallback.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitleFallback.setGravity(Gravity.CENTER);
        tvTitleFallback.setMaxLines(3);
        tvTitleFallback.setEllipsize(TextUtils.TruncateAt.END);
        tvTitleFallback.setShadowLayer(12f, 0f, 3f, Color.parseColor("#CC000000"));
        logoHolder.addView(tvTitleFallback, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        hero.addView(logoHolder, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        root.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heroH));

        // 2. Corpo principal
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(2), 0, dp(32));

        // Linha de metadados (classificacao BR, duracao, ano, selo 4K/HD)
        metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        metaRow.setPadding(dp(16), dp(4), dp(16), dp(14));
        body.addView(metaRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Botao primario: Assistir agora (branco alto contraste)
        LinearLayout btnPlay = new LinearLayout(this);
        btnPlay.setOrientation(LinearLayout.HORIZONTAL);
        btnPlay.setGravity(Gravity.CENTER);
        btnPlay.setBackground(makeRoundedBg(C_BTN_PRIMARY, dp(8)));
        btnPlay.setOnClickListener(v -> launchPlayer(false));
        ImageView icPlay = new ImageView(this);
        icPlay.setImageResource(R.drawable.ic_play_dark);
        icPlay.setColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN);
        btnPlay.addView(icPlay, new LinearLayout.LayoutParams(dp(18), dp(18)));
        tvPlayLabel = new TextView(this);
        tvPlayLabel.setText("Assistir agora");
        tvPlayLabel.setTextColor(Color.BLACK);
        tvPlayLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvPlayLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvPlayLabel.setPadding(dp(8), 0, 0, 0);
        btnPlay.addView(tvPlayLabel);
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        playLp.setMargins(dp(16), 0, dp(16), dp(10));
        body.addView(btnPlay, playLp);

        // Botao secundario: Download (cinza escuro #2A2B31)
        LinearLayout btnDownload = new LinearLayout(this);
        btnDownload.setOrientation(LinearLayout.HORIZONTAL);
        btnDownload.setGravity(Gravity.CENTER);
        btnDownload.setBackground(makeRoundedBg(C_BTN_SECOND, dp(8)));
        btnDownload.setOnClickListener(v -> onDownloadClicked());
        ivDlIcon = new ImageView(this);
        ivDlIcon.setImageResource(R.drawable.ic_download);
        ivDlIcon.setColorFilter(C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
        btnDownload.addView(ivDlIcon, new LinearLayout.LayoutParams(dp(19), dp(19)));
        tvDlLabel = new TextView(this);
        tvDlLabel.setText("Download");
        tvDlLabel.setTextColor(C_TEXT_PRIMARY);
        tvDlLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvDlLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvDlLabel.setPadding(dp(8), 0, 0, 0);
        btnDownload.addView(tvDlLabel);
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        dlLp.setMargins(dp(16), 0, dp(16), 0);
        body.addView(btnDownload, dlLp);

        // Link discreto "Recomecar do inicio" (visivel apenas se houver progresso salvo)
        tvRestart = new TextView(this);
        tvRestart.setText("Recomeçar do início");
        tvRestart.setGravity(Gravity.CENTER);
        tvRestart.setTextColor(C_TEXT_MUTED);
        tvRestart.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvRestart.setPadding(dp(16), dp(10), dp(16), dp(2));
        tvRestart.setVisibility(View.GONE);
        tvRestart.setOnClickListener(v -> launchPlayer(true));
        body.addView(tvRestart, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 3. Barra de 3 acoes sem divisores verticais (alinhada a esquerda, fiel ao Max)
        LinearLayout actionBar = new LinearLayout(this);
        actionBar.setOrientation(LinearLayout.HORIZONTAL);
        actionBar.setGravity(Gravity.CENTER_VERTICAL);
        actionBar.setPadding(dp(16), dp(18), dp(16), dp(14));

        // Minha lista
        LinearLayout actList = makeActionColumn(R.drawable.ic_plus, "Minha lista");
        ivFavIcon = (ImageView) actList.getChildAt(0);
        tvFavLabel = (TextView) actList.getChildAt(1);
        actList.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams a1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        a1Lp.rightMargin = dp(28);
        actionBar.addView(actList, a1Lp);

        // Avaliar
        LinearLayout actRate = makeActionColumn(R.drawable.ic_thumb_up_outline, "Avaliar");
        ivRateIcon = (ImageView) actRate.getChildAt(0);
        tvRateLabel = (TextView) actRate.getChildAt(1);
        actRate.setOnClickListener(v -> showRatingSheet(buildCurrentItem(), true));
        LinearLayout.LayoutParams a2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        a2Lp.rightMargin = dp(28);
        actionBar.addView(actRate, a2Lp);

        // Trailer
        LinearLayout actTrailer = makeActionColumn(R.drawable.ic_trailer_clap, "Trailer");
        actTrailer.setOnClickListener(v -> openTrailer());
        actionBar.addView(actTrailer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        body.addView(actionBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4. Sinopse + Generos acima das abas (unica ocorrencia da sinopse!)
        tvOverview = new TextView(this);
        tvOverview.setTextColor(C_TEXT_BODY);
        tvOverview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvOverview.setLineSpacing(dp(4), 1f);
        tvOverview.setMaxLines(4);
        tvOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvOverview.setPadding(dp(16), dp(4), dp(16), dp(10));
        tvOverview.setVisibility(View.GONE);
        tvOverview.setOnClickListener(v -> {
            overviewExpanded = !overviewExpanded;
            tvOverview.setMaxLines(overviewExpanded ? Integer.MAX_VALUE : 4);
            tvOverview.setEllipsize(overviewExpanded ? null : TextUtils.TruncateAt.END);
        });
        body.addView(tvOverview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tvGenres = new TextView(this);
        tvGenres.setTextColor(C_TEXT_MUTED);
        tvGenres.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvGenres.setPadding(dp(16), 0, dp(16), dp(16));
        String grpClean = cleanGroup(movieGroup);
        if (!grpClean.isEmpty()) {
            tvGenres.setText(grpClean);
        } else {
            tvGenres.setVisibility(View.GONE);
        }
        body.addView(tvGenres, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 5. Abas alinhadas a esquerda: "Voce tambem pode gostar" | "Detalhes"
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(16), dp(2), dp(16), 0);

        LinearLayout tabRec = makeLeftTab("Você também pode gostar", true);
        tabRecTxt = (TextView) tabRec.getChildAt(0);
        tabRecLine = tabRec.getChildAt(1);
        tabRec.setOnClickListener(v -> switchTab(0));
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.rightMargin = dp(24);
        tabBar.addView(tabRec, trLp);

        LinearLayout tabDet = makeLeftTab("Detalhes", false);
        tabDetTxt = (TextView) tabDet.getChildAt(0);
        tabDetLine = tabDet.getChildAt(1);
        tabDet.setOnClickListener(v -> switchTab(1));
        tabBar.addView(tabDet, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        body.addView(tabBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View tabDivider = new View(this);
        tabDivider.setBackgroundColor(C_DIVIDER);
        body.addView(tabDivider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        // 6A. Painel "Voce tambem pode gostar" (fila horizontal confortavel 2:3)
        paneRec = new LinearLayout(this);
        paneRec.setOrientation(LinearLayout.VERTICAL);

        rvRelated = new RecyclerView(this);
        rvRelated.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvRelated.setHasFixedSize(true);
        rvRelated.setItemViewCacheSize(8);
        rvRelated.setClipToPadding(false);
        rvRelated.setNestedScrollingEnabled(false);
        rvRelated.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rvRelated.setPadding(dp(16), dp(16), dp(16), dp(10));
        final int gapPx = dp(10);
        rvRelated.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                                       @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                int pos = parent.getChildAdapterPosition(view);
                outRect.right = (pos >= 0 && parent.getAdapter() != null
                        && pos < parent.getAdapter().getItemCount() - 1) ? gapPx : 0;
            }
        });
        relatedAdapter = new RelatedPosterAdapter(this, dp(156), dp(234), dp(4));
        rvRelated.setAdapter(relatedAdapter);
        paneRec.addView(rvRelated, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tvRecEmpty = new TextView(this);
        tvRecEmpty.setText("Nenhum título semelhante encontrado no catálogo.");
        tvRecEmpty.setTextColor(C_TEXT_MUTED);
        tvRecEmpty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvRecEmpty.setPadding(dp(16), dp(18), dp(16), dp(18));
        tvRecEmpty.setVisibility(View.GONE);
        paneRec.addView(tvRecEmpty);

        body.addView(paneRec, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 6B. Painel "Detalhes" (SEM repetir sinopse!)
        paneDet = new LinearLayout(this);
        paneDet.setOrientation(LinearLayout.VERTICAL);
        paneDet.setPadding(dp(16), dp(16), dp(16), dp(20));
        paneDet.setVisibility(View.GONE);
        body.addView(paneDet, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        outer.addView(mainScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Barra superior flutuante transparente (< Voltar | Transmitir | Compartilhar)
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(8), dp(8), dp(8), dp(8));

        ImageButton btnBack = makeTopIconButton(R.drawable.ic_back, "Voltar");
        btnBack.setOnClickListener(v -> finish());
        topBar.addView(btnBack);

        View topSpacer = new View(this);
        topBar.addView(topSpacer, new LinearLayout.LayoutParams(0, dp(1), 1f));

        ImageButton btnCast = makeTopIconButton(R.drawable.ic_cast, "Transmitir");
        btnCast.setOnClickListener(v -> ExternalPlayerHelper.show(
                this, movieTitle, movieUrl, 1, movieGroup, movieLogo, ""));
        topBar.addView(btnCast);

        ImageButton btnShare = makeTopIconButton(R.drawable.ic_share_24, "Compartilhar");
        btnShare.setOnClickListener(v -> shareTitle());
        topBar.addView(btnShare);

        outer.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Cortina breve de entrada para transicao limpa sem piscar
        entryCurtain = buildCurtain();
        outer.addView(entryCurtain, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        handler.postDelayed(this::dismissCurtain, 850);

        ViewCompat.setOnApplyWindowInsetsListener(outer, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            topBar.setPadding(dp(8), sys.top + dp(6), dp(8), dp(6));
            body.setPadding(0, dp(2), 0, sys.bottom + dp(28));
            return insets;
        });

        setContentView(outer);

        // Estado inicial de rating, progresso, favoritos e downloads
        syncCurrentRatingUi();
        refreshStates();
        renderMetadataRow(null, null);
        renderDetailsTab(null, null);

        // Carregamento paralelo: Hero Art + Logo PNG, Detalhes basicos (cache/SQLite), RichDetails (creditos/classificacao/trailer) e Fila Relacionada
        loadHeroAndMetadata();
        loadRelatedRowAsync();
    }

    private void configureEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(C_BG_OLED);
        WindowInsetsControllerCompat ctrl = WindowCompat.getInsetsController(w, w.getDecorView());
        if (ctrl != null) {
            ctrl.setAppearanceLightStatusBars(false);
            ctrl.setAppearanceLightNavigationBars(false);
        }
    }

    private ImageButton makeTopIconButton(int drawableRes, String contentDesc) {
        ImageButton btn = new ImageButton(this);
        btn.setImageResource(drawableRes);
        btn.setColorFilter(C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
        btn.setBackgroundColor(Color.TRANSPARENT);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setPadding(dp(11), dp(11), dp(11), dp(11));
        btn.setContentDescription(contentDesc);
        btn.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        return btn;
    }

    private LinearLayout makeActionColumn(int iconRes, String label) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setMinimumWidth(dp(64));
        col.setPadding(dp(4), dp(4), dp(4), dp(4));

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        col.addView(iv, new LinearLayout.LayoutParams(dp(23), dp(23)));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(C_TEXT_BODY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(6), 0, 0);
        col.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return col;
    }

    private LinearLayout makeLeftTab(String label, boolean active) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv.setPadding(0, dp(10), 0, dp(10));
        col.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View line = new View(this);
        col.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2.5f)));

        styleLeftTab(tv, line, active);
        return col;
    }

    private void styleLeftTab(TextView tv, View line, boolean active) {
        tv.setTextColor(active ? C_TEXT_PRIMARY : C_TEXT_MUTED);
        tv.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
        line.setBackgroundColor(active ? C_TEXT_PRIMARY : Color.TRANSPARENT);
    }

    private void switchTab(int idx) {
        styleLeftTab(tabRecTxt, tabRecLine, idx == 0);
        styleLeftTab(tabDetTxt, tabDetLine, idx == 1);
        paneRec.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        paneDet.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        if (idx == 0 && !relatedLoaded) {
            loadRelatedRowAsync();
        }
    }

    private void loadHeroAndMetadata() {
        // 1. Arte limpa sem texto + Logo PNG oficial
        TmdbClient.HeroArt cachedHero = TmdbClient.getCachedHeroArt(1, movieTitle);
        if (cachedHero != null) {
            applyHeroArt(cachedHero);
        }
        TmdbClient.fetchHeroArt(this, 1, movieTitle, movieGroup, art -> {
            if (isFinishing() || isDestroyed()) return;
            applyHeroArt(art);
        });

        // 2. Detalhes basicos (cache SQLite instantaneo)
        CatalogDb.TmdbEntry cachedEntry = TmdbClient.getCachedEntry(this, 1, movieTitle, movieGroup);
        if (cachedEntry != null) {
            cachedBasicEntry = cachedEntry;
            applyBasicEntry(cachedEntry);
        }
        TmdbClient.fetchDetails(this, 1, movieTitle, movieGroup, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry != null) {
                cachedBasicEntry = entry;
                applyBasicEntry(entry);
            }
            dismissCurtain();
        });

        // 3. RichDetails completo (classificacao BR, generos, elenco, diretor, roteiristas, produtores, trailer)
        TmdbClient.RichDetails cachedRich = TmdbClient.getCachedRichDetails(1, movieTitle);
        if (cachedRich != null) {
            cachedRichDetails = cachedRich;
            applyRichDetails(cachedRich);
        }
        TmdbClient.fetchRichDetails(this, 1, movieTitle, movieGroup, rich -> {
            if (isFinishing() || isDestroyed()) return;
            if (rich != null) {
                cachedRichDetails = rich;
                applyRichDetails(rich);
            }
        });
    }

    private void applyHeroArt(TmdbClient.HeroArt art) {
        if (art == null) return;
        if (!TextUtils.isEmpty(art.artworkUrl)) {
            ImageLoader.get(this).loadHeroWithCallback(art.artworkUrl, bmp -> {
                if (!isFinishing() && !isDestroyed() && bmp != null) {
                    heroArtLoaded = true;
                    ivHeroArt.setImageBitmap(bmp);
                }
                dismissCurtain();
            });
        }
        if (!TextUtils.isEmpty(art.logoUrl)) {
            ImageLoader.get(this).loadHeroWithCallback(art.logoUrl, bmp -> {
                if (isFinishing() || isDestroyed()) return;
                if (bmp != null) {
                    ivTitleLogo.setImageBitmap(bmp);
                    ivTitleLogo.setVisibility(View.VISIBLE);
                    tvTitleFallback.setVisibility(View.GONE);
                }
            });
        }
    }

    private void applyBasicEntry(CatalogDb.TmdbEntry entry) {
        if (entry == null) return;
        if (!heroArtLoaded) {
            String heroFallback = TmdbClient.toHeroVerticalUrl(entry, movieLogo);
            if (TextUtils.isEmpty(heroFallback)) {
                heroFallback = !TextUtils.isEmpty(entry.backdrop) ? entry.backdrop : entry.poster;
            }
            if (!TextUtils.isEmpty(heroFallback)) {
                ImageLoader.get(this).loadHeroWithCallback(heroFallback, bmp -> {
                    if (!isFinishing() && !isDestroyed() && bmp != null && !heroArtLoaded) {
                        ivHeroArt.setImageBitmap(bmp);
                    }
                    dismissCurtain();
                });
            }
        }
        if (cachedRichDetails == null) {
            if (!TextUtils.isEmpty(entry.overview)) {
                tvOverview.setText(entry.overview.trim());
                tvOverview.setVisibility(View.VISIBLE);
            }
            renderMetadataRow(entry, null);
            renderDetailsTab(entry, null);
        }
    }

    private void applyRichDetails(TmdbClient.RichDetails rich) {
        if (rich == null) return;
        if (!heroArtLoaded) {
            String fallback = !TextUtils.isEmpty(rich.posterUrl) ? rich.posterUrl : rich.backdropUrl;
            if (!TextUtils.isEmpty(fallback)) {
                ImageLoader.get(this).loadHeroWithCallback(fallback, bmp -> {
                    if (!isFinishing() && !isDestroyed() && bmp != null && !heroArtLoaded) {
                        ivHeroArt.setImageBitmap(bmp);
                    }
                    dismissCurtain();
                });
            }
        }
        if (!TextUtils.isEmpty(rich.trailerKey)) {
            resolvedTrailerKey = rich.trailerKey;
        }
        String ov = !TextUtils.isEmpty(rich.overview)
                ? rich.overview.trim()
                : (cachedBasicEntry != null && cachedBasicEntry.overview != null ? cachedBasicEntry.overview.trim() : "");
        if (!ov.isEmpty()) {
            tvOverview.setText(ov);
            tvOverview.setVisibility(View.VISIBLE);
        }
        if (rich.genres != null && !rich.genres.isEmpty()) {
            StringBuilder gb = new StringBuilder();
            int limit = Math.min(rich.genres.size(), 4);
            for (int i = 0; i < limit; i++) {
                if (i > 0) gb.append("   ");
                gb.append(rich.genres.get(i));
            }
            tvGenres.setText(gb.toString());
            tvGenres.setVisibility(View.VISIBLE);
        }
        renderMetadataRow(cachedBasicEntry, rich);
        renderDetailsTab(cachedBasicEntry, rich);
    }

    private void renderMetadataRow(CatalogDb.TmdbEntry entry, TmdbClient.RichDetails rich) {
        metaRow.removeAllViews();

        String cert = rich != null ? rich.certification : "";
        String runtime = (rich != null && !rich.runtimeFormatted.isEmpty())
                ? rich.runtimeFormatted
                : (entry != null && entry.runtime != null ? entry.runtime.trim() : "");
        String year = (rich != null && !rich.year.isEmpty())
                ? rich.year
                : (entry != null && entry.year != null ? entry.year.trim() : "");
        String rating = (rich != null && !rich.rating.isEmpty())
                ? rich.rating
                : (entry != null && entry.rating != null ? entry.rating.trim() : "");
        String quality = detectQualityBadge(movieTitle + " " + movieGroup);

        boolean hasAny = false;

        if (!cert.isEmpty()) {
            metaRow.addView(buildAgeBadge(cert));
            hasAny = true;
        }
        if (!runtime.isEmpty()) {
            metaRow.addView(makeMetaText(runtime, hasAny));
            hasAny = true;
        }
        if (!year.isEmpty()) {
            metaRow.addView(makeMetaText(year, hasAny));
            hasAny = true;
        }
        if (!quality.isEmpty()) {
            metaRow.addView(makeQualityChip(quality, hasAny));
            hasAny = true;
        }
        if (!rating.isEmpty()) {
            metaRow.addView(makeMetaText("★ " + rating, hasAny));
            hasAny = true;
        }

        if (!hasAny) {
            metaRow.addView(makeMetaText("Disponível agora", false));
        }
    }

    private View buildAgeBadge(String cert) {
        int bgColor;
        int txtColor = Color.WHITE;
        String label = cert.trim().toUpperCase(Locale.ROOT);
        if ("L".equals(label)) {
            bgColor = Color.parseColor("#009C3B");
        } else if ("10".equals(label)) {
            bgColor = Color.parseColor("#0095D9");
        } else if ("12".equals(label)) {
            bgColor = Color.parseColor("#F5C518");
            txtColor = Color.BLACK;
        } else if ("14".equals(label)) {
            bgColor = Color.parseColor("#E67E22");
        } else if ("16".equals(label)) {
            bgColor = Color.parseColor("#D62828");
        } else if ("18".equals(label)) {
            bgColor = Color.parseColor("#18181B");
        } else {
            bgColor = Color.parseColor("#374151");
        }

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(txtColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMinWidth(dp(22));
        tv.setPadding(dp(5), dp(1), dp(5), dp(1));

        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(4));
        if ("18".equals(label)) {
            gd.setStroke(dp(1), Color.parseColor("#66FFFFFF"));
        }
        tv.setBackground(gd);
        return tv;
    }

    private TextView makeMetaText(String text, boolean withLeftMargin) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(C_TEXT_BODY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (withLeftMargin) lp.leftMargin = dp(10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView makeQualityChip(String label, boolean withLeftMargin) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(C_TEXT_BODY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor("#22242C"));
        gd.setCornerRadius(dp(4));
        gd.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        tv.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (withLeftMargin) lp.leftMargin = dp(10);
        tv.setLayoutParams(lp);
        return tv;
    }

    /**
     * Aba "Detalhes" no padrao Max: SEM repetir sinopse!
     * Exibe somente blocos com dados reais disponiveis.
     */
    private void renderDetailsTab(CatalogDb.TmdbEntry entry, TmdbClient.RichDetails rich) {
        paneDet.removeAllViews();
        int sectionsAdded = 0;

        // 1. Informacoes de classificacao
        String cert = rich != null ? rich.certification : "";
        String certNote = rich != null ? rich.certificationNote : "";
        if (!cert.isEmpty()) {
            LinearLayout sec = new LinearLayout(this);
            sec.setOrientation(LinearLayout.VERTICAL);
            sec.addView(makeDetailHeading("Informações de classificação"));

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(buildAgeBadge(cert));

            String desc = certificationDescription(cert);
            if (!certNote.isEmpty()) {
                desc = desc.isEmpty() ? certNote : (desc + " · " + certNote);
            }
            if (!desc.isEmpty()) {
                TextView tvDesc = new TextView(this);
                tvDesc.setText(desc);
                tvDesc.setTextColor(C_TEXT_BODY);
                tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                tvDesc.setPadding(dp(10), 0, 0, 0);
                row.addView(tvDesc);
            }
            sec.addView(row);
            addDetailSection(sec, sectionsAdded++ > 0);
        }

        // 2. Idiomas do audio / legendas (apenas informacoes reais de tags ou TMDB spoken_languages)
        String rawMeta = movieTitle + " " + movieGroup;
        boolean hasDub = TAG_DUB_RE.matcher(rawMeta).find();
        boolean hasLeg = TAG_LEG_RE.matcher(rawMeta).find();
        List<String> audioLangs = new ArrayList<>();
        if (hasDub) audioLangs.add("Português (Brasil)");
        if (rich != null && rich.spokenLanguages != null) {
            for (String lang : rich.spokenLanguages) {
                if (!lang.isEmpty() && !audioLangs.contains(lang)) audioLangs.add(lang);
            }
        }
        if (hasLeg) {
            addTextDetailSection("Idiomas das legendas", "Português (Brasil)", sectionsAdded++ > 0);
        }
        if (!audioLangs.isEmpty()) {
            addTextDetailSection("Idiomas do áudio", TextUtils.join(", ", audioLangs), sectionsAdded++ > 0);
        }

        // 3. Estrelando
        String castStr = "";
        if (rich != null && rich.cast != null && !rich.cast.isEmpty()) {
            castStr = TextUtils.join(", ", rich.cast);
        } else if (entry != null && entry.castText != null && !entry.castText.trim().isEmpty()) {
            castStr = entry.castText.trim();
        }
        if (!castStr.isEmpty()) {
            addTextDetailSection("Estrelando", castStr, sectionsAdded++ > 0);
        }

        // 4. Diretor
        if (rich != null && rich.directors != null && !rich.directors.isEmpty()) {
            addTextDetailSection("Diretor", TextUtils.join(", ", rich.directors), sectionsAdded++ > 0);
        }

        // 5. Roteiristas
        if (rich != null && rich.writers != null && !rich.writers.isEmpty()) {
            addTextDetailSection("Roteiristas", TextUtils.join(", ", rich.writers), sectionsAdded++ > 0);
        }

        // 6. Produtores
        if (rich != null && rich.producers != null && !rich.producers.isEmpty()) {
            addTextDetailSection("Produtores", TextUtils.join(", ", rich.producers), sectionsAdded++ > 0);
        }

        if (sectionsAdded == 0) {
            TextView empty = new TextView(this);
            empty.setText("Detalhes técnicos indisponíveis para este título.");
            empty.setTextColor(C_TEXT_MUTED);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            paneDet.addView(empty);
        }
    }

    private void addTextDetailSection(String heading, String bodyText, boolean topMargin) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.addView(makeDetailHeading(heading));

        TextView tv = new TextView(this);
        tv.setText(bodyText);
        tv.setTextColor(C_TEXT_BODY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setLineSpacing(dp(4), 1f);
        sec.addView(tv);
        addDetailSection(sec, topMargin);
    }

    private void addDetailSection(View sectionView, boolean topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (topMargin) lp.topMargin = dp(18);
        paneDet.addView(sectionView, lp);
    }

    private TextView makeDetailHeading(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(C_TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(0, 0, 0, dp(5));
        return tv;
    }

    private static String certificationDescription(String cert) {
        if ("L".equalsIgnoreCase(cert)) return "Livre para todos os públicos";
        if ("10".equals(cert)) return "Não recomendado para menores de 10 anos";
        if ("12".equals(cert)) return "Não recomendado para menores de 12 anos";
        if ("14".equals(cert)) return "Não recomendado para menores de 14 anos";
        if ("16".equals(cert)) return "Não recomendado para menores de 16 anos";
        if ("18".equals(cert)) return "Não recomendado para menores de 18 anos";
        return "";
    }

    /**
     * Carrega 12-16 itens de alta relevancia para a fila horizontal "Voce tambem pode gostar":
     * 1) Mesma franquia via SmartSearchHelper
     * 2) Mesmo grupo / genero via CatalogDb.getRelatedItems + queryPage
     * 3) Deduplicado por titulo normalizado e estritamente filtrado (Kids / Adulto)
     */
    private void loadRelatedRowAsync() {
        relatedLoaded = true;
        AppExecutors.io(() -> {
            final int targetMin = 12;
            final int targetMax = 16;
            final boolean kidsMode = ProfileManager.isKidsMode(this);
            final boolean hideAdultPref = AdultContentFilter.isEnabled(this);
            final boolean currentIsAdult = !hideAdultPref && (AdultContentFilter.isAdultGroup(movieGroup)
                    || AdultContentFilter.isAdultTitle(movieTitle, ""));

            CatalogDb db = CatalogDb.get(this);
            String currentNorm = SmartSearchHelper.normalize(CatalogDb.stripYear2000(movieTitle));

            List<CatalogDb.Item> out = new ArrayList<>(targetMax);
            Set<String> seenTitles = new HashSet<>(32);
            Set<String> seenUrls = new HashSet<>(32);
            if (!currentNorm.isEmpty()) seenTitles.add(currentNorm);
            if (!movieUrl.isEmpty()) seenUrls.add(movieUrl);

            // Tier 1: Mesma franquia (ex: todos os Homem-Aranha)
            List<String> franchiseQueries = buildFranchiseQueries(movieTitle);
            if (!franchiseQueries.isEmpty()) {
                List<CatalogDb.Item> franHits = SmartSearchHelper.searchByType(db, 1, franchiseQueries, 24);
                appendFilteredRelated(franHits, out, seenTitles, seenUrls, kidsMode, currentIsAdult, targetMax);
            }

            // Tier 2: Relacionados do mesmo grupo no catalogo
            if (out.size() < targetMax) {
                List<CatalogDb.Item> rel = db.getRelatedItems(1, movieGroup, movieUrl, 28);
                appendFilteredRelated(rel, out, seenTitles, seenUrls, kidsMode, currentIsAdult, targetMax);
            }

            // Tier 3: Backfill da mesma categoria
            if (out.size() < targetMin && !movieGroup.isEmpty()) {
                List<CatalogDb.Item> sameGrp = db.queryPage(1, movieGroup, 40, 0);
                appendFilteredRelated(sameGrp, out, seenTitles, seenUrls, kidsMode, currentIsAdult, targetMax);
            }

            // Tier 4: Backfill geral do catalogo de filmes (estritamente filtrado)
            if (out.size() < targetMin) {
                List<CatalogDb.Item> general = db.queryPage(1, null, 60, 0);
                appendFilteredRelated(general, out, seenTitles, seenUrls, kidsMode, currentIsAdult, targetMax);
            }

            final List<CatalogDb.Item> finalItems = new ArrayList<>(out);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (finalItems.isEmpty()) {
                    rvRelated.setVisibility(View.GONE);
                    tvRecEmpty.setVisibility(View.VISIBLE);
                } else {
                    tvRecEmpty.setVisibility(View.GONE);
                    rvRelated.setVisibility(View.VISIBLE);
                    relatedAdapter.submit(finalItems);
                }
            });
        });
    }

    private void appendFilteredRelated(List<CatalogDb.Item> candidates, List<CatalogDb.Item> out,
                                       Set<String> seenTitles, Set<String> seenUrls,
                                       boolean kidsMode, boolean currentIsAdult, int maxItems) {
        if (candidates == null || candidates.isEmpty() || out.size() >= maxItems) return;
        for (CatalogDb.Item it : candidates) {
            if (out.size() >= maxItems) break;
            if (it == null || it.type != 1 || TextUtils.isEmpty(it.url) || TextUtils.isEmpty(it.name)) continue;
            if (seenUrls.contains(it.url)) continue;
            if (kidsMode) {
                if (!KidsContentFilter.isAllowed(it)) continue;
            } else if (!currentIsAdult && AdultContentFilter.isAdultItem(it)) {
                continue;
            }
            String norm = SmartSearchHelper.normalize(CatalogDb.stripYear2000(it.name));
            if (norm.isEmpty() || seenTitles.contains(norm)) continue;
            seenTitles.add(norm);
            seenUrls.add(it.url);
            out.add(it);
        }
    }

    private static List<String> buildFranchiseQueries(String rawTitle) {
        String clean = cleanDisplayTitle(rawTitle);
        String norm = SmartSearchHelper.normalize(clean);
        if (norm.length() < 3) return Collections.emptyList();

        List<String> queries = new ArrayList<>(2);
        // Se houver subtitulo apos ":" ou " - ", prioriza o prefixo da franquia
        int sepIdx = clean.indexOf(':');
        if (sepIdx < 0) sepIdx = clean.indexOf(" - ");
        if (sepIdx >= 3) {
            String prefix = SmartSearchHelper.normalize(clean.substring(0, sepIdx));
            if (prefix.length() >= 3) queries.add(prefix);
        }
        // Tambem extrai as 2 primeiras palavras significativas sem numeros de sequencia
        String[] parts = norm.split("\\s+");
        if (parts.length >= 2) {
            StringBuilder lead = new StringBuilder();
            int count = 0;
            for (String p : parts) {
                if (p.matches("\\d+") || p.matches("^[ivx]{1,4}$")) break;
                if (lead.length() > 0) lead.append(' ');
                lead.append(p);
                count++;
                if (count >= 2 && lead.length() >= 5) break;
            }
            String leadStr = lead.toString().trim();
            if (leadStr.length() >= 4 && !queries.contains(leadStr)) {
                queries.add(leadStr);
            }
        }
        return queries;
    }

    // ==================== Acoes: Trailer, Share, Avaliar, Download, Favorito, Player ====================

    private void openTrailer() {
        if (!TextUtils.isEmpty(resolvedTrailerKey)) {
            try {
                Uri uri = Uri.parse("https://www.youtube.com/watch?v=" + resolvedTrailerKey);
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
                return;
            } catch (Exception ignored) {
            }
        }
        Toast.makeText(this, "Trailer oficial indisponível para este título.", Toast.LENGTH_SHORT).show();
    }

    private void shareTitle() {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, cleanDisplayTitle(movieTitle));
            send.putExtra(Intent.EXTRA_TEXT, "Estou assistindo " + cleanDisplayTitle(movieTitle) + " no SURUBIM.");
            startActivity(Intent.createChooser(send, "Compartilhar"));
        } catch (Exception ignored) {
        }
    }

    private void syncCurrentRatingUi() {
        String cur = getTitleRating(buildCurrentItem());
        if ("LOVE".equals(cur)) {
            ivRateIcon.setImageResource(R.drawable.ic_heart_outline);
            ivRateIcon.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
            tvRateLabel.setText("Amei");
            tvRateLabel.setTextColor(C_GOLD);
        } else if ("LIKE".equals(cur)) {
            ivRateIcon.setImageResource(R.drawable.ic_thumb_up_outline);
            ivRateIcon.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
            tvRateLabel.setText("Gostei");
            tvRateLabel.setTextColor(C_GOLD);
        } else if ("DISLIKE".equals(cur)) {
            ivRateIcon.setImageResource(R.drawable.ic_thumb_down_outline);
            ivRateIcon.setColorFilter(C_TEXT_MUTED, PorterDuff.Mode.SRC_IN);
            tvRateLabel.setText("Não curti");
            tvRateLabel.setTextColor(C_TEXT_MUTED);
        } else {
            ivRateIcon.setImageResource(R.drawable.ic_thumb_up_outline);
            ivRateIcon.setColorFilter(C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
            tvRateLabel.setText("Avaliar");
            tvRateLabel.setTextColor(C_TEXT_BODY);
        }
    }

    private String getTitleRating(CatalogDb.Item it) {
        SharedPreferences prefs = getSharedPreferences(PREF_RATINGS, Context.MODE_PRIVATE);
        return prefs.getString("rating_" + it.type + "_" + itemStableKey(it), "");
    }

    private void setTitleRating(CatalogDb.Item it, String value) {
        SharedPreferences prefs = getSharedPreferences(PREF_RATINGS, Context.MODE_PRIVATE);
        String key = "rating_" + it.type + "_" + itemStableKey(it);
        if (TextUtils.isEmpty(value)) {
            prefs.edit().remove(key).apply();
        } else {
            prefs.edit().putString(key, value).apply();
        }
    }

    private void showRatingSheet(final CatalogDb.Item it, final boolean isCurrentMovie) {
        Dialog dlg = createBottomSheetDialog();
        LinearLayout sheet = buildSheetContainer();

        TextView title = new TextView(this);
        title.setText("Classifique este filme");
        title.setTextColor(C_TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        title.setPadding(dp(20), dp(4), dp(20), dp(18));
        sheet.addView(title);

        sheet.addView(buildRatingControlsRow(it, () -> {
            if (isCurrentMovie) syncCurrentRatingUi();
            dlg.dismiss();
        }));

        showBottomSheet(dlg, sheet);
    }

    private void showRelatedQuickActionsSheet(final CatalogDb.Item it) {
        if (it == null) return;
        Dialog dlg = createBottomSheetDialog();
        LinearLayout sheet = buildSheetContainer();

        // Cabecalho com nome do titulo
        TextView header = new TextView(this);
        header.setText(cleanDisplayTitle(it.name));
        header.setTextColor(C_TEXT_PRIMARY);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        header.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        header.setMaxLines(2);
        header.setEllipsize(TextUtils.TruncateAt.END);
        header.setPadding(dp(20), dp(4), dp(20), dp(14));
        sheet.addView(header);

        // Acao 1: Assistir agora
        sheet.addView(makeSheetActionRow(R.drawable.ic_play_dark, "Assistir agora", v -> {
            dlg.dismiss();
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("title", it.name);
            i.putExtra("url", it.url);
            i.putExtra("type", 1);
            i.putExtra("group", it.grp != null ? it.grp : "");
            i.putExtra("logo", it.logo != null ? it.logo : "");
            startActivity(i);
        }));

        // Acao 2: Minha lista (estado real assincrono)
        final LinearLayout favRow = makeSheetActionRow(R.drawable.ic_plus, "Adicionar à Minha lista", null);
        final ImageView favRowIc = (ImageView) favRow.getChildAt(0);
        final TextView favRowTv = (TextView) favRow.getChildAt(1);
        AppExecutors.io(() -> {
            boolean fav = CatalogDb.get(this).isFavorite(it);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !dlg.isShowing()) return;
                favRowIc.setImageResource(fav ? R.drawable.ic_check : R.drawable.ic_plus);
                favRowTv.setText(fav ? "Remover da Minha lista" : "Adicionar à Minha lista");
            });
        });
        favRow.setOnClickListener(v -> AppExecutors.io(() -> {
            boolean nowFav = CatalogDb.get(this).toggleFavorite(it);
            CloudSyncHelper.pushAsync(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(this, nowFav ? "Salvo na Minha lista" : "Removido da Minha lista", Toast.LENGTH_SHORT).show();
                dlg.dismiss();
            });
        }));
        sheet.addView(favRow);

        // Acao 3: Ver detalhes
        sheet.addView(makeSheetActionRow(R.drawable.ic_info, "Mais detalhes", v -> {
            dlg.dismiss();
            openRelatedMovie(it);
        }));

        // Divisor + Classifique este filme
        View div = new View(this);
        div.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.setMargins(dp(20), dp(10), dp(20), dp(14));
        sheet.addView(div, dlp);

        TextView rateLbl = new TextView(this);
        rateLbl.setText("Classifique este filme");
        rateLbl.setTextColor(C_TEXT_PRIMARY);
        rateLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        rateLbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        rateLbl.setGravity(Gravity.CENTER_HORIZONTAL);
        rateLbl.setPadding(dp(20), 0, dp(20), dp(12));
        sheet.addView(rateLbl);

        sheet.addView(buildRatingControlsRow(it, dlg::dismiss));

        showBottomSheet(dlg, sheet);
    }

    private LinearLayout buildRatingControlsRow(final CatalogDb.Item it, final Runnable onSelected) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(12), 0, dp(12), dp(8));

        final String[] vals = new String[]{"LOVE", "LIKE", "DISLIKE"};
        final int[] icons = new int[]{
                R.drawable.ic_heart_outline,
                R.drawable.ic_thumb_up_outline,
                R.drawable.ic_thumb_down_outline
        };
        final String[] labels = new String[]{"Amei", "Gostei", "Não é para mim"};
        final String current = getTitleRating(it);

        for (int i = 0; i < 3; i++) {
            final String val = vals[i];
            final boolean active = val.equals(current);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(dp(8), dp(10), dp(8), dp(10));

            FrameLayout badge = new FrameLayout(this);
            GradientDrawable bbg = new GradientDrawable();
            bbg.setShape(GradientDrawable.OVAL);
            bbg.setColor(active ? Color.parseColor("#241F14") : Color.parseColor("#1D1F26"));
            if (active) bbg.setStroke(dp(1), Color.parseColor("#80E5B853"));
            badge.setBackground(bbg);
            ImageView iv = new ImageView(this);
            iv.setImageResource(icons[i]);
            iv.setColorFilter(active ? C_GOLD : C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
            badge.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            col.addView(badge, new LinearLayout.LayoutParams(dp(50), dp(50)));

            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextColor(active ? C_GOLD : C_TEXT_BODY);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(0, dp(7), 0, 0);
            col.addView(tv);

            col.setOnClickListener(v -> {
                String next = val.equals(current) ? "" : val;
                setTitleRating(it, next);
                if (onSelected != null) onSelected.run();
            });
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return row;
    }

    private Dialog createBottomSheetDialog() {
        if (activeDialog != null && activeDialog.isShowing()) {
            try { activeDialog.dismiss(); } catch (Exception ignored) {}
        }
        Dialog dlg = new Dialog(this);
        activeDialog = dlg;
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dlg;
    }

    private void showBottomSheet(Dialog dlg, View sheet) {
        dlg.setContentView(sheet, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setDimAmount(0.72f);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private LinearLayout buildSheetContainer() {
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(C_SHEET_BG);
        float r = dp(20);
        bg.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        sheet.setBackground(bg);
        sheet.setPadding(0, dp(10), 0, dp(22));

        View handle = new View(this);
        handle.setBackground(makeRoundedBg(Color.parseColor("#3DFFFFFF"), dp(3)));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        sheet.addView(handle, hlp);
        return sheet;
    }

    private LinearLayout makeSheetActionRow(int iconRes, String label, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(13), dp(20), dp(13));
        if (listener != null) row.setOnClickListener(listener);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
        row.addView(iv, new LinearLayout.LayoutParams(dp(21), dp(21)));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(C_TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setPadding(dp(16), 0, 0, 0);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void openRelatedMovie(CatalogDb.Item it) {
        if (it == null || TextUtils.isEmpty(it.url)) return;
        Intent i = new Intent(this, MovieDetailActivity.class);
        i.putExtra("title", it.name);
        i.putExtra("url", it.url);
        i.putExtra("logo", it.logo != null ? it.logo : "");
        i.putExtra("group", it.grp != null ? it.grp : "");
        startActivity(i);
    }

    private FrameLayout buildCurtain() {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(C_BG_OLED);
        ProgressBar pb = new ProgressBar(this);
        pb.getIndeterminateDrawable().setColorFilter(C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
        f.addView(pb, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        f.setClickable(true);
        return f;
    }

    private void dismissCurtain() {
        if (curtainHidden || entryCurtain == null) return;
        curtainHidden = true;
        entryCurtain.animate()
                .alpha(0f)
                .setDuration(220)
                .withEndAction(() -> entryCurtain.setVisibility(View.GONE))
                .start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        DownloadManagerHelper.get(this).addListener(this);
        refreshStates();
    }

    @Override
    protected void onPause() {
        super.onPause();
        DownloadManagerHelper.get(this).removeListener(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        if (entryCurtain != null) entryCurtain.animate().cancel();
        if (activeDialog != null && activeDialog.isShowing()) {
            try { activeDialog.dismiss(); } catch (Exception ignored) {}
        }
        activeDialog = null;
    }

    @Override
    public void onDownloadUpdated(CatalogDb.DownloadRecord record) {
        if (record == null || !movieUrl.equals(record.url)) return;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            applyDownloadUi(record);
        });
    }

    private void refreshStates() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            long saved = db.getProgress(movieUrl);
            boolean fav = db.isFavorite(buildCurrentItem());
            CatalogDb.DownloadRecord dl = db.getDownload(movieUrl);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                lastSavedProgressMs = saved;
                lastOfflineReady = (dl != null && dl.status == CatalogDb.DownloadRecord.STATUS_COMPLETED);
                updatePlayButtonUi();
                updateFavButtonUi(fav);
                applyDownloadUi(dl);
            });
        });
    }

    private void updatePlayButtonUi() {
        if (lastSavedProgressMs > 10_000L) {
            long mins = Math.max(1L, lastSavedProgressMs / 60_000L);
            tvPlayLabel.setText(lastOfflineReady
                    ? ("Continuar offline (" + mins + " min)")
                    : ("Continuar (" + mins + " min)"));
            tvRestart.setVisibility(View.VISIBLE);
        } else {
            tvPlayLabel.setText(lastOfflineReady ? "Assistir offline" : "Assistir agora");
            tvRestart.setVisibility(View.GONE);
        }
    }

    private void updateFavButtonUi(boolean fav) {
        ivFavIcon.setImageResource(fav ? R.drawable.ic_check : R.drawable.ic_plus);
        ivFavIcon.setColorFilter(fav ? C_GOLD : C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
        tvFavLabel.setText(fav ? "Na lista" : "Minha lista");
        tvFavLabel.setTextColor(fav ? C_GOLD : C_TEXT_BODY);
    }

    private void applyDownloadUi(CatalogDb.DownloadRecord dl) {
        if (dl == null || dl.status < 0) {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Download");
            tvDlLabel.setTextColor(C_TEXT_PRIMARY);
            lastOfflineReady = false;
        } else if (dl.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Na fila...");
            tvDlLabel.setTextColor(C_GOLD);
            lastOfflineReady = false;
        } else if (dl.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
            int pct = dl.getPercent();
            tvDlLabel.setText(pct > 0 ? ("Baixando " + pct + "%") : "Baixando...");
            tvDlLabel.setTextColor(C_GOLD);
            lastOfflineReady = false;
        } else if (dl.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
            ivDlIcon.setImageResource(R.drawable.ic_check);
            ivDlIcon.setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Baixado");
            tvDlLabel.setTextColor(C_GOLD);
            lastOfflineReady = true;
        } else {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(Color.parseColor("#EF4444"), PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Tentar novamente");
            tvDlLabel.setTextColor(Color.parseColor("#EF4444"));
            lastOfflineReady = false;
        }
        updatePlayButtonUi();
    }

    private void onDownloadClicked() {
        AppExecutors.io(() -> {
            final DownloadManagerHelper dm = DownloadManagerHelper.get(this);
            final CatalogDb.DownloadRecord cur = CatalogDb.get(this).getDownload(movieUrl);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (cur != null && (cur.status == CatalogDb.DownloadRecord.STATUS_QUEUED
                        || cur.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING)) {
                    new AlertDialog.Builder(this)
                            .setTitle("Download em andamento")
                            .setMessage("Deseja cancelar o download de " + cleanDisplayTitle(movieTitle) + "?")
                            .setPositiveButton("Cancelar", (d, w) -> AppExecutors.io(() -> dm.cancelOrDelete(movieUrl)))
                            .setNegativeButton("Manter", null)
                            .show();
                    return;
                }
                if (cur != null && cur.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
                    new AlertDialog.Builder(this)
                            .setTitle("Filme baixado")
                            .setMessage(cleanDisplayTitle(movieTitle) + " ("
                                    + DownloadManagerHelper.formatBytes(cur.bytesDone)
                                    + ") está pronto para assistir sem internet.")
                            .setPositiveButton("Assistir offline", (d, w) -> launchPlayer(false))
                            .setNeutralButton("Remover", (d, w) -> AppExecutors.io(() -> {
                                dm.cancelOrDelete(movieUrl);
                                refreshStates();
                            }))
                            .setNegativeButton("Fechar", null)
                            .show();
                    return;
                }
                if (dm.isHlsStream(movieUrl)) {
                    Toast.makeText(this, "Este formato de transmissão não suporta download direto.", Toast.LENGTH_LONG).show();
                    return;
                }
                DownloadManagerHelper.ensureNotificationPermission(this);
                AppExecutors.io(() -> dm.enqueue(1, movieTitle, movieUrl, movieLogo, movieGroup, "", 0, 0));
                Toast.makeText(this, "Download iniciado — acompanhe em Downloads", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void toggleFav() {
        AppExecutors.io(() -> {
            boolean nowFav = CatalogDb.get(this).toggleFavorite(buildCurrentItem());
            CloudSyncHelper.pushAsync(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                updateFavButtonUi(nowFav);
                Toast.makeText(this, nowFav ? "Salvo na Minha lista" : "Removido da Minha lista", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void launchPlayer(boolean restart) {
        AppExecutors.io(() -> {
            String localUri = DownloadManagerHelper.get(this).getCompletedPlayableUri(movieUrl);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                Intent i = new Intent(this, PlayerActivity.class);
                i.putExtra("title", movieTitle);
                i.putExtra("url", localUri != null ? localUri : movieUrl);
                i.putExtra("type", 1);
                i.putExtra("group", movieGroup);
                i.putExtra("logo", movieLogo);
                if (restart) i.putExtra("start_from_zero", true);
                startActivity(i);
            });
        });
    }

    private CatalogDb.Item buildCurrentItem() {
        CatalogDb.Item tmp = new CatalogDb.Item();
        tmp.type = 1;
        tmp.name = movieTitle;
        tmp.url = movieUrl;
        tmp.logo = movieLogo;
        tmp.grp = movieGroup;
        return tmp;
    }

    // ==================== Adapter 60 fps da fila horizontal "Voce tambem pode gostar" ====================

    private final class RelatedPosterAdapter extends RecyclerView.Adapter<RelatedPosterAdapter.PosterVH> {
        private final Context ctx;
        private final int cardW;
        private final int cardH;
        private final int radiusPx;
        private final List<CatalogDb.Item> items = new ArrayList<>();

        RelatedPosterAdapter(Context ctx, int cardW, int cardH, int radiusPx) {
            this.ctx = ctx;
            this.cardW = cardW;
            this.cardH = cardH;
            this.radiusPx = radiusPx;
            setHasStableIds(true);
        }

        void submit(List<CatalogDb.Item> next) {
            items.clear();
            if (next != null) items.addAll(next);
            notifyDataSetChanged();
        }

        @Override
        public long getItemId(int position) {
            CatalogDb.Item it = items.get(position);
            if (it.id > 0) return it.id;
            return it.url != null ? it.url.hashCode() : position;
        }

        @NonNull
        @Override
        public PosterVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout card = new FrameLayout(ctx);
            card.setLayoutParams(new RecyclerView.LayoutParams(cardW, cardH));
            card.setBackgroundColor(C_SURFACE_DARK);
            card.setClipToOutline(true);
            card.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
                }
            });

            ImageView ivPoster = new ImageView(ctx);
            ivPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ivPoster.setBackgroundColor(C_SURFACE_DARK);
            card.addView(ivPoster, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Scrim sutil no canto superior direito para garantir leitura do ⋮ em capas claras
            View topRightScrim = new View(ctx);
            topRightScrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TR_BL,
                    new int[]{Color.parseColor("#88000000"), Color.TRANSPARENT}));
            card.addView(topRightScrim, new FrameLayout.LayoutParams(
                    dp(58), dp(58), Gravity.TOP | Gravity.END));

            ImageButton btnMore = new ImageButton(ctx);
            btnMore.setImageResource(R.drawable.ic_more_vert);
            btnMore.setColorFilter(C_TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
            btnMore.setBackgroundColor(Color.TRANSPARENT);
            btnMore.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            btnMore.setPadding(dp(8), dp(8), dp(6), dp(8));
            btnMore.setContentDescription("Mais opções");
            card.addView(btnMore, new FrameLayout.LayoutParams(
                    dp(36), dp(36), Gravity.TOP | Gravity.END));

            PosterVH vh = new PosterVH(card, ivPoster);
            card.setOnClickListener(v -> {
                if (vh.boundItem != null) openRelatedMovie(vh.boundItem);
            });
            btnMore.setOnClickListener(v -> {
                if (vh.boundItem != null) showRelatedQuickActionsSheet(vh.boundItem);
            });
            return vh;
        }

        @Override
        public void onBindViewHolder(@NonNull PosterVH holder, int position) {
            CatalogDb.Item it = items.get(position);
            holder.boundItem = it;
            TmdbClient.loadCardPoster(ctx, 1, it.name, it.grp, it.logo, holder.ivPoster, null);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class PosterVH extends RecyclerView.ViewHolder {
            final ImageView ivPoster;
            CatalogDb.Item boundItem;

            PosterVH(@NonNull View itemView, ImageView ivPoster) {
                super(itemView);
                this.ivPoster = ivPoster;
            }
        }
    }

    // ==================== Utilitarios ====================

    private static String detectQualityBadge(String text) {
        if (text == null) return "";
        if (QUALITY_4K_RE.matcher(text).find()) return "4K";
        if (QUALITY_HD_RE.matcher(text).find()) return "HD";
        return "";
    }

    private static String cleanDisplayTitle(String raw) {
        if (raw == null) return "";
        String s = CatalogDb.stripYear2000(raw);
        s = LEAD_DOTS.matcher(s).replaceFirst("").trim();
        return s.isEmpty() ? raw.trim() : s;
    }

    private static String cleanGroup(String raw) {
        if (raw == null) return "";
        String c = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        String stripped = CAT_PREFIX_RE.matcher(c).replaceFirst("").trim();
        if (!stripped.isEmpty()) c = stripped;
        c = LEAD_DOTS.matcher(c).replaceFirst("").trim();
        return c.isEmpty() ? raw.trim() : c;
    }

    private static String itemStableKey(CatalogDb.Item it) {
        if (it == null) return "";
        String base = (it.type == 2 && !TextUtils.isEmpty(it.seriesName)) ? it.seriesName : it.name;
        return it.type + ":" + (base == null ? "" : base.trim().toLowerCase(Locale.ROOT));
    }

    private GradientDrawable makeRoundedBg(int color, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(radiusPx);
        return gd;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
