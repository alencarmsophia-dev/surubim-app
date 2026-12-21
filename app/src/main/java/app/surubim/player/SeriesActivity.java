package app.surubim.player;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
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
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Tela de Série (v2.3 Cinema Minimal):
 * - Hierarquia limpa: 1 único botão dourado (Assistir), abas com linha minimalista e seletor de temporada discreto
 * - Cortina breve de entrada para esconder qualquer carregamento da API
 */
public class SeriesActivity extends AppCompatActivity implements DownloadManagerHelper.Listener {
    private static final Pattern EP_PREFIX_RE = Pattern.compile("(?i)^.*?(?:s\\d{1,2}\\s*e\\d{1,3}|t\\d{1,2}\\s*e\\d{1,3})\\s*[-–:\\s]*");
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");

    private final List<CatalogDb.Item> allEpisodes = new ArrayList<>();
    private final List<CatalogDb.Item> shownEpisodes = new ArrayList<>();
    private final Map<String, Long> progressMap = new HashMap<>();
    private final Map<String, CatalogDb.DownloadRecord> dlMap = new HashMap<>();

    private String seriesName = "Série", seriesLogo = "", seriesGroup = "", lastWatchedUrl = "", tmdbYear = "", tmdbRating = "";
    private int selectedSeason = 1;

    private FrameLayout entryCurtain;
    private ImageView ivBackdrop, ivPoster, ivFavIcon;
    private LinearLayout seasonRow, paneEpisodes, paneDetails, paneSimilar;
    private TextView tvMeta, tvPlayPrimary, tvFavLabel, tvDetailOverview, tvDetailCast, tvDetailExtra;
    private TextView tabEpTxt, tabDetTxt, tabSimTxt;
    private View tabEpLine, tabDetLine, tabSimLine;
    private GridLayout similarGrid;
    private EpAdapter adapter;
    private boolean similarLoaded = false, curtainHidden = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFormat(PixelFormat.RGBA_8888);
        String sn = getIntent().getStringExtra("series_name");
        if (sn != null && !sn.isEmpty()) seriesName = sn;
        String lg = getIntent().getStringExtra("logo");
        if (lg != null) seriesLogo = lg;

        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(Color.parseColor("#07090E"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // Hero Backdrop HD
        FrameLayout hero = new FrameLayout(this);
        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setBackgroundColor(Color.parseColor("#0E1320"));
        hero.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(235)));

