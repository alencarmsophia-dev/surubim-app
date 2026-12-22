package app.surubim.player;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Aba de Pesquisa Cinema OLED estilo Max (HBO Max) — 60 fps, 100% nativa Java.
 * - Barra retangular limpa (#1A1B20) com borda branca fina ao focar e zero bolhas extras
 * - Estado vazio: fileiras editoriais de pôsteres verticais 2:3 limpos com ⋮ discreto
 * - Loading minimalista centralizado (ponto pulsante sobre #000000)
 * - Resultados em lista vertical widescreen 16:9 com backdrop real, selo de tipo/nota, ano/temporadas e ⋮
 * - Bottom Sheet ⋮ completo (Sinopse, Minha Lista, Compartilhar, Mais Informações e Classifique: Amei/Gostei/Não é para mim)
 * - Blindagem completa do Perfil Kids e proteção contra reciclagem/concorrência via AtomicInteger
 */
public class MaxSearchController {

    public interface HostCallbacks {
        void onOpenItem(CatalogDb.Item item);
        void onRequestCloseTab();
    }

    // Tokens visuais fiéis ao vídeo de referência Max
    private static final int C_BG_OLED      = Color.parseColor("#000000");
    private static final int C_SEARCH_FILL  = Color.parseColor("#1A1B20");
    private static final int C_BORDER_IDLE  = Color.parseColor("#26FFFFFF");
    private static final int C_BORDER_FOCUS = Color.parseColor("#D4D4D8");
    private static final int C_CARD_PLACE   = Color.parseColor("#14151B");
    private static final int C_SHEET_BG     = Color.parseColor("#121318");
    private static final int C_DIVIDER      = Color.parseColor("#1FFFFFFF");
    private static final int C_WHITE        = Color.WHITE;
    private static final int C_TEXT_SEC     = Color.parseColor("#D4D4D8");
    private static final int C_TEXT_MUTED   = Color.parseColor("#9CA3AF");
    private static final int C_BADGE_BG     = Color.parseColor("#22242C");
    private static final int C_GOLD         = Color.parseColor("#E5B853");
    private static final int C_LIVE_RED     = Color.parseColor("#DC2626");

    private static final String PREF_RATINGS = "surubim_title_ratings";
    private static final long SEARCH_DEBOUNCE_MS = 220L;

    private static final class EditorialSection {
        final String title;
        final List<CatalogDb.Item> items;
        final int top10Count;

        EditorialSection(String title, List<CatalogDb.Item> items, int top10Count) {
            this.title = title;
            this.items = items;
            this.top10Count = top10Count;
        }
    }

    private final Activity activity;
    private final HostCallbacks host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger searchSeq = new AtomicInteger(0);
    private final AtomicInteger editorialSeq = new AtomicInteger(0);
    private final Map<String, Integer> seasonCountCache = new ConcurrentHashMap<>();
    private final RecyclerView.RecycledViewPool sharedPosterPool = new RecyclerView.RecycledViewPool();
    private final float density;

    // Views públicas / integradas com MainActivity
    private LinearLayout rootView;
    private LinearLayout topHeader;
    private LinearLayout searchBox;
    private GradientDrawable searchBoxBg;
    private EditText etSearch;
    private ImageButton btnClear;
    private RecyclerView rvEditorial;
    private RecyclerView rvResults;
    private FrameLayout loadingOverlay;
    private View loadingDot;
    private ObjectAnimator loadingAnim;
    private TextView emptyResultView;

    private EditorialRowAdapter editorialAdapter;
    private ResultsAdapter resultsAdapter;
    private final List<EditorialSection> editorialSections = new ArrayList<>();
    private final List<CatalogDb.Item> resultItems = new ArrayList<>();

    private Runnable pendingSearch;
    private boolean editorialLoaded = false;
    private boolean lastLoadedKidsState = false;
    private int bottomClearancePx;
    private Dialog activeSheetDialog;

    private final ViewOutlineProvider rounded4Outline;
    private final ViewOutlineProvider rounded6Outline;

    public MaxSearchController(Activity activity, HostCallbacks host) {
        this.activity = activity;
        this.host = host;
        this.density = activity.getResources().getDisplayMetrics().density;
        this.bottomClearancePx = dp(104);
        this.sharedPosterPool.setMaxRecycledViews(0, 24);

        final int r4 = dp(4);
        this.rounded4Outline = new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r4);
            }
        };
        final int r6 = dp(6);
        this.rounded6Outline = new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r6);
            }
        };
    }

    private int dp(int v) {
        return Math.round(v * density);
    }

    private int dpF(float v) {
        return Math.round(v * density);
    }

    private GradientDrawable roundBg(int fill, int radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(dp(radiusDp));
        gd.setColor(fill);
        if (strokeDp > 0f && strokeColor != 0) {
            gd.setStroke(dpF(strokeDp), strokeColor);
        }
        return gd;
    }

    private Drawable rippleBg(int fill, int radiusDp) {
        GradientDrawable content = roundBg(fill, radiusDp, 0, 0);
        if (Build.VERSION.SDK_INT >= 21) {
            return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#24FFFFFF")), content, null);
        }
        return content;
    }

    public LinearLayout buildView() {
        rootView = new LinearLayout(activity);
        rootView.setOrientation(LinearLayout.VERTICAL);
        rootView.setBackgroundColor(C_BG_OLED);
        rootView.setClickable(true);
        rootView.setFocusable(true);
        rootView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Cabeçalho Minimalista — Barra retangular estilo Max (ZERO bolhas extras)
        topHeader = new LinearLayout(activity);
        topHeader.setOrientation(LinearLayout.VERTICAL);
        topHeader.setBackgroundColor(C_BG_OLED);
        topHeader.setPadding(dp(16), dp(12), dp(16), dp(10));

        searchBox = new LinearLayout(activity);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBoxBg = roundBg(C_SEARCH_FILL, 7, C_BORDER_IDLE, 1f);
        searchBox.setBackground(searchBoxBg);
        searchBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        ImageView icSearch = new ImageView(activity);
        icSearch.setImageResource(R.drawable.ic_search);
        icSearch.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        sLp.leftMargin = dp(14);
        sLp.rightMargin = dp(10);
        icSearch.setLayoutParams(sLp);
        searchBox.addView(icSearch);

        etSearch = new EditText(activity);
        etSearch.setHint("Encontre filmes, séries e muito mais");
        etSearch.setHintTextColor(C_TEXT_MUTED);
        etSearch.setTextColor(C_WHITE);
        etSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        etSearch.setSingleLine(true);
        etSearch.setBackground(null);
        etSearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        etSearch.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        etSearch.setOnFocusChangeListener((v, hasFocus) -> {
            if (searchBoxBg != null) {
                searchBoxBg.setStroke(
                        hasFocus ? dpF(1.5f) : dpF(1f),
                        hasFocus ? C_BORDER_FOCUS : C_BORDER_IDLE);
            }
        });
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                return true;
            }
            return false;
        });
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                onQueryChanged(s == null ? "" : s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchBox.addView(etSearch);

        btnClear = new ImageButton(activity);
        btnClear.setImageResource(R.drawable.ic_close);
        btnClear.setColorFilter(C_TEXT_SEC, PorterDuff.Mode.SRC_IN);
        btnClear.setBackground(rippleBg(Color.TRANSPARENT, 20));
        btnClear.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btnClear.setPadding(dp(12), dp(12), dp(12), dp(12));
        btnClear.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        btnClear.setVisibility(View.GONE);
        btnClear.setOnClickListener(v -> {
            etSearch.setText("");
            hideKeyboard();
        });
        searchBox.addView(btnClear);

        topHeader.addView(searchBox);
        rootView.addView(topHeader);

        // 2. Corpo com 4 camadas exclusivas (Editorial, Resultados 16:9, Loading Dot, Vazio)
        FrameLayout body = new FrameLayout(activity);
        body.setBackgroundColor(C_BG_OLED);
        body.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 2a. Vitrine Editorial (Estado vazio — Pôsteres 2:3 limpos)
        rvEditorial = new RecyclerView(activity);
        rvEditorial.setLayoutManager(new LinearLayoutManager(activity, LinearLayoutManager.VERTICAL, false));
        rvEditorial.setClipToPadding(false);
        rvEditorial.setPadding(0, dp(2), 0, bottomClearancePx);
        rvEditorial.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rvEditorial.setHasFixedSize(true);
        rvEditorial.setItemAnimator(null);
        editorialAdapter = new EditorialRowAdapter();
        rvEditorial.setAdapter(editorialAdapter);
        rvEditorial.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard();
            }
        });
        body.addView(rvEditorial, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2b. Resultados da Pesquisa (Lista vertical widescreen 16:9)
        rvResults = new RecyclerView(activity);
        rvResults.setLayoutManager(new LinearLayoutManager(activity, LinearLayoutManager.VERTICAL, false));
        rvResults.setClipToPadding(false);
        rvResults.setPadding(0, dp(4), 0, bottomClearancePx);
        rvResults.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rvResults.setHasFixedSize(true);
        if (rvResults.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) rvResults.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        rvResults.setItemAnimator(null);
        resultsAdapter = new ResultsAdapter();
        rvResults.setAdapter(resultsAdapter);
        rvResults.setVisibility(View.GONE);
        rvResults.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard();
            }
        });
        body.addView(rvResults, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2c. Loading minimalista centralizado (ponto pulsante sobre #000000 — frame 00:05)
        loadingOverlay = new FrameLayout(activity);
        loadingOverlay.setBackgroundColor(C_BG_OLED);
        loadingOverlay.setVisibility(View.GONE);
        loadingDot = new View(activity);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(C_TEXT_SEC);
        loadingDot.setBackground(dotBg);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(9), dp(9), Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        dlp.topMargin = dp(110);
        loadingDot.setLayoutParams(dlp);
        loadingOverlay.addView(loadingDot);
        body.addView(loadingOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2d. Mensagem discreta de "sem resultados"
        emptyResultView = new TextView(activity);
        emptyResultView.setTextColor(C_TEXT_MUTED);
        emptyResultView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        emptyResultView.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyResultView.setPadding(dp(28), dp(90), dp(28), dp(24));
        emptyResultView.setVisibility(View.GONE);
        body.addView(emptyResultView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        rootView.addView(body);
        return rootView;
    }

    public LinearLayout getTopHeader() { return topHeader; }
    public EditText getEditText() { return etSearch; }
    public RecyclerView getEditorialRecycler() { return rvEditorial; }
    public RecyclerView getResultsRecycler() { return rvResults; }

    public void applyInsets(int topInset, int bottomInset) {
        if (topHeader != null) {
            topHeader.setPadding(dp(16), topInset + dp(8), dp(16), dp(10));
        }
        bottomClearancePx = dp(104) + bottomInset;
        if (rvEditorial != null) {
            rvEditorial.setPadding(0, dp(2), 0, bottomClearancePx);
        }
        if (rvResults != null) {
            rvResults.setPadding(0, dp(4), 0, bottomClearancePx);
        }
    }

    private volatile boolean editorialLoading = false;

    public void prewarmIfNeeded() {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        boolean kidsNow = ProfileManager.isKidsMode(activity);
        if ((editorialLoaded || editorialLoading) && kidsNow == lastLoadedKidsState) return;
        loadEditorialSections();
    }

    public void onCatalogUpdated() {
        editorialSeq.incrementAndGet();
        editorialLoaded = false;
        editorialLoading = false;
        prewarmIfNeeded();
    }

    public void onTabSelected() {
        boolean kidsNow = ProfileManager.isKidsMode(activity);
        if ((!editorialLoaded && !editorialLoading) || kidsNow != lastLoadedKidsState) {
            loadEditorialSections();
        }
        String q = etSearch != null && etSearch.getText() != null ? etSearch.getText().toString().trim() : "";
        if (q.length() < 2) {
            showEditorialState();
        }
    }

    public void onKidsModeChanged() {
        editorialSeq.incrementAndGet();
        editorialLoaded = false;
        editorialSections.clear();
        if (editorialAdapter != null) editorialAdapter.notifyDataSetChanged();
        if (etSearch != null && !TextUtils.isEmpty(etSearch.getText())) {
            etSearch.setText("");
        }
        loadEditorialSections();
    }

    /**
     * Trata o botão Voltar:
     * 1) Fecha bottom sheet se aberto
     * 2) Limpa busca e retorna à vitrine editorial se houver texto
     * 3) Caso contrário retorna false para a MainActivity voltar à Home
     */
    public boolean handleBackPress() {
        if (activeSheetDialog != null && activeSheetDialog.isShowing()) {
            activeSheetDialog.dismiss();
            return true;
        }
        if (etSearch != null && !TextUtils.isEmpty(etSearch.getText())) {
            etSearch.setText("");
            hideKeyboard();
            return true;
        }
        hideKeyboard();
        return false;
    }

    public void destroy() {
        searchSeq.incrementAndGet();
        editorialSeq.incrementAndGet();
        mainHandler.removeCallbacksAndMessages(null);
        stopLoadingAnim();
        if (activeSheetDialog != null && activeSheetDialog.isShowing()) {
            activeSheetDialog.dismiss();
        }
    }

    private void hideKeyboard() {
        if (etSearch == null) return;
        etSearch.clearFocus();
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
    }

    // =========================================================================
    // ESTADOS DA INTERFACE
    // =========================================================================

    private void startLoadingAnim() {
        if (loadingDot == null) return;
        stopLoadingAnim();
        PropertyValuesHolder sx = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.72f, 1.18f);
        PropertyValuesHolder sy = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.72f, 1.18f);
        PropertyValuesHolder al = PropertyValuesHolder.ofFloat(View.ALPHA, 0.35f, 1f);
        loadingAnim = ObjectAnimator.ofPropertyValuesHolder(loadingDot, sx, sy, al);
        loadingAnim.setDuration(520);
        loadingAnim.setRepeatCount(ValueAnimator.INFINITE);
        loadingAnim.setRepeatMode(ValueAnimator.REVERSE);
        loadingAnim.setInterpolator(new AccelerateDecelerateInterpolator());
        loadingAnim.start();
    }

    private void stopLoadingAnim() {
        if (loadingAnim != null) {
            loadingAnim.cancel();
            loadingAnim = null;
        }
    }

    private void showEditorialState() {
        stopLoadingAnim();
        loadingOverlay.setVisibility(View.GONE);
        emptyResultView.setVisibility(View.GONE);
        rvResults.setVisibility(View.GONE);
        rvEditorial.setVisibility(View.VISIBLE);
    }

    private void showLoadingState() {
        rvEditorial.setVisibility(View.GONE);
        rvResults.setVisibility(View.GONE);
        emptyResultView.setVisibility(View.GONE);
        loadingOverlay.setVisibility(View.VISIBLE);
        startLoadingAnim();
    }

    private void showResultsState(List<CatalogDb.Item> items, String query) {
        stopLoadingAnim();
        loadingOverlay.setVisibility(View.GONE);
        rvEditorial.setVisibility(View.GONE);
        resultItems.clear();
        if (items != null) resultItems.addAll(items);
        resultsAdapter.notifyDataSetChanged();
        if (resultItems.isEmpty()) {
            rvResults.setVisibility(View.GONE);
            emptyResultView.setText("Nenhum resultado encontrado para \"" + query + "\"");
            emptyResultView.setVisibility(View.VISIBLE);
        } else {
            emptyResultView.setVisibility(View.GONE);
            rvResults.setVisibility(View.VISIBLE);
            rvResults.scrollToPosition(0);
        }
    }

    // =========================================================================
    // MOTOR DE BUSCA (Debounce 220ms + AtomicInteger + SmartSearch + Aliases TMDB)
    // =========================================================================

    private void onQueryChanged(String raw) {
        if (btnClear != null) {
            btnClear.setVisibility(TextUtils.isEmpty(raw) ? View.GONE : View.VISIBLE);
        }
        if (pendingSearch != null) {
            mainHandler.removeCallbacks(pendingSearch);
            pendingSearch = null;
        }
        final String q = raw == null ? "" : raw.trim();
        final int seq = searchSeq.incrementAndGet();

        if (q.length() < 2) {
            resultItems.clear();
            if (resultsAdapter != null) resultsAdapter.notifyDataSetChanged();
            showEditorialState();
            if (!editorialLoaded) loadEditorialSections();
            return;
        }

        // Mantém vitrine visível até disparar debounce; mostra dot minimalista durante consulta
        pendingSearch = () -> {
            if (seq != searchSeq.get() || activity.isFinishing() || activity.isDestroyed()) return;
            showLoadingState();
            dispatchSearchAsync(q, seq);
        };
        mainHandler.postDelayed(pendingSearch, SEARCH_DEBOUNCE_MS);
    }

    private void dispatchSearchAsync(final String q, final int seq) {
        AppExecutors.io(() -> {
            if (seq != searchSeq.get()) return;
            CatalogDb db = CatalogDb.get(activity.getApplicationContext());
            final boolean kids = ProfileManager.isKidsMode(activity);
            final boolean hideAdult = AdultContentFilter.isEnabled(activity);

            // Filtro pré-teto (Kids blindado + Adulto) para que itens bloqueados nunca consumam vagas do teto de 18 itens
            final SmartSearchHelper.ItemFilter itemFilter = it -> {
                if (it == null) return false;
                if (kids) {
                    return it.type != 0 && KidsContentFilter.isAllowed(it);
                }
                return !(hideAdult && AdultContentFilter.isAdultItem(it));
            };

            // Camada 1: busca local unificada Filmes+Séries (T1 Exato > T2 Fonética > T3 Fuzzy > T4 Franquia cap 18)
            SmartSearchHelper.SearchResult local = SmartSearchHelper.searchAllDetailed(
                    db, Collections.singletonList(q), 90, true, true, itemFilter);

            // Mantém a ordem unificada de Filmes+Séries (T1 sempre em #1) e deixa Ao Vivo por último
            List<CatalogDb.Item> ordered = orderSearchResults(local.items, kids);

            // Pré-calcula contagem real de temporadas das séries nos top 25 resultados
            prefetchSeasonCounts(db, ordered, 25);

            if (seq != searchSeq.get()) return;

            // Entrega imediatamente os resultados locais (exatos, suaves ou franquia)
            if (!ordered.isEmpty()) {
                final List<CatalogDb.Item> snap = new ArrayList<>(ordered);
                mainHandler.post(() -> {
                    if (seq != searchSeq.get() || activity.isFinishing() || activity.isDestroyed()) return;
                    showResultsState(snap, q);
                });
            }

            // Se já houve acerto exato local em Filmes/Séries, não precisa consultar TMDB
            if (local.exactVodCount > 0) return;

            // Camada 2: Smart TMDB Alias Trigger — dispara quando não há match exato local em VOD
            if (q.length() >= 3) {
                List<String> aliases = SmartSearchHelper.fetchTmdbAliasesSync(activity.getApplicationContext(), q);
                if (seq != searchSeq.get()) return;
                if (!aliases.isEmpty()) {
                    // Unifica query original (índice 0, bônus primário) + aliases canônicos TMDB em 1 única passagem
                    // mantendo ranking global (T1 > T2 > T3 > T4) e o mesmo teto rigoroso de 18 itens VOD
                    List<String> allQueries = new ArrayList<>(1 + aliases.size());
                    allQueries.add(q);
                    allQueries.addAll(aliases);
                    SmartSearchHelper.SearchResult mergedRes = SmartSearchHelper.searchAllDetailed(
                            db, allQueries, 90, true, true, itemFilter);
                    List<CatalogDb.Item> finalOrdered = orderSearchResults(mergedRes.items, kids);
                    prefetchSeasonCounts(db, finalOrdered, 20);
                    if (seq != searchSeq.get()) return;
                    if (!finalOrdered.isEmpty()) {
                        final List<CatalogDb.Item> snap = new ArrayList<>(finalOrdered);
                        mainHandler.post(() -> {
                            if (seq != searchSeq.get() || activity.isFinishing() || activity.isDestroyed()) return;
                            showResultsState(snap, q);
                        });
                        return;
                    }
                }
                if (ordered.isEmpty()) {
                    mainHandler.post(() -> {
                        if (seq != searchSeq.get() || activity.isFinishing() || activity.isDestroyed()) return;
                        showResultsState(Collections.emptyList(), q);
                    });
                }
            } else if (ordered.isEmpty()) {
                mainHandler.post(() -> {
                    if (seq != searchSeq.get() || activity.isFinishing() || activity.isDestroyed()) return;
                    showResultsState(Collections.emptyList(), q);
                });
            }
        });
    }

    private List<CatalogDb.Item> orderSearchResults(List<CatalogDb.Item> src, boolean kids) {
        List<CatalogDb.Item> vod = new ArrayList<>();
        List<CatalogDb.Item> live = new ArrayList<>();
        for (CatalogDb.Item it : src) {
            if (it == null) continue;
            if (it.type == 0) {
                if (!kids && !ChannelGrouper.isBlockedLiveQuality(it)) live.add(it);
            } else {
                vod.add(it);
            }
        }
        vod.addAll(live);
        return vod;
    }

    private void prefetchSeasonCounts(CatalogDb db, List<CatalogDb.Item> items, int maxSeries) {
        int counted = 0;
        for (CatalogDb.Item it : items) {
            if (it == null || it.type != 2) continue;
            String sName = !TextUtils.isEmpty(it.seriesName) ? it.seriesName : it.name;
            if (TextUtils.isEmpty(sName) || seasonCountCache.containsKey(sName)) continue;
            List<CatalogDb.Item> eps = db.getEpisodes(sName);
            Set<Integer> seasons = new HashSet<>();
            for (CatalogDb.Item ep : eps) {
                if (ep != null && ep.season > 0) seasons.add(ep.season);
            }
            int count = seasons.isEmpty() ? (eps.isEmpty() ? 0 : 1) : seasons.size();
            if (count > 0) seasonCountCache.put(sName, count);
            if (++counted >= maxSeries) break;
        }
    }

    // =========================================================================
    // VITRINE EDITORIAL DO ESTADO VAZIO (Fileiras de pôsteres 2:3 reais)
    // =========================================================================

    private void loadEditorialSections() {
        final boolean kids = ProfileManager.isKidsMode(activity);
        final int seq = editorialSeq.incrementAndGet();
        lastLoadedKidsState = kids;
        editorialLoading = true;

        AppExecutors.io(() -> {
            if (seq != editorialSeq.get()) return;
            CatalogDb db = CatalogDb.get(activity.getApplicationContext());
            List<EditorialSection> built = new ArrayList<>();
            Set<String> usedGlobal = new HashSet<>();

            if (kids) {
                List<CatalogDb.Item> kidsMovies = collectKidsItems(db, 1, 18, usedGlobal);
                if (!kidsMovies.isEmpty()) {
                    built.add(new EditorialSection("Filmes para toda a família", kidsMovies, 0));
                }
                List<CatalogDb.Item> kidsSeries = collectKidsItems(db, 2, 18, usedGlobal);
                if (!kidsSeries.isEmpty()) {
                    built.add(new EditorialSection("Desenhos em série", kidsSeries, 0));
                }
            } else {
                // 1. Filmes que você não pode perder (Trending TMDB -> match no CatalogDb + fallback lançamentos)
                int[] mTrendCount = new int[1];
                List<CatalogDb.Item> movies = collectTrendingOrFallback(db, 1, 16, usedGlobal, mTrendCount);
                if (seq != editorialSeq.get()) return;
                if (!movies.isEmpty()) {
                    built.add(new EditorialSection("Filmes que você não pode perder", movies, Math.min(10, mTrendCount[0])));
                }

                // 2. Popular na TV (Séries Trending TMDB -> match no CatalogDb)
                int[] sTrendCount = new int[1];
                List<CatalogDb.Item> series = collectTrendingOrFallback(db, 2, 16, usedGlobal, sTrendCount);
                if (seq != editorialSeq.get()) return;
                if (!series.isEmpty()) {
                    built.add(new EditorialSection("Popular na TV", series, Math.min(10, sTrendCount[0])));
                }

                // 3. Ação e Suspense em destaque
                List<CatalogDb.Item> action = collectByGroupKeywords(db, 1, 16, usedGlobal,
                        "acao", "action", "suspense", "thriller", "aventura");
                if (!action.isEmpty()) {
                    built.add(new EditorialSection("Ação e Suspense", action, 0));
                }

                // 4. Animações e Família
                List<CatalogDb.Item> anim = collectByGroupKeywords(db, 1, 16, usedGlobal,
                        "animac", "desenho", "infantil", "kids", "familia", "pixar", "disney");
                if (!anim.isEmpty()) {
                    built.add(new EditorialSection("Animações e Família", anim, 0));
                }
            }

            // Pré-aquece os primeiros pôsteres visíveis em RAM para abrir Buscar sem cards pretos
            try {
                List<CatalogDb.Item> warmList = new ArrayList<>();
                for (int si = 0; si < Math.min(2, built.size()); si++) {
                    List<CatalogDb.Item> secItems = built.get(si).items;
                    for (int ii = 0; ii < Math.min(4, secItems.size()); ii++) {
                        warmList.add(secItems.get(ii));
                    }
                }
                if (!warmList.isEmpty()) {
                    TmdbClient.prewarmHomeSync(activity.getApplicationContext(), null, warmList, null, 900L);
                }
            } catch (Exception ignored) {
            }

            mainHandler.post(() -> {
                editorialLoading = false;
                if (seq != editorialSeq.get()
                        || ProfileManager.isKidsMode(activity) != kids
                        || activity.isFinishing() || activity.isDestroyed()) return;
                editorialSections.clear();
                editorialSections.addAll(built);
                editorialLoaded = !built.isEmpty();
                if (editorialAdapter != null) editorialAdapter.notifyDataSetChanged();
            });
        });
    }

    private List<CatalogDb.Item> collectTrendingOrFallback(CatalogDb db, int type, int target,
                                                           Set<String> usedGlobal, int[] trendingHitCount) {
        List<CatalogDb.Item> out = new ArrayList<>();
        boolean hideAdult = AdultContentFilter.isEnabled(activity);
        List<String> trending = TmdbClient.fetchTrendingTitlesSync(activity.getApplicationContext(), type);
        if (trending != null) {
            for (String title : trending) {
                if (out.size() >= target) break;
                CatalogDb.Item hit = db.findFirstByTitle(type, title);
                if (hit == null) continue;
                if (hideAdult && AdultContentFilter.isAdultItem(hit)) continue;
                String key = itemStableKey(hit);
                if (usedGlobal.add(key)) out.add(hit);
            }
        }
        if (trendingHitCount != null && trendingHitCount.length > 0) {
            trendingHitCount[0] = out.size();
        }
        if (out.size() < target) {
            List<CatalogDb.Item> page = db.queryPage(type, null, 60, 0);
            for (CatalogDb.Item it : page) {
                if (out.size() >= target) break;
                if (it == null) continue;
                if (hideAdult && AdultContentFilter.isAdultItem(it)) continue;
                String key = itemStableKey(it);
                if (usedGlobal.add(key)) out.add(it);
            }
        }
        return out;
    }

    private List<CatalogDb.Item> collectByGroupKeywords(CatalogDb db, int type, int target,
                                                        Set<String> usedGlobal, String... keywords) {
        List<CatalogDb.Item> out = new ArrayList<>();
        boolean hideAdult = AdultContentFilter.isEnabled(activity);
        List<String> groups = db.getGroups(type);
        for (String grp : groups) {
            if (out.size() >= target) break;
            if (TextUtils.isEmpty(grp) || "Todos".equalsIgnoreCase(grp)) continue;
            if (hideAdult && AdultContentFilter.isAdultGroup(grp)) continue;
            String n = AdultContentFilter.normalize(grp);
            boolean match = false;
            for (String kw : keywords) {
                if (n.contains(kw)) { match = true; break; }
            }
            if (!match) continue;
            List<CatalogDb.Item> page = db.queryPage(type, grp, 28, 0);
            for (CatalogDb.Item it : page) {
                if (out.size() >= target) break;
                if (it == null) continue;
                if (hideAdult && AdultContentFilter.isAdultItem(it)) continue;
                String key = itemStableKey(it);
                if (usedGlobal.add(key)) out.add(it);
            }
        }
        return out;
    }

    private List<CatalogDb.Item> collectKidsItems(CatalogDb db, int type, int target, Set<String> usedGlobal) {
        List<CatalogDb.Item> out = new ArrayList<>();
        List<String> groups = db.getGroups(type);
        for (String grp : groups) {
            if (out.size() >= target) break;
            if (TextUtils.isEmpty(grp) || "Todos".equalsIgnoreCase(grp)) continue;
            if (!KidsContentFilter.isKidsGroupAllowed(grp)) continue;
            List<CatalogDb.Item> page = KidsContentFilter.filterList(activity, db.queryPage(type, grp, 30, 0));
            for (CatalogDb.Item it : page) {
                if (out.size() >= target) break;
                String key = itemStableKey(it);
                if (usedGlobal.add(key)) out.add(it);
            }
        }
        if (out.size() < target) {
            List<CatalogDb.Item> fallback = KidsContentFilter.filterList(activity, db.queryPage(type, null, 120, 0));
            for (CatalogDb.Item it : fallback) {
                if (out.size() >= target) break;
                String key = itemStableKey(it);
                if (usedGlobal.add(key)) out.add(it);
            }
        }
        return out;
    }

    private List<CatalogDb.Item> filterItems(List<CatalogDb.Item> src, boolean kids) {
        if (src == null || src.isEmpty()) return Collections.emptyList();
        if (kids) return KidsContentFilter.filterList(activity, src);
        if (!AdultContentFilter.isEnabled(activity)) return src;
        List<CatalogDb.Item> out = new ArrayList<>(src.size());
        for (CatalogDb.Item it : src) {
            if (it != null && !AdultContentFilter.isAdultItem(it)) out.add(it);
        }
        return out;
    }

    // =========================================================================
    // ADAPTER 1: FILEIRAS EDITORIAIS (Pôsteres verticais 2:3 limpos estilo Max)
    // =========================================================================

    private final class EditorialRowAdapter extends RecyclerView.Adapter<EditorialRowAdapter.RowVH> {
        @NonNull
        @Override
        public RowVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout col = new LinearLayout(activity);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView title = new TextView(activity);
            title.setTextColor(C_WHITE);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            title.setTypeface(null, Typeface.BOLD);
            title.setPadding(dp(16), dp(14), dp(16), dp(10));
            col.addView(title);

            RecyclerView hRv = new RecyclerView(activity);
            LinearLayoutManager lm = new LinearLayoutManager(activity, LinearLayoutManager.HORIZONTAL, false);
            lm.setInitialPrefetchItemCount(4);
            hRv.setLayoutManager(lm);
            hRv.setRecycledViewPool(sharedPosterPool);
            hRv.setClipToPadding(false);
            hRv.setPadding(dp(16), 0, dp(16), dp(4));
            hRv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            hRv.setHasFixedSize(true);
            hRv.setItemAnimator(null);
            hRv.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(232)));
            col.addView(hRv);

            return new RowVH(col, title, hRv);
        }

        @Override
        public void onBindViewHolder(@NonNull RowVH holder, int position) {
            EditorialSection sec = editorialSections.get(position);
            holder.titleTv.setText(sec.title);
            holder.posterAdapter.bindSection(sec.items, sec.top10Count);
        }

        @Override
        public int getItemCount() {
            return editorialSections.size();
        }

        final class RowVH extends RecyclerView.ViewHolder {
            final TextView titleTv;
            final PosterAdapter posterAdapter;

            RowVH(View root, TextView titleTv, RecyclerView hRv) {
                super(root);
                this.titleTv = titleTv;
                this.posterAdapter = new PosterAdapter();
                hRv.setAdapter(posterAdapter);
            }
        }
    }

    private final class PosterAdapter extends RecyclerView.Adapter<PosterAdapter.PosterVH> {
        private List<CatalogDb.Item> items = Collections.emptyList();
        private int top10Count = 0;

        void bindSection(List<CatalogDb.Item> list, int top10Count) {
            List<CatalogDb.Item> next = list != null ? list : Collections.emptyList();
            if (this.items == next && this.top10Count == top10Count) return;
            this.items = next;
            this.top10Count = top10Count;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public PosterVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout card = new FrameLayout(activity);
            card.setBackgroundColor(C_CARD_PLACE);
            if (Build.VERSION.SDK_INT >= 21) {
                card.setOutlineProvider(rounded4Outline);
                card.setClipToOutline(true);
            }
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(dp(150), dp(224));
            lp.rightMargin = dp(8);
            card.setLayoutParams(lp);

            ImageView poster = new ImageView(activity);
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            poster.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            card.addView(poster);

            // Scrim discreto apenas no topo direito para contraste do ⋮
            View cornerScrim = new View(activity);
            GradientDrawable scrimBg = new GradientDrawable(
                    GradientDrawable.Orientation.TR_BL,
                    new int[] { Color.parseColor("#8C000000"), Color.parseColor("#00000000") });
            scrimBg.setDither(true);
            cornerScrim.setBackground(scrimBg);
            cornerScrim.setLayoutParams(new FrameLayout.LayoutParams(dp(58), dp(58), Gravity.TOP | Gravity.END));
            card.addView(cornerScrim);

            // Selo "Novo" (só aparece se item realmente for lançamento)
            TextView newBadge = new TextView(activity);
            newBadge.setText("Novo");
            newBadge.setTextColor(Color.BLACK);
            newBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            newBadge.setTypeface(null, Typeface.BOLD);
            newBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
            newBadge.setBackground(roundBg(Color.parseColor("#F4F4F5"), 2, 0, 0));
            FrameLayout.LayoutParams nLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
            nLp.setMargins(dp(6), dp(6), 0, 0);
            newBadge.setLayoutParams(nLp);
            newBadge.setVisibility(View.GONE);
            card.addView(newBadge);

            // Selo "TOP 10" discreto na base (somente nos top 10 reais da vitrine)
            TextView top10Badge = new TextView(activity);
            top10Badge.setText("TOP 10");
            top10Badge.setTextColor(C_WHITE);
            top10Badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
            top10Badge.setTypeface(null, Typeface.BOLD);
            top10Badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            top10Badge.setBackground(roundBg(Color.parseColor("#CC000000"), 3, Color.parseColor("#33FFFFFF"), 0.8f));
            FrameLayout.LayoutParams t10Lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            t10Lp.bottomMargin = dp(7);
            top10Badge.setLayoutParams(t10Lp);
            top10Badge.setVisibility(View.GONE);
            card.addView(top10Badge);

            // Botão ⋮ no canto superior direito
            ImageButton moreBtn = new ImageButton(activity);
            moreBtn.setImageResource(R.drawable.ic_more_vert);
            moreBtn.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
            moreBtn.setBackground(rippleBg(Color.TRANSPARENT, 18));
            moreBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            moreBtn.setPadding(dp(8), dp(8), dp(6), dp(8));
            moreBtn.setLayoutParams(new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP | Gravity.END));
            card.addView(moreBtn);

            return new PosterVH(card, poster, newBadge, top10Badge, moreBtn);
        }

        @Override
        public void onBindViewHolder(@NonNull PosterVH holder, int position) {
            CatalogDb.Item it = items.get(position);
            String title = displayTitle(it);
            TmdbClient.loadCardPoster(activity, it.type, title, it.grp != null ? it.grp : "", it.logo, holder.posterIv, null);

            String grpLow = it.grp == null ? "" : it.grp.toLowerCase(Locale.ROOT);
            boolean isNew = grpLow.contains("lanç") || grpLow.contains("lanc") || grpLow.contains("2026") || grpLow.contains("2025");
            holder.newBadge.setVisibility(isNew ? View.VISIBLE : View.GONE);
            holder.top10Badge.setVisibility(position < top10Count ? View.VISIBLE : View.GONE);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class PosterVH extends RecyclerView.ViewHolder {
            final ImageView posterIv;
            final TextView newBadge;
            final TextView top10Badge;

            PosterVH(View root, ImageView posterIv, TextView newBadge, TextView top10Badge, ImageButton moreBtn) {
                super(root);
                this.posterIv = posterIv;
                this.newBadge = newBadge;
                this.top10Badge = top10Badge;

                root.setOnClickListener(v -> {
                    int pos = getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pos < items.size()) {
                        hideKeyboard();
                        if (host != null) host.onOpenItem(items.get(pos));
                    }
                });
                moreBtn.setOnClickListener(v -> {
                    int pos = getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pos < items.size()) {
                        hideKeyboard();
                        showQuickActionsSheet(items.get(pos));
                    }
                });
            }
        }
    }

    // =========================================================================
    // ADAPTER 2: RESULTADOS WIDESCREEN 16:9 (Fiel aos frames 00:06–00:08)
    // =========================================================================

    private final class ResultsAdapter extends RecyclerView.Adapter<ResultsAdapter.ResVH> {

        @NonNull
        @Override
        public ResVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(rippleBg(Color.TRANSPARENT, 0));
            row.setPadding(dp(16), dp(8), dp(4), dp(8));
            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Thumbnail 16:9 esquerda (128dp x 72dp, cantos 4dp)
            FrameLayout thumbBox = new FrameLayout(activity);
            thumbBox.setBackgroundColor(C_CARD_PLACE);
            if (Build.VERSION.SDK_INT >= 21) {
                thumbBox.setOutlineProvider(rounded4Outline);
                thumbBox.setClipToOutline(true);
            }
            thumbBox.setLayoutParams(new LinearLayout.LayoutParams(dp(128), dp(72)));

            ImageView thumbIv = new ImageView(activity);
            thumbIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbIv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            thumbBox.addView(thumbIv);
            row.addView(thumbBox);

            // Coluna central (Título bold + linha de metadados)
            LinearLayout infoCol = new LinearLayout(activity);
            infoCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            ilp.leftMargin = dp(12);
            ilp.rightMargin = dp(4);
            infoCol.setLayoutParams(ilp);

            TextView titleTv = new TextView(activity);
            titleTv.setTextColor(C_WHITE);
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            titleTv.setTypeface(null, Typeface.BOLD);
            titleTv.setMaxLines(2);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            titleTv.setLineSpacing(dp(1), 1f);
            infoCol.addView(titleTv);

            LinearLayout metaRow = new LinearLayout(activity);
            metaRow.setOrientation(LinearLayout.HORIZONTAL);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(6);
            metaRow.setLayoutParams(mlp);

            // Caixinha quadrada/compacta de tipo ou nota (18dp altura, cantos 3dp)
            TextView badgeTv = new TextView(activity);
            badgeTv.setTextColor(C_WHITE);
            badgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            badgeTv.setTypeface(null, Typeface.BOLD);
            badgeTv.setGravity(Gravity.CENTER);
            badgeTv.setPadding(dp(5), 0, dp(5), 0);
            badgeTv.setMinWidth(dp(20));
            GradientDrawable badgeBg = roundBg(C_BADGE_BG, 3, 0, 0);
            badgeTv.setBackground(badgeBg);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(18));
            blp.rightMargin = dp(7);
            badgeTv.setLayoutParams(blp);
            metaRow.addView(badgeTv);

            TextView metaTv = new TextView(activity);
            metaTv.setTextColor(C_TEXT_MUTED);
            metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            metaTv.setMaxLines(1);
            metaTv.setEllipsize(TextUtils.TruncateAt.END);
            metaRow.addView(metaTv);

            infoCol.addView(metaRow);
            row.addView(infoCol);

            // Botão ⋮ à direita (48dp x 48dp touch target)
            ImageButton moreBtn = new ImageButton(activity);
            moreBtn.setImageResource(R.drawable.ic_more_vert);
            moreBtn.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
            moreBtn.setBackground(rippleBg(Color.TRANSPARENT, 22));
            moreBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            moreBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
            moreBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
            row.addView(moreBtn);

            return new ResVH(row, thumbIv, titleTv, badgeTv, badgeBg, metaTv, moreBtn);
        }

        @Override
        public void onBindViewHolder(@NonNull ResVH holder, int position) {
            CatalogDb.Item it = resultItems.get(position);
            String title = displayTitle(it);
            holder.titleTv.setText(title);
            // ImageLoader checa cache em RAM antes de limpar

            if (it.type == 0) {
                holder.thumbIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                ImageLoader.get(activity).load(it.logo, holder.thumbIv);
                holder.badgeTv.setText("AO VIVO");
                holder.badgeTv.setTextColor(C_WHITE);
                holder.badgeBg.setColor(C_LIVE_RED);
                holder.metaTv.setText(TextUtils.isEmpty(it.grp) ? "Canal ao vivo" : it.grp);
                return;
            }

            holder.thumbIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            String grp = it.grp != null ? it.grp : "";
            TmdbClient.loadCardBackdrop(activity, it.type, title, grp, it.logo, holder.thumbIv);

            CatalogDb.TmdbEntry cached = TmdbClient.getCachedEntry(activity, it.type, title, grp);
            if (it.type == 2) {
                holder.badgeTv.setText("SÉRIE");
                holder.badgeBg.setColor(Color.parseColor("#2B2E3B"));
                String sName = !TextUtils.isEmpty(it.seriesName) ? it.seriesName : it.name;
                Integer sc = sName != null ? seasonCountCache.get(sName) : null;
                if (sc != null && sc > 0) {
                    holder.metaTv.setText(sc == 1 ? "1 temporada" : sc + " temporadas");
                } else if (cached != null && !TextUtils.isEmpty(cached.year)) {
                    holder.metaTv.setText(cached.year);
                } else {
                    holder.metaTv.setText("Série");
                }
            } else {
                if (cached != null && !TextUtils.isEmpty(cached.rating) && !"0.0".equals(cached.rating)) {
                    holder.badgeTv.setText("★ " + cached.rating);
                    holder.badgeBg.setColor(Color.parseColor("#33E5B853"));
                    holder.badgeTv.setTextColor(C_GOLD);
                } else {
                    holder.badgeTv.setText("FILME");
                    holder.badgeBg.setColor(Color.parseColor("#2B2E3B"));
                    holder.badgeTv.setTextColor(C_WHITE);
                }
                if (cached != null && !TextUtils.isEmpty(cached.year)) {
                    holder.metaTv.setText(cached.year);
                } else {
                    holder.metaTv.setText("Filme");
                }
                return;
            }
            holder.badgeTv.setTextColor(C_WHITE);
        }

        @Override
        public int getItemViewType(int position) {
            return (position >= 0 && position < resultItems.size() && resultItems.get(position).type == 0) ? 1 : 0;
        }

        @Override
        public int getItemCount() {
            return resultItems.size();
        }

        final class ResVH extends RecyclerView.ViewHolder {
            final ImageView thumbIv;
            final TextView titleTv;
            final TextView badgeTv;
            final GradientDrawable badgeBg;
            final TextView metaTv;

            ResVH(View root, ImageView thumbIv, TextView titleTv, TextView badgeTv,
                  GradientDrawable badgeBg, TextView metaTv, ImageButton moreBtn) {
                super(root);
                this.thumbIv = thumbIv;
                this.titleTv = titleTv;
                this.badgeTv = badgeTv;
                this.badgeBg = badgeBg;
                this.metaTv = metaTv;

                root.setOnClickListener(v -> {
                    int pos = getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pos < resultItems.size()) {
                        hideKeyboard();
                        if (host != null) host.onOpenItem(resultItems.get(pos));
                    }
                });
                moreBtn.setOnClickListener(v -> {
                    int pos = getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pos < resultItems.size()) {
                        hideKeyboard();
                        showQuickActionsSheet(resultItems.get(pos));
                    }
                });
            }
        }
    }

    // =========================================================================
    // BOTTOM SHEET ⋮ (Fiel aos frames 00:09–00:11 do vídeo do Max)
    // =========================================================================

    private void showQuickActionsSheet(final CatalogDb.Item it) {
        if (it == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (activeSheetDialog != null && activeSheetDialog.isShowing()) {
            activeSheetDialog.dismiss();
        }

        final Dialog dlg = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar);
        activeSheetDialog = dlg;
        dlg.setOnDismissListener(d -> {
            if (activeSheetDialog == dlg) activeSheetDialog = null;
        });
        Window w = dlg.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.72f);
        }

        LinearLayout sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setShape(GradientDrawable.RECTANGLE);
        sheetBg.setColor(C_SHEET_BG);
        float r16 = dp(16);
        sheetBg.setCornerRadii(new float[] { r16, r16, r16, r16, 0f, 0f, 0f, 0f });
        sheet.setBackground(sheetBg);
        sheet.setPadding(0, dp(10), 0, dp(22));

        // Handle discreto
        View handle = new View(activity);
        handle.setBackground(roundBg(Color.parseColor("#3A3D47"), 3, 0, 0));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(36), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(14);
        handle.setLayoutParams(hlp);
        sheet.addView(handle);

        final String title = displayTitle(it);
        TextView titleTv = new TextView(activity);
        titleTv.setText(title);
        titleTv.setTextColor(C_WHITE);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setMaxLines(2);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleTv.setPadding(dp(20), 0, dp(20), dp(8));
        sheet.addView(titleTv);

        // Sinopse (lê do cache TMDB imediatamente e busca sob demanda se vazio)
        final TextView synopsisTv = new TextView(activity);
        synopsisTv.setTextColor(C_TEXT_SEC);
        synopsisTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        synopsisTv.setMaxLines(4);
        synopsisTv.setEllipsize(TextUtils.TruncateAt.END);
        synopsisTv.setLineSpacing(dp(2), 1f);
        synopsisTv.setPadding(dp(20), 0, dp(20), dp(14));

        String grp = it.grp != null ? it.grp : "";
        CatalogDb.TmdbEntry cached = it.type == 0 ? null : TmdbClient.getCachedEntry(activity, it.type, title, grp);
        if (cached != null && !TextUtils.isEmpty(cached.overview)) {
            synopsisTv.setText(cached.overview);
        } else if (it.type == 0) {
            String epg = EpgHelper.getNow(title);
            synopsisTv.setText(!TextUtils.isEmpty(epg)
                    ? epg
                    : "Transmissão ao vivo disponível no catálogo SURUBIM.");
        } else {
            synopsisTv.setText("Carregando sinopse...");
            TmdbClient.fetchDetails(activity, it.type, title, grp, entry -> {
                if (activity.isFinishing() || activity.isDestroyed() || !dlg.isShowing()) return;
                if (entry != null && !TextUtils.isEmpty(entry.overview)) {
                    synopsisTv.setText(entry.overview);
                } else {
                    synopsisTv.setText(it.type == 2 ? "Série disponível no catálogo SURUBIM."
                            : "Filme disponível no catálogo SURUBIM.");
                }
            });
        }
        sheet.addView(synopsisTv);

        // Ação 1: + Adicione à minha lista / ✓ Na minha lista
        final ImageView favIc = new ImageView(activity);
        final TextView favLbl = new TextView(activity);
        LinearLayout favRow = makeSheetActionRow(R.drawable.ic_plus, "Adicione à minha lista", favIc, favLbl);
        AppExecutors.io(() -> {
            boolean isFav = CatalogDb.get(activity.getApplicationContext()).isFavorite(it);
            mainHandler.post(() -> {
                if (!dlg.isShowing()) return;
                favIc.setImageResource(isFav ? R.drawable.ic_check : R.drawable.ic_plus);
                favLbl.setText(isFav ? "Na minha lista" : "Adicione à minha lista");
            });
        });
        favRow.setOnClickListener(v -> AppExecutors.io(() -> {
            boolean added = CatalogDb.get(activity.getApplicationContext()).toggleFavorite(it);
            mainHandler.post(() -> {
                if (!dlg.isShowing()) return;
                favIc.setImageResource(added ? R.drawable.ic_check : R.drawable.ic_plus);
                favLbl.setText(added ? "Na minha lista" : "Adicione à minha lista");
                Toast.makeText(activity,
                        added ? "Adicionado à sua lista." : "Removido da sua lista.",
                        Toast.LENGTH_SHORT).show();
            });
        }));
        sheet.addView(favRow);

        // Ação 2: Compartilhe
        LinearLayout shareRow = makeSheetActionRow(R.drawable.ic_share_24, "Compartilhe", null, null);
        shareRow.setOnClickListener(v -> {
            dlg.dismiss();
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, "Assista \"" + title + "\" no SURUBIM.");
            activity.startActivity(Intent.createChooser(send, "Compartilhar"));
        });
        sheet.addView(shareRow);

        // Ação 3: Mais informações
        LinearLayout infoRow = makeSheetActionRow(R.drawable.ic_info, "Mais informações", null, null);
        infoRow.setOnClickListener(v -> {
            dlg.dismiss();
            if (host != null) host.onOpenItem(it);
        });
        sheet.addView(infoRow);

        // Divisor + Classificação (Amei / Gostei / Não é para mim)
        if (it.type != 0) {
            View div = new View(activity);
            div.setBackgroundColor(C_DIVIDER);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            dlp.setMargins(dp(20), dp(10), dp(20), dp(14));
            div.setLayoutParams(dlp);
            sheet.addView(div);

            TextView rateTitle = new TextView(activity);
            rateTitle.setText(it.type == 2 ? "Classifique esta série" : "Classifique este filme");
            rateTitle.setTextColor(C_WHITE);
            rateTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            rateTitle.setTypeface(null, Typeface.BOLD);
            rateTitle.setGravity(Gravity.CENTER_HORIZONTAL);
            rateTitle.setPadding(dp(20), 0, dp(20), dp(14));
            sheet.addView(rateTitle);

            final String prefKey = "rating_" + it.type + "_" + itemStableKey(it);
            final SharedPreferences prefs = activity.getSharedPreferences(PREF_RATINGS, Context.MODE_PRIVATE);

            LinearLayout rateRow = new LinearLayout(activity);
            rateRow.setOrientation(LinearLayout.HORIZONTAL);
            rateRow.setPadding(dp(12), 0, dp(12), dp(4));

            final ImageView[] rIcons = new ImageView[3];
            final TextView[] rLabels = new TextView[3];
            final String[] rVals = new String[] { "LOVE", "LIKE", "DISLIKE" };
            final int[] rRes = new int[] { R.drawable.ic_heart_outline, R.drawable.ic_thumb_up_outline, R.drawable.ic_thumb_down_outline };
            final String[] rTxt = new String[] { "Amei", "Gostei", "Não é para mim" };

            final Runnable syncRateUi = () -> {
                String cur = prefs.getString(prefKey, "");
                for (int i = 0; i < 3; i++) {
                    boolean active = rVals[i].equals(cur);
                    rIcons[i].setColorFilter(active ? C_GOLD : C_WHITE, PorterDuff.Mode.SRC_IN);
                    rLabels[i].setTextColor(active ? C_GOLD : C_TEXT_MUTED);
                    rLabels[i].setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
                }
            };

            for (int i = 0; i < 3; i++) {
                final int idx = i;
                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setGravity(Gravity.CENTER);
                col.setBackground(rippleBg(Color.TRANSPARENT, 10));
                col.setPadding(dp(6), dp(8), dp(6), dp(8));
                col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                ImageView iv = new ImageView(activity);
                iv.setImageResource(rRes[i]);
                iv.setLayoutParams(new LinearLayout.LayoutParams(dp(22), dp(22)));
                rIcons[i] = iv;
                col.addView(iv);

                TextView tv = new TextView(activity);
                tv.setText(rTxt[i]);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                tv.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = dp(6);
                tv.setLayoutParams(tlp);
                rLabels[i] = tv;
                col.addView(tv);

                col.setOnClickListener(v -> {
                    String cur = prefs.getString(prefKey, "");
                    if (rVals[idx].equals(cur)) {
                        prefs.edit().remove(prefKey).apply();
                    } else {
                        prefs.edit().putString(prefKey, rVals[idx]).apply();
                    }
                    v.animate().scaleX(0.90f).scaleY(0.90f).setDuration(70)
                            .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(110).start()).start();
                    syncRateUi.run();
                });
                rateRow.addView(col);
            }
            syncRateUi.run();
            sheet.addView(rateRow);
        }

        dlg.setContentView(sheet);
        dlg.show();
    }

    private LinearLayout makeSheetActionRow(int iconRes, String label, ImageView outIc, TextView outTv) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rippleBg(Color.TRANSPARENT, 0));
        row.setPadding(dp(20), dp(13), dp(20), dp(13));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView ic = outIc != null ? outIc : new ImageView(activity);
        ic.setImageResource(iconRes);
        ic.setColorFilter(C_WHITE, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(22), dp(22));
        ilp.rightMargin = dp(16);
        ic.setLayoutParams(ilp);
        row.addView(ic);

        TextView tv = outTv != null ? outTv : new TextView(activity);
        tv.setText(label);
        tv.setTextColor(C_WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        row.addView(tv);

        return row;
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    private static String displayTitle(CatalogDb.Item it) {
        if (it == null) return "";
        String raw = (it.type == 2 && !TextUtils.isEmpty(it.seriesName)) ? it.seriesName : it.name;
        if (TextUtils.isEmpty(raw)) return "";
        String clean = raw.replaceAll("\\s*\\[[^\\]]*\\]\\s*", " ")
                .replaceAll("(?i)\\b(fhd|uhd|4k|hd|sd|dublado|legendado|dub|leg)\\b", "")
                .replaceAll("\\s+", " ").trim();
        return clean.isEmpty() ? raw.trim() : clean;
    }

    private static String itemStableKey(CatalogDb.Item it) {
        if (it == null) return "";
        String base = (it.type == 2 && !TextUtils.isEmpty(it.seriesName)) ? it.seriesName : it.name;
        return it.type + ":" + (base == null ? "" : base.trim().toLowerCase(Locale.ROOT));
    }
}
