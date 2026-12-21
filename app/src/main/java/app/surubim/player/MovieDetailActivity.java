package app.surubim.player;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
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
import java.util.List;

/**
 * Tela de Detalhes de Filme — Padrão Cinema OLED (#000000):
 * - Arquitetura de RecyclerView único (60 fps real, zero NestedScrollView + GridLayout pesado)
 * - Hero full-bleed com gradiente OLED, logo transparente ARGB_8888 (zero caixa preta)
 * - Metadados 100% reais (TMDB + Catálogo local + Downloads), sem selos fictícios
 * - Barra superior flutuante (< e Compartilhar) com WindowInsetsCompat e zero alocações no scroll
 * - Abas com rolagem horizontal (Você também pode gostar | Detalhes)
 * - Preserva "Continuar offline (X min)" quando filme baixado possui progresso salvo
 * - Sincronização em tempo real com DownloadManagerHelper (fila FIFO 1 por vez)
 */
public class MovieDetailActivity extends AppCompatActivity implements DownloadManagerHelper.Listener {

    private static final int COLOR_BG_OLED = Color.BLACK;
    private static final int COLOR_SHEET_BG = 0xFF191919;
    private static final int COLOR_PRIMARY_BTN = 0xFFDDDDDD;
    private static final int COLOR_SECONDARY_BTN = 0xFF2E2E2E;
    private static final int COLOR_HAIRLINE = 0xFF333333;
    private static final int COLOR_TEXT_MAIN = Color.WHITE;
    private static final int COLOR_TEXT_BODY = 0xFFEFEFEF;
    private static final int COLOR_TEXT_MUTED = 0xFFA0A0A0;
    private static final int COLOR_KIDS_ACCENT = 0xFF38BDF8;

    private static final String PAYLOAD_HERO_STATE = "hero_state";

    private static final int TAB_SIMILAR = 0;
    private static final int TAB_DETAILS = 1;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private String movieTitle = "";
    private String movieUrl = "";
    private String movieLogo = "";
    private String movieGroup = "";
    private boolean kidsMode = false;
    private int accentColor = Color.WHITE;

    private int statusBarInset = 0;
    private int navBarInset = 0;

    private RecyclerView rvMain;
    private DetailAdapter adapter;
    private FrameLayout topBar;
    private View topBarBg;

    private int heroHeightPx = 0;
    private int scrollFadeRangePx = 1;
    private int totalScrollY = 0;
    private WeakReference<ImageView> heroImgRef = null;

    // Live state
    private long savedProgressMs = 0L;
    private CatalogDb.DownloadRecord currentDownload = null;
    private boolean isFavorite = false;
    private boolean isLiked = false;
    private boolean synopsisExpanded = false;
    private int activeTab = TAB_SIMILAR;

    // TMDB real metadata
    private CatalogDb.TmdbEntry tmdbEntry = null;
    private TmdbClient.HeroArt heroArt = null;
    private TmdbClient.RichDetails richDetails = null;

    // Similar items
    private final List<CatalogDb.Item> similarItems = new ArrayList<>();
    private boolean similarLoaded = false;

    private static final class RowItem {
        static final int TYPE_HERO = 0;
        static final int TYPE_TABS = 1;
        static final int TYPE_SIMILAR_ROW = 2;
        static final int TYPE_DETAILS = 3;
        static final int TYPE_EMPTY = 4;

        final int type;
        List<CatalogDb.Item> similarTriple;
        String emptyText;

        RowItem(int type) { this.type = type; }
    }

    private final List<RowItem> rows = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        movieTitle = getIntent().getStringExtra("title");
        movieUrl = getIntent().getStringExtra("url");
        movieLogo = getIntent().getStringExtra("logo");
        movieGroup = getIntent().getStringExtra("group");
        if (movieTitle == null) movieTitle = "";
        if (movieUrl == null) movieUrl = "";
        if (movieLogo == null) movieLogo = "";
        if (movieGroup == null) movieGroup = "";

        if (movieUrl.isEmpty()) {
            finish();
            return;
        }

        kidsMode = ProfileManager.isKidsMode(this);
        accentColor = kidsMode ? COLOR_KIDS_ACCENT : Color.WHITE;

