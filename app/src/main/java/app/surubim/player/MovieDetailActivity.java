package app.surubim.player;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.regex.Pattern;

public class MovieDetailActivity extends AppCompatActivity {
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");

    private String movieTitle = "Filme", movieUrl = "", movieLogo = "", movieGroup = "";
    private ImageView ivBackdrop, ivPoster;
    private ProgressBar pbPoster;
    private TextView tvMeta, tvOverview, tvCast;
    private Button btnPlay, btnFav;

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
        sv.setBackgroundColor(Color.parseColor("#080A0F"));
        sv.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        sv.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Hero Backdrop + Back button + Poster
        FrameLayout hero = new FrameLayout(this);
        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setAlpha(0.45f);
        hero.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(240)));

        View fade = new View(this);
        fade.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#44080A0F"), Color.parseColor("#CC080A0F"), Color.parseColor("#FF080A0F")}));
        hero.addView(fade, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(245)));

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_pill);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP | Gravity.START);
        blp.setMargins(dp(16), dp(16), 0, 0);
        hero.addView(btnBack, blp);

        FrameLayout posterBox = new FrameLayout(this);
        posterBox.setBackgroundResource(R.drawable.bg_card);
        posterBox.setPadding(dp(2), dp(2), dp(2), dp(2));
        ivPoster = new ImageView(this);
        ivPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivPoster.setBackgroundColor(Color.parseColor("#111622"));
        posterBox.addView(ivPoster, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pbPoster = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        posterBox.addView(pbPoster, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(124), dp(184), Gravity.BOTTOM | Gravity.START);
        plp.setMargins(dp(20), 0, 0, dp(8));
        hero.addView(posterBox, plp);

        root.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(250)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(20), dp(10), dp(20), dp(28));

        TextView kicker = new TextView(this);
        String grpClean = cleanGroup(movieGroup);
        kicker.setText(grpClean.isEmpty() ? "FILME" : ("FILME  ·  " + grpClean.toUpperCase()));
        kicker.setTextColor(Color.parseColor("#D9A441"));
        kicker.setTextSize(11);
        kicker.setLetterSpacing(0.15f);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        info.addView(kicker);

        TextView title = new TextView(this);
        title.setText(movieTitle);
        title.setTextColor(Color.WHITE);
        title.setTextSize(24);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, dp(4), 0, dp(6));
        info.addView(title);

        tvMeta = new TextView(this);
        tvMeta.setText("Buscando informações...");
        tvMeta.setTextColor(Color.parseColor("#9AA3B5"));
        tvMeta.setTextSize(13);
        info.addView(tvMeta);

        btnPlay = new Button(this);
        btnPlay.setText("Assistir filme");
        btnPlay.setAllCaps(false);
        btnPlay.setTextColor(Color.parseColor("#14110A"));
        btnPlay.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnPlay.setTextSize(15);
        btnPlay.setBackgroundResource(R.drawable.bg_btn);
        btnPlay.setOnClickListener(v -> launchPlayer());
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        pblp.topMargin = dp(18);
        info.addView(btnPlay, pblp);

        btnFav = new Button(this);
        btnFav.setText("Favoritar");
        btnFav.setAllCaps(false);
        btnFav.setTextColor(Color.WHITE);
        btnFav.setTextSize(14);
        btnFav.setBackgroundResource(R.drawable.bg_card);
        btnFav.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        flp.topMargin = dp(10);
        info.addView(btnFav, flp);

        tvOverview = new TextView(this);
        tvOverview.setTextColor(Color.parseColor("#DCE2EE"));
        tvOverview.setTextSize(14);
        tvOverview.setLineSpacing(dp(4), 1f);
        tvOverview.setPadding(0, dp(18), 0, 0);
        tvOverview.setVisibility(View.GONE);
        info.addView(tvOverview);

        tvCast = new TextView(this);
        tvCast.setTextColor(Color.parseColor("#8A94A6"));
        tvCast.setTextSize(13);
        tvCast.setPadding(0, dp(12), 0, 0);
        tvCast.setVisibility(View.GONE);
        info.addView(tvCast);

        root.addView(info);
        setContentView(sv);

        TmdbClient.loadCardPoster(this, 1, movieTitle, movieLogo, ivPoster, pbPoster);
        TmdbClient.fetchDetails(this, 1, movieTitle, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry == null) { tvMeta.setText(""); return; }
            if (entry.backdrop != null && !entry.backdrop.isEmpty()) ImageLoader.get(this).load(entry.backdrop, ivBackdrop);
            StringBuilder meta = new StringBuilder();
            if (entry.year != null && !entry.year.isEmpty()) meta.append(entry.year);
            if (entry.rating != null && !entry.rating.isEmpty()) {
                if (meta.length() > 0) meta.append("  ·  ");
                meta.append("★ ").append(entry.rating);
            }
            if (entry.runtime != null && !entry.runtime.isEmpty()) {
                if (meta.length() > 0) meta.append("  ·  ");
                meta.append(entry.runtime);
            }
            tvMeta.setText(meta.length() > 0 ? meta.toString() : "Disponível para assistir");
            if (entry.overview != null && !entry.overview.trim().isEmpty()) {
                tvOverview.setText(entry.overview.trim());
                tvOverview.setVisibility(View.VISIBLE);
            }
            if (entry.castText != null && !entry.castText.trim().isEmpty()) {
                tvCast.setText("Elenco: " + entry.castText.trim());
                tvCast.setVisibility(View.VISIBLE);
            }
        });
        refreshProgressAndFav();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshProgressAndFav();
    }

    private void refreshProgressAndFav() {
        new Thread(() -> {
            CatalogDb db = CatalogDb.get(this);
            long saved = db.getProgress(movieUrl);
            CatalogDb.Item tmp = new CatalogDb.Item();
            tmp.type = 1; tmp.name = movieTitle; tmp.url = movieUrl; tmp.logo = movieLogo; tmp.grp = movieGroup;
            boolean fav = db.isFavorite(tmp);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                btnPlay.setText(saved > 10000 ? ("Continuar (" + (saved / 60000) + " min)") : "Assistir filme");
                btnFav.setText(fav ? "Nos Favoritos" : "Favoritar");
            });
        }).start();
    }

    private void toggleFav() {
        new Thread(() -> {
            CatalogDb.Item tmp = new CatalogDb.Item();
            tmp.type = 1; tmp.name = movieTitle; tmp.url = movieUrl; tmp.logo = movieLogo; tmp.grp = movieGroup;
            boolean nowFav = CatalogDb.get(this).toggleFavorite(tmp);
            runOnUiThread(() -> {
                btnFav.setText(nowFav ? "Nos Favoritos" : "Favoritar");
                Toast.makeText(this, nowFav ? "Salvo em Favoritos" : "Removido dos Favoritos", Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    private void launchPlayer() {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", movieTitle);
        i.putExtra("url", movieUrl);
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
