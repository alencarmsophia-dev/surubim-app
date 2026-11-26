package app.surubim.player;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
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
 * Tela de Detalhes de Filme (v2.2 Cinema Pro):
 * - Backdrop HD (w1280) sem embaçamento + Poster + Metadados TMDb
 * - Botão Assistir / Continuar / Assistir Offline + Baixar + Minha Lista
 * - Abas internas: Sobre | Semelhantes
 */
public class MovieDetailActivity extends AppCompatActivity implements DownloadManagerHelper.Listener {
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");

    private String movieTitle = "Filme", movieUrl = "", movieLogo = "", movieGroup = "";
    private ImageView ivBackdrop, ivPoster, ivDlIcon, ivFavIcon;
    private ProgressBar pbPoster;
    private TextView tvMeta, tvOverview, tvCast, tvInfoGroup, tvPlayLabel, tvDlLabel, tvFavLabel;
    private TextView tabSobre, tabSimilar;
    private LinearLayout paneSobre, paneSimilar;
    private GridLayout similarGrid;
    private boolean similarLoaded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String t = getIntent().getStringExtra("title");
        if (t != null && !t.isEmpty()) movieTitle = t;
        movieUrl = getIntent().getStringExtra("url");
        movieLogo = getIntent().getStringExtra("logo");
        movieGroup = getIntent().getStringExtra("group");
        if (movieUrl == null || movieUrl.isEmpty()) { finish(); return; }

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#07090E"));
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
                new int[]{Color.TRANSPARENT, Color.parseColor("#B807090E"), Color.parseColor("#FF07090E")}));
        hero.addView(botFade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190), Gravity.BOTTOM));

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_glass_btn);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP | Gravity.START);
        blp.setMargins(dp(16), dp(16), 0, 0);
        hero.addView(btnBack, blp);

        // Poster + Cabeçalho sobre o degradê inferior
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
        pbPoster = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        posterBox.addView(pbPoster, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(106), dp(158));
        plp.rightMargin = dp(16);
        headerRow.addView(posterBox, plp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView kicker = new TextView(this);
        String grpClean = cleanGroup(movieGroup);
        kicker.setText(grpClean.isEmpty() ? "FILME" : ("FILME  ·  " + grpClean.toUpperCase()));
        kicker.setTextColor(Color.parseColor("#D9A441"));
        kicker.setTextSize(10.5f);
        kicker.setLetterSpacing(0.16f);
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
        tvMeta.setText("Carregando detalhes...");
        tvMeta.setTextColor(Color.parseColor("#B5BED0"));
        tvMeta.setTextSize(12.5f);
        titleCol.addView(tvMeta);

        headerRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(headerRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        root.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(305)));

        // Corpo + Ações + Abas
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(12), dp(18), dp(28));

        // Botão principal Assistir / Continuar / Offline
        LinearLayout btnPlay = new LinearLayout(this);
        btnPlay.setOrientation(LinearLayout.HORIZONTAL);
        btnPlay.setGravity(Gravity.CENTER);
        btnPlay.setBackgroundResource(R.drawable.bg_gold_pill);
        btnPlay.setOnClickListener(v -> launchPlayer());
        ImageView icPlay = new ImageView(this);
        icPlay.setImageResource(R.drawable.ic_play_dark);
        btnPlay.addView(icPlay, new LinearLayout.LayoutParams(dp(18), dp(18)));
        tvPlayLabel = new TextView(this);
        tvPlayLabel.setText("Assistir filme");
        tvPlayLabel.setTextColor(Color.parseColor("#120E08"));
        tvPlayLabel.setTextSize(15);
        tvPlayLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvPlayLabel.setPadding(dp(8), 0, 0, 0);
        btnPlay.addView(tvPlayLabel);
        body.addView(btnPlay, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

        // Linha secundária: Baixar + Minha Lista
        LinearLayout secRow = new LinearLayout(this);
        secRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        srlp.topMargin = dp(10);

        LinearLayout btnDl = new LinearLayout(this);
        btnDl.setOrientation(LinearLayout.HORIZONTAL);
        btnDl.setGravity(Gravity.CENTER);
        btnDl.setBackgroundResource(R.drawable.bg_glass_btn);
        btnDl.setOnClickListener(v -> onDownloadClicked());
        ivDlIcon = new ImageView(this);
        ivDlIcon.setImageResource(R.drawable.ic_download);
        btnDl.addView(ivDlIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));
        tvDlLabel = new TextView(this);
        tvDlLabel.setText("Baixar");
        tvDlLabel.setTextColor(Color.WHITE);
        tvDlLabel.setTextSize(13.5f);
        tvDlLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvDlLabel.setPadding(dp(8), 0, 0, 0);
        btnDl.addView(tvDlLabel);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        dlp.rightMargin = dp(6);
        secRow.addView(btnDl, dlp);

        LinearLayout btnFav = new LinearLayout(this);
        btnFav.setOrientation(LinearLayout.HORIZONTAL);
        btnFav.setGravity(Gravity.CENTER);
        btnFav.setBackgroundResource(R.drawable.bg_glass_btn);
        btnFav.setOnClickListener(v -> toggleFav());
        ivFavIcon = new ImageView(this);
        ivFavIcon.setImageResource(R.drawable.ic_plus);
        btnFav.addView(ivFavIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));
        tvFavLabel = new TextView(this);
        tvFavLabel.setText("Minha Lista");
        tvFavLabel.setTextColor(Color.WHITE);
        tvFavLabel.setTextSize(13.5f);
        tvFavLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvFavLabel.setPadding(dp(8), 0, 0, 0);
        btnFav.addView(tvFavLabel);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        flp.leftMargin = dp(6);
        secRow.addView(btnFav, flp);

        body.addView(secRow, srlp);

        // Barra de Abas internas: Sobre | Semelhantes
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tblp.topMargin = dp(20);
        tblp.bottomMargin = dp(14);

        tabSobre = makeSubTab("Sobre", true);
        tabSobre.setOnClickListener(v -> switchSubTab(0));
        tabSimilar = makeSubTab("Semelhantes", false);
        tabSimilar.setOnClickListener(v -> switchSubTab(1));
        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(0, dp(38), 1f);
        t1.rightMargin = dp(6);
        LinearLayout.LayoutParams t2 = new LinearLayout.LayoutParams(0, dp(38), 1f);
        t2.leftMargin = dp(6);
        tabBar.addView(tabSobre, t1);
        tabBar.addView(tabSimilar, t2);
        body.addView(tabBar, tblp);

        // Painel Sobre
        paneSobre = new LinearLayout(this);
        paneSobre.setOrientation(LinearLayout.VERTICAL);

        tvOverview = new TextView(this);
        tvOverview.setTextColor(Color.parseColor("#DCE2EE"));
        tvOverview.setTextSize(14);
        tvOverview.setLineSpacing(dp(5), 1f);
        tvOverview.setText("Buscando sinopse...");
        paneSobre.addView(tvOverview);

        tvCast = new TextView(this);
        tvCast.setTextColor(Color.parseColor("#9AA3B5"));
        tvCast.setTextSize(13);
        tvCast.setLineSpacing(dp(3), 1f);
        tvCast.setPadding(0, dp(14), 0, 0);
        tvCast.setVisibility(View.GONE);
        paneSobre.addView(tvCast);

        tvInfoGroup = new TextView(this);
        tvInfoGroup.setTextColor(Color.parseColor("#7D879C"));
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
        setContentView(sv);

        TmdbClient.loadCardPoster(this, 1, movieTitle, movieLogo, ivPoster, pbPoster);
        TmdbClient.fetchDetails(this, 1, movieTitle, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry == null) {
                tvMeta.setText("Disponível para assistir");
                tvOverview.setText("Sinopse indisponível para este título.");
                return;
            }
            if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                ImageLoader.get(this).loadHero(entry.backdrop, ivBackdrop);
            } else if (entry.poster != null && !entry.poster.isEmpty()) {
                ImageLoader.get(this).loadHero(entry.poster, ivBackdrop);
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

    private TextView makeSubTab(String label, boolean active) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(13);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        styleSubTab(tv, active);
        return tv;
    }

    private void styleSubTab(TextView tv, boolean active) {
        tv.setBackgroundResource(active ? R.drawable.bg_tab_pill_active : R.drawable.bg_tab_pill_idle);
        tv.setTextColor(active ? Color.parseColor("#120E08") : Color.parseColor("#B5BED0"));
    }

    private void switchSubTab(int idx) {
        styleSubTab(tabSobre, idx == 0);
        styleSubTab(tabSimilar, idx == 1);
        paneSobre.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        paneSimilar.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        if (idx == 1 && !similarLoaded) {
            similarLoaded = true;
            loadSimilarAsync();
        }
    }

    private void loadSimilarAsync() {
        new Thread(() -> {
            List<CatalogDb.Item> rel = CatalogDb.get(this).getRelatedItems(1, movieGroup, movieUrl, 9);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                similarGrid.removeAllViews();
                if (rel.isEmpty()) {
                    TextView empty = new TextView(this);
                    empty.setText("Nenhum título semelhante encontrado nesta categoria.");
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
                    lp.width = cardW;
                    lp.height = cardH;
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
        refreshStates();
    }

    @Override
    protected void onPause() {
        super.onPause();
        DownloadManagerHelper.get(this).removeListener(this);
    }

    @Override
    public void onDownloadUpdated(CatalogDb.DownloadRecord record) {
        if (record != null && movieUrl.equals(record.url)) {
            applyDownloadUi(record);
        }
    }

    private void refreshStates() {
        new Thread(() -> {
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
                } else {
                    tvPlayLabel.setText(offlineReady ? "Assistir offline" : "Assistir filme");
                }
                ivFavIcon.setImageResource(fav ? R.drawable.ic_check : R.drawable.ic_plus);
                ivFavIcon.setColorFilter(fav ? Color.parseColor("#D9A441") : Color.WHITE, PorterDuff.Mode.SRC_IN);
                tvFavLabel.setText(fav ? "Na Minha Lista" : "Minha Lista");
                applyDownloadUi(dl);
            });
        }).start();
    }

    private void applyDownloadUi(CatalogDb.DownloadRecord dl) {
        if (dl == null || dl.status < 0) {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Baixar");
            tvDlLabel.setTextColor(Color.WHITE);
        } else if (dl.status == CatalogDb.DownloadRecord.STATUS_QUEUED) {
            ivDlIcon.setImageResource(R.drawable.ic_download);
            ivDlIcon.setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
            tvDlLabel.setText("Na fila...");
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
            tvDlLabel.setText("Tentar baixar");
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
                    .setPositiveButton("Cancelar download", (d, w) -> {
                        dm.cancelOrDelete(movieUrl);
                        Toast.makeText(this, "Download cancelado", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Manter", null)
                    .show();
            return;
        }
        if (cur != null && cur.status == CatalogDb.DownloadRecord.STATUS_COMPLETED) {
            new AlertDialog.Builder(this)
                    .setTitle("Filme baixado")
                    .setMessage(movieTitle + " (" + DownloadManagerHelper.formatBytes(cur.bytesDone) + ") está salvo para assistir sem internet.")
                    .setPositiveButton("Assistir offline", (d, w) -> launchPlayer())
                    .setNeutralButton("Remover download", (d, w) -> {
                        dm.cancelOrDelete(movieUrl);
                        refreshStates();
                        Toast.makeText(this, "Arquivo removido do aparelho", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Fechar", null)
                    .show();
            return;
        }
        if (dm.isHlsStream(movieUrl)) {
            Toast.makeText(this, "Este formato de transmissão não suporta download direto.", Toast.LENGTH_LONG).show();
            return;
        }
        dm.enqueue(1, movieTitle, movieUrl, movieLogo, movieGroup, "", 0, 0);
        Toast.makeText(this, "Download iniciado — acompanhe na aba Downloads", Toast.LENGTH_SHORT).show();
    }

    private void toggleFav() {
        new Thread(() -> {
            CatalogDb.Item tmp = new CatalogDb.Item();
            tmp.type = 1; tmp.name = movieTitle; tmp.url = movieUrl; tmp.logo = movieLogo; tmp.grp = movieGroup;
            boolean nowFav = CatalogDb.get(this).toggleFavorite(tmp);
            runOnUiThread(() -> {
                ivFavIcon.setImageResource(nowFav ? R.drawable.ic_check : R.drawable.ic_plus);
                ivFavIcon.setColorFilter(nowFav ? Color.parseColor("#D9A441") : Color.WHITE, PorterDuff.Mode.SRC_IN);
                tvFavLabel.setText(nowFav ? "Na Minha Lista" : "Minha Lista");
                Toast.makeText(this, nowFav ? "Salvo na Minha Lista" : "Removido da Minha Lista", Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    private void launchPlayer() {
        String localUri = DownloadManagerHelper.get(this).getCompletedPlayableUri(movieUrl);
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", movieTitle);
        i.putExtra("url", localUri != null ? localUri : movieUrl);
        i.putExtra("type", 1);
        i.putExtra("group", movieGroup);
        i.putExtra("logo", movieLogo);
        startActivity(i);
    }

    private static String cleanGroup(String raw) {
        if (raw == null) return "";
        String c = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        return c.isEmpty() ? raw.trim() : c;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