        // Kids guard against deep-linked restricted movie
        if (kidsMode) {
            CatalogDb.Item probe = new CatalogDb.Item();
            probe.type = 1;
            probe.name = movieTitle;
            probe.grp = movieGroup;
            probe.url = movieUrl;
            if (!KidsContentFilter.isAllowed(probe)) {
                Toast.makeText(this, "Conteúdo indisponível no Perfil Kids", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
        }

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

        // Synchronous RAM caches (0ms open!)
        tmdbEntry = TmdbClient.getCachedEntry(this, 1, movieTitle, movieGroup);
        heroArt = TmdbClient.getCachedHeroArt(1, movieTitle);
        richDetails = TmdbClient.getCachedRichDetails(1, movieTitle);

        buildRootUi();
        rebuildRows();
        refreshStatesAsync();
        fetchTmdbDataAsync();
        loadSimilarAsync();
    }

    private void buildRootUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(COLOR_BG_OLED);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        rvMain = new RecyclerView(this);
        rvMain.setBackgroundColor(COLOR_BG_OLED);
        rvMain.setClipToPadding(false);
        rvMain.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rvMain.setItemAnimator(null);
        rvMain.setLayoutManager(new LinearLayoutManager(this, RecyclerView.VERTICAL, false));
        adapter = new DetailAdapter();
        rvMain.setAdapter(adapter);

        // Zero-allocation scroll listener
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

        barInner.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        ImageView btnTopCast = makeTopBarIcon(R.drawable.ic_cast, "Transmitir para TV");
        LinearLayout.LayoutParams castLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        castLp.rightMargin = dp(2);
        btnTopCast.setLayoutParams(castLp);
        btnTopCast.setOnClickListener(v -> ExternalPlayerHelper.show(
                MovieDetailActivity.this, cleanDisplayName(movieTitle), movieUrl, 1, movieGroup, movieLogo, ""));
        barInner.addView(btnTopCast);

        ImageView btnShare = makeTopBarIcon(R.drawable.ic_share_clean, "Compartilhar");
        btnShare.setOnClickListener(v -> shareMovie());
        barInner.addView(btnShare);

        FrameLayout.LayoutParams innerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        innerLp.gravity = Gravity.BOTTOM;
        topBar.addView(barInner, innerLp);

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        topLp.gravity = Gravity.TOP;
        root.addView(topBar, topLp);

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
        refreshStatesAsync();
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
    private void refreshStatesAsync() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(getApplicationContext());
            long prog = db.getProgress(movieUrl);
            CatalogDb.DownloadRecord rec = db.getDownload(movieUrl);
            CatalogDb.Item favProbe = buildMovieItem();
            boolean fav = db.isFavorite(favProbe);

            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                savedProgressMs = prog;
                currentDownload = rec;
                isFavorite = fav;
                if (adapter != null) adapter.notifyItemChanged(0, PAYLOAD_HERO_STATE);
            });
        });
    }

    private void fetchTmdbDataAsync() {
        TmdbClient.fetchDetails(this, 1, movieTitle, movieGroup, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry != null) {
                tmdbEntry = entry;
                if (adapter != null) adapter.notifyItemChanged(0);
            }
        });

        TmdbClient.fetchHeroArt(this, 1, movieTitle, movieGroup, art -> {
            if (isFinishing() || isDestroyed()) return;
            if (art != null) {
                heroArt = art;
                if (adapter != null) adapter.notifyItemChanged(0);
            }
        });

        TmdbClient.fetchRichDetails(this, 1, movieTitle, details -> {
            if (isFinishing() || isDestroyed()) return;
            if (details != null) {
                richDetails = details;
                if (adapter != null) {
                    adapter.notifyItemChanged(0);
                    if (activeTab == TAB_DETAILS) rebuildRows();
                }
            }
        });
    }

    private void loadSimilarAsync() {
        if (similarLoaded || movieGroup == null || movieGroup.trim().isEmpty()) return;
        similarLoaded = true;
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(getApplicationContext());
            int poolSize = kidsMode ? 60 : 18;
            List<CatalogDb.Item> raw = db.getRelatedItems(1, movieGroup, movieUrl, poolSize);
            if (kidsMode) {
                raw = KidsContentFilter.filterList(getApplicationContext(), raw);
            }
            if (raw != null && raw.size() > 12) {
                raw = new ArrayList<>(raw.subList(0, 12));
            }
            final List<CatalogDb.Item> finalList = raw != null ? raw : Collections.emptyList();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                similarItems.clear();
                similarItems.addAll(finalList);
                if (activeTab == TAB_SIMILAR) rebuildRows();
            });
        });
    }

    private void rebuildRows() {
        rows.clear();
        rows.add(new RowItem(RowItem.TYPE_HERO));
        rows.add(new RowItem(RowItem.TYPE_TABS));

        if (activeTab == TAB_SIMILAR) {
            if (similarItems.isEmpty()) {
                RowItem empty = new RowItem(RowItem.TYPE_EMPTY);
                empty.emptyText = "Nenhum título semelhante encontrado nesta categoria.";
                rows.add(empty);
            } else {
                for (int i = 0; i < similarItems.size(); i += 3) {
                    RowItem r = new RowItem(RowItem.TYPE_SIMILAR_ROW);
                    r.similarTriple = new ArrayList<>();
                    for (int j = i; j < Math.min(i + 3, similarItems.size()); j++) {
                        r.similarTriple.add(similarItems.get(j));
                    }
                    rows.add(r);
                }
            }
        } else {
            rows.add(new RowItem(RowItem.TYPE_DETAILS));
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    @Override
    public void onDownloadUpdated(final CatalogDb.DownloadRecord record) {
        if (record == null || !movieUrl.equals(record.url)) return;
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            currentDownload = (record.status < 0) ? null : record;
            if (adapter != null) adapter.notifyItemChanged(0, PAYLOAD_HERO_STATE);
        });
    }

    // =========================================================================
    // ACTIONS
    // =========================================================================
    private void playMovie(boolean startFromZero) {
        String localUri = DownloadManagerHelper.get(this).getCompletedPlayableUri(movieUrl);
        String playUrl = (localUri != null && !localUri.isEmpty()) ? localUri : movieUrl;
        Intent it = new Intent(this, PlayerActivity.class);
        it.putExtra("title", cleanDisplayName(movieTitle));
        it.putExtra("url", playUrl);
        it.putExtra("type", 1);
        it.putExtra("group", movieGroup);
        it.putExtra("logo", movieLogo);
        if (startFromZero) it.putExtra("start_from_zero", true);
        startActivity(it);
    }

    private void handleDownloadClick() {
        DownloadManagerHelper dm = DownloadManagerHelper.get(this);
        if (dm.isHlsStream(movieUrl)) {
            Toast.makeText(this, "Este filme não suporta download offline.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (currentDownload != null && (currentDownload.status == CatalogDb.DownloadRecord.STATUS_COMPLETED
                || currentDownload.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING
                || currentDownload.status == CatalogDb.DownloadRecord.STATUS_QUEUED)) {
            showDownloadManageSheet(currentDownload);
            return;
        }
        DownloadManagerHelper.ensureNotificationPermission(this);
        String poster = (tmdbEntry != null && tmdbEntry.poster != null && !tmdbEntry.poster.isEmpty())
                ? tmdbEntry.poster : movieLogo;
        boolean hadActive = dm.isActiveOrQueued(movieUrl);
        dm.enqueue(1, cleanDisplayName(movieTitle), movieUrl, poster, movieGroup, "", 0, 0);
        int qPos = dm.getQueuePosition(movieUrl);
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
            CatalogDb.Item item = buildMovieItem();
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
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Nenhum aplicativo encontrado para abrir o trailer.", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareMovie() {
        // Never leak raw stream URLs or credentials!
        StringBuilder msg = new StringBuilder();
        msg.append("Estou assistindo ").append(cleanDisplayName(movieTitle)).append(" no SURUBIM!");
        if (richDetails != null && !richDetails.year.isEmpty()) {
            msg.append(" (").append(richDetails.year).append(")");
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, cleanDisplayName(movieTitle));
        send.putExtra(Intent.EXTRA_TEXT, msg.toString());
        try {
            startActivity(Intent.createChooser(send, "Compartilhar título"));
        } catch (ActivityNotFoundException ignored) {
            Toast.makeText(this, "Não foi possível abrir o compartilhamento.", Toast.LENGTH_SHORT).show();
        }
    }

    private CatalogDb.Item buildMovieItem() {
        CatalogDb.Item item = new CatalogDb.Item();
        item.type = 1;
        item.name = movieTitle;
        item.url = movieUrl;
        item.logo = movieLogo;
        item.grp = movieGroup;
        return item;
    }

    private boolean loadLocalLiked() {
        SharedPreferences sp = getSharedPreferences("surubim_likes", MODE_PRIVATE);
        return sp.getBoolean("M:" + movieUrl, false);
    }

    private void saveLocalLiked(boolean liked) {
        SharedPreferences sp = getSharedPreferences("surubim_likes", MODE_PRIVATE);
        sp.edit().putBoolean("M:" + movieUrl, liked).apply();
    }

    // =========================================================================
    // OLED DOWNLOAD MANAGE SHEET
    // =========================================================================
    private void showDownloadManageSheet(final CatalogDb.DownloadRecord rec) {
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_SHEET_BG);
        float r = dp(16);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(bg);
        sheet.setPadding(dp(20), dp(10), dp(20), dp(24) + navBarInset);

        View handle = new View(this);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(0xFF757575);
        hBg.setCornerRadius(dp(2));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(18);
        sheet.addView(handle, hLp);

        TextView tvHead = new TextView(this);
        tvHead.setText(cleanDisplayName(movieTitle));
        tvHead.setTextColor(COLOR_TEXT_MAIN);
        tvHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvHead.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(10);
        sheet.addView(tvHead, tLp);

        Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x8C000000);
        scrim.setOnClickListener(v -> dlg.dismiss());
        sheet.setClickable(true);
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        scrim.addView(sheet, cLp);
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
        ViewCompat.setOnApplyWindowInsetsListener(sheet, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            int b = Math.max(navBarInset, sys.bottom);
            v.setPadding(dp(20), dp(10), dp(20), dp(24) + b);
            return insets;
        });

        if (rec.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
            sheet.addView(makeSheetActionRow(R.drawable.ic_play_filled_clean, "Assistir offline", COLOR_TEXT_MAIN, v -> {
                dlg.dismiss();
                playMovie(false);
            }));
            if (savedProgressMs > 10_000L) {
                sheet.addView(makeSheetActionRow(R.drawable.ic_play_filled_clean, "Assistir do início", COLOR_TEXT_MAIN, v -> {
                    dlg.dismiss();
                    playMovie(true);
                }));
            }
            sheet.addView(makeSheetActionRow(R.drawable.ic_trash, "Remover download do aparelho", 0xFFFF6B6B, v -> {
                dlg.dismiss();
                DownloadManagerHelper.get(this).cancelOrDelete(movieUrl);
                Toast.makeText(this, "Download removido.", Toast.LENGTH_SHORT).show();
            }));
        } else {
            sheet.addView(makeSheetActionRow(R.drawable.ic_trash, "Cancelar download", 0xFFFF6B6B, v -> {
                dlg.dismiss();
                DownloadManagerHelper.get(this).cancelOrDelete(movieUrl);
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
        iv.setImageResource(iconRes);
        iv.setColorFilter(tintColor);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        iLp.rightMargin = dp(16);
        row.addView(iv, iLp);

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(tintColor);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(click);
        return row;
    }

    // =========================================================================
    // RECYCLERVIEW ADAPTER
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
            if (holder instanceof HeroVH && payloads.contains(PAYLOAD_HERO_STATE)) {
                ((HeroVH) holder).bindDynamicStates();
            } else {
                onBindViewHolder(holder, position);
            }
        }

        @Override
        public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
            super.onViewRecycled(holder);
            if (holder instanceof SimilarRowVH) {
                SimilarRowVH svh = (SimilarRowVH) holder;
                for (ImageView iv : svh.posters) {
                    TmdbClient.cancelRequest(iv);
                    iv.setTag(null);
                    iv.setImageBitmap(null);
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 0: HERO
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
        final TextView tvPrimaryLabel;
        final LinearLayout btnSecondary;
        final ImageView ivSecondaryIcon;
        final TextView tvSecondaryLabel;
        final ImageView ivFavIcon;
        final TextView tvFavLabel;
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

            FrameLayout heroFrame = new FrameLayout(MovieDetailActivity.this);
            heroFrame.setBackgroundColor(COLOR_BG_OLED);
            container.addView(heroFrame, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, heroHeightPx));

            ivHero = new ImageView(MovieDetailActivity.this);
            ivHero.setScaleType(ImageView.ScaleType.CENTER_CROP);
            heroFrame.addView(ivHero, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            heroImgRef = new WeakReference<>(ivHero);

            View topScrim = new View(MovieDetailActivity.this);
            topScrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x99000000, 0x33000000, 0x00000000}));
            FrameLayout.LayoutParams tsLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(115));
            tsLp.gravity = Gravity.TOP;
            heroFrame.addView(topScrim, tsLp);

            View bottomScrim = new View(MovieDetailActivity.this);
            bottomScrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00000000, 0x22000000, 0x7A000000, 0xD6000000, 0xFF000000}));
            FrameLayout.LayoutParams bsLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) (heroHeightPx * 0.68f));
            bsLp.gravity = Gravity.BOTTOM;
            heroFrame.addView(bottomScrim, bsLp);

            LinearLayout heroOverlay = new LinearLayout(MovieDetailActivity.this);
            heroOverlay.setOrientation(LinearLayout.VERTICAL);
            heroOverlay.setPadding(dp(20), 0, dp(20), dp(14));
            FrameLayout.LayoutParams ovLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ovLp.gravity = Gravity.BOTTOM;
            heroFrame.addView(heroOverlay, ovLp);

            ivLogo = new ImageView(MovieDetailActivity.this);
            ivLogo.setAdjustViewBounds(true);
            ivLogo.setScaleType(ImageView.ScaleType.FIT_START);
            ivLogo.setMaxWidth(dp(260));
            ivLogo.setMaxHeight(dp(104));
            ivLogo.setVisibility(View.GONE);
            LinearLayout.LayoutParams lgLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lgLp.bottomMargin = dp(12);
            heroOverlay.addView(ivLogo, lgLp);

            tvTitleFallback = new TextView(MovieDetailActivity.this);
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

            metaRow = new LinearLayout(MovieDetailActivity.this);
            metaRow.setOrientation(LinearLayout.HORIZONTAL);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            heroOverlay.addView(metaRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Stacked Full-Width CTAs (50dp, 8dp radius)
            LinearLayout ctaCol = new LinearLayout(MovieDetailActivity.this);
            ctaCol.setOrientation(LinearLayout.VERTICAL);
            ctaCol.setPadding(dp(20), dp(4), dp(20), 0);
            container.addView(ctaCol, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            btnPrimary = makeCtaButton(COLOR_PRIMARY_BTN, 0xFFC0C0C0);
            ImageView ivPlay = new ImageView(MovieDetailActivity.this);
            ivPlay.setImageResource(R.drawable.ic_play_filled_clean);
            ivPlay.setColorFilter(Color.BLACK);
            LinearLayout.LayoutParams piLp = new LinearLayout.LayoutParams(dp(18), dp(18));
            piLp.rightMargin = dp(10);
            btnPrimary.addView(ivPlay, piLp);

            tvPrimaryLabel = new TextView(MovieDetailActivity.this);
            tvPrimaryLabel.setTextColor(Color.BLACK);
            tvPrimaryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvPrimaryLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            btnPrimary.addView(tvPrimaryLabel);
            btnPrimary.setOnClickListener(v -> playMovie(false));

            LinearLayout.LayoutParams bpLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
            bpLp.bottomMargin = dp(12);
            ctaCol.addView(btnPrimary, bpLp);

            btnSecondary = makeCtaButton(COLOR_SECONDARY_BTN, 0xFF424242);
            ivSecondaryIcon = new ImageView(MovieDetailActivity.this);
            ivSecondaryIcon.setImageResource(R.drawable.ic_download_tray_clean);
            ivSecondaryIcon.setColorFilter(Color.WHITE);
            LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(dp(18), dp(18));
            siLp.rightMargin = dp(10);
            btnSecondary.addView(ivSecondaryIcon, siLp);

            tvSecondaryLabel = new TextView(MovieDetailActivity.this);
            tvSecondaryLabel.setTextColor(Color.WHITE);
            tvSecondaryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvSecondaryLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            btnSecondary.addView(tvSecondaryLabel);
            btnSecondary.setOnClickListener(v -> handleDownloadClick());

            ctaCol.addView(btnSecondary, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

            // Left-aligned Action Strip
            LinearLayout actionStrip = new LinearLayout(MovieDetailActivity.this);
            actionStrip.setOrientation(LinearLayout.HORIZONTAL);
            actionStrip.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            actionStrip.setPadding(dp(16), dp(18), dp(20), dp(16));
            container.addView(actionStrip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            ivFavIcon = new ImageView(MovieDetailActivity.this);
            tvFavLabel = new TextView(MovieDetailActivity.this);
            LinearLayout btnFav = makeActionStripItem(ivFavIcon, tvFavLabel, R.drawable.ic_add_clean, "Minha lista");
            btnFav.setOnClickListener(v -> toggleFavorite());
            actionStrip.addView(btnFav);

            ivLikeIcon = new ImageView(MovieDetailActivity.this);
            tvLikeLabel = new TextView(MovieDetailActivity.this);
            LinearLayout btnLike = makeActionStripItem(ivLikeIcon, tvLikeLabel, R.drawable.ic_thumb_up_outline_clean, "Avaliar");
            btnLike.setOnClickListener(v -> toggleLiked());
            actionStrip.addView(btnLike);

            ImageView ivTr = new ImageView(MovieDetailActivity.this);
            TextView tvTr = new TextView(MovieDetailActivity.this);
            btnTrailer = makeActionStripItem(ivTr, tvTr, R.drawable.ic_clapperboard_clean, "Trailer");
            btnTrailer.setVisibility(View.GONE);
            btnTrailer.setOnClickListener(v -> openTrailer());
            actionStrip.addView(btnTrailer);



            // Synopsis
            tvSynopsis = new TextView(MovieDetailActivity.this);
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

            // Genres
            tvGenres = new TextView(MovieDetailActivity.this);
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
            String bgUrl = "";
            if (heroArt != null && heroArt.isTextless && heroArt.artworkUrl != null && !heroArt.artworkUrl.isEmpty()) {
                bgUrl = heroArt.artworkUrl;
            } else if (richDetails != null && !richDetails.backdropUrl.isEmpty()) {
                bgUrl = richDetails.backdropUrl;
            } else if (tmdbEntry != null && tmdbEntry.backdrop != null && !tmdbEntry.backdrop.isEmpty()) {
                bgUrl = tmdbEntry.backdrop;
            } else if (tmdbEntry != null && tmdbEntry.poster != null && !tmdbEntry.poster.isEmpty()) {
                bgUrl = tmdbEntry.poster;
            } else if (movieLogo != null && !movieLogo.isEmpty()) {
                bgUrl = movieLogo;
            }
            if (!bgUrl.isEmpty() && !bgUrl.equals(lastBackdropUrl)) {
                lastBackdropUrl = bgUrl;
                ImageLoader.get(MovieDetailActivity.this).loadHero(bgUrl, ivHero);
            }

            tvTitleFallback.setText(cleanDisplayName(movieTitle));
            String logoUrl = (heroArt != null && heroArt.logoUrl != null) ? heroArt.logoUrl : "";
            if (!logoUrl.isEmpty()) {
                if (!logoUrl.equals(lastLogoUrl)) {
                    lastLogoUrl = logoUrl;
                    ImageLoader.get(MovieDetailActivity.this).loadLogo(logoUrl, ivLogo, bmp -> {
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

            // Strictly real metadata only — ZERO fake AD/4K/Dolby badges
            metaRow.removeAllViews();
            if (richDetails != null && !richDetails.certification.isEmpty()) {
                TextView certBox = makeCertBox(richDetails.certification, 22, 11);
                LinearLayout.LayoutParams cLp = (LinearLayout.LayoutParams) certBox.getLayoutParams();
                cLp.rightMargin = dp(10);
                metaRow.addView(certBox, cLp);
            }
            if (richDetails != null && richDetails.runtimeMin > 0) {
                addMetaText(metaRow, formatDuration(richDetails.runtimeMin), 0xFFE0E0E0);
            } else if (tmdbEntry != null && tmdbEntry.runtime != null && !tmdbEntry.runtime.isEmpty()) {
                addMetaText(metaRow, tmdbEntry.runtime, 0xFFE0E0E0);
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

            boolean hasTrailer = richDetails != null && !richDetails.trailerYoutubeKey.isEmpty();
            btnTrailer.setVisibility(hasTrailer ? View.VISIBLE : View.GONE);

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

            if (richDetails != null && !richDetails.genres.isEmpty()) {
                StringBuilder gsb = new StringBuilder();
                for (int i = 0; i < richDetails.genres.size(); i++) {
                    if (i > 0) gsb.append("   ");
                    gsb.append(richDetails.genres.get(i));
                }
                tvGenres.setText(gsb.toString());
                tvGenres.setVisibility(View.VISIBLE);
            } else if (movieGroup != null && !movieGroup.trim().isEmpty()) {
                tvGenres.setText(movieGroup.trim());
                tvGenres.setVisibility(View.VISIBLE);
            } else {
                tvGenres.setVisibility(View.GONE);
            }

            bindDynamicStates();
        }

        void bindDynamicStates() {
            boolean isOffline = currentDownload != null
                    && currentDownload.status == CatalogDb.DownloadRecord.STATUS_COMPLETED;
            boolean hasResume = savedProgressMs > 10_000L;
            long mins = Math.max(1L, savedProgressMs / 60_000L);

            // Preserve "Continuar offline (X min)" when both offline and watched!
            if (isOffline && hasResume) {
                tvPrimaryLabel.setText("Continuar offline (" + mins + " min)");
            } else if (isOffline) {
                tvPrimaryLabel.setText("Assistir offline");
            } else if (hasResume) {
                tvPrimaryLabel.setText("Continuar (" + mins + " min)");
            } else {
                tvPrimaryLabel.setText("Assistir");
            }

            // Secondary CTA (Download live status)
            if (currentDownload == null) {
                ivSecondaryIcon.setImageResource(R.drawable.ic_download_tray_clean);
                ivSecondaryIcon.setColorFilter(Color.WHITE);
                tvSecondaryLabel.setText("Download");
                tvSecondaryLabel.setTextColor(Color.WHITE);
            } else if (currentDownload.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
                ivSecondaryIcon.setImageResource(R.drawable.ic_check_clean);
                ivSecondaryIcon.setColorFilter(accentColor);
                tvSecondaryLabel.setText("Baixado");
                tvSecondaryLabel.setTextColor(accentColor);
            } else if (currentDownload.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
                ivSecondaryIcon.setImageResource(R.drawable.ic_download_tray_clean);
                ivSecondaryIcon.setColorFilter(accentColor);
                tvSecondaryLabel.setText("Baixando " + currentDownload.getPercent() + "%");
                tvSecondaryLabel.setTextColor(accentColor);
            } else if (currentDownload.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
                int qPos = DownloadManagerHelper.get(MovieDetailActivity.this).getQueuePosition(movieUrl);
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

            ivFavIcon.setImageResource(isFavorite ? R.drawable.ic_check_clean : R.drawable.ic_add_clean);
            ivFavIcon.setColorFilter(isFavorite ? accentColor : Color.WHITE);
            tvFavLabel.setTextColor(isFavorite ? accentColor : Color.WHITE);

            ivLikeIcon.setImageResource(isLiked ? R.drawable.ic_thumb_up_filled_clean : R.drawable.ic_thumb_up_outline_clean);
            ivLikeIcon.setColorFilter(isLiked ? accentColor : Color.WHITE);
            tvLikeLabel.setTextColor(isLiked ? accentColor : Color.WHITE);
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 1: TABS ("Você também pode gostar" | "Detalhes")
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
        final TextView[] tabTexts = new TextView[2];
        final View[] tabLines = new View[2];
        final String[] labels = {"Você também pode gostar", "Detalhes"};

        TabsVH(View itemRoot) {
            super(itemRoot);
            LinearLayout wrap = (LinearLayout) itemRoot;

            HorizontalScrollView hsv = new HorizontalScrollView(MovieDetailActivity.this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);

            LinearLayout bar = new LinearLayout(MovieDetailActivity.this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setPadding(dp(20), 0, dp(20), 0);

            for (int i = 0; i < 2; i++) {
                final int tabIdx = i;
                LinearLayout tab = new LinearLayout(MovieDetailActivity.this);
                tab.setOrientation(LinearLayout.VERTICAL);
                tab.setGravity(Gravity.CENTER_HORIZONTAL);
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i == 0) tLp.rightMargin = dp(24);
                tab.setOnClickListener(c -> {
                    if (activeTab != tabIdx) {
                        activeTab = tabIdx;
                        rebuildRows();
                    }
                });

                TextView tv = new TextView(MovieDetailActivity.this);
                tv.setText(labels[i]);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                tv.setPadding(0, dp(10), 0, dp(10));
                tab.addView(tv);
                tabTexts[i] = tv;

                View line = new View(MovieDetailActivity.this);
                tab.addView(line, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
                tabLines[i] = line;

                bar.addView(tab, tLp);
            }

            hsv.addView(bar);
            wrap.addView(hsv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            View hairline = new View(MovieDetailActivity.this);
            hairline.setBackgroundColor(COLOR_HAIRLINE);
            wrap.addView(hairline, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        }

        void bind() {
            for (int i = 0; i < 2; i++) {
                boolean active = (i == activeTab);
                tabTexts[i].setTextColor(active ? Color.WHITE : 0xFFA8A8A8);
                tabTexts[i].setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
                tabLines[i].setBackgroundColor(active ? accentColor : Color.TRANSPARENT);
            }
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 2: SIMILAR 3-COLUMN POSTER ROW
    // -------------------------------------------------------------------------
    private View buildSimilarRowView() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(20), dp(12), dp(20), 0);
        row.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private final class SimilarRowVH extends RecyclerView.ViewHolder {
        final FrameLayout[] slots = new FrameLayout[3];
        final ImageView[] posters = new ImageView[3];
        final TextView[] titles = new TextView[3];

        SimilarRowVH(View itemRoot) {
            super(itemRoot);
            LinearLayout row = (LinearLayout) itemRoot;
            int screenW = getResources().getDisplayMetrics().widthPixels;
            int cardW = (screenW - dp(40) - dp(20)) / 3;
            int cardH = (int) (cardW * 1.48f);

            for (int i = 0; i < 3; i++) {
                FrameLayout card = new FrameLayout(MovieDetailActivity.this);
                card.setBackgroundColor(0xFF141414);
                card.setClipToOutline(true);
                card.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(6));
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, cardH, 1f);
                if (i < 2) lp.rightMargin = dp(10);
                row.addView(card, lp);

                ImageView iv = new ImageView(MovieDetailActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                card.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                TextView tv = new TextView(MovieDetailActivity.this);
                tv.setTextColor(0xFFE0E0E0);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                tv.setMaxLines(2);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setGravity(Gravity.CENTER);
                tv.setPadding(dp(6), dp(6), dp(6), dp(6));
                card.addView(tv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                slots[i] = card;
                posters[i] = iv;
                titles[i] = tv;
            }
        }

        void bind(List<CatalogDb.Item> triple) {
            for (int i = 0; i < 3; i++) {
                if (triple != null && i < triple.size()) {
                    final CatalogDb.Item it = triple.get(i);
                    slots[i].setVisibility(View.VISIBLE);
                    titles[i].setText(cleanDisplayName(it.name));
                    TmdbClient.loadCardPoster(MovieDetailActivity.this, 1, it.name, it.grp, it.logo, posters[i], null);
                    slots[i].setOnClickListener(v -> {
                        Intent intent = new Intent(MovieDetailActivity.this, MovieDetailActivity.class);
                        intent.putExtra("title", it.name != null ? it.name : "");
                        intent.putExtra("url", it.url != null ? it.url : "");
                        intent.putExtra("logo", it.logo != null ? it.logo : "");
                        intent.putExtra("group", it.grp != null ? it.grp : "");
                        startActivity(intent);
                    });
                } else {
                    slots[i].setVisibility(View.INVISIBLE);
                    slots[i].setOnClickListener(null);
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // VIEW HOLDER 3: DETAILS TAB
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
            String ov = (richDetails != null && !richDetails.overview.isEmpty())
                    ? richDetails.overview
                    : (tmdbEntry != null && tmdbEntry.overview != null ? tmdbEntry.overview : "");
            if (!ov.isEmpty()) addDetailBlock(col, "Sinopse", ov);

            if (richDetails != null && !richDetails.certification.isEmpty()) {
                String certLine = richDetails.certification
                        + (!richDetails.certificationDesc.isEmpty() ? (" — " + richDetails.certificationDesc) : "");
                addDetailBlock(col, "Classificação indicativa", certLine);
            }
            if (richDetails != null && richDetails.runtimeMin > 0) {
                addDetailBlock(col, "Duração", formatDuration(richDetails.runtimeMin));
            }
            if (richDetails != null && !richDetails.genres.isEmpty()) {
                addDetailBlock(col, "Gêneros", TextUtils.join(", ", richDetails.genres));
            }
            if (richDetails != null && !richDetails.cast.isEmpty()) {
                addDetailBlock(col, "Elenco principal", TextUtils.join(", ", richDetails.cast));
            } else if (tmdbEntry != null && tmdbEntry.castText != null && !tmdbEntry.castText.isEmpty()) {
                addDetailBlock(col, "Elenco", tmdbEntry.castText);
            }
            if (richDetails != null && !richDetails.directorOrCreator.isEmpty()) {
                addDetailBlock(col, "Direção", richDetails.directorOrCreator);
            }
            if (movieGroup != null && !movieGroup.trim().isEmpty()) {
                addDetailBlock(col, "Categoria", movieGroup.trim());
            }
        }
    }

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
