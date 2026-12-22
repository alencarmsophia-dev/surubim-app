package app.surubim.player;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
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

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Tela de Detalhes de Série — Padrão Cinema OLED (#000000):
 * - Arquitetura de RecyclerView único (60 fps real mesmo em séries com 100+ episódios)
 * - Hero full-bleed com gradiente OLED, logo transparente ARGB_8888 (zero caixa preta)
 * - Metadados 100% reais (TMDB + Catálogo local + Downloads), sem selos fictícios
 * - Barra superior flutuante (< e Compartilhar) com WindowInsetsCompat e zero alocações no scroll
 * - Abas com rolagem horizontal (Episódios | Você também pode gostar | Detalhes)
 * - Cards de episódio 16:9 + Bottom Sheet OLED de detalhes do episódio (3 pontinhos)
 * - Sincronização em tempo real com DownloadManagerHelper (fila FIFO 1 por vez)
 */
public class SeriesActivity extends AppCompatActivity implements DownloadManagerHelper.Listener {

    private static final int COLOR_BG_OLED = Color.BLACK;
    private static final int COLOR_SHEET_BG = 0xFF191919;
    private static final int COLOR_PRIMARY_BTN = 0xFFDDDDDD;
    private static final int COLOR_SECONDARY_BTN = 0xFF2E2E2E;
    private static final int COLOR_HAIRLINE = 0xFF333333;
    private static final int COLOR_TEXT_MAIN = Color.WHITE;
    private static final int COLOR_TEXT_BODY = 0xFFEFEFEF;
    private static final int COLOR_TEXT_SUB = 0xFFC8C8C8;
    private static final int COLOR_TEXT_MUTED = 0xFFA0A0A0;
    private static final int COLOR_KIDS_ACCENT = 0xFF38BDF8;

    private static final String PAYLOAD_DOWNLOAD = "dl_tick";
    private static final String PAYLOAD_HERO_STATE = "hero_state";

    private static final int TAB_EPISODES = 0;
    private static final int TAB_SIMILAR = 1;
    private static final int TAB_DETAILS = 2;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private String seriesName = "";
    private String seriesLogo = "";
    private String seriesGroup = "";
    private boolean kidsMode = false;
    private int accentColor = Color.WHITE;

    // Insets
    private int statusBarInset = 0;
    private int navBarInset = 0;

    // UI root
    private RecyclerView rvMain;
    private LinearLayoutManager layoutManager;
    private DetailAdapter adapter;
    private FrameLayout topBar;
    private View topBarBg;

    // Scroll state (zero allocations in onScrolled)
    private int heroHeightPx = 0;
    private int scrollFadeRangePx = 1;
    private int totalScrollY = 0;
    private WeakReference<ImageView> heroImgRef = null;

    // Data state
    private final Map<Integer, List<CatalogDb.Item>> seasonMap = new TreeMap<>();
    private final List<Integer> seasonNumbers = new ArrayList<>();
    private int selectedSeason = 1;
    private boolean initialSeasonResolved = false;

    private CatalogDb.Item targetEpisode = null; // next/resume episode for primary CTA
    private final Map<String, Long> progressMap = new HashMap<>();
    private String lastWatchedUrl = null;
    private final Map<String, CatalogDb.DownloadRecord> dlMap = new HashMap<>();
    private boolean isFavorite = false;
    private boolean isLiked = false;
    private boolean synopsisExpanded = false;
    private int activeTab = TAB_EPISODES;

    // TMDB real metadata
    private CatalogDb.TmdbEntry tmdbEntry = null;
    private TmdbClient.HeroArt heroArt = null;
    private TmdbClient.RichDetails richDetails = null;
    private final Map<Integer, Map<Integer, TmdbClient.EpisodeMeta>> seasonMetaMap = new HashMap<>();

    // Similar items
    private final List<CatalogDb.Item> similarItems = new ArrayList<>();
    private boolean similarLoaded = false;

    // Row model for single RecyclerView
    private static final class RowItem {
        static final int TYPE_HERO = 0;
        static final int TYPE_TABS = 1;
        static final int TYPE_SEASON_HEADER = 2;
        static final int TYPE_EPISODE = 3;
        static final int TYPE_SIMILAR_ROW = 4;
        static final int TYPE_DETAILS = 5;
        static final int TYPE_EMPTY = 6;

        final int type;
        CatalogDb.Item episode;
        List<CatalogDb.Item> similarTriple;
        String emptyText;

        RowItem(int type) { this.type = type; }
    }

    private final List<RowItem> rows = new ArrayList<>();
    private final Map<String, Integer> episodeUrlToPos = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        seriesName = getIntent().getStringExtra("series_name");
        seriesLogo = getIntent().getStringExtra("logo");
        if (seriesName == null) seriesName = "";
        if (seriesLogo == null) seriesLogo = "";
        if (seriesName.trim().isEmpty()) {
            finish();
            return;
        }

        kidsMode = ProfileManager.isKidsMode(this);
        accentColor = kidsMode ? COLOR_KIDS_ACCENT : Color.WHITE;

        // Edge-to-edge pure OLED #000000
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getWindow().setNavigationBarContrastEnforced(false);
        }
        WindowInsetsControllerCompat wic = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        wic.setAppearanceLightStatusBars(false);
        wic.setAppearanceLightNavigationBars(false);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        heroHeightPx = Math.min(dp(520), Math.max(dp(390), (int) (dm.heightPixels * 0.54f)));
        scrollFadeRangePx = Math.max(1, heroHeightPx - dp(110));

        isLiked = loadLocalLiked();

        // Pre-populate synchronous RAM caches (0ms open!)
        tmdbEntry = TmdbClient.getCachedEntry(this, 2, seriesName, seriesGroup);
        heroArt = TmdbClient.getCachedHeroArt(2, seriesName);
        richDetails = TmdbClient.getCachedRichDetails(2, seriesName);

        buildRootUi();
        rebuildRows();
        loadEpisodesAndStatesAsync(true);
        fetchTmdbDataAsync();
    }

    private void buildRootUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(COLOR_BG_OLED);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Single RecyclerView for entire screen (hero + tabs + episodes/similar/details)
        rvMain = new RecyclerView(this);
        rvMain.setBackgroundColor(COLOR_BG_OLED);
        rvMain.setClipToPadding(false);
        rvMain.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rvMain.setItemAnimator(null); // crisp 60fps updates without alpha-flicker
        layoutManager = new LinearLayoutManager(this, RecyclerView.VERTICAL, false);
        rvMain.setLayoutManager(layoutManager);
        adapter = new DetailAdapter();
        rvMain.setAdapter(adapter);

        // Zero-allocation scroll listener for subtle parallax + sticky top bar scrim
        rvMain.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                int sy = recyclerView.computeVerticalScrollOffset();
                if (sy < 0) sy = 0;
                totalScrollY = sy;
                float ratio = sy / (float) scrollFadeRangePx;
                if (ratio < 0f) ratio = 0f;
                else if (ratio > 1f) ratio = 1f;
                if (topBarBg != null) {
                    topBarBg.setAlpha(ratio * 0.94f);
                }
                ImageView hImg = heroImgRef != null ? heroImgRef.get() : null;
                if (hImg != null) {
                    hImg.setTranslationY(sy < heroHeightPx ? (sy * 0.35f) : (heroHeightPx * 0.35f));
                }
            }
        });

        root.addView(rvMain, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Floating top bar (< back left, share right)
        topBar = new FrameLayout(this);
        topBarBg = new View(this);
        topBarBg.setBackgroundColor(COLOR_BG_OLED);
        topBarBg.setAlpha(0f);
        topBar.addView(topBarBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout barInner = new LinearLayout(this);
        barInner.setOrientation(LinearLayout.HORIZONTAL);
        barInner.setGravity(Gravity.CENTER_VERTICAL);
        barInner.setPadding(dp(10), 0, dp(10), 0);

        ImageView btnBack = makeTopBarIcon(R.drawable.ic_chevron_left_clean, "Voltar");
        btnBack.setOnClickListener(v -> finish());
        barInner.addView(btnBack);

        View spacer = new View(this);
        barInner.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        ImageView btnTopCast = makeTopBarIcon(R.drawable.ic_cast, "Transmitir para TV");
        LinearLayout.LayoutParams castLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        castLp.rightMargin = dp(2);
        btnTopCast.setLayoutParams(castLp);
        btnTopCast.setOnClickListener(v -> castCurrentEpisode());
        barInner.addView(btnTopCast);

        ImageView btnShare = makeTopBarIcon(R.drawable.ic_share_clean, "Compartilhar");
        btnShare.setOnClickListener(v -> shareSeries());
        barInner.addView(btnShare);

        FrameLayout.LayoutParams innerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        innerLp.gravity = Gravity.BOTTOM;
        topBar.addView(barInner, innerLp);

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        topLp.gravity = Gravity.TOP;
        root.addView(topBar, topLp);

        // Apply WindowInsetsCompat (status bar, cutout, gesture nav bar)
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets sys = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            statusBarInset = sys.top;
            navBarInset = sys.bottom;
            ViewGroup.LayoutParams lp = topBar.getLayoutParams();
            lp.height = dp(56) + statusBarInset;
            topBar.setLayoutParams(lp);
            rvMain.setPadding(0, 0, 0, dp(28) + navBarInset);
            return insets;
        });

        setContentView(root);
    }

    private ImageView makeTopBarIcon(int resId, String desc) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(resId);
        iv.setColorFilter(Color.WHITE);
        iv.setContentDescription(desc);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setPadding(dp(10), dp(10), dp(10), dp(10));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        iv.setBackgroundResource(tv.resourceId);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return iv;
    }

    @Override
    protected void onStart() {
        super.onStart();
        DownloadManagerHelper.get(this).addListener(this);
    }

    @Override
    protected void onStop() {
        DownloadManagerHelper.get(this).removeListener(this);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Refresh watch progress, downloads, and favorites WITHOUT resetting selectedSeason
        if (initialSeasonResolved) {
            refreshLightStatesAsync();
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            ImageLoader.get(this).trimMemory();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.get(this).trimMemory();
    }

    // =========================================================================
    // DATA LOADING & STATE SYNC
    // =========================================================================
    private void loadEpisodesAndStatesAsync(final boolean resolveInitialSeason) {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(getApplicationContext());
            List<CatalogDb.Item> eps = db.getEpisodes(seriesName);

            // Kids guard against deep-linked restricted series
            if (kidsMode && eps != null && !eps.isEmpty()) {
                CatalogDb.Item first = eps.get(0);
                if (!KidsContentFilter.isAllowed(first)) {
                    mainHandler.post(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            Toast.makeText(this, "Conteúdo indisponível no Perfil Kids", Toast.LENGTH_SHORT).show();
                            finish();
                        }
                    });
                    return;
                }
            }

            Map<Integer, List<CatalogDb.Item>> bySeason = new TreeMap<>();
            String grp = "";
            String fallbackLogo = seriesLogo;
            if (eps != null) {
                for (CatalogDb.Item ep : eps) {
                    if (ep == null) continue;
                    if (grp.isEmpty() && ep.grp != null) grp = ep.grp;
                    if (fallbackLogo.isEmpty() && ep.logo != null) fallbackLogo = ep.logo;
                    int s = ep.season > 0 ? ep.season : 1;
                    List<CatalogDb.Item> list = bySeason.get(s);
                    if (list == null) {
                        list = new ArrayList<>();
                        bySeason.put(s, list);
                    }
                    list.add(ep);
                }
            }
            for (List<CatalogDb.Item> list : bySeason.values()) {
                Collections.sort(list, (a, b) -> Integer.compare(a.episode, b.episode));
            }

            Map<String, Long> pMap = db.getProgressMapForSeries(seriesName);
            String lastUrl = db.getLastWatchedEpisodeUrl(seriesName);
            List<CatalogDb.DownloadRecord> allDls = db.getAllDownloads();
            Map<String, CatalogDb.DownloadRecord> dMap = new HashMap<>();
            if (allDls != null) {
                for (CatalogDb.DownloadRecord r : allDls) {
                    if (r != null && r.url != null) dMap.put(r.url, r);
                }
            }

            CatalogDb.Item favProbe = new CatalogDb.Item();
            favProbe.type = 2;
            favProbe.name = seriesName;
            favProbe.seriesName = seriesName;
            favProbe.grp = grp;
            favProbe.logo = fallbackLogo;
            boolean fav = db.isFavorite(favProbe);

            final String finalGrp = grp;
            final String finalLogo = fallbackLogo;

            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                seriesGroup = finalGrp;
                if (seriesLogo.isEmpty()) seriesLogo = finalLogo;
                seasonMap.clear();
                seasonMap.putAll(bySeason);
                seasonNumbers.clear();
                seasonNumbers.addAll(bySeason.keySet());
                progressMap.clear();
                if (pMap != null) progressMap.putAll(pMap);
                lastWatchedUrl = lastUrl;
                dlMap.clear();
                dlMap.putAll(dMap);
                isFavorite = fav;

                resolveTargetEpisode(resolveInitialSeason);
                initialSeasonResolved = true;
                rebuildRows();
                fetchSeasonEpisodesMetaAsync(selectedSeason);
                loadSimilarAsync();
            });
        });
    }

    private void refreshLightStatesAsync() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(getApplicationContext());
            Map<String, Long> pMap = db.getProgressMapForSeries(seriesName);
            String lastUrl = db.getLastWatchedEpisodeUrl(seriesName);
            List<CatalogDb.DownloadRecord> allDls = db.getAllDownloads();
            Map<String, CatalogDb.DownloadRecord> dMap = new HashMap<>();
            if (allDls != null) {
                for (CatalogDb.DownloadRecord r : allDls) {
                    if (r != null && r.url != null) dMap.put(r.url, r);
                }
            }
            CatalogDb.Item favProbe = new CatalogDb.Item();
            favProbe.type = 2;
            favProbe.name = seriesName;
            favProbe.seriesName = seriesName;
            boolean fav = db.isFavorite(favProbe);

            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                progressMap.clear();
                if (pMap != null) progressMap.putAll(pMap);
                lastWatchedUrl = lastUrl;
                dlMap.clear();
                dlMap.putAll(dMap);
                isFavorite = fav;
                // Do NOT change selectedSeason on resume!
                resolveTargetEpisode(false);
                if (adapter != null) {
                    adapter.notifyItemChanged(0, PAYLOAD_HERO_STATE);
                    for (Integer pos : episodeUrlToPos.values()) {
                        if (pos != null && pos >= 0 && pos < rows.size()) {
                            adapter.notifyItemChanged(pos, PAYLOAD_DOWNLOAD);
                        }
                    }
                }
            });
        });
    }

    private void resolveTargetEpisode(boolean updateSelectedSeason) {
        CatalogDb.Item found = null;
        if (lastWatchedUrl != null && !lastWatchedUrl.isEmpty()) {
            for (List<CatalogDb.Item> list : seasonMap.values()) {
                for (CatalogDb.Item ep : list) {
                    if (lastWatchedUrl.equals(ep.url)) {
                        found = ep;
                        break;
                    }
                }
                if (found != null) break;
            }
        }
        if (found == null && !seasonNumbers.isEmpty()) {
            List<CatalogDb.Item> firstList = seasonMap.get(seasonNumbers.get(0));
            if (firstList != null && !firstList.isEmpty()) found = firstList.get(0);
        }
        targetEpisode = found;
        if (updateSelectedSeason) {
            if (found != null && found.season > 0 && seasonMap.containsKey(found.season)) {
                selectedSeason = found.season;
            } else if (!seasonNumbers.isEmpty()) {
                selectedSeason = seasonNumbers.get(0);
            }
        }
    }

    private void fetchTmdbDataAsync() {
        TmdbClient.fetchDetails(this, 2, seriesName, seriesGroup, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry != null) {
                tmdbEntry = entry;
                if (adapter != null) adapter.notifyItemChanged(0);
            }
        });

        TmdbClient.fetchHeroArt(this, 2, seriesName, seriesGroup, art -> {
            if (isFinishing() || isDestroyed()) return;
            if (art != null) {
                heroArt = art;
                if (adapter != null) adapter.notifyItemChanged(0);
            }
        });

        TmdbClient.fetchRichDetails(this, 2, seriesName, details -> {
            if (isFinishing() || isDestroyed()) return;
            if (details != null) {
                richDetails = details;
                if (adapter != null) {
                    adapter.notifyItemChanged(0);
                    if (activeTab == TAB_DETAILS) rebuildRows();
                }
                fetchSeasonEpisodesMetaAsync(selectedSeason);
            }
        });
    }

    private void fetchSeasonEpisodesMetaAsync(final int seasonNum) {
        if (seasonNum <= 0 || seasonMetaMap.containsKey(seasonNum)) return;
        int tmdbId = (richDetails != null) ? richDetails.tmdbId : 0;
        TmdbClient.fetchSeasonEpisodes(this, tmdbId, seriesName, seasonNum, map -> {
            if (isFinishing() || isDestroyed()) return;
            if (map != null && !map.isEmpty()) {
                seasonMetaMap.put(seasonNum, map);
                if (activeTab == TAB_EPISODES && selectedSeason == seasonNum) {
                    rebuildRows();
                }
            }
        });
    }

    private void loadSimilarAsync() {
        if (similarLoaded) return;
        similarLoaded = true;
        AppExecutors.io(() -> {
            final int targetMin = 12;
            final int targetMax = 16;
            final boolean hideAdultPref = AdultContentFilter.isEnabled(getApplicationContext());
            final boolean currentIsAdult = !hideAdultPref && (AdultContentFilter.isAdultGroup(seriesGroup)
                    || AdultContentFilter.isAdultTitle(seriesName, seriesName));

            CatalogDb db = CatalogDb.get(getApplicationContext());
            String currentNorm = SmartSearchHelper.normalize(CatalogDb.stripYear2000(seriesName));

            List<CatalogDb.Item> out = new ArrayList<>(targetMax);
            java.util.Set<String> seenNames = new java.util.HashSet<>(32);
            if (!currentNorm.isEmpty()) seenNames.add(currentNorm);

            // Tier 1: Mesma franquia (ex: todas as series Dexter)
            List<String> franchiseQueries = buildFranchiseQueries(seriesName);
            if (!franchiseQueries.isEmpty()) {
                List<CatalogDb.Item> franHits = SmartSearchHelper.searchByType(db, 2, franchiseQueries, 24);
                appendFilteredSimilar(franHits, out, seenNames, currentIsAdult, targetMax);
            }

            // Tier 2: Relacionadas do mesmo grupo
            if (out.size() < targetMax && seriesGroup != null && !seriesGroup.trim().isEmpty()) {
                List<CatalogDb.Item> rel = db.getRelatedItems(2, seriesGroup, seriesName, 32);
                appendFilteredSimilar(rel, out, seenNames, currentIsAdult, targetMax);
            }

            // Tier 3: Backfill da mesma categoria
            if (out.size() < targetMin && seriesGroup != null && !seriesGroup.trim().isEmpty()) {
                List<CatalogDb.Item> sameGrp = db.queryPage(2, seriesGroup, 48, 0);
                appendFilteredSimilar(sameGrp, out, seenNames, currentIsAdult, targetMax);
            }

            // Tier 4: Backfill geral de series (estritamente filtrado)
            if (out.size() < targetMin) {
                List<CatalogDb.Item> general = db.queryPage(2, null, 72, 0);
                appendFilteredSimilar(general, out, seenNames, currentIsAdult, targetMax);
            }

            final List<CatalogDb.Item> finalList = new ArrayList<>(out);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                similarItems.clear();
                similarItems.addAll(finalList);
                if (activeTab == TAB_SIMILAR) rebuildRows();
            });
        });
    }

    private void appendFilteredSimilar(List<CatalogDb.Item> candidates, List<CatalogDb.Item> out,
                                       java.util.Set<String> seenNames, boolean currentIsAdult, int maxItems) {
        if (candidates == null || candidates.isEmpty() || out.size() >= maxItems) return;
        for (CatalogDb.Item it : candidates) {
            if (out.size() >= maxItems) break;
            if (it == null || it.type != 2) continue;
            if (kidsMode) {
                if (!KidsContentFilter.isAllowed(it)) continue;
            } else if (!currentIsAdult && AdultContentFilter.isAdultItem(it)) {
                continue;
            }
            String display = (it.seriesName != null && !it.seriesName.trim().isEmpty()) ? it.seriesName : it.name;
            String norm = SmartSearchHelper.normalize(CatalogDb.stripYear2000(display));
            if (norm.isEmpty() || seenNames.contains(norm)) continue;
            seenNames.add(norm);
            out.add(it);
        }
    }

    private static List<String> buildFranchiseQueries(String rawTitle) {
        if (rawTitle == null) return Collections.emptyList();
        String clean = CatalogDb.stripYear2000(rawTitle).trim();
        String norm = SmartSearchHelper.normalize(clean);
        if (norm.length() < 3) return Collections.emptyList();
        List<String> queries = new ArrayList<>(2);
        int sepIdx = clean.indexOf(':');
        if (sepIdx < 0) sepIdx = clean.indexOf(" - ");
        if (sepIdx >= 3) {
            String prefix = SmartSearchHelper.normalize(clean.substring(0, sepIdx));
            if (prefix.length() >= 3) queries.add(prefix);
        }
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

    private void rebuildRows() {
        rows.clear();
        episodeUrlToPos.clear();

        rows.add(new RowItem(RowItem.TYPE_HERO));
        rows.add(new RowItem(RowItem.TYPE_TABS));

        if (activeTab == TAB_EPISODES) {
            if (!seasonNumbers.isEmpty()) {
                rows.add(new RowItem(RowItem.TYPE_SEASON_HEADER));
                List<CatalogDb.Item> eps = seasonMap.get(selectedSeason);
                if (eps != null && !eps.isEmpty()) {
                    for (CatalogDb.Item ep : eps) {
                        RowItem r = new RowItem(RowItem.TYPE_EPISODE);
                        r.episode = ep;
                        int pos = rows.size();
                        rows.add(r);
                        if (ep.url != null) episodeUrlToPos.put(ep.url, pos);
                    }
                } else {
                    RowItem empty = new RowItem(RowItem.TYPE_EMPTY);
                    empty.emptyText = "Nenhum episódio disponível nesta temporada.";
                    rows.add(empty);
                }
            } else {
                RowItem empty = new RowItem(RowItem.TYPE_EMPTY);
                empty.emptyText = initialSeasonResolved ? "Nenhum episódio disponível." : "Carregando episódios...";
                rows.add(empty);
            }
        } else if (activeTab == TAB_SIMILAR) {
            if (similarItems.isEmpty()) {
                RowItem empty = new RowItem(RowItem.TYPE_EMPTY);
                empty.emptyText = "Nenhum título semelhante encontrado nesta categoria.";
                rows.add(empty);
            } else {
                RowItem r = new RowItem(RowItem.TYPE_SIMILAR_ROW);
                r.similarTriple = new ArrayList<>(similarItems);
                rows.add(r);
            }
        } else {
            rows.add(new RowItem(RowItem.TYPE_DETAILS));
        }

        if (adapter != null) adapter.notifyDataSetChanged();
    }

    // =========================================================================
    // DOWNLOAD LISTENER (ZERO FULL-LIST FLICKER!)
    // =========================================================================
    @Override
    public void onDownloadUpdated(final CatalogDb.DownloadRecord record) {
        if (record == null || record.url == null) return;
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (record.status < 0) {
                dlMap.remove(record.url);
            } else {
                dlMap.put(record.url, record);
            }
            if (targetEpisode != null && record.url.equals(targetEpisode.url) && adapter != null) {
                adapter.notifyItemChanged(0, PAYLOAD_HERO_STATE);
            }
            Integer pos = episodeUrlToPos.get(record.url);
            if (pos != null && pos >= 0 && pos < rows.size() && adapter != null) {
                adapter.notifyItemChanged(pos, PAYLOAD_DOWNLOAD);
            }
        });
    }

    // =========================================================================
    // ACTIONS
    // =========================================================================
    private void playEpisode(CatalogDb.Item ep, boolean startFromZero) {
        if (ep == null || ep.url == null || ep.url.isEmpty()) return;
        String localUri = DownloadManagerHelper.get(this).getCompletedPlayableUri(ep.url);
        String playUrl = (localUri != null && !localUri.isEmpty()) ? localUri : ep.url;
        Intent it = new Intent(this, PlayerActivity.class);
        it.putExtra("title", buildEpisodeDisplayTitle(ep));
        it.putExtra("url", playUrl);
        it.putExtra("type", 2);
        it.putExtra("group", seriesGroup);
        it.putExtra("logo", seriesLogo);
        it.putExtra("series_name", seriesName);
        if (startFromZero) it.putExtra("start_from_zero", true);
        startActivity(it);
    }

    private void handleDownloadClick(CatalogDb.Item ep) {
        if (ep == null || ep.url == null || ep.url.isEmpty()) return;
        DownloadManagerHelper dm = DownloadManagerHelper.get(this);
        if (dm.isHlsStream(ep.url)) {
            Toast.makeText(this, "Este episódio não suporta download offline.", Toast.LENGTH_SHORT).show();
            return;
        }
        CatalogDb.DownloadRecord rec = dlMap.get(ep.url);
        if (rec != null && (rec.status == CatalogDb.DownloadRecord.STATUS_COMPLETED
                || rec.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING
                || rec.status == CatalogDb.DownloadRecord.STATUS_QUEUED)) {
            showDownloadManageSheet(ep, rec);
            return;
        }
        DownloadManagerHelper.ensureNotificationPermission(this);
        String poster = (tmdbEntry != null && tmdbEntry.poster != null && !tmdbEntry.poster.isEmpty())
                ? tmdbEntry.poster : seriesLogo;
        int qPosBefore = dm.getWaitingCount();
        boolean hadActive = dm.isActiveOrQueued(ep.url);
        dm.enqueue(2, buildEpisodeDisplayTitle(ep), ep.url, poster, seriesGroup, seriesName,
                ep.season > 0 ? ep.season : selectedSeason, ep.episode);
        int qPos = dm.getQueuePosition(ep.url);
        if (qPos > 0) {
            Toast.makeText(this, "Adicionado à fila de downloads (#" + qPos + ")", Toast.LENGTH_SHORT).show();
        } else if (!hadActive) {
            Toast.makeText(this, "Download iniciado — acompanhe em Downloads", Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleFavorite() {
        isFavorite = !isFavorite;
        if (adapter != null) adapter.notifyItemChanged(0, PAYLOAD_HERO_STATE);
        final boolean targetState = isFavorite;
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(getApplicationContext());
            CatalogDb.Item item = new CatalogDb.Item();
            item.type = 2;
            item.name = seriesName;
            item.seriesName = seriesName;
            item.grp = seriesGroup;
            item.logo = seriesLogo;
            if (targetEpisode != null && targetEpisode.url != null) item.url = targetEpisode.url;
            boolean current = db.isFavorite(item);
            if (current != targetState) {
                db.toggleFavorite(item);
                CloudSyncHelper.pushAsync(getApplicationContext());
            }
        });
    }

    private void toggleLiked() {
        isLiked = !isLiked;
        saveLocalLiked(isLiked);
        if (adapter != null) adapter.notifyItemChanged(0, PAYLOAD_HERO_STATE);
        Toast.makeText(this, isLiked ? "Avaliado positivamente" : "Avaliação removida", Toast.LENGTH_SHORT).show();
    }

    private void openTrailer() {
        if (richDetails == null || richDetails.trailerYoutubeKey.isEmpty()) return;
        String url = "https://www.youtube.com/watch?v=" + richDetails.trailerYoutubeKey;
        try {
            Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(it);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Nenhum aplicativo encontrado para abrir o trailer.", Toast.LENGTH_SHORT).show();
        }
    }

    private void castCurrentEpisode() {
        CatalogDb.Item ep = targetEpisode;
        if (ep == null && !seasonNumbers.isEmpty()) {
            List<CatalogDb.Item> first = seasonMap.get(seasonNumbers.get(0));
            if (first != null && !first.isEmpty()) ep = first.get(0);
        }
        if (ep != null && ep.url != null && !ep.url.isEmpty()) {
            ExternalPlayerHelper.show(this, buildEpisodeDisplayTitle(ep), ep.url, 2, seriesGroup, seriesLogo, seriesName);
        } else {
            Toast.makeText(this, "Aguarde os episódios carregarem para transmitir.", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareSeries() {
        // Never leak raw stream URLs or credentials!
        StringBuilder msg = new StringBuilder();
        msg.append("Estou assistindo ").append(cleanDisplayName(seriesName)).append(" no SURUBIM!");
        if (richDetails != null && !richDetails.year.isEmpty()) {
            msg.append(" (").append(richDetails.year).append(")");
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, cleanDisplayName(seriesName));
        send.putExtra(Intent.EXTRA_TEXT, msg.toString());
        try {
            startActivity(Intent.createChooser(send, "Compartilhar título"));
        } catch (ActivityNotFoundException ignored) {
            Toast.makeText(this, "Não foi possível abrir o compartilhamento.", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean loadLocalLiked() {
        SharedPreferences sp = getSharedPreferences("surubim_likes", MODE_PRIVATE);
        return sp.getBoolean("S:" + seriesName, false);
    }

    private void saveLocalLiked(boolean liked) {
        SharedPreferences sp = getSharedPreferences("surubim_likes", MODE_PRIVATE);
        sp.edit().putBoolean("S:" + seriesName, liked).apply();
    }

    // =========================================================================
    // OLED BOTTOM SHEETS (EPISODE DETAILS + SEASON PICKER + DOWNLOAD MANAGE)
    // =========================================================================
    private Dialog createOledBottomSheet(View content) {
        Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x8C000000);
        scrim.setOnClickListener(v -> dlg.dismiss());
        content.setClickable(true);
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        scrim.addView(content, cLp);
        dlg.setContentView(scrim);
        Window w = dlg.getWindow();
        if (w != null) {
            WindowCompat.setDecorFitsSystemWindows(w, false);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(COLOR_SHEET_BG);
        }
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            int b = Math.max(navBarInset, sys.bottom);
            v.setPadding(dp(20), dp(10), dp(20), dp(24) + b);
            return insets;
        });
        return dlg;
    }

    private LinearLayout createSheetContainer() {
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_SHEET_BG);
        float r = dp(16);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(bg);
        sheet.setPadding(dp(20), dp(10), dp(20), dp(24) + navBarInset);

        // Drag handle (40dp x 4dp #757575)
        View handle = new View(this);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(0xFF757575);
        hBg.setCornerRadius(dp(2));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(18);
        sheet.addView(handle, hLp);
        return sheet;
    }

    /** Exact OLED Episode Detail Bottom Sheet matching 1000205491.jpg */
    private void showEpisodeDetailSheet(final CatalogDb.Item ep) {
        if (ep == null) return;
        final int sNum = ep.season > 0 ? ep.season : selectedSeason;
        final int eNum = ep.episode > 0 ? ep.episode : 1;
        Map<Integer, TmdbClient.EpisodeMeta> metaMap = seasonMetaMap.get(sNum);
        TmdbClient.EpisodeMeta meta = (metaMap != null) ? metaMap.get(eNum) : null;

        LinearLayout sheet = createSheetContainer();
        final Dialog dlg = createOledBottomSheet(sheet);

        // Series Title (17sp bold #FFFFFF)
        TextView tvSeries = new TextView(this);
        tvSeries.setText(cleanDisplayName(seriesName));
        tvSeries.setTextColor(COLOR_TEXT_MAIN);
        tvSeries.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tvSeries.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = dp(10);
        sheet.addView(tvSeries, sLp);

        // Episode Title (15sp #EFEFEF)
        String epTitle = (meta != null && !meta.name.isEmpty())
                ? meta.name : ("Episódio " + eNum);
        TextView tvEpTitle = new TextView(this);
        tvEpTitle.setText(epTitle);
        tvEpTitle.setTextColor(COLOR_TEXT_BODY);
        tvEpTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvEpTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eLp.bottomMargin = dp(8);
        sheet.addView(tvEpTitle, eLp);

        // Full Overview (scrollable if long)
        if (meta != null && !meta.overview.isEmpty()) {
            ScrollView sv = new ScrollView(this);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            TextView tvOv = new TextView(this);
            tvOv.setText(meta.overview);
            tvOv.setTextColor(COLOR_TEXT_SUB);
            tvOv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tvOv.setLineSpacing(dp(3), 1.0f);
            sv.addView(tvOv);
            int svH = meta.overview.length() > 260 ? dp(130) : ViewGroup.LayoutParams.WRAP_CONTENT;
            LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, svH);
            svLp.bottomMargin = dp(18);
            sheet.addView(sv, svLp);
        } else {
            View sp = new View(this);
            sheet.addView(sp, new LinearLayout.LayoutParams(1, dp(8)));
        }

        // Action 1: Assistir T X Ep. Y
        Long watchedMs = progressMap.get(ep.url);
        boolean hasResume = watchedMs != null && watchedMs > 10_000L;
        String playLabel = (hasResume ? "Continuar T " : "Assistir T ") + sNum + " Ep. " + eNum;
        sheet.addView(makeSheetActionRow(R.drawable.ic_play_filled_clean, playLabel, COLOR_TEXT_MAIN, v -> {
            dlg.dismiss();
            playEpisode(ep, false);
        }));

        // Action 2: Adicione à minha lista / Na minha lista (syncs with main screen!)
        sheet.addView(makeSheetActionRow(
                isFavorite ? R.drawable.ic_check_clean : R.drawable.ic_add_clean,
                isFavorite ? "Na minha lista" : "Adicione à minha lista",
                isFavorite ? accentColor : COLOR_TEXT_MAIN,
                v -> {
                    toggleFavorite();
                    dlg.dismiss();
                }));

        // Action 3: Baixar episódio / status
        CatalogDb.DownloadRecord dl = dlMap.get(ep.url);
        String dlLabel = "Baixar episódio";
        int dlIcon = R.drawable.ic_download_tray_clean;
        if (dl != null) {
            if (dl.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
                dlLabel = "Remover download";
                dlIcon = R.drawable.ic_check_clean;
            } else if (dl.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
                dlLabel = "Baixando (" + dl.getPercent() + "%) — gerenciar";
            } else if (dl.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
                int qPos = DownloadManagerHelper.get(this).getQueuePosition(ep.url);
                dlLabel = qPos > 0 ? ("Na fila (#" + qPos + ") — gerenciar") : "Na fila — gerenciar";
                dlIcon = R.drawable.ic_queue_clock_clean;
            }
        }
        sheet.addView(makeSheetActionRow(dlIcon, dlLabel, COLOR_TEXT_MAIN, v -> {
            dlg.dismiss();
            handleDownloadClick(ep);
        }));

        // Action 4: Abrir em player externo / TV
        sheet.addView(makeSheetActionRow(R.drawable.ic_cast, "Transmitir para TV", COLOR_TEXT_MAIN, v -> {
            dlg.dismiss();
            ExternalPlayerHelper.show(this, buildEpisodeDisplayTitle(ep), ep.url, 2, seriesGroup, seriesLogo, seriesName);
        }));

        // Hairline divider + Age Rating Section (strictly real TMDB certification only)
        if (richDetails != null && !richDetails.certification.isEmpty()) {
            View div = new View(this);
            div.setBackgroundColor(0xFF383838);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            dLp.topMargin = dp(12);
            dLp.bottomMargin = dp(16);
            sheet.addView(div, dLp);

            TextView tvCertHead = new TextView(this);
            tvCertHead.setText("Informações de classificação do episódio");
            tvCertHead.setTextColor(COLOR_TEXT_MAIN);
            tvCertHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvCertHead.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chLp.bottomMargin = dp(12);
            sheet.addView(tvCertHead, chLp);

            LinearLayout certRow = new LinearLayout(this);
            certRow.setOrientation(LinearLayout.HORIZONTAL);
            certRow.setGravity(Gravity.CENTER_VERTICAL);

            certRow.addView(makeCertBox(richDetails.certification, 24, 11));

            if (!richDetails.certificationDesc.isEmpty()) {
                TextView tvDesc = new TextView(this);
                tvDesc.setText(richDetails.certificationDesc);
                tvDesc.setTextColor(0xFFE0E0E0);
                tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                LinearLayout.LayoutParams tdLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tdLp.leftMargin = dp(12);
                certRow.addView(tvDesc, tdLp);
            }
            sheet.addView(certRow);
        }

        dlg.show();
    }

    private void showSeasonPickerSheet() {
        if (seasonNumbers.size() <= 1) return;
        LinearLayout sheet = createSheetContainer();
        final Dialog dlg = createOledBottomSheet(sheet);

        TextView tvHead = new TextView(this);
        tvHead.setText("Selecionar temporada");
        tvHead.setTextColor(COLOR_TEXT_MAIN);
        tvHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tvHead.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = dp(12);
        sheet.addView(tvHead, hLp);

        ScrollView sv = new ScrollView(this);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        for (final int sNum : seasonNumbers) {
            boolean active = (sNum == selectedSeason);
            List<CatalogDb.Item> eps = seasonMap.get(sNum);
            int count = eps != null ? eps.size() : 0;
            String label = "Temporada " + sNum + (count > 0 ? ("  (" + count + " ep.)") : "");
            LinearLayout row = makeSheetActionRow(
                    active ? R.drawable.ic_check_clean : 0,
                    label,
                    active ? accentColor : COLOR_TEXT_MAIN,
                    v -> {
                        dlg.dismiss();
                        if (selectedSeason != sNum) {
                            selectedSeason = sNum;
                            rebuildRows();
                            fetchSeasonEpisodesMetaAsync(sNum);
                        }
                    });
            list.addView(row);
        }
        sv.addView(list);
        int maxH = dp(340);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                seasonNumbers.size() > 6 ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT);
        sheet.addView(sv, svLp);
        dlg.show();
    }

    private void showDownloadManageSheet(final CatalogDb.Item ep, final CatalogDb.DownloadRecord rec) {
        LinearLayout sheet = createSheetContainer();
        final Dialog dlg = createOledBottomSheet(sheet);

        TextView tvHead = new TextView(this);
        tvHead.setText(buildEpisodeDisplayTitle(ep));
        tvHead.setTextColor(COLOR_TEXT_MAIN);
        tvHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvHead.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = dp(10);
        sheet.addView(tvHead, hLp);

        if (rec.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
            sheet.addView(makeSheetActionRow(R.drawable.ic_play_filled_clean, "Assistir offline", COLOR_TEXT_MAIN, v -> {
                dlg.dismiss();
                playEpisode(ep, false);
            }));
            sheet.addView(makeSheetActionRow(R.drawable.ic_trash, "Remover download do aparelho", 0xFFFF6B6B, v -> {
                dlg.dismiss();
                DownloadManagerHelper.get(this).cancelOrDelete(ep.url);
                Toast.makeText(this, "Download removido.", Toast.LENGTH_SHORT).show();
            }));
        } else {
            sheet.addView(makeSheetActionRow(R.drawable.ic_trash, "Cancelar download", 0xFFFF6B6B, v -> {
                dlg.dismiss();
                DownloadManagerHelper.get(this).cancelOrDelete(ep.url);
                Toast.makeText(this, "Download cancelado.", Toast.LENGTH_SHORT).show();
            }));
        }
        dlg.show();
    }

    private LinearLayout makeSheetActionRow(int iconRes, String label, int tintColor, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(4), dp(8), dp(4), dp(8));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);

        ImageView iv = new ImageView(this);
        if (iconRes != 0) {
            iv.setImageResource(iconRes);
            iv.setColorFilter(tintColor);
        }
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        iLp.rightMargin = dp(16);
        row.addView(iv, iLp);

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(tintColor);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(click);
        return row;
    }

    // =========================================================================
    // RECYCLERVIEW ADAPTER (HERO + TABS + SEASON + EPISODES + SIMILAR + DETAILS)
    // =========================================================================
    private final class DetailAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            switch (viewType) {
                case RowItem.TYPE_HERO:
                    return new HeroVH(buildHeroView());
                case RowItem.TYPE_TABS:
                    return new TabsVH(buildTabsView());
                case RowItem.TYPE_SEASON_HEADER:
                    return new SeasonHeaderVH(buildSeasonHeaderView());
                case RowItem.TYPE_EPISODE:
                    return new EpisodeVH(buildEpisodeRowView());
                case RowItem.TYPE_SIMILAR_ROW:
                    return new SimilarRowVH(buildSimilarRowView());
                case RowItem.TYPE_DETAILS:
                    return new DetailsVH(buildDetailsView());
                default:
                    return new EmptyVH(buildEmptyView());
            }
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            RowItem item = rows.get(position);
            if (holder instanceof HeroVH) {
                ((HeroVH) holder).bindFull();
            } else if (holder instanceof TabsVH) {
                ((TabsVH) holder).bind();
            } else if (holder instanceof SeasonHeaderVH) {
                ((SeasonHeaderVH) holder).bind();
            } else if (holder instanceof EpisodeVH) {
                ((EpisodeVH) holder).bindFull(item.episode);
            } else if (holder instanceof SimilarRowVH) {
                ((SimilarRowVH) holder).bind(item.similarTriple);
            } else if (holder instanceof DetailsVH) {
                ((DetailsVH) holder).bind();
            } else if (holder instanceof EmptyVH) {
                ((EmptyVH) holder).bind(item.emptyText);
            }
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, @NonNull List<Object> payloads) {
            if (payloads.isEmpty()) {
                onBindViewHolder(holder, position);
                return;
            }
            RowItem item = rows.get(position);
            if (holder instanceof HeroVH && payloads.contains(PAYLOAD_HERO_STATE)) {
                ((HeroVH) holder).bindDynamicStates();
            } else if (holder instanceof EpisodeVH && payloads.contains(PAYLOAD_DOWNLOAD)) {
                ((EpisodeVH) holder).bindDownloadAndProgress(item.episode);
            } else {
                onBindViewHolder(holder, position);
            }
        }

        @Override
        public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
            super.onViewRecycled(holder);
            if (holder instanceof EpisodeVH) {
                EpisodeVH evh = (EpisodeVH) holder;
                TmdbClient.cancelRequest(evh.ivThumb);
                evh.ivThumb.setTag(null);
                evh.ivThumb.setImageBitmap(null);
            } else if (holder instanceof SimilarRowVH) {
                // Inner horizontal RecyclerView manages child recycling
            }
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 0: HERO + CLEARLOGO + METADATA + CTAS + ACTION STRIP + SYNOPSIS
    // -------------------------------------------------------------------------
    private View buildHeroView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG_OLED);
        root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    private final class HeroVH extends RecyclerView.ViewHolder {
        final ImageView ivHero;
        final ImageView ivLogo;
        final TextView tvTitleFallback;
        final LinearLayout metaRow;
        final LinearLayout btnPrimary;
        final ImageView ivPrimaryIcon;
        final TextView tvPrimaryLabel;
        final LinearLayout btnSecondary;
        final ImageView ivSecondaryIcon;
        final TextView tvSecondaryLabel;
        final LinearLayout btnFav;
        final ImageView ivFavIcon;
        final TextView tvFavLabel;
        final LinearLayout btnLike;
        final ImageView ivLikeIcon;
        final TextView tvLikeLabel;
        final LinearLayout btnTrailer;
        final TextView tvSynopsis;
        final TextView tvGenres;
        private String lastBackdropUrl = "";
        private String lastLogoUrl = "";

        HeroVH(View itemRoot) {
            super(itemRoot);
            LinearLayout container = (LinearLayout) itemRoot;

            // 1. Tall Hero FrameLayout
            FrameLayout heroFrame = new FrameLayout(SeriesActivity.this);
            heroFrame.setBackgroundColor(COLOR_BG_OLED);
            container.addView(heroFrame, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, heroHeightPx));

            ivHero = new ImageView(SeriesActivity.this);
            ivHero.setScaleType(ImageView.ScaleType.CENTER_CROP);
            heroFrame.addView(ivHero, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            heroImgRef = new WeakReference<>(ivHero);

            // Top scrim for back & share icon contrast
            View topScrim = new View(SeriesActivity.this);
            topScrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x99000000, 0x33000000, 0x00000000}));
            FrameLayout.LayoutParams tsLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(115));
            tsLp.gravity = Gravity.TOP;
            heroFrame.addView(topScrim, tsLp);

            // Bottom multi-stop scrim into pure OLED #000000
            View bottomScrim = new View(SeriesActivity.this);
            bottomScrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00000000, 0x22000000, 0x7A000000, 0xD6000000, 0xFF000000}));
            FrameLayout.LayoutParams bsLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) (heroHeightPx * 0.68f));
            bsLp.gravity = Gravity.BOTTOM;
            heroFrame.addView(bottomScrim, bsLp);

            // Logo + Metadata pinned to bottom-left of hero
            LinearLayout heroOverlay = new LinearLayout(SeriesActivity.this);
            heroOverlay.setOrientation(LinearLayout.VERTICAL);
            heroOverlay.setPadding(dp(20), 0, dp(20), dp(14));
            FrameLayout.LayoutParams ovLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ovLp.gravity = Gravity.BOTTOM;
            heroFrame.addView(heroOverlay, ovLp);

            ivLogo = new ImageView(SeriesActivity.this);
            ivLogo.setAdjustViewBounds(true);
            ivLogo.setScaleType(ImageView.ScaleType.FIT_START);
            ivLogo.setMaxWidth(dp(260));
            ivLogo.setMaxHeight(dp(104));
            ivLogo.setVisibility(View.GONE);
            LinearLayout.LayoutParams lgLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lgLp.bottomMargin = dp(12);
            heroOverlay.addView(ivLogo, lgLp);

            tvTitleFallback = new TextView(SeriesActivity.this);
            tvTitleFallback.setTextColor(COLOR_TEXT_MAIN);
            tvTitleFallback.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
            tvTitleFallback.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
            tvTitleFallback.setMaxLines(2);
            tvTitleFallback.setEllipsize(TextUtils.TruncateAt.END);
            tvTitleFallback.setShadowLayer(10f, 0f, 3f, 0xCC000000);
            LinearLayout.LayoutParams tfLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tfLp.bottomMargin = dp(10);
            heroOverlay.addView(tvTitleFallback, tfLp);

            metaRow = new LinearLayout(SeriesActivity.this);
            metaRow.setOrientation(LinearLayout.HORIZONTAL);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            heroOverlay.addView(metaRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // 2. Stacked Full-Width CTA Buttons (50dp height, 8dp radius)
            LinearLayout ctaCol = new LinearLayout(SeriesActivity.this);
            ctaCol.setOrientation(LinearLayout.VERTICAL);
            ctaCol.setPadding(dp(20), dp(4), dp(20), 0);
            container.addView(ctaCol, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            btnPrimary = makeCtaButton(COLOR_PRIMARY_BTN, 0xFFC0C0C0);
            ivPrimaryIcon = new ImageView(SeriesActivity.this);
            ivPrimaryIcon.setImageResource(R.drawable.ic_play_filled_clean);
            ivPrimaryIcon.setColorFilter(Color.BLACK);
            LinearLayout.LayoutParams piLp = new LinearLayout.LayoutParams(dp(18), dp(18));
            piLp.rightMargin = dp(10);
            btnPrimary.addView(ivPrimaryIcon, piLp);

            tvPrimaryLabel = new TextView(SeriesActivity.this);
            tvPrimaryLabel.setTextColor(Color.BLACK);
            tvPrimaryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvPrimaryLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            btnPrimary.addView(tvPrimaryLabel);
            btnPrimary.setOnClickListener(v -> playEpisode(targetEpisode, false));

            LinearLayout.LayoutParams bpLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
            bpLp.bottomMargin = dp(12);
            ctaCol.addView(btnPrimary, bpLp);

            btnSecondary = makeCtaButton(COLOR_SECONDARY_BTN, 0xFF424242);
            ivSecondaryIcon = new ImageView(SeriesActivity.this);
            ivSecondaryIcon.setImageResource(R.drawable.ic_download_tray_clean);
            ivSecondaryIcon.setColorFilter(Color.WHITE);
            LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(dp(18), dp(18));
            siLp.rightMargin = dp(10);
            btnSecondary.addView(ivSecondaryIcon, siLp);

            tvSecondaryLabel = new TextView(SeriesActivity.this);
            tvSecondaryLabel.setTextColor(Color.WHITE);
            tvSecondaryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvSecondaryLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            btnSecondary.addView(tvSecondaryLabel);
            btnSecondary.setOnClickListener(v -> handleDownloadClick(targetEpisode));

            ctaCol.addView(btnSecondary, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

            // 3. Left-Aligned Action Icon Strip (Minha lista | Avaliar | Trailer)
            LinearLayout actionStrip = new LinearLayout(SeriesActivity.this);
            actionStrip.setOrientation(LinearLayout.HORIZONTAL);
            actionStrip.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            actionStrip.setPadding(dp(16), dp(18), dp(20), dp(16));
            container.addView(actionStrip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            ivFavIcon = new ImageView(SeriesActivity.this);
            tvFavLabel = new TextView(SeriesActivity.this);
            btnFav = makeActionStripItem(ivFavIcon, tvFavLabel, R.drawable.ic_add_clean, "Minha lista");
            btnFav.setOnClickListener(v -> toggleFavorite());
            actionStrip.addView(btnFav);

            ivLikeIcon = new ImageView(SeriesActivity.this);
            tvLikeLabel = new TextView(SeriesActivity.this);
            btnLike = makeActionStripItem(ivLikeIcon, tvLikeLabel, R.drawable.ic_thumb_up_outline_clean, "Avaliar");
            btnLike.setOnClickListener(v -> toggleLiked());
            actionStrip.addView(btnLike);

            ImageView ivTr = new ImageView(SeriesActivity.this);
            TextView tvTr = new TextView(SeriesActivity.this);
            btnTrailer = makeActionStripItem(ivTr, tvTr, R.drawable.ic_clapperboard_clean, "Trailer");
            btnTrailer.setVisibility(View.GONE);
            btnTrailer.setOnClickListener(v -> openTrailer());
            actionStrip.addView(btnTrailer);



            // 4. Synopsis (expandable on tap)
            tvSynopsis = new TextView(SeriesActivity.this);
            tvSynopsis.setTextColor(COLOR_TEXT_BODY);
            tvSynopsis.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tvSynopsis.setLineSpacing(dp(3), 1.0f);
            tvSynopsis.setMaxLines(3);
            tvSynopsis.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams synLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            synLp.leftMargin = dp(20);
            synLp.rightMargin = dp(20);
            container.addView(tvSynopsis, synLp);
            tvSynopsis.setOnClickListener(v -> {
                synopsisExpanded = !synopsisExpanded;
                tvSynopsis.setMaxLines(synopsisExpanded ? Integer.MAX_VALUE : 3);
            });

            // 5. Genres (muted gray, strictly real TMDB genres)
            tvGenres = new TextView(SeriesActivity.this);
            tvGenres.setTextColor(COLOR_TEXT_MUTED);
            tvGenres.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            LinearLayout.LayoutParams genLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            genLp.leftMargin = dp(20);
            genLp.rightMargin = dp(20);
            genLp.topMargin = dp(10);
            genLp.bottomMargin = dp(16);
            container.addView(tvGenres, genLp);
        }

        void bindFull() {
            // Hero backdrop (prefer textless art > rich backdrop > tmdb backdrop > catalog logo)
            String bgUrl = "";
            if (heroArt != null && heroArt.isTextless && heroArt.artworkUrl != null && !heroArt.artworkUrl.isEmpty()) {
                bgUrl = heroArt.artworkUrl;
            } else if (richDetails != null && !richDetails.backdropUrl.isEmpty()) {
                bgUrl = richDetails.backdropUrl;
            } else if (tmdbEntry != null && tmdbEntry.backdrop != null && !tmdbEntry.backdrop.isEmpty()) {
                bgUrl = tmdbEntry.backdrop;
            } else if (tmdbEntry != null && tmdbEntry.poster != null && !tmdbEntry.poster.isEmpty()) {
                bgUrl = tmdbEntry.poster;
            } else if (seriesLogo != null && !seriesLogo.isEmpty()) {
                bgUrl = seriesLogo;
            }
            if (!bgUrl.isEmpty() && !bgUrl.equals(lastBackdropUrl)) {
                lastBackdropUrl = bgUrl;
                ImageLoader.get(SeriesActivity.this).loadHero(bgUrl, ivHero);
            }

            // Title clearlogo (ARGB_8888, zero black box) or bold typography fallback
            tvTitleFallback.setText(cleanDisplayName(seriesName));
            String logoUrl = (heroArt != null && heroArt.logoUrl != null) ? heroArt.logoUrl : "";
            if (!logoUrl.isEmpty()) {
                if (!logoUrl.equals(lastLogoUrl)) {
                    lastLogoUrl = logoUrl;
                    ImageLoader.get(SeriesActivity.this).loadLogo(logoUrl, ivLogo, bmp -> {
                        if (bmp != null) {
                            ivLogo.setVisibility(View.VISIBLE);
                            tvTitleFallback.setVisibility(View.GONE);
                        } else {
                            ivLogo.setVisibility(View.GONE);
                            tvTitleFallback.setVisibility(View.VISIBLE);
                        }
                    });
                }
            } else {
                ivLogo.setVisibility(View.GONE);
                tvTitleFallback.setVisibility(View.VISIBLE);
            }

            // Metadata line (strictly real data only — ZERO fake AD/4K/Dolby badges)
            metaRow.removeAllViews();
            if (richDetails != null && !richDetails.certification.isEmpty()) {
                TextView certBox = makeCertBox(richDetails.certification, 22, 11);
                LinearLayout.LayoutParams cLp = (LinearLayout.LayoutParams) certBox.getLayoutParams();
                cLp.rightMargin = dp(10);
                metaRow.addView(certBox, cLp);
            }
            int sCount = !seasonNumbers.isEmpty()
                    ? seasonNumbers.size()
                    : (richDetails != null ? richDetails.numberOfSeasons : 0);
            if (sCount > 0) {
                addMetaText(metaRow, sCount == 1 ? "1 temporada" : (sCount + " temporadas"), 0xFFE0E0E0);
            }
            String yr = (richDetails != null && !richDetails.year.isEmpty())
                    ? richDetails.year : (tmdbEntry != null && tmdbEntry.year != null ? tmdbEntry.year : "");
            if (!yr.isEmpty()) {
                addMetaText(metaRow, yr, 0xFFCCCCCC);
            }
            String rating = (richDetails != null && !richDetails.rating.isEmpty())
                    ? richDetails.rating : (tmdbEntry != null && tmdbEntry.rating != null ? tmdbEntry.rating : "");
            if (!rating.isEmpty()) {
                addStarRatingMeta(metaRow, rating);
            }

            // Trailer visibility (ONLY if real YouTube key exists)
            boolean hasTrailer = richDetails != null && !richDetails.trailerYoutubeKey.isEmpty();
            btnTrailer.setVisibility(hasTrailer ? View.VISIBLE : View.GONE);

            // Synopsis
            String ov = (richDetails != null && !richDetails.overview.isEmpty())
                    ? richDetails.overview
                    : (tmdbEntry != null && tmdbEntry.overview != null ? tmdbEntry.overview : "");
            if (!ov.isEmpty()) {
                tvSynopsis.setText(ov);
                tvSynopsis.setMaxLines(synopsisExpanded ? Integer.MAX_VALUE : 3);
                tvSynopsis.setVisibility(View.VISIBLE);
            } else {
                tvSynopsis.setVisibility(View.GONE);
            }

            // Genres (strictly real TMDB genres)
            if (richDetails != null && !richDetails.genres.isEmpty()) {
                StringBuilder gsb = new StringBuilder();
                for (int i = 0; i < richDetails.genres.size(); i++) {
                    if (i > 0) gsb.append("   ");
                    gsb.append(richDetails.genres.get(i));
                }
                tvGenres.setText(gsb.toString());
                tvGenres.setVisibility(View.VISIBLE);
            } else if (seriesGroup != null && !seriesGroup.trim().isEmpty()) {
                tvGenres.setText(seriesGroup.trim());
                tvGenres.setVisibility(View.VISIBLE);
            } else {
                tvGenres.setVisibility(View.GONE);
            }

            bindDynamicStates();
        }

        void bindDynamicStates() {
            // Primary CTA label ("Assistir T 1 Ep. 1" / "Continuar T X Ep. Y")
            if (targetEpisode != null) {
                int s = targetEpisode.season > 0 ? targetEpisode.season : selectedSeason;
                int e = targetEpisode.episode > 0 ? targetEpisode.episode : 1;
                Long posMs = progressMap.get(targetEpisode.url);
                boolean resume = posMs != null && posMs > 10_000L;
                tvPrimaryLabel.setText((resume ? "Continuar T " : "Assistir T ") + s + " Ep. " + e);
            } else {
                tvPrimaryLabel.setText("Assistir");
            }

            // Secondary CTA (Download live status)
            CatalogDb.DownloadRecord dl = (targetEpisode != null && targetEpisode.url != null)
                    ? dlMap.get(targetEpisode.url) : null;
            if (dl == null) {
                ivSecondaryIcon.setImageResource(R.drawable.ic_download_tray_clean);
                ivSecondaryIcon.setColorFilter(Color.WHITE);
                tvSecondaryLabel.setText("Download");
                tvSecondaryLabel.setTextColor(Color.WHITE);
            } else if (dl.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
                ivSecondaryIcon.setImageResource(R.drawable.ic_check_clean);
                ivSecondaryIcon.setColorFilter(accentColor);
                tvSecondaryLabel.setText("Baixado");
                tvSecondaryLabel.setTextColor(accentColor);
            } else if (dl.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
                ivSecondaryIcon.setImageResource(R.drawable.ic_download_tray_clean);
                ivSecondaryIcon.setColorFilter(accentColor);
                tvSecondaryLabel.setText("Baixando " + dl.getPercent() + "%");
                tvSecondaryLabel.setTextColor(accentColor);
            } else if (dl.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
                int qPos = DownloadManagerHelper.get(SeriesActivity.this).getQueuePosition(dl.url);
                ivSecondaryIcon.setImageResource(R.drawable.ic_queue_clock_clean);
                ivSecondaryIcon.setColorFilter(Color.WHITE);
                tvSecondaryLabel.setText(qPos > 0 ? ("Na fila (#" + qPos + ")") : "Na fila");
                tvSecondaryLabel.setTextColor(Color.WHITE);
            } else {
                ivSecondaryIcon.setImageResource(R.drawable.ic_download_tray_clean);
                ivSecondaryIcon.setColorFilter(Color.WHITE);
                tvSecondaryLabel.setText("Download");
                tvSecondaryLabel.setTextColor(Color.WHITE);
            }

            // Minha lista icon + tint
            ivFavIcon.setImageResource(isFavorite ? R.drawable.ic_check_clean : R.drawable.ic_add_clean);
            ivFavIcon.setColorFilter(isFavorite ? accentColor : Color.WHITE);
            tvFavLabel.setTextColor(isFavorite ? accentColor : Color.WHITE);

            // Avaliar icon + tint
            ivLikeIcon.setImageResource(isLiked ? R.drawable.ic_thumb_up_filled_clean : R.drawable.ic_thumb_up_outline_clean);
            ivLikeIcon.setColorFilter(isLiked ? accentColor : Color.WHITE);
            tvLikeLabel.setTextColor(isLiked ? accentColor : Color.WHITE);
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 1: HORIZONTAL SCROLLING UNDERLINE TABS (matching 1000205493.mp4)
    // -------------------------------------------------------------------------
    private View buildTabsView() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(COLOR_BG_OLED);
        wrap.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private final class TabsVH extends RecyclerView.ViewHolder {
        final TextView[] tabTexts = new TextView[3];
        final View[] tabLines = new View[3];
        final String[] labels = {"Episódios", "Você também pode gostar", "Detalhes"};

        TabsVH(View itemRoot) {
            super(itemRoot);
            LinearLayout wrap = (LinearLayout) itemRoot;

            HorizontalScrollView hsv = new HorizontalScrollView(SeriesActivity.this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);

            LinearLayout bar = new LinearLayout(SeriesActivity.this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setPadding(dp(20), 0, dp(20), 0);

            for (int i = 0; i < 3; i++) {
                final int tabIdx = i;
                LinearLayout tab = new LinearLayout(SeriesActivity.this);
                tab.setOrientation(LinearLayout.VERTICAL);
                tab.setGravity(Gravity.CENTER_HORIZONTAL);
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i < 2) tLp.rightMargin = dp(24);
                tab.setOnClickListener(c -> {
                    if (activeTab != tabIdx) {
                        activeTab = tabIdx;
                        rebuildRows();
                    }
                });

                TextView tv = new TextView(SeriesActivity.this);
                tv.setText(labels[i]);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                tv.setPadding(0, dp(10), 0, dp(10));
                tab.addView(tv);
                tabTexts[i] = tv;

                View line = new View(SeriesActivity.this);
                tab.addView(line, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
                tabLines[i] = line;

                bar.addView(tab, tLp);
            }

            hsv.addView(bar);
            wrap.addView(hsv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            View hairline = new View(SeriesActivity.this);
            hairline.setBackgroundColor(COLOR_HAIRLINE);
            wrap.addView(hairline, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        }

        void bind() {
            for (int i = 0; i < 3; i++) {
                boolean active = (i == activeTab);
                tabTexts[i].setTextColor(active ? Color.WHITE : 0xFFA8A8A8);
                tabTexts[i].setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
                tabLines[i].setBackgroundColor(active ? accentColor : Color.TRANSPARENT);
            }
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 2: SEASON HEADER ("Temporada 1" or "Temporada N ▾")
    // -------------------------------------------------------------------------
    private View buildSeasonHeaderView() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(18), dp(20), dp(14));
        row.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private final class SeasonHeaderVH extends RecyclerView.ViewHolder {
        final TextView tvSeason;
        final ImageView ivArrow;

        SeasonHeaderVH(View itemRoot) {
            super(itemRoot);
            LinearLayout row = (LinearLayout) itemRoot;
            tvSeason = new TextView(SeriesActivity.this);
            tvSeason.setTextColor(COLOR_TEXT_MAIN);
            tvSeason.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            tvSeason.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            row.addView(tvSeason);

            ivArrow = new ImageView(SeriesActivity.this);
            ivArrow.setImageResource(R.drawable.ic_chevron_down_clean);
            ivArrow.setColorFilter(Color.WHITE);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(dp(20), dp(20));
            aLp.leftMargin = dp(6);
            row.addView(ivArrow, aLp);

            row.setOnClickListener(c -> {
                if (seasonNumbers.size() > 1) showSeasonPickerSheet();
            });
        }

        void bind() {
            tvSeason.setText("Temporada " + selectedSeason);
            ivArrow.setVisibility(seasonNumbers.size() > 1 ? View.VISIBLE : View.GONE);
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 3: EPISODE ROW (Exact 1000205489.jpg geometry)
    // -------------------------------------------------------------------------
    private View buildEpisodeRowView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), 0, dp(14), dp(22));
        root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    private final class EpisodeVH extends RecyclerView.ViewHolder {
        final FrameLayout thumbBox;
        final ImageView ivThumb;
        final View progressTrack;
        final View progressFill;
        final TextView tvEpTitle;
        final LinearLayout epMetaRow;
        final TextView tvMiniCert;
        final TextView tvEpSub;
        final FrameLayout btnDl;
        final ImageView ivDlIcon;
        final TextView tvDlPct;
        final LinearLayout bottomRow;
        final TextView tvOverview;
        final ImageView btnMore;

        EpisodeVH(View itemRoot) {
            super(itemRoot);
            LinearLayout root = (LinearLayout) itemRoot;

            // Top row: 16:9 Thumbnail + Middle metadata + Download button
            LinearLayout topRow = new LinearLayout(SeriesActivity.this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            root.addView(topRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // 16:9 Rounded Thumbnail (148dp x 83dp, radius 5dp)
            thumbBox = new FrameLayout(SeriesActivity.this);
            thumbBox.setBackgroundColor(0xFF141414);
            thumbBox.setClipToOutline(true);
            thumbBox.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(5));
                }
            });
            topRow.addView(thumbBox, new LinearLayout.LayoutParams(dp(148), dp(83)));

            ivThumb = new ImageView(SeriesActivity.this);
            ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbBox.addView(ivThumb, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View thumbScrim = new View(SeriesActivity.this);
            thumbScrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00000000, 0x80000000}));
            FrameLayout.LayoutParams tsLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
            tsLp.gravity = Gravity.BOTTOM;
            thumbBox.addView(thumbScrim, tsLp);

            ImageView ivPlayOverlay = new ImageView(SeriesActivity.this);
            ivPlayOverlay.setImageResource(R.drawable.ic_play_filled_clean);
            ivPlayOverlay.setColorFilter(Color.WHITE);
            FrameLayout.LayoutParams poLp = new FrameLayout.LayoutParams(dp(16), dp(16));
            poLp.gravity = Gravity.BOTTOM | Gravity.START;
            poLp.leftMargin = dp(8);
            poLp.bottomMargin = dp(8);
            thumbBox.addView(ivPlayOverlay, poLp);

            // Optional watch progress bar pinned to bottom of thumb
            progressTrack = new View(SeriesActivity.this);
            progressTrack.setBackgroundColor(0x4DFFFFFF);
            FrameLayout.LayoutParams ptLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
            ptLp.gravity = Gravity.BOTTOM;
            thumbBox.addView(progressTrack, ptLp);

            progressFill = new View(SeriesActivity.this);
            progressFill.setBackgroundColor(accentColor);
            FrameLayout.LayoutParams pfLp = new FrameLayout.LayoutParams(0, dp(3));
            pfLp.gravity = Gravity.BOTTOM | Gravity.START;
            thumbBox.addView(progressFill, pfLp);

            // Middle metadata column
            LinearLayout midCol = new LinearLayout(SeriesActivity.this);
            midCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            mLp.leftMargin = dp(12);
            mLp.rightMargin = dp(6);
            topRow.addView(midCol, mLp);

            tvEpTitle = new TextView(SeriesActivity.this);
            tvEpTitle.setTextColor(COLOR_TEXT_MAIN);
            tvEpTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tvEpTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvEpTitle.setMaxLines(2);
            tvEpTitle.setEllipsize(TextUtils.TruncateAt.END);
            midCol.addView(tvEpTitle);

            epMetaRow = new LinearLayout(SeriesActivity.this);
            epMetaRow.setOrientation(LinearLayout.HORIZONTAL);
            epMetaRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams emLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            emLp.topMargin = dp(5);
            midCol.addView(epMetaRow, emLp);

            tvMiniCert = makeCertBox("", 18, 9.5f);
            LinearLayout.LayoutParams mcLp = (LinearLayout.LayoutParams) tvMiniCert.getLayoutParams();
            mcLp.rightMargin = dp(8);
            tvMiniCert.setVisibility(View.GONE);
            epMetaRow.addView(tvMiniCert, mcLp);

            tvEpSub = new TextView(SeriesActivity.this);
            tvEpSub.setTextColor(0xFFB3B3B3);
            tvEpSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tvEpSub.setVisibility(View.GONE);
            epMetaRow.addView(tvEpSub);

            // Right Download button (40dp x 40dp)
            btnDl = new FrameLayout(SeriesActivity.this);
            TypedValue tv = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
            btnDl.setBackgroundResource(tv.resourceId);
            topRow.addView(btnDl, new LinearLayout.LayoutParams(dp(40), dp(40)));

            ivDlIcon = new ImageView(SeriesActivity.this);
            ivDlIcon.setImageResource(R.drawable.ic_download_tray_clean);
            ivDlIcon.setColorFilter(Color.WHITE);
            FrameLayout.LayoutParams diLp = new FrameLayout.LayoutParams(dp(22), dp(22));
            diLp.gravity = Gravity.CENTER;
            btnDl.addView(ivDlIcon, diLp);

            tvDlPct = new TextView(SeriesActivity.this);
            tvDlPct.setTextColor(accentColor);
            tvDlPct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            tvDlPct.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvDlPct.setGravity(Gravity.CENTER);
            tvDlPct.setVisibility(View.GONE);
            btnDl.addView(tvDlPct, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Bottom row: 2-line overview + 3-dots (⋮)
            bottomRow = new LinearLayout(SeriesActivity.this);
            bottomRow.setOrientation(LinearLayout.HORIZONTAL);
            bottomRow.setGravity(Gravity.TOP);
            LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            brLp.topMargin = dp(8);
            root.addView(bottomRow, brLp);

            tvOverview = new TextView(SeriesActivity.this);
            tvOverview.setTextColor(COLOR_TEXT_SUB);
            tvOverview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvOverview.setLineSpacing(dp(2), 1.0f);
            tvOverview.setMaxLines(2);
            tvOverview.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams ovLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            ovLp.rightMargin = dp(6);
            bottomRow.addView(tvOverview, ovLp);

            btnMore = new ImageView(SeriesActivity.this);
            btnMore.setImageResource(R.drawable.ic_more_vert_clean);
            btnMore.setColorFilter(Color.WHITE);
            btnMore.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            btnMore.setPadding(dp(8), dp(6), dp(8), dp(6));
            btnMore.setBackgroundResource(tv.resourceId);
            bottomRow.addView(btnMore, new LinearLayout.LayoutParams(dp(40), dp(36)));
        }

        void bindFull(final CatalogDb.Item ep) {
            if (ep == null) return;
            final int sNum = ep.season > 0 ? ep.season : selectedSeason;
            final int eNum = ep.episode > 0 ? ep.episode : 1;
            Map<Integer, TmdbClient.EpisodeMeta> metaMap = seasonMetaMap.get(sNum);
            TmdbClient.EpisodeMeta meta = (metaMap != null) ? metaMap.get(eNum) : null;

            // Title: "1. O Piloto"
            String epName = (meta != null && !meta.name.isEmpty())
                    ? (eNum + ". " + meta.name)
                    : (eNum + ". Episódio " + eNum);
            tvEpTitle.setText(epName);

            // Episode Thumbnail (still_path w500 -> series backdrop -> catalog logo)
            String still = (meta != null && !meta.stillUrl.isEmpty()) ? meta.stillUrl : "";
            if (still.isEmpty() && richDetails != null && !richDetails.backdropUrl.isEmpty()) {
                still = richDetails.backdropUrl;
            } else if (still.isEmpty() && tmdbEntry != null && tmdbEntry.backdrop != null && !tmdbEntry.backdrop.isEmpty()) {
                still = tmdbEntry.backdrop;
            } else if (still.isEmpty() && ep.logo != null && !ep.logo.isEmpty()) {
                still = ep.logo;
            }
            if (!still.isEmpty()) {
                ImageLoader.get(SeriesActivity.this).loadThumb(still, ivThumb);
            } else {
                ivThumb.setImageBitmap(null);
            }

            // Metadata sub-row: pre-allocated views (zero GC/layout churn on fling)
            if (richDetails != null && !richDetails.certification.isEmpty()) {
                tvMiniCert.setText(richDetails.certification);
                tvMiniCert.setVisibility(View.VISIBLE);
            } else {
                tvMiniCert.setVisibility(View.GONE);
            }
            StringBuilder sub = new StringBuilder();
            int dur = (meta != null && meta.runtimeMin > 0)
                    ? meta.runtimeMin : (richDetails != null ? richDetails.runtimeMin : 0);
            if (dur > 0) sub.append(formatDuration(dur));
            String yr = (meta != null && !meta.airYear.isEmpty())
                    ? meta.airYear : (richDetails != null ? richDetails.year : "");
            if (!yr.isEmpty()) {
                if (sub.length() > 0) sub.append("   ");
                sub.append(yr);
            }
            if (sub.length() > 0) {
                tvEpSub.setText(sub.toString());
                tvEpSub.setVisibility(View.VISIBLE);
            } else {
                tvEpSub.setVisibility(View.GONE);
            }

            // Overview: collapse cleanly when empty (zero dead gap) while keeping 3-dots right-aligned
            if (meta != null && !meta.overview.isEmpty()) {
                tvOverview.setText(meta.overview);
                tvOverview.setVisibility(View.VISIBLE);
                bottomRow.setGravity(Gravity.TOP);
            } else {
                tvOverview.setText("");
                tvOverview.setVisibility(View.GONE);
                bottomRow.setGravity(Gravity.END);
            }

            itemView.setOnClickListener(v -> playEpisode(ep, false));
            itemView.setOnLongClickListener(v -> {
                ExternalPlayerHelper.show(SeriesActivity.this, buildEpisodeDisplayTitle(ep),
                        ep.url, 2, seriesGroup, seriesLogo, seriesName);
                return true;
            });
            btnDl.setOnClickListener(v -> handleDownloadClick(ep));
            btnMore.setOnClickListener(v -> showEpisodeDetailSheet(ep));

            bindDownloadAndProgress(ep);
        }

        void bindDownloadAndProgress(CatalogDb.Item ep) {
            if (ep == null || ep.url == null) return;
            // Progress bar on thumb
            Long posMs = progressMap.get(ep.url);
            if (posMs != null && posMs > 10_000L) {
                int sNum = ep.season > 0 ? ep.season : selectedSeason;
                int eNum = ep.episode > 0 ? ep.episode : 1;
                Map<Integer, TmdbClient.EpisodeMeta> mm = seasonMetaMap.get(sNum);
                TmdbClient.EpisodeMeta m = mm != null ? mm.get(eNum) : null;
                int runMin = (m != null && m.runtimeMin > 0)
                        ? m.runtimeMin : (richDetails != null && richDetails.runtimeMin > 0 ? richDetails.runtimeMin : 45);
                float frac = Math.min(0.95f, Math.max(0.08f, posMs / (float) (runMin * 60_000L)));
                progressTrack.setVisibility(View.VISIBLE);
                progressFill.setVisibility(View.VISIBLE);
                ViewGroup.LayoutParams lp = progressFill.getLayoutParams();
                lp.width = Math.round(dp(148) * frac);
                progressFill.setLayoutParams(lp);
            } else {
                progressTrack.setVisibility(View.GONE);
                progressFill.setVisibility(View.GONE);
            }

            // Download icon / live %
            CatalogDb.DownloadRecord dl = dlMap.get(ep.url);
            if (dl == null) {
                ivDlIcon.setVisibility(View.VISIBLE);
                ivDlIcon.setImageResource(R.drawable.ic_download_tray_clean);
                ivDlIcon.setColorFilter(Color.WHITE);
                tvDlPct.setVisibility(View.GONE);
            } else if (dl.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
                ivDlIcon.setVisibility(View.VISIBLE);
                ivDlIcon.setImageResource(R.drawable.ic_check_clean);
                ivDlIcon.setColorFilter(accentColor);
                tvDlPct.setVisibility(View.GONE);
            } else if (dl.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
                ivDlIcon.setVisibility(View.GONE);
                tvDlPct.setVisibility(View.VISIBLE);
                tvDlPct.setText(dl.getPercent() + "%");
            } else if (dl.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
                ivDlIcon.setVisibility(View.VISIBLE);
                ivDlIcon.setImageResource(R.drawable.ic_queue_clock_clean);
                ivDlIcon.setColorFilter(0xFFB3B3B3);
                tvDlPct.setVisibility(View.GONE);
            } else {
                ivDlIcon.setVisibility(View.VISIBLE);
                ivDlIcon.setImageResource(R.drawable.ic_download_tray_clean);
                ivDlIcon.setColorFilter(Color.WHITE);
                tvDlPct.setVisibility(View.GONE);
            }
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 4: SIMILAR 3-COLUMN POSTER ROW (Recycled, Kids-safe)
    // -------------------------------------------------------------------------
    private View buildSimilarRowView() {
        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rv.setHasFixedSize(true);
        rv.setItemViewCacheSize(8);
        rv.setClipToPadding(false);
        rv.setNestedScrollingEnabled(false);
        rv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rv.setPadding(dp(16), dp(16), dp(16), dp(24));
        final int gapPx = dp(10);
        rv.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                                       @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                int pos = parent.getChildAdapterPosition(view);
                outRect.right = (pos >= 0 && parent.getAdapter() != null
                        && pos < parent.getAdapter().getItemCount() - 1) ? gapPx : 0;
            }
        });
        rv.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return rv;
    }

    private final class SimilarRowVH extends RecyclerView.ViewHolder {
        final SimilarHorizontalAdapter hAdapter;

        SimilarRowVH(View itemRoot) {
            super(itemRoot);
            RecyclerView rv = (RecyclerView) itemRoot;
            hAdapter = new SimilarHorizontalAdapter(dp(156), dp(234), dp(4));
            rv.setAdapter(hAdapter);
        }

        void bind(List<CatalogDb.Item> items) {
            hAdapter.submit(items);
        }
    }

    private final class SimilarHorizontalAdapter extends RecyclerView.Adapter<SimilarHorizontalAdapter.PosterVH> {
        private final int cardW;
        private final int cardH;
        private final int radiusPx;
        private final List<CatalogDb.Item> items = new ArrayList<>();

        SimilarHorizontalAdapter(int cardW, int cardH, int radiusPx) {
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
            String k = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
            return k != null ? k.hashCode() : position;
        }

        @NonNull
        @Override
        public PosterVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout card = new FrameLayout(SeriesActivity.this);
            card.setLayoutParams(new RecyclerView.LayoutParams(cardW, cardH));
            card.setBackgroundColor(0xFF14151B);
            card.setClipToOutline(true);
            card.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
                }
            });

            ImageView ivPoster = new ImageView(SeriesActivity.this);
            ivPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ivPoster.setBackgroundColor(0xFF14151B);
            card.addView(ivPoster, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View topRightScrim = new View(SeriesActivity.this);
            topRightScrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TR_BL,
                    new int[]{0x88000000, 0x00000000}));
            card.addView(topRightScrim, new FrameLayout.LayoutParams(
                    dp(58), dp(58), Gravity.TOP | Gravity.END));

            ImageButton btnMore = new ImageButton(SeriesActivity.this);
            btnMore.setImageResource(R.drawable.ic_more_vert);
            btnMore.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            btnMore.setBackgroundColor(Color.TRANSPARENT);
            btnMore.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            btnMore.setPadding(dp(8), dp(8), dp(6), dp(8));
            btnMore.setContentDescription("Mais opções");
            card.addView(btnMore, new FrameLayout.LayoutParams(
                    dp(36), dp(36), Gravity.TOP | Gravity.END));

            PosterVH vh = new PosterVH(card, ivPoster);
            card.setOnClickListener(v -> {
                if (vh.boundItem != null) openRelatedSeries(vh.boundItem);
            });
            btnMore.setOnClickListener(v -> {
                if (vh.boundItem != null) showRelatedSeriesSheet(vh.boundItem);
            });
            return vh;
        }

        @Override
        public void onBindViewHolder(@NonNull PosterVH holder, int position) {
            CatalogDb.Item it = items.get(position);
            holder.boundItem = it;
            String title = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
            TmdbClient.loadCardPoster(SeriesActivity.this, 2, title, it.grp, it.logo, holder.ivPoster, null);
        }

        @Override
        public void onViewRecycled(@NonNull PosterVH holder) {
            super.onViewRecycled(holder);
            TmdbClient.cancelRequest(holder.ivPoster);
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

    private void openRelatedSeries(CatalogDb.Item it) {
        if (it == null) return;
        String target = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
        Intent intent = new Intent(SeriesActivity.this, SeriesActivity.class);
        intent.putExtra("series_name", target);
        intent.putExtra("logo", it.logo != null ? it.logo : "");
        startActivity(intent);
    }

    private void showRelatedSeriesSheet(final CatalogDb.Item it) {
        if (it == null) return;
        final String targetName = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF121318);
        float r = dp(20);
        bg.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        sheet.setBackground(bg);
        sheet.setPadding(0, dp(10), 0, dp(22));

        View handle = new View(this);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(0x3DFFFFFF);
        hbg.setCornerRadius(dp(3));
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        sheet.addView(handle, hlp);

        TextView header = new TextView(this);
        header.setText(cleanDisplayName(targetName));
        header.setTextColor(Color.WHITE);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        header.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        header.setMaxLines(2);
        header.setEllipsize(TextUtils.TruncateAt.END);
        header.setPadding(dp(20), dp(4), dp(20), dp(14));
        sheet.addView(header);

        final Dialog dlg = createOledBottomSheet(sheet);

        LinearLayout openRow = new LinearLayout(this);
        openRow.setOrientation(LinearLayout.HORIZONTAL);
        openRow.setGravity(Gravity.CENTER_VERTICAL);
        openRow.setPadding(dp(20), dp(13), dp(20), dp(13));
        ImageView icInfo = new ImageView(this);
        icInfo.setImageResource(R.drawable.ic_info);
        icInfo.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        openRow.addView(icInfo, new LinearLayout.LayoutParams(dp(21), dp(21)));
        TextView tvOpen = new TextView(this);
        tvOpen.setText("Ver episódios e detalhes");
        tvOpen.setTextColor(Color.WHITE);
        tvOpen.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvOpen.setPadding(dp(16), 0, 0, 0);
        openRow.addView(tvOpen);
        openRow.setOnClickListener(v -> {
            dlg.dismiss();
            openRelatedSeries(it);
        });
        sheet.addView(openRow);

        LinearLayout favRow = new LinearLayout(this);
        favRow.setOrientation(LinearLayout.HORIZONTAL);
        favRow.setGravity(Gravity.CENTER_VERTICAL);
        favRow.setPadding(dp(20), dp(13), dp(20), dp(13));
        final ImageView icFav = new ImageView(this);
        icFav.setImageResource(R.drawable.ic_plus);
        icFav.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        favRow.addView(icFav, new LinearLayout.LayoutParams(dp(21), dp(21)));
        final TextView tvFav = new TextView(this);
        tvFav.setText("Adicionar à Minha lista");
        tvFav.setTextColor(Color.WHITE);
        tvFav.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvFav.setPadding(dp(16), 0, 0, 0);
        favRow.addView(tvFav);
        AppExecutors.io(() -> {
            boolean fav = CatalogDb.get(getApplicationContext()).isFavorite(it);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !dlg.isShowing()) return;
                icFav.setImageResource(fav ? R.drawable.ic_check : R.drawable.ic_plus);
                tvFav.setText(fav ? "Remover da Minha lista" : "Adicionar à Minha lista");
            });
        });
        favRow.setOnClickListener(v -> AppExecutors.io(() -> {
            boolean nowFav = CatalogDb.get(getApplicationContext()).toggleFavorite(it);
            CloudSyncHelper.pushAsync(getApplicationContext());
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(SeriesActivity.this, nowFav ? "Salvo na Minha lista" : "Removido da Minha lista", Toast.LENGTH_SHORT).show();
                dlg.dismiss();
            });
        }));
        sheet.addView(favRow);

        dlg.show();
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 5: DETAILS TAB (Real TMDB + Catalog Metadata)
    // -------------------------------------------------------------------------
    private View buildDetailsView() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(18), dp(20), dp(24));
        col.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return col;
    }

    private final class DetailsVH extends RecyclerView.ViewHolder {
        final LinearLayout col;
        DetailsVH(View itemRoot) { super(itemRoot); col = (LinearLayout) itemRoot; }

        void bind() {
            col.removeAllViews();
            int sections = 0;

            if (richDetails != null && !richDetails.certification.isEmpty()) {
                String certLine = richDetails.certification
                        + (!richDetails.certificationDesc.isEmpty() ? (" — " + richDetails.certificationDesc) : "");
                addDetailBlock(col, "Informações de classificação", certLine);
                sections++;
            }

            String rawMeta = (seriesName != null ? seriesName : "") + " " + (seriesGroup != null ? seriesGroup : "");
            boolean hasDub = java.util.regex.Pattern.compile("(?i)\\b(dublado|dub|dual|nacional)\\b").matcher(rawMeta).find();
            boolean hasLeg = java.util.regex.Pattern.compile("(?i)\\b(legendado|leg|dual)\\b").matcher(rawMeta).find();
            List<String> audioLangs = new ArrayList<>();
            if (hasDub) audioLangs.add("Português (Brasil)");
            if (richDetails != null && richDetails.spokenLanguages != null) {
                for (String lang : richDetails.spokenLanguages) {
                    if (!lang.isEmpty() && !audioLangs.contains(lang)) audioLangs.add(lang);
                }
            }
            if (hasLeg) {
                addDetailBlock(col, "Idiomas das legendas", "Português (Brasil)");
                sections++;
            }
            if (!audioLangs.isEmpty()) {
                addDetailBlock(col, "Idiomas do áudio", TextUtils.join(", ", audioLangs));
                sections++;
            }

            if (richDetails != null && !richDetails.cast.isEmpty()) {
                addDetailBlock(col, "Estrelando", TextUtils.join(", ", richDetails.cast));
                sections++;
            }
            if (richDetails != null && !richDetails.directorOrCreator.isEmpty()) {
                addDetailBlock(col, "Criação", richDetails.directorOrCreator);
                sections++;
            }
            if (richDetails != null && richDetails.writers != null && !richDetails.writers.isEmpty()) {
                addDetailBlock(col, "Roteiristas", TextUtils.join(", ", richDetails.writers));
                sections++;
            }
            if (richDetails != null && richDetails.producers != null && !richDetails.producers.isEmpty()) {
                addDetailBlock(col, "Produtores", TextUtils.join(", ", richDetails.producers));
                sections++;
            }

            int totalEps = 0;
            for (List<CatalogDb.Item> l : seasonMap.values()) totalEps += l.size();
            if (!seasonNumbers.isEmpty()) {
                addDetailBlock(col, "Disponível no catálogo",
                        seasonNumbers.size() + (seasonNumbers.size() == 1 ? " temporada" : " temporadas")
                                + " • " + totalEps + " episódios");
                sections++;
            }
            if (sections == 0) {
                addDetailBlock(col, "Detalhes", "Informações técnicas indisponíveis para este título.");
            }
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 6: EMPTY STATE
    // -------------------------------------------------------------------------
    private View buildEmptyView() {
        TextView tv = new TextView(this);
        tv.setTextColor(COLOR_TEXT_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setPadding(dp(20), dp(28), dp(20), dp(28));
        tv.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return tv;
    }

    private static final class EmptyVH extends RecyclerView.ViewHolder {
        final TextView tv;
        EmptyVH(View itemRoot) { super(itemRoot); tv = (TextView) itemRoot; }
        void bind(String msg) { tv.setText(msg != null ? msg : ""); }
    }

    // =========================================================================
    // UI FACTORY HELPERS
    // =========================================================================
    private LinearLayout makeCtaButton(int bgColor, int rippleColor) {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(bgColor);
        shape.setCornerRadius(dp(8));
        RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(rippleColor), shape, null);
        btn.setBackground(ripple);
        btn.setClickable(true);
        btn.setFocusable(true);
        return btn;
    }

    private LinearLayout makeActionStripItem(ImageView iv, TextView tv, int iconRes, String label) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setMinimumWidth(dp(72));
        item.setPadding(dp(4), dp(4), dp(4), dp(4));
        TypedValue out = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true);
        item.setBackgroundResource(out.resourceId);

        iv.setImageResource(iconRes);
        iv.setColorFilter(Color.WHITE);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        iLp.gravity = Gravity.CENTER_HORIZONTAL;
        iLp.bottomMargin = dp(6);
        item.addView(iv, iLp);

        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setGravity(Gravity.CENTER_HORIZONTAL);
        tv.setSingleLine(true);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.gravity = Gravity.CENTER_HORIZONTAL;
        item.addView(tv, tLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(20);
        item.setLayoutParams(lp);
        return item;
    }

    private TextView makeCertBox(String cert, int sizeDp, float textSp) {
        TextView tv = new TextView(this);
        tv.setText(cert);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setGravity(Gravity.CENTER);
        tv.setMinWidth(dp(sizeDp));
        tv.setPadding(dp(4), 0, dp(4), 0);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.TRANSPARENT);
        gd.setCornerRadius(dp(3));
        gd.setStroke(dp(1), 0xCCFFFFFF);
        tv.setBackground(gd);
        tv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(sizeDp)));
        return tv;
    }

    private void addStarRatingMeta(LinearLayout parent, String rating) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        ImageView star = new ImageView(this);
        star.setImageResource(R.drawable.ic_star_small_clean);
        star.setColorFilter(0xFFCCCCCC);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(12), dp(12));
        sLp.rightMargin = dp(4);
        wrap.addView(star, sLp);
        TextView tv = new TextView(this);
        tv.setText(rating);
        tv.setTextColor(0xFFCCCCCC);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        wrap.addView(tv);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(12);
        parent.addView(wrap, lp);
    }

    private void addMetaText(LinearLayout parent, String text, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(12);
        parent.addView(tv, lp);
    }

    private void addDetailBlock(LinearLayout parent, String label, String value) {
        TextView tvL = new TextView(this);
        tvL.setText(label);
        tvL.setTextColor(COLOR_TEXT_MUTED);
        tvL.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvL.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        parent.addView(tvL);

        TextView tvV = new TextView(this);
        tvV.setText(value);
        tvV.setTextColor(COLOR_TEXT_BODY);
        tvV.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvV.setLineSpacing(dp(3), 1.0f);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = dp(4);
        vLp.bottomMargin = dp(16);
        parent.addView(tvV, vLp);
    }

    private String buildEpisodeDisplayTitle(CatalogDb.Item ep) {
        if (ep == null) return cleanDisplayName(seriesName);
        int s = ep.season > 0 ? ep.season : selectedSeason;
        int e = ep.episode > 0 ? ep.episode : 1;
        return cleanDisplayName(seriesName) + " — T" + s + " Ep." + e;
    }

    private String cleanDisplayName(String raw) {
        if (raw == null) return "";
        return CatalogDb.stripYear2000(raw).trim();
    }

    private String formatDuration(int minutes) {
        if (minutes <= 0) return "";
        if (minutes < 60) return minutes + " min";
        int h = minutes / 60;
        int m = minutes % 60;
        return m > 0 ? (h + " h " + m + " min") : (h + " h");
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
