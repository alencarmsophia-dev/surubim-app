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
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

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

public class SeriesActivity extends AppCompatActivity {
    private static final Pattern EP_PREFIX_RE = Pattern.compile("(?i)^.*?(?:s\\d{1,2}\\s*e\\d{1,3}|t\\d{1,2}\\s*e\\d{1,3})\\s*[-–:\\s]*");

    private final List<CatalogDb.Item> allEpisodes = new ArrayList<>();
    private final List<CatalogDb.Item> shownEpisodes = new ArrayList<>();
    private final Map<String, Long> progressMap = new HashMap<>();

    private String seriesName = "Série", seriesLogo = "", lastWatchedUrl = "", tmdbYear = "", tmdbRating = "";
    private int selectedSeason = 1;

    private ImageView ivBackdrop, ivPoster;
    private ProgressBar pbPoster, pbLoading;
    private LinearLayout seasonRow;
    private TextView tvMeta, tvOverview;
    private Button btnPlayPrimary;
    private EpAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String sn = getIntent().getStringExtra("series_name");
        if (sn != null && !sn.isEmpty()) seriesName = sn;
        String lg = getIntent().getStringExtra("logo");
        if (lg != null) seriesLogo = lg;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#080A0F"));

        // Hero compact para celular retrato
        FrameLayout hero = new FrameLayout(this);
        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setAlpha(0.32f);
        hero.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(195)));

        View fade = new View(this);
        fade.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#44080A0F"), Color.parseColor("#DD080A0F"), Color.parseColor("#FF080A0F")}));
        hero.addView(fade, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200)));

        LinearLayout heroRow = new LinearLayout(this);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);
        heroRow.setGravity(Gravity.CENTER_VERTICAL);
        heroRow.setPadding(dp(16), dp(14), dp(16), dp(10));

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_pill);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(dp(38), dp(38));
        bblp.gravity = Gravity.TOP;
        bblp.rightMargin = dp(10);
        heroRow.addView(btnBack, bblp);

        FrameLayout posterBox = new FrameLayout(this);
        posterBox.setBackgroundResource(R.drawable.bg_card);
        posterBox.setPadding(dp(2), dp(2), dp(2), dp(2));
        ivPoster = new ImageView(this);
        ivPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivPoster.setBackgroundColor(Color.parseColor("#111622"));
        posterBox.addView(ivPoster, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pbPoster = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        posterBox.addView(pbPoster, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(86), dp(128));
        plp.rightMargin = dp(14);
        heroRow.addView(posterBox, plp);

        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);

        TextView kicker = new TextView(this);
        kicker.setText("SÉRIE");
        kicker.setTextColor(Color.parseColor("#D9A441"));
        kicker.setTextSize(10);
        kicker.setLetterSpacing(0.16f);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        infoCol.addView(kicker);

        TextView title = new TextView(this);
        title.setText(seriesName);
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, dp(2), 0, dp(4));
        infoCol.addView(title);

        tvMeta = new TextView(this);
        tvMeta.setText("Carregando episódios...");
        tvMeta.setTextColor(Color.parseColor("#9AA3B5"));
        tvMeta.setTextSize(12);
        infoCol.addView(tvMeta);

        btnPlayPrimary = new Button(this);
        btnPlayPrimary.setText("Assistir agora");
        btnPlayPrimary.setAllCaps(false);
        btnPlayPrimary.setTextColor(Color.parseColor("#14110A"));
        btnPlayPrimary.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnPlayPrimary.setTextSize(13);
        btnPlayPrimary.setBackgroundResource(R.drawable.bg_btn);
        btnPlayPrimary.setPadding(dp(18), 0, dp(18), 0);
        LinearLayout.LayoutParams bplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        bplp.topMargin = dp(8);
        infoCol.addView(btnPlayPrimary, bplp);

        heroRow.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(heroRow);
        root.addView(hero);

        tvOverview = new TextView(this);
        tvOverview.setTextColor(Color.parseColor("#8A94A6"));
        tvOverview.setTextSize(12);
        tvOverview.setMaxLines(3);
        tvOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvOverview.setPadding(dp(16), 0, dp(16), dp(10));
        tvOverview.setVisibility(View.GONE);
        root.addView(tvOverview);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setPadding(dp(16), 0, dp(16), dp(10));
        hsv.setClipToPadding(false);
        seasonRow = new LinearLayout(this);
        seasonRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(seasonRow);
        root.addView(hsv);

        FrameLayout listWrap = new FrameLayout(this);
        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setPadding(dp(16), 0, dp(16), dp(16));
        rv.setClipToPadding(false);
        adapter = new EpAdapter();
        rv.setAdapter(adapter);
        listWrap.addView(rv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pbLoading = new ProgressBar(this);
        listWrap.addView(pbLoading, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(listWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        TmdbClient.loadCardPoster(this, 2, seriesName, seriesLogo, ivPoster, pbPoster);
        TmdbClient.fetchDetails(this, 2, seriesName, entry -> {
            if (isFinishing() || isDestroyed() || entry == null) return;
            if (entry.backdrop != null && !entry.backdrop.isEmpty()) ImageLoader.get(this).load(entry.backdrop, ivBackdrop);
            if (entry.overview != null && !entry.overview.trim().isEmpty()) {
                tvOverview.setText(entry.overview.trim());
                tvOverview.setVisibility(View.VISIBLE);
            }
            updateMetaLine(entry.year, entry.rating);
        });
        loadEpisodesAsync();
    }

    private void updateMetaLine(String year, String rating) {
        if (year != null && !year.isEmpty()) tmdbYear = year;
        if (rating != null && !rating.isEmpty()) tmdbRating = rating;
        Set<Integer> seasons = new LinkedHashSet<>();
        for (CatalogDb.Item ep : allEpisodes) if (ep.season > 0) seasons.add(ep.season);
        StringBuilder sb = new StringBuilder();
        if (!tmdbYear.isEmpty()) sb.append(tmdbYear);
        if (!tmdbRating.isEmpty()) { if (sb.length() > 0) sb.append(" · "); sb.append("★ ").append(tmdbRating); }
        if (seasons.size() > 0) { if (sb.length() > 0) sb.append(" · "); sb.append(seasons.size()).append(" temp."); }
        if (!allEpisodes.isEmpty()) { if (sb.length() > 0) sb.append(" · "); sb.append(allEpisodes.size()).append(" ep."); }
        if (sb.length() > 0) tvMeta.setText(sb.toString());
    }

    private void loadEpisodesAsync() {
        new Thread(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.Item> list = db.getEpisodes(seriesName);
            Map<String, Long> prog = db.getProgressMapForSeries(seriesName);
            String lastUrl = db.getLastWatchedEpisodeUrl(seriesName);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                pbLoading.setVisibility(View.GONE);
                allEpisodes.clear(); allEpisodes.addAll(list);
                progressMap.clear(); progressMap.putAll(prog);
                lastWatchedUrl = lastUrl != null ? lastUrl : "";
                buildSeasonButtons();
                setupPrimaryPlay();
            });
        }).start();
    }

    private void setupPrimaryPlay() {
        if (allEpisodes.isEmpty()) return;
        CatalogDb.Item target = allEpisodes.get(0);
        boolean resumed = false;
        if (!lastWatchedUrl.isEmpty()) {
            for (CatalogDb.Item ep : allEpisodes) {
                if (lastWatchedUrl.equals(ep.url)) { target = ep; resumed = true; break; }
            }
        }
        if (!resumed) {
            for (CatalogDb.Item ep : allEpisodes) {
                Long saved = progressMap.get(ep.url);
                if (saved != null && saved > 10000) { target = ep; resumed = true; break; }
            }
        }
        final CatalogDb.Item chosen = target;
        if (resumed && chosen.season > 0) filterSeason(chosen.season);
        String code = (chosen.season > 0 && chosen.episode > 0) ? String.format("T%02dE%02d", chosen.season, chosen.episode) : "";
        Long savedMs = progressMap.get(chosen.url);
        String minTxt = (savedMs != null && savedMs > 60000) ? (" · " + (savedMs / 60000) + " min") : "";
        btnPlayPrimary.setText(resumed ? ("Continuar " + code + minTxt) : ("Assistir " + (code.isEmpty() ? "agora" : code)));
        btnPlayPrimary.setOnClickListener(v -> playEpisode(chosen));
    }

    private void playEpisode(CatalogDb.Item ep) {
        String prefix = (ep.season > 0 && ep.episode > 0) ? String.format("T%02d · E%02d — ", ep.season, ep.episode) : "";
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", prefix + cleanEpisodeTitle(ep));
        i.putExtra("url", ep.url);
        i.putExtra("type", 2);
        i.putExtra("series_name", seriesName);
        startActivity(i);
    }

    private String cleanEpisodeTitle(CatalogDb.Item ep) {
        String n = ep.name != null ? ep.name.trim() : "";
        String cleaned = EP_PREFIX_RE.matcher(n).replaceFirst("").trim();
        if (cleaned.isEmpty() || cleaned.equalsIgnoreCase(seriesName)) return ep.episode > 0 ? ("Episódio " + ep.episode) : n;
        return cleaned;
    }

    private void buildSeasonButtons() {
        seasonRow.removeAllViews();
        Set<Integer> seasons = new LinkedHashSet<>();
        for (CatalogDb.Item ep : allEpisodes) if (ep.season > 0) seasons.add(ep.season);
        updateMetaLine(null, null);
        if (seasons.isEmpty()) { filterSeason(-1); return; }
        int firstSeason = seasons.iterator().next();
        for (int s : seasons) {
            TextView b = new TextView(this);
            b.setText("Temporada " + s);
            b.setTextSize(13);
            b.setPadding(dp(14), dp(8), dp(14), dp(8));
            b.setBackgroundResource(R.drawable.bg_chip);
            b.setTag(s);
            b.setOnClickListener(v -> filterSeason(s));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            seasonRow.addView(b, lp);
        }
        filterSeason(firstSeason);
    }

    private void filterSeason(int season) {
        selectedSeason = season;
        for (int i = 0; i < seasonRow.getChildCount(); i++) {
            View child = seasonRow.getChildAt(i);
            boolean sel = child.getTag() instanceof Integer && ((Integer) child.getTag()) == season;
            child.setSelected(sel);
            if (child instanceof TextView) {
                ((TextView) child).setTextColor(sel ? Color.parseColor("#14110A") : Color.parseColor("#DCE2EE"));
                ((TextView) child).setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
            }
        }
        shownEpisodes.clear();
        for (CatalogDb.Item ep : allEpisodes) if (season == -1 || ep.season == season) shownEpisodes.add(ep);
        adapter.notifyDataSetChanged();
    }

    private class EpAdapter extends RecyclerView.Adapter<EpAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final LinearLayout row; final TextView tvNum, tvName, tvProg;
            VH(LinearLayout r, TextView num, TextView name, TextView prog) { super(r); row = r; tvNum = num; tvName = name; tvProg = prog; }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            LinearLayout row = new LinearLayout(p.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_card);
            row.setPadding(dp(14), dp(13), dp(14), dp(13));
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            row.setLayoutParams(lp);

            TextView num = new TextView(p.getContext());
            num.setTextColor(Color.parseColor("#D9A441")); num.setTextSize(13);
            num.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            num.setPadding(0, 0, dp(12), 0);
            row.addView(num);

            TextView name = new TextView(p.getContext());
            name.setTextColor(Color.parseColor("#EEF1F6")); name.setTextSize(14);
            name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView prog = new TextView(p.getContext());
            prog.setTextColor(Color.parseColor("#D9A441")); prog.setTextSize(11);
            prog.setPadding(dp(8), 0, 0, 0);
            row.addView(prog);

            return new VH(row, num, name, prog);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item ep = shownEpisodes.get(pos);
            h.tvNum.setText(ep.episode > 0 ? String.format("E%02d", ep.episode) : String.format("%02d", pos + 1));
            h.tvName.setText(cleanEpisodeTitle(ep));
            Long saved = progressMap.get(ep.url);
            if (saved != null && saved > 10000) {
                h.tvProg.setText((saved / 60000) + " min");
                h.tvProg.setVisibility(View.VISIBLE);
            } else h.tvProg.setVisibility(View.GONE);
            h.row.setOnClickListener(v -> playEpisode(ep));
        }
        @Override public int getItemCount() { return shownEpisodes.size(); }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
