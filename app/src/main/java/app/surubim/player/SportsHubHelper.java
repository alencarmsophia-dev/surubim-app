package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.Normalizer;
import android.widget.EditText;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.EditorInfo;
import android.text.TextWatcher;
import android.text.Editable;
import android.graphics.PorterDuff;
import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Central de Esportes v2.30 — Design Editorial Moderno:
 * - Cortina de abertura com a Logo S oficial do Surubim (R.drawable.logo_mark) sobre o fundo esportivo
 * - Abas editoriais sublinhadas em dourado: Hoje | Campeonatos | Canais
 * - Grade 2 colunas de Campeonatos com cor temática, logo oficial em medalhão de alto contraste e próximo jogo
 * - Agenda detalhada por campeonato agrupada por dia (quando, onde/estádio e canais)
 */
public class SportsHubHelper {

    public interface ChannelActionListener {
        void onOpenSportsChannels(List<String> filterKeywords, String toastMsg);
    }

    public static void open(final Activity act, final int initialTab, final ChannelActionListener listener) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final float d = act.getResources().getDisplayMetrics().density;
        final Handler h = new Handler(Looper.getMainLooper());
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.parseColor("#060911")));
            dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            dlg.getWindow().setStatusBarColor(Color.parseColor("#060911"));
            dlg.getWindow().setNavigationBarColor(Color.parseColor("#060911"));
        }

        final FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#060911"));

        // ===== CONTEÚDO PRINCIPAL =====
        final LinearLayout mainCol = new LinearLayout(act);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        mainCol.setAlpha(0f);

        // 1) Hero compacto e editorial
        FrameLayout hero = new FrameLayout(act);
        ImageView ivHero = new ImageView(act);
        ivHero.setImageResource(R.drawable.banner_esportes);
        ivHero.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(ivHero, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 168)));

        View scrim = new View(act);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#55060911"), Color.parseColor("#CC060911"), Color.parseColor("#FF060911")}));
        hero.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 168)));

        ImageButton btnBack = new ImageButton(act);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_glass_btn);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> dlg.dismiss());
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(d, 38), dp(d, 38), Gravity.TOP | Gravity.START);
        blp.setMargins(dp(d, 16), dp(d, 16), 0, 0);
        hero.addView(btnBack, blp);

        final TextView livePill = new TextView(act);
        livePill.setText("AGENDA ESPORTIVA");
        livePill.setTextColor(Color.parseColor("#E8BE68"));
        livePill.setTextSize(10.5f);
        livePill.setTypeface(Typeface.DEFAULT_BOLD);
        livePill.setLetterSpacing(0.10f);
        livePill.setPadding(dp(d, 12), dp(d, 6), dp(d, 12), dp(d, 6));
        final GradientDrawable lpBg = new GradientDrawable();
        lpBg.setColor(Color.parseColor("#B30B101B"));
        lpBg.setCornerRadius(dp(d, 16));
        lpBg.setStroke(dp(d, 1), Color.parseColor("#55D9A441"));
        livePill.setBackground(lpBg);
        LinearLayout topRightRow = new LinearLayout(act);
        topRightRow.setOrientation(LinearLayout.HORIZONTAL);
        topRightRow.setGravity(Gravity.CENTER_VERTICAL);
        topRightRow.addView(livePill);

        final TextView btnRefresh = new TextView(act);
        btnRefresh.setText("↻");
        btnRefresh.setTextColor(Color.parseColor("#E8BE68"));
        btnRefresh.setTextSize(17f);
        btnRefresh.setTypeface(Typeface.DEFAULT_BOLD);
        btnRefresh.setGravity(Gravity.CENTER);
        GradientDrawable rfBg = new GradientDrawable();
        rfBg.setColor(Color.parseColor("#B30B101B"));
        rfBg.setCornerRadius(dp(d, 18));
        rfBg.setStroke(dp(d, 1), Color.parseColor("#55D9A441"));
        btnRefresh.setBackground(rfBg);
        LinearLayout.LayoutParams rflp = new LinearLayout.LayoutParams(dp(d, 34), dp(d, 34));
        rflp.leftMargin = dp(d, 8);
        topRightRow.addView(btnRefresh, rflp);

        FrameLayout.LayoutParams lplp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lplp.setMargins(0, dp(d, 18), dp(d, 16), 0);
        hero.addView(topRightRow, lplp);

        LinearLayout heroFoot = new LinearLayout(act);
        heroFoot.setOrientation(LinearLayout.VERTICAL);
        TextView hTtl = new TextView(act);
        hTtl.setText("Esportes");
        hTtl.setTextColor(Color.WHITE);
        hTtl.setTextSize(26f);
        hTtl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        heroFoot.addView(hTtl);

        final TextView hSub = new TextView(act);
        hSub.setText("Acompanhe placares ao vivo, campeonatos e canais");
        hSub.setTextColor(Color.parseColor("#9BA5B8"));
        hSub.setTextSize(12.5f);
        heroFoot.addView(hSub);

        FrameLayout.LayoutParams hflp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        hflp.setMargins(dp(d, 18), 0, dp(d, 18), dp(d, 10));
        hero.addView(heroFoot, hflp);
        mainCol.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 168)));

        // 2) Abas editoriais modernas com indicador dourado sublinhado
        LinearLayout tabWrap = new LinearLayout(act);
        tabWrap.setOrientation(LinearLayout.HORIZONTAL);
        tabWrap.setPadding(dp(d, 18), dp(d, 2), dp(d, 18), 0);

        final LinearLayout t0 = makeUnderlineTab(act, d, "Hoje");
        final LinearLayout t1 = makeUnderlineTab(act, d, "Campeonatos");
        final LinearLayout t2 = makeUnderlineTab(act, d, "Canais");
        tabWrap.addView(t0, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabWrap.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabWrap.addView(t2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mainCol.addView(tabWrap);

        View tabDiv = new View(act);
        tabDiv.setBackgroundColor(Color.parseColor("#18FFFFFF"));
        mainCol.addView(tabDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 1)));

        // 2b) Mini Busca estruturada para Jogos de Hoje (time, campeonato, canal ou horário)
        final String[] todayQuery = {""};
        final LinearLayout miniSearchWrap = new LinearLayout(act);
        miniSearchWrap.setOrientation(LinearLayout.HORIZONTAL);
        miniSearchWrap.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable msBg = new GradientDrawable();
        msBg.setColor(Color.parseColor("#0D1322"));
        msBg.setCornerRadius(dp(d, 14));
        msBg.setStroke(dp(d, 1), Color.parseColor("#24FFFFFF"));
        miniSearchWrap.setBackground(msBg);
        miniSearchWrap.setPadding(dp(d, 12), 0, dp(d, 10), 0);

        ImageView icMs = new ImageView(act);
        icMs.setImageResource(R.drawable.ic_search);
        icMs.setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
        miniSearchWrap.addView(icMs, new LinearLayout.LayoutParams(dp(d, 16), dp(d, 16)));

        final EditText etTodaySearch = new EditText(act);
        etTodaySearch.setHint("Buscar time, campeonato, canal ou horário...");
        etTodaySearch.setHintTextColor(Color.parseColor("#6E788E"));
        etTodaySearch.setTextColor(Color.WHITE);
        etTodaySearch.setTextSize(13f);
        etTodaySearch.setBackground(null);
        etTodaySearch.setSingleLine(true);
        etTodaySearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        etTodaySearch.setPadding(dp(d, 10), 0, dp(d, 6), 0);
        miniSearchWrap.addView(etTodaySearch, new LinearLayout.LayoutParams(0, dp(d, 40), 1f));

        final TextView btnClearMs = new TextView(act);
        btnClearMs.setText("×");
        btnClearMs.setTextColor(Color.parseColor("#9BA5B8"));
        btnClearMs.setTextSize(18f);
        btnClearMs.setGravity(Gravity.CENTER);
        btnClearMs.setVisibility(View.GONE);
        miniSearchWrap.addView(btnClearMs, new LinearLayout.LayoutParams(dp(d, 30), dp(d, 30)));

        LinearLayout.LayoutParams mslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mslp.setMargins(dp(d, 16), dp(d, 12), dp(d, 16), dp(d, 2));
        mainCol.addView(miniSearchWrap, mslp);

        // 3) Conteúdo rolável
        final ScrollView scroll = new ScrollView(act);
        scroll.setVerticalScrollBarEnabled(false);
        final LinearLayout contentBox = new LinearLayout(act);
        contentBox.setOrientation(LinearLayout.VERTICAL);
        contentBox.setPadding(dp(d, 16), dp(d, 14), dp(d, 16), dp(d, 28));
        scroll.addView(contentBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mainCol.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(mainCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ===== CORTINA DE ABERTURA CINEMA (Logo S oficial + fundo esportivo, ZERO texto cortado) =====
        final FrameLayout curtain = new FrameLayout(act);
        curtain.setBackgroundColor(Color.parseColor("#05070C"));

        ImageView cBg = new ImageView(act);
        cBg.setImageResource(R.drawable.banner_esportes);
        cBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cBg.setAlpha(0.32f);
        curtain.addView(cBg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View cVig = new View(act);
        cVig.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#9905070C"), Color.parseColor("#5505070C"), Color.parseColor("#E605070C")}));
        curtain.addView(cVig, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout cCenter = new LinearLayout(act);
        cCenter.setOrientation(LinearLayout.VERTICAL);
        cCenter.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView ivLogoS = new ImageView(act);
        ivLogoS.setImageResource(R.drawable.logo_mark);
        ivLogoS.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivLogoS.setAlpha(0f);
        ivLogoS.setScaleX(0.88f);
        ivLogoS.setScaleY(0.88f);
        cCenter.addView(ivLogoS, new LinearLayout.LayoutParams(dp(d, 92), dp(d, 92)));

        ProgressBar pb = new ProgressBar(act);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(dp(d, 26), dp(d, 26));
        pblp.topMargin = dp(d, 22);
        cCenter.addView(pb, pblp);

        curtain.addView(cCenter, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(curtain, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ivLogoS.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(480).start();

        final SportsGuideHelper.GuideData[] holder = {new SportsGuideHelper.GuideData()};
        final int[] curTab = {initialTab};
        final String[] curSport = {"all"};
        final SportsGuideHelper.League[] openLeague = {null};

        final Runnable[] renderFn = new Runnable[1];
        renderFn[0] = () -> {
            setUnderlineTabState(t0, curTab[0] == 0);
            setUnderlineTabState(t1, curTab[0] == 1);
            setUnderlineTabState(t2, curTab[0] == 2);
            contentBox.removeAllViews();
            scroll.scrollTo(0, 0);
            SportsGuideHelper.GuideData data = holder[0];

            miniSearchWrap.setVisibility(curTab[0] == 0 ? View.VISIBLE : View.GONE);
            if (curTab[0] != 0) hideDlgKeyboard(act, etTodaySearch);
            if (curTab[0] == 0) {
                int cFut = 0, cBasq = 0, cLut = 0;
                for (SportsGuideHelper.Match mm : data.matches) {
                    if ("basquete".equals(mm.sport)) cBasq++;
                    else if ("lutas".equals(mm.sport)) cLut++;
                    else cFut++;
                }
                int activeSports = (cFut > 0 ? 1 : 0) + (cBasq > 0 ? 1 : 0) + (cLut > 0 ? 1 : 0);
                if (!"all".equals(curSport[0])) {
                    if (("futebol".equals(curSport[0]) && cFut == 0) || ("basquete".equals(curSport[0]) && cBasq == 0) || ("lutas".equals(curSport[0]) && cLut == 0)) {
                        curSport[0] = "all";
                    }
                }
                if (activeSports >= 2) {
                    HorizontalScrollView spScroll = new HorizontalScrollView(act);
                    spScroll.setHorizontalScrollBarEnabled(false);
                    LinearLayout spRow = new LinearLayout(act);
                    spRow.setOrientation(LinearLayout.HORIZONTAL);
                    String[][] spItems = new String[][]{
                            {"all", "Todos (" + data.matches.size() + ")"},
                            cFut > 0 ? new String[]{"futebol", "Futebol (" + cFut + ")"} : null,
                            cBasq > 0 ? new String[]{"basquete", "Basquete (" + cBasq + ")"} : null,
                            cLut > 0 ? new String[]{"lutas", "Lutas (" + cLut + ")"} : null
                    };
                    for (String[] spIt : spItems) {
                        if (spIt == null) continue;
                        final String key = spIt[0];
                        boolean on = key.equals(curSport[0]);
                        TextView chip = new TextView(act);
                        chip.setText(spIt[1]);
                        chip.setTextSize(12f);
                        chip.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
                        chip.setTextColor(Color.parseColor(on ? "#E8BC66" : "#94A3B8"));
                        chip.setPadding(dp(d, 13), dp(d, 7), dp(d, 13), dp(d, 7));
                        GradientDrawable cbg = new GradientDrawable();
                        cbg.setColor(Color.parseColor(on ? "#28D9A441" : "#0C1220"));
                        cbg.setCornerRadius(dp(d, 18));
                        cbg.setStroke(dp(d, 1), Color.parseColor(on ? "#7AD9A441" : "#1AFFFFFF"));
                        chip.setBackground(cbg);
                        chip.setOnClickListener(v -> { curSport[0] = key; renderFn[0].run(); });
                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        clp.rightMargin = dp(d, 8);
                        spRow.addView(chip, clp);
                    }
                    spScroll.addView(spRow);
                    LinearLayout.LayoutParams sslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    sslp.bottomMargin = dp(d, 10);
                    contentBox.addView(spScroll, sslp);
                }
                SportsGuideHelper.GuideData filteredData = data;
                if (!"all".equals(curSport[0])) {
                    filteredData = new SportsGuideHelper.GuideData();
                    filteredData.leagues.addAll(data.leagues);
                    for (SportsGuideHelper.Match mm : data.matches) {
                        if (curSport[0].equals(mm.sport)) filteredData.matches.add(mm);
                    }
                }
                renderTodayTab(act, d, contentBox, filteredData, todayQuery[0], m -> {
                    hideDlgKeyboard(act, etTodaySearch);
                    openMatchChannels(dlg, listener, m);
                });
            } else if (curTab[0] == 1) {
                if (openLeague[0] != null) {
                    renderLeagueDetail(act, d, contentBox, openLeague[0],
                            () -> { openLeague[0] = null; renderFn[0].run(); },
                            m -> openMatchChannels(dlg, listener, m),
                            lg -> {
                                dlg.dismiss();
                                if (listener != null) {
                                    List<String> kws = new ArrayList<>();
                                    for (String cn : lg.channels) kws.add(cn.toLowerCase(Locale.ROOT));
                                    listener.onOpenSportsChannels(kws, "Canais de " + lg.shortName);
                                }
                            });
                } else {
                    renderLeaguesGrid(act, d, contentBox, data.leagues, lg -> {
                        openLeague[0] = lg;
                        renderFn[0].run();
                    });
                }
            } else {
                dlg.dismiss();
                if (listener != null) listener.onOpenSportsChannels(null, null);
            }
        };

        t0.setOnClickListener(v -> { curTab[0] = 0; openLeague[0] = null; renderFn[0].run(); });
        t1.setOnClickListener(v -> { curTab[0] = 1; openLeague[0] = null; renderFn[0].run(); });
        t2.setOnClickListener(v -> { curTab[0] = 2; renderFn[0].run(); });
        btnRefresh.setOnClickListener(v -> {
            btnRefresh.setAlpha(0.5f);
            btnRefresh.setEnabled(false);
            SportsGuideHelper.fetchFullGuideAsync(true, fresh -> {
                btnRefresh.setAlpha(1f);
                btnRefresh.setEnabled(true);
                if (fresh != null) {
                    holder[0] = fresh;
                    int lv = 0;
                    for (SportsGuideHelper.Match mm : fresh.matches) if ("live".equals(mm.status)) lv++;
                    if (lv > 0) {
                        livePill.setText("● " + lv + " AO VIVO");
                        livePill.setTextColor(Color.parseColor("#34D399"));
                    }
                    renderFn[0].run();
                }
                Toast.makeText(act, "Placares atualizados", Toast.LENGTH_SHORT).show();
            });
        });

        etTodaySearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                todayQuery[0] = s == null ? "" : s.toString();
                btnClearMs.setVisibility(todayQuery[0].trim().isEmpty() ? View.GONE : View.VISIBLE);
                if (curTab[0] == 0) renderFn[0].run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        etTodaySearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                hideDlgKeyboard(act, etTodaySearch);
                return true;
            }
            return false;
        });
        btnClearMs.setOnClickListener(v -> {
            etTodaySearch.setText("");
            hideDlgKeyboard(act, etTodaySearch);
        });
        scroll.setOnTouchListener((v, ev) -> {
            if (etTodaySearch.hasFocus()) hideDlgKeyboard(act, etTodaySearch);
            return false;
        });

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        dlg.show();

        final boolean[] apiDone = {false};
        final boolean[] minTimeDone = {false};
        final boolean[] revealed = {false};

        Runnable tryReveal = () -> {
            if (revealed[0] || !dlg.isShowing()) return;
            if (!apiDone[0] || !minTimeDone[0]) return;
            revealed[0] = true;
            int liveTotal = 0;
            for (SportsGuideHelper.Match m : holder[0].matches) if ("live".equals(m.status)) liveTotal++;
            if (liveTotal > 0) {
                livePill.setText("●  " + liveTotal + " AO VIVO");
                livePill.setTextColor(Color.parseColor("#34D399"));
                lpBg.setStroke(dp(d, 1), Color.parseColor("#8834D399"));
            } else {
                livePill.setText(holder[0].matches.size() > 0 ? (holder[0].matches.size() + " JOGOS HOJE") : "PRÓXIMAS RODADAS");
            }
            TextView tvT0 = (TextView) t0.getChildAt(0);
            tvT0.setText(holder[0].matches.isEmpty() ? "Hoje" : ("Hoje (" + holder[0].matches.size() + ")"));
            renderFn[0].run();
            mainCol.animate().alpha(1f).setDuration(260).start();
            curtain.animate().alpha(0f).setDuration(300).withEndAction(() -> curtain.setVisibility(View.GONE)).start();
        };

        h.postDelayed(() -> { minTimeDone[0] = true; tryReveal.run(); }, 2000L);
        h.postDelayed(() -> { apiDone[0] = true; minTimeDone[0] = true; tryReveal.run(); }, 7200L);

        SportsGuideHelper.fetchFullGuideAsync(data -> {
            if (data != null) holder[0] = data;
            apiDone[0] = true;
            tryReveal.run();
        });
    }

    private interface MatchClick { void onClick(SportsGuideHelper.Match m); }
    private interface LeagueClick { void onClick(SportsGuideHelper.League lg); }

    private static void openMatchChannels(Dialog dlg, ChannelActionListener listener, SportsGuideHelper.Match m) {
        dlg.dismiss();
        if (listener == null) return;
        List<String> kws = new ArrayList<>();
        if (m.home != null && m.home.trim().length() >= 3) kws.add("team:" + m.home.trim().toLowerCase(Locale.ROOT));
        if (m.away != null && m.away.trim().length() >= 3) kws.add("team:" + m.away.trim().toLowerCase(Locale.ROOT));
        for (String cn : m.channels) {
            if (cn != null && !cn.trim().isEmpty()) kws.add(cn.trim().toLowerCase(Locale.ROOT));
        }
        listener.onOpenSportsChannels(kws, "Canais para " + m.home + " × " + m.away);
    }

    private static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD);
        return n.replaceAll("\\p{InCombiningDiacriticalMarks}+", "").toLowerCase(Locale.ROOT).trim();
    }

    private static boolean matchesQuery(SportsGuideHelper.Match m, String qNorm) {
        if (qNorm.isEmpty()) return true;
        StringBuilder hay = new StringBuilder();
        hay.append(norm(m.home)).append(' ')
           .append(norm(m.away)).append(' ')
           .append(norm(m.league)).append(' ')
           .append(norm(m.leagueFull)).append(' ')
           .append(norm(m.timeBrt)).append(' ')
           .append(norm(m.dateBrt)).append(' ')
           .append(norm(m.clock)).append(' ')
           .append(norm(m.venue)).append(' ')
           .append(norm(m.channelsText())).append(' ');
        if ("live".equals(m.status)) hay.append("ao vivo ");
        String full = hay.toString();
        for (String tok : qNorm.split("\\s+")) {
            if (!tok.isEmpty() && !full.contains(tok)) return false;
        }
        return true;
    }

    private static void hideDlgKeyboard(Activity act, EditText et) {
        try {
            if (et != null) {
                et.clearFocus();
                InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(et.getWindowToken(), 0);
            }
        } catch (Exception ignored) {}
    }

    private static void renderTodayTab(Activity act, float d, LinearLayout box, SportsGuideHelper.GuideData data, String rawQuery, MatchClick onMatch) {
        String qNorm = norm(rawQuery);
        List<SportsGuideHelper.Match> live = new ArrayList<>();
        List<SportsGuideHelper.Match> other = new ArrayList<>();
        for (SportsGuideHelper.Match m : data.matches) {
            if (!matchesQuery(m, qNorm)) continue;
            if ("live".equals(m.status)) live.add(m); else other.add(m);
        }

        if (!qNorm.isEmpty()) {
            int total = live.size() + other.size();
            if (total == 0) {
                // Se não achou nos de hoje, procura também nos próximos da semana!
                List<SportsGuideHelper.Match> weekHits = new ArrayList<>();
                for (SportsGuideHelper.League lg : data.leagues) {
                    for (SportsGuideHelper.Match m : lg.upcoming) {
                        if (matchesQuery(m, qNorm)) weekHits.add(m);
                    }
                }
                if (!weekHits.isEmpty()) {
                    box.addView(makeSectionLabel(act, d, weekHits.size() + (weekHits.size() == 1 ? " JOGO ENCONTRADO NA SEMANA" : " JOGOS ENCONTRADOS NA SEMANA"), "#D9A441"));
                    for (SportsGuideHelper.Match m : weekHits) box.addView(makeScoreboardCard(act, d, m, true, onMatch));
                    return;
                }
                box.addView(makeEmptyState(act, d, "Nenhum jogo encontrado para \"" + rawQuery.trim() + "\"", "Tente buscar por outro time, campeonato, canal (ex.: Premiere, ESPN) ou horário (ex.: 21:30)."));
                return;
            }
            box.addView(makeSectionLabel(act, d, total + (total == 1 ? " JOGO ENCONTRADO" : " JOGOS ENCONTRADOS"), "#E8BE68"));
            for (SportsGuideHelper.Match m : live) box.addView(makeScoreboardCard(act, d, m, false, onMatch));
            for (SportsGuideHelper.Match m : other) box.addView(makeScoreboardCard(act, d, m, false, onMatch));
            return;
        }

        if (!live.isEmpty()) {
            box.addView(makeSectionLabel(act, d, "AO VIVO AGORA", "#34D399"));
            for (SportsGuideHelper.Match m : live) box.addView(makeScoreboardCard(act, d, m, false, onMatch));
        }
        if (!other.isEmpty()) {
            box.addView(makeSectionLabel(act, d, "PROGRAMAÇÃO DE HOJE", "#D9A441"));
            for (SportsGuideHelper.Match m : other) box.addView(makeScoreboardCard(act, d, m, false, onMatch));
        }

        if (live.isEmpty() && other.isEmpty()) {
            List<SportsGuideHelper.Match> week = new ArrayList<>();
            for (SportsGuideHelper.League lg : data.leagues) {
                for (int i = 0; i < Math.min(3, lg.upcoming.size()); i++) week.add(lg.upcoming.get(i));
            }
            if (!week.isEmpty()) {
                box.addView(makeSectionLabel(act, d, "PRÓXIMOS JOGOS DA SEMANA", "#D9A441"));
                for (SportsGuideHelper.Match m : week) box.addView(makeScoreboardCard(act, d, m, true, onMatch));
            } else {
                box.addView(makeEmptyState(act, d, "Sem jogos ao vivo no momento", "Explore a aba Campeonatos ou vá direto para Canais para assistir à programação esportiva 24h."));
            }
        }
    }

    private static void renderLeaguesGrid(Activity act, float d, LinearLayout box, List<SportsGuideHelper.League> leagues, LeagueClick onLeague) {
        if (leagues == null || leagues.isEmpty()) {
            box.addView(makeEmptyState(act, d, "Campeonatos indisponíveis agora", "Verifique sua conexão e tente novamente em instantes."));
            return;
        }

        // Destaque estratégico no topo para campeonatos com jogo ao vivo agora
        List<SportsGuideHelper.League> liveLeagues = new ArrayList<>();
        for (SportsGuideHelper.League lg : leagues) {
            if (lg.liveCount > 0) liveLeagues.add(lg);
        }
        if (!liveLeagues.isEmpty()) {
            box.addView(makeSectionLabel(act, d, "EM CAMPO AGORA", "#34D399"));
            for (SportsGuideHelper.League lg : liveLeagues) {
                box.addView(makeLeagueRowCard(act, d, lg, true, onLeague));
            }
        }

        box.addView(makeSectionLabel(act, d, "PRINCIPAIS CAMPEONATOS", "#D9A441"));
        for (SportsGuideHelper.League lg : leagues) {
            if (lg.liveCount > 0) continue;
            box.addView(makeLeagueRowCard(act, d, lg, false, onLeague));
        }
    }

    private static LinearLayout makeLeagueRowCard(Activity act, float d, final SportsGuideHelper.League lg, boolean featuredLive, final LeagueClick onLeague) {
        int accent = Color.parseColor("#D9A441");
        try { if (lg.color != null && lg.color.startsWith("#")) accent = Color.parseColor(lg.color); } catch (Exception ignored) {}
        int tintLeft = Color.argb(featuredLive ? 52 : 28, Color.red(accent), Color.green(accent), Color.blue(accent));

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(d, 14), dp(d, 13), dp(d, 14), dp(d, 13));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{tintLeft, Color.parseColor("#0B101C")});
        bg.setCornerRadius(dp(d, 16));
        bg.setStroke(dp(d, 1), featuredLive ? Color.parseColor("#7734D399") : Color.parseColor("#20FFFFFF"));
        row.setBackground(bg);

        // Medalhão circular limpo (sem quadrado branco seco!)
        FrameLayout logoBadge = makeLeagueLogoMedallion(act, d, lg.logo, lg.shortName, 44);
        LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(dp(d, 44), dp(d, 44));
        lblp.rightMargin = dp(d, 14);
        row.addView(logoBadge, lblp);

        // Coluna central com largura total (nome + próximo confronto sem cortar)
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView nm = new TextView(act);
        nm.setText(lg.name != null && !lg.name.isEmpty() ? lg.name : lg.shortName);
        nm.setTextColor(Color.WHITE);
        nm.setTextSize(15f);
        nm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nm.setMaxLines(1);
        nm.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(nm);

        TextView sub = new TextView(act);
        if (!lg.upcoming.isEmpty()) {
            SportsGuideHelper.Match nxt = lg.upcoming.get(0);
            String pTxt = "live".equals(nxt.status)
                    ? (nxt.home + " " + nxt.homeScore + " × " + nxt.awayScore + " " + nxt.away + (nxt.clock.isEmpty() ? "" : ("  ·  " + nxt.clock)))
                    : (nxt.dateBrt + " às " + nxt.timeBrt + "  ·  " + nxt.home + " × " + nxt.away);
            sub.setText(pTxt);
            sub.setTextColor(Color.parseColor(featuredLive ? "#A7F3D0" : "#CBD5E1"));
        } else {
            sub.setText(lg.channelsText());
            sub.setTextColor(Color.parseColor("#8A94A8"));
        }
        sub.setTextSize(12f);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, dp(d, 3), 0, 0);
        col.addView(sub);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Pill direita com plural correto + seta
        TextView pill = new TextView(act);
        if (lg.liveCount > 0) {
            pill.setText("● " + lg.liveCount + " VIVO");
            pill.setTextColor(Color.parseColor("#34D399"));
        } else if (lg.upcomingCount > 0) {
            pill.setText(lg.upcomingCount + (lg.upcomingCount == 1 ? " jogo" : " jogos"));
            pill.setTextColor(Color.parseColor("#E8BE68"));
        } else {
            pill.setText("Agenda");
            pill.setTextColor(Color.parseColor("#8A94A8"));
        }
        pill.setTextSize(10.5f);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setPadding(dp(d, 9), dp(d, 4), dp(d, 9), dp(d, 4));
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(Color.parseColor("#99060911"));
        pbg.setCornerRadius(dp(d, 11));
        pill.setBackground(pbg);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = dp(d, 8);
        row.addView(pill, plp);

        TextView arr = new TextView(act);
        arr.setText("›");
        arr.setTextColor(Color.parseColor("#D9A441"));
        arr.setTextSize(20f);
        arr.setPadding(dp(d, 8), 0, 0, 0);
        row.addView(arr);

        row.setOnClickListener(v -> { if (onLeague != null) onLeague.onClick(lg); });

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(d, 10);
        row.setLayoutParams(rlp);
        return row;
    }

    private static void renderLeagueDetail(Activity act, float d, LinearLayout box, final SportsGuideHelper.League lg,
                                           Runnable onBack, MatchClick onMatch, LeagueClick onWatchLeague) {
        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, 0, dp(d, 14));

        TextView btnBack = makeSmallPill(act, d, "‹ Campeonatos", false);
        btnBack.setOnClickListener(v -> onBack.run());
        bar.addView(btnBack, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 34)));

        View sp = new View(act);
        bar.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView btnCh = makeSmallPill(act, d, "Canais da liga ›", true);
        btnCh.setOnClickListener(v -> onWatchLeague.onClick(lg));
        bar.addView(btnCh, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 34)));
        box.addView(bar);

        // Header sofisticado do campeonato
        LinearLayout hdr = new LinearLayout(act);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(d, 14), dp(d, 14), dp(d, 14), dp(d, 14));
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(Color.parseColor("#0D1424"));
        hbg.setCornerRadius(dp(d, 16));
        hbg.setStroke(dp(d, 1), Color.parseColor("#44D9A441"));
        hdr.setBackground(hbg);

        FrameLayout logoW = makeLeagueLogoMedallion(act, d, lg.logo, lg.shortName, 48);
        LinearLayout.LayoutParams lwlp = new LinearLayout.LayoutParams(dp(d, 48), dp(d, 48));
        lwlp.rightMargin = dp(d, 14);
        hdr.addView(logoW, lwlp);

        LinearLayout hcol = new LinearLayout(act);
        hcol.setOrientation(LinearLayout.VERTICAL);
        TextView hnm = new TextView(act);
        hnm.setText(lg.name);
        hnm.setTextColor(Color.WHITE);
        hnm.setTextSize(17f);
        hnm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hcol.addView(hnm);

        TextView hch = new TextView(act);
        hch.setText("Transmissão: " + lg.channelsText());
        hch.setTextColor(Color.parseColor("#E8BE68"));
        hch.setTextSize(12f);
        hcol.addView(hch);
        hdr.addView(hcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(d, 16);
        box.addView(hdr, hlp);

        if (lg.upcoming.isEmpty()) {
            box.addView(makeEmptyState(act, d, "Sem partidas pendentes nos próximos 7 dias", "Toque em \"Canais da liga\" acima para assistir reprises, programas esportivos e canais ao vivo."));
            return;
        }

        // Agrupar jogos pendentes por data (ex: "27/11", "28/11", ...)
        Map<String, List<SportsGuideHelper.Match>> byDate = new LinkedHashMap<>();
        for (SportsGuideHelper.Match m : lg.upcoming) {
            String key = "live".equals(m.status) ? "AO VIVO AGORA" : ("DIA " + (m.dateBrt.isEmpty() ? "EM BREVE" : m.dateBrt));
            if (!byDate.containsKey(key)) byDate.put(key, new ArrayList<>());
            byDate.get(key).add(m);
        }
        for (Map.Entry<String, List<SportsGuideHelper.Match>> en : byDate.entrySet()) {
            boolean isLiveGrp = "AO VIVO AGORA".equals(en.getKey());
            box.addView(makeSectionLabel(act, d, en.getKey(), isLiveGrp ? "#34D399" : "#9BA5B8"));
            for (SportsGuideHelper.Match m : en.getValue()) {
                box.addView(makeScoreboardCard(act, d, m, false, onMatch));
            }
        }
    }

    private static LinearLayout makeScoreboardCard(Activity act, float d, final SportsGuideHelper.Match m, boolean showDate, final MatchClick onMatch) {
        boolean isLive = "live".equals(m.status);
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(d, 14), dp(d, 12), dp(d, 14), dp(d, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(isLive ? "#0D1E19" : "#0C1220"));
        bg.setCornerRadius(dp(d, 16));
        bg.setStroke(dp(d, 1), Color.parseColor(isLive ? "#6634D399" : "#1FFFFFFF"));
        card.setBackground(bg);

        // Linha topo: Liga + Status
        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvLg = new TextView(act);
        tvLg.setText(m.league);
        tvLg.setTextColor(Color.parseColor("#8F9AB0"));
        tvLg.setTextSize(10.5f);
        tvLg.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(tvLg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvSt = new TextView(act);
        String stTxt = isLive
                ? ("● AO VIVO · " + m.clock)
                : (showDate && !m.dateBrt.isEmpty() ? (m.dateBrt + " · " + m.timeBrt) : m.timeBrt);
        tvSt.setText(stTxt);
        tvSt.setTextColor(Color.parseColor(isLive ? "#34D399" : "#E8BE68"));
        tvSt.setTextSize(11f);
        tvSt.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(tvSt);
        card.addView(top);

        // Placar horizontal moderno
        LinearLayout mid = new LinearLayout(act);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setPadding(0, dp(d, 10), 0, dp(d, 8));

        LinearLayout hCol = new LinearLayout(act);
        hCol.setOrientation(LinearLayout.HORIZONTAL);
        hCol.setGravity(Gravity.CENTER_VERTICAL);
        hCol.addView(makeTeamCrest(act, d, m.homeLogo, m.home, 28), new LinearLayout.LayoutParams(dp(d, 28), dp(d, 28)));
        TextView tvH = new TextView(act);
        tvH.setText(m.home);
        tvH.setTextColor(Color.WHITE);
        tvH.setTextSize(13f);
        tvH.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvH.setMaxLines(1);
        tvH.setEllipsize(TextUtils.TruncateAt.END);
        tvH.setPadding(dp(d, 8), 0, 0, 0);
        hCol.addView(tvH, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mid.addView(hCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvSc = new TextView(act);
        tvSc.setText("pre".equals(m.status) ? "×" : (m.homeScore + " – " + m.awayScore));
        tvSc.setTextColor(Color.parseColor(isLive ? "#34D399" : "#F8FAFC"));
        tvSc.setTextSize("pre".equals(m.status) ? 16f : 18f);
        tvSc.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvSc.setGravity(Gravity.CENTER);
        tvSc.setPadding(dp(d, 8), 0, dp(d, 8), 0);
        mid.addView(tvSc);

        LinearLayout aCol = new LinearLayout(act);
        aCol.setOrientation(LinearLayout.HORIZONTAL);
        aCol.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        TextView tvA = new TextView(act);
        tvA.setText(m.away);
        tvA.setTextColor(Color.WHITE);
        tvA.setTextSize(13f);
        tvA.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvA.setGravity(Gravity.END);
        tvA.setMaxLines(1);
        tvA.setEllipsize(TextUtils.TruncateAt.END);
        tvA.setPadding(0, 0, dp(d, 8), 0);
        aCol.addView(tvA, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        aCol.addView(makeTeamCrest(act, d, m.awayLogo, m.away, 28), new LinearLayout.LayoutParams(dp(d, 28), dp(d, 28)));
        mid.addView(aCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(mid);

        // Rodapé: estádio + canais + botão assistir
        LinearLayout bot = new LinearLayout(act);
        bot.setOrientation(LinearLayout.HORIZONTAL);
        bot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout metaCol = new LinearLayout(act);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvCh = new TextView(act);
        tvCh.setText(m.channelsText());
        tvCh.setTextColor(Color.parseColor("#D9A441"));
        tvCh.setTextSize(11f);
        tvCh.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        metaCol.addView(tvCh);
        if (m.venue != null && !m.venue.isEmpty()) {
            TextView tvV = new TextView(act);
            tvV.setText(m.venue);
            tvV.setTextColor(Color.parseColor("#7D879C"));
            tvV.setTextSize(10.5f);
            tvV.setMaxLines(1);
            tvV.setEllipsize(TextUtils.TruncateAt.END);
            metaCol.addView(tvV);
        }
        bot.addView(metaCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btn = makeSmallPill(act, d, isLive ? "Assistir ›" : "Canais ›", isLive);
        btn.setOnClickListener(v -> { if (onMatch != null) onMatch.onClick(m); });
        bot.addView(btn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30)));
        card.addView(bot);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(d, 10);
        card.setLayoutParams(clp);
        return card;
    }

    private static FrameLayout makeLeagueLogoMedallion(Activity act, float d, String url, String fallbackName, int sizeDp) {
        FrameLayout wrap = new FrameLayout(act);
        GradientDrawable bg = new GradientDrawable();
        // Medalhão branco suave para que logos escuros da ESPN (Brasileirão, Champions, etc.) brilhem com contraste perfeito!
        bg.setColor(Color.parseColor(url != null && url.startsWith("http") ? "#F2FFFFFF" : "#151D30"));
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(dp(d, 1), Color.parseColor("#2AFFFFFF"));
        wrap.setBackground(bg);

        TextView mono = new TextView(act);
        String ini = (fallbackName != null && fallbackName.length() >= 2) ? fallbackName.substring(0, 2).toUpperCase(Locale.ROOT) : "SP";
        mono.setText(ini);
        mono.setTextColor(Color.parseColor("#D9A441"));
        mono.setTextSize(12f);
        mono.setTypeface(Typeface.DEFAULT_BOLD);
        mono.setGravity(Gravity.CENTER);
        wrap.addView(mono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = dp(d, 7);
        iv.setPadding(pad, pad, pad, pad);
        wrap.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (url != null && url.startsWith("http")) {
            ImageLoader.get(act).load(url, iv);
            mono.setVisibility(View.INVISIBLE);
        }
        return wrap;
    }

    private static FrameLayout makeTeamCrest(Activity act, float d, String url, String fallbackName, int sizeDp) {
        FrameLayout wrap = new FrameLayout(act);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#141C2E"));
        bg.setShape(GradientDrawable.OVAL);
        wrap.setBackground(bg);

        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = dp(d, 3);
        iv.setPadding(pad, pad, pad, pad);
        wrap.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (url != null && url.startsWith("http")) {
            ImageLoader.get(act).load(url, iv);
        }
        return wrap;
    }

    private static LinearLayout makeUnderlineTab(Activity act, float d, String label) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView tv = new TextView(act);
        tv.setText(label);
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(0, dp(d, 10), 0, dp(d, 10));
        col.addView(tv);

        View bar = new View(act);
        bar.setBackgroundColor(Color.parseColor("#D9A441"));
        col.addView(bar, new LinearLayout.LayoutParams(dp(d, 38), dp(d, 2.5f)));
        return col;
    }

    private static void setUnderlineTabState(LinearLayout tab, boolean active) {
        TextView tv = (TextView) tab.getChildAt(0);
        View bar = tab.getChildAt(1);
        tv.setTextColor(active ? Color.WHITE : Color.parseColor("#7D879C"));
        bar.setVisibility(active ? View.VISIBLE : View.INVISIBLE);
    }

    private static TextView makeSectionLabel(Activity act, float d, String txt, String colorHex) {
        TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setTextColor(Color.parseColor(colorHex));
        tv.setTextSize(10.5f);
        tv.setLetterSpacing(0.15f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(d, 2), dp(d, 4), 0, dp(d, 10));
        return tv;
    }

    private static TextView makeSmallPill(Activity act, float d, String txt, boolean gold) {
        TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(11.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(gold ? Color.parseColor("#120E08") : Color.parseColor("#E6ECF6"));
        tv.setPadding(dp(d, 13), 0, dp(d, 13), 0);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(d, 15));
        g.setColor(gold ? Color.parseColor("#D9A441") : Color.parseColor("#162035"));
        if (!gold) g.setStroke(dp(d, 1), Color.parseColor("#2AFFFFFF"));
        tv.setBackground(g);
        return tv;
    }

    private static LinearLayout makeEmptyState(Activity act, float d, String title, String sub) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(d, 20), dp(d, 36), dp(d, 20), dp(d, 36));
        TextView t = new TextView(act);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15.5f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView s = new TextView(act);
        s.setText(sub);
        s.setTextColor(Color.parseColor("#8F9AB0"));
        s.setTextSize(13f);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, dp(d, 6), 0, 0);
        box.addView(s);
        return box;
    }

    private static int dp(float d, float v) { return Math.round(v * d); }
}
