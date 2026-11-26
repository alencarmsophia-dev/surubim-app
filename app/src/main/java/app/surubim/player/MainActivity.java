package app.surubim.player;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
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
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity {
    private static final int PAGE_SIZE = 60;
    private static final int ALL_TAB_CAP = 120;
    private static final String SPECIAL_FAV = "__FAV__";
    private static final String SPECIAL_CONT = "__CONT__";
    private static final String SPECIAL_RECENT = "__RECENT__";
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");
    private static final Pattern ADULT_RE = Pattern.compile("(?i)\\b(adult|adulto|adultos|xxx|porn|18\\+|\\+18|erotic|erotico|hot|sexy|playboy|brazzers|xvideos)\\b");
    private static final String[] ASPECT_LABELS = {"Ajustar (padrão)", "Preencher tela", "Zoom"};
    private static final String[] BUFFER_LABELS = {"Rápido (Baixa RAM)", "Equilibrado", "Alto (Mais estável)"};

    private int currentTab = 1; // 0=Ao Vivo, 1=Filmes, 2=Séries, 3=Perfil
    private String currentGroup = "Todos";
    private String activeQuery = "";
    private int currentOffset = 0;
    private boolean hasMore = false;
    private boolean loadingPage = false;
    private boolean suppressSearch = false;

    private final List<String> groups = new ArrayList<>();
    private final List<CatalogDb.Item> items = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicInteger searchSeq = new AtomicInteger(0);
    private Runnable pendingSearch;

    private TextView tvTopTitle, tvNotice, tvSyncStage, tvSyncPct;
    private EditText etSearch;
    private LinearLayout searchBar, catalogWrap, syncBox;
    private ScrollView profileWrap;
    private ProgressBar pbSync;
    private RecyclerView rvChips, rvGrid;
    private ChipAdapter chipAdapter;
    private GridAdapter gridAdapter;
    private final LinearLayout[] navBtns = new LinearLayout[4];
    private final ImageView[] navIcons = new ImageView[4];
    private final TextView[] navLabels = new TextView[4];

    // Profile/Settings value labels
    private TextView valAspect, valBuffer, valAutoNext, valHideAdult, valPin, tvAccInfo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        checkVersionAsync();
        checkMobileUpdateAsync();
        selectTab(1); // Abre direto em Filmes (vitrine visual forte!)
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    private String tabLabel(int t) {
        return t == 0 ? "Ao Vivo" : t == 1 ? "Filmes" : t == 2 ? "Séries" : "Perfil";
    }

    private static String cleanGroupLabel(String raw) {
        if (raw == null) return "";
        String c = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        return c.isEmpty() ? raw.trim() : c;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#080A0F"));

        // 1. Barra Superior limpa
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(18), dp(14), dp(18), dp(10));

        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_brand_mark);
        top.addView(mark, new LinearLayout.LayoutParams(dp(24), dp(24)));

        tvTopTitle = new TextView(this);
        tvTopTitle.setText("Filmes");
        tvTopTitle.setTextColor(Color.WHITE);
        tvTopTitle.setTextSize(20);
        tvTopTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTopTitle.setPadding(dp(10), 0, 0, 0);
        top.addView(tvTopTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        root.addView(top);

        // 2. Faixa de aviso global (se houver)
        tvNotice = new TextView(this);
        tvNotice.setBackgroundResource(R.drawable.bg_card);
        tvNotice.setTextColor(Color.parseColor("#E5B85C"));
        tvNotice.setTextSize(12);
        tvNotice.setPadding(dp(14), dp(8), dp(14), dp(8));
        tvNotice.setVisibility(View.GONE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(dp(16), 0, dp(16), dp(8));
        root.addView(tvNotice, nlp);

        // 3. Barra de busca instantânea (escondida no Perfil e durante sync)
        searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackgroundResource(R.drawable.bg_card);
        searchBar.setPadding(dp(12), dp(4), dp(10), dp(4));

        ImageView icS = new ImageView(this);
        icS.setImageResource(R.drawable.ic_search);
        searchBar.addView(icS, new LinearLayout.LayoutParams(dp(20), dp(20)));

        etSearch = new EditText(this);
        etSearch.setHint("Buscar em todo o catálogo...");
        etSearch.setHintTextColor(Color.parseColor("#667085"));
        etSearch.setTextColor(Color.WHITE);
        etSearch.setTextSize(14);
        etSearch.setSingleLine(true);
        etSearch.setBackgroundColor(Color.TRANSPARENT);
        etSearch.setPadding(dp(10), dp(8), dp(8), dp(8));
        searchBar.addView(etSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnClr = new TextView(this);
        btnClr.setText("Limpar");
        btnClr.setTextColor(Color.parseColor("#8A94A6"));
        btnClr.setTextSize(12);
        btnClr.setPadding(dp(8), dp(6), dp(4), dp(6));
        btnClr.setOnClickListener(v -> clearSearch());
        searchBar.addView(btnClr);

        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.setMargins(dp(16), 0, dp(16), dp(10));
        root.addView(searchBar, sblp);

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (suppressSearch || currentTab == 3) return;
                if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
                final String q = s != null ? s.toString().trim() : "";
                if (q.isEmpty()) {
                    if (!activeQuery.isEmpty()) {
                        activeQuery = "";
                        searchSeq.incrementAndGet();
                        loadCurrentSelection();
                    }
                    return;
                }
                pendingSearch = () -> executeSearch(q);
                handler.postDelayed(pendingSearch, 200);
            }
        });

        // 4. Área central (Sync / Catálogo / Perfil)
        FrameLayout center = new FrameLayout(this);
        root.addView(center, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 4a. Tela de carregamento centralizada
        syncBox = new LinearLayout(this);
        syncBox.setOrientation(LinearLayout.VERTICAL);
        syncBox.setGravity(Gravity.CENTER);
        syncBox.setVisibility(View.GONE);
        ImageView syncLogo = new ImageView(this);
        syncLogo.setImageResource(R.drawable.ic_brand_mark);
        syncBox.addView(syncLogo, new LinearLayout.LayoutParams(dp(44), dp(44)));
        tvSyncStage = new TextView(this);
        tvSyncStage.setTextColor(Color.WHITE);
        tvSyncStage.setTextSize(18);
        tvSyncStage.setGravity(Gravity.CENTER);
        tvSyncStage.setPadding(0, dp(14), 0, dp(4));
        syncBox.addView(tvSyncStage);
        tvSyncPct = new TextView(this);
        tvSyncPct.setTextColor(Color.parseColor("#D9A441"));
        tvSyncPct.setTextSize(13);
        tvSyncPct.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        syncBox.addView(tvSyncPct);
        pbSync = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pbSync.setMax(100);
        pbSync.getProgressDrawable().setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(dp(240), dp(6));
        pblp.topMargin = dp(12);
        syncBox.addView(pbSync, pblp);
        center.addView(syncBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 4b. Catálogo (Chips horizontais + Grade)
        catalogWrap = new LinearLayout(this);
        catalogWrap.setOrientation(LinearLayout.VERTICAL);

        rvChips = new RecyclerView(this);
        rvChips.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvChips.setPadding(dp(14), 0, dp(14), dp(8));
        rvChips.setClipToPadding(false);
        chipAdapter = new ChipAdapter();
        rvChips.setAdapter(chipAdapter);
        catalogWrap.addView(rvChips, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        rvGrid = new RecyclerView(this);
        rvGrid.setPadding(dp(12), dp(2), dp(12), dp(14));
        rvGrid.setClipToPadding(false);
        gridAdapter = new GridAdapter();
        rvGrid.setAdapter(gridAdapter);
        rvGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (!loadingPage && hasMore && activeQuery.isEmpty()
                        && !SPECIAL_FAV.equals(currentGroup) && !SPECIAL_CONT.equals(currentGroup) && !SPECIAL_RECENT.equals(currentGroup)) {
                    RecyclerView.LayoutManager lm = rv.getLayoutManager();
                    if (lm instanceof GridLayoutManager) {
                        int last = ((GridLayoutManager) lm).findLastVisibleItemPosition();
                        if (last >= items.size() - 9) loadNextPage();
                    }
                }
            }
        });
        catalogWrap.addView(rvGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        center.addView(catalogWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 4c. Perfil e Configurações IPTV
        profileWrap = buildProfileTab();
        profileWrap.setVisibility(View.GONE);
        center.addView(profileWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 5. Barra de Navegação Inferior (4 abas nativas)
        View navDiv = new View(this);
        navDiv.setBackgroundColor(Color.parseColor("#1D2434"));
        root.addView(navDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout bottomNav = new LinearLayout(this);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setBackgroundColor(Color.parseColor("#0B0E15"));
        bottomNav.setPadding(0, dp(8), 0, dp(10));

        int[] icons = {R.drawable.ic_live, R.drawable.ic_movies, R.drawable.ic_series, R.drawable.ic_settings};
        String[] names = {"Ao Vivo", "Filmes", "Séries", "Perfil"};
        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            LinearLayout b = new LinearLayout(this);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER);
            b.setClickable(true);
            b.setOnClickListener(v -> selectTab(tabIdx));

            ImageView iv = new ImageView(this);
            iv.setImageResource(icons[i]);
            b.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));

            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setTextSize(11);
            tv.setPadding(0, dp(4), 0, 0);
            b.addView(tv);

            navBtns[i] = b; navIcons[i] = iv; navLabels[i] = tv;
            bottomNav.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(bottomNav, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private ScrollView buildProfileTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(6), dp(16), dp(24));
        sv.addView(col, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Card Conta
        LinearLayout accCard = new LinearLayout(this);
        accCard.setOrientation(LinearLayout.VERTICAL);
        accCard.setBackgroundResource(R.drawable.bg_card);
        accCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        TextView accK = new TextView(this);
        accK.setText("SUA CONTA");
        accK.setTextColor(Color.parseColor("#D9A441"));
        accK.setTextSize(11);
        accK.setLetterSpacing(0.15f);
        accK.setTypeface(Typeface.DEFAULT_BOLD);
        accCard.addView(accK);

        tvAccInfo = new TextView(this);
        tvAccInfo.setTextColor(Color.parseColor("#DCE2EE"));
        tvAccInfo.setTextSize(14);
        tvAccInfo.setLineSpacing(dp(4), 1f);
        tvAccInfo.setPadding(0, dp(8), 0, 0);
        accCard.addView(tvAccInfo);
        col.addView(accCard);

        col.addView(makeSecLabel("REPRODUTOR DE VÍDEO"));
        valAspect = addSettingRow(col, "Proporção padrão da tela", "Formato inicial do vídeo", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putInt("pref_aspect", (sp.getInt("pref_aspect", 0) + 1) % 3).apply();
            refreshProfileUi();
        });
        valBuffer = addSettingRow(col, "Perfil de buffer", "Ajuste para internet móvel ou Wi-Fi", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putInt("pref_buffer", (sp.getInt("pref_buffer", 0) + 1) % 3).apply();
            refreshProfileUi();
        });
        valAutoNext = addSettingRow(col, "Próximo episódio automático", "Avança ao terminar o episódio", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putBoolean("pref_auto_next", !sp.getBoolean("pref_auto_next", true)).apply();
            refreshProfileUi();
        });

        col.addView(makeSecLabel("CONTROLE PARENTAL"));
        valHideAdult = addSettingRow(col, "Ocultar categorias adultas (+18)", "Protegido por PIN de 4 dígitos", v -> handleToggleAdult());
        valPin = addSettingRow(col, "PIN do Controle Parental", "Definir, alterar ou remover PIN", v -> handleManagePin());

        col.addView(makeSecLabel("CATÁLOGO E SISTEMA"));
        addSettingRow(col, "Atualizar catálogo", "Recarrega canais, filmes e séries", v -> {
            CatalogDb.get(this).clearItemsOnly();
            ApiClient.prefs(this).edit()
                    .putBoolean("loaded_0", false).putBoolean("loaded_1", false).putBoolean("loaded_2", false).apply();
            Toast.makeText(this, "Catálogo limpo. Será atualizado ao abrir cada aba.", Toast.LENGTH_LONG).show();
        }).setText("Atualizar");

        addSettingRow(col, "Limpar cache de capas", "Libera espaço em disco no celular", v -> {
            new Thread(() -> {
                File dir = new File(getCacheDir(), "img_cache");
                if (dir.exists() && dir.isDirectory()) {
                    File[] fs = dir.listFiles();
                    if (fs != null) for (File f : fs) f.delete();
                }
            }).start();
            Toast.makeText(this, "Cache de capas limpo.", Toast.LENGTH_SHORT).show();
        }).setText("Limpar");

        TextView btnLogout = new TextView(this);
        btnLogout.setText("Sair da conta");
        btnLogout.setGravity(Gravity.CENTER);
        btnLogout.setTextColor(Color.parseColor("#E07A7A"));
        btnLogout.setTextSize(15);
        btnLogout.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnLogout.setBackgroundResource(R.drawable.bg_card);
        btnLogout.setPadding(0, dp(14), 0, dp(14));
        btnLogout.setOnClickListener(v -> confirmLogout());
        LinearLayout.LayoutParams lolp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lolp.topMargin = dp(18);
        col.addView(btnLogout, lolp);

        return sv;
    }

    private TextView makeSecLabel(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(Color.parseColor("#D9A441"));
        tv.setTextSize(11);
        tv.setLetterSpacing(0.15f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(4), dp(18), 0, dp(8));
        return tv;
    }

    private TextView addSettingRow(LinearLayout parent, String title, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        row.setPadding(dp(16), dp(13), dp(16), dp(13));
        row.setOnClickListener(click);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText(title); t1.setTextColor(Color.WHITE); t1.setTextSize(14);
        texts.addView(t1);
        TextView t2 = new TextView(this);
        t2.setText(sub); t2.setTextColor(Color.parseColor("#7D879A")); t2.setTextSize(12);
        texts.addView(t2);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(this);
        val.setTextColor(Color.parseColor("#D9A441"));
        val.setTextSize(13);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setPadding(dp(10), 0, 0, 0);
        row.addView(val);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(row, lp);
        return val;
    }

    private void refreshProfileUi() {
        SharedPreferences sp = ApiClient.prefs(this);
        String name = sp.getString("user_note", "").trim();
        String exp = formatExpiry(sp.getString("expires_at", ""));
        String verStr = installedVersionName() + " (build " + installedVersionCode() + ")";
        tvAccInfo.setText("Usuário: " + sp.getString("username", "-")
                + (name.isEmpty() ? "" : ("\nNome: " + name))
                + "\nValidade: " + exp
                + "\nCatálogo: " + sp.getString("pkg_name", "-") + " (v" + sp.getInt("version", 0) + ")"
                + "\nVersão: v" + verStr);

        valAspect.setText(ASPECT_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_aspect", 0)))]);
        valBuffer.setText(BUFFER_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_buffer", 0)))]);
        valAutoNext.setText(sp.getBoolean("pref_auto_next", true) ? "Ativado" : "Desativado");
        valHideAdult.setText(sp.getBoolean("pref_hide_adult", false) ? "Ativado" : "Desativado");
        String pin = sp.getString("pref_parental_pin", "");
        valPin.setText(pin.length() == 4 ? "Configurado" : "Não definido");
    }

    private void selectTab(int tab) {
        currentTab = tab;
        tvTopTitle.setText(tabLabel(tab));
        for (int i = 0; i < 4; i++) {
            boolean on = (i == tab);
            int col = on ? Color.parseColor("#D9A441") : Color.parseColor("#7D879A");
            navIcons[i].setColorFilter(col, PorterDuff.Mode.SRC_IN);
            navLabels[i].setTextColor(col);
            navLabels[i].setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        }
        if (tab == 3) {
            searchBar.setVisibility(View.GONE);
            syncBox.setVisibility(View.GONE);
            catalogWrap.setVisibility(View.GONE);
            profileWrap.setVisibility(View.VISIBLE);
            refreshProfileUi();
            return;
        }
        profileWrap.setVisibility(View.GONE);
        activeQuery = "";
        suppressSearch = true;
        etSearch.setText("");
        etSearch.setHint("Buscar em " + tabLabel(tab) + "...");
        suppressSearch = false;
        rvGrid.setLayoutManager(new GridLayoutManager(this, tab == 0 ? 2 : 3));
        ensureTabLoaded(tab);
    }

    private void ensureTabLoaded(final int tab) {
        final SharedPreferences sp = ApiClient.prefs(this);
        final String tok = sp.getString("token", "");
        if (tok.isEmpty()) { finish(); return; }

        if (sp.getBoolean("loaded_" + tab, false) && CatalogDb.get(this).countByType(tab) > 0) {
            syncBox.setVisibility(View.GONE);
            searchBar.setVisibility(View.VISIBLE);
            catalogWrap.setVisibility(View.VISIBLE);
            loadGroupsAndFirstPage(tab);
            return;
        }

        searchBar.setVisibility(View.GONE);
        catalogWrap.setVisibility(View.GONE);
        syncBox.setVisibility(View.VISIBLE);
        tvSyncStage.setText("Preparando " + tabLabel(tab));
        tvSyncPct.setText("5%");
        pbSync.setProgress(5);

        new Thread(() -> {
            try {
                ApiClient.ApiResult res = ApiClient.getSignedUrls(this, tok);
                if (res.code == 401 || res.code == 403) {
                    runOnUiThread(() -> {
                        Toast.makeText(this, res.error != null ? res.error : "Sessão encerrada.", Toast.LENGTH_LONG).show();
                        forceLogout();
                    });
                    return;
                }
                if (res.code != 200 || res.json == null) throw new Exception(res.error != null ? res.error : "Erro ao obter catálogo");
                JSONObject cat = res.json.getJSONObject("catalog");
                CatalogDb.get(this).importOnlyType(cat.getString("url"), tab, cat.optLong("size", 0), (n, pct) -> runOnUiThread(() -> {
                    int p = Math.max(8, pct);
                    pbSync.setProgress(p);
                    tvSyncPct.setText(p + "%");
                }));
                sp.edit().putBoolean("loaded_" + tab, true)
                        .putInt("version", res.json.optInt("version", sp.getInt("version", 1))).apply();
                runOnUiThread(() -> {
                    if (currentTab != tab) return;
                    syncBox.setVisibility(View.GONE);
                    searchBar.setVisibility(View.VISIBLE);
                    catalogWrap.setVisibility(View.VISIBLE);
                    loadGroupsAndFirstPage(tab);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (currentTab != tab) return;
                    syncBox.setVisibility(View.GONE);
                    searchBar.setVisibility(View.VISIBLE);
                    catalogWrap.setVisibility(View.VISIBLE);
                    Toast.makeText(this, "Falha ao carregar: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void loadGroupsAndFirstPage(final int tab) {
        final boolean hideAdult = ApiClient.prefs(this).getBoolean("pref_hide_adult", false);
        new Thread(() -> {
            List<String> dbGroups = CatalogDb.get(this).getGroups(tab);
            List<String> built = new ArrayList<>();
            built.add(SPECIAL_FAV);
            built.add(tab == 0 ? SPECIAL_RECENT : SPECIAL_CONT);
            for (String g : dbGroups) {
                if (hideAdult && !"Todos".equals(g) && ADULT_RE.matcher(g).find()) continue;
                built.add(g);
            }
            runOnUiThread(() -> {
                if (currentTab != tab) return;
                groups.clear();
                groups.addAll(built);
                currentGroup = "Todos";
                chipAdapter.notifyDataSetChanged();
                loadCurrentSelection();
            });
        }).start();
    }

    private void loadCurrentSelection() {
        currentOffset = 0;
        items.clear();
        gridAdapter.notifyDataSetChanged();
        final int tab = currentTab;

        if (SPECIAL_FAV.equals(currentGroup)) {
            hasMore = false;
            new Thread(() -> {
                List<CatalogDb.Item> favs = CatalogDb.get(this).getFavoritesByType(tab);
                runOnUiThread(() -> {
                    if (currentTab != tab) return;
                    items.addAll(favs);
                    gridAdapter.notifyDataSetChanged();
                    if (favs.isEmpty()) Toast.makeText(this, "Nenhum favorito em " + tabLabel(tab) + ".", Toast.LENGTH_SHORT).show();
                });
            }).start();
            return;
        }
        if (SPECIAL_RECENT.equals(currentGroup)) {
            hasMore = false;
            new Thread(() -> {
                List<CatalogDb.Item> rec = CatalogDb.get(this).getLiveRecent(20);
                runOnUiThread(() -> {
                    if (currentTab != tab) return;
                    items.addAll(rec);
                    gridAdapter.notifyDataSetChanged();
                });
            }).start();
            return;
        }
        if (SPECIAL_CONT.equals(currentGroup)) {
            hasMore = false;
            new Thread(() -> {
                List<CatalogDb.Item> cont = CatalogDb.get(this).getContinueByType(tab, 40);
                runOnUiThread(() -> {
                    if (currentTab != tab) return;
                    items.addAll(cont);
                    gridAdapter.notifyDataSetChanged();
                });
            }).start();
            return;
        }
        hasMore = true;
        loadNextPage();
    }

    private void loadNextPage() {
        if (loadingPage || !hasMore || currentTab == 3) return;
        loadingPage = true;
        final int tab = currentTab;
        final String grp = currentGroup;
        final int off = currentOffset;
        final boolean capAll = (tab != 0 && "Todos".equals(grp));
        final int lim = capAll ? Math.min(PAGE_SIZE, Math.max(0, ALL_TAB_CAP - off)) : PAGE_SIZE;
        if (lim <= 0) { loadingPage = false; hasMore = false; return; }

        new Thread(() -> {
            List<CatalogDb.Item> page = CatalogDb.get(this).queryPage(tab, grp, lim, off);
            runOnUiThread(() -> {
                loadingPage = false;
                if (currentTab != tab || !grp.equals(currentGroup) || !activeQuery.isEmpty()) return;
                int start = items.size();
                items.addAll(page);
                currentOffset += page.size();
                hasMore = (page.size() == lim) && (!capAll || currentOffset < ALL_TAB_CAP);
                gridAdapter.notifyItemRangeInserted(start, page.size());
            });
        }).start();
    }

    private void executeSearch(final String q) {
        activeQuery = q;
        final int tab = currentTab;
        final int seq = searchSeq.incrementAndGet();
        new Thread(() -> {
            List<CatalogDb.Item> found = CatalogDb.get(this).searchByType(tab, q, 80);
            runOnUiThread(() -> {
                if (seq != searchSeq.get() || currentTab != tab) return;
                items.clear();
                items.addAll(found);
                hasMore = false;
                gridAdapter.notifyDataSetChanged();
            });
        }).start();
    }

    private void clearSearch() {
        if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
        searchSeq.incrementAndGet();
        if (activeQuery.isEmpty() && etSearch.getText().length() == 0) return;
        activeQuery = "";
        suppressSearch = true;
        etSearch.setText("");
        suppressSearch = false;
        loadCurrentSelection();
    }

    private void openItem(CatalogDb.Item it) {
        if (it.type == 2) {
            Intent i = new Intent(this, SeriesActivity.class);
            i.putExtra("series_name", it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
            i.putExtra("logo", it.logo);
            startActivity(i);
        } else if (it.type == 1) {
            Intent i = new Intent(this, MovieDetailActivity.class);
            i.putExtra("title", it.name);
            i.putExtra("url", it.url);
            i.putExtra("logo", it.logo);
            i.putExtra("group", it.grp);
            startActivity(i);
        } else {
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("title", it.name);
            i.putExtra("url", it.url);
            i.putExtra("type", 0);
            i.putExtra("group", it.grp);
            i.putExtra("logo", it.logo);
            startActivity(i);
        }
    }

    // ---------- Parental PIN ----------
    private void handleToggleAdult() {
        final SharedPreferences sp = ApiClient.prefs(this);
        final boolean cur = sp.getBoolean("pref_hide_adult", false);
        final String pin = sp.getString("pref_parental_pin", "");
        if (!cur) {
            if (pin.length() != 4) {
                promptSetPin("Criar PIN de 4 dígitos", () -> {
                    sp.edit().putBoolean("pref_hide_adult", true).apply();
                    refreshProfileUi();
                });
            } else {
                sp.edit().putBoolean("pref_hide_adult", true).apply();
                refreshProfileUi();
            }
        } else {
            if (pin.length() == 4) {
                promptVerifyPin("Desativar bloqueio +18", () -> {
                    sp.edit().putBoolean("pref_hide_adult", false).apply();
                    refreshProfileUi();
                });
            } else {
                sp.edit().putBoolean("pref_hide_adult", false).apply();
                refreshProfileUi();
            }
        }
    }

    private void handleManagePin() {
        final SharedPreferences sp = ApiClient.prefs(this);
        final String pin = sp.getString("pref_parental_pin", "");
        if (pin.length() != 4) {
            promptSetPin("Definir PIN parental", this::refreshProfileUi);
        } else {
            promptVerifyPin("Remover PIN parental", () -> {
                sp.edit().remove("pref_parental_pin").apply();
                refreshProfileUi();
                Toast.makeText(this, "PIN removido.", Toast.LENGTH_SHORT).show();
            });
        }
    }

    private EditText makePinInput() {
        EditText et = new EditText(this);
        et.setHint("0000"); et.setTextColor(Color.WHITE); et.setTextSize(20);
        et.setGravity(Gravity.CENTER); et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        return et;
    }

    private void promptSetPin(String title, Runnable onDone) {
        final EditText et = makePinInput();
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setMessage("Digite 4 números:").setView(et)
                .setPositiveButton("Salvar", (d, w) -> {
                    String val = et.getText().toString().trim();
                    if (val.length() != 4 || !val.matches("\\d{4}")) {
                        Toast.makeText(this, "Digite exatamente 4 números.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ApiClient.prefs(this).edit().putString("pref_parental_pin", val).apply();
                    if (onDone != null) onDone.run();
                }).setNegativeButton("Cancelar", null).show();
    }

    private void promptVerifyPin(String title, Runnable onOk) {
        final EditText et = makePinInput();
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setMessage("Digite seu PIN de 4 dígitos:").setView(et)
                .setPositiveButton("Confirmar", (d, w) -> {
                    String val = et.getText().toString().trim();
                    if (val.equals(ApiClient.prefs(this).getString("pref_parental_pin", ""))) {
                        if (onOk != null) onOk.run();
                    } else Toast.makeText(this, "PIN incorreto.", Toast.LENGTH_SHORT).show();
                }).setNegativeButton("Cancelar", null).show();
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Sair da conta").setMessage("Deseja desconectar este aparelho?")
                .setPositiveButton("Sair", (d, w) -> forceLogout())
                .setNegativeButton("Cancelar", null).show();
    }

    private void forceLogout() {
        ApiClient.prefs(this).edit().remove("token")
                .putBoolean("loaded_0", false).putBoolean("loaded_1", false).putBoolean("loaded_2", false).apply();
        CatalogDb.get(this).clearAll();
        Intent i = new Intent(this, LoginActivity.class);
        i.putExtra("force_login", true);
        startActivity(i);
        finish();
    }

    // ---------- Version & Update Check (Clean browser link — zero Play Protect flags!) ----------
    private void checkVersionAsync() {
        final SharedPreferences sp = ApiClient.prefs(this);
        final String tok = sp.getString("token", "");
        if (tok.isEmpty()) return;
        new Thread(() -> {
            ApiClient.ApiResult r = ApiClient.checkVersion(this, tok);
            if (r.code == 401 || r.code == 403) {
                runOnUiThread(() -> {
                    Toast.makeText(this, r.error != null ? r.error : "Sessão expirada.", Toast.LENGTH_LONG).show();
                    forceLogout();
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
                        tvNotice.setText("Aviso  ·  " + notice);
                        tvNotice.setVisibility(View.VISIBLE);
                    }
                });
            }
        }).start();
    }

    private long installedVersionCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return Long.MAX_VALUE; }
    }

    private String installedVersionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "2.0";
        } catch (Exception e) { return "2.0"; }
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
                sp.edit().putLong("mob_upd_last", now).apply();
                boolean snoozed = sp.getLong("mob_upd_skip", 0) == remote && now < sp.getLong("mob_upd_until", 0);
                if (remote > installedVersionCode() && !snoozed && url.startsWith("https://")) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Runnable snz = () -> sp.edit().putLong("mob_upd_skip", remote)
                                .putLong("mob_upd_until", System.currentTimeMillis() + 24L * 3600L * 1000L).apply();
                        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("Nova versão disponível")
                                .setMessage("Surubim " + name + " disponível para download.")
                                .setPositiveButton("Baixar", (d, w) -> {
                                    snz.run();
                                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
                                })
                                .setNegativeButton("Depois", (d, w) -> snz.run()).show();
                    });
                }
            } catch (Exception ignored) {
            } finally { if (c != null) c.disconnect(); }
        }).start();
    }

    private String formatExpiry(String iso) {
        if (iso == null || iso.trim().isEmpty() || "null".equals(iso)) return "Sem vencimento";
        if (iso.length() >= 10) {
            String[] p = iso.substring(0, 10).split("-");
            if (p.length == 3) return p[2] + "/" + p[1] + "/" + p[0];
        }
        return iso;
    }

    // ---------- Adapters ----------
    private class ChipAdapter extends RecyclerView.Adapter<ChipAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final TextView tv;
            VH(TextView t) { super(t); tv = t; }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            TextView tv = new TextView(p.getContext());
            tv.setTextSize(13);
            tv.setSingleLine(true);
            tv.setPadding(dp(14), dp(8), dp(14), dp(8));
            tv.setBackgroundResource(R.drawable.bg_chip);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            tv.setLayoutParams(lp);
            return new VH(tv);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            String g = groups.get(pos);
            String lbl = SPECIAL_FAV.equals(g) ? "Favoritos"
                    : SPECIAL_RECENT.equals(g) ? "Recentes"
                    : SPECIAL_CONT.equals(g) ? "Continuar"
                    : cleanGroupLabel(g);
            boolean sel = g.equals(currentGroup) && activeQuery.isEmpty();
            h.tv.setText(lbl);
            h.tv.setSelected(sel);
            h.tv.setTextColor(sel ? Color.parseColor("#14110A") : Color.parseColor("#DCE2EE"));
            h.tv.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
            h.tv.setOnClickListener(v -> {
                currentGroup = g;
                activeQuery = "";
                searchSeq.incrementAndGet();
                suppressSearch = true; etSearch.setText(""); suppressSearch = false;
                notifyDataSetChanged();
                loadCurrentSelection();
            });
        }
        @Override public int getItemCount() { return groups.size(); }
    }

    private class GridAdapter extends RecyclerView.Adapter<GridAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final FrameLayout box;
            final ImageView img;
            final ProgressBar loader;
            final TextView title;
            VH(FrameLayout b, ImageView i, ProgressBar l, TextView t) { super(b); box = b; img = i; loader = l; title = t; }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            int cardH = (currentTab == 0) ? dp(112) : dp(176);
            FrameLayout box = new FrameLayout(p.getContext());
            box.setBackgroundResource(R.drawable.bg_card);
            box.setPadding(dp(2), dp(2), dp(2), dp(2));
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cardH);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            box.setLayoutParams(lp);

            ImageView iv = new ImageView(p.getContext());
            iv.setScaleType(currentTab == 0 ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(Color.parseColor("#0D111A"));
            if (currentTab == 0) iv.setPadding(dp(12), dp(12), dp(12), dp(30));
            box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View scrim = new View(p.getContext());
            scrim.setBackgroundResource(R.drawable.bg_poster_scrim);
            box.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58), Gravity.BOTTOM));

            ProgressBar pb = new ProgressBar(p.getContext(), null, android.R.attr.progressBarStyleSmall);
            pb.setVisibility(View.GONE);
            box.addView(pb, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));

            TextView tv = new TextView(p.getContext());
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(11);
            tv.setMaxLines(2);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(8), dp(4), dp(8), dp(6));
            box.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            return new VH(box, iv, pb, tv);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = items.get(pos);
            h.title.setText(it.name);
            if (currentTab == 0) {
                h.loader.setVisibility(View.GONE);
                ImageLoader.get(MainActivity.this).load(it.logo, h.img);
            } else {
                String tmdbTitle = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                TmdbClient.loadCardPoster(MainActivity.this, it.type, tmdbTitle, it.logo, h.img, h.loader);
            }
            h.box.setOnClickListener(v -> openItem(it));
            h.box.setOnLongClickListener(v -> {
                boolean fav = CatalogDb.get(MainActivity.this).toggleFavorite(it);
                Toast.makeText(MainActivity.this, fav ? "Salvo em Favoritos" : "Removido dos Favoritos", Toast.LENGTH_SHORT).show();
                if (SPECIAL_FAV.equals(currentGroup)) loadCurrentSelection();
                return true;
            });
        }
        @Override public int getItemCount() { return items.size(); }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