        View topFade = new View(this);
        topFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#9907090E"), Color.TRANSPARENT}));
        hero.addView(topFade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(80), Gravity.TOP));

        View botFade = new View(this);
        botFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.parseColor("#CC07090E"), Color.parseColor("#FF07090E")}));
        hero.addView(botFade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(170), Gravity.BOTTOM));

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_glass_btn);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams bblp = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.START);
        bblp.setMargins(dp(16), dp(14), 0, 0);
        hero.addView(btnBack, bblp);

        LinearLayout heroRow = new LinearLayout(this);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);
        heroRow.setGravity(Gravity.BOTTOM);
        heroRow.setPadding(dp(16), dp(58), dp(16), dp(10));

        FrameLayout posterBox = new FrameLayout(this);
        posterBox.setBackgroundResource(R.drawable.bg_poster_card);
        posterBox.setClipToOutline(true);
        ivPoster = new ImageView(this);
        ivPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivPoster.setBackgroundColor(Color.parseColor("#111622"));
        posterBox.addView(ivPoster, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(88), dp(132));
        plp.rightMargin = dp(14);
        heroRow.addView(posterBox, plp);

        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);

        TextView kicker = new TextView(this);
        kicker.setText("SÉRIE");
        kicker.setTextColor(Color.parseColor(ProfileManager.isKidsMode(this) ? "#38BDF8" : "#D9A441"));
        kicker.setTextSize(10);
        kicker.setLetterSpacing(0.18f);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        infoCol.addView(kicker);

        TextView title = new TextView(this);
        title.setText(seriesName);
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, dp(2), 0, dp(4));
        infoCol.addView(title);

        tvMeta = new TextView(this);
        tvMeta.setText("");
        tvMeta.setTextColor(Color.parseColor("#A7B1C4"));
        tvMeta.setTextSize(12);
        infoCol.addView(tvMeta);

        // 1 ÚNICO CTA dourado + botão Lista discreto
        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        arlp.topMargin = dp(10);

        LinearLayout btnPlay = new LinearLayout(this);
        btnPlay.setOrientation(LinearLayout.HORIZONTAL);
        btnPlay.setGravity(Gravity.CENTER);
        btnPlay.setBackgroundResource(R.drawable.bg_gold_pill);
        btnPlay.setPadding(dp(14), 0, dp(14), 0);
        btnPlay.setOnClickListener(v -> playPrimaryEpisode());
        ImageView icP = new ImageView(this);
        icP.setImageResource(R.drawable.ic_play_dark);
        btnPlay.addView(icP, new LinearLayout.LayoutParams(dp(14), dp(14)));
        tvPlayPrimary = new TextView(this);
        tvPlayPrimary.setText("Assistir");
        tvPlayPrimary.setTextColor(Color.parseColor("#120E08"));
        tvPlayPrimary.setTextSize(13.5f);
        tvPlayPrimary.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvPlayPrimary.setPadding(dp(6), 0, 0, 0);
        btnPlay.addView(tvPlayPrimary);
        LinearLayout.LayoutParams bplp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        bplp.rightMargin = dp(8);
        actRow.addView(btnPlay, bplp);

        LinearLayout btnFav = new LinearLayout(this);
        btnFav.setOrientation(LinearLayout.HORIZONTAL);
        btnFav.setGravity(Gravity.CENTER);
        btnFav.setBackgroundResource(R.drawable.bg_glass_btn);
        btnFav.setPadding(dp(14), 0, dp(14), 0);
        btnFav.setOnClickListener(v -> toggleFav());
        ivFavIcon = new ImageView(this);
        ivFavIcon.setImageResource(R.drawable.ic_plus);
        btnFav.addView(ivFavIcon, new LinearLayout.LayoutParams(dp(15), dp(15)));
        tvFavLabel = new TextView(this);
        tvFavLabel.setText("Lista");
        tvFavLabel.setTextColor(Color.WHITE);
        tvFavLabel.setTextSize(12.5f);
        tvFavLabel.setPadding(dp(6), 0, 0, 0);
        btnFav.addView(tvFavLabel);
        actRow.addView(btnFav, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageButton btnCast = new ImageButton(this);
        btnCast.setImageResource(R.drawable.ic_cast);
        btnCast.setColorFilter(Color.parseColor("#C7D0E0"), PorterDuff.Mode.SRC_IN);
        btnCast.setBackgroundResource(R.drawable.bg_glass_btn);
        btnCast.setScaleType(ImageView.ScaleType.CENTER);
        btnCast.setOnClickListener(v -> castPrimaryEpisode());
        LinearLayout.LayoutParams cslp = new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.MATCH_PARENT);
        cslp.leftMargin = dp(8);
        actRow.addView(btnCast, cslp);

        infoCol.addView(actRow, arlp);
        heroRow.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(heroRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        root.addView(hero);

        // Abas minimalistas com sublinhado fino (sem pílulas douradas competindo!)
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(16), dp(4), dp(16), 0);

        LinearLayout t1 = makeUnderlineTab("Episódios", true);
        tabEpTxt = (TextView) t1.getChildAt(0); tabEpLine = t1.getChildAt(1);
        t1.setOnClickListener(v -> switchSubTab(0));

        LinearLayout t2 = makeUnderlineTab("Detalhes", false);
        tabDetTxt = (TextView) t2.getChildAt(0); tabDetLine = t2.getChildAt(1);
        t2.setOnClickListener(v -> switchSubTab(1));

        LinearLayout t3 = makeUnderlineTab("Semelhantes", false);
        tabSimTxt = (TextView) t3.getChildAt(0); tabSimLine = t3.getChildAt(1);
        t3.setOnClickListener(v -> switchSubTab(2));

        tabBar.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabBar.addView(t2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabBar.addView(t3, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(tabBar);

        View tabSep = new View(this);
        tabSep.setBackgroundColor(Color.parseColor("#182032"));
        root.addView(tabSep, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        FrameLayout bodyWrap = new FrameLayout(this);

        // 1. Painel Episódios
        paneEpisodes = new LinearLayout(this);
        paneEpisodes.setOrientation(LinearLayout.VERTICAL);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setPadding(dp(16), dp(12), dp(16), dp(8));
        hsv.setClipToPadding(false);
        seasonRow = new LinearLayout(this);
        seasonRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(seasonRow);
        paneEpisodes.addView(hsv);

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setPadding(dp(16), dp(2), dp(16), dp(20));
        rv.setClipToPadding(false);
        adapter = new EpAdapter();
        rv.setAdapter(adapter);
        paneEpisodes.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        bodyWrap.addView(paneEpisodes, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Painel Detalhes
        ScrollView svDet = new ScrollView(this);
        paneDetails = new LinearLayout(this);
        paneDetails.setOrientation(LinearLayout.VERTICAL);
        paneDetails.setPadding(dp(18), dp(14), dp(18), dp(24));
        tvDetailOverview = new TextView(this);
        tvDetailOverview.setTextColor(Color.parseColor("#D5DCE8"));
        tvDetailOverview.setTextSize(14);
        tvDetailOverview.setLineSpacing(dp(5), 1f);
        paneDetails.addView(tvDetailOverview);

        tvDetailCast = new TextView(this);
        tvDetailCast.setTextColor(Color.parseColor("#8D97AB"));
        tvDetailCast.setTextSize(13);
        tvDetailCast.setPadding(0, dp(14), 0, 0);
        tvDetailCast.setVisibility(View.GONE);
        paneDetails.addView(tvDetailCast);

        tvDetailExtra = new TextView(this);
        tvDetailExtra.setTextColor(Color.parseColor("#6E788C"));
        tvDetailExtra.setTextSize(12);
        tvDetailExtra.setPadding(0, dp(12), 0, 0);
        paneDetails.addView(tvDetailExtra);
        svDet.addView(paneDetails);
        svDet.setVisibility(View.GONE);
        svDet.setTag("pane_det");
        bodyWrap.addView(svDet, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 3. Painel Semelhantes
        ScrollView svSim = new ScrollView(this);
        paneSimilar = new LinearLayout(this);
        paneSimilar.setOrientation(LinearLayout.VERTICAL);
        paneSimilar.setPadding(dp(16), dp(12), dp(16), dp(24));
        similarGrid = new GridLayout(this);
        similarGrid.setColumnCount(3);
        paneSimilar.addView(similarGrid);
        svSim.addView(paneSimilar);
        svSim.setVisibility(View.GONE);
        svSim.setTag("pane_sim");
        bodyWrap.addView(svSim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(bodyWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Cortina breve de entrada
        entryCurtain = buildCurtain();
        outer.addView(entryCurtain, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        handler.postDelayed(this::dismissCurtain, 950);

        setContentView(outer);

        TmdbClient.loadCardPoster(this, 2, seriesName, seriesLogo, ivPoster, null);
        TmdbClient.fetchDetails(this, 2, seriesName, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry == null) { dismissCurtain(); return; }
            String bg = (entry.backdrop != null && !entry.backdrop.isEmpty()) ? entry.backdrop : entry.poster;
            if (bg != null && !bg.isEmpty()) {
                ImageLoader.get(this).loadHeroWithCallback(bg, bmp -> {
                    if (!isFinishing() && !isDestroyed() && bmp != null) ivBackdrop.setImageBitmap(bmp);
                    dismissCurtain();
                });
            } else {
                dismissCurtain();
            }
            if (entry.overview != null && !entry.overview.trim().isEmpty()) {
                tvDetailOverview.setText(entry.overview.trim());
            } else {
                tvDetailOverview.setText("Sinopse indisponível para esta série.");
            }
            if (entry.castText != null && !entry.castText.trim().isEmpty()) {
                tvDetailCast.setText("Elenco: " + entry.castText.trim());
                tvDetailCast.setVisibility(View.VISIBLE);
            }
            updateMetaLine(entry.year, entry.rating);
        });
        loadEpisodesAsync();
    }

    private FrameLayout buildCurtain() {
        FrameLayout f = new FrameLayout(this);
        f.addView(new CinemaBackdropView(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ProgressBar pb = new ProgressBar(this);
        pb.getIndeterminateDrawable().setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
        f.addView(pb, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
        f.setClickable(true);
        return f;
    }

    private void dismissCurtain() {
        if (curtainHidden || entryCurtain == null) return;
        curtainHidden = true;
        entryCurtain.animate().alpha(0f).setDuration(260).withEndAction(() -> entryCurtain.setVisibility(View.GONE)).start();
    }

    private LinearLayout makeUnderlineTab(String label, boolean active) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(13);
        tv.setPadding(0, dp(10), 0, dp(10));
        col.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View line = new View(this);
        col.addView(line, new LinearLayout.LayoutParams(dp(34), dp(2)));
        styleUnderlineTab(tv, line, active);
        return col;
    }

    private void styleUnderlineTab(TextView tv, View line, boolean active) {
        tv.setTextColor(active ? Color.WHITE : Color.parseColor("#7D879C"));
        tv.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
        line.setBackgroundColor(active ? Color.parseColor(ProfileManager.isKidsMode(this) ? "#38BDF8" : "#D9A441") : Color.TRANSPARENT);
    }

    private void switchSubTab(int idx) {
        styleUnderlineTab(tabEpTxt, tabEpLine, idx == 0);
        styleUnderlineTab(tabDetTxt, tabDetLine, idx == 1);
        styleUnderlineTab(tabSimTxt, tabSimLine, idx == 2);
        paneEpisodes.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        View pDet = ((ViewGroup) paneEpisodes.getParent()).findViewWithTag("pane_det");
        View pSim = ((ViewGroup) paneEpisodes.getParent()).findViewWithTag("pane_sim");
        if (pDet != null) pDet.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        if (pSim != null) pSim.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
        if (idx == 2 && !similarLoaded) {
            similarLoaded = true;
            loadSimilarAsync();
        }
    }

    private void loadSimilarAsync() {
        new Thread(() -> {
            List<CatalogDb.Item> rawRel = KidsContentFilter.filterList(this, CatalogDb.get(this).getRelatedItems(2, seriesGroup, seriesName, 18));
            final List<CatalogDb.Item> rel = (rawRel.size() > 9) ? new java.util.ArrayList<>(rawRel.subList(0, 9)) : rawRel;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                similarGrid.removeAllViews();
                if (rel.isEmpty()) {
                    TextView empty = new TextView(this);
                    empty.setText("Nenhuma série semelhante encontrada.");
                    empty.setTextColor(Color.parseColor("#7D879C"));
                    empty.setTextSize(13);
                    paneSimilar.addView(empty);
                    return;
                }
                int screenW = getResources().getDisplayMetrics().widthPixels;
                int cardW = (screenW - dp(32) - dp(20)) / 3;
                int cardH = Math.round(cardW * 1.48f);
                for (CatalogDb.Item it : rel) {
                    FrameLayout card = new FrameLayout(this);
                    card.setBackgroundResource(R.drawable.bg_poster_card);
                    card.setClipToOutline(true);
                    ImageView iv = new ImageView(this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    card.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                    View sc = new View(this);
                    sc.setBackgroundResource(R.drawable.bg_poster_scrim);
                    card.addView(sc, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52), Gravity.BOTTOM));
                    TextView tv = new TextView(this);
                    tv.setText(it.name);
                    tv.setTextColor(Color.WHITE);
                    tv.setTextSize(10.5f);
                    tv.setMaxLines(2);
                    tv.setEllipsize(TextUtils.TruncateAt.END);
                    tv.setPadding(dp(6), 0, dp(6), dp(6));
                    card.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
                    TmdbClient.loadCardPoster(this, 2, it.name, it.logo, iv, null);
                    card.setOnClickListener(v -> {
                        Intent i = new Intent(this, SeriesActivity.class);
                        i.putExtra("series_name", it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
                        i.putExtra("logo", it.logo);
                        startActivity(i);
                    });
                    GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                    lp.width = cardW; lp.height = cardH;
                    lp.setMargins(dp(3), dp(4), dp(3), dp(4));
                    similarGrid.addView(card, lp);
                }
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        DownloadManagerHelper.get(this).addListener(this);
        if (!allEpisodes.isEmpty()) loadEpisodesAsync();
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
    }

    @Override
    public void onDownloadUpdated(CatalogDb.DownloadRecord record) {
        if (record == null || record.url == null) return;
        if (record.status < 0) dlMap.remove(record.url);
        else dlMap.put(record.url, record);
        adapter.notifyDataSetChanged();
    }

    private void updateMetaLine(String year, String rating) {
        if (year != null && !year.isEmpty()) tmdbYear = year;
        if (rating != null && !rating.isEmpty()) tmdbRating = rating;
        Set<Integer> seasons = new LinkedHashSet<>();
        for (CatalogDb.Item ep : allEpisodes) if (ep.season > 0) seasons.add(ep.season);
        StringBuilder sb = new StringBuilder();
        if (!tmdbYear.isEmpty()) sb.append(tmdbYear);
        if (!tmdbRating.isEmpty()) { if (sb.length() > 0) sb.append(" · "); sb.append("Nota ").append(tmdbRating); }
        if (seasons.size() > 0) { if (sb.length() > 0) sb.append(" · "); sb.append(seasons.size()).append(" temp."); }
        if (!allEpisodes.isEmpty()) { if (sb.length() > 0) sb.append(" · "); sb.append(allEpisodes.size()).append(" ep."); }
        if (sb.length() > 0) tvMeta.setText(sb.toString());
        String grpClean = cleanGroup(seriesGroup);
        tvDetailExtra.setText((grpClean.isEmpty() ? "" : ("Categoria: " + grpClean + "\n")) +
                seasons.size() + " temporada(s) · " + allEpisodes.size() + " episódio(s)");
    }

    private void loadEpisodesAsync() {
        new Thread(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.Item> list = db.getEpisodes(seriesName);
            Map<String, Long> prog = db.getProgressMapForSeries(seriesName);
            String lastUrl = db.getLastWatchedEpisodeUrl(seriesName);
            List<CatalogDb.DownloadRecord> dls = db.getAllDownloads();
            Map<String, CatalogDb.DownloadRecord> dm = new HashMap<>();
            for (CatalogDb.DownloadRecord r : dls) dm.put(r.url, r);

            CatalogDb.Item favProbe = new CatalogDb.Item();
            favProbe.type = 2; favProbe.name = seriesName; favProbe.seriesName = seriesName;
            favProbe.logo = seriesLogo;
            if (!list.isEmpty()) {
                favProbe.url = list.get(0).url;
                favProbe.grp = list.get(0).grp;
                seriesGroup = list.get(0).grp;
            }
            boolean isFav = db.isFavorite(favProbe);

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                allEpisodes.clear(); allEpisodes.addAll(list);
                progressMap.clear(); progressMap.putAll(prog);
                dlMap.clear(); dlMap.putAll(dm);
                lastWatchedUrl = lastUrl != null ? lastUrl : "";

                ivFavIcon.setImageResource(isFav ? R.drawable.ic_check : R.drawable.ic_plus);
                ivFavIcon.setColorFilter(isFav ? Color.parseColor("#D9A441") : Color.WHITE, PorterDuff.Mode.SRC_IN);
                tvFavLabel.setText(isFav ? "Na Lista" : "Lista");

                CatalogDb.Item resumeEp = findResumeEpisode();
                if (resumeEp != null) {
                    if (resumeEp.season > 0) selectedSeason = resumeEp.season;
                    tvPlayPrimary.setText(String.format("Continuar T%02dE%02d", Math.max(1, resumeEp.season), Math.max(1, resumeEp.episode)));
                } else if (!allEpisodes.isEmpty()) {
                    CatalogDb.Item first = allEpisodes.get(0);
                    selectedSeason = Math.max(1, first.season);
                    tvPlayPrimary.setText(String.format("Assistir T%02dE%02d", Math.max(1, first.season), Math.max(1, first.episode)));
                }
                updateMetaLine(null, null);
                renderSeasons();
                filterSeason(selectedSeason);
            });
        }).start();
    }

    private CatalogDb.Item findResumeEpisode() {
        if (!lastWatchedUrl.isEmpty()) {
            for (CatalogDb.Item ep : allEpisodes) {
                if (lastWatchedUrl.equals(ep.url)) return ep;
            }
        }
        return null;
    }

    private void playPrimaryEpisode() {
        CatalogDb.Item ep = findResumeEpisode();
        if (ep == null && !shownEpisodes.isEmpty()) ep = shownEpisodes.get(0);
        if (ep == null && !allEpisodes.isEmpty()) ep = allEpisodes.get(0);
        if (ep != null) launchEpisode(ep);
    }

    private void castPrimaryEpisode() {
        CatalogDb.Item ep = findResumeEpisode();
        if (ep == null && !shownEpisodes.isEmpty()) ep = shownEpisodes.get(0);
        if (ep == null && !allEpisodes.isEmpty()) ep = allEpisodes.get(0);
        if (ep != null) {
            String lbl = String.format("%s · T%02dE%02d", seriesName, Math.max(1, ep.season), Math.max(1, ep.episode));
            ExternalPlayerHelper.show(this, lbl, ep.url, 2, ep.grp, seriesLogo, seriesName);
        }
    }

    private void toggleFav() {
        new Thread(() -> {
            CatalogDb.Item tmp = new CatalogDb.Item();
            tmp.type = 2; tmp.name = seriesName; tmp.seriesName = seriesName;
            tmp.logo = seriesLogo; tmp.grp = seriesGroup;
            tmp.url = allEpisodes.isEmpty() ? "" : allEpisodes.get(0).url;
            boolean nowFav = CatalogDb.get(this).toggleFavorite(tmp);
            CloudSyncHelper.pushAsync(this);
            runOnUiThread(() -> {
                ivFavIcon.setImageResource(nowFav ? R.drawable.ic_check : R.drawable.ic_plus);
                ivFavIcon.setColorFilter(nowFav ? Color.parseColor("#D9A441") : Color.WHITE, PorterDuff.Mode.SRC_IN);
                tvFavLabel.setText(nowFav ? "Na Lista" : "Lista");
                Toast.makeText(this, nowFav ? "Série salva na Minha Lista" : "Removida da Minha Lista", Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    // Seletor de temporada discreto (chip sutil com contorno fino — não compete com o CTA dourado!)
    private void renderSeasons() {
        seasonRow.removeAllViews();
        Set<Integer> seasons = new LinkedHashSet<>();
        for (CatalogDb.Item ep : allEpisodes) seasons.add(Math.max(1, ep.season));
        for (final int s : seasons) {
            TextView chip = new TextView(this);
            chip.setText("Temporada " + s);
            chip.setTextSize(12);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(14), dp(6), dp(14), dp(6));
            boolean active = (s == selectedSeason);
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(8));
            gd.setColor(active ? Color.parseColor("#1C2333") : Color.TRANSPARENT);
            gd.setStroke(dp(1), active ? Color.parseColor("#66D9A441") : Color.parseColor("#222B3F"));
            chip.setBackground(gd);
            chip.setTextColor(active ? Color.parseColor("#F5F7FA") : Color.parseColor("#7D879C"));
            chip.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
            chip.setOnClickListener(v -> { selectedSeason = s; renderSeasons(); filterSeason(s); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            seasonRow.addView(chip, lp);
        }
    }

    private void filterSeason(int season) {
        shownEpisodes.clear();
        for (CatalogDb.Item ep : allEpisodes) {
            if (Math.max(1, ep.season) == season) shownEpisodes.add(ep);
        }
        adapter.notifyDataSetChanged();
    }

    private void launchEpisode(CatalogDb.Item ep) {
        String localUri = DownloadManagerHelper.get(this).getCompletedPlayableUri(ep.url);
        String prefix = (ep.season > 0 && ep.episode > 0) ? String.format("T%02d · E%02d — ", ep.season, ep.episode) : "";
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", prefix + cleanEpTitle(ep));
        i.putExtra("url", localUri != null ? localUri : ep.url);
        i.putExtra("type", 2);
        i.putExtra("group", ep.grp);
        i.putExtra("logo", seriesLogo);
        i.putExtra("series_name", seriesName);
        startActivity(i);
    }

    private void onEpisodeDownloadClick(CatalogDb.Item ep) {
        DownloadManagerHelper dm = DownloadManagerHelper.get(this);
        CatalogDb.DownloadRecord cur = dlMap.get(ep.url);
        String epLabel = String.format("%s · T%02dE%02d", seriesName, Math.max(1, ep.season), Math.max(1, ep.episode));
        if (cur != null && (cur.status == CatalogDb.DownloadRecord.STATUS_QUEUED || cur.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING)) {
            new AlertDialog.Builder(this)
                    .setTitle("Cancelar download?")
                    .setMessage("Deseja cancelar o download de " + epLabel + "?")
                    .setPositiveButton("Cancelar", (d, w) -> dm.cancelOrDelete(ep.url))
                    .setNegativeButton("Manter", null).show();
            return;
        }
        if (cur != null && cur.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
            new AlertDialog.Builder(this)
                    .setTitle("Episódio baixado")
                    .setMessage(epLabel + " (" + DownloadManagerHelper.formatBytes(cur.bytesDone) + ") está pronto offline.")
                    .setPositiveButton("Assistir offline", (d, w) -> launchEpisode(ep))
                    .setNeutralButton("Remover", (d, w) -> dm.cancelOrDelete(ep.url))
                    .setNegativeButton("Fechar", null).show();
            return;
        }
        if (dm.isHlsStream(ep.url)) {
            Toast.makeText(this, "Este episódio não suporta download direto.", Toast.LENGTH_SHORT).show();
            return;
        }
        DownloadManagerHelper.ensureNotificationPermission(this);
        dm.enqueue(2, epLabel, ep.url, seriesLogo, ep.grp, seriesName, ep.season, ep.episode);
        int qPos = dm.getQueuePosition(ep.url);
        String msg = qPos > 0
                ? (epLabel + " na fila (#" + qPos + ") — acompanhe em Downloads")
                : ("Baixando " + epLabel + " — acompanhe em Downloads");
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private String cleanEpTitle(CatalogDb.Item ep) {
        String n = ep.name == null ? "" : ep.name.trim();
        String c = EP_PREFIX_RE.matcher(n).replaceFirst("").trim();
        if (c.isEmpty() || c.equalsIgnoreCase(seriesName)) return "Episódio " + Math.max(1, ep.episode);
        return c;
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

    // Linhas minimalistas de episódio (sem caixas pesadas repetitivas)
    private class EpAdapter extends RecyclerView.Adapter<EpAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            ImageView ivPlay, ivDl;
            TextView tvNum, tvTitle, tvSub, tvDlPct;
            FrameLayout castBtn, dlBtn;
            VH(View v, ImageView ivPlay, TextView tvNum, TextView tvTitle, TextView tvSub, FrameLayout castBtn, FrameLayout dlBtn, ImageView ivDl, TextView tvDlPct) {
                super(v);
                this.ivPlay = ivPlay; this.tvNum = tvNum; this.tvTitle = tvTitle; this.tvSub = tvSub;
                this.castBtn = castBtn; this.dlBtn = dlBtn; this.ivDl = ivDl; this.tvDlPct = tvDlPct;
            }
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout wrap = new LinearLayout(SeriesActivity.this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout row = new LinearLayout(SeriesActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(2), dp(13), dp(2), dp(13));

            ImageView ivPlay = new ImageView(SeriesActivity.this);
            ivPlay.setImageResource(R.drawable.ic_play_circle);
            LinearLayout.LayoutParams iplp = new LinearLayout.LayoutParams(dp(30), dp(30));
            iplp.rightMargin = dp(12);
            row.addView(ivPlay, iplp);

            LinearLayout col = new LinearLayout(SeriesActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);

            LinearLayout topLine = new LinearLayout(SeriesActivity.this);
            topLine.setOrientation(LinearLayout.HORIZONTAL);
            topLine.setGravity(Gravity.CENTER_VERTICAL);

            TextView tvNum = new TextView(SeriesActivity.this);
            tvNum.setTextColor(Color.parseColor(ProfileManager.isKidsMode(SeriesActivity.this) ? "#38BDF8" : "#D9A441"));
            tvNum.setTextSize(11.5f);
            tvNum.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tvNum.setPadding(0, 0, dp(8), 0);
            topLine.addView(tvNum);

            TextView tvTitle = new TextView(SeriesActivity.this);
            tvTitle.setTextColor(Color.WHITE);
            tvTitle.setTextSize(14);
            tvTitle.setMaxLines(1);
            tvTitle.setEllipsize(TextUtils.TruncateAt.END);
            topLine.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            col.addView(topLine);

            TextView tvSub = new TextView(SeriesActivity.this);
            tvSub.setTextColor(Color.parseColor("#8D97AB"));
            tvSub.setTextSize(11.5f);
            tvSub.setPadding(0, dp(3), 0, 0);
            tvSub.setVisibility(View.GONE);
            col.addView(tvSub);

            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            FrameLayout castBtn = new FrameLayout(SeriesActivity.this);
            ImageView ivEpCast = new ImageView(SeriesActivity.this);
            ivEpCast.setImageResource(R.drawable.ic_cast);
            ivEpCast.setColorFilter(Color.parseColor("#7D879C"), PorterDuff.Mode.SRC_IN);
            castBtn.addView(ivEpCast, new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER));
            LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(dp(34), dp(34));
            cbLp.leftMargin = dp(6);
            row.addView(castBtn, cbLp);

            FrameLayout dlBtn = new FrameLayout(SeriesActivity.this);
            ImageView ivDl = new ImageView(SeriesActivity.this);
            ivDl.setImageResource(R.drawable.ic_download);
            dlBtn.addView(ivDl, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
            TextView tvDlPct = new TextView(SeriesActivity.this);
            tvDlPct.setTextColor(Color.parseColor("#D9A441"));
            tvDlPct.setTextSize(10.5f);
            tvDlPct.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tvDlPct.setGravity(Gravity.CENTER);
            tvDlPct.setVisibility(View.GONE);
            dlBtn.addView(tvDlPct, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            LinearLayout.LayoutParams dlb = new LinearLayout.LayoutParams(dp(34), dp(34));
            dlb.leftMargin = dp(4);
            row.addView(dlBtn, dlb);

            wrap.addView(row);
            View sep = new View(SeriesActivity.this);
            sep.setBackgroundColor(Color.parseColor("#141B29"));
            wrap.addView(sep, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

            return new VH(wrap, ivPlay, tvNum, tvTitle, tvSub, castBtn, dlBtn, ivDl, tvDlPct);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            CatalogDb.Item ep = shownEpisodes.get(position);
            h.tvNum.setText(String.format("E%02d", Math.max(1, ep.episode)));
            h.tvTitle.setText(cleanEpTitle(ep));

            Long pos = progressMap.get(ep.url);
            CatalogDb.DownloadRecord dl = dlMap.get(ep.url);
            boolean offline = dl != null && dl.status == CatalogDb.DownloadRecord.STATUS_COMPLETED;

            StringBuilder sub = new StringBuilder();
            if (pos != null && pos > 10000) sub.append("Continuar de ").append(pos / 60000).append(" min");
            if (offline) {
                if (sub.length() > 0) sub.append("  ·  ");
                sub.append("Disponível offline");
            }
            if (sub.length() > 0) {
                h.tvSub.setText(sub.toString());
                h.tvSub.setTextColor(offline ? Color.parseColor("#D9A441") : Color.parseColor("#8D97AB"));
                h.tvSub.setVisibility(View.VISIBLE);
            } else {
                h.tvSub.setVisibility(View.GONE);
            }

            h.ivPlay.setColorFilter((pos != null && pos > 10000) ? Color.parseColor("#D9A441") : Color.parseColor("#9AA4B8"), PorterDuff.Mode.SRC_IN);

            if (dl != null && dl.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
                h.ivDl.setVisibility(View.GONE); h.tvDlPct.setVisibility(View.VISIBLE); h.tvDlPct.setText(dl.getPercent() + "%");
            } else if (dl != null && dl.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
                h.ivDl.setVisibility(View.GONE); h.tvDlPct.setVisibility(View.VISIBLE); h.tvDlPct.setText("...");
            } else if (offline) {
                h.tvDlPct.setVisibility(View.GONE); h.ivDl.setVisibility(View.VISIBLE);
                h.ivDl.setImageResource(R.drawable.ic_check);
                h.ivDl.setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
            } else {
                h.tvDlPct.setVisibility(View.GONE); h.ivDl.setVisibility(View.VISIBLE);
                h.ivDl.setImageResource(R.drawable.ic_download);
                h.ivDl.setColorFilter(Color.parseColor("#8D97AB"), PorterDuff.Mode.SRC_IN);
            }

            h.itemView.setOnClickListener(v -> launchEpisode(ep));
            h.itemView.setOnLongClickListener(v -> {
                String lbl = String.format("%s · T%02dE%02d", seriesName, Math.max(1, ep.season), Math.max(1, ep.episode));
                ExternalPlayerHelper.show(SeriesActivity.this, lbl, ep.url, 2, ep.grp, seriesLogo, seriesName);
                return true;
            });
            h.castBtn.setOnClickListener(v -> {
                String lbl = String.format("%s · T%02dE%02d", seriesName, Math.max(1, ep.season), Math.max(1, ep.episode));
                ExternalPlayerHelper.show(SeriesActivity.this, lbl, ep.url, 2, ep.grp, seriesLogo, seriesName);
            });
            h.dlBtn.setOnClickListener(v -> onEpisodeDownloadClick(ep));
        }

        @Override
        public int getItemCount() { return shownEpisodes.size(); }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
