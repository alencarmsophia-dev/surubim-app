package app.surubim.player;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.EditorInfo;
import android.graphics.Rect;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Surubim Android v2.2 Cinema Pro:
 * - Hero Banner HD (w1280) com crossfade suave, gesto de arrastar e indicador centralizado
 * - Barra inferior 100% alinhada (5 abas: Início, Ao Vivo, Filmes, Séries, Downloads) + Busca no topo
 * - Ao Vivo organizado em Hub de Categorias com ícones vetoriais originais + lista limpa com monograma
 * - Gerenciador nativo de Downloads offline (zero permissões extras, Play Protect limpo)
 */
public class MainActivity extends AppCompatActivity implements DownloadManagerHelper.Listener {
    private static boolean expiryRemindedThisSession = false;
    private boolean showingExpiryNotice = false;
    private long lastVersionCheckMs = 0L;
    private boolean sessionEnding = false;
    private static final int PAGE_SIZE = 60;
    private static final int ALL_CAP = 120;
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");
    private static final Pattern ADULT_RE = Pattern.compile("(?i)\\b(adult|adulto|adultos|xxx|porn|18\\+|\\+18|erotic|erotico|hot|sexy|playboy|brazzers|xvideos)\\b");

    private int activeTab = 0; // 0=Início, 1=Ao Vivo, 2=Filmes, 3=Séries, 4=Downloads, 5=Buscar
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Superfícies principais
    private FrameLayout homeWrap;
    private ScrollView homeScroll;
    private View homeTopSpacer, homeTopDivider;
    private LinearLayout homeRailsBox;
    private ExploreTabHolder moviesExplore, seriesExplore;
    private LinearLayout liveWrap, downloadsWrap, searchOverlay;
    private FrameLayout startupCurtain;
    private boolean startupCurtainDismissed = false, startupRailsReady = false, startupHeroReady = false;
    private long startupShownAt = 0L;

    // Hero Banner HD (dual layer crossfade + swipe + logo oficial TMDb)
    private ImageView ivHeroBack, ivHeroFront, ivHeroLogo;
    private TextView tvHeroKicker, tvHeroTitle, tvHeroMeta, tvHeroOver, tvHomeNotice, tvHeroFavLabel, tvLiveNoticeText;
    private LinearLayout homeUpdateCard;
    private TextView tvUpdateVerTag;
    private boolean showingSyncNotice = false;
    private volatile boolean pendingPostSyncWarmup = false;
    private final CatalogSyncManager.Listener catalogSyncListener = new CatalogSyncManager.Listener() {
        @Override
        public void onCatalogSyncProgress(int percent, String stage) {
            if (isFinishing() || isDestroyed() || tvHomeNotice == null) return;
            showingSyncNotice = true;
            String label = (percent > 0 && percent < 100)
                    ? ("Atualizando catálogo no Wi-Fi... " + percent + "%")
                    : (stage != null && !stage.isEmpty() ? stage : "Atualizando catálogo no Wi-Fi...");
            tvHomeNotice.setText(label);
            tvHomeNotice.setVisibility(View.VISIBLE);
            tvHomeNotice.setOnClickListener(null);
        }

        @Override
        public void onCatalogSyncFinished(boolean updated, String message) {
            if (isFinishing() || isDestroyed()) return;
            if (showingSyncNotice && tvHomeNotice != null) {
                tvHomeNotice.setVisibility(View.GONE);
                showingSyncNotice = false;
            }
            if (updated) {
                TmdbClient.clearNegativeCaches();
                pendingPostSyncWarmup = true;
                if (moviesExplore != null) moviesExplore.invalidate();
                if (seriesExplore != null) seriesExplore.invalidate();
                if (maxSearchCtrl != null) maxSearchCtrl.onCatalogUpdated();
                loadHomeContent();
                if (activeTab == 2 && moviesExplore != null) moviesExplore.loadIfNeeded();
                else if (activeTab == 3 && seriesExplore != null) seriesExplore.loadIfNeeded();
            }
        }
    };
    private LinearLayout liveNoticeBar;
    private String currentNoticeId = "";
    private final Runnable noticePollTick = new Runnable() {
        @Override public void run() {
            checkExpiryWarning();
            checkVersionAsync();
            handler.postDelayed(this, 600000);
        }
    };
    private final Runnable whatsNewTick = new Runnable() {
        @Override public void run() {
            if (!isFinishing() && !isDestroyed() && startupCurtainDismissed) {
                WhatsNewHelper.maybeShow(MainActivity.this);
            }
        }
    };
    private ImageView ivHeroFavIcon;
    private LinearLayout heroPlayBtn, heroFavBtn, heroDots;
    private final List<CatalogDb.Item> heroItems = new ArrayList<>();
    private int heroIdx = 0;
    private float heroTouchX = 0f, heroTouchY = 0f;
    private boolean heroSwiping = false;
    private final Runnable heroTick = new Runnable() {
        @Override
        public void run() {
            if (activeTab == 0 && heroItems.size() > 1) {
                heroIdx = (heroIdx + 1) % heroItems.size();
                bindHero(heroIdx);
            }
            handler.postDelayed(this, 6500);
        }
    };

    // Ao Vivo — Hub de Categorias + Lista de Canais da Categoria
    private LinearLayout liveCatHubWrap, liveChannelWrap, liveQuickStrip;
    private RecyclerView rvLiveCats, rvLiveChannels;
    private TextView tvLiveCatHeader;
    private EditText etLiveFilter;
    private LiveCategoryAdapter liveCatAdapter;
    private LiveChannelAdapter liveChannelAdapter;
    private final List<CatalogDb.CategoryCount> liveCategories = new ArrayList<>();
    private final List<CatalogDb.Item> liveCategoryChannelsAll = new ArrayList<>();
    private final List<ChannelGrouper.GroupedChannel> liveCategoryChannelsShown = new ArrayList<>();
    private final Map<String, List<String>> liveBucketRawGroups = new LinkedHashMap<>();
    private final List<SportsGuideHelper.Match> todaySportsMatches = new ArrayList<>();
    private LinearLayout liveSportsWrap, liveSportsRow;
    private FrameLayout liveSportsHeroBanner;
    private TextView tvSportsHeroCount;
    private List<String> activeSportsChannelFilter = null;
    private String currentLiveCategory = null;
    private Runnable pendingLiveFilter;
    private final Set<String> liveFavUrls = Collections.synchronizedSet(new HashSet<>());
    private volatile boolean liveFavUrlsLoaded = false;

    // Filmes / Séries — Carrosséis curados por gênero (sem botões de filtro, estilo streaming)
    private final Runnable prewarmSecondaryTabsTask = this::runPrewarmSecondaryTabs;

    private void runPrewarmSecondaryTabs() {
        if (isFinishing() || isDestroyed()) return;
        if (moviesExplore != null) moviesExplore.loadIfNeeded();
        if (seriesExplore != null) seriesExplore.loadIfNeeded();
        if (maxSearchCtrl != null) maxSearchCtrl.prewarmIfNeeded();
    }

    // Downloads Tab (2-Stage Cinema OLED + Download Inteligente)
    private TextView tvDlStorage;
    private LinearLayout dlEmptyBox;
    private RecyclerView rvDownloads;
    private TextView btnCleanDl;
    private DownloadsAdapter dlAdapter;
    private final List<CatalogDb.DownloadRecord> downloadList = new ArrayList<>();
    private FrameLayout dlStageContainer;
    private LinearLayout dlOnboardingView, dlOnboardingTopHdr, dlHubView, dlHubContent, dlSectionHdr;
    private LinearLayout dlMoviesRailWrap, dlSeriesRailWrap;
    private androidx.core.widget.NestedScrollView dlHubScroll;
    private TextView tvDlFreeSpace, tvDlUsedSpace, tvDlExploreBtn;
    private View dlStorageFillView;
    private ImageView ivDlStorageIcon, ivDlOnboardLeft, ivDlOnboardCenter, ivDlOnboardRight;
    private androidx.appcompat.widget.SwitchCompat swSmartDl;
    private RecyclerView rvDlQuickMovies, rvDlQuickSeries;
    private DownloadSuggestionAdapter dlMoviesSugAdapter, dlSeriesSugAdapter;
    private final List<CatalogDb.Item> dlQuickMovies = new ArrayList<>();
    private final List<CatalogDb.Item> dlQuickSeries = new ArrayList<>();
    private final Set<String> dlCompletedUrlSet = new HashSet<>();
    private boolean dlSuggestionsLoaded = false;
    private boolean dlSuggestionsKidsState = false;

    // Search Overlay (acessível de qualquer aba pelo botão Buscar no topo)
    private EditText etSearch;
    private TextView tvSearchHint;
    private LinearLayout searchFilterRow;
    private RecyclerView rvSearchGrid;
    private GridAdapter searchAdapter;
    private final List<CatalogDb.Item> searchItems = new ArrayList<>();
    private final AtomicInteger searchSeq = new AtomicInteger(0);
    private int searchFilterType = -1; // -1=Tudo, 1=Filmes, 2=Séries, 0=Ao Vivo
    private Runnable pendingSearch;
    private MaxSearchController maxSearchCtrl;

    // Bottom Navigation (4 abas em cápsula flutuante estilo Netflix)
    private final LinearLayout[] dockSlots = new LinearLayout[4];
    private final ImageView[] dockIcons = new ImageView[4];
    private final TextView[] dockLabels = new TextView[4];
    private LinearLayout floatingDock;
    private AmbientHeroGlowView homeAmbientBg;
    private LinearLayout homeTopBar, liveTopHdr, liveChTopHdr, downloadsTopHdr, searchTopHdr;
    private LinearLayout searchRecsWrap;
    private RecyclerView rvSearchRecs;
    private final List<CatalogDb.Item> searchRecItems = new ArrayList<>();
    private SearchRecAdapter searchRecAdapter;
    private boolean searchRecsLoaded = false;
    private int cachedTopInset = 0, cachedBottomInset = 0;
    private boolean lastKidsUiState = false;
    private final java.util.List<FrameLayout> topProfileBtns = new java.util.ArrayList<>();
    private final java.util.List<FrameLayout> topSportsBtns = new java.util.ArrayList<>();
    private final java.util.List<LinearLayout> topLiveTvBtns = new java.util.ArrayList<>();

