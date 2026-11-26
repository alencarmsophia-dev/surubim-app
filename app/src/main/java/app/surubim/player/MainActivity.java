package app.surubim.player;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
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
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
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
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Surubim Android v2.1 Cinema Edition:
 * - Início estilo streaming (Hero Banner TMDb rotativo + Top 10 + Carrosséis horizontais)
 * - Barra inferior elegante com 5 abas: Início, Ao Vivo, Filmes, Séries, Buscar
 * - Botão de Perfil circular no topo direito (Configurações + Controle Parental)
 * - Zero filtros feios na Home, zero emojis, 100% vetorial e pré-carregado.
 */
public class MainActivity extends AppCompatActivity {
    private static final int PAGE_SIZE = 60;
    private static final int ALL_CAP = 120;
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");
    private static final Pattern ADULT_RE = Pattern.compile("(?i)\\b(adult|adulto|adultos|xxx|porn|18\\+|\\+18|erotic|erotico|hot|sexy|playboy|brazzers|xvideos)\\b");

    private int activeTab = 0; // 0=Início, 1=Ao Vivo, 2=Filmes, 3=Séries, 4=Buscar
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Views das 3 superfícies principais
    private ScrollView homeWrap;
    private LinearLayout homeRailsBox;
    private LinearLayout exploreWrap, searchWrap;

    // Hero Banner (Home)
    private ImageView ivHeroBg;
    private TextView tvHeroKicker, tvHeroTitle, tvHeroMeta, tvHeroOver, tvHomeNotice;
    private LinearLayout heroPlayBtn, heroFavBtn, heroDots;
    private final List<CatalogDb.Item> heroItems = new ArrayList<>();
    private int heroIdx = 0;
    private final Runnable heroTick = new Runnable() {
        @Override
        public void run() {
            if (activeTab == 0 && heroItems.size() > 1) {
                heroIdx = (heroIdx + 1) % heroItems.size();
                bindHero(heroIdx);
            }
            handler.postDelayed(this, 7000);
        }
    };

    // Explore (Ao Vivo / Filmes / Séries) — seletor de categoria elegante em diálogo + grade limpa
    private TextView tvExpTitle, tvExpCatBtn;
    private RecyclerView rvExpGrid;
    private GridAdapter expAdapter;
    private int expType = 1;
    private String expGroup = "Todos";
    private int expOffset = 0;
    private boolean expHasMore = false, expLoading = false;
    private final List<String> expGroups = new ArrayList<>();
    private final List<CatalogDb.Item> expItems = new ArrayList<>();

    // Search Tab (Aba dedicada só de pesquisa em TODO o catálogo!)
    private EditText etSearch;
    private TextView tvSearchHint;
    private RecyclerView rvSearchGrid;
    private GridAdapter searchAdapter;
    private final List<CatalogDb.Item> searchItems = new ArrayList<>();
    private final AtomicInteger searchSeq = new AtomicInteger(0);
    private Runnable pendingSearch;

