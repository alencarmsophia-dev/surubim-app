package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Modal moderno e resumido de "Novidades da atualização" (exibido 1x por versão ou sob demanda).
 */
public class WhatsNewHelper {

    private static final String PREF_SEEN_VER = "app_seen_whats_new_ver";

    private static final String[][] CURRENT_ITEMS = new String[][]{
            {"Perfil Kids Blindado", "Interface azul exclusiva com catálogo infantil seguro e sem TV Ao Vivo."},
            {"Central de Esportes aprimorada", "Agenda de 7 dias, UFC/MMA, NBA e ordem fixa de campeonatos."},
            {"Resumo de novidades", "A cada atualização você vê de forma rápida o que mudou no aplicativo."}
    };

    public static boolean maybeShow(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return false;
        String curVer = installedVersion(act);
        if (curVer.isEmpty()) return false;
        SharedPreferences sp = ApiClient.prefs(act);
        if (curVer.equals(sp.getString(PREF_SEEN_VER, ""))) return false;
        sp.edit().putString(PREF_SEEN_VER, curVer).apply();
        showNow(act);
        return true;
    }

    public static void showNow(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        String curVer = installedVersion(act);
        String badgeTxt = "NOVIDADES · v" + (curVer.isEmpty() ? "2.85" : curVer);

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.parseColor("#CC05070C")));
        }

        FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#CC05070C"));
        root.setPadding(dp(act, 20), dp(act, 24), dp(act, 20), dp(act, 24));

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(act, 22), dp(act, 22), dp(act, 22), dp(act, 18));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#F50B101C"));
        cardBg.setCornerRadius(dp(act, 20));
        cardBg.setStroke(dp(act, 1), Color.parseColor("#36E8BC66"));
        card.setBackground(cardBg);

        TextView badge = new TextView(act);
        badge.setText(badgeTxt);
        badge.setTextColor(Color.parseColor("#E8BC66"));
        badge.setTextSize(10.5f);
        badge.setLetterSpacing(0.16f);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        badge.setPadding(dp(act, 11), dp(act, 4), dp(act, 11), dp(act, 4));
        GradientDrawable bBg = new GradientDrawable();
        bBg.setColor(Color.parseColor("#1CE8BC66"));
        bBg.setCornerRadius(dp(act, 999));
        bBg.setStroke(dp(act, 1), Color.parseColor("#44E8BC66"));
        badge.setBackground(bBg);
        card.addView(badge, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvTitle = new TextView(act);
        tvTitle.setText("O que há de novo no Surubim");
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setPadding(0, dp(act, 10), 0, dp(act, 14));
        card.addView(tvTitle);

        ScrollView sv = new ScrollView(act);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);

        for (int i = 0; i < CURRENT_ITEMS.length; i++) {
            String[] entry = CURRENT_ITEMS[i];
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);
            row.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
            GradientDrawable rBg = new GradientDrawable();
            rBg.setColor(Color.parseColor("#11192A"));
            rBg.setCornerRadius(dp(act, 12));
            rBg.setStroke(dp(act, 1), Color.parseColor("#1CFFFFFF"));
            row.setBackground(rBg);

            View dot = new View(act);
            GradientDrawable dBg = new GradientDrawable();
            dBg.setShape(GradientDrawable.OVAL);
            dBg.setColor(Color.parseColor(i == 0 ? "#38BDF8" : "#E8BC66"));
            dot.setBackground(dBg);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(act, 8), dp(act, 8));
            dotLp.topMargin = dp(act, 6);
            dotLp.rightMargin = dp(act, 10);
            row.addView(dot, dotLp);

            LinearLayout col = new LinearLayout(act);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView tvH = new TextView(act);
            tvH.setText(entry[0]);
            tvH.setTextColor(Color.parseColor("#F8FAFC"));
            tvH.setTextSize(13.5f);
            tvH.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            col.addView(tvH);

            TextView tvD = new TextView(act);
            tvD.setText(entry[1]);
            tvD.setTextColor(Color.parseColor("#94A3B8"));
            tvD.setTextSize(12f);
            tvD.setPadding(0, dp(act, 2), 0, 0);
            col.addView(tvD);

            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < CURRENT_ITEMS.length - 1) rlp.bottomMargin = dp(act, 8);
            list.addView(row, rlp);
        }
        sv.addView(list);
        int maxH = Math.min(dp(act, 300), Math.round(act.getResources().getDisplayMetrics().heightPixels * 0.48f));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH);
        svLp.bottomMargin = dp(act, 16);
        card.addView(sv, svLp);

        TextView btnOk = new TextView(act);
        btnOk.setText("Entendi");
        btnOk.setGravity(Gravity.CENTER);
        btnOk.setTextColor(Color.parseColor("#05070C"));
        btnOk.setTextSize(14f);
        btnOk.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnOk.setPadding(dp(act, 24), dp(act, 11), dp(act, 24), dp(act, 11));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(Color.parseColor("#F8FAFC"));
        btnBg.setCornerRadius(dp(act, 10));
        btnOk.setBackground(btnBg);
        btnOk.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        card.addView(btnOk, blp);

        int maxW = Math.min(dp(act, 420), act.getResources().getDisplayMetrics().widthPixels - dp(act, 32));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.setOnClickListener(v -> dlg.dismiss());
        card.setOnClickListener(v -> {});
        dlg.setContentView(root);
        dlg.show();
    }

    private static String installedVersion(Activity act) {
        try {
            PackageInfo pi = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
