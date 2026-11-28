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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Central de Esportes Premium (v2.29):
 * - Cortina de entrada elegante (~2.1s) aguardando /api/esportes para nunca piscar tela vazia
 * - Banner Hero com jogadores e estádio
 * - 3 abas sofisticadas: Jogos de Hoje | Campeonatos (tabela grande com logos + jogos pendentes) | Canais
 */
public class SportsHubHelper {

    public interface ChannelActionListener {
        void onOpenSportsChannels(List<String> filterKeywords, String toastMsg);
    }

    public static void open(final Activity act, final int initialTab, final ChannelActionListener listener) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final float d = act.getResources().getDisplayMetrics().density;
        final Handler h = new Handler(Looper.getMainLooper());
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#060911"));

        // ===== CONTEÚDO PRINCIPAL (começa oculto até a API + 2s concluírem) =====
        final LinearLayout mainCol = new LinearLayout(act);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        mainCol.setAlpha(0f);

        // 1) Banner Hero com jogadores
        FrameLayout hero = new FrameLayout(act);
        ImageView ivHero = new ImageView(act);
        ivHero.setImageResource(R.drawable.banner_esportes);
        ivHero.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(ivHero, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 192)));

        View scrim = new View(act);
        GradientDrawable scBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#44060911"), Color.parseColor("#CC060911"), Color.parseColor("#FF060911")});
        scrim.setBackground(scBg);
        hero.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 192)));

        ImageButton btnBack = new ImageButton(act);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_glass_btn);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> dlg.dismiss());
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(d, 38), dp(d, 38), Gravity.TOP | Gravity.START);
        blp.setMargins(dp(d, 16), dp(d, 18), 0, 0);
        hero.addView(btnBack, blp);

        LinearLayout heroMeta = new LinearLayout(act);
        heroMeta.setOrientation(LinearLayout.VERTICAL);
        TextView hEy = new TextView(act);
        hEy.setText("CENTRAL DE ESPORTES");
        hEy.setTextColor(Color.parseColor("#D9A441"));
        hEy.setTextSize(10.5f);
        hEy.setLetterSpacing(0.18f);
        hEy.setTypeface(Typeface.DEFAULT_BOLD);
        heroMeta.addView(hEy);

        TextView hTtl = new TextView(act);
        hTtl.setText("Jogos, Campeonatos e Canais");
        hTtl.setTextColor(Color.WHITE);
        hTtl.setTextSize(22f);
        hTtl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        heroMeta.addView(hTtl);

        final TextView hSub = new TextView(act);
        hSub.setText("Agenda esportiva atualizada em tempo real");
        hSub.setTextColor(Color.parseColor("#A5B0C4"));
        hSub.setTextSize(12.5f);
        heroMeta.addView(hSub);

        FrameLayout.LayoutParams hmlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        hmlp.setMargins(dp(d, 16), 0, dp(d, 16), dp(d, 12));
        hero.addView(heroMeta, hmlp);
        mainCol.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 192)));

        // 2) Barra de 3 Abas elegantes: Jogos de Hoje | Campeonatos | Canais Ao Vivo
        LinearLayout tabBar = new LinearLayout(act);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(d, 16), dp(d, 4), dp(d, 16), dp(d, 12));
        final TextView tabToday = makeTabPill(act, d, "Jogos de Hoje", true);
        final TextView tabLeagues = makeTabPill(act, d, "Campeonatos", false);
        final TextView tabChannels = makeTabPill(act, d, "Canais", false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(d, 38), 1f);
        LinearLayout.LayoutParams tlpM = new LinearLayout.LayoutParams(0, dp(d, 38), 1f);
        tlpM.leftMargin = dp(d, 8);
        tabBar.addView(tabToday, tlp);
        tabBar.addView(tabLeagues, tlpM);
        tabBar.addView(tabChannels, tlpM);
        mainCol.addView(tabBar);

        // 3) Área rolável do conteúdo das abas
        final ScrollView scroll = new ScrollView(act);
        scroll.setVerticalScrollBarEnabled(false);
        final LinearLayout contentBox = new LinearLayout(act);
        contentBox.setOrientation(LinearLayout.VERTICAL);
        contentBox.setPadding(dp(d, 16), dp(d, 2), dp(d, 16), dp(d, 28));
        scroll.addView(contentBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mainCol.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(mainCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ===== CORTINA DE CARREGAMENTO ELEGANTE (2.1s mínimo para carregar tudo antes de revelar) =====
        final FrameLayout curtain = new FrameLayout(act);
        curtain.setBackgroundColor(Color.parseColor("#060911"));
        ImageView cBg = new ImageView(act);
        cBg.setImageResource(R.drawable.banner_esportes);
        cBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cBg.setAlpha(0.24f);
        curtain.addView(cBg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout cBox = new LinearLayout(act);
        cBox.setOrientation(LinearLayout.VERTICAL);
        cBox.setGravity(Gravity.CENTER);
        ProgressBar pb = new ProgressBar(act);
        cBox.addView(pb, new LinearLayout.LayoutParams(dp(d, 36), dp(d, 36)));

        TextView cTtl = new TextView(act);
        cTtl.setText("Central de Esportes");
        cTtl.setTextColor(Color.WHITE);
        cTtl.setTextSize(19f);
        cTtl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        cTtl.setPadding(0, dp(d, 14), 0, dp(d, 4));
        cBox.addView(cTtl);

        TextView cSub = new TextView(act);
        cSub.setText("Carregando jogos de hoje e campeonatos...");
        cSub.setTextColor(Color.parseColor("#D9A441"));
        cSub.setTextSize(12.5f);
        cBox.addView(cSub);

        curtain.addView(cBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(curtain, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final SportsGuideHelper.GuideData[] holder = {new SportsGuideHelper.GuideData()};
        final int[] curTab = {initialTab};
        final SportsGuideHelper.League[] openLeague = {null};

        final Runnable[] renderFn = new Runnable[1];
        renderFn[0] = () -> {
            styleTabPill(tabToday, d, curTab[0] == 0);
            styleTabPill(tabLeagues, d, curTab[0] == 1);
            styleTabPill(tabChannels, d, curTab[0] == 2);
            contentBox.removeAllViews();
            scroll.scrollTo(0, 0);
            SportsGuideHelper.GuideData data = holder[0];

            if (curTab[0] == 0) {
                // ABA 1: JOGOS DE HOJE
                if (data.matches.isEmpty()) {
                    contentBox.addView(makeEmptyState(act, d, "Nenhum jogo principal agendado para hoje", "Veja a aba Campeonatos para consultar as próximas rodadas ou abra os Canais Ao Vivo."));
                } else {
                    for (SportsGuideHelper.Match m : data.matches) {
                        contentBox.addView(makeRichMatchCard(act, d, m, false, () -> {
                            dlg.dismiss();
                            if (listener != null) {
                                List<String> kws = new ArrayList<>();
                                if (m.home != null && m.home.length() >= 4) kws.add(m.home.toLowerCase(Locale.ROOT));
                                if (m.away != null && m.away.length() >= 4) kws.add(m.away.toLowerCase(Locale.ROOT));
                                for (String cn : m.channels) kws.add(cn.toLowerCase(Locale.ROOT));
                                listener.onOpenSportsChannels(kws, "Canais para " + m.home + " × " + m.away);
                            }
                        }));
                    }
                }
            } else if (curTab[0] == 1) {
                // ABA 2: CAMPEONATOS (Tabela grande com logos -> clique abre jogos pendentes com quando e onde)
                if (openLeague[0] != null) {
                    final SportsGuideHelper.League lg = openLeague[0];
                    LinearLayout backRow = new LinearLayout(act);
                    backRow.setOrientation(LinearLayout.HORIZONTAL);
                    backRow.setGravity(Gravity.CENTER_VERTICAL);
                    backRow.setPadding(0, 0, 0, dp(d, 14));
                    TextView bBackLg = makeActionPill(act, d, "‹ Todos os campeonatos", false);
                    bBackLg.setPadding(dp(d, 14), 0, dp(d, 14), 0);
                    bBackLg.setOnClickListener(v -> { openLeague[0] = null; renderFn[0].run(); });
                    backRow.addView(bBackLg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 34)));
                    contentBox.addView(backRow);

                    // Cabeçalho sofisticado do campeonato selecionado
                    LinearLayout lgHdr = new LinearLayout(act);
                    lgHdr.setOrientation(LinearLayout.HORIZONTAL);
                    lgHdr.setGravity(Gravity.CENTER_VERTICAL);
                    lgHdr.setPadding(dp(d, 14), dp(d, 14), dp(d, 14), dp(d, 14));
                    GradientDrawable lhBg = new GradientDrawable();
                    lhBg.setColor(Color.parseColor("#0E1525"));
                    lhBg.setCornerRadius(dp(d, 16));
                    lhBg.setStroke(dp(d, 1), Color.parseColor("#44D9A441"));
                    lgHdr.setBackground(lhBg);

                    FrameLayout logoWrap = makeLogoCircle(act, d, lg.logo, lg.shortName, 48);
                    LinearLayout.LayoutParams lwl = new LinearLayout.LayoutParams(dp(d, 48), dp(d, 48));
                    lwl.rightMargin = dp(d, 14);
                    lgHdr.addView(logoWrap, lwl);

                    LinearLayout lhCol = new LinearLayout(act);
                    lhCol.setOrientation(LinearLayout.VERTICAL);
                    TextView lt = new TextView(act);
                    lt.setText(lg.name);
                    lt.setTextColor(Color.WHITE);
                    lt.setTextSize(16.5f);
                    lt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                    lhCol.addView(lt);
                    TextView ls = new TextView(act);
                    ls.setText("Onde assistir: " + lg.channelsText());
                    ls.setTextColor(Color.parseColor("#E8BE68"));
                    ls.setTextSize(12f);
                    lhCol.addView(ls);
                    lgHdr.addView(lhCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    LinearLayout.LayoutParams lhlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lhlp.bottomMargin = dp(d, 14);
                    contentBox.addView(lgHdr, lhlp);

                    TextView sec = new TextView(act);
                    sec.setText("PRÓXIMOS JOGOS E RODADAS PENDENTES");
                    sec.setTextColor(Color.parseColor("#9BA5B8"));
                    sec.setTextSize(10.5f);
                    sec.setLetterSpacing(0.14f);
                    sec.setTypeface(Typeface.DEFAULT_BOLD);
                    sec.setPadding(dp(d, 2), 0, 0, dp(d, 10));
                    contentBox.addView(sec);

                    if (lg.upcoming.isEmpty()) {
                        contentBox.addView(makeEmptyState(act, d, "Sem jogos agendados nos próximos 7 dias", "Assim que a próxima rodada abrir, os confrontos aparecerão aqui com data, horário e estádio."));
                    } else {
                        for (SportsGuideHelper.Match m : lg.upcoming) {
                            contentBox.addView(makeRichMatchCard(act, d, m, true, () -> {
                                dlg.dismiss();
                                if (listener != null) {
                                    List<String> kws = new ArrayList<>();
                                    if (m.home != null && m.home.length() >= 4) kws.add(m.home.toLowerCase(Locale.ROOT));
                                    if (m.away != null && m.away.length() >= 4) kws.add(m.away.toLowerCase(Locale.ROOT));
                                    for (String cn : m.channels) kws.add(cn.toLowerCase(Locale.ROOT));
                                    listener.onOpenSportsChannels(kws, "Canais para " + m.home + " × " + m.away);
                                }
                            }));
                        }
                    }
                } else {
                    // Tabela grande e sofisticada de Campeonatos Principais
                    TextView tblHead = new TextView(act);
                    tblHead.setText("PRINCIPAIS CAMPEONATOS  ·  TOQUE PARA VER OS JOGOS");
                    tblHead.setTextColor(Color.parseColor("#D9A441"));
                    tblHead.setTextSize(10.5f);
                    tblHead.setLetterSpacing(0.14f);
                    tblHead.setTypeface(Typeface.DEFAULT_BOLD);
                    tblHead.setPadding(dp(d, 2), 0, 0, dp(d, 10));
                    contentBox.addView(tblHead);

                    for (final SportsGuideHelper.League lg : data.leagues) {
                        LinearLayout row = new LinearLayout(act);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(dp(d, 14), dp(d, 14), dp(d, 14), dp(d, 14));
                        GradientDrawable rbg = new GradientDrawable();
                        rbg.setColor(Color.parseColor(lg.liveCount > 0 ? "#0F1E1A" : "#0D1321"));
                        rbg.setCornerRadius(dp(d, 14));
                        rbg.setStroke(dp(d, 1), Color.parseColor(lg.liveCount > 0 ? "#5534D399" : "#22FFFFFF"));
                        row.setBackground(rbg);

                        FrameLayout logoW = makeLogoCircle(act, d, lg.logo, lg.shortName, 46);
                        LinearLayout.LayoutParams lwp = new LinearLayout.LayoutParams(dp(d, 46), dp(d, 46));
                        lwp.rightMargin = dp(d, 14);
                        row.addView(logoW, lwp);

                        LinearLayout col = new LinearLayout(act);
                        col.setOrientation(LinearLayout.VERTICAL);
                        TextView nm = new TextView(act);
                        nm.setText(lg.name);
                        nm.setTextColor(Color.WHITE);
                        nm.setTextSize(15f);
                        nm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                        col.addView(nm);

                        TextView meta = new TextView(act);
                        String statusStr = lg.liveCount > 0
                                ? (lg.liveCount + " ao vivo agora  ·  " + lg.upcomingCount + " na semana")
                                : (lg.upcomingCount > 0 ? (lg.upcomingCount + " jogos pendentes na semana") : "Sem jogos nos próximos 7 dias");
                        meta.setText(statusStr);
                        meta.setTextColor(Color.parseColor(lg.liveCount > 0 ? "#34D399" : "#95A0B5"));
                        meta.setTextSize(12f);
                        meta.setPadding(0, dp(d, 2), 0, dp(d, 2));
                        col.addView(meta);

                        TextView chs = new TextView(act);
                        chs.setText(lg.channelsText());
                        chs.setTextColor(Color.parseColor("#D9A441"));
                        chs.setTextSize(11.5f);
                        col.addView(chs);

                        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                        TextView arr = new TextView(act);
                        arr.setText("›");
                        arr.setTextColor(Color.parseColor("#D9A441"));
                        arr.setTextSize(22f);
                        arr.setPadding(dp(d, 8), 0, 0, 0);
                        row.addView(arr);

                        row.setOnClickListener(v -> {
                            openLeague[0] = lg;
                            renderFn[0].run();
                        });

                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        rlp.bottomMargin = dp(d, 10);
                        contentBox.addView(row, rlp);
                    }
                }
            } else {
                // ABA 3: CANAIS AO VIVO (atalho direto para a lista completa de canais de Esportes)
                dlg.dismiss();
                if (listener != null) listener.onOpenSportsChannels(null, null);
            }
        };

        tabToday.setOnClickListener(v -> { curTab[0] = 0; openLeague[0] = null; renderFn[0].run(); });
        tabLeagues.setOnClickListener(v -> { curTab[0] = 1; openLeague[0] = null; renderFn[0].run(); });
        tabChannels.setOnClickListener(v -> { curTab[0] = 2; renderFn[0].run(); });

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        dlg.show();

        // Sincroniza: aguarda API responder E pelo menos 2.1s de cortina (sem nunca travar além de 3.2s)
        final boolean[] apiDone = {false};
        final boolean[] minTimeDone = {false};
        final boolean[] revealed = {false};

        Runnable tryReveal = () -> {
            if (revealed[0] || !dlg.isShowing()) return;
            if (!apiDone[0] || !minTimeDone[0]) return;
            revealed[0] = true;
            int liveTotal = 0;
            for (SportsGuideHelper.Match m : holder[0].matches) if ("live".equals(m.status)) liveTotal++;
            hSub.setText(liveTotal > 0
                    ? (liveTotal + (liveTotal == 1 ? " jogo ao vivo agora" : " jogos ao vivo agora") + "  ·  " + holder[0].matches.size() + " jogos hoje")
                    : (holder[0].matches.size() + " jogos hoje  ·  " + holder[0].leagues.size() + " campeonatos"));
            renderFn[0].run();
            mainCol.animate().alpha(1f).setDuration(260).start();
            curtain.animate().alpha(0f).setDuration(280).withEndAction(() -> curtain.setVisibility(View.GONE)).start();
        };

        h.postDelayed(() -> { minTimeDone[0] = true; tryReveal.run(); }, 2100L);
        h.postDelayed(() -> { apiDone[0] = true; minTimeDone[0] = true; tryReveal.run(); }, 3400L);

        SportsGuideHelper.fetchFullGuideAsync(data -> {
            if (data != null) holder[0] = data;
            apiDone[0] = true;
            tryReveal.run();
        });
    }

    private static LinearLayout makeRichMatchCard(Activity act, float d, SportsGuideHelper.Match m, boolean showDate, Runnable onWatch) {
        boolean isLive = "live".equals(m.status);
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(d, 14), dp(d, 13), dp(d, 14), dp(d, 13));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(isLive ? "#0E1E19" : "#0D1321"));
        bg.setCornerRadius(dp(d, 16));
        bg.setStroke(dp(d, 1), Color.parseColor(isLive ? "#6634D399" : "#22FFFFFF"));
        card.setBackground(bg);

        // Top: Liga + Badge Status/Data
        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvLg = new TextView(act);
        tvLg.setText(m.league);
        tvLg.setTextColor(Color.parseColor("#9BA5B8"));
        tvLg.setTextSize(11f);
        tvLg.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(tvLg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvBadge = new TextView(act);
        String stLabel = isLive
                ? ("AO VIVO · " + m.clock)
                : (showDate && !m.dateBrt.isEmpty() ? (m.dateBrt + " às " + m.timeBrt) : ("Hoje · " + m.clock));
        tvBadge.setText(stLabel);
        tvBadge.setTextColor(Color.parseColor(isLive ? "#34D399" : "#E8BE68"));
        tvBadge.setTextSize(11f);
        tvBadge.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(tvBadge);
        card.addView(top);

        // Middle: Home Logo + Name | Score/vs | Name + Away Logo
        LinearLayout mid = new LinearLayout(act);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setPadding(0, dp(d, 12), 0, dp(d, 10));

        LinearLayout homeCol = new LinearLayout(act);
        homeCol.setOrientation(LinearLayout.VERTICAL);
        homeCol.setGravity(Gravity.CENTER_HORIZONTAL);
        homeCol.addView(makeLogoCircle(act, d, m.homeLogo, m.home, 38), new LinearLayout.LayoutParams(dp(d, 38), dp(d, 38)));
        TextView tvHome = new TextView(act);
        tvHome.setText(m.home);
        tvHome.setTextColor(Color.WHITE);
        tvHome.setTextSize(12.5f);
        tvHome.setGravity(Gravity.CENTER);
        tvHome.setMaxLines(1);
        tvHome.setEllipsize(TextUtils.TruncateAt.END);
        tvHome.setPadding(0, dp(d, 5), 0, 0);
        homeCol.addView(tvHome);
        mid.addView(homeCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvScore = new TextView(act);
        tvScore.setText("pre".equals(m.status) ? "×" : (m.homeScore + "  –  " + m.awayScore));
        tvScore.setTextColor(Color.parseColor(isLive ? "#34D399" : "#F8FAFC"));
        tvScore.setTextSize("pre".equals(m.status) ? 20f : 22f);
        tvScore.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvScore.setGravity(Gravity.CENTER);
        tvScore.setPadding(dp(d, 10), 0, dp(d, 10), 0);
        mid.addView(tvScore);

        LinearLayout awayCol = new LinearLayout(act);
        awayCol.setOrientation(LinearLayout.VERTICAL);
        awayCol.setGravity(Gravity.CENTER_HORIZONTAL);
        awayCol.addView(makeLogoCircle(act, d, m.awayLogo, m.away, 38), new LinearLayout.LayoutParams(dp(d, 38), dp(d, 38)));
        TextView tvAway = new TextView(act);
        tvAway.setText(m.away);
        tvAway.setTextColor(Color.WHITE);
        tvAway.setTextSize(12.5f);
        tvAway.setGravity(Gravity.CENTER);
        tvAway.setMaxLines(1);
        tvAway.setEllipsize(TextUtils.TruncateAt.END);
        tvAway.setPadding(0, dp(d, 5), 0, 0);
        awayCol.addView(tvAway);
        mid.addView(awayCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(mid);

        // Venue (onde) + Canais
        if (m.venue != null && !m.venue.isEmpty()) {
            TextView tvVen = new TextView(act);
            tvVen.setText("Local: " + m.venue);
            tvVen.setTextColor(Color.parseColor("#8A94A8"));
            tvVen.setTextSize(11.5f);
            tvVen.setMaxLines(1);
            tvVen.setEllipsize(TextUtils.TruncateAt.END);
            tvVen.setGravity(Gravity.CENTER_HORIZONTAL);
            tvVen.setPadding(0, 0, 0, dp(d, 6));
            card.addView(tvVen);
        }

        // Bottom: canais + botão assistir
        LinearLayout bot = new LinearLayout(act);
        bot.setOrientation(LinearLayout.HORIZONTAL);
        bot.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvCh = new TextView(act);
        tvCh.setText(m.channelsText());
        tvCh.setTextColor(Color.parseColor("#D9A441"));
        tvCh.setTextSize(11.5f);
        tvCh.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        bot.addView(tvCh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnGo = makeActionPill(act, d, "Ver canais ›", isLive);
        btnGo.setPadding(dp(d, 14), 0, dp(d, 14), 0);
        btnGo.setOnClickListener(v -> { if (onWatch != null) onWatch.run(); });
        bot.addView(btnGo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 32)));
        card.addView(bot);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(d, 12);
        card.setLayoutParams(clp);
        return card;
    }

    private static FrameLayout makeLogoCircle(Activity act, float d, String url, String fallbackName, int sizeDp) {
        FrameLayout wrap = new FrameLayout(act);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#141C2E"));
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(dp(d, 1), Color.parseColor("#24FFFFFF"));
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
        int pad = dp(d, 6);
        iv.setPadding(pad, pad, pad, pad);
        wrap.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (url != null && url.startsWith("http")) {
            ImageLoader.get(act).load(url, iv);
            mono.setVisibility(View.INVISIBLE);
        }
        return wrap;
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

    private static TextView makeTabPill(Activity act, float d, String txt, boolean active) {
        TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        styleTabPill(tv, d, active);
        return tv;
    }

    private static void styleTabPill(TextView tv, float d, boolean active) {
        tv.setTextColor(active ? Color.parseColor("#120E08") : Color.parseColor("#C7D0E0"));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(d, 19));
        g.setColor(active ? Color.parseColor("#D9A441") : Color.parseColor("#111829"));
        if (!active) g.setStroke(dp(d, 1), Color.parseColor("#22FFFFFF"));
        tv.setBackground(g);
    }

    private static TextView makeActionPill(Activity act, float d, String txt, boolean gold) {
        TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(12f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(gold ? Color.parseColor("#120E08") : Color.parseColor("#E6ECF6"));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(d, 16));
        g.setColor(gold ? Color.parseColor("#D9A441") : Color.parseColor("#162035"));
        if (!gold) g.setStroke(dp(d, 1), Color.parseColor("#2AFFFFFF"));
        tv.setBackground(g);
        return tv;
    }

    private static int dp(float d, int v) { return Math.round(v * d); }
}