    // Bottom Navigation (5 abas)
    private final ImageView[] navIcons = new ImageView[5];
    private final TextView[] navLabels = new TextView[5];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!ApiClient.prefs(this).getBoolean("catalog_ready", false)) {
            startActivity(new Intent(this, SetupActivity.class));
            finish();
            return;
        }
        buildUi();
        checkVersionAsync();
        checkMobileUpdateAsync();
        loadHomeContent();
        selectTab(0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(heroTick);
        handler.postDelayed(heroTick, 7000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(heroTick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    private static String cleanGroup(String raw) {
        if (raw == null) return "";
        String c = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        return c.isEmpty() ? raw.trim() : c;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#07090E"));

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 1. TELA INICIAL (Hero Banner full-bleed + Carrosséis + Top 10 TMDb)
        homeWrap = buildHomeView();
        content.addView(homeWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. TELA EXPLORAR (Ao Vivo / Filmes / Séries)
        exploreWrap = buildExploreView();
        exploreWrap.setVisibility(View.GONE);
        content.addView(exploreWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 3. TELA BUSCAR (Aba dedicada só de pesquisa)
        searchWrap = buildSearchView();
        searchWrap.setVisibility(View.GONE);
        content.addView(searchWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 4. BARRA INFERIOR ELEGANTE (5 abas com ícones vetoriais originais)
        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#182030"));
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Color.parseColor("#0A0D14"));
        nav.setPadding(0, dp(9), 0, dp(11));

        int[] icRes = {R.drawable.ic_home, R.drawable.ic_live, R.drawable.ic_movies, R.drawable.ic_series, R.drawable.ic_search};
        String[] labels = {"Início", "Ao Vivo", "Filmes", "Séries", "Buscar"};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            LinearLayout b = new LinearLayout(this);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER);
            b.setOnClickListener(v -> selectTab(idx));
            ImageView iv = new ImageView(this);
            iv.setImageResource(icRes[i]);
            b.addView(iv, new LinearLayout.LayoutParams(dp(21), dp(21)));
            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextSize(10);
            tv.setPadding(0, dp(4), 0, 0);
            b.addView(tv);
            navIcons[i] = iv; navLabels[i] = tv;
            nav.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(nav);
        setContentView(root);
    }

    private ScrollView buildHomeView() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Hero Banner Full-Bleed (420dp)
        FrameLayout hero = new FrameLayout(this);
        ivHeroBg = new ImageView(this);
        ivHeroBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivHeroBg.setBackgroundColor(Color.parseColor("#0F1420"));
        hero.addView(ivHeroBg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Degradê superior (para barra de marca/perfil) + degradê inferior suave para #07090E
        View topFade = new View(this);
        topFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#B807090E"), Color.TRANSPARENT}));
        hero.addView(topFade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110), Gravity.TOP));

        View botFade = new View(this);
        botFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.parseColor("#9907090E"), Color.parseColor("#FF07090E")}));
        hero.addView(botFade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250), Gravity.BOTTOM));

        // Topo flutuante sobre o Hero: Marca SURUBIM + Botão Perfil circular elegante
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(18), dp(16), dp(18), dp(10));
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_brand_mark);
        topBar.addView(mark, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView brand = new TextView(this);
        brand.setText("SURUBIM");
        brand.setTextColor(Color.WHITE);
        brand.setTextSize(15);
        brand.setLetterSpacing(0.24f);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setPadding(dp(8), 0, 0, 0);
        topBar.addView(brand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout avatarBtn = new FrameLayout(this);
        avatarBtn.setBackgroundResource(R.drawable.bg_avatar);
        ImageView icProf = new ImageView(this);
        icProf.setImageResource(R.drawable.ic_profile);
        avatarBtn.addView(icProf, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        avatarBtn.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        topBar.addView(avatarBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        hero.addView(topBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Conteúdo do Hero (ancorado na parte inferior)
        LinearLayout heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setPadding(dp(20), 0, dp(20), dp(18));

        tvHeroKicker = new TextView(this);
        tvHeroKicker.setText("EM DESTAQUE");
        tvHeroKicker.setTextColor(Color.parseColor("#D9A441"));
        tvHeroKicker.setTextSize(10);
        tvHeroKicker.setLetterSpacing(0.20f);
        tvHeroKicker.setTypeface(Typeface.DEFAULT_BOLD);
        heroInfo.addView(tvHeroKicker);

        tvHeroTitle = new TextView(this);
        tvHeroTitle.setText("");
        tvHeroTitle.setTextColor(Color.WHITE);
        tvHeroTitle.setTextSize(26);
        tvHeroTitle.setMaxLines(2);
        tvHeroTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroTitle.setPadding(0, dp(4), 0, dp(4));
        heroInfo.addView(tvHeroTitle);

        tvHeroMeta = new TextView(this);
        tvHeroMeta.setTextColor(Color.parseColor("#C8D0DF"));
        tvHeroMeta.setTextSize(12);
        heroInfo.addView(tvHeroMeta);

        tvHeroOver = new TextView(this);
        tvHeroOver.setTextColor(Color.parseColor("#A0AABF"));
        tvHeroOver.setTextSize(12);
        tvHeroOver.setMaxLines(2);
        tvHeroOver.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroOver.setPadding(0, dp(6), 0, 0);
        heroInfo.addView(tvHeroOver);

        // Botões do Hero: Assistir (dourado pill com ícone Play) + Minha Lista (vidro translúcido)
        LinearLayout heroActs = new LinearLayout(this);
        heroActs.setOrientation(LinearLayout.HORIZONTAL);
        heroActs.setPadding(0, dp(14), 0, 0);

        heroPlayBtn = new LinearLayout(this);
        heroPlayBtn.setOrientation(LinearLayout.HORIZONTAL);
        heroPlayBtn.setGravity(Gravity.CENTER);
        heroPlayBtn.setBackgroundResource(R.drawable.bg_gold_pill);
        heroPlayBtn.setPadding(dp(22), 0, dp(24), 0);
        ImageView icP = new ImageView(this);
        icP.setImageResource(R.drawable.ic_play_dark);
        heroPlayBtn.addView(icP, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView txtP = new TextView(this);
        txtP.setText("Assistir");
        txtP.setTextColor(Color.parseColor("#14110A"));
        txtP.setTextSize(14);
        txtP.setTypeface(Typeface.DEFAULT_BOLD);
        txtP.setPadding(dp(8), 0, 0, 0);
        heroPlayBtn.addView(txtP);
        heroActs.addView(heroPlayBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)));

        heroFavBtn = new LinearLayout(this);
        heroFavBtn.setOrientation(LinearLayout.HORIZONTAL);
        heroFavBtn.setGravity(Gravity.CENTER);
        heroFavBtn.setBackgroundResource(R.drawable.bg_glass_btn);
        heroFavBtn.setPadding(dp(18), 0, dp(20), 0);
        ImageView icF = new ImageView(this);
        icF.setImageResource(R.drawable.ic_plus);
        heroFavBtn.addView(icF, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView txtF = new TextView(this);
        txtF.setText("Minha Lista");
        txtF.setTextColor(Color.WHITE);
        txtF.setTextSize(13);
        txtF.setPadding(dp(6), 0, 0, 0);
        heroFavBtn.addView(txtF);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        flp.leftMargin = dp(10);
        heroActs.addView(heroFavBtn, flp);

        heroInfo.addView(heroActs);

        heroDots = new LinearLayout(this);
        heroDots.setOrientation(LinearLayout.HORIZONTAL);
        heroDots.setPadding(0, dp(12), 0, 0);
        heroInfo.addView(heroDots);

        hero.addView(heroInfo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        col.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(410)));

        // Aviso global (se houver recado do Painel)
        tvHomeNotice = new TextView(this);
        tvHomeNotice.setBackgroundResource(R.drawable.bg_card);
        tvHomeNotice.setTextColor(Color.parseColor("#E5B85C"));
        tvHomeNotice.setTextSize(12);
        tvHomeNotice.setPadding(dp(14), dp(10), dp(14), dp(10));
        tvHomeNotice.setVisibility(View.GONE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(dp(18), dp(6), dp(18), dp(10));
        col.addView(tvHomeNotice, nlp);

        // Container dos carrosséis horizontais (Continuar, Top 10 Filmes, Top 10 Séries, Filmes, Séries, Ao Vivo, Minha Lista)
        homeRailsBox = new LinearLayout(this);
        homeRailsBox.setOrientation(LinearLayout.VERTICAL);
        homeRailsBox.setPadding(0, dp(4), 0, dp(24));
        col.addView(homeRailsBox);

        return sv;
    }

    private LinearLayout buildExploreView() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(18), dp(16), dp(18), dp(12));

        tvExpTitle = new TextView(this);
        tvExpTitle.setText("Filmes");
        tvExpTitle.setTextColor(Color.WHITE);
        tvExpTitle.setTextSize(22);
        tvExpTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        top.addView(tvExpTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Botão limpo de Categorias (abre seletor elegante sem poluir a tela com chips!)
        tvExpCatBtn = new TextView(this);
        tvExpCatBtn.setText("Categorias ▾");
        tvExpCatBtn.setTextColor(Color.parseColor("#D9A441"));
        tvExpCatBtn.setTextSize(13);
        tvExpCatBtn.setTypeface(Typeface.DEFAULT_BOLD);
        tvExpCatBtn.setBackgroundResource(R.drawable.bg_card);
        tvExpCatBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        tvExpCatBtn.setOnClickListener(v -> openCategoryPicker());
        top.addView(tvExpCatBtn);

        FrameLayout av = new FrameLayout(this);
        av.setBackgroundResource(R.drawable.bg_avatar);
        ImageView icP = new ImageView(this);
        icP.setImageResource(R.drawable.ic_profile);
        av.addView(icP, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        av.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(36), dp(36));
        alp.leftMargin = dp(10);
        top.addView(av, alp);
        wrap.addView(top);

        rvExpGrid = new RecyclerView(this);
        rvExpGrid.setPadding(dp(12), dp(2), dp(12), dp(16));
        rvExpGrid.setClipToPadding(false);
        expAdapter = new GridAdapter(expItems, () -> expType == 0);
        rvExpGrid.setAdapter(expAdapter);
        rvExpGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (!expLoading && expHasMore) {
                    RecyclerView.LayoutManager lm = rv.getLayoutManager();
                    if (lm instanceof GridLayoutManager && ((GridLayoutManager) lm).findLastVisibleItemPosition() >= expItems.size() - 9) {
                        loadExploreNextPage();
                    }
                }
            }
        });
        wrap.addView(rvExpGrid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return wrap;
    }

    private LinearLayout buildSearchView() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(16), dp(16), dp(16), 0);

        TextView h = new TextView(this);
        h.setText("Buscar");
        h.setTextColor(Color.WHITE);
        h.setTextSize(22);
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        h.setPadding(dp(2), 0, 0, dp(12));
        wrap.addView(h);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundResource(R.drawable.bg_search_pill);
        bar.setPadding(dp(14), dp(4), dp(12), dp(4));

        ImageView icS = new ImageView(this);
        icS.setImageResource(R.drawable.ic_search);
        bar.addView(icS, new LinearLayout.LayoutParams(dp(20), dp(20)));

        etSearch = new EditText(this);
        etSearch.setHint("Filmes, séries ou canais ao vivo...");
        etSearch.setHintTextColor(Color.parseColor("#6D778B"));
        etSearch.setTextColor(Color.WHITE);
        etSearch.setTextSize(15);
        etSearch.setSingleLine(true);
        etSearch.setBackgroundColor(Color.TRANSPARENT);
        etSearch.setPadding(dp(12), dp(10), dp(8), dp(10));
        bar.addView(etSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView clr = new TextView(this);
        clr.setText("Limpar");
        clr.setTextColor(Color.parseColor("#8A94A6"));
        clr.setTextSize(12);
        clr.setOnClickListener(v -> { etSearch.setText(""); });
        bar.addView(clr);
        wrap.addView(bar);

        tvSearchHint = new TextView(this);
        tvSearchHint.setText("Digite para pesquisar em todo o catálogo");
        tvSearchHint.setTextColor(Color.parseColor("#7D879A"));
        tvSearchHint.setTextSize(12);
        tvSearchHint.setPadding(dp(4), dp(12), 0, dp(8));
        wrap.addView(tvSearchHint);

        rvSearchGrid = new RecyclerView(this);
        rvSearchGrid.setLayoutManager(new GridLayoutManager(this, 3));
        rvSearchGrid.setClipToPadding(false);
        rvSearchGrid.setPadding(0, 0, 0, dp(16));
        searchAdapter = new GridAdapter(searchItems, () -> false);
        rvSearchGrid.setAdapter(searchAdapter);
        wrap.addView(rvSearchGrid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
                final String q = s != null ? s.toString().trim() : "";
                if (q.length() < 2) {
                    searchSeq.incrementAndGet();
                    tvSearchHint.setText("Digite pelo menos 2 letras para buscar");
                    searchItems.clear();
                    searchAdapter.notifyDataSetChanged();
                    return;
                }
                pendingSearch = () -> {
                    final int seq = searchSeq.incrementAndGet();
                    tvSearchHint.setText("Buscando \"" + q + "\"...");
                    new Thread(() -> {
                        List<CatalogDb.Item> found = CatalogDb.get(MainActivity.this).searchAll(q, 90);
                        runOnUiThread(() -> {
                            if (seq != searchSeq.get()) return;
                            searchItems.clear();
                            searchItems.addAll(found);
                            searchAdapter.notifyDataSetChanged();
                            tvSearchHint.setText(found.isEmpty()
                                    ? ("Nenhum resultado para \"" + q + "\"")
                                    : (found.size() + " resultado(s) encontrados"));
                        });
                    }).start();
                };
                handler.postDelayed(pendingSearch, 200);
            }
        });
        return wrap;
    }

    private void selectTab(int idx) {
        activeTab = idx;
        for (int i = 0; i < 5; i++) {
            boolean on = (i == idx);
            int col = on ? Color.parseColor("#D9A441") : Color.parseColor("#7D879A");
            navIcons[i].setColorFilter(col, PorterDuff.Mode.SRC_IN);
            navLabels[i].setTextColor(col);
            navLabels[i].setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        }
        homeWrap.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        exploreWrap.setVisibility((idx >= 1 && idx <= 3) ? View.VISIBLE : View.GONE);
        searchWrap.setVisibility(idx == 4 ? View.VISIBLE : View.GONE);

        if (idx == 1) openExploreTab(0, "Ao Vivo");
        else if (idx == 2) openExploreTab(1, "Filmes");
        else if (idx == 3) openExploreTab(2, "Séries");
    }

    // ---------- HOME CONTENT (Hero + Top 10 TMDb + Horizontal Rails) ----------
    private void loadHomeContent() {
        new Thread(() -> {
            CatalogDb db = CatalogDb.get(this);
            final List<CatalogDb.Item> movies = db.queryPage(1, "Todos", 20, 0);
            final List<CatalogDb.Item> series = db.queryPage(2, "Todos", 20, 0);
            final List<CatalogDb.Item> live = db.queryPage(0, "Todos", 16, 0);
            final List<CatalogDb.Item> cont = db.getContinueAll(14);
            final List<CatalogDb.Item> favs = db.getFavorites();

            final List<CatalogDb.Item> picks = new ArrayList<>();
            for (int i = 0; i < Math.min(3, movies.size()); i++) picks.add(movies.get(i));
            for (int i = 0; i < Math.min(2, series.size()); i++) picks.add(series.get(i));

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                heroItems.clear();
                heroItems.addAll(picks);
                heroIdx = 0;
                if (!heroItems.isEmpty()) bindHero(0);

                homeRailsBox.removeAllViews();
                if (!cont.isEmpty()) addHorizontalRail("Continuar assistindo", cont, false, false);

                // Placeholder rails para Top 10 TMDb (preenchidos assim que a API responder!)
                final LinearLayout top10MoviesSlot = new LinearLayout(this);
                top10MoviesSlot.setOrientation(LinearLayout.VERTICAL);
                homeRailsBox.addView(top10MoviesSlot);

                final LinearLayout top10SeriesSlot = new LinearLayout(this);
                top10SeriesSlot.setOrientation(LinearLayout.VERTICAL);
                homeRailsBox.addView(top10SeriesSlot);

                if (!movies.isEmpty()) addHorizontalRail("Filmes em destaque", movies, false, false);
                if (!series.isEmpty()) addHorizontalRail("Séries para maratonar", series, false, false);
                if (!live.isEmpty()) addHorizontalRail("Canais Ao Vivo", live, true, false);
                if (!favs.isEmpty()) addHorizontalRail("Minha Lista", favs, false, false);

                // Busca Top 10 real da semana no TMDb e cruza com o catálogo do usuário!
                loadTmdbTop10Rail(1, "Top 10 Filmes em Alta", top10MoviesSlot, movies);
                loadTmdbTop10Rail(2, "Top 10 Séries em Alta", top10SeriesSlot, series);
            });
        }).start();
    }

    private void loadTmdbTop10Rail(final int type, final String title, final LinearLayout slot, final List<CatalogDb.Item> fallback) {
        TmdbClient.fetchTrendingTitles(this, type, titles -> {
            new Thread(() -> {
                CatalogDb db = CatalogDb.get(this);
                List<CatalogDb.Item> matched = new ArrayList<>();
                for (String t : titles) {
                    if (matched.size() >= 10) break;
                    CatalogDb.Item hit = db.findFirstByTitle(type, t);
                    if (hit != null) matched.add(hit);
                }
                if (matched.size() < 4 && fallback != null) {
                    for (CatalogDb.Item f : fallback) {
                        if (matched.size() >= 10) break;
                        matched.add(f);
                    }
                }
                final List<CatalogDb.Item> fin = matched;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || fin.isEmpty()) return;
                    slot.removeAllViews();
                    addHorizontalRailInto(slot, title, fin, false, true);
                });
            }).start();
        });
    }

    private void bindHero(int idx) {
        if (heroItems.isEmpty()) return;
        final CatalogDb.Item it = heroItems.get(idx % heroItems.size());
        tvHeroKicker.setText(it.type == 2 ? "EM DESTAQUE  ·  SÉRIE" : "EM DESTAQUE  ·  FILME");
        tvHeroTitle.setText(it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
        tvHeroMeta.setText("");
        tvHeroOver.setText("");
        ImageLoader.get(this).load(it.logo, ivHeroBg);

        heroPlayBtn.setOnClickListener(v -> openItem(it));
        heroFavBtn.setOnClickListener(v -> {
            boolean f = CatalogDb.get(this).toggleFavorite(it);
            Toast.makeText(this, f ? "Adicionado à Minha Lista" : "Removido da Minha Lista", Toast.LENGTH_SHORT).show();
        });

        heroDots.removeAllViews();
        for (int i = 0; i < heroItems.size(); i++) {
            View dot = new View(this);
            dot.setBackgroundColor(i == idx ? Color.parseColor("#D9A441") : Color.parseColor("#44FFFFFF"));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(i == idx ? dp(18) : dp(6), dp(4));
            dlp.rightMargin = dp(5);
            heroDots.addView(dot, dlp);
        }

        final String titleQ = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
        TmdbClient.fetchDetails(this, it.type, titleQ, entry -> {
            if (isFinishing() || isDestroyed() || heroItems.isEmpty() || heroItems.get(heroIdx % heroItems.size()) != it || entry == null) return;
            if (entry.backdrop != null && !entry.backdrop.isEmpty()) ImageLoader.get(this).load(entry.backdrop, ivHeroBg);
            else if (entry.poster != null && !entry.poster.isEmpty()) ImageLoader.get(this).load(entry.poster, ivHeroBg);
            StringBuilder m = new StringBuilder();
            if (entry.year != null && !entry.year.isEmpty()) m.append(entry.year);
            if (entry.rating != null && !entry.rating.isEmpty()) { if (m.length() > 0) m.append("  ·  "); m.append("★ ").append(entry.rating); }
            tvHeroMeta.setText(m.toString());
            if (entry.overview != null && !entry.overview.isEmpty()) tvHeroOver.setText(entry.overview);
        });
    }

    private void addHorizontalRail(String title, List<CatalogDb.Item> data, boolean isLive, boolean rankedTop10) {
        addHorizontalRailInto(homeRailsBox, title, data, isLive, rankedTop10);
    }

    private void addHorizontalRailInto(LinearLayout parent, String title, List<CatalogDb.Item> data, boolean isLive, boolean rankedTop10) {
        TextView hdr = new TextView(this);
        hdr.setText(title);
        hdr.setTextColor(Color.parseColor("#F5F7FA"));
        hdr.setTextSize(16);
        hdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hdr.setPadding(dp(18), dp(18), dp(18), dp(10));
        parent.addView(hdr);

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rv.setPadding(dp(14), 0, dp(14), 0);
        rv.setClipToPadding(false);
        rv.setNestedScrollingEnabled(false);
        rv.setAdapter(new RailAdapter(data, isLive, rankedTop10));
        parent.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ---------- EXPLORE TAB (Clean Category Picker Dialog + Grid) ----------
    private void openExploreTab(int type, String label) {
        expType = type;
        expGroup = "Todos";
        tvExpTitle.setText(label);
        tvExpCatBtn.setText("Categorias ▾");
        rvExpGrid.setLayoutManager(new GridLayoutManager(this, type == 0 ? 2 : 3));

        final boolean hideAdult = ApiClient.prefs(this).getBoolean("pref_hide_adult", false);
        new Thread(() -> {
            List<String> g = CatalogDb.get(this).getGroups(type);
            List<String> clean = new ArrayList<>();
            clean.add("Todos");
            clean.add("__FAV__");
            if (type == 0) clean.add("__REC__");
            else clean.add("__CONT__");
            for (String x : g) {
                if ("Todos".equals(x)) continue;
                if (hideAdult && ADULT_RE.matcher(x).find()) continue;
                clean.add(x);
            }
            runOnUiThread(() -> {
                expGroups.clear(); expGroups.addAll(clean);
                loadExploreSelection();
            });
        }).start();
    }

    private void openCategoryPicker() {
        if (expGroups.isEmpty()) return;
        final String[] labels = new String[expGroups.size()];
        for (int i = 0; i < expGroups.size(); i++) {
            String g = expGroups.get(i);
            labels[i] = "__FAV__".equals(g) ? "Minha Lista (Favoritos)"
                    : "__REC__".equals(g) ? "Canais Recentes"
                    : "__CONT__".equals(g) ? "Continuar assistindo"
                    : cleanGroup(g);
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Escolher categoria")
                .setItems(labels, (d, which) -> {
                    expGroup = expGroups.get(which);
                    tvExpCatBtn.setText(labels[which] + " ▾");
                    loadExploreSelection();
                }).show();
    }

    private void loadExploreSelection() {
        expOffset = 0;
        expItems.clear();
        expAdapter.notifyDataSetChanged();
        final int t = expType;
        if ("__FAV__".equals(expGroup)) {
            expHasMore = false;
            new Thread(() -> {
                List<CatalogDb.Item> r = CatalogDb.get(this).getFavoritesByType(t);
                runOnUiThread(() -> { expItems.addAll(r); expAdapter.notifyDataSetChanged(); });
            }).start();
            return;
        }
        if ("__REC__".equals(expGroup)) {
            expHasMore = false;
            new Thread(() -> {
                List<CatalogDb.Item> r = CatalogDb.get(this).getLiveRecent(25);
                runOnUiThread(() -> { expItems.addAll(r); expAdapter.notifyDataSetChanged(); });
            }).start();
            return;
        }
        if ("__CONT__".equals(expGroup)) {
            expHasMore = false;
            new Thread(() -> {
                List<CatalogDb.Item> r = CatalogDb.get(this).getContinueByType(t, 40);
                runOnUiThread(() -> { expItems.addAll(r); expAdapter.notifyDataSetChanged(); });
            }).start();
            return;
        }
        expHasMore = true;
        loadExploreNextPage();
    }

    private void loadExploreNextPage() {
        if (expLoading || !expHasMore) return;
        expLoading = true;
        final int t = expType, off = expOffset;
        final String g = expGroup;
        final boolean capAll = (t != 0 && "Todos".equals(g));
        final int lim = capAll ? Math.min(PAGE_SIZE, Math.max(0, ALL_CAP - off)) : PAGE_SIZE;
        if (lim <= 0) { expLoading = false; expHasMore = false; return; }
        new Thread(() -> {
            List<CatalogDb.Item> page = CatalogDb.get(this).queryPage(t, g, lim, off);
            runOnUiThread(() -> {
                expLoading = false;
                if (expType != t || !g.equals(expGroup)) return;
                int st = expItems.size();
                expItems.addAll(page);
                expOffset += page.size();
                expHasMore = (page.size() == lim) && (!capAll || expOffset < ALL_CAP);
                expAdapter.notifyItemRangeInserted(st, page.size());
            });
        }).start();
    }

    private void openItem(CatalogDb.Item it) {
        if (it.type == 2) {
            Intent i = new Intent(this, SeriesActivity.class);
            i.putExtra("series_name", it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
            i.putExtra("logo", it.logo);
            startActivity(i);
        } else if (it.type == 1) {
            Intent i = new Intent(this, MovieDetailActivity.class);
            i.putExtra("title", it.name); i.putExtra("url", it.url);
            i.putExtra("logo", it.logo); i.putExtra("group", it.grp);
            startActivity(i);
        } else {
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("title", it.name); i.putExtra("url", it.url);
            i.putExtra("type", 0); i.putExtra("group", it.grp); i.putExtra("logo", it.logo);
            startActivity(i);
        }
    }

    // ---------- Version & Update ----------
    private void checkVersionAsync() {
        final SharedPreferences sp = ApiClient.prefs(this);
        final String tok = sp.getString("token", "");
        if (tok.isEmpty()) return;
        new Thread(() -> {
            ApiClient.ApiResult r = ApiClient.checkVersion(this, tok);
            if (r.code == 401 || r.code == 403) {
                runOnUiThread(() -> {
                    sp.edit().remove("token").putBoolean("catalog_ready", false).apply();
                    CatalogDb.get(this).clearAll();
                    Intent i = new Intent(this, LoginActivity.class);
                    i.putExtra("force_login", true);
                    startActivity(i);
                    finish();
                });
                return;
            }
            if (r.code == 200 && r.json != null) {
                String notice = r.json.optString("notice", "").trim();
                String note = r.json.optString("user_note", "").trim();
                String exp = r.json.optString("expires_at", "").trim();
                JSONArray tk = r.json.optJSONArray("tmdb_keys");
                JSONArray ok = r.json.optJSONArray("omdb_keys");
                SharedPreferences.Editor ed = sp.edit();
                if (!"null".equals(note) && !note.isEmpty()) ed.putString("user_note", note);
                if (!"null".equals(exp)) ed.putString("expires_at", exp);
                if (tk != null && tk.length() > 0) ed.putString("tmdb_keys", tk.toString());
                if (ok != null && ok.length() > 0) ed.putString("omdb_keys", ok.toString());
                ed.apply();
                runOnUiThread(() -> {
                    if (!notice.isEmpty() && !"null".equals(notice)) {
                        tvHomeNotice.setText("Aviso  ·  " + notice);
                        tvHomeNotice.setVisibility(View.VISIBLE);
                    }
                });
            }
        }).start();
    }

    private void checkMobileUpdateAsync() {
        final SharedPreferences sp = ApiClient.prefs(this);
        final long now = System.currentTimeMillis();
        if (now - sp.getLong("mob_upd_last", 0) < 6L * 3600L * 1000L) return;
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/app-version.json?t=" + now).openConnection();
                c.setConnectTimeout(8000); c.setReadTimeout(8000);
                if (c.getResponseCode() != 200) return;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                final long remote = j.optLong("versionCode", 0);
                final String name = j.optString("name", "");
                final String url = j.optString("url", ApiClient.SITE + "/Surubim.apk");
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                long local = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                sp.edit().putLong("mob_upd_last", now).apply();
                boolean snoozed = sp.getLong("mob_upd_skip", 0) == remote && now < sp.getLong("mob_upd_until", 0);
                if (remote > local && !snoozed && url.startsWith("https://")) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Runnable snz = () -> sp.edit().putLong("mob_upd_skip", remote).putLong("mob_upd_until", System.currentTimeMillis() + 24L * 3600L * 1000L).apply();
                        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("Nova versão disponível")
                                .setMessage("Surubim " + name + " disponível para download.")
                                .setPositiveButton("Baixar", (d, w) -> { snz.run(); try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {} })
                                .setNegativeButton("Depois", (d, w) -> snz.run()).show();
                    });
                }
            } catch (Exception ignored) {
            } finally { if (c != null) c.disconnect(); }
        }).start();
    }

    // ---------- Adapters (Horizontal Cinema Rails + Top 10 Numbers + Clean Grid) ----------
    private interface BoolSupplier { boolean get(); }

    private class RailAdapter extends RecyclerView.Adapter<RailAdapter.VH> {
        final List<CatalogDb.Item> data;
        final boolean isLive, ranked;
        RailAdapter(List<CatalogDb.Item> d, boolean live, boolean r) { data = d; isLive = live; ranked = r; }

        class VH extends RecyclerView.ViewHolder {
            final LinearLayout wrap;
            final TextView tvRank, tvTitle;
            final ImageView img;
            final ProgressBar pb;
            VH(LinearLayout w, TextView rk, ImageView im, ProgressBar p, TextView tt) {
                super(w); wrap = w; tvRank = rk; img = im; pb = p; tvTitle = tt;
            }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            LinearLayout wrap = new LinearLayout(p.getContext());
            wrap.setOrientation(LinearLayout.HORIZONTAL);
            wrap.setGravity(Gravity.BOTTOM);
            RecyclerView.LayoutParams wlp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.rightMargin = dp(10);
            wrap.setLayoutParams(wlp);

            TextView rk = null;
            if (ranked) {
                rk = new TextView(p.getContext());
                rk.setTextColor(Color.parseColor("#D9A441"));
                rk.setTextSize(46);
                rk.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
                rk.setPadding(dp(2), 0, dp(4), 0);
                wrap.addView(rk);
            }

            int w = isLive ? dp(156) : dp(116);
            int h = isLive ? dp(96) : dp(172);
            FrameLayout card = new FrameLayout(p.getContext());
            card.setBackgroundResource(R.drawable.bg_poster_card);
            card.setClipToOutline(true);

            ImageView iv = new ImageView(p.getContext());
            iv.setScaleType(isLive ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            if (isLive) iv.setPadding(dp(12), dp(10), dp(12), dp(26));
            card.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View scrim = new View(p.getContext());
            scrim.setBackgroundResource(R.drawable.bg_poster_scrim);
            card.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52), Gravity.BOTTOM));

            ProgressBar pb = new ProgressBar(p.getContext(), null, android.R.attr.progressBarStyleSmall);
            pb.setVisibility(View.GONE);
            card.addView(pb, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));

            TextView tv = new TextView(p.getContext());
            tv.setTextColor(Color.WHITE); tv.setTextSize(11); tv.setMaxLines(2); tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(7), dp(3), dp(7), dp(6));
            card.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            wrap.addView(card, new LinearLayout.LayoutParams(w, h));
            return new VH(wrap, rk, iv, pb, tv);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = data.get(pos);
            if (h.tvRank != null) h.tvRank.setText(String.valueOf(pos + 1));
            h.tvTitle.setText(it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
            if (isLive || it.type == 0) {
                h.pb.setVisibility(View.GONE);
                ImageLoader.get(MainActivity.this).load(it.logo, h.img);
            } else {
                String q = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                TmdbClient.loadCardPoster(MainActivity.this, it.type, q, it.logo, h.img, h.pb);
            }
            h.wrap.setOnClickListener(v -> openItem(it));
        }
        @Override public int getItemCount() { return data.size(); }
    }

    private class GridAdapter extends RecyclerView.Adapter<GridAdapter.VH> {
        final List<CatalogDb.Item> list;
        final BoolSupplier liveMode;
        GridAdapter(List<CatalogDb.Item> l, BoolSupplier lm) { list = l; liveMode = lm; }

        class VH extends RecyclerView.ViewHolder {
            final FrameLayout box; final ImageView img; final ProgressBar pb; final TextView tv;
            VH(FrameLayout b, ImageView i, ProgressBar p, TextView t) { super(b); box = b; img = i; pb = p; tv = t; }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            boolean isL = liveMode.get();
            FrameLayout box = new FrameLayout(p.getContext());
            box.setBackgroundResource(R.drawable.bg_poster_card);
            box.setClipToOutline(true);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, isL ? dp(108) : dp(172));
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            box.setLayoutParams(lp);

            ImageView iv = new ImageView(p.getContext());
            iv.setScaleType(isL ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            if (isL) iv.setPadding(dp(12), dp(10), dp(12), dp(28));
            box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View scrim = new View(p.getContext());
            scrim.setBackgroundResource(R.drawable.bg_poster_scrim);
            box.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54), Gravity.BOTTOM));

            ProgressBar pb = new ProgressBar(p.getContext(), null, android.R.attr.progressBarStyleSmall);
            pb.setVisibility(View.GONE);
            box.addView(pb, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));

            TextView tv = new TextView(p.getContext());
            tv.setTextColor(Color.WHITE); tv.setTextSize(11); tv.setMaxLines(2); tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(8), dp(4), dp(8), dp(6));
            box.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
            return new VH(box, iv, pb, tv);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = list.get(pos);
            h.tv.setText(it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
            if (it.type == 0) {
                h.pb.setVisibility(View.GONE);
                ImageLoader.get(MainActivity.this).load(it.logo, h.img);
            } else {
                String q = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                TmdbClient.loadCardPoster(MainActivity.this, it.type, q, it.logo, h.img, h.pb);
            }
            h.box.setOnClickListener(v -> openItem(it));
            h.box.setOnLongClickListener(v -> {
                boolean fav = CatalogDb.get(MainActivity.this).toggleFavorite(it);
                Toast.makeText(MainActivity.this, fav ? "Adicionado à Minha Lista" : "Removido da Minha Lista", Toast.LENGTH_SHORT).show();
                return true;
            });
        }
        @Override public int getItemCount() { return list.size(); }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
