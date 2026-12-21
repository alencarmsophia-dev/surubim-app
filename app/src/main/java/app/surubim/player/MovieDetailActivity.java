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
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Tela de Detalhes de Filme (v2.3 Cinema Minimal):
 * - Hierarquia limpa: 1 único CTA dourado (Assistir) + ações secundárias sutis + abas com linha minimalista
 * - Cortina breve de entrada para o usuário nunca ver a API carregando
 */
public class MovieDetailActivity extends AppCompatActivity implements DownloadManagerHelper.Listener {
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");

    private String movieTitle = "Filme", movieUrl = "", movieLogo = "", movieGroup = "";
    private FrameLayout entryCurtain;
    private ImageView ivBackdrop, ivPoster, ivDlIcon, ivFavIcon;
    private TextView tvMeta, tvOverview, tvCast, tvInfoGroup, tvPlayLabel, tvDlLabel, tvFavLabel, tvRestart;
    private TextView tabSobreTxt, tabSimTxt;
    private View tabSobreLine, tabSimLine;
    private LinearLayout paneSobre, paneSimilar;
    private GridLayout similarGrid;
    private boolean similarLoaded = false, curtainHidden = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFormat(PixelFormat.RGBA_8888);
        String t = getIntent().getStringExtra("title");
        if (t != null && !t.isEmpty()) movieTitle = t;
        movieUrl = getIntent().getStringExtra("url");
        movieLogo = getIntent().getStringExtra("logo");
        movieGroup = getIntent().getStringExtra("group");
        if (movieUrl == null || movieUrl.isEmpty()) { finish(); return; }

        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(Color.parseColor("#07090E"));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        sv.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Hero HD Backdrop
        FrameLayout hero = new FrameLayout(this);
        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setBackgroundColor(Color.parseColor("#0E1320"));
        hero.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(290)));

        View topFade = new View(this);
        topFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#9907090E"), Color.TRANSPARENT}));
        hero.addView(topFade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(90), Gravity.TOP));

        View botFade = new View(this);
        botFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.parseColor("#BD07090E"), Color.parseColor("#FF07090E")}));
        hero.addView(botFade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(195), Gravity.BOTTOM));

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_glass_btn);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.START);
        blp.setMargins(dp(16), dp(16), 0, 0);
        hero.addView(btnBack, blp);

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.BOTTOM);
        headerRow.setPadding(dp(18), 0, dp(18), dp(8));

        FrameLayout posterBox = new FrameLayout(this);
        posterBox.setBackgroundResource(R.drawable.bg_poster_card);
        posterBox.setClipToOutline(true);
        ivPoster = new ImageView(this);
        ivPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivPoster.setBackgroundColor(Color.parseColor("#111622"));
        posterBox.addView(ivPoster, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(102), dp(152));
        plp.rightMargin = dp(16);
        headerRow.addView(posterBox, plp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView kicker = new TextView(this);
        String grpClean = cleanGroup(movieGroup);
        kicker.setText(grpClean.isEmpty() ? "FILME" : ("FILME  ·  " + grpClean.toUpperCase()));
        kicker.setTextColor(Color.parseColor(ProfileManager.isKidsMode(this) ? "#38BDF8" : "#D9A441"));
        kicker.setTextSize(10);
        kicker.setLetterSpacing(0.18f);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        kicker.setMaxLines(1);
        kicker.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(kicker);

        TextView title = new TextView(this);
        title.setText(movieTitle);
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, dp(4), 0, dp(6));
        titleCol.addView(title);

        tvMeta = new TextView(this);
        tvMeta.setText("");
        tvMeta.setTextColor(Color.parseColor("#A7B1C4"));
        tvMeta.setTextSize(12.5f);
        titleCol.addView(tvMeta);

        headerRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(headerRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        root.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(14), dp(18), dp(28));

        // 1 ÚNICO CTA Dourado principal (Assistir)
        LinearLayout btnPlay = new LinearLayout(this);
        btnPlay.setOrientation(LinearLayout.HORIZONTAL);
        btnPlay.setGravity(Gravity.CENTER);
        btnPlay.setBackgroundResource(R.drawable.bg_gold_pill);
        btnPlay.setOnClickListener(v -> launchPlayer());
        ImageView icPlay = new ImageView(this);
        icPlay.setImageResource(R.drawable.ic_play_dark);
        btnPlay.addView(icPlay, new LinearLayout.LayoutParams(dp(17), dp(17)));
        tvPlayLabel = new TextView(this);
        tvPlayLabel.setText("Assistir filme");
        tvPlayLabel.setTextColor(Color.parseColor("#120E08"));
        tvPlayLabel.setTextSize(14.5f);
        tvPlayLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvPlayLabel.setPadding(dp(8), 0, 0, 0);
        btnPlay.addView(tvPlayLabel);
        body.addView(btnPlay, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        // Botão discreto "Recomeçar do início" (só aparece quando o filme já tem progresso salvo)
        tvRestart = new TextView(this);
        tvRestart.setText("Recomeçar do início");
        tvRestart.setGravity(Gravity.CENTER);
        tvRestart.setTextColor(Color.parseColor("#9BA5B8"));
        tvRestart.setTextSize(12.5f);
        tvRestart.setPadding(0, dp(10), 0, dp(2));
        tvRestart.setVisibility(View.GONE);
        tvRestart.setOnClickListener(v -> launchPlayer(true));
        body.addView(tvRestart, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Ações secundárias minimalistas (ícone + rótulo leve, sem blocos pesados)
        LinearLayout secRow = new LinearLayout(this);
        secRow.setOrientation(LinearLayout.HORIZONTAL);
        secRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srlp.topMargin = dp(14);

        LinearLayout btnDl = new LinearLayout(this);
        btnDl.setOrientation(LinearLayout.VERTICAL);
        btnDl.setGravity(Gravity.CENTER);
        btnDl.setPadding(dp(20), dp(8), dp(20), dp(8));
        btnDl.setOnClickListener(v -> onDownloadClicked());
        ivDlIcon = new ImageView(this);
        ivDlIcon.setImageResource(R.drawable.ic_download);
        btnDl.addView(ivDlIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        tvDlLabel = new TextView(this);
        tvDlLabel.setText("Baixar");
        tvDlLabel.setTextColor(Color.parseColor("#C7D0E0"));
        tvDlLabel.setTextSize(11.5f);
        tvDlLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        tvDlLabel.setPadding(0, dp(5), 0, 0);
        btnDl.addView(tvDlLabel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        secRow.addView(btnDl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View vDiv = new View(this);
        vDiv.setBackgroundColor(Color.parseColor("#182032"));
        secRow.addView(vDiv, new LinearLayout.LayoutParams(dp(1), dp(28)));

        LinearLayout btnFav = new LinearLayout(this);
        btnFav.setOrientation(LinearLayout.VERTICAL);
        btnFav.setGravity(Gravity.CENTER);
        btnFav.setPadding(dp(20), dp(8), dp(20), dp(8));
        btnFav.setOnClickListener(v -> toggleFav());
        ivFavIcon = new ImageView(this);
        ivFavIcon.setImageResource(R.drawable.ic_plus);
        btnFav.addView(ivFavIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        tvFavLabel = new TextView(this);
        tvFavLabel.setText("Minha Lista");
        tvFavLabel.setTextColor(Color.parseColor("#C7D0E0"));
        tvFavLabel.setTextSize(11.5f);
        tvFavLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        tvFavLabel.setPadding(0, dp(5), 0, 0);
        btnFav.addView(tvFavLabel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        secRow.addView(btnFav, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View vDiv2 = new View(this);
        vDiv2.setBackgroundColor(Color.parseColor("#182032"));
        secRow.addView(vDiv2, new LinearLayout.LayoutParams(dp(1), dp(28)));

        LinearLayout btnCast = new LinearLayout(this);
        btnCast.setOrientation(LinearLayout.VERTICAL);
        btnCast.setGravity(Gravity.CENTER);
        btnCast.setPadding(dp(16), dp(8), dp(16), dp(8));
        btnCast.setOnClickListener(v -> ExternalPlayerHelper.show(this, movieTitle, movieUrl, 1, movieGroup, movieLogo, ""));
        ImageView icCast = new ImageView(this);
        icCast.setImageResource(R.drawable.ic_cast);
        icCast.setColorFilter(Color.parseColor("#C7D0E0"), PorterDuff.Mode.SRC_IN);
        btnCast.addView(icCast, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView tvCastLbl = new TextView(this);
        tvCastLbl.setText("Transmitir");
        tvCastLbl.setTextColor(Color.parseColor("#C7D0E0"));
        tvCastLbl.setTextSize(11.5f);
        tvCastLbl.setPadding(0, dp(5), 0, 0);
        tvCastLbl.setGravity(Gravity.CENTER_HORIZONTAL);
        btnCast.addView(tvCastLbl, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        secRow.addView(btnCast, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        body.addView(secRow, srlp);

        // Abas minimalistas com sublinhado fino dourado (sem pílulas grandes!)
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tblp.topMargin = dp(14);

        LinearLayout t1 = makeUnderlineTab("Sobre", true);
        tabSobreTxt = (TextView) t1.getChildAt(0);
        tabSobreLine = t1.getChildAt(1);
        t1.setOnClickListener(v -> switchSubTab(0));

        LinearLayout t2 = makeUnderlineTab("Semelhantes", false);
        tabSimTxt = (TextView) t2.getChildAt(0);
        tabSimLine = t2.getChildAt(1);
        t2.setOnClickListener(v -> switchSubTab(1));

        tabBar.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabBar.addView(t2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(tabBar, tblp);

        View tabSep = new View(this);
        tabSep.setBackgroundColor(Color.parseColor("#182032"));
        LinearLayout.LayoutParams tslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        tslp.bottomMargin = dp(16);
        body.addView(tabSep, tslp);

        // Painel Sobre
        paneSobre = new LinearLayout(this);
        paneSobre.setOrientation(LinearLayout.VERTICAL);

        tvOverview = new TextView(this);
        tvOverview.setTextColor(Color.parseColor("#D5DCE8"));
        tvOverview.setTextSize(14);
        tvOverview.setLineSpacing(dp(5), 1f);
        paneSobre.addView(tvOverview);

        tvCast = new TextView(this);
        tvCast.setTextColor(Color.parseColor("#8D97AB"));
        tvCast.setTextSize(13);
        tvCast.setLineSpacing(dp(3), 1f);
        tvCast.setPadding(0, dp(14), 0, 0);
        tvCast.setVisibility(View.GONE);
        paneSobre.addView(tvCast);

        tvInfoGroup = new TextView(this);
        tvInfoGroup.setTextColor(Color.parseColor("#6E788C"));
        tvInfoGroup.setTextSize(12);
        tvInfoGroup.setPadding(0, dp(12), 0, 0);
        if (!grpClean.isEmpty()) tvInfoGroup.setText("Categoria: " + grpClean);
        paneSobre.addView(tvInfoGroup);

        body.addView(paneSobre);

        // Painel Semelhantes
        paneSimilar = new LinearLayout(this);
        paneSimilar.setOrientation(LinearLayout.VERTICAL);
        paneSimilar.setVisibility(View.GONE);
        similarGrid = new GridLayout(this);
        similarGrid.setColumnCount(3);
        paneSimilar.addView(similarGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(paneSimilar);

        root.addView(body);
        outer.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Cortina breve de entrada (esconde completamente o carregamento da API)
        entryCurtain = buildCurtain();
        outer.addView(entryCurtain, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        handler.postDelayed(this::dismissCurtain, 950);

        setContentView(outer);

        TmdbClient.loadCardPoster(this, 1, movieTitle, movieLogo, ivPoster, null);
        TmdbClient.fetchDetails(this, 1, movieTitle, movieGroup, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry == null) {
                tvMeta.setText("Disponível para assistir");
                tvOverview.setText("Sinopse indisponível para este título.");
                dismissCurtain();
                return;
            }
            String bg = (entry.backdrop != null && !entry.backdrop.isEmpty()) ? entry.backdrop : entry.poster;
            if (bg != null && !bg.isEmpty()) {
                ImageLoader.get(this).loadHeroWithCallback(bg, bmp -> {
                    if (!isFinishing() && !isDestroyed() && bmp != null) ivBackdrop.setImageBitmap(bmp);
                    dismissCurtain();
                });
            } else {
                dismissCurtain();
            }
            StringBuilder meta = new StringBuilder();
            if (entry.year != null && !entry.year.isEmpty()) meta.append(entry.year);
            if (entry.rating != null && !entry.rating.isEmpty()) {
                if (meta.length() > 0) meta.append("  ·  ");
                meta.append("Nota ").append(entry.rating);
            }
            if (entry.runtime != null && !entry.runtime.isEmpty()) {
                if (meta.length() > 0) meta.append("  ·  ");
                meta.append(entry.runtime);
            }
            tvMeta.setText(meta.length() > 0 ? meta.toString() : "Disponível para assistir");
            if (entry.overview != null && !entry.overview.trim().isEmpty()) {
                tvOverview.setText(entry.overview.trim());
            } else {
                tvOverview.setText("Sinopse indisponível para este título.");
            }
            if (entry.castText != null && !entry.castText.trim().isEmpty()) {
                tvCast.setText("Elenco: " + entry.castText.trim());
                tvCast.setVisibility(View.VISIBLE);
            }
        });
        refreshStates();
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
        tv.setTextSize(13.5f);
        tv.setPadding(0, dp(10), 0, dp(10));
        col.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View line = new View(this);
        col.addView(line, new LinearLayout.LayoutParams(dp(36), dp(2)));
        styleUnderlineTab(tv, line, active);
        return col;
    }

    private void styleUnderlineTab(TextView tv, View line, boolean active) {
        tv.setTextColor(active ? Color.WHITE : Color.parseColor("#7D879C"));
        tv.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
        line.setBackgroundColor(active ? Color.parseColor(ProfileManager.isKidsMode(this) ? "#38BDF8" : "#D9A441") : Color.TRANSPARENT);
    }

    private void switchSubTab(int idx) {
        styleUnderlineTab(tabSobreTxt, tabSobreLine, idx == 0);
        styleUnderlineTab(tabSimTxt, tabSimLine, idx == 1);
        paneSobre.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        paneSimilar.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        if (idx == 1 && !similarLoaded) {
            similarLoaded = true;
            loadSimilarAsync();
        }
    }

    private void loadSimilarAsync() {
        AppExecutors.io(() -> {
            List<CatalogDb.Item> rawRel = KidsContentFilter.filterList(this, CatalogDb.get(this).getRelatedItems(1, movieGroup, movieUrl, 18));
            final List<CatalogDb.Item> rel = (rawRel.size() > 9) ? new java.util.ArrayList<>(rawRel.subList(0, 9)) : rawRel;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                similarGrid.removeAllViews();
                if (rel.isEmpty()) {
                    TextView empty = new TextView(this);
                    empty.setText("Nenhum título semelhante encontrado.");
                    empty.setTextColor(Color.parseColor("#7D879C"));
                    empty.setTextSize(13);
                    empty.setPadding(0, dp(12), 0, dp(12));
                    paneSimilar.addView(empty);
                    return;
                }
                int screenW = getResources().getDisplayMetrics().widthPixels;
                int cardW = (screenW - dp(36) - dp(20)) / 3;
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
                    TmdbClient.loadCardPoster(this, 1, it.name, it.logo, iv, null);
                    card.setOnClickListener(v -> {
                        Intent i = new Intent(this, MovieDetailActivity.class);
                        i.putExtra("title", it.name);
                        i.putExtra("url", it.url);
                        i.putExtra("logo", it.logo);
                        i.putExtra("group", it.grp);
                        startActivity(i);
                    });
                    GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                    lp.width = cardW; lp.height = cardH;
                    lp.setMargins(dp(3), dp(4), dp(3), dp(4));
                    similarGrid.addView(card, lp);
                }
            });
        });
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
    }

    @Override
    public void onDownloadUpdated(CatalogDb.DownloadRecord record) {
        if (record != null && movieUrl.equals(record.url)) applyDownloadUi(record);
    }

    private void refreshStates() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            long saved = db.getProgress(movieUrl);
            CatalogDb.Item tmp = new CatalogDb.Item();
            tmp.type = 1; tmp.name = movieTitle; tmp.url = movieUrl; tmp.logo = movieLogo; tmp.grp = movieGroup;
            boolean fav = db.isFavorite(tmp);
            CatalogDb.DownloadRecord dl = db.getDownload(movieUrl);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                boolean offlineReady = dl != null && dl.status == CatalogDb.DownloadRecord.STATUS_COMPLETED;
                if (saved > 10000) {
                    tvPlayLabel.setText(offlineReady ? ("Continuar offline (" + (saved / 60000) + " min)") : ("Continuar (" + (saved / 60000) + " min)"));
                    tvRestart.setVisibility(View.VISIBLE);
                } else {
                    tvPlayLabel.setText(offlineReady ? "Assistir offline" : "Assistir filme");
                    tvRestart.setVisibility(View.GONE);
                }
                ivFavIcon.setImageResource(fav ? R.drawable.ic_check : R.drawable.ic_plus);
                ivFavIcon.setColorFilter(fav ? Color.parseColor("#D9A441") : Color.parseColor("#C7D0E0"), PorterDuff.Mode.SRC_IN);
                tvFavLabel.setText(fav ? "Na Lista" : "Minha Lista");
                tvFavLabel.setTextColor(fav ? Color.parseColor("#D9A441") : Color.parseColor("#C7D0E0"));
                applyDownloadUi(dl);
            });
        });
    }

    private void applyDownloadUi(CatalogDb.DownloadRecord dl) {
        if (dl == null || dl.status < 0) {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(Color.parseColor("#C7D0E0"), PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Baixar");
            tvDlLabel.setTextColor(Color.parseColor("#C7D0E0"));
        } else if (dl.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Na fila");
            tvDlLabel.setTextColor(Color.parseColor("#D9A441"));
        } else if (dl.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING) {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
            int pct = dl.getPercent();
            tvDlLabel.setText(pct > 0 ? ("Baixando " + pct + "%") : "Baixando...");
            tvDlLabel.setTextColor(Color.parseColor("#D9A441"));
        } else if (dl.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
            ivDlIcon.setImageResource(R.drawable.ic_check);
            ivDlIcon.setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Baixado");
            tvDlLabel.setTextColor(Color.parseColor("#D9A441"));
            tvPlayLabel.setText("Assistir offline");
        } else {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(Color.parseColor("#E57373"), PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Tentar novamente");
            tvDlLabel.setTextColor(Color.parseColor("#E57373"));
        }
    }

    private void onDownloadClicked() {
        DownloadManagerHelper dm = DownloadManagerHelper.get(this);
        CatalogDb.DownloadRecord cur = CatalogDb.get(this).getDownload(movieUrl);
        if (cur != null && (cur.status == CatalogDb.DownloadRecord.STATUS_QUEUED || cur.status == CatalogDb.DownloadRecord.STATUS_DOWNLOADING)) {
            new AlertDialog.Builder(this)
                    .setTitle("Download em andamento")
                    .setMessage("Deseja cancelar o download de " + movieTitle + "?")
                    .setPositiveButton("Cancelar", (d, w) -> dm.cancelOrDelete(movieUrl))
                    .setNegativeButton("Manter", null).show();
            return;
        }
        if (cur != null && cur.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
            new AlertDialog.Builder(this)
                    .setTitle("Filme baixado")
                    .setMessage(movieTitle + " (" + DownloadManagerHelper.formatBytes(cur.bytesDone) + ") está pronto para assistir sem internet.")
                    .setPositiveButton("Assistir offline", (d, w) -> launchPlayer())
                    .setNeutralButton("Remover", (d, w) -> { dm.cancelOrDelete(movieUrl); refreshStates(); })
                    .setNegativeButton("Fechar", null).show();
            return;
        }
        if (dm.isHlsStream(movieUrl)) {
            Toast.makeText(this, "Este formato de transmissão não suporta download direto.", Toast.LENGTH_LONG).show();
            return;
        }
        DownloadManagerHelper.ensureNotificationPermission(this);
        dm.enqueue(1, movieTitle, movieUrl, movieLogo, movieGroup, "", 0, 0);
        int qPos = dm.getQueuePosition(movieUrl);
        String msg = qPos > 0
                ? ("Adicionado à fila (#" + qPos + ") — acompanhe em Downloads")
                : "Download iniciado — acompanhe em Downloads";
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void toggleFav() {
        AppExecutors.io(() -> {
            CatalogDb.Item tmp = new CatalogDb.Item();
            tmp.type = 1; tmp.name = movieTitle; tmp.url = movieUrl; tmp.logo = movieLogo; tmp.grp = movieGroup;
            boolean nowFav = CatalogDb.get(this).toggleFavorite(tmp);
            CloudSyncHelper.pushAsync(this);
            runOnUiThread(() -> {
                ivFavIcon.setImageResource(nowFav ? R.drawable.ic_check : R.drawable.ic_plus);
                ivFavIcon.setColorFilter(nowFav ? Color.parseColor("#D9A441") : Color.parseColor("#C7D0E0"), PorterDuff.Mode.SRC_IN);
                tvFavLabel.setText(nowFav ? "Na Lista" : "Minha Lista");
                tvFavLabel.setTextColor(nowFav ? Color.parseColor("#D9A441") : Color.parseColor("#C7D0E0"));
                Toast.makeText(this, nowFav ? "Salvo na Minha Lista" : "Removido da Minha Lista", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void launchPlayer() {
        launchPlayer(false);
    }

    private void launchPlayer(boolean restart) {
        String localUri = DownloadManagerHelper.get(this).getCompletedPlayableUri(movieUrl);
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", movieTitle);
        i.putExtra("url", localUri != null ? localUri : movieUrl);
        i.putExtra("type", 1);
        i.putExtra("group", movieGroup);
        i.putExtra("logo", movieLogo);
        if (restart) i.putExtra("start_from_zero", true);
        startActivity(i);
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

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
