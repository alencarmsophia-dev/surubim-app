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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Mini-Sheet compacto OLED de novidades da atualização (exibido 1x por versão ou sob demanda).
 */
public class WhatsNewHelper {

    private static final String PREF_SEEN_VER = "app_seen_whats_new_ver";

    private static final String[] CURRENT_ITEMS = new String[]{
            "Downloads em fila (1 por vez com progresso ao vivo)",
            "Central de Esportes com escudos no tema escuro",
            "Perfil Kids Blindado com catálogo seguro"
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
        String titleTxt = "Atualizado para v" + (curVer.isEmpty() ? "2.9.0" : curVer);

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Translucent_NoTitleBar);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        // Scrim leve para manter a Home visível na parte superior (~65%)
        FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#88000000"));

        // Mini-Sheet compacto ancorado no rodapé (#0C0C0E OLED)
        final LinearLayout sheet = new LinearLayout(act);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(act, 22), dp(act, 10), dp(act, 22), dp(act, 26));

        float rTop = dp(act, 22);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(Color.parseColor("#F70C0C0E"));
        sheetBg.setCornerRadii(new float[]{rTop, rTop, rTop, rTop, 0f, 0f, 0f, 0f});
        sheetBg.setStroke(dp(act, 1), Color.parseColor("#22FFFFFF"));
        sheet.setBackground(sheetBg);

        // Tracinho discreto de arrastar (handle)
        View handle = new View(act);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(Color.parseColor("#3D4049"));
        hBg.setCornerRadius(dp(act, 999));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(act, 38), dp(act, 4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(act, 16);
        sheet.addView(handle, hLp);

        // Título enxuto em uma linha
        TextView tvTitle = new TextView(act);
        tvTitle.setText(titleTxt);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(act, 14);
        sheet.addView(tvTitle, tLp);

        // Lista minimalista com travessão dourado discreto (sem caixas)
        for (int i = 0; i < CURRENT_ITEMS.length; i++) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);

            TextView dash = new TextView(act);
            dash.setText("—");
            dash.setTextColor(Color.parseColor("#E2BA5B"));
            dash.setTextSize(13.5f);
            dash.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dLp.rightMargin = dp(act, 10);
            row.addView(dash, dLp);

            TextView tvItem = new TextView(act);
            tvItem.setText(CURRENT_ITEMS[i]);
            tvItem.setTextColor(Color.parseColor("#D4D8E0"));
            tvItem.setTextSize(13.5f);
            tvItem.setLineSpacing(dp(act, 2), 1f);
            row.addView(tvItem, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < CURRENT_ITEMS.length - 1) rLp.bottomMargin = dp(act, 10);
            sheet.addView(row, rLp);
        }

        // Botão compacto dourado champanhe alinhado à direita (padrão "Editar perfil")
        LinearLayout footer = new LinearLayout(act);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(act, 20);

        TextView btnOk = new TextView(act);
        btnOk.setText("Ok, entendi");
        btnOk.setGravity(Gravity.CENTER);
        btnOk.setTextColor(Color.parseColor("#110D06"));
        btnOk.setTextSize(13.5f);
        btnOk.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnOk.setPadding(dp(act, 22), dp(act, 10), dp(act, 22), dp(act, 10));
        GradientDrawable btnBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#F0CE76"), Color.parseColor("#D4A13E")}
        );
        btnBg.setCornerRadius(dp(act, 999));
        btnOk.setBackground(btnBg);
        btnOk.setOnClickListener(v -> dismissSmooth(dlg, sheet, act));
        footer.addView(btnOk, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(footer, fLp);

        // Arrastar para baixo para fechar suavemente
        final float[] downY = new float[]{0f};
        sheet.setOnTouchListener((v, ev) -> {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downY[0] = ev.getRawY();
                return true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                float dy = ev.getRawY() - downY[0];
                if (dy > 0) sheet.setTranslationY(dy);
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                float dy = ev.getRawY() - downY[0];
                if (dy > dp(act, 64)) {
                    dismissSmooth(dlg, sheet, act);
                } else {
                    sheet.animate().translationY(0f).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
                }
                return true;
            }
            return false;
        });

        FrameLayout.LayoutParams sLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(sheet, sLp);
        root.setOnClickListener(v -> dismissSmooth(dlg, sheet, act));

        dlg.setContentView(root);
        dlg.show();

        // Animação suave de entrada subindo do rodapé
        sheet.setTranslationY(dp(act, 180));
        sheet.animate()
                .translationY(0f)
                .setDuration(240)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private static void dismissSmooth(final Dialog dlg, final View sheet, final Activity act) {
        if (dlg == null || !dlg.isShowing()) return;
        sheet.animate()
                .translationY(dp(act, 220))
                .setDuration(170)
                .withEndAction(() -> {
                    try { if (dlg.isShowing()) dlg.dismiss(); } catch (Exception ignored) {}
                })
                .start();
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