    // Pilula glass "● Ao Vivo" no topo (Modelo 6 aprovado) — zero poluicao na bolha inferior
    private LinearLayout makeTopLiveTvPill() {
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setContentDescription("Canais ao Vivo");
        pill.setPadding(dp(9), dp(4), dp(10), dp(4));

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(Color.parseColor("#5C14171F"));
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), Color.parseColor("#2EFFFFFF"));
        bg.setDither(true);
        pill.setBackground(bg);

        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor("#EF4444"));
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dlp.rightMargin = dp(6);
        pill.addView(dot, dlp);

        ImageView ic = new ImageView(this);
        ic.setImageResource(R.drawable.ic_live_broadcast);
        ic.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(14), dp(14));
        ilp.rightMargin = dp(5);
        pill.addView(ic, ilp);

        TextView tv = new TextView(this);
        tv.setText("Ao Vivo");
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(11.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setSingleLine(true);
        pill.addView(tv);

        pill.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == android.view.MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(85).start();
            } else if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
            }
            return false;
        });
        pill.setOnClickListener(v -> {
            if (ProfileManager.isKidsMode(this)) {
                applyKidsUiState();
                return;
            }
            LiveTvHubActivity.open(this);
            overridePendingTransition(R.anim.cinema_fade_in, R.anim.cinema_fade_out);
        });
        pill.setVisibility(ProfileManager.isKidsMode(this) ? View.GONE : View.VISIBLE);
        topLiveTvBtns.add(pill);
        return pill;
    }

    private FrameLayout makeTopSportsBtn() {
        FrameLayout btn = new FrameLayout(this);
        btn.setContentDescription("Central de Esportes");
        ImageView ic = new ImageView(this);
        ic.setImageResource(R.drawable.ic_nav_sports_modern);
        ic.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        btn.addView(ic, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));

        View liveDot = new View(this);
        liveDot.setTag("sports_live_dot");
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor("#EF4444"));
        dotBg.setStroke(dp(1), Color.BLACK);
        liveDot.setBackground(dotBg);
        liveDot.setVisibility(View.GONE);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(7), dp(7), Gravity.TOP | Gravity.END);
        dlp.setMargins(0, dp(7), dp(7), 0);
        btn.addView(liveDot, dlp);

        btn.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == android.view.MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.90f).scaleY(0.90f).setDuration(85).start();
            } else if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
            }
            return false;
        });
        btn.setOnClickListener(v -> {
            if (ProfileManager.isKidsMode(this)) {
                applyKidsUiState();
                return;
            }
            openSportsHub(0);
        });
        btn.setVisibility(ProfileManager.isKidsMode(this) ? View.GONE : View.VISIBLE);
        topSportsBtns.add(btn);
        return btn;
    }

    private void refreshTopSportsBadges() {
        boolean kids = ProfileManager.isKidsMode(this);
        int liveCnt = kids ? 0 : SportsGuideHelper.getCachedLiveCount();
        for (FrameLayout btn : topSportsBtns) {
            btn.setVisibility(kids ? View.GONE : View.VISIBLE);
            View dot = btn.findViewWithTag("sports_live_dot");
            if (dot != null) dot.setVisibility(liveCnt > 0 ? View.VISIBLE : View.GONE);
        }
        for (LinearLayout pill : topLiveTvBtns) {
            pill.setVisibility(kids ? View.GONE : View.VISIBLE);
        }
    }

    private FrameLayout makeTopProfileBtn() {
        FrameLayout btn = new FrameLayout(this);
        btn.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        btn.setClipToOutline(true);
        btn.setOnClickListener(v -> ProfileSheetHelper.show(this));
        topProfileBtns.add(btn);
        bindProfileBtn(btn, ProfileManager.getActiveDisplayProfile(this));
        return btn;
    }

    private void bindProfileBtn(FrameLayout btn, ProfileManager.Profile ap) {
        if (btn == null) return;
        btn.removeAllViews();
        if (ap != null) {
            btn.setBackground(null);
            ProfilePickerHelper.AvatarCrestView av = new ProfilePickerHelper.AvatarCrestView(this, ap.color, ap.name, ap.avatar);
            av.setScaleX(1.08f);
            av.setScaleY(1.08f);
            btn.addView(av, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        } else {
            btn.setBackgroundResource(R.drawable.bg_avatar);
            ImageView ic = new ImageView(this);
            ic.setImageResource(R.drawable.ic_profile);
            btn.addView(ic, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        }
    }

    public void openDownloadsFromProfile() {
        selectTab(4);
    }

    public void refreshTopProfileAvatars() {
        ProfileManager.Profile ap = ProfileManager.getActiveDisplayProfile(this);
        for (FrameLayout btn : topProfileBtns) {
            bindProfileBtn(btn, ap);
        }
        applyKidsUiState();
    }

    private void applyKidsUiState() {
        boolean kids = ProfileManager.isKidsMode(this);
        refreshTopSportsBadges();
        if (!kids) {
            SportsGuideHelper.prewarmAsync(getApplicationContext());
            handler.postDelayed(this::refreshTopSportsBadges, 2500);
        }
        if (kids != lastKidsUiState) {
            lastKidsUiState = kids;
            if (moviesExplore != null) moviesExplore.invalidate();
            if (seriesExplore != null) seriesExplore.invalidate();
            searchRecsLoaded = false;
            if (kids && searchFilterType == 0) searchFilterType = -1;
            if (maxSearchCtrl != null) maxSearchCtrl.onKidsModeChanged();
        }
        if (tvHeroKicker != null) tvHeroKicker.setTextColor(Color.parseColor(kids ? "#38BDF8" : "#E8BC66"));
        if (kids && activeTab == 1) {
            selectTab(0);
        } else {
            updateDockVisuals();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiScale.applyTabletOrientation(this);
        getWindow().setFormat(PixelFormat.RGBA_8888);
        enableEdgeToEdge();
        savePendingPairDeepLink(getIntent());
        if (!ApiClient.prefs(this).getBoolean("catalog_ready", false)) {
            startActivity(new Intent(this, SetupActivity.class));
            finish();
            return;
        }
        if (savedInstanceState != null) {
            profilePickedThisSession = savedInstanceState.getBoolean("profile_picked", false);
        }
        buildUi();
        if (!ProfileManager.getDisplayProfiles(this).isEmpty()) {
            ProfilePickerHelper.warmupBanners(this);
        }
        checkExpiryWarning();
        CatalogSyncManager.schedulePeriodicWifiSync(this);
        CatalogSyncManager.addListener(catalogSyncListener);
        if (CatalogSyncManager.isSyncing()) {
            catalogSyncListener.onCatalogSyncProgress(CatalogSyncManager.getLastPercent(), CatalogSyncManager.getLastStage());
        }
        checkVersionAsync();
        checkMobileUpdateAsync();
        loadHomeContent();
        handlePairDeepLink(getIntent());
        CloudSyncHelper.pullAsync(this, () -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            loadHomeContent();
            if (startupCurtainDismissed) maybeShowProfilePicker();
            else if (!ProfileManager.getDisplayProfiles(this).isEmpty()) ProfilePickerHelper.warmupBanners(this);
        }));
        int startTab = getIntent() != null ? getIntent().getIntExtra("open_tab", 0) : 0;
        selectTab(startTab >= 0 && startTab <= 4 ? startTab : 0);
    }


    private void savePendingPairDeepLink(Intent intent) {
        if (intent == null) return;
        Uri uri = intent.getData();
        if (uri != null && "surubim".equals(uri.getScheme()) && "vincular".equals(uri.getHost())) {
            String rawCode = uri.getQueryParameter("code");
            String code = rawCode == null ? "" : rawCode.replaceAll("[^0-9A-Za-z]", "").toUpperCase();
            if (!code.isEmpty()) {
                // fluxo antigo na nuvem substituido por Wi-Fi Local
            }
            intent.setData(null);
        }
    }

    private void handlePairDeepLink(Intent intent) {
        if (intent != null && intent.getData() != null) {
            intent.setData(null);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handlePairDeepLink(intent);
        if (intent != null && intent.hasExtra("open_tab")) {
            int tab = intent.getIntExtra("open_tab", 0);
            if (tab >= 0 && tab <= 4) {
                selectTab(tab);
                if (tab == 4) refreshDownloads();
            }
        }
    }

    private String lastActiveProfileId = null;

    @Override
    protected void onResume() {
        super.onResume();
        if (sessionEnding) return;
        if (ApiClient.prefs(this).getString("token", "").isEmpty()) {
            Intent i = new Intent(this, LoginActivity.class);
            i.putExtra("force_login", true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            finish();
            return;
        }
        String curPid = ProfileManager.getActiveProfileId(this);
        if (lastActiveProfileId == null) {
            lastActiveProfileId = curPid;
        } else if (curPid != null && !curPid.equals(lastActiveProfileId)) {
            lastActiveProfileId = curPid;
            recreate();
            return;
        }
        if (SettingsActivity.pendingOpenDownloads) {
            SettingsActivity.pendingOpenDownloads = false;
            openDownloadsFromProfile();
        }
        DownloadManagerHelper.get(this).addListener(this);
        handler.removeCallbacks(heroTick);
        handler.removeCallbacks(noticePollTick);
        handler.postDelayed(heroTick, 6500);
        handler.postDelayed(noticePollTick, 600000);
        if (activeTab == 4) refreshDownloads();
        refreshTopProfileAvatars();
        if (System.currentTimeMillis() - lastVersionCheckMs > 15000L) {
            checkVersionAsync();
        }
        handler.removeCallbacks(whatsNewTick);
        handler.postDelayed(whatsNewTick, 1400L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        DownloadManagerHelper.get(this).removeListener(this);
        handler.removeCallbacks(heroTick);
        handler.removeCallbacks(noticePollTick);
        handler.removeCallbacks(whatsNewTick);
        if (pendingLiveFilter != null) handler.removeCallbacks(pendingLiveFilter);
    }

    @Override
    protected void onDestroy() {
        CatalogSyncManager.removeListener(catalogSyncListener);
        if (maxSearchCtrl != null) maxSearchCtrl.destroy();
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onBackPressed() {
        if (sessionEnding) return;
        if (activeTab == 5) {
            if (maxSearchCtrl != null && maxSearchCtrl.handleBackPress()) return;
            closeSearchOverlay();
            return;
        }
        if (activeTab == 1 && currentLiveCategory != null) {
            showLiveCategoryHub();
            return;
        }
        if (activeTab != 0) {
            selectTab(0);
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void onDownloadUpdated(CatalogDb.DownloadRecord record) {
        if (activeTab != 4 || isFinishing() || isDestroyed()) return;
        if (record != null && record.url != null && record.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
            for (int i = 0; i < downloadList.size(); i++) {
                CatalogDb.DownloadRecord cur = downloadList.get(i);
                if (cur != null && record.url.equals(cur.url) && cur.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
                    downloadList.set(i, record);
                    dlAdapter.notifyItemChanged(i, "progress");
                    return;
                }
            }
        }
        refreshDownloads();
    }

    private static final Pattern CAT_PREFIX_RE = Pattern.compile("(?i)^(?:canais|canal|filmes|filme|s[eé]ries|s[eé]rie|tv|ao\\s+vivo)\\s*(?:[|\\-–—:•·/]+\\s*)+");

    private static String cleanGroup(String raw) {
        if (raw == null) return "";
        String c = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        String stripped = CAT_PREFIX_RE.matcher(c).replaceFirst("").trim();
        if (!stripped.isEmpty()) c = stripped;
        c = LEAD_DOTS.matcher(c).replaceFirst("").trim();
        return c.isEmpty() ? raw.trim() : c;
    }

    private void buildUi() {
        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(Color.parseColor("#07090E"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 1. Início
        homeWrap = buildHomeView();
        content.addView(homeWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Ao Vivo (Hub de Categorias + Lista de Canais)
        liveWrap = buildLiveView();
        liveWrap.setVisibility(View.GONE);
        content.addView(liveWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 3. Filmes e Séries (instâncias persistentes independentes — troca instantânea sem recarregar)
        moviesExplore = new ExploreTabHolder(1);
        moviesExplore.root.setVisibility(View.GONE);
        content.addView(moviesExplore.root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        seriesExplore = new ExploreTabHolder(2);
        seriesExplore.root.setVisibility(View.GONE);
        content.addView(seriesExplore.root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 4. Downloads
        downloadsWrap = buildDownloadsView();
        downloadsWrap.setVisibility(View.GONE);
        content.addView(downloadsWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 5. Busca Nativa (Aba 5 — mantém o menu inferior flutuante visível igual Netflix)
        searchOverlay = buildSearchOverlay();
        searchOverlay.setVisibility(View.GONE);
        content.addView(searchOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        outer.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 6. Menu Inferior Flutuante Estilo Netflix (4 abas: Início, Filmes, Séries, Buscar)
        floatingDock = new LinearLayout(this);
        floatingDock.setOrientation(LinearLayout.HORIZONTAL);
        floatingDock.setGravity(Gravity.CENTER_VERTICAL);
        floatingDock.setBackgroundResource(R.drawable.bg_netflix_dock);
        floatingDock.setElevation(dp(14));
        floatingDock.setPadding(dp(5), dp(5), dp(5), dp(5));

        int[] dockIcRes = {
                R.drawable.ic_nav_home_modern,
                R.drawable.ic_nav_movies_modern,
                R.drawable.ic_nav_series_modern,
                R.drawable.ic_nav_search_modern
        };
        String[] dockTxt = {"Início", "Filmes", "Séries", "Buscar"};
        for (int i = 0; i < 4; i++) {
            final int slotIdx = i;
            LinearLayout slot = new LinearLayout(this);
            slot.setOrientation(LinearLayout.VERTICAL);
            slot.setGravity(Gravity.CENTER);
            slot.setPadding(dp(4), dp(4), dp(4), dp(4));
            slot.setOnClickListener(v -> {
                v.animate().cancel();
                v.setScaleX(0.92f);
                v.setScaleY(0.92f);
                v.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
                if (slotIdx == 0) selectTab(0);
                else if (slotIdx == 1) selectTab(2);
                else if (slotIdx == 2) selectTab(3);
                else selectTab(5);
            });

            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageResource(dockIcRes[i]);
            slot.addView(iv, new LinearLayout.LayoutParams(dp(27), dp(27)));

            TextView tv = new TextView(this);
            tv.setText(dockTxt[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(10.5f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(2);
            slot.addView(tv, tlp);

            dockSlots[i] = slot;
            dockIcons[i] = iv;
            dockLabels[i] = tv;
            floatingDock.addView(slot, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }

        int dockW = UiScale.maxDockWidthPx(this);
        FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                dockW, dp(64), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        if (!UiScale.isTablet(this)) {
            dockLp.leftMargin = dp(20);
            dockLp.rightMargin = dp(20);
        }
        dockLp.bottomMargin = dp(14) + cachedBottomInset;
        outer.addView(floatingDock, dockLp);

        // 7. Cortina cinematográfica de abertura (esconde totalmente qualquer carregamento inicial)
        startupShownAt = System.currentTimeMillis();
        startupCurtain = buildStartupCurtain();
        startupCurtain.setElevation(dp(32));
        outer.addView(startupCurtain, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        handler.postDelayed(this::dismissStartupCurtain, 11500);

        cachedTopInset = getStatusBarHeightFallback();
        cachedBottomInset = getNavBarHeightFallback();
        applySystemInsets(cachedTopInset, cachedBottomInset);
        outer.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bot = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                top = sys.top;
                bot = sys.bottom;
            }
            if (top != cachedTopInset || bot != cachedBottomInset) {
                cachedTopInset = top;
                cachedBottomInset = bot;
                applySystemInsets(top, bot);
            }
            return insets;
        });
        setContentView(outer);
    }

    private FrameLayout makeTopCircleBtn(int iconRes, View.OnClickListener onClick) {
        FrameLayout btn = new FrameLayout(this);
        btn.setBackgroundResource(R.drawable.bg_glass_btn);
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        btn.addView(iv, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        btn.setOnClickListener(onClick);
        return btn;
    }

    // ==================== 1. INÍCIO (ESTILO NETFLIX EDGE-TO-EDGE + TOPO STICKY SUAVE) ====================
    private FrameLayout buildHomeView() {
        FrameLayout container = new FrameLayout(this);

        homeScroll = new ScrollView(this);
        homeScroll.setVerticalScrollBarEnabled(false);
        container.addView(homeScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout homeCanvas = new FrameLayout(this);
        homeScroll.addView(homeCanvas, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Aura ambiente localizada estilo Netflix (zero pixelização, zero banding, concentrada atrás do Hero)
        homeAmbientBg = new AmbientHeroGlowView(this);
        homeAmbientBg.setGlowColor(Color.parseColor("#1B2D45"), false);
        homeCanvas.addView(homeAmbientBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(520), Gravity.TOP));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        homeCanvas.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Espaçador do topo para o Hero Card nascer logo abaixo da barra fixa (sem filtros no topo)
        homeTopSpacer = new View(this);
        col.addView(homeTopSpacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(66)));

        // Barra superior Sticky Edge-to-Edge com transição suave ao rolar (transparente -> escuro translúcido)
        LinearLayout topOverlayWrap = new LinearLayout(this);
        topOverlayWrap.setOrientation(LinearLayout.VERTICAL);
        topOverlayWrap.setElevation(dp(8));

        homeTopBar = new LinearLayout(this);
        homeTopBar.setOrientation(LinearLayout.HORIZONTAL);
        homeTopBar.setGravity(Gravity.CENTER_VERTICAL);
        homeTopBar.setPadding(dp(16), dp(12), dp(16), dp(10));
        homeTopBar.setBackgroundColor(Color.TRANSPARENT);

        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.logo_mark);
        mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        homeTopBar.addView(mark, new LinearLayout.LayoutParams(dp(34), dp(34)));

        TextView tvBrandTitle = new TextView(this);
        tvBrandTitle.setText("Início");
        tvBrandTitle.setTextColor(Color.WHITE);
        tvBrandTitle.setTextSize(21);
        tvBrandTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvBrandTitle.setPadding(dp(10), 0, 0, 0);
        homeTopBar.addView(tvBrandTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout livePill = makeTopLiveTvPill();
        LinearLayout.LayoutParams lplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(29));
        lplp.rightMargin = dp(6);
        homeTopBar.addView(livePill, lplp);

        FrameLayout spBtn = makeTopSportsBtn();
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(dp(38), dp(38));
        splp.rightMargin = dp(2);
        homeTopBar.addView(spBtn, splp);

        FrameLayout dlBtn = new FrameLayout(this);
        dlBtn.setOnClickListener(v -> selectTab(4));
        ImageView icDl = new ImageView(this);
        icDl.setImageResource(R.drawable.ic_download);
        icDl.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        dlBtn.addView(icDl, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        LinearLayout.LayoutParams dllp = new LinearLayout.LayoutParams(dp(40), dp(40));
        dllp.rightMargin = dp(8);
        homeTopBar.addView(dlBtn, dllp);

        FrameLayout avatarBtn = makeTopProfileBtn();
        homeTopBar.addView(avatarBtn, new LinearLayout.LayoutParams(dp(28), dp(28)));
        topOverlayWrap.addView(homeTopBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        homeTopDivider = new View(this);
        homeTopDivider.setBackgroundColor(Color.parseColor("#24FFFFFF"));
        homeTopDivider.setAlpha(0f);
        topOverlayWrap.addView(homeTopDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        container.addView(topOverlayWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Transição suave da barra superior e paralaxe leve do fundo ao rolar (60fps)
        homeScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (homeScroll == null || homeTopBar == null) return;
            int sy = homeScroll.getScrollY();
            float t = Math.min(1f, Math.max(0f, sy / (float) Math.max(1, dp(130))));
            int alpha = Math.round(t * 232f);
            homeTopBar.setBackgroundColor(Color.argb(alpha, 7, 9, 14));
            if (homeTopDivider != null) homeTopDivider.setAlpha(t * 0.85f);
            if (homeAmbientBg != null) {
                homeAmbientBg.setTranslationY(sy * 0.28f);
                homeAmbientBg.setAlpha(1f - t * 0.42f);
            }
        });

        // Hero Card Emoldurado HD (estilo Netflix) com Crossfade e Swipe
        FrameLayout hero = new FrameLayout(this);
        hero.setBackgroundResource(R.drawable.bg_netflix_hero_card);
        hero.setClipToOutline(true);
        hero.setElevation(dp(8));

        ivHeroBack = new ImageView(this);
        ivHeroBack.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivHeroBack.setBackgroundColor(Color.parseColor("#0D121D"));
        hero.addView(ivHeroBack, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ivHeroFront = new ImageView(this);
        ivHeroFront.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(ivHeroFront, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View botFade = new View(this);
        botFade.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.parseColor("#6607090E"), Color.parseColor("#DB07090E"), Color.parseColor("#F507090E")}));
        hero.addView(botFade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260), Gravity.BOTTOM));

        // Mini marca S no canto superior esquerdo do card (assinatura visual)
        ImageView cardMark = new ImageView(this);
        cardMark.setImageResource(R.drawable.logo_mark);
        cardMark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams cmlp = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.START);
        cmlp.setMargins(dp(14), dp(14), 0, 0);
        hero.addView(cardMark, cmlp);

        // Informações centralizadas + 2 botões largos empilhados (estilo Netflix)
        LinearLayout heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setGravity(Gravity.CENTER_HORIZONTAL);
        heroInfo.setPadding(dp(16), 0, dp(16), dp(16));

        // Kicker e sinopse ocultos para visual limpo estilo Netflix (apenas logo oficial + 1 linha de metadados)
        tvHeroKicker = new TextView(this);
        tvHeroKicker.setVisibility(View.GONE);
        heroInfo.addView(tvHeroKicker);

        ivHeroLogo = new ImageView(this);
        ivHeroLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivHeroLogo.setAdjustViewBounds(true);
        ivHeroLogo.setVisibility(View.GONE);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(250), dp(82));
        logoLp.bottomMargin = dp(8);
        heroInfo.addView(ivHeroLogo, logoLp);

        tvHeroTitle = new TextView(this);
        tvHeroTitle.setText("");
        tvHeroTitle.setTextColor(Color.WHITE);
        tvHeroTitle.setTextSize(28);
        tvHeroTitle.setMaxLines(2);
        tvHeroTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroTitle.setGravity(Gravity.CENTER);
        tvHeroTitle.setShadowLayer(10f, 0f, 2f, Color.parseColor("#DD000000"));
        tvHeroTitle.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        tvHeroTitle.setPadding(dp(8), dp(2), dp(8), dp(6));
        heroInfo.addView(tvHeroTitle);

        tvHeroMeta = new TextView(this);
        tvHeroMeta.setTextColor(Color.parseColor("#E6ECF7"));
        tvHeroMeta.setTextSize(13f);
        tvHeroMeta.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvHeroMeta.setGravity(Gravity.CENTER);
        tvHeroMeta.setPadding(0, 0, 0, dp(14));
        heroInfo.addView(tvHeroMeta);

        tvHeroOver = new TextView(this);
        tvHeroOver.setVisibility(View.GONE);
        heroInfo.addView(tvHeroOver);

        heroPlayBtn = new LinearLayout(this);
        heroPlayBtn.setOrientation(LinearLayout.HORIZONTAL);
        heroPlayBtn.setGravity(Gravity.CENTER);
        heroPlayBtn.setBackgroundResource(R.drawable.bg_netflix_btn_primary);
        ImageView icP = new ImageView(this);
        icP.setImageResource(R.drawable.ic_play_dark);
        heroPlayBtn.addView(icP, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView tvP = new TextView(this);
        tvP.setText("Assistir");
        tvP.setTextColor(Color.parseColor("#0D1017"));
        tvP.setTextSize(14.5f);
        tvP.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvP.setPadding(dp(8), 0, 0, 0);
        heroPlayBtn.addView(tvP);
        heroInfo.addView(heroPlayBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        heroFavBtn = new LinearLayout(this);
        heroFavBtn.setOrientation(LinearLayout.HORIZONTAL);
        heroFavBtn.setGravity(Gravity.CENTER);
        heroFavBtn.setBackgroundResource(R.drawable.bg_netflix_btn_secondary);
        ivHeroFavIcon = new ImageView(this);
        ivHeroFavIcon.setImageResource(R.drawable.ic_plus);
        heroFavBtn.addView(ivHeroFavIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));
        tvHeroFavLabel = new TextView(this);
        tvHeroFavLabel.setText("Minha lista");
        tvHeroFavLabel.setTextColor(Color.WHITE);
        tvHeroFavLabel.setTextSize(14f);
        tvHeroFavLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroFavLabel.setPadding(dp(8), 0, 0, 0);
        heroFavBtn.addView(tvHeroFavLabel);
        LinearLayout.LayoutParams hflp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        hflp.topMargin = dp(10);
        heroInfo.addView(heroFavBtn, hflp);

        hero.addView(heroInfo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // Gesto fluido de arrastar com o dedo (avançar e voltar banners sem conflito com ScrollView)
        hero.setClickable(true);
        hero.setOnTouchListener((v, ev) -> {
            if (heroItems.size() <= 1) return false;
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                heroTouchX = ev.getX();
                heroTouchY = ev.getY();
                heroSwiping = false;
                return true;
            } else if (act == MotionEvent.ACTION_MOVE) {
                float dx = ev.getX() - heroTouchX;
                float dy = ev.getY() - heroTouchY;
                if (!heroSwiping && Math.abs(dx) > dp(12) && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                    heroSwiping = true;
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                }
                return heroSwiping;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
                float dx = ev.getX() - heroTouchX;
                if (heroSwiping && Math.abs(dx) > dp(36)) {
                    heroIdx = (dx < 0)
                            ? (heroIdx + 1) % heroItems.size()
                            : (heroIdx - 1 + heroItems.size()) % heroItems.size();
                    bindHero(heroIdx);
                    handler.removeCallbacks(heroTick);
                    handler.postDelayed(heroTick, 6500);
                    heroSwiping = false;
                    return true;
                }
                heroSwiping = false;
            }
            return false;
        });

        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(465));
        heroLp.setMargins(dp(16), 0, dp(16), 0);
        col.addView(hero, heroLp);

        heroDots = new LinearLayout(this);
        heroDots.setOrientation(LinearLayout.HORIZONTAL);
        heroDots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hdlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdlp.topMargin = dp(12);
        hdlp.bottomMargin = dp(4);
        col.addView(heroDots, hdlp);

        // Banner de Avisos ao Vivo enviados pelo Painel Admin
        liveNoticeBar = new LinearLayout(this);
        liveNoticeBar.setOrientation(LinearLayout.HORIZONTAL);
        liveNoticeBar.setGravity(Gravity.CENTER_VERTICAL);
        liveNoticeBar.setBackgroundResource(R.drawable.bg_glass_card);
        liveNoticeBar.setPadding(dp(14), dp(12), dp(10), dp(12));
        liveNoticeBar.setVisibility(View.GONE);

        ImageView icInfo = new ImageView(this);
        icInfo.setImageResource(R.drawable.ic_info);
        icInfo.setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams iilp = new LinearLayout.LayoutParams(dp(20), dp(20));
        iilp.rightMargin = dp(10);
        liveNoticeBar.addView(icInfo, iilp);

        tvLiveNoticeText = new TextView(this);
        tvLiveNoticeText.setTextColor(Color.parseColor("#F5F7FA"));
        tvLiveNoticeText.setTextSize(13);
        tvLiveNoticeText.setLineSpacing(dp(2), 1f);
        liveNoticeBar.addView(tvLiveNoticeText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton closeNtc = new ImageButton(this);
        closeNtc.setImageResource(R.drawable.ic_close);
        closeNtc.setColorFilter(Color.parseColor("#8A94A8"), PorterDuff.Mode.SRC_IN);
        closeNtc.setBackgroundColor(Color.TRANSPARENT);
        closeNtc.setScaleType(ImageView.ScaleType.CENTER);
        closeNtc.setOnClickListener(v -> {
            liveNoticeBar.setVisibility(View.GONE);
            if (!currentNoticeId.isEmpty()) {
                ApiClient.prefs(this).edit().putString("notice_seen_id", currentNoticeId).apply();
            }
        });
        liveNoticeBar.addView(closeNtc, new LinearLayout.LayoutParams(dp(32), dp(32)));

        LinearLayout.LayoutParams lnlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lnlp.setMargins(dp(16), dp(8), dp(16), dp(6));
        col.addView(liveNoticeBar, lnlp);

        // Aviso discreto de sincronização / expiração
        tvHomeNotice = new TextView(this);
        tvHomeNotice.setTextColor(Color.parseColor("#E5B853"));
        tvHomeNotice.setBackgroundResource(R.drawable.bg_glass_btn);
        tvHomeNotice.setTextSize(12);
        tvHomeNotice.setGravity(Gravity.CENTER);
        tvHomeNotice.setPadding(dp(14), dp(10), dp(14), dp(10));
        tvHomeNotice.setVisibility(View.GONE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(dp(16), dp(6), dp(16), dp(6));
        col.addView(tvHomeNotice, nlp);

        // Card moderno SURUBIM Cinema OLED de Atualização do App
        homeUpdateCard = new LinearLayout(this);
        homeUpdateCard.setOrientation(LinearLayout.HORIZONTAL);
        homeUpdateCard.setGravity(Gravity.CENTER_VERTICAL);
        homeUpdateCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        GradientDrawable updBg = new GradientDrawable();
        updBg.setColor(Color.parseColor("#11131A"));
        updBg.setCornerRadius(dp(16));
        updBg.setStroke(dp(1), Color.parseColor("#33E5B853"));
        homeUpdateCard.setBackground(updBg);
        homeUpdateCard.setVisibility(View.GONE);

        FrameLayout updIconCircle = new FrameLayout(this);
        GradientDrawable updIcBg = new GradientDrawable();
        updIcBg.setShape(GradientDrawable.OVAL);
        updIcBg.setColor(Color.parseColor("#1FE5B853"));
        updIcBg.setStroke(dp(1), Color.parseColor("#45E5B853"));
        updIconCircle.setBackground(updIcBg);
        ImageView ivUpdIc = new ImageView(this);
        ivUpdIc.setImageResource(R.drawable.ic_download);
        ivUpdIc.setColorFilter(Color.parseColor("#E5B853"), PorterDuff.Mode.SRC_IN);
        updIconCircle.addView(ivUpdIc, new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER));
        LinearLayout.LayoutParams uiclp = new LinearLayout.LayoutParams(dp(36), dp(36));
        uiclp.rightMargin = dp(12);
        homeUpdateCard.addView(updIconCircle, uiclp);

        LinearLayout updTextCol = new LinearLayout(this);
        updTextCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout updTitleRow = new LinearLayout(this);
        updTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        updTitleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvUpdTitle = new TextView(this);
        tvUpdTitle.setText("Atualização disponível");
        tvUpdTitle.setTextColor(Color.WHITE);
        tvUpdTitle.setTextSize(13.5f);
        tvUpdTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        updTitleRow.addView(tvUpdTitle);

        tvUpdateVerTag = new TextView(this);
        tvUpdateVerTag.setText("v2.9");
        tvUpdateVerTag.setTextColor(Color.parseColor("#E5B853"));
        tvUpdateVerTag.setTextSize(10.5f);
        tvUpdateVerTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvUpdateVerTag.setPadding(dp(7), dp(2), dp(7), dp(2));
        GradientDrawable verTagBg = new GradientDrawable();
        verTagBg.setColor(Color.parseColor("#1FE5B853"));
        verTagBg.setCornerRadius(dp(8));
        tvUpdateVerTag.setBackground(verTagBg);
        LinearLayout.LayoutParams vtlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vtlp.leftMargin = dp(7);
        updTitleRow.addView(tvUpdateVerTag, vtlp);
        updTextCol.addView(updTitleRow);

        TextView tvUpdSub = new TextView(this);
        tvUpdSub.setText("Novidades e melhorias prontas para instalar");
        tvUpdSub.setTextColor(Color.parseColor("#8E98AB"));
        tvUpdSub.setTextSize(11.5f);
        tvUpdSub.setSingleLine(true);
        tvUpdSub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams uslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uslp.topMargin = dp(2);
        updTextCol.addView(tvUpdSub, uslp);

        LinearLayout.LayoutParams utclp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        utclp.rightMargin = dp(10);
        homeUpdateCard.addView(updTextCol, utclp);

        TextView btnUpdCta = new TextView(this);
        btnUpdCta.setText("Atualizar");
        btnUpdCta.setGravity(Gravity.CENTER);
        btnUpdCta.setTextColor(Color.parseColor("#0A0B0F"));
        btnUpdCta.setTextSize(12);
        btnUpdCta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnUpdCta.setPadding(dp(14), 0, dp(14), 0);
        GradientDrawable uCtaBg = new GradientDrawable();
        uCtaBg.setColor(Color.parseColor("#E5B853"));
        uCtaBg.setCornerRadius(dp(18));
        btnUpdCta.setBackground(uCtaBg);
        homeUpdateCard.addView(btnUpdCta, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));

        LinearLayout.LayoutParams ucardLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ucardLp.setMargins(dp(16), dp(8), dp(16), dp(8));
        col.addView(homeUpdateCard, ucardLp);

        homeRailsBox = new LinearLayout(this);
        homeRailsBox.setOrientation(LinearLayout.VERTICAL);
        homeRailsBox.setPadding(0, dp(4), 0, dp(24));
        col.addView(homeRailsBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return container;
    }

    private void loadHomeContent() {
        refreshTopProfileAvatars();
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            db.purgeBlockedContentOnce(this);
            final boolean kidsMode = ProfileManager.isKidsMode(this);
            List<CatalogDb.Item> cont = filterAdultItems(db.getContinueAll(12));
            List<CatalogDb.Item> favs = filterAdultItems(db.getFavoritesByType(1));
            favs.addAll(filterAdultItems(db.getFavoritesByType(2)));
            List<CatalogDb.Item> movies;
            List<CatalogDb.Item> series;
            if (kidsMode) {
                movies = collectKidsPool(db, 1, 24);
                series = collectKidsPool(db, 2, 24);
            } else {
                movies = filterAdultItems(db.queryPage(1, "Todos", 18, 0));
                series = filterAdultItems(db.queryPage(2, "Todos", 18, 0));
            }
            List<CatalogDb.Item> live = kidsMode ? new ArrayList<>() : filterAdultItems(db.queryPage(0, "Todos", 16, 0));

            List<String> topMovieNames = TmdbClient.fetchTrendingTitlesSync(this, 1);
            List<String> topSeriesNames = TmdbClient.fetchTrendingTitlesSync(this, 2);

            List<CatalogDb.Item> top10Movies = matchCatalogTop10(db, 1, topMovieNames, movies);
            List<CatalogDb.Item> top10Series = matchCatalogTop10(db, 2, topSeriesNames, series);

            movies = dedupByDisplayName(movies);
            series = dedupByDisplayName(series);

            List<CatalogDb.Item> heroes = new ArrayList<>();
            for (int i = 0; i < Math.min(3, top10Movies.size()); i++) heroes.add(top10Movies.get(i));
            for (int i = 0; i < Math.min(3, top10Series.size()); i++) heroes.add(top10Series.get(i));
            if (heroes.isEmpty()) {
                for (int i = 0; i < Math.min(5, movies.size()); i++) heroes.add(movies.get(i));
            }

            List<CatalogDb.Item> priorityCards = new ArrayList<>();
            List<CatalogDb.Item> deferredCards = new ArrayList<>();
            collectPrewarmSplit(cont, 4, priorityCards, deferredCards);
            collectPrewarmSplit(top10Movies, 5, priorityCards, deferredCards);
            collectPrewarmSplit(top10Series, 5, priorityCards, deferredCards);
            collectPrewarmSplit(movies, 4, priorityCards, deferredCards);
            collectPrewarmSplit(series, 4, priorityCards, deferredCards);
            collectPrewarmSplit(favs, 0, priorityCards, deferredCards);

            // Pré-aquecimento estratégico na entrada e após atualização automática (garante banners TMDB 100% preenchidos)
            boolean fullWarm = !startupCurtainDismissed || pendingPostSyncWarmup;
            pendingPostSyncWarmup = false;
            TmdbClient.prewarmHomeSync(this, heroes, priorityCards, deferredCards, fullWarm ? 4500L : 1800L);
            TmdbClient.prewarmTop10Sync(this, top10Movies, top10Series, 3, fullWarm ? 2400L : 1200L);
            TmdbClient.prewarmTop10RemainingAsync(this, top10Movies, top10Series, 3);

            final List<CatalogDb.Item> finalMovies = movies;
            final List<CatalogDb.Item> finalSeries = series;

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                heroItems.clear();
                heroItems.addAll(heroes);
                heroIdx = 0;
                startupRailsReady = true;
                if (!heroItems.isEmpty()) bindHero(0); else { startupHeroReady = true; maybeDismissStartupCurtain(); }

                        homeRailsBox.removeAllViews();
                if (!cont.isEmpty()) addPosterRail("Continuar assistindo", cont, false);
                if (!top10Movies.isEmpty()) addPosterRail(kidsMode ? "Top 10 Filmes Kids" : "Top 10 Filmes em Alta", top10Movies, true);
                if (!finalMovies.isEmpty()) addPosterRail(kidsMode ? "Filmes Kids" : "Filmes em Destaque", finalMovies, false);
                if (!top10Series.isEmpty()) addPosterRail(kidsMode ? "Top 10 Séries Kids" : "Top 10 Séries em Alta", top10Series, true);
                if (!finalSeries.isEmpty()) addPosterRail(kidsMode ? "Séries Kids" : "Séries em Destaque", finalSeries, false);
                if (!favs.isEmpty()) addPosterRail("Minha Lista", favs, false);
                if (!kidsMode) addTodayGamesHomeRail();
                handler.removeCallbacks(prewarmSecondaryTabsTask);
                handler.postDelayed(prewarmSecondaryTabsTask, 850L);
            });
        });
    }

    private static List<CatalogDb.Item> dedupByDisplayName(List<CatalogDb.Item> src) {
        List<CatalogDb.Item> out = new ArrayList<>();
        if (src == null) return out;
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (CatalogDb.Item it : src) {
            if (it == null) continue;
            String raw = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
            String key = raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)", "").replaceAll("[^a-z0-9]+", " ").trim();
            if (key.isEmpty() || seen.add(key)) out.add(it);
        }
        return out;
    }

    private static void collectPrewarmSplit(List<CatalogDb.Item> src, int prioCount,
                                            List<CatalogDb.Item> prioOut, List<CatalogDb.Item> defOut) {
        if (src == null) return;
        for (int i = 0; i < src.size(); i++) {
            CatalogDb.Item it = src.get(i);
            if (it == null || it.type == 0) continue;
            if (i < prioCount) prioOut.add(it);
            else defOut.add(it);
        }
    }

    private List<CatalogDb.Item> collectKidsPool(CatalogDb db, int type, int target) {
        List<CatalogDb.Item> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        List<String> groups = db.getGroups(type);
        for (String g : groups) {
            if (out.size() >= target) break;
            if (!KidsContentFilter.isKidsGroupAllowed(g)) continue;
            for (CatalogDb.Item it : KidsContentFilter.filterList(this, db.queryPage(type, g, 16, 0))) {
                String k = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                if (k != null && !seen.contains(k)) { seen.add(k); out.add(it); }
                if (out.size() >= target) break;
            }
        }
        if (out.size() < target) {
            for (CatalogDb.Item it : KidsContentFilter.filterList(this, db.queryPage(type, "Todos", 260, 0))) {
                String k = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                if (k != null && !seen.contains(k)) { seen.add(k); out.add(it); }
                if (out.size() >= target) break;
            }
        }
        return out;
    }

    private List<CatalogDb.Item> matchCatalogTop10(CatalogDb db, int type, List<String> tmdbTitles, List<CatalogDb.Item> fallback) {
        List<CatalogDb.Item> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        boolean kidsMode = ProfileManager.isKidsMode(this);
        boolean hideAdult = AdultContentFilter.isEnabled(this);
        for (String t : tmdbTitles) {
            if (out.size() >= 10) break;
            CatalogDb.Item hit = db.findFirstByTitle(type, t);
            if (hit != null) {
                if (kidsMode && !KidsContentFilter.isAllowed(hit)) continue;
                if (!kidsMode && hideAdult && AdultContentFilter.isAdultItem(hit)) continue;
                String k = (hit.seriesName != null && !hit.seriesName.isEmpty()) ? hit.seriesName : hit.name;
                if (!seen.contains(k)) { seen.add(k); out.add(hit); }
            }
        }
        for (CatalogDb.Item it : fallback) {
            if (out.size() >= 10) break;
            String k = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
            if (!seen.contains(k)) { seen.add(k); out.add(it); }
        }
        return out;
    }

    private void bindHero(int idx) {
        if (idx < 0 || idx >= heroItems.size()) return;
        final CatalogDb.Item it = heroItems.get(idx);
        tvHeroTitle.setText(cleanDisplayTitle(it.name));
        tvHeroTitle.setVisibility(View.GONE);
        if (ivHeroLogo != null) {
            ivHeroLogo.animate().cancel();
            ivHeroLogo.setImageBitmap(null);
            ivHeroLogo.setVisibility(View.GONE);
        }
        tvHeroMeta.setText(it.type == 2 ? "Série" : "Filme");

        heroPlayBtn.setOnClickListener(v -> openItem(it));
        final int expectedFavIdx = idx;
        heroFavBtn.setOnClickListener(v -> AppExecutors.io(() -> {
            boolean nowFav = CatalogDb.get(this).toggleFavorite(it);
            CloudSyncHelper.pushAsync(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (heroIdx == expectedFavIdx) updateHeroFavVisual(nowFav);
                Toast.makeText(this, nowFav ? "Salvo na Minha Lista" : "Removido da Minha Lista", Toast.LENGTH_SHORT).show();
            });
        }));

        AppExecutors.io(() -> {
            boolean fav = CatalogDb.get(this).isFavorite(it);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || heroIdx != expectedFavIdx) return;
                updateHeroFavVisual(fav);
            });
        });

        heroDots.removeAllViews();
        for (int i = 0; i < heroItems.size(); i++) {
            final int target = i;
            View d = new View(this);
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(4));
            gd.setColor(i == idx ? Color.parseColor(ProfileManager.isKidsMode(this) ? "#38BDF8" : "#D9A441") : Color.parseColor("#55FFFFFF"));
            d.setBackground(gd);
            d.setOnClickListener(v -> {
                heroIdx = target;
                bindHero(target);
                handler.removeCallbacks(heroTick);
                handler.postDelayed(heroTick, 6500);
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(i == idx ? dp(24) : dp(7), dp(5));
            dlp.setMargins(dp(3), 0, dp(3), 0);
            heroDots.addView(d, dlp);
        }

        final int expectedIdx = idx;
        CatalogDb.TmdbEntry preEntry = TmdbClient.getCachedEntry(this, it.type, it.name, it.grp);
        if (preEntry != null) applyHeroMeta(preEntry);
        else TmdbClient.fetchDetails(this, it.type, it.name, it.grp, entry -> {
            if (isFinishing() || isDestroyed() || heroIdx != expectedIdx) return;
            if (entry != null) applyHeroMeta(entry);
        });

        // Cartaz vertical SEM TEXTO + Logo PNG oficial (ZERO duplicação de logos!)
        TmdbClient.HeroArt preArt = TmdbClient.getCachedHeroArt(it.type, it.name);
        if (preArt != null) {
            applyHeroArtToViews(preArt, preEntry, it, expectedIdx);
        } else {
            TmdbClient.fetchHeroArt(this, it.type, it.name, it.grp, art -> {
                if (isFinishing() || isDestroyed() || heroIdx != expectedIdx) return;
                CatalogDb.TmdbEntry curEntry = TmdbClient.getCachedEntry(this, it.type, it.name, it.grp);
                if (curEntry != null) {
                    applyHeroArtToViews(art, curEntry, it, expectedIdx);
                } else {
                    TmdbClient.fetchDetails(this, it.type, it.name, it.grp, entry -> {
                        if (isFinishing() || isDestroyed() || heroIdx != expectedIdx) return;
                        if (entry != null) applyHeroMeta(entry);
                        applyHeroArtToViews(art, entry, it, expectedIdx);
                    });
                }
            });
        }
    }

    private void applyHeroArtToViews(TmdbClient.HeroArt art, CatalogDb.TmdbEntry entry, CatalogDb.Item it, int expectedIdx) {
        if (art != null && art.isTextless && art.artworkUrl != null && !art.artworkUrl.isEmpty()) {
            Bitmap cachedBg = ImageLoader.get(this).getCachedHero(art.artworkUrl);
            if (cachedBg != null) {
                crossfadeHeroBitmap(cachedBg);
                startupHeroReady = true;
                maybeDismissStartupCurtain();
            } else {
                ImageLoader.get(this).loadHeroWithCallback(art.artworkUrl, bmp -> {
                    if (isFinishing() || isDestroyed() || heroIdx != expectedIdx) return;
                    if (bmp != null) crossfadeHeroBitmap(bmp);
                    startupHeroReady = true;
                    maybeDismissStartupCurtain();
                });
            }
            if (art.logoUrl != null && !art.logoUrl.isEmpty() && ivHeroLogo != null) {
                Bitmap cachedLogo = ImageLoader.get(this).getCachedHero(art.logoUrl);
                if (cachedLogo != null) {
                    ivHeroLogo.setImageBitmap(cachedLogo);
                    ivHeroLogo.setAlpha(1f);
                    ivHeroLogo.setVisibility(View.VISIBLE);
                    tvHeroTitle.setVisibility(View.GONE);
                } else {
                    ImageLoader.get(this).loadHeroWithCallback(art.logoUrl, bmp -> {
                        if (isFinishing() || isDestroyed() || heroIdx != expectedIdx || ivHeroLogo == null) return;
                        if (bmp != null) {
                            ivHeroLogo.setImageBitmap(bmp);
                            ivHeroLogo.setAlpha(0f);
                            ivHeroLogo.setVisibility(View.VISIBLE);
                            tvHeroTitle.setVisibility(View.GONE);
                            ivHeroLogo.animate().alpha(1f).setDuration(220).start();
                        } else {
                            tvHeroTitle.setVisibility(View.VISIBLE);
                        }
                    });
                }
            } else {
                tvHeroTitle.setVisibility(View.VISIBLE);
            }
        } else {
            String bgUrl = TmdbClient.toHeroVerticalUrl(entry, it.logo);
            if (ivHeroLogo != null) ivHeroLogo.setVisibility(View.GONE);
            if (bgUrl != null && bgUrl.startsWith("http")) {
                tvHeroTitle.setVisibility(View.GONE);
                Bitmap cachedBg = ImageLoader.get(this).getCachedHero(bgUrl);
                if (cachedBg != null) {
                    crossfadeHeroBitmap(cachedBg);
                    startupHeroReady = true;
                    maybeDismissStartupCurtain();
                } else {
                    ImageLoader.get(this).loadHeroWithCallback(bgUrl, bmp -> {
                        if (isFinishing() || isDestroyed() || heroIdx != expectedIdx) return;
                        if (bmp != null) crossfadeHeroBitmap(bmp);
                        else tvHeroTitle.setVisibility(View.VISIBLE);
                        startupHeroReady = true;
                        maybeDismissStartupCurtain();
                    });
                }
            } else {
                tvHeroTitle.setVisibility(View.VISIBLE);
                startupHeroReady = true;
                maybeDismissStartupCurtain();
            }
        }
    }

    private void applyHeroMeta(CatalogDb.TmdbEntry entry) {
        if (entry == null) return;
        String kind = (heroIdx >= 0 && heroIdx < heroItems.size() && heroItems.get(heroIdx).type == 2) ? "Série" : "Filme";
        tvHeroMeta.setText(formatCleanHeroMeta(kind, entry));
    }

    private static String formatCleanHeroMeta(String kind, CatalogDb.TmdbEntry entry) {
        StringBuilder meta = new StringBuilder(kind);
        if (entry != null) {
            if (entry.year != null && !entry.year.isEmpty()) meta.append("  •  ").append(entry.year);
            if (entry.rating != null && !entry.rating.isEmpty()) meta.append("  •  Nota ").append(entry.rating);
            if (entry.runtime != null && !entry.runtime.isEmpty()) meta.append("  •  ").append(entry.runtime);
        }
        return meta.toString();
    }

    private void crossfadeHeroBitmap(Bitmap nextBmp) {
        if (ivHeroFront.getDrawable() != null) {
            ivHeroBack.setImageDrawable(ivHeroFront.getDrawable());
        }
        ivHeroFront.animate().cancel();
        ivHeroFront.setAlpha(0f);
        ivHeroFront.setImageBitmap(nextBmp);
        ivHeroFront.animate().alpha(1f).setDuration(380).start();
        if (nextBmp != null) applyAmbientColor(extractAmbientColor(nextBmp));
    }

    private void updateHeroFavVisual(boolean fav) {
        ivHeroFavIcon.setImageResource(fav ? R.drawable.ic_check : R.drawable.ic_plus);
        ivHeroFavIcon.setColorFilter(fav ? Color.parseColor("#E8BC66") : Color.WHITE, PorterDuff.Mode.SRC_IN);
        tvHeroFavLabel.setText(fav ? "Na lista" : "Minha lista");
    }

    private void addPosterRail(String title, List<CatalogDb.Item> items, boolean ranked) {
        TextView hdr = new TextView(this);
        hdr.setText(title);
        hdr.setTextColor(Color.WHITE);
        hdr.setTextSize(UiScale.ssp(this, 17));
        hdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hdr.setPadding(dp(16), dp(18), dp(16), dp(10));
        homeRailsBox.addView(hdr);

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rv.setClipToPadding(false);
        if (ranked) {
            rv.setPadding(dp(12), 0, dp(24), dp(8));
            rv.setAdapter(new Top10ShowcaseAdapter(items));
            new androidx.recyclerview.widget.LinearSnapHelper().attachToRecyclerView(rv);
            homeRailsBox.addView(rv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            rv.setPadding(dp(12), 0, dp(12), dp(4));
            rv.setAdapter(new RailAdapter(items, false));
            homeRailsBox.addView(rv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiScale.sdp(this, 186)));
        }
    }

    private void addLiveHomeRail(String title, List<CatalogDb.Item> items) {
        TextView hdr = new TextView(this);
        hdr.setText(title);
        hdr.setTextColor(Color.WHITE);
        hdr.setTextSize(17);
        hdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hdr.setPadding(dp(18), dp(18), dp(18), dp(10));
        homeRailsBox.addView(hdr);

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rv.setPadding(dp(14), 0, dp(14), dp(4));
        rv.setClipToPadding(false);
        rv.setAdapter(new LiveMiniRailAdapter(items));
        homeRailsBox.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(100)));
    }

    // ==================== 2. AO VIVO (HUB DE CATEGORIAS + CANAIS LIMPOS) ====================
    private void addTodayGamesHomeRail() {
        if (ProfileManager.isKidsMode(this)) return;
        SportsGuideHelper.fetchTodayMatchesAsync(matches -> {
            if (ProfileManager.isKidsMode(this)) return;
            if (isFinishing() || isDestroyed() || homeRailsBox == null || matches == null || matches.isEmpty()) return;

            // Garante que nunca duplique a faixa "Jogos de Hoje" na Home
            for (int ci = homeRailsBox.getChildCount() - 1; ci >= 0; ci--) {
                View existing = homeRailsBox.getChildAt(ci);
                if ("home_today_games_rail".equals(existing.getTag())) {
                    homeRailsBox.removeViewAt(ci);
                }
            }

            LinearLayout sec = new LinearLayout(this);
            sec.setTag("home_today_games_rail");
            sec.setOrientation(LinearLayout.VERTICAL);
            sec.setPadding(0, dp(18), 0, dp(10));

            LinearLayout hdr = new LinearLayout(this);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            hdr.setPadding(dp(18), 0, dp(18), dp(10));

            TextView tvTitle = new TextView(this);
            tvTitle.setText("Jogos de Hoje");
            tvTitle.setTextColor(Color.WHITE);
            tvTitle.setTextSize(17.5f);
            tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            hdr.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvAll = new TextView(this);
            tvAll.setText("Central de Esportes ›");
            tvAll.setTextColor(Color.parseColor("#D9A441"));
            tvAll.setTextSize(12.5f);
            tvAll.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvAll.setOnClickListener(v -> openSportsHub(0));
            hdr.addView(tvAll);
            sec.addView(hdr);

            HorizontalScrollView hsv = new HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setClipToPadding(false);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(18), 0, dp(18), 0);

            int limit = Math.min(12, matches.size());
            for (int i = 0; i < limit; i++) {
                final SportsGuideHelper.Match m = matches.get(i);
                final boolean isLive = "live".equals(m.status);

                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(12), dp(11), dp(12), dp(11));
                GradientDrawable cbg = new GradientDrawable();
                cbg.setColor(Color.parseColor(isLive ? "#0F211B" : "#0F1524"));
                cbg.setCornerRadius(dp(14));
                cbg.setStroke(dp(1), Color.parseColor(isLive ? "#6634D399" : "#24FFFFFF"));
                card.setBackground(cbg);

                LinearLayout top = new LinearLayout(this);
                top.setOrientation(LinearLayout.HORIZONTAL);
                TextView lg = new TextView(this);
                lg.setText(m.league);
                lg.setTextColor(Color.parseColor("#9BA5B8"));
                lg.setTextSize(10f);
                lg.setMaxLines(1);
                lg.setEllipsize(TextUtils.TruncateAt.END);
                top.addView(lg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView st = new TextView(this);
                st.setText(isLive ? ("AO VIVO · " + m.clock) : m.clock);
                st.setTextColor(Color.parseColor(isLive ? "#34D399" : "#E8BE68"));
                st.setTextSize(10f);
                st.setTypeface(Typeface.DEFAULT_BOLD);
                top.addView(st);
                card.addView(top);

                // Linha com escudos + confronto
                LinearLayout mid = new LinearLayout(this);
                mid.setOrientation(LinearLayout.HORIZONTAL);
                mid.setGravity(Gravity.CENTER_VERTICAL);
                mid.setPadding(0, dp(8), 0, dp(6));

                ImageView ivH = new ImageView(this);
                ivH.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (m.homeLogo != null && m.homeLogo.startsWith("http")) ImageLoader.get(this).load(m.homeLogo, ivH);
                mid.addView(ivH, new LinearLayout.LayoutParams(dp(22), dp(22)));

                TextView sc = new TextView(this);
                String txt = "pre".equals(m.status)
                        ? (m.home + " × " + m.away)
                        : (m.home + " " + m.homeScore + "×" + m.awayScore + " " + m.away);
                sc.setText(txt);
                sc.setTextColor(Color.WHITE);
                sc.setTextSize(12.5f);
                sc.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                sc.setGravity(Gravity.CENTER);
                sc.setMaxLines(1);
                sc.setEllipsize(TextUtils.TruncateAt.END);
                sc.setPadding(dp(6), 0, dp(6), 0);
                mid.addView(sc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                ImageView ivA = new ImageView(this);
                ivA.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (m.awayLogo != null && m.awayLogo.startsWith("http")) ImageLoader.get(this).load(m.awayLogo, ivA);
                mid.addView(ivA, new LinearLayout.LayoutParams(dp(22), dp(22)));
                card.addView(mid);

                TextView ch = new TextView(this);
                ch.setText(m.channelsText());
                ch.setTextColor(Color.parseColor("#D9A441"));
                ch.setTextSize(10.5f);
                ch.setMaxLines(1);
                ch.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(ch);

                card.setOnClickListener(v -> openMatchChannelsDirect(m, false, true));

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) clp.leftMargin = dp(10);
                row.addView(card, clp);
            }

            hsv.addView(row);
            sec.addView(hsv);
            homeRailsBox.addView(sec);
        });
    }

    private LinearLayout buildLiveView() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // A) Hub de Categorias (tela principal do Ao Vivo)
        liveCatHubWrap = new LinearLayout(this);
        liveCatHubWrap.setOrientation(LinearLayout.VERTICAL);

        liveTopHdr = new LinearLayout(this);
        LinearLayout hdr = liveTopHdr;
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(18), dp(16), dp(18), dp(12));

        LinearLayout tCol = new LinearLayout(this);
        tCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvT = new TextView(this);
        tvT.setText("Ao Vivo");
        tvT.setTextColor(Color.WHITE);
        tvT.setTextSize(23);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tCol.addView(tvT);
        TextView tvSub = new TextView(this);
        tvSub.setText("Escolha uma categoria de canais");
        tvSub.setTextColor(Color.parseColor("#8A94A8"));
        tvSub.setTextSize(12);
        tCol.addView(tvSub);
        hdr.addView(tCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout dBtn = makeTopCircleBtn(R.drawable.ic_download, v -> selectTab(4));
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(dp(38), dp(38));
        sblp.rightMargin = dp(10);
        hdr.addView(dBtn, sblp);

        FrameLayout pBtn = makeTopProfileBtn();
        hdr.addView(pBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        liveCatHubWrap.addView(hdr);

        // Faixa rápida de Favoritos/Recentes (se houver)
        liveQuickStrip = new LinearLayout(this);
        liveQuickStrip.setOrientation(LinearLayout.HORIZONTAL);
        liveQuickStrip.setPadding(dp(16), 0, dp(16), dp(10));
        liveQuickStrip.setVisibility(View.GONE);
        liveCatHubWrap.addView(liveQuickStrip);

        // Banner Hero em destaque absoluto para ESPORTES (com imagem de jogadores + estádio)
        liveSportsHeroBanner = new FrameLayout(this);
        liveSportsHeroBanner.setVisibility(View.GONE);
        GradientDrawable hClip = new GradientDrawable();
        hClip.setCornerRadius(dp(18));
        liveSportsHeroBanner.setBackground(hClip);
        liveSportsHeroBanner.setClipToOutline(true);

        ImageView ivSpBan = new ImageView(this);
        ivSpBan.setImageResource(R.drawable.banner_esportes);
        ivSpBan.setScaleType(ImageView.ScaleType.CENTER_CROP);
        liveSportsHeroBanner.addView(ivSpBan, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(156)));

        View spScrim = new View(this);
        GradientDrawable spScBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#E6070B14"), Color.parseColor("#88070B14"), Color.parseColor("#22070B14")});
        spScrim.setBackground(spScBg);
        liveSportsHeroBanner.addView(spScrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(156)));

        LinearLayout spHeroText = new LinearLayout(this);
        spHeroText.setOrientation(LinearLayout.VERTICAL);
        spHeroText.setGravity(Gravity.CENTER_VERTICAL);
        spHeroText.setPadding(dp(18), dp(14), dp(18), dp(14));

        TextView spBadge = new TextView(this);
        spBadge.setText("CENTRAL DE ESPORTES  ·  DESTAQUE");
        spBadge.setTextColor(Color.parseColor("#D9A441"));
        spBadge.setTextSize(10f);
        spBadge.setLetterSpacing(0.16f);
        spBadge.setTypeface(Typeface.DEFAULT_BOLD);
        spHeroText.addView(spBadge);

        TextView spTitle = new TextView(this);
        spTitle.setText("Esportes ao Vivo");
        spTitle.setTextColor(Color.WHITE);
        spTitle.setTextSize(22f);
        spTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        spTitle.setPadding(0, dp(3), 0, dp(2));
        spHeroText.addView(spTitle);

        tvSportsHeroCount = new TextView(this);
        tvSportsHeroCount.setText("Jogos de hoje, campeonatos e canais esportivos");
        tvSportsHeroCount.setTextColor(Color.parseColor("#CBD5E1"));
        tvSportsHeroCount.setTextSize(12f);
        spHeroText.addView(tvSportsHeroCount);

        TextView spCta = new TextView(this);
        spCta.setText("Abrir Central de Esportes ›");
        spCta.setTextColor(Color.parseColor("#120E08"));
        spCta.setTextSize(12f);
        spCta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        spCta.setGravity(Gravity.CENTER);
        spCta.setPadding(dp(14), dp(7), dp(14), dp(7));
        GradientDrawable ctaBg = new GradientDrawable();
        ctaBg.setColor(Color.parseColor("#D9A441"));
        ctaBg.setCornerRadius(dp(18));
        spCta.setBackground(ctaBg);
        LinearLayout.LayoutParams ctalp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctalp.topMargin = dp(10);
        spHeroText.addView(spCta, ctalp);

        liveSportsHeroBanner.addView(spHeroText, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(156)));
        liveSportsHeroBanner.setOnClickListener(v -> openSportsHub(0));

        LinearLayout.LayoutParams shblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(156));
        shblp.setMargins(dp(16), 0, dp(16), dp(10));
        liveCatHubWrap.addView(liveSportsHeroBanner, shblp);

        rvLiveCats = new RecyclerView(this);
        rvLiveCats.setLayoutManager(new GridLayoutManager(this, UiScale.liveGridSpan(this)));
        rvLiveCats.setPadding(dp(12), dp(2), dp(12), dp(16));
        rvLiveCats.setClipToPadding(false);
        liveCatAdapter = new LiveCategoryAdapter();
        rvLiveCats.setAdapter(liveCatAdapter);
        liveCatHubWrap.addView(rvLiveCats, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        wrap.addView(liveCatHubWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // B) Lista de Canais dentro da categoria selecionada
        liveChannelWrap = new LinearLayout(this);
        liveChannelWrap.setOrientation(LinearLayout.VERTICAL);
        liveChannelWrap.setVisibility(View.GONE);

        liveChTopHdr = new LinearLayout(this);
        LinearLayout chHdr = liveChTopHdr;
        chHdr.setOrientation(LinearLayout.HORIZONTAL);
        chHdr.setGravity(Gravity.CENTER_VERTICAL);
        chHdr.setPadding(dp(16), dp(14), dp(16), dp(10));

        ImageButton backCat = new ImageButton(this);
        backCat.setImageResource(R.drawable.ic_back);
        backCat.setBackgroundResource(R.drawable.bg_glass_btn);
        backCat.setScaleType(ImageView.ScaleType.CENTER);
        backCat.setOnClickListener(v -> showLiveCategoryHub());
        LinearLayout.LayoutParams bclp = new LinearLayout.LayoutParams(dp(38), dp(38));
        bclp.rightMargin = dp(12);
        chHdr.addView(backCat, bclp);

        tvLiveCatHeader = new TextView(this);
        tvLiveCatHeader.setTextColor(Color.WHITE);
        tvLiveCatHeader.setTextSize(19);
        tvLiveCatHeader.setMaxLines(1);
        tvLiveCatHeader.setEllipsize(TextUtils.TruncateAt.END);
        tvLiveCatHeader.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        chHdr.addView(tvLiveCatHeader, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        liveChannelWrap.addView(chHdr);

        // Filtro rápido dentro da categoria
        LinearLayout filterBar = new LinearLayout(this);
        filterBar.setOrientation(LinearLayout.HORIZONTAL);
        filterBar.setGravity(Gravity.CENTER_VERTICAL);
        filterBar.setBackgroundResource(R.drawable.bg_search_pill);
        filterBar.setPadding(dp(14), 0, dp(14), 0);
        ImageView icF = new ImageView(this);
        icF.setImageResource(R.drawable.ic_search);
        icF.setColorFilter(Color.parseColor("#8A94A8"), PorterDuff.Mode.SRC_IN);
        filterBar.addView(icF, new LinearLayout.LayoutParams(dp(17), dp(17)));
        etLiveFilter = new EditText(this);
        etLiveFilter.setHint("Filtrar canais desta categoria...");
        etLiveFilter.setHintTextColor(Color.parseColor("#6D778B"));
        etLiveFilter.setTextColor(Color.WHITE);
        etLiveFilter.setTextSize(13.5f);
        etLiveFilter.setBackground(null);
        etLiveFilter.setSingleLine(true);
        etLiveFilter.setImeOptions(EditorInfo.IME_ACTION_DONE);
        etLiveFilter.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                return true;
            }
            return false;
        });
        etLiveFilter.setPadding(dp(10), 0, 0, 0);
        etLiveFilter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                if (pendingLiveFilter != null) handler.removeCallbacks(pendingLiveFilter);
                final String q = s != null ? s.toString() : "";
                pendingLiveFilter = () -> {
                    if (isFinishing() || isDestroyed()) return;
                    applyLiveChannelFilter(q);
                };
                handler.postDelayed(pendingLiveFilter, 180L);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        filterBar.addView(etLiveFilter, new LinearLayout.LayoutParams(0, dp(42), 1f));
        LinearLayout.LayoutParams fblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fblp.setMargins(dp(16), 0, dp(16), dp(10));
        liveChannelWrap.addView(filterBar, fblp);

        // Faixa "Jogos de Hoje" (aparece automaticamente na aba Esportes)
        liveSportsWrap = new LinearLayout(this);
        liveSportsWrap.setOrientation(LinearLayout.VERTICAL);
        liveSportsWrap.setVisibility(View.GONE);
        liveSportsWrap.setPadding(0, 0, 0, dp(10));

        TextView spHdr = new TextView(this);
        spHdr.setText("JOGOS DE HOJE  ·  TOQUE PARA VER OS CANAIS");
        spHdr.setTextColor(Color.parseColor("#D9A441"));
        spHdr.setTextSize(10.5f);
        spHdr.setLetterSpacing(0.12f);
        spHdr.setTypeface(Typeface.DEFAULT_BOLD);
        spHdr.setPadding(dp(16), 0, dp(16), dp(8));
        liveSportsWrap.addView(spHdr);

        HorizontalScrollView spScroll = new HorizontalScrollView(this);
        spScroll.setHorizontalScrollBarEnabled(false);
        spScroll.setClipToPadding(false);
        liveSportsRow = new LinearLayout(this);
        liveSportsRow.setOrientation(LinearLayout.HORIZONTAL);
        liveSportsRow.setPadding(dp(16), 0, dp(16), 0);
        spScroll.addView(liveSportsRow);
        liveSportsWrap.addView(spScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        liveChannelWrap.addView(liveSportsWrap);

        rvLiveChannels = new RecyclerView(this);
        rvLiveChannels.setLayoutManager(new LinearLayoutManager(this));
        rvLiveChannels.setPadding(dp(16), 0, dp(16), dp(18));
        rvLiveChannels.setClipToPadding(false);
        liveChannelAdapter = new LiveChannelAdapter();
        rvLiveChannels.setAdapter(liveChannelAdapter);
        liveChannelWrap.addView(rvLiveChannels, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        wrap.addView(liveChannelWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrap;
    }

    private void loadLiveCategoryHub() {
        currentLiveCategory = null;
        activeSportsChannelFilter = null;
        liveCatHubWrap.setVisibility(View.VISIBLE);
        liveChannelWrap.setVisibility(View.GONE);
        if (liveSportsWrap != null) liveSportsWrap.setVisibility(View.GONE);
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.CategoryCount> raw = db.getLiveCategoryCounts();
            boolean hideAdult = ApiClient.prefs(this).getBoolean("hide_adult", true);
            final Map<String, List<String>> bucketMap = new LinkedHashMap<>();
            final Map<String, Integer> bucketCounts = new LinkedHashMap<>();
            for (String bName : SportsGuideHelper.BUCKET_ORDER) {
                bucketMap.put(bName, new ArrayList<>());
                bucketCounts.put(bName, 0);
            }
            for (CatalogDb.CategoryCount cc : raw) {
                if (hideAdult && AdultContentFilter.isAdultGroup(cc.name)) continue;
                String b = SportsGuideHelper.bucketForGroup(cc.name);
                List<String> grpList = bucketMap.get(b);
                if (grpList != null) {
                    grpList.add(cc.name);
                    Integer prevCnt = bucketCounts.get(b);
                    bucketCounts.put(b, (prevCnt != null ? prevCnt : 0) + cc.count);
                }
            }
            Integer spCntObj = bucketCounts.get(SportsGuideHelper.BUCKET_SPORTS);
            final int sportsCount = spCntObj != null ? spCntObj : 0;
            final List<CatalogDb.CategoryCount> consolidated = new ArrayList<>();
            for (String bName : SportsGuideHelper.BUCKET_ORDER) {
                if (SportsGuideHelper.BUCKET_SPORTS.equals(bName)) continue; // Esportes fica no Banner Hero em destaque!
                Integer cntObj = bucketCounts.get(bName);
                int cnt = cntObj != null ? cntObj : 0;
                if (cnt > 0) consolidated.add(new CatalogDb.CategoryCount(bName, cnt));
            }
            List<CatalogDb.Item> favs = filterAdultItems(db.getFavoritesByType(0));
            Set<String> favUrlSet = new HashSet<>();
            for (CatalogDb.Item fi : favs) {
                if (fi != null && fi.url != null) favUrlSet.add(fi.url);
            }
            synchronized (liveFavUrls) {
                liveFavUrls.clear();
                liveFavUrls.addAll(favUrlSet);
            }
            liveFavUrlsLoaded = true;
            List<CatalogDb.Item> recs = filterAdultItems(db.getLiveRecent(20));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                liveBucketRawGroups.clear();
                liveBucketRawGroups.putAll(bucketMap);
                liveCategories.clear();
                liveCategories.addAll(consolidated);
                liveCatAdapter.notifyDataSetChanged();
                if (liveSportsHeroBanner != null) {
                    liveSportsHeroBanner.setVisibility(View.VISIBLE);
                    if (tvSportsHeroCount != null) {
                        tvSportsHeroCount.setText(sportsCount > 0
                                ? ("Jogos de hoje, campeonatos e " + sportsCount + " canais esportivos")
                                : "Jogos de hoje e tabela dos principais campeonatos");
                    }
                }

                liveQuickStrip.removeAllViews();
                if (!favs.isEmpty() || !recs.isEmpty()) {
                    liveQuickStrip.setVisibility(View.VISIBLE);
                    if (!favs.isEmpty()) {
                        liveQuickStrip.addView(makeQuickLivePill("Favoritos (" + favs.size() + ")", v -> openSpecialLiveList("Canais Favoritos", favs)));
                    }
                    if (!recs.isEmpty()) {
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
                        if (!favs.isEmpty()) rlp.leftMargin = dp(8);
                        TextView rp = makeQuickLivePill("Recentes (" + recs.size() + ")", v -> openSpecialLiveList("Assistidos Recentemente", recs));
                        liveQuickStrip.addView(rp, rlp);
                    }
                } else {
                    liveQuickStrip.setVisibility(View.GONE);
                }
            });
        });
    }

    private TextView makeQuickLivePill(String label, View.OnClickListener click) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.parseColor("#D9A441"));
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setBackgroundResource(R.drawable.bg_tab_pill_idle);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), 0, dp(16), 0);
        tv.setMinHeight(dp(36));
        tv.setOnClickListener(click);
        return tv;
    }

    private boolean returnToSportsHub = false;
    private boolean returnToHomeAfterLive = false;
    private int lastSportsHubTab = 0;

    private void showLiveCategoryHub() {
        hideKeyboard();
        boolean goSports = returnToSportsHub && currentLiveCategory != null;
        boolean goHome = returnToHomeAfterLive && currentLiveCategory != null;
        returnToSportsHub = false;
        returnToHomeAfterLive = false;
        currentLiveCategory = null;
        activeSportsChannelFilter = null;
        liveChannelWrap.setVisibility(View.GONE);
        liveCatHubWrap.setVisibility(View.VISIBLE);
        if (goSports) {
            openSportsHub(lastSportsHubTab);
        } else if (goHome) {
            selectTab(0);
        }
    }

    private void openMatchChannelsDirect(SportsGuideHelper.Match m, boolean backToSportsHub, boolean backToHome) {
        if (m == null || ProfileManager.isKidsMode(this)) return;
        List<String> kws = new ArrayList<>();
        if (m.home != null && m.home.trim().length() >= 3) kws.add("team:" + m.home.trim().toLowerCase(Locale.ROOT));
        if (m.away != null && m.away.trim().length() >= 3) kws.add("team:" + m.away.trim().toLowerCase(Locale.ROOT));
        if (m.channels != null) {
            for (String cn : m.channels) {
                if (cn != null && !cn.trim().isEmpty()) kws.add(cn.trim().toLowerCase(Locale.ROOT));
            }
        }
        selectTab(1);
        openLiveCategory(SportsGuideHelper.BUCKET_SPORTS, kws, backToSportsHub, backToHome);
        Toast.makeText(this, "Canais para " + m.home + " × " + m.away, Toast.LENGTH_SHORT).show();
    }

    private void openSportsHub(int initialTab) {
        if (ProfileManager.isKidsMode(this)) return;
        lastSportsHubTab = initialTab;
        SportsHubHelper.open(this, initialTab, (filterKeywords, toastMsg) -> {
            selectTab(1);
            openLiveCategory(SportsGuideHelper.BUCKET_SPORTS, filterKeywords, true, false);
            if (toastMsg != null && !toastMsg.isEmpty()) {
                Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void openLiveCategory(String bucketName) {
        openLiveCategory(bucketName, null, false, false);
    }

    private void openLiveCategory(String bucketName, List<String> initialFilter, boolean backToSportsHub, boolean backToHome) {
        currentLiveCategory = bucketName;
        activeSportsChannelFilter = (initialFilter != null && !initialFilter.isEmpty()) ? new ArrayList<>(initialFilter) : null;
        returnToSportsHub = backToSportsHub;
        returnToHomeAfterLive = backToHome;
        tvLiveCatHeader.setText(cleanGroup(bucketName));
        etLiveFilter.setText("");
        liveCatHubWrap.setVisibility(View.GONE);
        liveChannelWrap.setVisibility(View.VISIBLE);
        EpgHelper.ensureLoaded(() -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (activeSportsChannelFilter != null && !activeSportsChannelFilter.isEmpty()) {
                applyLiveChannelFilter("");
            } else if (liveChannelAdapter != null) {
                liveChannelAdapter.notifyDataSetChanged();
            }
        }));
        final boolean isSports = SportsGuideHelper.BUCKET_SPORTS.equals(bucketName);
        if (liveSportsWrap != null) liveSportsWrap.setVisibility(View.GONE);

        final List<String> cachedGroups = liveBucketRawGroups.get(bucketName);
        final boolean hasCachedGroups = cachedGroups != null && !cachedGroups.isEmpty();
        final List<String> initialRawGroups = hasCachedGroups ? new ArrayList<>(cachedGroups) : null;
        final List<String> filterSnapshot = activeSportsChannelFilter != null ? new ArrayList<>(activeSportsChannelFilter) : null;

        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<String> rawGroups = initialRawGroups;
            Map<String, List<String>> builtBucketMap = null;
            if (rawGroups == null || rawGroups.isEmpty()) {
                List<CatalogDb.CategoryCount> allCats = db.getLiveCategoryCounts();
                boolean hideAdult = ApiClient.prefs(this).getBoolean("hide_adult", true);
                builtBucketMap = new LinkedHashMap<>();
                for (String bName : SportsGuideHelper.BUCKET_ORDER) {
                    builtBucketMap.put(bName, new ArrayList<>());
                }
                for (CatalogDb.CategoryCount cc : allCats) {
                    if (hideAdult && AdultContentFilter.isAdultGroup(cc.name)) continue;
                    String b = SportsGuideHelper.bucketForGroup(cc.name);
                    List<String> grpList = builtBucketMap.get(b);
                    if (grpList != null) grpList.add(cc.name);
                }
                List<String> resolved = builtBucketMap.get(bucketName);
                rawGroups = (resolved != null && !resolved.isEmpty())
                        ? new ArrayList<>(resolved)
                        : java.util.Collections.singletonList(bucketName);
            }

            List<CatalogDb.Item> merged = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (String rg : rawGroups) {
                List<CatalogDb.Item> part = db.getChannelsInGroup(rg, 400);
                for (CatalogDb.Item it : part) {
                    if (it.url != null && seen.add(it.url)) merged.add(it);
                }
            }

            // Se o jogo filtrado passa em emissora de outro bucket (ex.: Globo, SBT, Record, Band, TNT, Max, Disney+, Prime),
            // inclui também os grupos correspondentes para nunca deixar o usuário sem canal!
            if (isSports && filterSnapshot != null && !filterSnapshot.isEmpty()) {
                boolean needCrossBucket = false;
                for (String fk : filterSnapshot) {
                    if (fk == null || fk.startsWith("team:")) continue;
                    String fl = normChannelKey(fk);
                    if (fl.contains("globo") || fl.contains("sbt") || fl.contains("record") || fl.equals("band")
                            || fl.contains("redetv") || fl.contains("tnt") || fl.equals("max") || fl.contains("hbo")
                            || fl.contains("space") || fl.contains("disney") || fl.contains("star")
                            || fl.contains("paramount") || fl.contains("prime") || fl.contains("amazon") || fl.contains("apple")) {
                        needCrossBucket = true;
                        break;
                    }
                }
                if (needCrossBucket) {
                    Map<String, List<String>> bMap = builtBucketMap != null ? builtBucketMap : liveBucketRawGroups;
                    String[] extraBuckets = new String[]{
                            SportsGuideHelper.BUCKET_OPEN,
                            SportsGuideHelper.BUCKET_MOVIES,
                            SportsGuideHelper.BUCKET_KIDS
                    };
                    for (String eb : extraBuckets) {
                        List<String> eGroups = bMap.get(eb);
                        if (eGroups == null) continue;
                        for (String rg : eGroups) {
                            List<CatalogDb.Item> part = db.getChannelsInGroup(rg, 250);
                            for (CatalogDb.Item it : part) {
                                if (it.url != null && seen.add(it.url)) merged.add(it);
                            }
                        }
                    }
                }
            }

            List<CatalogDb.Item> liveFavsNow = db.getFavoritesByType(0);
            Set<String> favUrlSet = new HashSet<>();
            for (CatalogDb.Item fi : liveFavsNow) {
                if (fi != null && fi.url != null) favUrlSet.add(fi.url);
            }
            synchronized (liveFavUrls) {
                liveFavUrls.clear();
                liveFavUrls.addAll(favUrlSet);
            }
            liveFavUrlsLoaded = true;
            final Map<String, List<String>> finalBuiltMap = builtBucketMap;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (finalBuiltMap != null && liveBucketRawGroups.isEmpty()) {
                    liveBucketRawGroups.putAll(finalBuiltMap);
                }
                if (!bucketName.equals(currentLiveCategory)) return;
                liveCategoryChannelsAll.clear();
                liveCategoryChannelsAll.addAll(merged);
                applyLiveChannelFilter("");
            });
        });

        if (isSports) {
            SportsGuideHelper.fetchTodayMatchesAsync(matches -> {
                if (isFinishing() || isDestroyed() || !SportsGuideHelper.BUCKET_SPORTS.equals(currentLiveCategory)) return;
                todaySportsMatches.clear();
                if (matches != null) todaySportsMatches.addAll(matches);
                renderSportsMatchesRail();
                liveChannelAdapter.notifyDataSetChanged();
            });
        }
    }

    private void renderSportsMatchesRail() {
        if (liveSportsWrap == null || liveSportsRow == null) return;
        liveSportsRow.removeAllViews();
        if (todaySportsMatches.isEmpty()) {
            liveSportsWrap.setVisibility(View.GONE);
            return;
        }
        liveSportsWrap.setVisibility(View.VISIBLE);
        for (int i = 0; i < todaySportsMatches.size(); i++) {
            final SportsGuideHelper.Match m = todaySportsMatches.get(i);
            final boolean isLive = "live".equals(m.status);

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(isLive ? "#11221B" : "#101624"));
            bg.setCornerRadius(dp(12));
            bg.setStroke(dp(1), Color.parseColor(isLive ? "#6634D399" : "#29344C"));
            card.setBackground(bg);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView tvLg = new TextView(this);
            tvLg.setText(m.league);
            tvLg.setTextColor(Color.parseColor("#9BA5B8"));
            tvLg.setTextSize(10f);
            tvLg.setMaxLines(1);
            tvLg.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(tvLg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvSt = new TextView(this);
            tvSt.setText(isLive ? ("AO VIVO · " + m.clock) : m.clock);
            tvSt.setTextColor(Color.parseColor(isLive ? "#34D399" : "#D9A441"));
            tvSt.setTextSize(10f);
            tvSt.setTypeface(Typeface.DEFAULT_BOLD);
            top.addView(tvSt);
            card.addView(top);

            TextView tvTeams = new TextView(this);
            String scoreTxt = ("pre".equals(m.status))
                    ? (m.home + "  ×  " + m.away)
                    : (m.home + " " + m.homeScore + " × " + m.awayScore + " " + m.away);
            tvTeams.setText(scoreTxt);
            tvTeams.setTextColor(Color.WHITE);
            tvTeams.setTextSize(13f);
            tvTeams.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvTeams.setMaxLines(1);
            tvTeams.setEllipsize(TextUtils.TruncateAt.END);
            tvTeams.setPadding(0, dp(4), 0, dp(3));
            card.addView(tvTeams);

            TextView tvCh = new TextView(this);
            tvCh.setText(m.channelsText());
            tvCh.setTextColor(Color.parseColor("#E8BE68"));
            tvCh.setTextSize(11f);
            tvCh.setMaxLines(1);
            tvCh.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(tvCh);

            card.setOnClickListener(v -> {
                // Prioriza canal(is) com o nome do jogo/time no título ou EPG; senão filtra estritamente pela emissora
                activeSportsChannelFilter = new ArrayList<>();
                if (m.home != null && m.home.trim().length() >= 3) activeSportsChannelFilter.add("team:" + m.home.trim().toLowerCase(Locale.ROOT));
                if (m.away != null && m.away.trim().length() >= 3) activeSportsChannelFilter.add("team:" + m.away.trim().toLowerCase(Locale.ROOT));
                for (String cName : m.channels) {
                    if (cName != null && !cName.trim().isEmpty()) activeSportsChannelFilter.add(cName.trim().toLowerCase(Locale.ROOT));
                }
                etLiveFilter.setText("");
                applyLiveChannelFilter("");
                Toast.makeText(this, "Mostrando canais para " + m.home + " × " + m.away, Toast.LENGTH_SHORT).show();
            });

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(228), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) clp.leftMargin = dp(8);
            liveSportsRow.addView(card, clp);
        }
    }

    private void openSpecialLiveList(String title, List<CatalogDb.Item> items) {
        currentLiveCategory = title;
        tvLiveCatHeader.setText(title);
        etLiveFilter.setText("");
        liveCatHubWrap.setVisibility(View.GONE);
        liveChannelWrap.setVisibility(View.VISIBLE);
        liveCategoryChannelsAll.clear();
        liveCategoryChannelsAll.addAll(items);
        applyLiveChannelFilter("");
    }

    private static String normChannelKey(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private static List<String> expandBrAliases(String raw) {
        List<String> out = new ArrayList<>();
        String s = normChannelKey(raw);
        if (s.isEmpty()) return out;
        out.add(s);
        String compact = s.replaceAll("[^a-z0-9]", "");
        if (compact.length() >= 3 && !compact.equals(s)) out.add(compact);
        if (s.matches(".*caze\\s*(?:tv)?\\s*[2-6].*")) { String n = s.replaceAll(".*caze\\s*(?:tv)?\\s*([2-6]).*", "$1"); out.add("cazetv " + n); out.add("caze tv " + n); out.add("caze " + n); out.add("cazetv" + n); out.add("cazetv"); out.add("caze tv"); out.add("caze"); }
        else if (s.contains("caze")) { out.add("cazetv"); out.add("caze tv"); out.add("caze"); out.add("casimiro"); out.add("cazetv 1"); out.add("caze 1"); out.add("cazetv 2"); out.add("caze 2"); out.add("cazetv 3"); out.add("caze 3"); }
        else if (s.matches(".*(?:sportv|stv)\\s*[2-4].*")) { String n = s.replaceAll(".*(?:sportv|stv)\\s*([2-4]).*", "$1"); out.add("sportv " + n); out.add("sportv" + n); out.add("sport tv " + n); out.add("stv " + n); out.add("stv" + n); }
        else if (s.contains("sportv") || s.contains("sport tv") || s.equals("stv")) { out.add("sportv"); out.add("sport tv"); out.add("sportv 1"); out.add("sportv1"); out.add("stv"); out.add("stv 1"); }
        else if (s.matches(".*(?:premiere|pfc)\\s*[2-9].*")) { String n = s.replaceAll(".*(?:premiere|pfc)\\s*([2-9]).*", "$1"); out.add("premiere " + n); out.add("premiere" + n); out.add("pfc " + n); out.add("pfc" + n); out.add("premiere fc " + n); }
        else if (s.contains("premiere") || s.equals("pfc")) { out.add("premiere"); out.add("premiere clubes"); out.add("premiere fc"); out.add("pfc"); out.add("pfc clubes"); out.add("premiere 1"); out.add("pfc 1"); }
        else if (s.contains("espn extra")) { out.add("espn extra"); out.add("espnextra"); out.add("espn 6"); out.add("espn6"); }
        else if (s.matches(".*espn\\s*[2-6].*")) { String n = s.replaceAll(".*espn\\s*([2-6]).*", "$1"); out.add("espn " + n); out.add("espn" + n); if ("4".equals(n)) { out.add("fox sports"); out.add("foxsports"); } if ("5".equals(n)) out.add("fox sports 2"); }
        else if (s.contains("espn")) { out.add("espn"); out.add("espn brasil"); out.add("espn br"); out.add("espn 1"); out.add("espn1"); out.add("espn+"); }
        else if (s.contains("disney") || s.contains("star+") || s.contains("star plus")) { out.add("disney+"); out.add("disney plus"); out.add("disney"); out.add("star+"); out.add("star plus"); out.add("espn+"); }
        else if (s.contains("paramount")) { out.add("paramount+"); out.add("paramount plus"); out.add("paramount"); }
        else if (s.contains("prime") || s.contains("amazon")) { out.add("prime video"); out.add("amazon prime"); out.add("amazon"); out.add("prime"); }
        else if (s.contains("ge tv") || s.contains("getv") || s.contains("globo esporte") || s.contains("globoesporte")) { out.add("ge tv"); out.add("getv"); out.add("globo esporte"); out.add("globoesporte"); out.add("ge.globo"); out.add("globoplay"); out.add("globo"); out.add("tv globo"); }
        else if (s.contains("globoplay")) { out.add("globoplay"); out.add("globo"); out.add("tv globo"); out.add("ge tv"); out.add("getv"); }
        else if (s.contains("globo")) { out.add("globo"); out.add("tv globo"); out.add("rede globo"); out.add("globo sp"); out.add("globo rj"); out.add("ge tv"); out.add("getv"); out.add("globoplay"); }
        else if (s.contains("goat")) { out.add("canal goat"); out.add("goat"); out.add("goat tv"); out.add("goattv"); }
        else if (s.contains("bandsports") || s.contains("band sports")) { out.add("bandsports"); out.add("band sports"); out.add("band sport"); }
        else if (s.equals("band")) { out.add("band"); out.add("bandeirantes"); out.add("tv band"); out.add("band sp"); out.add("band rj"); }
        else if (s.contains("sbt")) { out.add("sbt"); out.add("sbt sports"); out.add("sbt+"); out.add("sbt plus"); out.add("tv sbt"); }
        else if (s.contains("redetv") || s.contains("rede tv")) { out.add("redetv"); out.add("rede tv"); out.add("rede tv!"); }
        else if (s.contains("record news")) { out.add("record news"); out.add("recordnews"); out.add("record"); }
        else if (s.contains("record")) { out.add("record"); out.add("record tv"); out.add("recordtv"); out.add("tv record"); }
        else if (s.contains("sportynet") || s.contains("sporty net") || s.contains("nosso futebol")) { out.add("sportynet"); out.add("sporty net"); out.add("nosso futebol"); out.add("nosso futebol+"); }
        else if (s.contains("xsports") || s.contains("x sports")) { out.add("xsports"); out.add("x sports"); }
        else if (s.contains("apple tv") || s.contains("appletv") || s.equals("mls")) { out.add("apple tv"); out.add("apple tv+"); out.add("appletv"); out.add("mls"); out.add("mls season pass"); }
        else if (s.equals("tnt") || s.equals("max") || s.equals("space") || s.contains("tnt sports") || s.contains("hbo max")) { out.add("tnt"); out.add("tnt sports"); out.add("max"); out.add("hbo max"); out.add("space"); }
        else if (s.contains("combate") || s.contains("ufc")) { out.add("combate"); out.add("ufc"); out.add("ufc fight pass"); out.add("fight pass"); }
        else if (s.contains("nba")) { out.add("nba"); out.add("nba league pass"); out.add("nba tv"); out.add("league pass"); }
        else if (s.contains("nfl")) { out.add("nfl"); out.add("nfl game pass"); out.add("nfl network"); }
        else if (s.contains("dazn")) { out.add("dazn"); }
        else if (s.contains("nsports") || s.contains("n sports")) { out.add("nsports"); out.add("n sports"); }
        else if (s.contains("desimpedidos")) { out.add("desimpedidos"); }
        else if (s.contains("tv brasil")) { out.add("tv brasil"); out.add("tvbrasil"); }
        return out;
    }

    private static List<String> buildTeamSearchVariants(String rawTeam) {
        List<String> out = new ArrayList<>();
        String t = normChannelKey(rawTeam);
        if (t.length() < 3) return out;
        out.add(t);
        String stripped = t.replaceAll("^(fc|sc|ec|ac|cf|cr|se|ca|cd|rc|as|ss|us|ud|sd|rcd|afc|club|clube|esporte clube|sport club|deportivo|real club)\\s+", "")
                .replaceAll("\\s+(fc|sc|ec|ac|cf|cr|se|ca|cd|rc|ufc|bc)$", "")
                .trim();
        if (stripped.length() >= 4 && !stripped.equals(t)) out.add(stripped);
        return out;
    }

    private static boolean containsWholeTerm(String haystack, String term) {
        if (haystack == null || haystack.isEmpty() || term == null || term.length() < 3) return false;
        String re = "(?:^|[^a-z0-9])" + Pattern.quote(term) + "(?:[^a-z0-9]|$)";
        return Pattern.compile(re).matcher(haystack).find();
    }

    private static boolean matchesBroadcasterStrict(String nmLow, String nmCompact, String rawKw) {
        String kwNorm = normChannelKey(rawKw);
        if (kwNorm.isEmpty()) return false;
        if (nmLow.matches("^(24h|24\\s*h|24\\s*horas)\\b.*")) return false;

        boolean kwHasNum = kwNorm.matches(".*\\b[2-9]\\b.*");
        boolean kwHasExtra = kwNorm.contains("extra");
        boolean kwHasPlus = kwNorm.contains("+") || kwNorm.contains("plus");

        // Isolamento rigoroso de canais numerados: "ESPN" nunca puxa ESPN 2/3/4/5/6/Extra!
        if (!kwHasNum && !kwHasExtra) {
            if (kwNorm.equals("espn") || kwNorm.equals("espn brasil") || kwNorm.equals("espn br")) {
                if (nmLow.matches(".*\\bespn\\s*([2-9]|extra)\\b.*")) return false;
                if (!kwHasPlus && nmLow.contains("espn+")) return false;
            } else if (kwNorm.equals("sportv") || kwNorm.equals("sport tv") || kwNorm.equals("stv")) {
                if (nmLow.matches(".*\\b(sportv|sport tv|stv)\\s*[2-9]\\b.*")) return false;
            } else if (kwNorm.equals("premiere") || kwNorm.equals("pfc")) {
                if (nmLow.matches(".*\\b(premiere|pfc)\\s*[2-9]\\b.*")) return false;
            } else if (kwNorm.contains("disney") || kwNorm.contains("star+") || kwNorm.contains("star plus")) {
                if (nmLow.matches(".*\\bespn\\s*([2-9]|extra)\\b.*")) return false;
            }
        }

        for (String al : expandBrAliases(rawKw)) {
            if (!kwHasPlus && al.equals("espn+") && (kwNorm.equals("espn") || kwNorm.equals("espn brasil"))) {
                continue;
            }
            if (containsWholeTerm(nmLow, al)) {
                return true;
            }
            if (!al.contains("+")) {
                String alC = al.replaceAll("[^a-z0-9]", "");
                if (alC.length() >= 6 && nmCompact.contains(alC)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void applyLiveChannelFilter(String q) {
        String low = normChannelKey(q);
        if (!low.isEmpty()) activeSportsChannelFilter = null;
        List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(liveCategoryChannelsAll);
        liveCategoryChannelsShown.clear();

        if (!low.isEmpty()) {
            String lowCompact = low.replaceAll("[^a-z0-9]", "");
            for (ChannelGrouper.GroupedChannel gc : grouped) {
                String nmLow = normChannelKey(gc.displayName);
                String nmCompact = nmLow.replaceAll("[^a-z0-9]", "");
                if (nmLow.contains(low) || (!lowCompact.isEmpty() && nmCompact.contains(lowCompact))) {
                    liveCategoryChannelsShown.add(gc);
                }
            }
        } else if (activeSportsChannelFilter != null && !activeSportsChannelFilter.isEmpty()) {
            List<List<String>> teamTermGroups = new ArrayList<>();
            List<String> broadcasterTerms = new ArrayList<>();
            for (String rawKw : activeSportsChannelFilter) {
                if (rawKw == null || rawKw.trim().isEmpty()) continue;
                if (rawKw.startsWith("team:")) {
                    List<String> variants = buildTeamSearchVariants(rawKw.substring(5));
                    if (!variants.isEmpty()) teamTermGroups.add(variants);
                } else {
                    broadcasterTerms.add(rawKw);
                }
            }

            List<ChannelGrouper.GroupedChannel> exactBothTeams = new ArrayList<>();
            List<ChannelGrouper.GroupedChannel> exactOneTeam = new ArrayList<>();
            List<ChannelGrouper.GroupedChannel> broadcasterHits = new ArrayList<>();

            for (ChannelGrouper.GroupedChannel gc : grouped) {
                String nmLow = normChannelKey(gc.displayName);
                if (nmLow.matches("^(24h|24\\s*h|24\\s*horas)\\b.*")) continue;
                String nmCompact = nmLow.replaceAll("[^a-z0-9]", "");
                String epgLow = normChannelKey(EpgHelper.getNow(gc.displayName));
                String combined = epgLow.isEmpty() ? nmLow : (nmLow + " " + epgLow);

                int teamHits = 0;
                for (List<String> variants : teamTermGroups) {
                    boolean matchedThisTeam = false;
                    for (String v : variants) {
                        if (containsWholeTerm(combined, v)) {
                            matchedThisTeam = true;
                            break;
                        }
                    }
                    if (matchedThisTeam) teamHits++;
                }

                if (teamTermGroups.size() >= 2 && teamHits >= 2) {
                    exactBothTeams.add(gc);
                } else if (teamHits >= 1) {
                    exactOneTeam.add(gc);
                }

                boolean bHit = false;
                for (String rawKw : broadcasterTerms) {
                    if (matchesBroadcasterStrict(nmLow, nmCompact, rawKw)) {
                        bHit = true;
                        break;
                    }
                }
                if (bHit) broadcasterHits.add(gc);
            }

            // Prioridade 1: canal(is) que citam EXATAMENTE os dois times (no nome do canal ou EPG ao vivo)
            if (!exactBothTeams.isEmpty()) {
                liveCategoryChannelsShown.addAll(exactBothTeams);
            // Prioridade 2: canal(is) que citam pelo menos um dos times (no nome do canal ou EPG ao vivo)
            } else if (!exactOneTeam.isEmpty()) {
                liveCategoryChannelsShown.addAll(exactOneTeam);
            // Prioridade 3: emissora exata (com isolamento rigoroso de numeração — sem listar toda a família ESPN)
            } else if (!broadcasterHits.isEmpty()) {
                liveCategoryChannelsShown.addAll(broadcasterHits);
            } else {
                activeSportsChannelFilter = null;
                liveCategoryChannelsShown.addAll(grouped);
            }
        } else {
            liveCategoryChannelsShown.addAll(grouped);
        }
        liveChannelAdapter.notifyDataSetChanged();
    }

    private static class CatStyle {
        int iconRes, bgStart, bgEnd, accent;
        CatStyle(int iconRes, String bgStart, String bgEnd, String accent) {
            this.iconRes = iconRes;
            this.bgStart = Color.parseColor(bgStart);
            this.bgEnd = Color.parseColor(bgEnd);
            this.accent = Color.parseColor(accent);
        }
    }

    private static CatStyle resolveLiveCategoryStyle(String rawName) {
        String s = rawName == null ? "" : rawName.toLowerCase(Locale.ROOT);
        if (s.contains("esport") || s.contains("sport") || s.contains("futebol") || s.contains("premiere") || s.contains("espn") || s.contains("combate") || s.contains("ufc") || s.contains("dazn") || s.contains("nba")) {
            return new CatStyle(R.drawable.ic_cat_sports, "#0E241C", "#091314", "#34D399");
        }
        if (s.contains("film") || s.contains("cine") || s.contains("telecine") || s.contains("hbo") || s.contains("max") || s.contains("movie")) {
            return new CatStyle(R.drawable.ic_cat_movies, "#251C0E", "#121014", "#D9A441");
        }
        if (s.contains("séri") || s.contains("seri") || s.contains("novela") || s.contains("dorama")) {
            return new CatStyle(R.drawable.ic_cat_series, "#211529", "#100E18", "#C084FC");
        }
        if (s.contains("notíci") || s.contains("notici") || s.contains("news") || s.contains("jornal") || s.contains("cnn") || s.contains("globonews")) {
            return new CatStyle(R.drawable.ic_cat_news, "#261217", "#130D14", "#F87171");
        }
        if (s.contains("infantil") || s.contains("kids") || s.contains("desenh") || s.contains("cartoon") || s.contains("disney") || s.contains("nick") || s.contains("gloob")) {
            return new CatStyle(R.drawable.ic_cat_kids, "#1B1630", "#0E0F1C", "#818CF8");
        }
        if (s.contains("doc") || s.contains("discovery") || s.contains("history") || s.contains("animal") || s.contains("natgeo") || s.contains("nature")) {
            return new CatStyle(R.drawable.ic_cat_docs, "#0D2229", "#0A1219", "#2DD4BF");
        }
        if (s.contains("abert") || s.contains("globo") || s.contains("sbt") || s.contains("record") || s.contains("band") || s.contains("redetv") || s.contains("regional")) {
            return new CatStyle(R.drawable.ic_cat_open, "#101E33", "#0B111D", "#60A5FA");
        }
        if (s.contains("músic") || s.contains("music") || s.contains("show") || s.contains("mtv") || s.contains("multishow")) {
            return new CatStyle(R.drawable.ic_cat_music, "#281326", "#130D18", "#F472B6");
        }
        if (s.contains("24h") || s.contains("24 hora") || s.contains("24/7")) {
            return new CatStyle(R.drawable.ic_cat_24h, "#221D11", "#101118", "#FBBF24");
        }
        if (s.contains("relig") || s.contains("gospel") || s.contains("crist") || s.contains("igreja")) {
            return new CatStyle(R.drawable.ic_cat_religion, "#1D1B2A", "#0E1019", "#E2B866");
        }
        if (s.contains("varied") || s.contains("entreten") || s.contains("bbb") || s.contains("reality") || s.contains("cultura") || s.contains("culin")) {
            return new CatStyle(R.drawable.ic_cat_variety, "#181E2E", "#0D111B", "#38BDF8");
        }
        return new CatStyle(R.drawable.ic_cat_globe, "#141A29", "#0B0F18", "#D9A441");
    }

    // ==================== 3. FILMES & SÉRIES (CARROSSÉIS POR GÊNERO, SEM FILTROS) ====================
    private FrameLayout buildStartupCurtain() {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(Color.BLACK);
        SurubimIntroView introView = new SurubimIntroView(this);
        introView.setTag("sb_intro_view");
        f.addView(introView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        f.setClickable(true);
        return f;
    }

    private void maybeDismissStartupCurtain() {
        if (!startupRailsReady || !startupHeroReady) return;
        long elapsed = System.currentTimeMillis() - startupShownAt;
        long waitMore = Math.max(0L, 3550L - elapsed);
        handler.postDelayed(this::dismissStartupCurtain, waitMore);
    }

    private void dismissStartupCurtain() {
        if (startupCurtainDismissed || startupCurtain == null) return;
        startupCurtainDismissed = true;
        if (!profilePickedThisSession && !ProfileManager.getDisplayProfiles(this).isEmpty()) {
            // Aguarda suavemente na própria vinheta oficial (até +3.5s se necessário) até o 1º banner estar pronto em RAM
            ProfilePickerHelper.waitUntilBannerReady(this, 3500L, () -> {
                if (isFinishing() || isDestroyed()) return;
                profilePickedThisSession = true;
                ProfilePickerHelper.showPickerDialog(this, this::loadHomeContent);
                handler.postDelayed(() -> {
                    if (startupCurtain == null) return;
                    View iv = startupCurtain.findViewWithTag("sb_intro_view");
                    if (iv instanceof SurubimIntroView) ((SurubimIntroView) iv).stopIntro();
                    startupCurtain.setVisibility(View.GONE);
                }, 260);
            });
            return;
        }
        startupCurtain.animate().alpha(0f).scaleX(1.04f).scaleY(1.04f).setDuration(420).withEndAction(() -> {
            View iv = startupCurtain.findViewWithTag("sb_intro_view");
            if (iv instanceof SurubimIntroView) ((SurubimIntroView) iv).stopIntro();
            startupCurtain.setVisibility(View.GONE);
        }).start();
    }

    // ==================== 3. FILMES / SÉRIES (INSTÂNCIAS PERSISTENTES INDEPENDENTES) ====================
    private static class GenreRailData {
        String title;
        List<CatalogDb.Item> items;
        boolean ranked;
        GenreRailData(String title, List<CatalogDb.Item> items) { this(title, items, false); }
        GenreRailData(String title, List<CatalogDb.Item> items, boolean ranked) {
            this.title = title; this.items = items; this.ranked = ranked;
        }
    }

    private final class ExploreTabHolder {
        final int tabType;
        final FrameLayout root;
        private TextView tvExpTitle;
        private AmbientHeroGlowView expAmbientBg;
        private View expTopSpacer, expTopDivider;
        private ImageView ivExpHeroBack, ivExpHeroFront, ivExpHeroLogo, ivExpHeroFavIcon;
        private TextView tvExpHeroTitle, tvExpHeroMeta, tvExpHeroFavLabel;
        private LinearLayout expHeroPlayBtn, expHeroFavBtn, expHeroDots;
        private final List<CatalogDb.Item> expHeroItems = new ArrayList<>();
        private int expHeroIdx = 0;
        private float expHeroTouchX = 0f, expHeroTouchY = 0f;
        private boolean expHeroSwiping = false;
        private LinearLayout expRailsBox;
        private ScrollView expScroll;
        private LinearLayout exploreTopHdr;
        private int expType;
        private volatile boolean loaded = false;
        private volatile boolean loading = false;
        private volatile boolean loadedKidsState = false;
        private int loadSeq = 0;

        ExploreTabHolder(int type) {
            this.tabType = type;
            this.expType = type;
            this.root = buildExploreView();
            if (tvExpTitle != null) tvExpTitle.setText(type == 1 ? "Filmes" : "Séries");
        }

        void applyInsets(int top, int bottom) {
            int clearance = dp(100) + bottom;
            if (exploreTopHdr != null) exploreTopHdr.setPadding(dp(16), top + dp(10), dp(16), dp(10));
            if (expTopSpacer != null && expTopSpacer.getLayoutParams() != null) {
                expTopSpacer.getLayoutParams().height = top + dp(62);
                expTopSpacer.requestLayout();
            }
            }

        void invalidate() {
            loadSeq++;
            loaded = false;
            loading = false;
        }

    private FrameLayout buildExploreView() {
        FrameLayout container = new FrameLayout(MainActivity.this);

        expScroll = new ScrollView(MainActivity.this);
        expScroll.setVerticalScrollBarEnabled(false);
        container.addView(expScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout expCanvas = new FrameLayout(MainActivity.this);
        expScroll.addView(expCanvas, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Aura ambiente localizada estilo Netflix (zero pixelização, concentrada atrás do Hero)
        expAmbientBg = new AmbientHeroGlowView(MainActivity.this);
        expAmbientBg.setGlowColor(Color.parseColor("#1B2D45"), false);
        expCanvas.addView(expAmbientBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(520), Gravity.TOP));

        LinearLayout col = new LinearLayout(MainActivity.this);
        col.setOrientation(LinearLayout.VERTICAL);
        expCanvas.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        expTopSpacer = new View(MainActivity.this);
        col.addView(expTopSpacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(66)));

        // Hero Card Emoldurado dedicado de Filmes / Séries com Logo Oficial TMDb
        FrameLayout hero = new FrameLayout(MainActivity.this);
        hero.setBackgroundResource(R.drawable.bg_netflix_hero_card);
        hero.setClipToOutline(true);
        hero.setElevation(dp(8));

        ivExpHeroBack = new ImageView(MainActivity.this);
        ivExpHeroBack.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivExpHeroBack.setBackgroundColor(Color.parseColor("#0D121D"));
        hero.addView(ivExpHeroBack, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ivExpHeroFront = new ImageView(MainActivity.this);
        ivExpHeroFront.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(ivExpHeroFront, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View botFade = new View(MainActivity.this);
        botFade.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.parseColor("#6607090E"), Color.parseColor("#DB07090E"), Color.parseColor("#F507090E")}));
        hero.addView(botFade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260), Gravity.BOTTOM));

        ImageView cardMark = new ImageView(MainActivity.this);
        cardMark.setImageResource(R.drawable.logo_mark);
        cardMark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams cmlp = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.START);
        cmlp.setMargins(dp(14), dp(14), 0, 0);
        hero.addView(cardMark, cmlp);

        LinearLayout heroInfo = new LinearLayout(MainActivity.this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setGravity(Gravity.CENTER_HORIZONTAL);
        heroInfo.setPadding(dp(16), 0, dp(16), dp(16));

        ivExpHeroLogo = new ImageView(MainActivity.this);
        ivExpHeroLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivExpHeroLogo.setAdjustViewBounds(true);
        ivExpHeroLogo.setVisibility(View.GONE);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(250), dp(82));
        logoLp.bottomMargin = dp(8);
        heroInfo.addView(ivExpHeroLogo, logoLp);

        tvExpHeroTitle = new TextView(MainActivity.this);
        tvExpHeroTitle.setText("");
        tvExpHeroTitle.setTextColor(Color.WHITE);
        tvExpHeroTitle.setTextSize(28);
        tvExpHeroTitle.setMaxLines(2);
        tvExpHeroTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvExpHeroTitle.setGravity(Gravity.CENTER);
        tvExpHeroTitle.setShadowLayer(10f, 0f, 2f, Color.parseColor("#DD000000"));
        tvExpHeroTitle.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        tvExpHeroTitle.setPadding(dp(8), dp(2), dp(8), dp(6));
        heroInfo.addView(tvExpHeroTitle);

        tvExpHeroMeta = new TextView(MainActivity.this);
        tvExpHeroMeta.setTextColor(Color.parseColor("#E6ECF7"));
        tvExpHeroMeta.setTextSize(13f);
        tvExpHeroMeta.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvExpHeroMeta.setGravity(Gravity.CENTER);
        tvExpHeroMeta.setPadding(0, 0, 0, dp(14));
        heroInfo.addView(tvExpHeroMeta);

        expHeroPlayBtn = new LinearLayout(MainActivity.this);
        expHeroPlayBtn.setOrientation(LinearLayout.HORIZONTAL);
        expHeroPlayBtn.setGravity(Gravity.CENTER);
        expHeroPlayBtn.setBackgroundResource(R.drawable.bg_netflix_btn_primary);
        ImageView icP = new ImageView(MainActivity.this);
        icP.setImageResource(R.drawable.ic_play_dark);
        expHeroPlayBtn.addView(icP, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView tvP = new TextView(MainActivity.this);
        tvP.setText("Assistir");
        tvP.setTextColor(Color.parseColor("#0B0D14"));
        tvP.setTextSize(15);
        tvP.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvP.setPadding(dp(8), 0, 0, 0);
        expHeroPlayBtn.addView(tvP);
        heroInfo.addView(expHeroPlayBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        expHeroFavBtn = new LinearLayout(MainActivity.this);
        expHeroFavBtn.setOrientation(LinearLayout.HORIZONTAL);
        expHeroFavBtn.setGravity(Gravity.CENTER);
        expHeroFavBtn.setBackgroundResource(R.drawable.bg_netflix_btn_secondary);
        ivExpHeroFavIcon = new ImageView(MainActivity.this);
        ivExpHeroFavIcon.setImageResource(R.drawable.ic_plus);
        ivExpHeroFavIcon.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        expHeroFavBtn.addView(ivExpHeroFavIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));
        tvExpHeroFavLabel = new TextView(MainActivity.this);
        tvExpHeroFavLabel.setText("Minha lista");
        tvExpHeroFavLabel.setTextColor(Color.WHITE);
        tvExpHeroFavLabel.setTextSize(14.5f);
        tvExpHeroFavLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvExpHeroFavLabel.setPadding(dp(8), 0, 0, 0);
        expHeroFavBtn.addView(tvExpHeroFavLabel);
        LinearLayout.LayoutParams hflp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        hflp.topMargin = dp(10);
        heroInfo.addView(expHeroFavBtn, hflp);

        hero.addView(heroInfo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        hero.setClickable(true);
        hero.setOnTouchListener((v, ev) -> {
            if (expHeroItems.size() <= 1) return false;
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                expHeroTouchX = ev.getX(); expHeroTouchY = ev.getY(); expHeroSwiping = false;
                return true;
            } else if (act == MotionEvent.ACTION_MOVE) {
                float dx = ev.getX() - expHeroTouchX;
                float dy = ev.getY() - expHeroTouchY;
                if (!expHeroSwiping && Math.abs(dx) > dp(12) && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                    expHeroSwiping = true;
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                }
                return expHeroSwiping;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
                float dx = ev.getX() - expHeroTouchX;
                if (expHeroSwiping && Math.abs(dx) > dp(36)) {
                    expHeroIdx = (dx < 0)
                            ? (expHeroIdx + 1) % expHeroItems.size()
                            : (expHeroIdx - 1 + expHeroItems.size()) % expHeroItems.size();
                    bindExploreHero(expHeroIdx);
                    expHeroSwiping = false;
                    return true;
                }
                expHeroSwiping = false;
                if (act == MotionEvent.ACTION_UP && Math.abs(dx) < dp(12) && expHeroIdx < expHeroItems.size()) {
                    openItem(expHeroItems.get(expHeroIdx));
                }
                return true;
            }
            return false;
        });

        LinearLayout.LayoutParams heroCardLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiScale.heroHeightPx(MainActivity.this, 486));
        heroCardLp.setMargins(dp(16), dp(6), dp(16), dp(8));
        col.addView(hero, heroCardLp);

        expHeroDots = new LinearLayout(MainActivity.this);
        expHeroDots.setOrientation(LinearLayout.HORIZONTAL);
        expHeroDots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dotsLp.bottomMargin = dp(6);
        col.addView(expHeroDots, dotsLp);

        expRailsBox = new LinearLayout(MainActivity.this);
        expRailsBox.setOrientation(LinearLayout.VERTICAL);
        expRailsBox.setPadding(0, dp(2), 0, dp(28));
        col.addView(expRailsBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Barra superior Sticky idêntica à Home (Logo S + Filmes/Séries | Download + Perfil)
        LinearLayout topOverlayWrap = new LinearLayout(MainActivity.this);
        topOverlayWrap.setOrientation(LinearLayout.VERTICAL);
        topOverlayWrap.setElevation(dp(8));

        exploreTopHdr = new LinearLayout(MainActivity.this);
        exploreTopHdr.setOrientation(LinearLayout.HORIZONTAL);
        exploreTopHdr.setGravity(Gravity.CENTER_VERTICAL);
        exploreTopHdr.setPadding(dp(16), dp(12), dp(16), dp(10));
        exploreTopHdr.setBackgroundColor(Color.TRANSPARENT);

        ImageView expMark = new ImageView(MainActivity.this);
        expMark.setImageResource(R.drawable.logo_mark);
        expMark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        exploreTopHdr.addView(expMark, new LinearLayout.LayoutParams(dp(34), dp(34)));

        tvExpTitle = new TextView(MainActivity.this);
        tvExpTitle.setTextColor(Color.WHITE);
        tvExpTitle.setTextSize(21);
        tvExpTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvExpTitle.setPadding(dp(10), 0, 0, 0);
        exploreTopHdr.addView(tvExpTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout expLivePill = makeTopLiveTvPill();
        LinearLayout.LayoutParams elplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(29));
        elplp.rightMargin = dp(6);
        exploreTopHdr.addView(expLivePill, elplp);

        FrameLayout expSpBtn = makeTopSportsBtn();
        LinearLayout.LayoutParams esplp = new LinearLayout.LayoutParams(dp(38), dp(38));
        esplp.rightMargin = dp(2);
        exploreTopHdr.addView(expSpBtn, esplp);

        FrameLayout dBtn = new FrameLayout(MainActivity.this);
        dBtn.setOnClickListener(v -> selectTab(4));
        ImageView icDl = new ImageView(MainActivity.this);
        icDl.setImageResource(R.drawable.ic_download);
        icDl.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        dBtn.addView(icDl, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(dp(40), dp(40));
        sblp.rightMargin = dp(8);
        exploreTopHdr.addView(dBtn, sblp);

        FrameLayout prof = makeTopProfileBtn();
        exploreTopHdr.addView(prof, new LinearLayout.LayoutParams(dp(28), dp(28)));
        topOverlayWrap.addView(exploreTopHdr, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        expTopDivider = new View(MainActivity.this);
        expTopDivider.setBackgroundColor(Color.parseColor("#24FFFFFF"));
        expTopDivider.setAlpha(0f);
        topOverlayWrap.addView(expTopDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        container.addView(topOverlayWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        expScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (expScroll == null || exploreTopHdr == null) return;
            int sy = expScroll.getScrollY();
            float t = Math.min(1f, Math.max(0f, sy / (float) Math.max(1, dp(130))));
            exploreTopHdr.setBackgroundColor(Color.argb(Math.round(t * 232f), 7, 9, 14));
            if (expTopDivider != null) expTopDivider.setAlpha(t * 0.85f);
            if (expAmbientBg != null) {
                expAmbientBg.setTranslationY(sy * 0.28f);
                expAmbientBg.setAlpha(1f - t * 0.42f);
            }
        });

        return container;
    }

    private void applyExpAmbientColor(int topColor) {
        if (expAmbientBg == null) return;
        expAmbientBg.setGlowColor(topColor, true);
    }

    private void updateExpHeroFavVisual(boolean fav) {
        if (ivExpHeroFavIcon == null || tvExpHeroFavLabel == null) return;
        ivExpHeroFavIcon.setImageResource(fav ? R.drawable.ic_check : R.drawable.ic_plus);
        ivExpHeroFavIcon.setColorFilter(fav ? Color.parseColor("#E8BC66") : Color.WHITE, PorterDuff.Mode.SRC_IN);
        tvExpHeroFavLabel.setText(fav ? "Na lista" : "Minha lista");
    }

    private void crossfadeExpHeroBitmap(Bitmap nextBmp) {
        if (ivExpHeroFront == null || ivExpHeroBack == null) return;
        if (ivExpHeroFront.getDrawable() != null) {
            ivExpHeroBack.setImageDrawable(ivExpHeroFront.getDrawable());
        }
        ivExpHeroFront.animate().cancel();
        ivExpHeroFront.setAlpha(0f);
        ivExpHeroFront.setImageBitmap(nextBmp);
        ivExpHeroFront.animate().alpha(1f).setDuration(380).start();
        if (nextBmp != null) applyExpAmbientColor(extractAmbientColor(nextBmp));
    }

    private void bindExploreHero(int idx) {
        if (idx < 0 || idx >= expHeroItems.size()) return;
        final CatalogDb.Item it = expHeroItems.get(idx);
        final int expectedIdx = idx;
        final int expectedType = expType;

        tvExpHeroTitle.setText(cleanDisplayTitle(it.name));
        tvExpHeroTitle.setVisibility(View.GONE);
        if (ivExpHeroLogo != null) {
            ivExpHeroLogo.animate().cancel();
            ivExpHeroLogo.setImageBitmap(null);
            ivExpHeroLogo.setVisibility(View.GONE);
        }
        tvExpHeroMeta.setText(it.type == 2 ? "Série" : "Filme");

        expHeroPlayBtn.setOnClickListener(v -> openItem(it));
        expHeroFavBtn.setOnClickListener(v -> AppExecutors.io(() -> {
            boolean nowFav = CatalogDb.get(MainActivity.this).toggleFavorite(it);
            CloudSyncHelper.pushAsync(MainActivity.this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (expHeroIdx == expectedIdx && expType == expectedType) updateExpHeroFavVisual(nowFav);
                Toast.makeText(MainActivity.this, nowFav ? "Salvo na Minha Lista" : "Removido da Minha Lista", Toast.LENGTH_SHORT).show();
            });
        }));

        AppExecutors.io(() -> {
            boolean fav = CatalogDb.get(MainActivity.this).isFavorite(it);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || expHeroIdx != expectedIdx || expType != expectedType) return;
                updateExpHeroFavVisual(fav);
            });
        });

        expHeroDots.removeAllViews();
        for (int i = 0; i < expHeroItems.size(); i++) {
            final int target = i;
            View d = new View(MainActivity.this);
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(4));
            gd.setColor(i == idx ? Color.parseColor(ProfileManager.isKidsMode(MainActivity.this) ? "#38BDF8" : "#D9A441") : Color.parseColor("#55FFFFFF"));
            d.setBackground(gd);
            d.setOnClickListener(v -> {
                expHeroIdx = target;
                bindExploreHero(target);
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(i == idx ? dp(24) : dp(7), dp(5));
            dlp.setMargins(dp(3), 0, dp(3), 0);
            expHeroDots.addView(d, dlp);
        }

        CatalogDb.TmdbEntry pre = TmdbClient.getCachedEntry(MainActivity.this, it.type, it.name, it.grp);
        if (pre != null) {
            tvExpHeroMeta.setText(formatCleanHeroMeta(it.type == 2 ? "Série" : "Filme", pre));
        } else {
            TmdbClient.fetchDetails(MainActivity.this, it.type, it.name, it.grp, entry -> {
                if (isFinishing() || isDestroyed() || expHeroIdx != expectedIdx || expType != expectedType) return;
                if (entry != null) tvExpHeroMeta.setText(formatCleanHeroMeta(it.type == 2 ? "Série" : "Filme", entry));
            });
        }

        TmdbClient.HeroArt preArt = TmdbClient.getCachedHeroArt(it.type, it.name);
        if (preArt != null) {
            applyExpHeroArtToViews(preArt, pre, it, expectedIdx, expectedType);
        } else {
            TmdbClient.fetchHeroArt(MainActivity.this, it.type, it.name, it.grp, art -> {
                if (isFinishing() || isDestroyed() || expHeroIdx != expectedIdx || expType != expectedType) return;
                CatalogDb.TmdbEntry curEntry = TmdbClient.getCachedEntry(MainActivity.this, it.type, it.name, it.grp);
                if (curEntry != null) {
                    applyExpHeroArtToViews(art, curEntry, it, expectedIdx, expectedType);
                } else {
                    TmdbClient.fetchDetails(MainActivity.this, it.type, it.name, it.grp, entry -> {
                        if (isFinishing() || isDestroyed() || expHeroIdx != expectedIdx || expType != expectedType) return;
                        if (entry != null) tvExpHeroMeta.setText(formatCleanHeroMeta(it.type == 2 ? "Série" : "Filme", entry));
                        applyExpHeroArtToViews(art, entry, it, expectedIdx, expectedType);
                    });
                }
            });
        }
    }

    private void applyExpHeroArtToViews(TmdbClient.HeroArt art, CatalogDb.TmdbEntry entry, CatalogDb.Item it, int expectedIdx, int expectedType) {
        if (art != null && art.isTextless && art.artworkUrl != null && !art.artworkUrl.isEmpty()) {
            Bitmap cachedBg = ImageLoader.get(MainActivity.this).getCachedHero(art.artworkUrl);
            if (cachedBg != null) {
                crossfadeExpHeroBitmap(cachedBg);
            } else {
                ImageLoader.get(MainActivity.this).loadHeroWithCallback(art.artworkUrl, bmp -> {
                    if (isFinishing() || isDestroyed() || expHeroIdx != expectedIdx || expType != expectedType) return;
                    if (bmp != null) crossfadeExpHeroBitmap(bmp);
                });
            }
            if (art.logoUrl != null && !art.logoUrl.isEmpty() && ivExpHeroLogo != null) {
                Bitmap cachedLogo = ImageLoader.get(MainActivity.this).getCachedHero(art.logoUrl);
                if (cachedLogo != null) {
                    ivExpHeroLogo.setImageBitmap(cachedLogo);
                    ivExpHeroLogo.setAlpha(1f);
                    ivExpHeroLogo.setVisibility(View.VISIBLE);
                    tvExpHeroTitle.setVisibility(View.GONE);
                } else {
                    ImageLoader.get(MainActivity.this).loadHeroWithCallback(art.logoUrl, bmp -> {
                        if (isFinishing() || isDestroyed() || expHeroIdx != expectedIdx || expType != expectedType || ivExpHeroLogo == null) return;
                        if (bmp != null) {
                            ivExpHeroLogo.setImageBitmap(bmp);
                            ivExpHeroLogo.setAlpha(0f);
                            ivExpHeroLogo.setVisibility(View.VISIBLE);
                            tvExpHeroTitle.setVisibility(View.GONE);
                            ivExpHeroLogo.animate().alpha(1f).setDuration(220).start();
                        } else {
                            tvExpHeroTitle.setVisibility(View.VISIBLE);
                        }
                    });
                }
            } else {
                tvExpHeroTitle.setVisibility(View.VISIBLE);
            }
        } else {
            String bgUrl = TmdbClient.toHeroVerticalUrl(entry, it.logo);
            if (ivExpHeroLogo != null) ivExpHeroLogo.setVisibility(View.GONE);
            if (bgUrl != null && bgUrl.startsWith("http")) {
                tvExpHeroTitle.setVisibility(View.GONE);
                Bitmap cachedBg = ImageLoader.get(MainActivity.this).getCachedHero(bgUrl);
                if (cachedBg != null) {
                    crossfadeExpHeroBitmap(cachedBg);
                } else {
                    ImageLoader.get(MainActivity.this).loadHeroWithCallback(bgUrl, bmp -> {
                        if (isFinishing() || isDestroyed() || expHeroIdx != expectedIdx || expType != expectedType) return;
                        if (bmp != null) crossfadeExpHeroBitmap(bmp);
                        else tvExpHeroTitle.setVisibility(View.VISIBLE);
                    });
                }
            } else {
                tvExpHeroTitle.setVisibility(View.VISIBLE);
            }
        }
    }


    void loadIfNeeded() {
        final boolean kidsNow = ProfileManager.isKidsMode(MainActivity.this);
        if (loaded && loadedKidsState == kidsNow && expRailsBox.getChildCount() > 0) return;
        if (loading && loadedKidsState == kidsNow) return;
        loading = true;
        loadedKidsState = kidsNow;
        final int mySeq = ++loadSeq;
        final int type = this.tabType;
        tvExpTitle.setText(type == 1 ? "Filmes" : "Séries");

        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(MainActivity.this);
            boolean kidsMode = ProfileManager.isKidsMode(MainActivity.this);
            boolean hideAdult = ApiClient.prefs(MainActivity.this).getBoolean("hide_adult", true);
            List<GenreRailData> rails = new ArrayList<>();

            List<CatalogDb.Item> basePool = kidsMode ? collectKidsPool(db, type, 28) : filterAdultItems(db.queryPage(type, "Todos", 24, 0));
            List<String> trending = kidsMode ? Collections.emptyList() : TmdbClient.fetchTrendingTitlesSync(MainActivity.this, type);
            List<CatalogDb.Item> top10 = matchCatalogTop10(db, type, trending, basePool);

            List<CatalogDb.Item> heroPool = new ArrayList<>();
            for (CatalogDb.Item it : top10) {
                if (heroPool.size() >= 6) break;
                heroPool.add(it);
            }
            if (heroPool.isEmpty()) {
                for (CatalogDb.Item it : basePool) {
                    if (heroPool.size() >= 6) break;
                    heroPool.add(it);
                }
            }

            List<CatalogDb.Item> cont = filterAdultItems(db.getContinueByType(type, 10));
            if (!cont.isEmpty()) rails.add(new GenreRailData("Continuar assistindo", cont, false));

            if (!top10.isEmpty()) {
                if (type == 1) TmdbClient.prewarmTop10RemainingAsync(MainActivity.this, top10, null, 0);
                else TmdbClient.prewarmTop10RemainingAsync(MainActivity.this, null, top10, 0);
                rails.add(new GenreRailData(type == 1 ? "Top 10 Filmes em Alta" : "Top 10 Séries em Alta", top10, true));
            }

            List<CatalogDb.Item> favs = filterAdultItems(db.getFavoritesByType(type));
            if (!favs.isEmpty()) rails.add(new GenreRailData("Minha lista", favs, false));

            List<String> groups = db.getGroups(type);
            int maxGenreRails = 12;
            int added = 0;
            for (String rawG : groups) {
                if (added >= maxGenreRails) break;
                if (rawG == null || rawG.trim().isEmpty()) continue;
                String label = cleanGroup(rawG);
                if (label.equalsIgnoreCase("Todos") || label.equalsIgnoreCase("Favoritos")) continue;
                if (kidsMode) { if (!KidsContentFilter.isKidsGroupAllowed(rawG)) continue; } else if (hideAdult && AdultContentFilter.isAdultGroup(rawG)) continue;
                List<CatalogDb.Item> items = filterAdultItems(db.queryPage(type, rawG, 14, 0));
                if (items.size() >= 3) {
                    rails.add(new GenreRailData(label, items, false));
                    added++;
                }
            }
            if (rails.isEmpty() && !basePool.isEmpty()) {
                rails.add(new GenreRailData(type == 1 ? "Filmes em Destaque" : "Séries em Destaque", basePool, false));
            }

            // Pre-aquece poster vertical + logo transparente do 1o destaque da aba Filmes/Series
            if (!heroPool.isEmpty()) {
                TmdbClient.prewarmHomeSync(MainActivity.this, heroPool.subList(0, Math.min(3, heroPool.size())), null, null, 1800L);
            }

            runOnUiThread(() -> {
                loading = false;
                if (isFinishing() || isDestroyed() || mySeq != loadSeq) return;
                loaded = true;
                expHeroItems.clear();
                expHeroItems.addAll(heroPool);
                expHeroIdx = 0;
                if (!expHeroItems.isEmpty()) bindExploreHero(0);

                expRailsBox.removeAllViews();
                for (GenreRailData r : rails) {
                    addPosterRailTo(expRailsBox, r.title, r.items, r.ranked);
                }
                TextView cue = new TextView(MainActivity.this);
                cue.setText("Procurando um título específico? Toque aqui para buscar");
                cue.setGravity(Gravity.CENTER);
                cue.setTextColor(Color.parseColor("#8D97AB"));
                cue.setTextSize(12.5f);
                cue.setPadding(dp(20), dp(22), dp(20), dp(12));
                cue.setOnClickListener(v -> openSearchOverlay());
                expRailsBox.addView(cue);
            });
        });
    }


    }

    private void addPosterRailTo(LinearLayout targetBox, String title, List<CatalogDb.Item> items, boolean ranked) {
        TextView hdr = new TextView(this);
        hdr.setText(title);
        hdr.setTextColor(Color.WHITE);
        hdr.setTextSize(UiScale.ssp(this, 16.5f));
        hdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hdr.setPadding(dp(16), dp(16), dp(16), dp(10));
        targetBox.addView(hdr);

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rv.setClipToPadding(false);
        if (ranked) {
            rv.setPadding(dp(12), 0, dp(24), dp(8));
            rv.setAdapter(new Top10ShowcaseAdapter(items));
            new androidx.recyclerview.widget.LinearSnapHelper().attachToRecyclerView(rv);
            targetBox.addView(rv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            rv.setPadding(dp(12), 0, dp(12), dp(4));
            rv.setAdapter(new RailAdapter(items, false));
            targetBox.addView(rv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiScale.sdp(this, 186)));
        }
    }

    // ==================== 4. DOWNLOADS OFFLINE (2 ESTÁGIOS OLED + DOWNLOAD INTELIGENTE) ====================
    private LinearLayout buildDownloadsView() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Color.BLACK);

        dlStageContainer = new FrameLayout(this);
        dlStageContainer.setBackgroundColor(Color.BLACK);

        // ---------- ESTÁGIO 1: BOAS-VINDAS MINIMALISTA OLED (1ª VISITA) ----------
        dlOnboardingView = new LinearLayout(this);
        dlOnboardingView.setOrientation(LinearLayout.VERTICAL);
        dlOnboardingView.setBackgroundColor(Color.BLACK);

        dlOnboardingTopHdr = new LinearLayout(this);
        dlOnboardingTopHdr.setOrientation(LinearLayout.HORIZONTAL);
        dlOnboardingTopHdr.setGravity(Gravity.CENTER_VERTICAL);
        dlOnboardingTopHdr.setPadding(dp(20), dp(18), dp(18), dp(12));

        TextView tvOnbTitle = new TextView(this);
        tvOnbTitle.setText("Downloads");
        tvOnbTitle.setTextColor(Color.WHITE);
        tvOnbTitle.setTextSize(26);
        tvOnbTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        dlOnboardingTopHdr.addView(tvOnbTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        dlOnboardingTopHdr.addView(makeTopProfileBtn(), new LinearLayout.LayoutParams(dp(38), dp(38)));
        dlOnboardingView.addView(dlOnboardingTopHdr, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout onbCenter = new LinearLayout(this);
        onbCenter.setOrientation(LinearLayout.VERTICAL);
        onbCenter.setGravity(Gravity.CENTER);
        onbCenter.setPadding(dp(28), dp(8), dp(28), dp(104));
        onbCenter.setClipChildren(false);
        onbCenter.setClipToPadding(false);

        // Estante matte minimalista de 3 cartazes reais (zero brilho dourado, zero aura)
        FrameLayout fanBox = new FrameLayout(this);
        fanBox.setClipChildren(false);
        fanBox.setClipToPadding(false);

        ivDlOnboardLeft = makeOnboardPosterCard(dp(102), dp(152), dp(14), "#22FFFFFF", 0.68f);
        ivDlOnboardLeft.setRotation(-11f);
        ivDlOnboardLeft.setTranslationX(-dp(54));
        ivDlOnboardLeft.setTranslationY(dp(10));
        FrameLayout.LayoutParams lpLeft = new FrameLayout.LayoutParams(dp(102), dp(152), Gravity.CENTER);
        fanBox.addView(ivDlOnboardLeft, lpLeft);

        ivDlOnboardRight = makeOnboardPosterCard(dp(102), dp(152), dp(14), "#22FFFFFF", 0.68f);
        ivDlOnboardRight.setRotation(11f);
        ivDlOnboardRight.setTranslationX(dp(54));
        ivDlOnboardRight.setTranslationY(dp(10));
        FrameLayout.LayoutParams lpRight = new FrameLayout.LayoutParams(dp(102), dp(152), Gravity.CENTER);
        fanBox.addView(ivDlOnboardRight, lpRight);

        ivDlOnboardCenter = makeOnboardPosterCard(dp(124), dp(184), dp(16), "#33FFFFFF", 1f);
        ivDlOnboardCenter.setElevation(dp(10));
        FrameLayout.LayoutParams lpCenter = new FrameLayout.LayoutParams(dp(124), dp(184), Gravity.CENTER);
        fanBox.addView(ivDlOnboardCenter, lpCenter);

        // Medalha circular discreta em vidro escuro fosco (sem dourado brilhante)
        FrameLayout badgeCircle = new FrameLayout(this);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(Color.parseColor("#E614161E"));
        badgeBg.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        badgeCircle.setBackground(badgeBg);
        badgeCircle.setElevation(dp(14));
        ImageView ivBadgeDl = new ImageView(this);
        ivBadgeDl.setImageResource(R.drawable.ic_download);
        ivBadgeDl.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        badgeCircle.addView(ivBadgeDl, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        FrameLayout.LayoutParams lpBadge = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER);
        lpBadge.topMargin = dp(86);
        fanBox.addView(badgeCircle, lpBadge);

        LinearLayout.LayoutParams fanLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(232));
        onbCenter.addView(fanBox, fanLp);

        TextView tvOnbHeadline = new TextView(this);
        tvOnbHeadline.setText("Assista onde não há sinal");
        tvOnbHeadline.setGravity(Gravity.CENTER);
        tvOnbHeadline.setTextColor(Color.WHITE);
        tvOnbHeadline.setTextSize(21);
        tvOnbHeadline.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlLp.topMargin = dp(20);
        onbCenter.addView(tvOnbHeadline, hlLp);

        TextView tvOnbSub = new TextView(this);
        tvOnbSub.setText("Seus filmes e episódios favoritos ficam salvos aqui para tocar instantaneamente.");
        tvOnbSub.setGravity(Gravity.CENTER);
        tvOnbSub.setTextColor(Color.parseColor("#8E98AB"));
        tvOnbSub.setTextSize(13.5f);
        tvOnbSub.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(10);
        onbCenter.addView(tvOnbSub, subLp);

        TextView btnOnbCta = new TextView(this);
        btnOnbCta.setText("Encontrar algo para baixar");
        btnOnbCta.setGravity(Gravity.CENTER);
        btnOnbCta.setTextColor(Color.parseColor("#0A0B0F"));
        btnOnbCta.setTextSize(14.5f);
        btnOnbCta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnOnbCta.setPadding(dp(28), 0, dp(28), 0);
        GradientDrawable ctaBg = new GradientDrawable();
        ctaBg.setColor(Color.WHITE);
        ctaBg.setCornerRadius(dp(26));
        btnOnbCta.setBackground(ctaBg);
        btnOnbCta.setOnClickListener(v -> {
            SmartDownloadEngine.markOnboardingSeen(MainActivity.this);
            transitionDownloadsOnboardingToHub();
        });
        LinearLayout.LayoutParams ctaLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
        ctaLp.topMargin = dp(28);
        ctaLp.gravity = Gravity.CENTER_HORIZONTAL;
        onbCenter.addView(btnOnbCta, ctaLp);

        dlOnboardingView.addView(onbCenter, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        dlStageContainer.addView(dlOnboardingView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------- ESTÁGIO 2: HUB DOWNLOADS (FUSÃO 5 + 3, CABEÇALHO LIMPO) ----------
        dlHubView = new LinearLayout(this);
        dlHubView.setOrientation(LinearLayout.VERTICAL);
        dlHubView.setBackgroundColor(Color.BLACK);

        downloadsTopHdr = new LinearLayout(this);
        downloadsTopHdr.setOrientation(LinearLayout.HORIZONTAL);
        downloadsTopHdr.setGravity(Gravity.CENTER_VERTICAL);
        downloadsTopHdr.setPadding(dp(20), dp(18), dp(18), dp(12));

        TextView tvHubTitle = new TextView(this);
        tvHubTitle.setText("Downloads");
        tvHubTitle.setTextColor(Color.WHITE);
        tvHubTitle.setTextSize(25);
        tvHubTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        downloadsTopHdr.addView(tvHubTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Botão engrenagem fino (abre configurações de Downloads: Wi-Fi, Inteligente, Limpar)
        FrameLayout btnGear = new FrameLayout(this);
        GradientDrawable gearBg = new GradientDrawable();
        gearBg.setShape(GradientDrawable.OVAL);
        gearBg.setColor(Color.parseColor("#14161E"));
        gearBg.setStroke(dp(1), Color.parseColor("#1FFFFFFF"));
        btnGear.setBackground(gearBg);
        ImageView ivGear = new ImageView(this);
        ivGear.setImageResource(R.drawable.ic_gear_24);
        ivGear.setColorFilter(Color.parseColor("#D8DFEC"), PorterDuff.Mode.SRC_IN);
        btnGear.addView(ivGear, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        btnGear.setOnClickListener(v -> showDownloadsSettingsDialog());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(38), dp(38));
        glp.rightMargin = dp(10);
        downloadsTopHdr.addView(btnGear, glp);

        downloadsTopHdr.addView(makeTopProfileBtn(), new LinearLayout.LayoutParams(dp(38), dp(38)));
        dlHubView.addView(downloadsTopHdr, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dlHubScroll = new androidx.core.widget.NestedScrollView(this);
        dlHubScroll.setClipToPadding(false);
        dlHubScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        dlHubScroll.setPadding(0, dp(4), 0, dp(112));

        dlHubContent = new LinearLayout(this);
        dlHubContent.setOrientation(LinearLayout.VERTICAL);

        // 1. Card modular unificado: Armazenamento + Download Inteligente
        LinearLayout unifiedCard = new LinearLayout(this);
        unifiedCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#11131A"));
        cardBg.setCornerRadius(dp(16));
        cardBg.setStroke(dp(1), Color.parseColor("#1AFFFFFF"));
        unifiedCard.setBackground(cardBg);

        // Metade superior: Armazenamento real (StatFs)
        LinearLayout storageBlock = new LinearLayout(this);
        storageBlock.setOrientation(LinearLayout.VERTICAL);
        storageBlock.setPadding(dp(16), dp(15), dp(16), dp(14));

        LinearLayout storageRow = new LinearLayout(this);
        storageRow.setOrientation(LinearLayout.HORIZONTAL);
        storageRow.setGravity(Gravity.CENTER_VERTICAL);

        ivDlStorageIcon = new ImageView(this);
        ivDlStorageIcon.setImageResource(R.drawable.ic_storage_24);
        ivDlStorageIcon.setColorFilter(Color.parseColor("#E5B853"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams silp = new LinearLayout.LayoutParams(dp(18), dp(18));
        silp.rightMargin = dp(10);
        storageRow.addView(ivDlStorageIcon, silp);

        tvDlFreeSpace = new TextView(this);
        tvDlFreeSpace.setText("Calculando espaço...");
        tvDlFreeSpace.setTextColor(Color.WHITE);
        tvDlFreeSpace.setTextSize(14);
        tvDlFreeSpace.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        storageRow.addView(tvDlFreeSpace, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvDlUsedSpace = new TextView(this);
        tvDlUsedSpace.setText("0 MB usados");
        tvDlUsedSpace.setTextColor(Color.parseColor("#8A94A8"));
        tvDlUsedSpace.setTextSize(12.5f);
        storageRow.addView(tvDlUsedSpace);
        tvDlStorage = tvDlUsedSpace; // mantém referência legada segura
        storageBlock.addView(storageRow);

        // Barra fina de uso
        FrameLayout barTrack = new FrameLayout(this);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setColor(Color.parseColor("#222634"));
        trackBg.setCornerRadius(dp(4));
        barTrack.setBackground(trackBg);
        dlStorageFillView = new View(this);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setColor(Color.parseColor("#E5B853"));
        fillBg.setCornerRadius(dp(4));
        dlStorageFillView.setBackground(fillBg);
        barTrack.addView(dlStorageFillView, new FrameLayout.LayoutParams(dp(6), ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        btlp.topMargin = dp(12);
        storageBlock.addView(barTrack, btlp);
        unifiedCard.addView(storageBlock);

        // Divisor hairline
        View cardDiv = new View(this);
        cardDiv.setBackgroundColor(Color.parseColor("#14FFFFFF"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.setMargins(dp(16), 0, dp(16), 0);
        unifiedCard.addView(cardDiv, divLp);

        // Metade inferior: Download Inteligente por afinidade real
        LinearLayout smartRow = new LinearLayout(this);
        smartRow.setOrientation(LinearLayout.HORIZONTAL);
        smartRow.setGravity(Gravity.CENTER_VERTICAL);
        smartRow.setPadding(dp(16), dp(14), dp(14), dp(15));

        LinearLayout smartTextCol = new LinearLayout(this);
        smartTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvSmartTitle = new TextView(this);
        tvSmartTitle.setText("Download inteligente");
        tvSmartTitle.setTextColor(Color.WHITE);
        tvSmartTitle.setTextSize(14.5f);
        tvSmartTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        smartTextCol.addView(tvSmartTitle);

        TextView tvSmartSub = new TextView(this);
        tvSmartSub.setText("Baixa o próximo ep. das séries que você realmente acompanha");
        tvSmartSub.setTextColor(Color.parseColor("#8A94A8"));
        tvSmartSub.setTextSize(12);
        tvSmartSub.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams sslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sslp.topMargin = dp(3);
        smartTextCol.addView(tvSmartSub, sslp);
        LinearLayout.LayoutParams stclp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stclp.rightMargin = dp(12);
        smartRow.addView(smartTextCol, stclp);

        swSmartDl = new androidx.appcompat.widget.SwitchCompat(this);
        swSmartDl.setChecked(SmartDownloadEngine.isSmartDownloadEnabled(this));
        styleSmartSwitch(swSmartDl, ProfileManager.isKidsMode(this));
        swSmartDl.setOnCheckedChangeListener((buttonView, isChecked) -> {
            SmartDownloadEngine.setSmartDownloadEnabled(MainActivity.this, isChecked);
            Toast.makeText(MainActivity.this,
                    isChecked ? "Download inteligente ativado (Wi-Fi)" : "Download inteligente pausado",
                    Toast.LENGTH_SHORT).show();
        });
        smartRow.addView(swSmartDl);
        unifiedCard.addView(smartRow);

        LinearLayout.LayoutParams uclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uclp.setMargins(dp(16), dp(4), dp(16), dp(14));
        dlHubContent.addView(unifiedCard, uclp);

        // 2. Faixa compacta de biblioteca vazia (visível quando não há downloads)
        dlEmptyBox = new LinearLayout(this);
        dlEmptyBox.setOrientation(LinearLayout.HORIZONTAL);
        dlEmptyBox.setGravity(Gravity.CENTER_VERTICAL);
        dlEmptyBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable emptyBg = new GradientDrawable();
        emptyBg.setColor(Color.parseColor("#11131A"));
        emptyBg.setCornerRadius(dp(14));
        emptyBg.setStroke(dp(1), Color.parseColor("#1AFFFFFF"));
        dlEmptyBox.setBackground(emptyBg);

        ImageView icEmptyDl = new ImageView(this);
        icEmptyDl.setImageResource(R.drawable.ic_download);
        icEmptyDl.setColorFilter(Color.parseColor("#8E98AB"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ielp = new LinearLayout.LayoutParams(dp(18), dp(18));
        ielp.rightMargin = dp(12);
        dlEmptyBox.addView(icEmptyDl, ielp);

        TextView tvEmptyLabel = new TextView(this);
        tvEmptyLabel.setText("Sua biblioteca offline está vazia");
        tvEmptyLabel.setTextColor(Color.parseColor("#D4DAE6"));
        tvEmptyLabel.setTextSize(13.5f);
        dlEmptyBox.addView(tvEmptyLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvDlExploreBtn = new TextView(this);
        tvDlExploreBtn.setText("Explorar ›");
        tvDlExploreBtn.setTextColor(Color.parseColor("#E5B853"));
        tvDlExploreBtn.setTextSize(13.5f);
        tvDlExploreBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvDlExploreBtn.setPadding(dp(8), dp(4), 0, dp(4));
        tvDlExploreBtn.setOnClickListener(v -> selectTab(2));
        dlEmptyBox.addView(tvDlExploreBtn);
        dlEmptyBox.setOnClickListener(v -> selectTab(2));

        LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eblp.setMargins(dp(16), 0, dp(16), dp(20));
        dlHubContent.addView(dlEmptyBox, eblp);

        // 3. Lista de downloads ativos/concluídos (visível quando há downloads)
        dlSectionHdr = new LinearLayout(this);
        dlSectionHdr.setOrientation(LinearLayout.HORIZONTAL);
        dlSectionHdr.setGravity(Gravity.CENTER_VERTICAL);
        dlSectionHdr.setPadding(dp(18), dp(2), dp(18), dp(8));
        dlSectionHdr.setVisibility(View.GONE);

        TextView tvSecTitle = new TextView(this);
        tvSecTitle.setText("Seus downloads");
        tvSecTitle.setTextColor(Color.WHITE);
        tvSecTitle.setTextSize(16);
        tvSecTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        dlSectionHdr.addView(tvSecTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnCleanDl = new TextView(this);
        btnCleanDl.setText("Limpar concluídos");
        btnCleanDl.setTextColor(Color.parseColor("#E5B853"));
        btnCleanDl.setTextSize(12.5f);
        btnCleanDl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnCleanDl.setPadding(dp(10), dp(5), dp(4), dp(5));
        btnCleanDl.setVisibility(View.GONE);
        btnCleanDl.setOnClickListener(v -> confirmCleanCompletedDownloads());
        dlSectionHdr.addView(btnCleanDl);
        dlHubContent.addView(dlSectionHdr);

        rvDownloads = new RecyclerView(this);
        rvDownloads.setLayoutManager(new LinearLayoutManager(this));
        rvDownloads.setNestedScrollingEnabled(false);
        rvDownloads.setPadding(dp(16), dp(2), dp(16), dp(14));
        rvDownloads.setClipToPadding(false);
        rvDownloads.setVisibility(View.GONE);
        dlAdapter = new DownloadsAdapter();
        rvDownloads.setAdapter(dlAdapter);
        dlHubContent.addView(rvDownloads, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4. Fileira: Sugestões rápidas para offline (Filmes)
        dlMoviesRailWrap = new LinearLayout(this);
        dlMoviesRailWrap.setOrientation(LinearLayout.VERTICAL);
        dlMoviesRailWrap.setVisibility(View.GONE);
        dlMoviesRailWrap.addView(makeDlRailHeader("Sugestões rápidas para offline", () -> selectTab(2)));

        rvDlQuickMovies = new RecyclerView(this);
        rvDlQuickMovies.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvDlQuickMovies.setPadding(dp(16), dp(4), dp(16), dp(18));
        rvDlQuickMovies.setClipToPadding(false);
        rvDlQuickMovies.setNestedScrollingEnabled(false);
        dlMoviesSugAdapter = new DownloadSuggestionAdapter(dlQuickMovies);
        rvDlQuickMovies.setAdapter(dlMoviesSugAdapter);
        dlMoviesRailWrap.addView(rvDlQuickMovies, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlHubContent.addView(dlMoviesRailWrap);

        // 5. Fileira: Episódios curtos (Séries prontas para offline)
        dlSeriesRailWrap = new LinearLayout(this);
        dlSeriesRailWrap.setOrientation(LinearLayout.VERTICAL);
        dlSeriesRailWrap.setVisibility(View.GONE);
        dlSeriesRailWrap.addView(makeDlRailHeader("Episódios curtos", () -> selectTab(3)));

        rvDlQuickSeries = new RecyclerView(this);
        rvDlQuickSeries.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvDlQuickSeries.setPadding(dp(16), dp(4), dp(16), dp(16));
        rvDlQuickSeries.setClipToPadding(false);
        rvDlQuickSeries.setNestedScrollingEnabled(false);
        dlSeriesSugAdapter = new DownloadSuggestionAdapter(dlQuickSeries);
        rvDlQuickSeries.setAdapter(dlSeriesSugAdapter);
        dlSeriesRailWrap.addView(rvDlQuickSeries, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlHubContent.addView(dlSeriesRailWrap);

        dlHubScroll.addView(dlHubContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlHubView.addView(dlHubScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        dlStageContainer.addView(dlHubView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        boolean showOnboard = !SmartDownloadEngine.hasSeenOnboarding(this);
        dlOnboardingView.setVisibility(showOnboard ? View.VISIBLE : View.GONE);
        dlHubView.setVisibility(showOnboard ? View.GONE : View.VISIBLE);

        wrap.addView(dlStageContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrap;
    }

    private ImageView makeOnboardPosterCard(int w, int h, int radiusPx, String strokeHex, float alpha) {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setAlpha(alpha);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#141720"));
        bg.setCornerRadius(radiusPx);
        bg.setStroke(dp(1), Color.parseColor(strokeHex));
        iv.setBackground(bg);
        iv.setClipToOutline(true);
        iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        return iv;
    }

    private LinearLayout makeDlRailHeader(String title, Runnable onMore) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(2), dp(18), dp(8));

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(Color.WHITE);
        tvT.setTextSize(16.5f);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        row.addView(tvT, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (onMore != null) {
            TextView tvMore = new TextView(this);
            tvMore.setText("Ver mais ›");
            tvMore.setTextColor(Color.parseColor("#8E98AB"));
            tvMore.setTextSize(12.5f);
            tvMore.setPadding(dp(8), dp(4), 0, dp(4));
            tvMore.setOnClickListener(v -> onMore.run());
            row.addView(tvMore);
        }
        return row;
    }

    private void styleSmartSwitch(androidx.appcompat.widget.SwitchCompat sw, boolean kids) {
        if (sw == null) return;
        int accent = Color.parseColor(kids ? "#38BDF8" : "#E5B853");
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        int[] thumbColors = new int[]{Color.WHITE, Color.parseColor("#CBD5E1")};
        int[] trackColors = new int[]{accent, Color.parseColor("#2A2F3D")};
        sw.setThumbTintList(new android.content.res.ColorStateList(states, thumbColors));
        sw.setTrackTintList(new android.content.res.ColorStateList(states, trackColors));
    }

    private void transitionDownloadsOnboardingToHub() {
        if (dlOnboardingView == null || dlHubView == null) return;
        dlHubView.setAlpha(0f);
        dlHubView.setVisibility(View.VISIBLE);
        dlOnboardingView.animate()
                .alpha(0f)
                .setDuration(220L)
                .withEndAction(() -> {
                    dlOnboardingView.setVisibility(View.GONE);
                    dlOnboardingView.setAlpha(1f);
                })
                .start();
        dlHubView.animate()
                .alpha(1f)
                .setDuration(260L)
                .start();
    }

    private void showDownloadsSettingsDialog() {
        boolean smartOn = SmartDownloadEngine.isSmartDownloadEnabled(this);
        boolean wifiOn = SmartDownloadEngine.isWifiOnlyEnabled(this);
        String[] items = new String[]{
                "Download inteligente: " + (smartOn ? "Ativado" : "Desativado"),
                "Baixar apenas no Wi-Fi: " + (wifiOn ? "Ativado" : "Desativado"),
                "Limpar downloads concluídos",
                "Rever tela de boas-vindas"
        };
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Preferências de Downloads")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        boolean next = !smartOn;
                        SmartDownloadEngine.setSmartDownloadEnabled(MainActivity.this, next);
                        if (swSmartDl != null) swSmartDl.setChecked(next);
                    } else if (which == 1) {
                        boolean next = !wifiOn;
                        SmartDownloadEngine.setWifiOnlyEnabled(MainActivity.this, next);
                        Toast.makeText(MainActivity.this,
                                next ? "Downloads restritos ao Wi-Fi" : "Permitido baixar em dados móveis",
                                Toast.LENGTH_SHORT).show();
                    } else if (which == 2) {
                        confirmCleanCompletedDownloads();
                    } else if (which == 3) {
                        SmartDownloadEngine.resetOnboarding(MainActivity.this);
                        if (dlOnboardingView != null && dlHubView != null) {
                            dlHubView.setVisibility(View.GONE);
                            dlOnboardingView.setAlpha(1f);
                            dlOnboardingView.setVisibility(View.VISIBLE);
                        }
                    }
                })
                .setNegativeButton("Fechar", null)
                .show();
    }

    private void refreshDownloads() {
        final boolean kidsMode = ProfileManager.isKidsMode(this);
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.DownloadRecord> list = db.getAllDownloads();
            DownloadManagerHelper dm = DownloadManagerHelper.get(this);
            java.util.Collections.sort(list, (a, b) -> {
                int ra = downloadSortRank(a);
                int rb = downloadSortRank(b);
                if (ra != rb) return Integer.compare(ra, rb);
                if (a.status == CatalogDb.DownloadRecord.STATUS_QUEUED && b.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
                    int pa = dm.getQueuePosition(a.url);
                    int pb = dm.getQueuePosition(b.url);
                    if (pa > 0 && pb > 0 && pa != pb) return Integer.compare(pa, pb);
                }
                return Long.compare(b.updatedAt, a.updatedAt);
            });
            SmartDownloadEngine.StorageStats stats = SmartDownloadEngine.getStorageStats(this);

            // Carrega sugestões offline e 3 cartazes da estante (com blindagem Kids)
            List<CatalogDb.Item> sugMovies = null;
            List<CatalogDb.Item> sugSeries = null;
            if (!dlSuggestionsLoaded || dlSuggestionsKidsState != kidsMode) {
                List<CatalogDb.Item> rawM = db.queryPage(1, null, 36, 0);
                List<CatalogDb.Item> rawS = db.queryPage(2, null, 36, 0);
                if (kidsMode) {
                    rawM = KidsContentFilter.filterList(MainActivity.this, rawM);
                    rawS = KidsContentFilter.filterList(MainActivity.this, rawS);
                }
                sugMovies = new ArrayList<>();
                Set<String> seenM = new HashSet<>();
                for (CatalogDb.Item it : rawM) {
                    if (it == null || it.url == null || it.url.isEmpty() || dm.isHlsStream(it.url)) continue;
                    String k = (it.name != null ? it.name.trim().toLowerCase(Locale.ROOT) : it.url);
                    if (seenM.add(k)) sugMovies.add(it);
                    if (sugMovies.size() >= 14) break;
                }
                sugSeries = new ArrayList<>();
                Set<String> seenS = new HashSet<>();
                for (CatalogDb.Item it : rawS) {
                    if (it == null) continue;
                    String sName = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                    if (sName == null || sName.trim().isEmpty()) continue;
                    if (seenS.add(sName.trim().toLowerCase(Locale.ROOT))) sugSeries.add(it);
                    if (sugSeries.size() >= 14) break;
                }
            }

            final List<CatalogDb.Item> finalMovies = sugMovies;
            final List<CatalogDb.Item> finalSeries = sugSeries;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                downloadList.clear();
                downloadList.addAll(list);
                dlCompletedUrlSet.clear();
                int completedCount = 0;
                for (CatalogDb.DownloadRecord r : list) {
                    if (r.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
                        completedCount++;
                        if (r.url != null) dlCompletedUrlSet.add(r.url);
                    }
                }
                dlAdapter.notifyDataSetChanged();

                // Se já possui downloads, pula automaticamente o Estágio 1
                boolean showOnboard = !SmartDownloadEngine.hasSeenOnboarding(MainActivity.this) && list.isEmpty();
                if (dlOnboardingView != null && dlHubView != null) {
                    dlOnboardingView.setVisibility(showOnboard ? View.VISIBLE : View.GONE);
                    dlHubView.setVisibility(showOnboard ? View.GONE : View.VISIBLE);
                }

                // Acentos dinâmicos (Cinema Gold ou Kids Blue)
                int accent = Color.parseColor(kidsMode ? "#38BDF8" : "#E5B853");
                if (ivDlStorageIcon != null) ivDlStorageIcon.setColorFilter(accent, PorterDuff.Mode.SRC_IN);
                if (tvDlExploreBtn != null) tvDlExploreBtn.setTextColor(accent);
                if (btnCleanDl != null) btnCleanDl.setTextColor(accent);
                styleSmartSwitch(swSmartDl, kidsMode);
                if (swSmartDl != null) {
                    boolean enabled = SmartDownloadEngine.isSmartDownloadEnabled(MainActivity.this);
                    if (swSmartDl.isChecked() != enabled) swSmartDl.setChecked(enabled);
                }

                // Telemetria de armazenamento real
                if (tvDlFreeSpace != null) {
                    tvDlFreeSpace.setText(SmartDownloadEngine.formatGigabytes(stats.freeBytes) + " livres no aparelho");
                }
                if (tvDlUsedSpace != null) {
                    tvDlUsedSpace.setText(DownloadManagerHelper.formatBytes(stats.appUsedBytes) + " usados");
                }
                if (dlStorageFillView != null && dlStorageFillView.getParent() instanceof View) {
                    View parentTrack = (View) dlStorageFillView.getParent();
                    if (dlStorageFillView.getBackground() instanceof GradientDrawable) {
                        ((GradientDrawable) dlStorageFillView.getBackground()).setColor(accent);
                    }
                    parentTrack.post(() -> {
                        int tw = parentTrack.getWidth();
                        if (tw <= 0) return;
                        double frac = (double) stats.appUsedBytes / (double) Math.max(1L, stats.appUsedBytes + stats.freeBytes);
                        int fillW = stats.appUsedBytes <= 0L ? dp(4) : Math.max(dp(12), Math.min(tw, (int) Math.round(tw * frac)));
                        ViewGroup.LayoutParams flp = dlStorageFillView.getLayoutParams();
                        flp.width = fillW;
                        dlStorageFillView.setLayoutParams(flp);
                    });
                }

                // Alterna faixa vazia vs lista de downloads
                boolean empty = list.isEmpty();
                if (dlEmptyBox != null) dlEmptyBox.setVisibility(empty ? View.VISIBLE : View.GONE);
                if (dlSectionHdr != null) dlSectionHdr.setVisibility(empty ? View.GONE : View.VISIBLE);
                if (rvDownloads != null) rvDownloads.setVisibility(empty ? View.GONE : View.VISIBLE);
                if (btnCleanDl != null) btnCleanDl.setVisibility(completedCount > 0 ? View.VISIBLE : View.GONE);

                // Popula sugestões e 3 cartazes da estante minimalista
                if (finalMovies != null) {
                    dlQuickMovies.clear();
                    dlQuickMovies.addAll(finalMovies);
                }
                if (finalSeries != null) {
                    dlQuickSeries.clear();
                    dlQuickSeries.addAll(finalSeries);
                }
                if (finalMovies != null || finalSeries != null) {
                    dlSuggestionsLoaded = true;
                    dlSuggestionsKidsState = kidsMode;
                    bindOnboardingFanPosters();
                }
                if (dlMoviesRailWrap != null) {
                    dlMoviesRailWrap.setVisibility(dlQuickMovies.isEmpty() ? View.GONE : View.VISIBLE);
                }
                if (dlSeriesRailWrap != null) {
                    dlSeriesRailWrap.setVisibility(dlQuickSeries.isEmpty() ? View.GONE : View.VISIBLE);
                }
                if (dlMoviesSugAdapter != null) dlMoviesSugAdapter.notifyDataSetChanged();
                if (dlSeriesSugAdapter != null) dlSeriesSugAdapter.notifyDataSetChanged();
            });
        });
    }

    private void bindOnboardingFanPosters() {
        List<CatalogDb.Item> pool = new ArrayList<>();
        if (!dlQuickMovies.isEmpty()) pool.add(dlQuickMovies.get(0));
        if (!dlQuickSeries.isEmpty()) pool.add(dlQuickSeries.get(0));
        if (dlQuickMovies.size() > 1) pool.add(dlQuickMovies.get(1));
        if (pool.size() < 3 && dlQuickSeries.size() > 1) pool.add(dlQuickSeries.get(1));
        if (pool.size() < 3 && dlQuickMovies.size() > 2) pool.add(dlQuickMovies.get(2));

        ImageView[] slots = new ImageView[]{ivDlOnboardCenter, ivDlOnboardLeft, ivDlOnboardRight};
        for (int i = 0; i < slots.length && i < pool.size(); i++) {
            ImageView iv = slots[i];
            CatalogDb.Item it = pool.get(i);
            if (iv == null || it == null) continue;
            String titleKey = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
            TmdbClient.loadCardPoster(this, it.type, titleKey, it.logo, iv, null);
        }
    }

    private void quickDownloadSuggestion(CatalogDb.Item item) {
        if (item == null) return;
        if (SmartDownloadEngine.isWifiOnlyEnabled(this) && !SmartDownloadEngine.isOnWifi(this)) {
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Baixar fora do Wi-Fi?")
                    .setMessage("Suas preferências estão configuradas para baixar apenas no Wi-Fi. Deseja baixar usando dados móveis agora?")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Baixar assim mesmo", (d, w) -> enqueueQuickSuggestionNow(item))
                    .show();
            return;
        }
        enqueueQuickSuggestionNow(item);
    }

    private void enqueueQuickSuggestionNow(CatalogDb.Item item) {
        DownloadManagerHelper.ensureNotificationPermission(this);
        DownloadManagerHelper dm = DownloadManagerHelper.get(this);
        if (item.type == 1) {
            if (item.url == null || item.url.isEmpty() || dm.isHlsStream(item.url)) {
                openItem(item);
                return;
            }
            if (dlCompletedUrlSet.contains(item.url)) {
                Toast.makeText(this, "Já disponível offline", Toast.LENGTH_SHORT).show();
                return;
            }
            dm.enqueue(1, item.name, item.url, item.logo, item.grp, null, 0, 0);
            Toast.makeText(this, "Baixando " + item.name + "...", Toast.LENGTH_SHORT).show();
            refreshDownloads();
        } else if (item.type == 2) {
            final String sName = (item.seriesName != null && !item.seriesName.isEmpty()) ? item.seriesName : item.name;
            AppExecutors.io(() -> {
                List<CatalogDb.Item> eps = CatalogDb.get(MainActivity.this).getEpisodes(sName);
                CatalogDb.Item target = null;
                if (eps != null) {
                    for (CatalogDb.Item ep : eps) {
                        if (ep != null && ep.url != null && !ep.url.isEmpty() && !dm.isHlsStream(ep.url)) {
                            CatalogDb.DownloadRecord rec = CatalogDb.get(MainActivity.this).getDownload(ep.url);
                            if (rec == null || rec.status != CatalogDb.DownloadRecord.STATUS_COMPLETED) {
                                target = ep;
                                break;
                            }
                        }
                    }
                }
                final CatalogDb.Item chosen = target;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (chosen == null) {
                        openItem(item);
                        return;
                    }
                    String epTitle = (chosen.season > 0 && chosen.episode > 0)
                            ? String.format(Locale.US, "%s — T%02d · E%02d", sName, chosen.season, chosen.episode)
                            : chosen.name;
                    dm.enqueue(2, epTitle, chosen.url, chosen.logo != null ? chosen.logo : item.logo, chosen.grp, sName, chosen.season, chosen.episode);
                    Toast.makeText(MainActivity.this, "Baixando " + epTitle + "...", Toast.LENGTH_SHORT).show();
                    refreshDownloads();
                });
            });
        } else {
            openItem(item);
        }
    }

    private class DownloadSuggestionAdapter extends RecyclerView.Adapter<DownloadSuggestionAdapter.VH> {
        private final List<CatalogDb.Item> items;

        DownloadSuggestionAdapter(List<CatalogDb.Item> items) {
            this.items = items;
        }

        class VH extends RecyclerView.ViewHolder {
            final ImageView ivPoster;
            final FrameLayout btnGlassDl;
            final ImageView ivGlassIcon;
            final TextView tvTitle;
            final TextView tvMeta;

            VH(LinearLayout root, ImageView ivPoster, FrameLayout btnGlassDl, ImageView ivGlassIcon, TextView tvTitle, TextView tvMeta) {
                super(root);
                this.ivPoster = ivPoster;
                this.btnGlassDl = btnGlassDl;
                this.ivGlassIcon = ivGlassIcon;
                this.tvTitle = tvTitle;
                this.tvMeta = tvMeta;
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            int cardW = dp(114);
            int posterH = dp(170);

            LinearLayout col = new LinearLayout(MainActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            RecyclerView.LayoutParams rlp = new RecyclerView.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.rightMargin = dp(12);
            col.setLayoutParams(rlp);

            FrameLayout posterBox = new FrameLayout(MainActivity.this);
            GradientDrawable pBg = new GradientDrawable();
            pBg.setColor(Color.parseColor("#141720"));
            pBg.setCornerRadius(dp(12));
            pBg.setStroke(dp(1), Color.parseColor("#1AFFFFFF"));
            posterBox.setBackground(pBg);
            posterBox.setClipToOutline(true);
            posterBox.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
                }
            });

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            posterBox.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Botão glass escuro translúcido minimalista no canto inferior direito (zero bolha amarela genérica)
            FrameLayout btnDl = new FrameLayout(MainActivity.this);
            GradientDrawable gBg = new GradientDrawable();
            gBg.setColor(Color.parseColor("#B80B0D14"));
            gBg.setCornerRadius(dp(9));
            gBg.setStroke(dp(1), Color.parseColor("#38FFFFFF"));
            btnDl.setBackground(gBg);
            ImageView ivIc = new ImageView(MainActivity.this);
            ivIc.setImageResource(R.drawable.ic_download);
            ivIc.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            btnDl.addView(ivIc, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.BOTTOM | Gravity.END);
            blp.setMargins(0, 0, dp(7), dp(7));
            posterBox.addView(btnDl, blp);

            col.addView(posterBox, new LinearLayout.LayoutParams(cardW, posterH));

            TextView tvT = new TextView(MainActivity.this);
            tvT.setTextColor(Color.WHITE);
            tvT.setTextSize(12.5f);
            tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvT.setSingleLine(true);
            tvT.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(7);
            col.addView(tvT, tlp);

            TextView tvM = new TextView(MainActivity.this);
            tvM.setTextColor(Color.parseColor("#8A94A8"));
            tvM.setTextSize(11);
            tvM.setSingleLine(true);
            tvM.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(2);
            col.addView(tvM, mlp);

            return new VH(col, iv, btnDl, ivIc, tvT, tvM);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = items.get(pos);
            String title = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
            h.tvTitle.setText(title != null ? title : "");
            String grpClean = cleanGroup(it.grp);
            h.tvMeta.setText(it.type == 2 ? (grpClean.isEmpty() ? "Série · Offline" : grpClean)
                    : (grpClean.isEmpty() ? "Filme · Offline" : grpClean));

            TmdbClient.loadCardPoster(MainActivity.this, it.type, title, it.logo, h.ivPoster, null);

            boolean isDone = it.url != null && dlCompletedUrlSet.contains(it.url);
            int accent = Color.parseColor(ProfileManager.isKidsMode(MainActivity.this) ? "#38BDF8" : "#E5B853");
            h.ivGlassIcon.setImageResource(isDone ? R.drawable.ic_check : R.drawable.ic_download);
            h.ivGlassIcon.setColorFilter(isDone ? accent : Color.WHITE, PorterDuff.Mode.SRC_IN);

            h.itemView.setOnClickListener(v -> openItem(it));
            h.btnGlassDl.setOnClickListener(v -> quickDownloadSuggestion(it));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private static int downloadSortRank(CatalogDb.DownloadRecord r) {
        if (r == null) return 9;
        if (r.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) return 0;
        if (r.status == CatalogDb.DownloadRecord.STATUS_QUEUED) return 1;
        if (r.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) return 2;
        return 3;
    }

    private void confirmCleanCompletedDownloads() {
        List<CatalogDb.DownloadRecord> done = new ArrayList<>();
        long doneBytes = 0L;
        for (CatalogDb.DownloadRecord r : downloadList) {
            if (r.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
                done.add(r);
                doneBytes += Math.max(0L, r.bytesDone);
            }
        }
        if (done.isEmpty()) {
            Toast.makeText(this, "Nenhum download concluído para limpar", Toast.LENGTH_SHORT).show();
            return;
        }
        String msg = "Remover " + done.size() + (done.size() == 1 ? " vídeo concluído" : " vídeos concluídos")
                + " e liberar cerca de " + DownloadManagerHelper.formatBytes(doneBytes) + " do aparelho?";
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Liberar espaço")
                .setMessage(msg)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Limpar", (d, w) -> AppExecutors.io(() -> {
                    DownloadManagerHelper dm = DownloadManagerHelper.get(MainActivity.this);
                    for (CatalogDb.DownloadRecord r : done) {
                        SmartDownloadEngine.unmarkSmartUrl(MainActivity.this, r.seriesName, r.url);
                        dm.cancelOrDelete(r.url);
                    }
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(MainActivity.this, "Espaço liberado com sucesso", Toast.LENGTH_SHORT).show();
                        refreshDownloads();
                    });
                }))
                .show();
    }

    // ==================== 5. BUSCA NATIVA (ESTILO MAX OLED CINEMA — 60 FPS) ====================
    private LinearLayout buildSearchOverlay() {
        maxSearchCtrl = new MaxSearchController(this, new MaxSearchController.HostCallbacks() {
            @Override
            public void onOpenItem(CatalogDb.Item item) {
                openItem(item);
            }

            @Override
            public void onRequestCloseTab() {
                closeSearchOverlay();
            }
        });
        LinearLayout wrap = maxSearchCtrl.buildView();
        searchTopHdr = maxSearchCtrl.getTopHeader();
        etSearch = maxSearchCtrl.getEditText();
        rvSearchRecs = maxSearchCtrl.getEditorialRecycler();
        rvSearchGrid = maxSearchCtrl.getResultsRecycler();
        return wrap;
    }

    private void loadSearchRecommendations() {
        if (searchRecsLoaded && !searchRecItems.isEmpty()) return;
        final boolean kids = ProfileManager.isKidsMode(this);
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.Item> sList = kids ? collectKidsPool(db, 2, 12) : filterAdultItems(db.queryPage(2, "Todos", 12, 0));
            List<CatalogDb.Item> mList = kids ? collectKidsPool(db, 1, 12) : filterAdultItems(db.queryPage(1, "Todos", 12, 0));
            List<CatalogDb.Item> merged = new ArrayList<>();
            int max = Math.max(sList.size(), mList.size());
            for (int i = 0; i < max && merged.size() < 20; i++) {
                if (i < sList.size()) merged.add(sList.get(i));
                if (i < mList.size() && merged.size() < 20) merged.add(mList.get(i));
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                searchRecItems.clear();
                searchRecItems.addAll(merged);
                if (searchRecAdapter != null) searchRecAdapter.notifyDataSetChanged();
                searchRecsLoaded = !merged.isEmpty();
            });
        });
    }

    private void renderSearchFilterPills() {
        searchFilterRow.removeAllViews();
        boolean kids = ProfileManager.isKidsMode(this);
        if (kids && searchFilterType == 0) searchFilterType = -1;
        int[] types = kids ? new int[]{-1, 1, 2} : new int[]{-1, 1, 2, 0};
        String[] labels = kids ? new String[]{"Tudo", "Filmes", "Séries"} : new String[]{"Tudo", "Filmes", "Séries", "Ao Vivo"};
        for (int i = 0; i < types.length; i++) {
            final int ft = types[i];
            boolean active = (ft == searchFilterType);
            TextView p = new TextView(this);
            p.setText(labels[i]);
            p.setTextSize(12);
            p.setGravity(Gravity.CENTER);
            p.setPadding(dp(14), dp(6), dp(14), dp(6));
            p.setBackgroundResource(active ? R.drawable.bg_tab_pill_active : R.drawable.bg_tab_pill_idle);
            p.setTextColor(active ? Color.parseColor("#120E08") : Color.parseColor("#C7D0E0"));
            p.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
            p.setOnClickListener(v -> {
                searchFilterType = ft;
                renderSearchFilterPills();
                scheduleSearch(etSearch.getText().toString());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            searchFilterRow.addView(p, lp);
        }
    }

    private void openSearchOverlay() {
        selectTab(5);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            View focus = getCurrentFocus();
            if (imm != null) {
                imm.hideSoftInputFromWindow(
                        focus != null ? focus.getWindowToken() : getWindow().getDecorView().getWindowToken(), 0);
            }
            if (focus != null) focus.clearFocus();
            if (etSearch != null) etSearch.clearFocus();
            if (etLiveFilter != null) etLiveFilter.clearFocus();
        } catch (Exception ignored) {}
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            View v = getCurrentFocus();
            if (v instanceof EditText) {
                Rect outRect = new Rect();
                v.getGlobalVisibleRect(outRect);
                if (!outRect.contains((int) ev.getRawX(), (int) ev.getRawY())) {
                    hideKeyboard();
                }
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void closeSearchOverlay() {
        hideKeyboard();
        selectTab(0);
    }

    private void scheduleSearch(String raw) {
        if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
        final String q = raw == null ? "" : raw.trim();
        if (q.length() < 2) {
            searchItems.clear();
            searchAdapter.notifyDataSetChanged();
            if (tvSearchHint != null) tvSearchHint.setVisibility(View.GONE);
            if (rvSearchGrid != null) rvSearchGrid.setVisibility(View.GONE);
            if (searchRecsWrap != null) searchRecsWrap.setVisibility(View.VISIBLE);
            loadSearchRecommendations();
            return;
        }
        if (searchRecsWrap != null) searchRecsWrap.setVisibility(View.GONE);
        if (rvSearchGrid != null) rvSearchGrid.setVisibility(View.VISIBLE);
        final int seq = searchSeq.incrementAndGet();
        final int ft = searchFilterType;
        pendingSearch = () -> AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            // Camada 1: busca local fuzzy (acentos, pontuacao, romanos e erros de digitacao)
            List<CatalogDb.Item> res = (ft == -1)
                    ? filterAdultItems(SmartSearchHelper.searchAll(db, q, 90))
                    : filterAdultItems(SmartSearchHelper.searchByType(db, ft, q, 90));
            int vodCount = 0;
            for (CatalogDb.Item it : res) if (it.type == 1 || it.type == 2) vodCount++;
            final boolean wantTmdb = (ft != 0) && (q.length() >= 3) && (vodCount == 0);

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || seq != searchSeq.get()) return;
                searchItems.clear();
                searchItems.addAll(res);
                searchAdapter.notifyDataSetChanged();
                if (res.isEmpty() && wantTmdb) {
                    tvSearchHint.setText("Buscando também por títulos alternativos...");
                } else {
                    tvSearchHint.setText(res.isEmpty() ? ("Nenhum resultado para \"" + q + "\"") : (res.size() + " resultado(s)"));
                }
                tvSearchHint.setVisibility(View.VISIBLE);
            });

            // Camada 2: traducao/sinonimo sob demanda via TMDB (apenas quando Camada 1 acha < 3 VODs)
            if (wantTmdb && seq == searchSeq.get()) {
                List<String> aliases = SmartSearchHelper.fetchTmdbAliasesSync(MainActivity.this, q);
                if (seq != searchSeq.get()) return;
                if (aliases != null && !aliases.isEmpty()) {
                    List<String> allQ = new ArrayList<>();
                    allQ.add(q);
                    allQ.addAll(aliases);
                    List<CatalogDb.Item> res2 = (ft == -1)
                            ? filterAdultItems(SmartSearchHelper.searchAll(db, allQ, 90))
                            : filterAdultItems(SmartSearchHelper.searchByType(db, ft, allQ, 90));
                    final boolean added = res2.size() > res.size();
                    final String aliasLabel = aliases.get(0);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || seq != searchSeq.get()) return;
                        searchItems.clear();
                        searchItems.addAll(res2);
                        searchAdapter.notifyDataSetChanged();
                        if (res2.isEmpty()) {
                            tvSearchHint.setText("Nenhum resultado para \"" + q + "\"");
                        } else if (added) {
                            tvSearchHint.setText(res2.size() + " resultado(s)  ·  Busca inteligente: " + aliasLabel);
                        } else {
                            tvSearchHint.setText(res2.size() + " resultado(s)");
                        }
                        tvSearchHint.setVisibility(View.VISIBLE);
                    });
                } else if (res.isEmpty()) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || seq != searchSeq.get()) return;
                        tvSearchHint.setText("Nenhum resultado para \"" + q + "\"");
                        tvSearchHint.setVisibility(View.VISIBLE);
                    });
                }
            }
        });
        handler.postDelayed(pendingSearch, 240);
    }

    // ==================== NAVEGAÇÃO ENTRE ABAS (TRANSIÇÃO SUAVE + BUSCA NATIVA) ====================
    private Runnable pendingTabReveal = null;
    private int tabAnimToken = 0;

    private View getTabView(int idx) {
        if (idx == 0) return homeWrap;
        if (idx == 1) return liveWrap;
        if (idx == 2) return moviesExplore != null ? moviesExplore.root : null;
        if (idx == 3) return seriesExplore != null ? seriesExplore.root : null;
        if (idx == 4) return downloadsWrap;
        if (idx == 5) return searchOverlay;
        return null;
    }

    private void hideOtherTabViews(View keep) {
        View[] all = new View[] {
                homeWrap, liveWrap,
                moviesExplore != null ? moviesExplore.root : null,
                seriesExplore != null ? seriesExplore.root : null,
                downloadsWrap, searchOverlay
        };
        for (View v : all) {
            if (v == null) continue;
            v.animate().cancel();
            if (v != keep) {
                v.setVisibility(View.GONE);
                v.setAlpha(1f);
                v.setTranslationY(0f);
            }
        }
    }

    private void selectTab(int idx) {
        boolean kids = ProfileManager.isKidsMode(this);
        if (kids && idx == 1) idx = 0;
        if (idx != 5) hideKeyboard();
        int prevIdx = activeTab;
        boolean changed = (prevIdx != idx);
        activeTab = idx;
        updateDockVisuals();

        final int token = ++tabAnimToken;
        if (pendingTabReveal != null) {
            handler.removeCallbacks(pendingTabReveal);
            pendingTabReveal = null;
        }

        if (idx == 1) {
            if (liveCategories.isEmpty()) loadLiveCategoryHub();
            else if (currentLiveCategory == null) showLiveCategoryHub();
        } else if (idx == 2) {
            if (moviesExplore != null) moviesExplore.loadIfNeeded();
        } else if (idx == 3) {
            if (seriesExplore != null) seriesExplore.loadIfNeeded();
        } else if (idx == 4) {
            refreshDownloads();
        } else if (idx == 5) {
            if (maxSearchCtrl != null) maxSearchCtrl.onTabSelected();
        }

        final View prevView = getTabView(prevIdx);
        final View target = getTabView(idx);

        if (changed && prevView != null && prevView != target
                && prevView.getVisibility() == View.VISIBLE && prevView.getAlpha() >= 0.15f) {
            // Piscada Cinema OLED natural ao preto (#07090E): 150ms fade-out -> 35ms respiro preto -> 360ms fade-in suave
            hideOtherTabViews(prevView);
            prevView.animate()
                    .alpha(0f)
                    .setDuration(150)
                    .setInterpolator(new android.view.animation.AccelerateInterpolator(1.2f))
                    .withEndAction(() -> {
                        if (token != tabAnimToken) return;
                        prevView.setVisibility(View.GONE);
                        prevView.setAlpha(1f);
                        prevView.setTranslationY(0f);
                        if (target == null) return;
                        pendingTabReveal = () -> {
                            if (token != tabAnimToken) return;
                            pendingTabReveal = null;
                            target.setVisibility(View.VISIBLE);
                            target.setAlpha(0f);
                            target.setTranslationY(dp(5));
                            target.animate()
                                    .alpha(1f)
                                    .translationY(0f)
                                    .setDuration(360)
                                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f))
                                    .start();
                        };
                        handler.postDelayed(pendingTabReveal, 35);
                    })
                    .start();
        } else {
            hideOtherTabViews(target);
            if (target != null) {
                target.setVisibility(View.VISIBLE);
                if (changed) {
                    target.setAlpha(0f);
                    target.setTranslationY(dp(5));
                    target.animate()
                            .alpha(1f)
                            .translationY(0f)
                            .setDuration(360)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f))
                            .start();
                } else {
                    target.setAlpha(1f);
                    target.setTranslationY(0f);
                }
            }
        }
    }

    private void openItem(CatalogDb.Item it) {
        if (it == null) return;
        if (ProfileManager.isKidsMode(this) && !KidsContentFilter.isAllowed(it)) return;
        if (it.type == 2) {
            Intent i = new Intent(this, SeriesActivity.class);
            i.putExtra("series_name", it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
            i.putExtra("logo", it.logo);
            startActivity(i);
            overridePendingTransition(R.anim.cinema_fade_in, R.anim.cinema_fade_out);
        } else if (it.type == 1) {
            Intent i = new Intent(this, MovieDetailActivity.class);
            i.putExtra("title", it.name);
            i.putExtra("url", it.url);
            i.putExtra("logo", it.logo);
            i.putExtra("group", it.grp);
            startActivity(i);
            overridePendingTransition(R.anim.cinema_fade_in, R.anim.cinema_fade_out);
        } else {
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("title", it.name);
            i.putExtra("url", it.url);
            i.putExtra("type", 0);
            i.putExtra("group", it.grp);
            i.putExtra("logo", it.logo);
            startActivity(i);
            overridePendingTransition(R.anim.cinema_fade_in, R.anim.cinema_fade_out);
        }
    }

    // ==================== SESSÃO ENCERRADA ====================
    private void triggerSessionEndedOverlay(final String rawReason) {
        if (sessionEnding || isFinishing() || isDestroyed()) return;
        sessionEnding = true;
        handler.removeCallbacks(heroTick);
        handler.removeCallbacks(noticePollTick);
        handler.removeCallbacks(whatsNewTick);

        final String reason = (rawReason != null && !rawReason.trim().isEmpty())
                ? rawReason.trim()
                : "Seu acesso foi encerrado ou desativado.";

        final android.content.Context appCtx = getApplicationContext();
        ApiClient.prefs(appCtx).edit()
                .remove("token")
                .putBoolean("catalog_ready", false)
                .remove("expires_at")
                .remove("notice_seen_id")
                .apply();
        ProfileManager.clear(appCtx);

        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.parseColor("#F505070C"));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setAlpha(0f);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#0D1320"));
        cardBg.setCornerRadius(dp(22));
        cardBg.setStroke(dp(1), Color.parseColor("#66E5B85C"));
        card.setBackground(cardBg);
        card.setPadding(dp(28), dp(28), dp(28), dp(28));
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        card.setTranslationY(dp(14));

        FrameLayout spinnerWrap = new FrameLayout(this);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(Color.parseColor("#18E5B85C"));
        ringBg.setStroke(dp(1), Color.parseColor("#44E5B85C"));
        spinnerWrap.setBackground(ringBg);
        android.widget.ProgressBar pb = new android.widget.ProgressBar(this);
        pb.setIndeterminate(true);
        if (Build.VERSION.SDK_INT >= 21) {
            pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#E5B85C")));
        }
        FrameLayout.LayoutParams pblp = new FrameLayout.LayoutParams(dp(32), dp(32));
        pblp.gravity = Gravity.CENTER;
        spinnerWrap.addView(pb, pblp);
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(dp(60), dp(60));
        swlp.bottomMargin = dp(18);
        card.addView(spinnerWrap, swlp);

        TextView tvEyebrow = new TextView(this);
        tvEyebrow.setText("SESSÃO ENCERRADA");
        tvEyebrow.setTextColor(Color.parseColor("#E5B85C"));
        tvEyebrow.setTextSize(10.5f);
        tvEyebrow.setLetterSpacing(0.18f);
        tvEyebrow.setTypeface(Typeface.DEFAULT_BOLD);
        tvEyebrow.setGravity(Gravity.CENTER);
        card.addView(tvEyebrow);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Encerrando sua sessão...");
        tvTitle.setTextColor(Color.parseColor("#FAF4E8"));
        tvTitle.setTextSize(20f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setGravity(Gravity.CENTER);
        tvTitle.setPadding(0, dp(10), 0, dp(8));
        card.addView(tvTitle);

        TextView tvMsg = new TextView(this);
        tvMsg.setText(reason + "\nRedirecionando para a tela de login...");
        tvMsg.setTextColor(Color.parseColor("#A8B3C5"));
        tvMsg.setTextSize(13.5f);
        tvMsg.setLineSpacing(dp(3), 1.0f);
        tvMsg.setGravity(Gravity.CENTER);
        card.addView(tvMsg);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        clp.leftMargin = dp(28);
        clp.rightMargin = dp(28);
        overlay.addView(card, clp);

        View decor = getWindow() != null ? getWindow().getDecorView() : null;
        if (decor instanceof ViewGroup) {
            ((ViewGroup) decor).addView(overlay, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            overlay.animate().alpha(1f).setDuration(260).start();
            card.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(320).start();
        }

        final long shownAt = System.currentTimeMillis();
        AppExecutors.io(() -> {
            try { CatalogDb.get(appCtx).clearAll(); } catch (Exception ignored) {}
            long elapsed = System.currentTimeMillis() - shownAt;
            long waitMs = Math.max(0L, 1650L - elapsed);
            handler.postDelayed(() -> {
                if (isFinishing() || isDestroyed()) return;
                Runnable goLogin = () -> {
                    if (isFinishing() || isDestroyed()) return;
                    Intent i = new Intent(MainActivity.this, LoginActivity.class);
                    i.putExtra("force_login", true);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(i);
                    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                    finish();
                };
                overlay.animate().alpha(0f).setDuration(220).withEndAction(goLogin).start();
            }, waitMs);
        });
    }

    // ==================== VERSÃO E ATUALIZAÇÃO ====================
    private void checkVersionAsync() {
        if (sessionEnding) return;
        lastVersionCheckMs = System.currentTimeMillis();
        AppExecutors.io(() -> {
            try {
                SharedPreferences sp = ApiClient.prefs(this);
                String tok = sp.getString("token", "");
                if (tok.isEmpty()) return;
                int cur = sp.getInt("version", 0);
                ApiClient.ApiResult r = ApiClient.checkVersion(this, tok);
                if (r.code == 401 || r.code == 403) {
                    runOnUiThread(() -> triggerSessionEndedOverlay(r.error));
                    return;
                }
                if (r.code == 200 && r.json != null) {
                    org.json.JSONArray tkVer = r.json.optJSONArray("tmdb_keys");
                    if (tkVer != null && tkVer.length() > 0) sp.edit().putString("tmdb_keys", tkVer.toString()).apply();
                    org.json.JSONArray okVer = r.json.optJSONArray("omdb_keys");
                    if (okVer != null && okVer.length() > 0) sp.edit().putString("omdb_keys", okVer.toString()).apply();
                    int latest = r.json.optInt("version", cur);
                    if (latest > cur && cur > 0) {
                        if (CatalogSyncManager.isOnWifi(this)) {
                            CatalogSyncManager.startForegroundWifiSync(this, false);
                        } else {
                            CatalogSyncManager.scheduleOneTimeWifiSync(this, false);
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed() || tvHomeNotice == null) return;
                                showingSyncNotice = true;
                                tvHomeNotice.setText("Novo catálogo disponível — será atualizado automaticamente no Wi-Fi");
                                tvHomeNotice.setVisibility(View.VISIBLE);
                                tvHomeNotice.setOnClickListener(v -> CatalogSyncManager.startForegroundWifiSync(this, true));
                            });
                        }
                    }
                    if (r.json.has("expires_at")) {
                        final String expAt = r.json.isNull("expires_at") ? "" : r.json.optString("expires_at", "").trim();
                        if (!expAt.isEmpty() && !"null".equalsIgnoreCase(expAt)) {
                            sp.edit().putString("expires_at", expAt).apply();
                        } else {
                            sp.edit().remove("expires_at").apply();
                        }
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            checkExpiryWarning();
                            maybeShowExpiryReminder();
                        });
                    }
                    final String noticeText = r.json.optString("notice", "").trim();
                    final String noticeId = r.json.optString("notice_id", "").trim();
                    final String seenId = sp.getString("notice_seen_id", "");
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || liveNoticeBar == null) return;
                        if (noticeText.isEmpty() || noticeId.isEmpty()) {
                            currentNoticeId = "";
                            liveNoticeBar.setVisibility(View.GONE);
                        } else if (!noticeId.equals(seenId)) {
                            currentNoticeId = noticeId;
                            tvLiveNoticeText.setText(noticeText);
                            liveNoticeBar.setVisibility(View.VISIBLE);
                        }
                    });
                }
            } catch (Exception ignored) {}
        });
    }

    private static boolean isTrustedUpdateUrl(String url) {
        if (url == null || !url.startsWith("https://")) return false;
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return false;
            String h = host.toLowerCase(Locale.ROOT);
            return h.equals("github.com") || h.endsWith(".github.com")
                    || h.equals("githubusercontent.com") || h.endsWith(".githubusercontent.com")
                    || h.contains("surubim");
        } catch (Exception e) {
            return false;
        }
    }

    private void checkMobileUpdateAsync() {
        AppExecutors.io(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/app-version.json?t=" + System.currentTimeMillis()).openConnection();
                c.setConnectTimeout(6000); c.setReadTimeout(6000);
                if (c.getResponseCode() != 200) return;
                final int maxBytes = 512 * 1024;
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n, total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > maxBytes) return;
                        baos.write(buf, 0, n);
                    }
                }
                JSONObject j = new JSONObject(new String(baos.toByteArray(), StandardCharsets.UTF_8));
                int remoteCode = j.optInt("versionCode", 0);
                String remoteName = j.optString("versionName", "");
                String apkUrl = j.optString("apkUrl", ApiClient.SITE + "/Surubim.apk").trim();
                String notes = j.optString("notes", j.optString("changelog", "")).trim();
                if (!isTrustedUpdateUrl(apkUrl)) return;
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                long localCode = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                if (remoteCode > localCode) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || homeUpdateCard == null) return;
                        if (tvUpdateVerTag != null && remoteName != null && !remoteName.isEmpty()) {
                            tvUpdateVerTag.setText(remoteName.startsWith("v") ? remoteName : ("v" + remoteName));
                        }
                        if (homeUpdateCard.getVisibility() != View.VISIBLE) {
                            homeUpdateCard.setAlpha(0f);
                            homeUpdateCard.setVisibility(View.VISIBLE);
                            homeUpdateCard.animate()
                                    .alpha(1f)
                                    .setDuration(260)
                                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f))
                                    .start();
                        }
                        homeUpdateCard.setOnClickListener(v -> {
                            v.animate().alpha(0.65f).setDuration(80).withEndAction(() -> {
                                v.animate().alpha(1f).setDuration(140).start();
                                SettingsActivity.openUpdateScreen(MainActivity.this, remoteName, remoteCode, apkUrl, notes);
                            }).start();
                        });
                    });
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        });
    }

    // ==================== ADAPTERS ====================

    // 1. Adapter do Hub de Categorias Ao Vivo (2 colunas, logo vetorial original + degradê próprio)
    private static int resolveLiveCategoryLogo(String rawName) {
        String s = rawName == null ? "" : rawName.toLowerCase(Locale.ROOT);
        if (s.contains("film") || s.contains("séri") || s.contains("seri")) return R.drawable.logo_cat_filmes;
        if (s.contains("24h") || s.contains("24 hora")) return R.drawable.logo_cat_24h;
        if (s.contains("abert") || s.contains("notíci") || s.contains("notici")) return R.drawable.logo_cat_noticias;
        if (s.contains("infantil") || s.contains("kids")) return R.drawable.logo_cat_infantil;
        if (s.contains("doc") || s.contains("varied")) return R.drawable.logo_cat_docs;
        if (s.contains("relig")) return R.drawable.logo_cat_religiosos;
        return R.drawable.logo_cat_outros;
    }

    private class LiveCategoryAdapter extends RecyclerView.Adapter<LiveCategoryAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            FrameLayout card;
            ImageView ivLogo, ivWatermark;
            FrameLayout badgeWrap;
            TextView tvName, tvCount;
            VH(View v, FrameLayout card, ImageView ivLogo, ImageView ivWatermark, FrameLayout badgeWrap, TextView tvName, TextView tvCount) {
                super(v);
                this.card = card; this.ivLogo = ivLogo; this.ivWatermark = ivWatermark;
                this.badgeWrap = badgeWrap; this.tvName = tvName; this.tvCount = tvCount;
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout card = new FrameLayout(MainActivity.this);
            RecyclerView.LayoutParams clp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(112));
            clp.setMargins(dp(5), dp(5), dp(5), dp(5));
            card.setLayoutParams(clp);
            card.setClipToOutline(true);
            GradientDrawable cardBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.parseColor("#131A2B"), Color.parseColor("#0A0F1A")});
            cardBg.setCornerRadius(dp(16));
            cardBg.setStroke(dp(1), Color.parseColor("#24FFFFFF"));
            card.setBackground(cardBg);

            // Marca d'água vetorial ultrassutil no canto superior direito (acabamento minimalista de luxo)
            ImageView ivWatermark = new ImageView(MainActivity.this);
            ivWatermark.setAlpha(0.085f);
            ivWatermark.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(dp(74), dp(74), Gravity.TOP | Gravity.END);
            wlp.setMargins(0, dp(-8), dp(-8), 0);
            card.addView(ivWatermark, wlp);

            LinearLayout content = new LinearLayout(MainActivity.this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(14), dp(14), dp(14), dp(13));

            FrameLayout badgeWrap = new FrameLayout(MainActivity.this);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setColor(Color.parseColor("#1ED9A441"));
            badgeBg.setCornerRadius(dp(12));
            badgeBg.setStroke(dp(1), Color.parseColor("#44D9A441"));
            badgeWrap.setBackground(badgeBg);
            ImageView ivLogo = new ImageView(MainActivity.this);
            ivLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            badgeWrap.addView(ivLogo, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
            content.addView(badgeWrap, new LinearLayout.LayoutParams(dp(40), dp(40)));

            View sp = new View(MainActivity.this);
            content.addView(sp, new LinearLayout.LayoutParams(1, 0, 1f));

            TextView tvName = new TextView(MainActivity.this);
            tvName.setTextColor(Color.WHITE);
            tvName.setTextSize(14.5f);
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            content.addView(tvName);

            TextView tvCount = new TextView(MainActivity.this);
            tvCount.setTextSize(11.5f);
            tvCount.setTextColor(Color.parseColor("#9BA5B8"));
            tvCount.setPadding(0, dp(2), 0, 0);
            content.addView(tvCount);

            card.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return new VH(card, card, ivLogo, ivWatermark, badgeWrap, tvName, tvCount);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.CategoryCount cc = liveCategories.get(pos);
            int logoRes = resolveLiveCategoryLogo(cc.name);
            h.ivLogo.setImageResource(logoRes);
            h.ivWatermark.setImageResource(logoRes);

            h.tvName.setText(cleanGroup(cc.name));
            h.tvCount.setText(cc.count + (cc.count == 1 ? " canal" : " canais"));
            h.tvCount.setTextColor(Color.parseColor("#D9A441"));
            h.itemView.setOnClickListener(v -> openLiveCategory(cc.name));
        }

        @Override
        public int getItemCount() {
            return liveCategories.size();
        }
    }

    private class LiveChannelAdapter extends RecyclerView.Adapter<LiveChannelAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            ImageView ivLogo, ivFav;
            TextView tvMono, tvName, tvQual, tvNowPlaying;
            VH(View v, ImageView ivLogo, TextView tvMono, TextView tvName, TextView tvQual, TextView tvNowPlaying, ImageView ivFav) {
                super(v);
                this.ivLogo = ivLogo; this.tvMono = tvMono; this.tvName = tvName; this.tvQual = tvQual; this.tvNowPlaying = tvNowPlaying; this.ivFav = ivFav;
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_card);
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            RecyclerView.LayoutParams rlp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(8);
            row.setLayoutParams(rlp);

            FrameLayout logoBox = new FrameLayout(MainActivity.this);
            GradientDrawable lbg = new GradientDrawable();
            lbg.setColor(Color.parseColor("#141B2B"));
            lbg.setCornerRadius(dp(10));
            logoBox.setBackground(lbg);

            TextView tvMono = new TextView(MainActivity.this);
            tvMono.setGravity(Gravity.CENTER);
            tvMono.setTextColor(Color.parseColor("#D9A441"));
            tvMono.setTextSize(14);
            tvMono.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            logoBox.addView(tvMono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            ImageView ivLogo = new ImageView(MainActivity.this);
            ivLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ivLogo.setPadding(dp(6), dp(6), dp(6), dp(6));
            logoBox.addView(ivLogo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(54), dp(42));
            llp.rightMargin = dp(12);
            row.addView(logoBox, llp);

            LinearLayout col = new LinearLayout(MainActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);

            TextView tvName = new TextView(MainActivity.this);
            tvName.setTextColor(Color.WHITE);
            tvName.setTextSize(14);
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            col.addView(tvName);

            TextView tvQual = new TextView(MainActivity.this);
            tvQual.setTextColor(Color.parseColor("#D9A441"));
            tvQual.setTextSize(10.5f);
            tvQual.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tvQual.setPadding(0, dp(2), 0, 0);
            col.addView(tvQual);

            TextView tvNowPlaying = new TextView(MainActivity.this);
            tvNowPlaying.setTextSize(11f);
            tvNowPlaying.setMaxLines(1);
            tvNowPlaying.setEllipsize(TextUtils.TruncateAt.END);
            tvNowPlaying.setPadding(0, dp(2), 0, 0);
            tvNowPlaying.setVisibility(View.GONE);
            col.addView(tvNowPlaying);

            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            ImageView ivFav = new ImageView(MainActivity.this);
            ivFav.setImageResource(R.drawable.ic_star);
            ivFav.setPadding(dp(8), dp(8), dp(8), dp(8));
            row.addView(ivFav, new LinearLayout.LayoutParams(dp(38), dp(38)));

            return new VH(row, ivLogo, tvMono, tvName, tvQual, tvNowPlaying, ivFav);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            ChannelGrouper.GroupedChannel gc = liveCategoryChannelsShown.get(pos);
            CatalogDb.Item it = gc.primary;
            h.tvName.setText(gc.displayName);
            if (SportsGuideHelper.BUCKET_SPORTS.equals(currentLiveCategory) && !todaySportsMatches.isEmpty()) {
                String teamCap = SportsGuideHelper.matchTeamCaptionForChannel(gc.displayName, todaySportsMatches);
                String epgNow = EpgHelper.getNow(gc.displayName);
                if (!teamCap.isEmpty()) {
                    h.tvNowPlaying.setText(teamCap);
                    h.tvNowPlaying.setTextColor(Color.parseColor(teamCap.startsWith("AO VIVO") ? "#34D399" : "#E8BE68"));
                    h.tvNowPlaying.setVisibility(View.VISIBLE);
                } else if (!epgNow.isEmpty()) {
                    h.tvNowPlaying.setText(epgNow);
                    h.tvNowPlaying.setTextColor(Color.parseColor("#D9A441"));
                    h.tvNowPlaying.setVisibility(View.VISIBLE);
                } else {
                    String cap = SportsGuideHelper.matchCaptionForChannel(gc.displayName, todaySportsMatches);
                    if (!cap.isEmpty()) {
                        h.tvNowPlaying.setText(cap);
                        h.tvNowPlaying.setTextColor(Color.parseColor(cap.startsWith("AO VIVO") ? "#34D399" : "#E8BE68"));
                        h.tvNowPlaying.setVisibility(View.VISIBLE);
                    } else {
                        h.tvNowPlaying.setVisibility(View.GONE);
                    }
                }
            } else {
                String epgNow = EpgHelper.getNow(gc.displayName);
                if (!epgNow.isEmpty()) {
                    h.tvNowPlaying.setText(epgNow);
                    h.tvNowPlaying.setTextColor(Color.parseColor("#D9A441"));
                    h.tvNowPlaying.setVisibility(View.VISIBLE);
                } else {
                    h.tvNowPlaying.setVisibility(View.GONE);
                }
            }
            h.tvMono.setText(extractMonogram(gc.displayName));
            h.tvQual.setText("AO VIVO  ·  " + gc.summary);

            if (it.logo != null && it.logo.startsWith("http")) {
                ImageLoader.get(MainActivity.this).load(it.logo, h.ivLogo);
            } else {
                h.ivLogo.setImageBitmap(null);
            }

            final String itemTag = it.url != null ? it.url : "";
            h.itemView.setTag(itemTag);
            if (liveFavUrlsLoaded) {
                boolean favCached = liveFavUrls.contains(itemTag);
                h.ivFav.setImageResource(favCached ? R.drawable.ic_star_filled : R.drawable.ic_star);
                if (!favCached) h.ivFav.setColorFilter(Color.parseColor("#6D778B"), PorterDuff.Mode.SRC_IN);
                else h.ivFav.clearColorFilter();
            } else {
                h.ivFav.setImageResource(R.drawable.ic_star);
                h.ivFav.setColorFilter(Color.parseColor("#6D778B"), PorterDuff.Mode.SRC_IN);
                AppExecutors.io(() -> {
                    boolean fav = CatalogDb.get(MainActivity.this).isFavorite(it);
                    if (fav && !itemTag.isEmpty()) liveFavUrls.add(itemTag);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || !itemTag.equals(h.itemView.getTag())) return;
                        h.ivFav.setImageResource(fav ? R.drawable.ic_star_filled : R.drawable.ic_star);
                        if (!fav) h.ivFav.setColorFilter(Color.parseColor("#6D778B"), PorterDuff.Mode.SRC_IN);
                        else h.ivFav.clearColorFilter();
                    });
                });
            }

            h.ivFav.setOnClickListener(v -> AppExecutors.io(() -> {
                boolean now = CatalogDb.get(MainActivity.this).toggleFavorite(it);
                if (!itemTag.isEmpty()) {
                    if (now) liveFavUrls.add(itemTag);
                    else liveFavUrls.remove(itemTag);
                }
                CloudSyncHelper.pushAsync(MainActivity.this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (itemTag.equals(h.itemView.getTag())) {
                        h.ivFav.setImageResource(now ? R.drawable.ic_star_filled : R.drawable.ic_star);
                        if (!now) h.ivFav.setColorFilter(Color.parseColor("#6D778B"), PorterDuff.Mode.SRC_IN);
                        else h.ivFav.clearColorFilter();
                    }
                    Toast.makeText(MainActivity.this, now ? "Canal salvo nos Favoritos" : "Removido dos Favoritos", Toast.LENGTH_SHORT).show();
                });
            }));

            h.itemView.setOnClickListener(v -> {
                Intent i = new Intent(MainActivity.this, PlayerActivity.class);
                i.putExtra("title", gc.displayName);
                i.putExtra("url", it.url);
                i.putExtra("type", 0);
                i.putExtra("group", it.grp);
                i.putExtra("logo", it.logo);
                i.putExtra("qual_labels", gc.qualLabels);
                i.putExtra("qual_urls", gc.qualUrls);
                startActivity(i);
            });
        }

        @Override
        public int getItemCount() { return liveCategoryChannelsShown.size(); }
    }

    private static String extractMonogram(String name) {
        if (name == null || name.trim().isEmpty()) return "TV";
        String clean = name.replaceAll("[^A-Za-z0-9\\s]", " ").trim();
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        return clean.length() >= 2 ? clean.substring(0, 2).toUpperCase(Locale.ROOT) : clean.toUpperCase(Locale.ROOT);
    }

    private static String detectQuality(String name) {
        if (name == null) return "";
        String u = name.toUpperCase(Locale.ROOT);
        if (u.contains("4K") || u.contains("UHD")) return "4K";
        if (u.contains("FHD") || u.contains("1080")) return "FHD";
        if (u.contains("HD") || u.contains("720")) return "HD";
        if (u.contains("SD")) return "SD";
        return "";
    }

    // 3. Adapter da Aba Downloads
    private class DownloadsAdapter extends RecyclerView.Adapter<DownloadsAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            ImageView ivPoster, ivDel;
            TextView tvTitle, tvStatus, tvPlay;
            ProgressBar pb;
            VH(View v, ImageView ivPoster, TextView tvTitle, TextView tvStatus, ProgressBar pb, TextView tvPlay, ImageView ivDel) {
                super(v);
                this.ivPoster = ivPoster; this.tvTitle = tvTitle; this.tvStatus = tvStatus;
                this.pb = pb; this.tvPlay = tvPlay; this.ivDel = ivDel;
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card);
            card.setPadding(dp(10), dp(10), dp(10), dp(10));
            RecyclerView.LayoutParams clp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = dp(10);
            card.setLayoutParams(clp);

            FrameLayout pWrap = new FrameLayout(MainActivity.this);
            pWrap.setBackgroundResource(R.drawable.bg_poster_card);
            pWrap.setClipToOutline(true);
            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            pWrap.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(58), dp(84));
            plp.rightMargin = dp(12);
            card.addView(pWrap, plp);

            LinearLayout col = new LinearLayout(MainActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);

            TextView tvTitle = new TextView(MainActivity.this);
            tvTitle.setTextColor(Color.WHITE);
            tvTitle.setTextSize(14);
            tvTitle.setMaxLines(2);
            tvTitle.setEllipsize(TextUtils.TruncateAt.END);
            tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            col.addView(tvTitle);

            TextView tvStatus = new TextView(MainActivity.this);
            tvStatus.setTextColor(Color.parseColor("#9BA5B8"));
            tvStatus.setTextSize(11.5f);
            tvStatus.setPadding(0, dp(4), 0, dp(4));
            col.addView(tvStatus);

            ProgressBar pb = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.getProgressDrawable().setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
            col.addView(pb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5)));

            TextView tvPlay = new TextView(MainActivity.this);
            tvPlay.setText("Assistir offline");
            tvPlay.setGravity(Gravity.CENTER);
            tvPlay.setTextColor(Color.parseColor("#120E08"));
            tvPlay.setTextSize(11.5f);
            tvPlay.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvPlay.setBackgroundResource(R.drawable.bg_gold_pill);
            tvPlay.setPadding(dp(14), dp(5), dp(14), dp(5));
            LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pblp.topMargin = dp(6);
            col.addView(tvPlay, pblp);

            card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            ImageView ivDel = new ImageView(MainActivity.this);
            ivDel.setImageResource(R.drawable.ic_trash);
            ivDel.setColorFilter(Color.parseColor("#8A94A8"), PorterDuff.Mode.SRC_IN);
            ivDel.setPadding(dp(8), dp(8), dp(8), dp(8));
            card.addView(ivDel, new LinearLayout.LayoutParams(dp(38), dp(38)));

            return new VH(card, iv, tvTitle, tvStatus, pb, tvPlay, ivDel);
        }

        private void bindStatusUi(@NonNull VH h, CatalogDb.DownloadRecord r) {
            DownloadManagerHelper dm = DownloadManagerHelper.get(MainActivity.this);
            if (r.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
                h.pb.setVisibility(View.VISIBLE);
                boolean knownTotal = r.bytesTotal > 0;
                h.pb.setIndeterminate(!knownTotal && r.bytesDone == 0);
                h.pb.setProgress(knownTotal ? r.getPercent() : 0);
                h.tvPlay.setVisibility(View.GONE);
                if (r.bytesDone <= 0) {
                    h.tvStatus.setText("Conectando ao servidor...");
                } else {
                    String sizeTxt = knownTotal
                            ? (DownloadManagerHelper.formatBytes(r.bytesDone) + " / " + DownloadManagerHelper.formatBytes(r.bytesTotal))
                            : DownloadManagerHelper.formatBytes(r.bytesDone);
                    String spd = dm.getLiveSpeedText(r.url);
                    String eta = dm.getLiveEtaText(r.url);
                    StringBuilder st = new StringBuilder();
                    st.append(knownTotal ? ("Baixando " + r.getPercent() + "%") : "Baixando");
                    st.append("  ·  ").append(sizeTxt);
                    if (!spd.isEmpty()) st.append("  ·  ").append(spd);
                    if (!eta.isEmpty()) st.append("  ·  ").append(eta);
                    h.tvStatus.setText(st.toString());
                }
                h.tvStatus.setTextColor(Color.parseColor("#D9A441"));
            } else if (r.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
                h.pb.setVisibility(View.VISIBLE);
                h.pb.setIndeterminate(false);
                h.pb.setProgress(0);
                h.tvPlay.setVisibility(View.GONE);
                int qPos = dm.getQueuePosition(r.url);
                h.tvStatus.setText(qPos > 0 ? ("Na fila (#" + qPos + ")  ·  Aguardando vez...") : "Na fila de download...");
                h.tvStatus.setTextColor(Color.parseColor("#9BA5B8"));
            } else if (r.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
                h.pb.setVisibility(View.GONE);
                h.pb.setIndeterminate(false);
                h.tvPlay.setVisibility(View.VISIBLE);
                h.tvPlay.setText("Assistir offline");
                h.tvStatus.setText("Pronto offline  ·  " + DownloadManagerHelper.formatBytes(r.bytesDone));
                h.tvStatus.setTextColor(Color.parseColor("#34D399"));
            } else {
                h.pb.setVisibility(View.GONE);
                h.pb.setIndeterminate(false);
                h.tvPlay.setVisibility(View.VISIBLE);
                h.tvPlay.setText("Tentar novamente");
                h.tvStatus.setText("Falha no download — toque para tentar novamente");
                h.tvStatus.setTextColor(Color.parseColor("#F87171"));
            }
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos, @NonNull List<Object> payloads) {
            if (!payloads.isEmpty() && pos >= 0 && pos < downloadList.size()) {
                bindStatusUi(h, downloadList.get(pos));
                return;
            }
            onBindViewHolder(h, pos);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.DownloadRecord r = downloadList.get(pos);
            h.tvTitle.setText(r.title);
            TmdbClient.loadCardPoster(MainActivity.this, r.type, r.seriesName != null && !r.seriesName.isEmpty() ? r.seriesName : r.title, r.poster, h.ivPoster, null);
            bindStatusUi(h, r);

            View.OnClickListener playOffline = v -> AppExecutors.io(() -> {
                String uri = DownloadManagerHelper.get(MainActivity.this).getCompletedPlayableUri(r.url);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (uri == null) {
                        Toast.makeText(MainActivity.this, "Arquivo ainda não está disponível offline.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Intent i = new Intent(MainActivity.this, PlayerActivity.class);
                    i.putExtra("title", r.title);
                    i.putExtra("url", uri);
                    i.putExtra("canonical_url", r.url);
                    i.putExtra("type", r.type);
                    i.putExtra("group", r.grp);
                    i.putExtra("logo", r.poster);
                    i.putExtra("series_name", r.seriesName);
                    startActivity(i);
                });
            });
            h.tvPlay.setOnClickListener(v -> {
                if (r.status == CatalogDb.DownloadRecord.STATUS_FAILED) {
                    DownloadManagerHelper dm = DownloadManagerHelper.get(MainActivity.this);
                    dm.enqueue(r.type, r.title, r.url, r.poster, r.grp, r.seriesName, r.season, r.episode);
                    int qPos = dm.getQueuePosition(r.url);
                    Toast.makeText(MainActivity.this, qPos > 0 ? ("Adicionado à fila (#" + qPos + ")") : "Reiniciando download...", Toast.LENGTH_SHORT).show();
                    refreshDownloads();
                } else {
                    playOffline.onClick(v);
                }
            });
            h.itemView.setOnClickListener(v -> {
                if (r.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) playOffline.onClick(v);
            });
            h.ivDel.setOnClickListener(v -> new androidx.appcompat.app.AlertDialog.Builder(MainActivity.this)
                    .setTitle("Remover download?")
                    .setMessage("Deseja excluir " + r.title + " do armazenamento do aparelho?")
                    .setPositiveButton("Remover", (d, w) -> AppExecutors.io(() -> {
                        SmartDownloadEngine.unmarkSmartUrl(MainActivity.this, r.seriesName, r.url);
                        DownloadManagerHelper.get(MainActivity.this).cancelOrDelete(r.url);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            refreshDownloads();
                        });
                    }))
                    .setNegativeButton("Cancelar", null)
                    .show());
        }

        @Override
        public int getItemCount() { return downloadList.size(); }
    }


    // 4A. Número gigante vazado com contorno (estilo cinema Prime Video) + efeito 3D encaixado no 10
    private static class OutlinedRankView extends View {
        private final android.graphics.Paint fillPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint strokePaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint backFillPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint backStrokePaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint shadowPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private String rankText = "1";
        private int rankNum = 1;
        private float cachedDigitOneWidth = 0f;
        private final float density;

        OutlinedRankView(Context ctx, boolean kidsMode) {
            super(ctx);
            this.density = ctx.getResources().getDisplayMetrics().density;
            Typeface tf = Typeface.create("sans-serif-black", Typeface.BOLD);

            fillPaint.setTypeface(tf);
            fillPaint.setStyle(android.graphics.Paint.Style.FILL);
            fillPaint.setColor(Color.parseColor("#06070B"));
            fillPaint.setTextAlign(android.graphics.Paint.Align.LEFT);

            strokePaint.setTypeface(tf);
            strokePaint.setStyle(android.graphics.Paint.Style.STROKE);
            strokePaint.setStrokeWidth(2.4f * density);
            strokePaint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            strokePaint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            strokePaint.setColor(kidsMode ? Color.parseColor("#38BDF8") : Color.parseColor("#EEF1F7"));
            strokePaint.setTextAlign(android.graphics.Paint.Align.LEFT);

            backFillPaint.setTypeface(tf);
            backFillPaint.setStyle(android.graphics.Paint.Style.FILL);
            backFillPaint.setColor(Color.parseColor("#0B0E16"));
            backFillPaint.setTextAlign(android.graphics.Paint.Align.LEFT);

            backStrokePaint.setTypeface(tf);
            backStrokePaint.setStyle(android.graphics.Paint.Style.STROKE);
            backStrokePaint.setStrokeWidth(2.2f * density);
            backStrokePaint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            backStrokePaint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            backStrokePaint.setColor(kidsMode ? Color.parseColor("#2A9FD6") : Color.parseColor("#B6C0D0"));
            backStrokePaint.setTextAlign(android.graphics.Paint.Align.LEFT);

            shadowPaint.setTypeface(tf);
            shadowPaint.setStyle(android.graphics.Paint.Style.FILL_AND_STROKE);
            shadowPaint.setStrokeWidth(3.2f * density);
            shadowPaint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            shadowPaint.setColor(Color.parseColor("#D9030407"));
            shadowPaint.setTextAlign(android.graphics.Paint.Align.LEFT);
        }

        void setRank(int rank) {
            this.rankNum = rank;
            this.rankText = String.valueOf(rank);
            float spSize = (rank >= 10) ? 80f : 96f;
            float px = spSize * density;
            fillPaint.setTextSize(px);
            strokePaint.setTextSize(px);
            backFillPaint.setTextSize(px);
            backStrokePaint.setTextSize(px);
            shadowPaint.setTextSize(px);
            cachedDigitOneWidth = (rank >= 10) ? fillPaint.measureText("1") : 0f;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            if (rankText == null || rankText.isEmpty()) return;
            float y = getHeight() - (6f * density);

            if (rankNum >= 10 && rankText.length() == 2) {
                String d1 = rankText.substring(0, 1);
                String d2 = rankText.substring(1, 2);
                float x1 = 1f * density;
                float x2 = x1 + (cachedDigitOneWidth * 0.56f);
                float y2 = y - (1.5f * density);

                // 1) "0" com profundidade 3D atrás do "1"
                canvas.drawText(d2, x2 + (2.2f * density), y2 + (2.2f * density), shadowPaint);
                canvas.drawText(d2, x2, y2, backStrokePaint);
                canvas.drawText(d2, x2, y2, backFillPaint);

                // 2) Sombra projetada do "1" sobre o "0"
                canvas.drawText(d1, x1 + (4.2f * density), y + (1.2f * density), shadowPaint);

                // 3) "1" em primeiro plano, afastado à esquerda
                canvas.drawText(d1, x1, y, strokePaint);
                canvas.drawText(d1, x1, y, fillPaint);
                return;
            }

            float x = 3f * density;
            canvas.drawText(rankText, x, y, strokePaint);
            canvas.drawText(rankText, x, y, fillPaint);
        }
    }

    // 4B. Carrossel Top 10 Cinema 16:9 (número gigante vazado por trás + backdrop HD + logo PNG oficial TMDB)
    private class Top10ShowcaseAdapter extends RecyclerView.Adapter<Top10ShowcaseAdapter.VH> {
        private final List<CatalogDb.Item> data;
        private final int cardW;
        private final int cardH;
        private final int rankPeek;
        private final boolean kidsMode;

        Top10ShowcaseAdapter(List<CatalogDb.Item> data) {
            this.data = data;
            this.kidsMode = ProfileManager.isKidsMode(MainActivity.this);
            int screenW = getResources().getDisplayMetrics().widthPixels;
            this.rankPeek = dp(38);
            this.cardW = UiScale.top10CardWidthPx(MainActivity.this, screenW);
            this.cardH = (int) (this.cardW * 9f / 16f);
        }

        class VH extends RecyclerView.ViewHolder {
            OutlinedRankView rankView;
            LinearLayout colBox;
            ImageView ivBackdrop, ivLogo;
            TextView tvTitleFallback, tvPillType, tvPillRating, tvMeta;
            String bindKey;

            VH(View v, OutlinedRankView rankView, LinearLayout colBox, ImageView ivBackdrop, ImageView ivLogo,
               TextView tvTitleFallback, TextView tvPillType, TextView tvPillRating, TextView tvMeta) {
                super(v);
                this.rankView = rankView;
                this.colBox = colBox;
                this.ivBackdrop = ivBackdrop;
                this.ivLogo = ivLogo;
                this.tvTitleFallback = tvTitleFallback;
                this.tvPillType = tvPillType;
                this.tvPillRating = tvPillRating;
                this.tvMeta = tvMeta;
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout root = new FrameLayout(MainActivity.this);
            root.setClipChildren(false);
            root.setClipToPadding(false);
            RecyclerView.LayoutParams rlp = new RecyclerView.LayoutParams(
                    cardW + rankPeek, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(dp(2), 0, dp(10), 0);
            root.setLayoutParams(rlp);

            // Camada 1 (trás/esquerda): Número gigante vazado parcialmente atrás do card 16:9
            OutlinedRankView rankView = new OutlinedRankView(MainActivity.this, kidsMode);
            FrameLayout.LayoutParams numLp = new FrameLayout.LayoutParams(dp(104), dp(112), Gravity.TOP | Gravity.START);
            numLp.topMargin = Math.max(0, cardH - dp(108));
            numLp.leftMargin = 0;
            root.addView(rankView, numLp);

            // Camada 2 (frente/direita): Card 16:9 + barra de metadados abaixo
            LinearLayout col = new LinearLayout(MainActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            FrameLayout.LayoutParams colLp = new FrameLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
            colLp.leftMargin = rankPeek;
            root.addView(col, colLp);

            FrameLayout card = new FrameLayout(MainActivity.this);
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setColor(Color.parseColor("#111217"));
            cardBg.setCornerRadius(dp(14));
            cardBg.setStroke(dp(1), Color.parseColor("#22FFFFFF"));
            card.setBackground(cardBg);
            card.setClipToOutline(true);
            card.setElevation(dp(4));

            ImageView ivBackdrop = new ImageView(MainActivity.this);
            ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(ivBackdrop, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Scrim suave inferior para destacar a logo oficial da TMDB
            View scrim = new View(MainActivity.this);
            scrim.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, Color.parseColor("#3806070B"), Color.parseColor("#D406070B")}));
            card.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (cardH * 0.65f), Gravity.BOTTOM));

            // Logo PNG oficial da TMDB centralizada na parte inferior do card
            ImageView ivLogo = new ImageView(MainActivity.this);
            ivLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ivLogo.setVisibility(View.GONE);
            FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams((int) (cardW * 0.72f), dp(58), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            logoLp.bottomMargin = dp(12);
            card.addView(ivLogo, logoLp);

            // Fallback tipográfico elegante (só aparece se não houver logo PNG na TMDB)
            TextView tvTitleFallback = new TextView(MainActivity.this);
            tvTitleFallback.setTextColor(Color.WHITE);
            tvTitleFallback.setTextSize(17f);
            tvTitleFallback.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
            tvTitleFallback.setGravity(Gravity.CENTER);
            tvTitleFallback.setMaxLines(2);
            tvTitleFallback.setEllipsize(TextUtils.TruncateAt.END);
            tvTitleFallback.setShadowLayer(dp(4), 0, dp(2), Color.parseColor("#CC000000"));
            tvTitleFallback.setPadding(dp(14), 0, dp(14), dp(14));
            card.addView(tvTitleFallback, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            // Selo minimalista "S" no canto inferior direito
            TextView tvBrand = new TextView(MainActivity.this);
            tvBrand.setText("SURUBIM");
            tvBrand.setTextColor(Color.parseColor("#CCFFFFFF"));
            tvBrand.setTextSize(8.5f);
            tvBrand.setLetterSpacing(0.12f);
            tvBrand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            FrameLayout.LayoutParams brLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            brLp.topMargin = dp(9);
            brLp.rightMargin = dp(11);
            card.addView(tvBrand, brLp);

            col.addView(card, new LinearLayout.LayoutParams(cardW, cardH));

            // Linha de metadados abaixo do card (alinhada à esquerda do card)
            LinearLayout metaRow = new LinearLayout(MainActivity.this);
            metaRow.setOrientation(LinearLayout.HORIZONTAL);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(9);
            col.addView(metaRow, mlp);

            TextView tvPillType = new TextView(MainActivity.this);
            tvPillType.setTextColor(Color.parseColor("#0B0C10"));
            tvPillType.setTextSize(9.5f);
            tvPillType.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvPillType.setLetterSpacing(0.04f);
            GradientDrawable pillWhite = new GradientDrawable();
            pillWhite.setColor(Color.WHITE);
            pillWhite.setCornerRadius(dp(4));
            tvPillType.setBackground(pillWhite);
            tvPillType.setPadding(dp(6), dp(2), dp(6), dp(2));
            metaRow.addView(tvPillType);

            TextView tvPillRating = new TextView(MainActivity.this);
            tvPillRating.setTextColor(Color.parseColor("#E5B853"));
            tvPillRating.setTextSize(10.5f);
            tvPillRating.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            GradientDrawable pillGold = new GradientDrawable();
            pillGold.setColor(Color.parseColor("#1FE5B853"));
            pillGold.setStroke(dp(1), Color.parseColor("#44E5B853"));
            pillGold.setCornerRadius(dp(4));
            tvPillRating.setBackground(pillGold);
            tvPillRating.setPadding(dp(6), dp(2), dp(6), dp(2));
            LinearLayout.LayoutParams ratLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ratLp.leftMargin = dp(6);
            tvPillRating.setVisibility(View.GONE);
            metaRow.addView(tvPillRating, ratLp);

            TextView tvMeta = new TextView(MainActivity.this);
            tvMeta.setTextColor(Color.parseColor("#B4BCCB"));
            tvMeta.setTextSize(11.5f);
            tvMeta.setMaxLines(1);
            tvMeta.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams txLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            txLp.leftMargin = dp(8);
            metaRow.addView(tvMeta, txLp);

            // Micro-animação tátil ao tocar
            card.setOnTouchListener((v, ev) -> {
                int act = ev.getActionMasked();
                if (act == android.view.MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start();
                } else if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                }
                return false;
            });

            return new VH(root, rankView, col, ivBackdrop, ivLogo, tvTitleFallback, tvPillType, tvPillRating, tvMeta);
        }

        private void applyMetaRow(VH h, CatalogDb.Item it, CatalogDb.TmdbEntry entry) {
            boolean isSeries = (it.type == 2);
            String year = (entry != null && entry.year != null) ? entry.year.trim() : "";
            boolean isNew = year.startsWith("2025") || year.startsWith("2026") || year.startsWith("2027");
            h.tvPillType.setText(isNew ? (isSeries ? "NOVA SÉRIE" : "NOVO FILME") : (isSeries ? "SÉRIE" : "FILME"));

            String rating = (entry != null && entry.rating != null) ? entry.rating.trim() : "";
            if (!rating.isEmpty() && !"0.0".equals(rating)) {
                h.tvPillRating.setText("★ " + rating);
                h.tvPillRating.setVisibility(View.VISIBLE);
            } else {
                h.tvPillRating.setVisibility(View.GONE);
            }

            StringBuilder meta = new StringBuilder();
            if (!year.isEmpty()) meta.append(year);
            String rt = (entry != null && entry.runtime != null) ? entry.runtime.trim() : "";
            if (!rt.isEmpty()) {
                if (meta.length() > 0) meta.append(" · ");
                meta.append(rt);
            } else if (it.grp != null && !it.grp.trim().isEmpty()) {
                String cleanGrp = it.grp.replaceAll("(?i)^(filmes|séries|series|vod)\\s*[|\\-:\\u2022]\\s*", "").trim();
                if (!cleanGrp.isEmpty() && cleanGrp.length() <= 24) {
                    if (meta.length() > 0) meta.append(" · ");
                    meta.append(cleanGrp);
                }
            }
            h.tvMeta.setText(meta.length() > 0 ? meta.toString() : "Em alta no SURUBIM");
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            final CatalogDb.Item it = data.get(pos);
            final String key = it.type + ":" + it.name + ":" + pos;
            h.bindKey = key;
            final int rank = pos + 1;
            h.rankView.setRank(rank);
            final int peek = (rank >= 10) ? (rankPeek + dp(12)) : rankPeek;
            ViewGroup.LayoutParams rlpCur = h.itemView.getLayoutParams();
            if (rlpCur != null && rlpCur.width != cardW + peek) {
                rlpCur.width = cardW + peek;
                h.itemView.setLayoutParams(rlpCur);
            }
            if (h.colBox != null && h.colBox.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams clp = (FrameLayout.LayoutParams) h.colBox.getLayoutParams();
                if (clp.leftMargin != peek) {
                    clp.leftMargin = peek;
                    h.colBox.setLayoutParams(clp);
                }
            }

            final String displayTitle = cleanDisplayTitle(it.name);
            h.tvTitleFallback.setText(displayTitle);
            h.tvTitleFallback.setVisibility(View.VISIBLE);
            h.ivLogo.setImageDrawable(null);
            h.ivLogo.setVisibility(View.GONE);

            // 1. Backdrop 16:9 HD (fast-path 0ms da RAM -> TMDB)
            CatalogDb.TmdbEntry cached = TmdbClient.getCachedEntry(MainActivity.this, it.type, it.name, it.grp);
            if (cached != null && cached.backdrop != null && cached.backdrop.startsWith("http")) {
                android.graphics.Bitmap cachedBd = ImageLoader.get(MainActivity.this).getCachedHero(cached.backdrop);
                if (cachedBd != null && !cachedBd.isRecycled()) {
                    h.ivBackdrop.setImageBitmap(cachedBd);
                } else {
                    ImageLoader.get(MainActivity.this).loadHero(cached.backdrop, h.ivBackdrop);
                }
            } else {
                TmdbClient.loadCardBackdrop(MainActivity.this, it.type, it.name, it.grp, it.logo, h.ivBackdrop);
            }

            // 2. Metadados abaixo do card (fast-path 0ms -> async TMDB)
            applyMetaRow(h, it, cached);
            if (cached == null) {
                TmdbClient.fetchDetails(MainActivity.this, it.type, it.name, it.grp, entry -> {
                    if (entry != null && key.equals(h.bindKey)) {
                        applyMetaRow(h, it, entry);
                    }
                });
            }

            // 3. Logo PNG oficial da TMDB (fast-path 0ms da RAM -> async TMDB)
            String cachedLogoUrl = TmdbClient.getCachedLogoUrl(it.type, it.name);
            if (cachedLogoUrl != null && cachedLogoUrl.startsWith("http")) {
                android.graphics.Bitmap bmp = ImageLoader.get(MainActivity.this).getCachedHero(cachedLogoUrl);
                if (bmp != null && !bmp.isRecycled()) {
                    h.ivLogo.setImageBitmap(bmp);
                    h.ivLogo.setVisibility(View.VISIBLE);
                    h.tvTitleFallback.setVisibility(View.GONE);
                } else {
                    ImageLoader.get(MainActivity.this).loadHeroWithCallback(cachedLogoUrl, loaded -> {
                        if (loaded != null && !loaded.isRecycled() && key.equals(h.bindKey)) {
                            h.ivLogo.setImageBitmap(loaded);
                            h.ivLogo.setVisibility(View.VISIBLE);
                            h.tvTitleFallback.setVisibility(View.GONE);
                        }
                    });
                }
            } else {
                TmdbClient.fetchTitleLogo(MainActivity.this, it.type, it.name, it.grp, logoUrl -> {
                    if (logoUrl != null && logoUrl.startsWith("http") && key.equals(h.bindKey)) {
                        ImageLoader.get(MainActivity.this).loadHeroWithCallback(logoUrl, loaded -> {
                            if (loaded != null && !loaded.isRecycled() && key.equals(h.bindKey)) {
                                h.ivLogo.setImageBitmap(loaded);
                                h.ivLogo.setVisibility(View.VISIBLE);
                                h.tvTitleFallback.setVisibility(View.GONE);
                            }
                        });
                    }
                });
            }

            h.itemView.setOnClickListener(v -> openItem(it));
        }

        @Override
        public int getItemCount() { return data.size(); }
    }

    // 4. Carrossel Horizontal (Início + Top 10)
    private class RailAdapter extends RecyclerView.Adapter<RailAdapter.VH> {
        private final List<CatalogDb.Item> data;
        private final boolean ranked;
        RailAdapter(List<CatalogDb.Item> data, boolean ranked) { this.data = data; this.ranked = ranked; }

        class VH extends RecyclerView.ViewHolder {
            ImageView iv; TextView tv, tvRank;
            VH(View v, ImageView iv, TextView tv, TextView tvRank) { super(v); this.iv = iv; this.tv = tv; this.tvRank = tvRank; }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.BOTTOM);
            RecyclerView.LayoutParams rlp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            rlp.setMargins(dp(4), 0, dp(6), 0);
            row.setLayoutParams(rlp);

            TextView tvRank = null;
            if (ranked) {
                tvRank = new TextView(MainActivity.this);
                tvRank.setTextColor(Color.parseColor(ProfileManager.isKidsMode(MainActivity.this) ? "#38BDF8" : "#D9A441"));
                tvRank.setTextSize(44);
                tvRank.setIncludeFontPadding(false);
                tvRank.setGravity(Gravity.BOTTOM | Gravity.END);
                tvRank.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
                tvRank.setPadding(0, 0, dp(4), 0);
                tvRank.setTranslationY(dp(2));
                row.addView(tvRank, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            FrameLayout card = new FrameLayout(MainActivity.this);
            card.setBackgroundResource(R.drawable.bg_poster_card);
            card.setClipToOutline(true);

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View sc = new View(MainActivity.this);
            sc.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, Color.parseColor("#CC07090E"), Color.parseColor("#F507090E")}));
            card.addView(sc, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(62), Gravity.BOTTOM));

            TextView tv = new TextView(MainActivity.this);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(11);
            tv.setMaxLines(2);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tv.setPadding(dp(8), 0, dp(8), dp(7));
            card.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            row.addView(card, new LinearLayout.LayoutParams(UiScale.sdp(MainActivity.this, 120), UiScale.sdp(MainActivity.this, 180)));
            return new VH(row, iv, tv, tvRank);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = data.get(pos);
            h.tv.setText(it.type == 0 ? it.name : cleanDisplayTitle(it.name));
            if (h.tvRank != null) h.tvRank.setText(String.valueOf(pos + 1));
            TmdbClient.loadCardPoster(MainActivity.this, it.type, it.name, it.grp, it.logo, h.iv, null);
            h.itemView.setOnClickListener(v -> openItem(it));
        }

        @Override
        public int getItemCount() { return data.size(); }
    }

    // 5. Carrossel Mini Ao Vivo na Home (com monograma fallback!)
    private class LiveMiniRailAdapter extends RecyclerView.Adapter<LiveMiniRailAdapter.VH> {
        private final List<CatalogDb.Item> data;
        LiveMiniRailAdapter(List<CatalogDb.Item> data) { this.data = data; }
        class VH extends RecyclerView.ViewHolder {
            ImageView iv; TextView tv, tvMono;
            VH(View v, ImageView iv, TextView tv, TextView tvMono) { super(v); this.iv = iv; this.tv = tv; this.tvMono = tvMono; }
        }
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout card = new FrameLayout(MainActivity.this);
            card.setBackgroundResource(R.drawable.bg_card);
            card.setClipToOutline(true);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(dp(146), dp(92));
            lp.setMargins(dp(4), 0, dp(6), 0);
            card.setLayoutParams(lp);

            TextView mono = new TextView(MainActivity.this);
            mono.setGravity(Gravity.CENTER);
            mono.setTextColor(Color.parseColor("#33D9A441"));
            mono.setTextSize(22);
            mono.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
            mono.setPadding(0, 0, 0, dp(16));
            card.addView(mono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(dp(16), dp(10), dp(16), dp(26));
            card.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TextView tv = new TextView(MainActivity.this);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(11);
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(8), 0, dp(8), dp(6));
            card.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            return new VH(card, iv, tv, mono);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = data.get(pos);
            h.tv.setText(it.type == 0 ? it.name : cleanDisplayTitle(it.name));
            h.tvMono.setText(extractMonogram(it.name));
            if (it.logo != null && it.logo.startsWith("http")) ImageLoader.get(MainActivity.this).load(it.logo, h.iv);
            else h.iv.setImageBitmap(null);
            h.itemView.setOnClickListener(v -> openItem(it));
        }
        @Override
        public int getItemCount() { return data.size(); }
    }

    // 6. Grade de Posters (Filmes, Séries e Busca)
    private class GridAdapter extends RecyclerView.Adapter<GridAdapter.VH> {
        private final List<CatalogDb.Item> data;
        GridAdapter(List<CatalogDb.Item> data) { this.data = data; }
        class VH extends RecyclerView.ViewHolder {
            ImageView iv; TextView tv, tvBadge;
            VH(View v, ImageView iv, TextView tv, TextView tvBadge) { super(v); this.iv = iv; this.tv = tv; this.tvBadge = tvBadge; }
        }
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout card = new FrameLayout(MainActivity.this);
            card.setBackgroundResource(R.drawable.bg_poster_card);
            card.setClipToOutline(true);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(164));
            lp.setMargins(dp(4), dp(5), dp(4), dp(5));
            card.setLayoutParams(lp);

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View sc = new View(MainActivity.this);
            sc.setBackground(ditheredGrad(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, Color.parseColor("#CC07090E"), Color.parseColor("#F507090E")}));
            card.addView(sc, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58), Gravity.BOTTOM));

            TextView tvBadge = new TextView(MainActivity.this);
            tvBadge.setTextColor(Color.parseColor("#D9A441"));
            tvBadge.setBackgroundColor(Color.parseColor("#CC07090E"));
            tvBadge.setTextSize(9);
            tvBadge.setTypeface(Typeface.DEFAULT_BOLD);
            tvBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
            tvBadge.setVisibility(View.GONE);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            blp.setMargins(0, dp(6), dp(6), 0);
            card.addView(tvBadge, blp);

            TextView tv = new TextView(MainActivity.this);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(11);
            tv.setMaxLines(2);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(7), 0, dp(7), dp(7));
            card.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            return new VH(card, iv, tv, tvBadge);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = data.get(pos);
            h.tv.setText(it.type == 0 ? it.name : cleanDisplayTitle(it.name));
            if (it.type == 0) {
                h.iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                h.iv.setPadding(dp(10), dp(14), dp(10), dp(34));
                h.tvBadge.setText("AO VIVO");
                h.tvBadge.setVisibility(View.VISIBLE);
                if (it.logo != null && it.logo.startsWith("http")) ImageLoader.get(MainActivity.this).load(it.logo, h.iv);
                else h.iv.setImageBitmap(null);
            } else {
                h.iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                h.iv.setPadding(0, 0, 0, 0);
                h.tvBadge.setVisibility(View.GONE);
                TmdbClient.loadCardPoster(MainActivity.this, it.type, it.name, it.grp, it.logo, h.iv, null);
            }
            h.itemView.setOnClickListener(v -> openItem(it));
        }
        @Override
        public int getItemCount() { return data.size(); }
    }

    // Lista estilo Netflix "Séries e filmes recomendados" na aba Buscar (thumb 16:9 + título + botão Play circular)
    private class SearchRecAdapter extends RecyclerView.Adapter<SearchRecAdapter.VH> {
        private final List<CatalogDb.Item> data;
        SearchRecAdapter(List<CatalogDb.Item> data) { this.data = data; }
        class VH extends RecyclerView.ViewHolder {
            ImageView ivThumb; TextView tvTitle;
            VH(View v, ImageView ivThumb, TextView tvTitle) { super(v); this.ivThumb = ivThumb; this.tvTitle = tvTitle; }
        }
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(2), dp(6), dp(2), dp(6));
            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout thumbBox = new FrameLayout(MainActivity.this);
            thumbBox.setBackgroundResource(R.drawable.bg_netflix_thumb);
            thumbBox.setClipToOutline(true);
            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbBox.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(128), dp(72));
            tlp.rightMargin = dp(14);
            row.addView(thumbBox, tlp);

            TextView tv = new TextView(MainActivity.this);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(15);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tv.setMaxLines(2);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nlp.rightMargin = dp(10);
            row.addView(tv, nlp);

            FrameLayout playCircle = new FrameLayout(MainActivity.this);
            playCircle.setBackgroundResource(R.drawable.bg_netflix_play_circle);
            ImageView icPlay = new ImageView(MainActivity.this);
            icPlay.setImageResource(R.drawable.ic_play_dark);
            icPlay.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER);
            ilp.leftMargin = dp(2);
            playCircle.addView(icPlay, ilp);
            row.addView(playCircle, new LinearLayout.LayoutParams(dp(34), dp(34)));

            return new VH(row, iv, tv);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = data.get(pos);
            h.tvTitle.setText(cleanDisplayTitle(it.name));
            TmdbClient.loadCardBackdrop(MainActivity.this, it.type, it.name, it.grp, it.logo, h.ivThumb);
            h.itemView.setOnClickListener(v -> openItem(it));
        }
        @Override
        public int getItemCount() { return data.size(); }
    }

    private void enableEdgeToEdge() {
        try {
            Window w = getWindow();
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
                w.getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            }
        } catch (Exception ignored) {}
    }

    private int getStatusBarHeightFallback() {
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return resId > 0 ? getResources().getDimensionPixelSize(resId) : dp(28);
    }

    private int getNavBarHeightFallback() {
        int resId = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return resId > 0 ? getResources().getDimensionPixelSize(resId) : dp(16);
    }

    private void applySystemInsets(int top, int bottom) {
        if (homeTopBar != null) homeTopBar.setPadding(dp(16), top + dp(10), dp(16), dp(10));
        if (homeTopSpacer != null && homeTopSpacer.getLayoutParams() != null) {
            homeTopSpacer.getLayoutParams().height = top + dp(62);
            homeTopSpacer.requestLayout();
        }
        if (liveTopHdr != null) liveTopHdr.setPadding(dp(18), top + dp(14), dp(18), dp(12));
        if (liveChTopHdr != null) liveChTopHdr.setPadding(dp(16), top + dp(12), dp(16), dp(10));
        if (moviesExplore != null) moviesExplore.applyInsets(top, bottom);
        if (seriesExplore != null) seriesExplore.applyInsets(top, bottom);
        if (downloadsTopHdr != null) downloadsTopHdr.setPadding(dp(20), top + dp(14), dp(18), dp(12));
        if (dlOnboardingTopHdr != null) dlOnboardingTopHdr.setPadding(dp(20), top + dp(14), dp(18), dp(12));
        if (maxSearchCtrl != null) maxSearchCtrl.applyInsets(top, bottom);

        if (floatingDock != null && floatingDock.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams dlp = (FrameLayout.LayoutParams) floatingDock.getLayoutParams();
            dlp.bottomMargin = dp(14) + bottom;
            floatingDock.setLayoutParams(dlp);
        }
        int clearance = dp(100) + bottom;
        if (homeRailsBox != null) homeRailsBox.setPadding(0, dp(4), 0, clearance);
        if (rvLiveCats != null) rvLiveCats.setPadding(dp(12), dp(2), dp(12), clearance);
        if (rvLiveChannels != null) rvLiveChannels.setPadding(dp(16), dp(4), dp(16), clearance);
        if (dlHubScroll != null) dlHubScroll.setPadding(0, dp(4), 0, clearance);
        if (rvDownloads != null) rvDownloads.setPadding(dp(16), dp(2), dp(16), dp(14));

    }

    private void updateDockVisuals() {
        boolean kids = ProfileManager.isKidsMode(this);
        int activeSlot = -1;
        if (activeTab == 5) activeSlot = 3;
        else if (activeTab == 0) activeSlot = 0;
        else if (activeTab == 2) activeSlot = 1;
        else if (activeTab == 3) activeSlot = 2;

        int activeColor = kids ? Color.parseColor("#38BDF8") : Color.WHITE;
        int idleColor = Color.parseColor("#8F98A8");
        for (int i = 0; i < 4; i++) {
            if (dockSlots[i] == null || dockIcons[i] == null || dockLabels[i] == null) continue;
            boolean on = (i == activeSlot);
            dockSlots[i].setBackgroundResource(on ? R.drawable.bg_netflix_dock_active : 0);
            int c = on ? activeColor : idleColor;
            dockIcons[i].setColorFilter(c, PorterDuff.Mode.SRC_IN);
            dockLabels[i].setTextColor(c);
            dockLabels[i].setTypeface(Typeface.create("sans-serif-medium", on ? Typeface.BOLD : Typeface.NORMAL));
        }
    }

    private static GradientDrawable ditheredGrad(GradientDrawable.Orientation o, int[] colors) {
        GradientDrawable gd = new GradientDrawable(o, colors);
        gd.setDither(true);
        return gd;
    }

    /**
     * Aura luminosa localizada estilo Netflix:
     * - Concentra o brilho estrategicamente atrás do topo/centro do Hero Card (não espalha pela tela inteira)
     * - Gradiente radial multi-stop com curva cúbica + DITHER_FLAG + RGBA_8888 (zero pixelização / zero banding)
     * - Transição suave de cor em 420ms ao trocar o destaque do carrossel
     */
    private static final class AmbientHeroGlowView extends View {
        private final Paint topWashPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint coreAuraPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint edgeVignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private int currentColor = Color.parseColor("#1B2D45");
        private ValueAnimator colorAnim;

        AmbientHeroGlowView(Context ctx) {
            super(ctx);
            setLayerType(LAYER_TYPE_HARDWARE, null);
        }

        void setGlowColor(int targetColor, boolean animate) {
            if (targetColor == currentColor) return;
            if (colorAnim != null) colorAnim.cancel();
            if (!animate || getWidth() <= 0 || getHeight() <= 0) {
                currentColor = targetColor;
                rebuildShaders(getWidth(), getHeight());
                invalidate();
                return;
            }
            final int startColor = currentColor;
            colorAnim = ValueAnimator.ofObject(new ArgbEvaluator(), startColor, targetColor);
            colorAnim.setDuration(420L);
            colorAnim.addUpdateListener(a -> {
                currentColor = (int) a.getAnimatedValue();
                rebuildShaders(getWidth(), getHeight());
                invalidate();
            });
            colorAnim.start();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            rebuildShaders(w, h);
        }

        private void rebuildShaders(int w, int h) {
            if (w <= 0 || h <= 0) return;
            int r = Color.red(currentColor);
            int g = Color.green(currentColor);
            int b = Color.blue(currentColor);

            // 1. Lavagem atmosférica suave no topo atrás da barra Início (curva não-linear sem degraus)
            topWashPaint.setShader(new android.graphics.LinearGradient(
                    0f, 0f, 0f, h * 0.78f,
                    new int[]{
                            Color.argb(215, r, g, b),
                            Color.argb(175, r, g, b),
                            Color.argb(115, r, g, b),
                            Color.argb(52, r, g, b),
                            Color.argb(14, r, g, b),
                            0x0007090E
                    },
                    new float[]{0f, 0.22f, 0.46f, 0.70f, 0.88f, 1f},
                    Shader.TileMode.CLAMP
            ));

            // 2. Aura radial localizada e rica exatamente atrás da metade superior/central do Hero Card
            float cx = w * 0.50f;
            float cy = h * 0.30f;
            float rad = Math.max(w * 0.86f, h * 0.56f);
            coreAuraPaint.setShader(new RadialGradient(
                    cx, cy, rad,
                    new int[]{
                            Color.argb(190, Math.min(255, (int)(r * 1.18f)), Math.min(255, (int)(g * 1.18f)), Math.min(255, (int)(b * 1.18f))),
                            Color.argb(145, r, g, b),
                            Color.argb(88, r, g, b),
                            Color.argb(36, r, g, b),
                            Color.argb(10, r, g, b),
                            0x0007090E
                    },
                    new float[]{0f, 0.24f, 0.48f, 0.70f, 0.88f, 1f},
                    Shader.TileMode.CLAMP
            ));

            // 3. Fusão perfeita para preto OLED puro na base antes das fileiras
            edgeVignettePaint.setShader(new android.graphics.LinearGradient(
                    0f, h * 0.48f, 0f, h,
                    new int[]{0x0007090E, 0x6607090E, 0xCC07090E, 0xFF07090E},
                    new float[]{0f, 0.42f, 0.78f, 1f},
                    Shader.TileMode.CLAMP
            ));
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            canvas.drawColor(0xFF07090E);
            canvas.drawRect(0f, 0f, w, h, topWashPaint);
            canvas.drawRect(0f, 0f, w, h, coreAuraPaint);
            canvas.drawRect(0f, 0f, w, h, edgeVignettePaint);
        }
    }

    private void applyAmbientColor(int topColor) {
        if (homeAmbientBg == null) return;
        homeAmbientBg.setGlowColor(topColor, true);
    }

    private int extractAmbientColor(Bitmap bmp) {
        try {
            if (bmp == null || bmp.isRecycled()) return Color.parseColor("#1B2D45");
            int w = bmp.getWidth(), h = bmp.getHeight();
            if (w <= 0 || h <= 0) return Color.parseColor("#1B2D45");
            // Amostragem ponderada por saturação na metade superior/central do pôster (cor vibrante e limpa!)
            double rSum = 0, gSum = 0, bSum = 0, wSum = 0;
            float[] hsv = new float[3];
            int stepX = Math.max(1, w / 12);
            int stepY = Math.max(1, h / 12);
            int maxY = (int) (h * 0.72f);
            for (int y = stepY / 2; y < maxY; y += stepY) {
                for (int x = stepX / 2; x < w; x += stepX) {
                    int px = bmp.getPixel(x, y);
                    int r = Color.red(px), g = Color.green(px), b = Color.blue(px);
                    Color.RGBToHSV(r, g, b, hsv);
                    // Ignora pixels quase pretos ou estourados brancos; valoriza tons ricos do pôster
                    if (hsv[2] < 0.12f || (hsv[2] > 0.94f && hsv[1] < 0.12f)) continue;
                    double weight = 0.35 + (hsv[1] * 2.4);
                    rSum += r * weight;
                    gSum += g * weight;
                    bSum += b * weight;
                    wSum += weight;
                }
            }
            if (wSum <= 0.01) return Color.parseColor("#1B2D45");
            int avgR = (int) Math.min(255, Math.max(0, rSum / wSum));
            int avgG = (int) Math.min(255, Math.max(0, gSum / wSum));
            int avgB = (int) Math.min(255, Math.max(0, bSum / wSum));
            // Calibração cinematográfica HSV: saturação viva e luminância equilibrada para OLED
            Color.RGBToHSV(avgR, avgG, avgB, hsv);
            hsv[1] = Math.min(0.72f, Math.max(0.28f, hsv[1] * 1.18f));
            hsv[2] = Math.min(0.42f, Math.max(0.24f, hsv[2] * 0.62f));
            return Color.HSVToColor(hsv);
        } catch (Exception ignored) {
            return Color.parseColor("#1B2D45");
        }
    }

    private static final Pattern CLEAN_TITLE_PREFIX_RE = Pattern.compile(
            "^(?:\\[(?:BR|PT|PT[\\s-]?BR|BRA|NAC|4K|HD|FHD|DUB|LEG)\\]\\s*|(?i:(?:BR|PT|PT[\\s-]?BR|BRA|NAC|4K|HD|FHD))\\s*[-:|]\\s*)+");
    private static final Pattern CLEAN_TITLE_SUFFIX_RE = Pattern.compile(
            "\\s*(?:\\[[^\\]]*\\]|\\(\\s*(?:CINEMA|CAM|HD|FHD|4K|UHD|DUB|LEG|DUBLADO|LEGENDADO|NACIONAL|DUAL|MULTI[^)]*)\\s*\\)|\\b(?:MULTI[-\\s]?AUDIO|DUBLADO|LEGENDADO|4K|UHD|FHD)\\b)\\s*",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CLEAN_TITLE_SPACES_RE = Pattern.compile("\\s{2,}");
    private static final Pattern CLEAN_TITLE_TRAIL_RE = Pattern.compile("[\\-:|]+$");

    private static String cleanDisplayTitle(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        String c = CLEAN_TITLE_PREFIX_RE.matcher(s).replaceFirst("").trim();
        c = CLEAN_TITLE_SUFFIX_RE.matcher(c).replaceAll(" ");
        c = CLEAN_TITLE_SPACES_RE.matcher(c).replaceAll(" ").trim();
        c = CLEAN_TITLE_TRAIL_RE.matcher(c).replaceAll("").trim();
        return c.isEmpty() ? s : c;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void checkExpiryWarning() {
        try {
            SharedPreferences sp = ApiClient.prefs(this);
            String raw = sp.getString("expires_at", "").trim();
            boolean shouldShow = false;
            int days = 0;
            if (!raw.isEmpty() && !"null".equalsIgnoreCase(raw)) {
                long expMs = parseIsoUtc(raw);
                if (expMs > 0) {
                    long diffMs = expMs - System.currentTimeMillis();
                    if (diffMs > 0 && diffMs <= 3L * 24L * 3600L * 1000L) {
                        shouldShow = true;
                        days = (int) Math.max(1, Math.ceil(diffMs / (24.0 * 3600.0 * 1000.0)));
                    }
                }
            }
            if (!shouldShow) {
                if (showingExpiryNotice && !showingSyncNotice && tvHomeNotice != null) {
                    tvHomeNotice.setVisibility(View.GONE);
                    tvHomeNotice.setOnClickListener(null);
                }
                showingExpiryNotice = false;
                return;
            }
            if (tvHomeNotice == null) return;
            final String uname = sp.getString("username", "");
            final String msg = (days == 1)
                    ? "Seu acesso vence amanhã — toque aqui para renovar no WhatsApp"
                    : ("Seu acesso vence em " + days + " dias — toque aqui para renovar no WhatsApp");
            showingExpiryNotice = true;
            tvHomeNotice.setText(msg);
            tvHomeNotice.setVisibility(View.VISIBLE);
            tvHomeNotice.setOnClickListener(v -> {
                String txt = "Olá! Quero renovar meu acesso no Surubim" + (uname.isEmpty() ? "." : (" (usuário: " + uname + ")."));
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?text=" + Uri.encode(txt))));
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }

    private static long parseIsoUtc(String iso) {
        try {
            String clean = iso.replace("Z", "").replaceAll("\\.\\d+", "");
            if (clean.length() >= 19) clean = clean.substring(0, 19);
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            sdf.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            java.util.Date d = sdf.parse(clean);
            return d != null ? d.getTime() : 0L;
        } catch (Exception e) { return 0L; }
    }

    private boolean profilePickedThisSession = false;

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("profile_picked", profilePickedThisSession);
    }

    private void maybeShowProfilePicker() {
        if (profilePickedThisSession || isFinishing() || isDestroyed()) return;
        if (ProfileManager.getDisplayProfiles(this).isEmpty()) return;
        profilePickedThisSession = true;
        ProfilePickerHelper.showPickerDialog(this, this::loadHomeContent);
    }



    private void maybeShowExpiryReminder() {
        if (expiryRemindedThisSession || isFinishing() || isDestroyed()) return;
        String raw = ApiClient.prefs(this).getString("expires_at", "");
        if (raw == null || raw.trim().isEmpty()) return;
        long expMs = parseIsoExpiryMs(raw.trim());
        if (expMs <= 0L) return;
        long diffMs = expMs - System.currentTimeMillis();
        if (diffMs < 0L || diffMs > 3L * 86400000L) return;
        expiryRemindedThisSession = true;
        int daysLeft = (int) Math.ceil(diffMs / 86400000.0);
        String msg = (daysLeft <= 0) ? "Seu acesso vence hoje. Lembre-se de renovar."
                : (daysLeft == 1 ? "Seu acesso vence amanhã. Lembre-se de renovar."
                : ("Seu acesso vence em " + daysLeft + " dias. Lembre-se de renovar."));
        ViewGroup content = findViewById(android.R.id.content);
        if (content == null) return;
        TextView pill = new TextView(this);
        pill.setText(msg);
        pill.setTextColor(Color.parseColor("#F5D487"));
        pill.setTextSize(13);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        int pH = Math.round(18 * getResources().getDisplayMetrics().density);
        int pV = Math.round(10 * getResources().getDisplayMetrics().density);
        pill.setPadding(pH, pV, pH, pV);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Color.parseColor("#E614120C"));
        bg.setCornerRadius(Math.round(22 * getResources().getDisplayMetrics().density));
        bg.setStroke(Math.round(1 * getResources().getDisplayMetrics().density), Color.parseColor("#88D9A441"));
        pill.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(86) + cachedBottomInset;
        pill.setAlpha(0f);
        content.addView(pill, lp);
        pill.animate().alpha(1f).setDuration(260).start();
        handler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) {
                pill.animate().alpha(0f).setDuration(320).withEndAction(() -> {
                    try { content.removeView(pill); } catch (Exception ignored) {}
                }).start();
            }
        }, 5500L);
    }

    private static long parseIsoExpiryMs(String iso) {
        String[] fmts = { "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd" };
        for (String f : fmts) {
            try {
                java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat(f, java.util.Locale.US);
                if (f.endsWith("'Z'")) sdf.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                java.util.Date d = sdf.parse(iso);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {}
        }
        return -1L;
    }


    private List<CatalogDb.Item> filterAdultItems(List<CatalogDb.Item> src) {
        if (src == null || src.isEmpty()) return src;
        if (ProfileManager.isKidsMode(this)) return KidsContentFilter.filterList(this, src);
        if (!AdultContentFilter.isEnabled(this)) return src;
        List<CatalogDb.Item> out = new ArrayList<>(src.size());
        for (CatalogDb.Item it : src) {
            if (!AdultContentFilter.isAdultItem(it)) out.add(it);
        }
        return out;
    }
}
