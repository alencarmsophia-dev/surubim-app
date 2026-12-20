package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Roteador nativo da Central de Conta e Configurações:
 * Abre SettingsActivity como tela Android nativa Edge-to-Edge em preto OLED puro (#000000),
 * e oferece bottom sheets nativos escuros (zero AlertDialog cinza genérico).
 */
public class ProfileSheetHelper {

    public static void show(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        Intent i = new Intent(act, SettingsActivity.class);
        i.putExtra("mode", "hub");
        act.startActivity(i);
        act.overridePendingTransition(R.anim.surubim_slide_in_right, R.anim.surubim_slide_out_left);
    }

    public static void confirmLogout(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        showNativeActionSheet(
                act,
                "Sair da conta?",
                "Você precisará informar seu usuário e senha para entrar novamente.",
                "Sair da conta",
                true,
                () -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    final Context appCtx = act.getApplicationContext();
                    ApiClient.prefs(appCtx).edit()
                            .remove("token")
                            .putBoolean("catalog_ready", false)
                            .apply();
                    ProfileManager.clear(appCtx);
                    AppExecutors.io(() -> {
                        try {
                            CatalogDb.get(appCtx).clearAll();
                        } catch (Exception e) {
                            android.util.Log.w("SurubimApp", "logout clearAll err: " + e.getMessage());
                        }
                    });
                    Intent i = new Intent(act, LoginActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    act.startActivity(i);
                    act.finish();
                }
        );
    }

    public static void confirmOpenAbout(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        showNativeActionSheet(
                act,
                "Sobre o SURUBIM",
                "Abrir a página oficial do SURUBIM no navegador para conferir novidades e informações?",
                "Abrir página oficial",
                false,
                () -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    try {
                        act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ApiClient.SITE + "/sobre")));
                    } catch (Exception e) {
                        Toast.makeText(act, "Não foi possível abrir o navegador.", Toast.LENGTH_SHORT).show();
                    }
                }
        );
    }

    /** Bottom sheet nativo escuro (zero AlertDialog cinza do sistema). */
    public static void showNativeActionSheet(final Activity act, String title, String message,
                                             String primaryLabel, boolean danger, final Runnable onConfirm) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(true);

        float d = act.getResources().getDisplayMetrics().density;
        int dp20 = Math.round(20 * d);
        int dp16 = Math.round(16 * d);
        int dp12 = Math.round(12 * d);

        LinearLayout sheet = new LinearLayout(act);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp20, Math.round(12 * d), dp20, Math.round(28 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#111217"));
        bg.setCornerRadii(new float[]{24 * d, 24 * d, 24 * d, 24 * d, 0, 0, 0, 0});
        sheet.setBackground(bg);

        View handle = new View(act);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(Color.parseColor("#33FFFFFF"));
        hbg.setCornerRadius(99 * d);
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Math.round(38 * d), Math.round(4 * d));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp20;
        sheet.addView(handle, hlp);

        TextView tvTitle = new TextView(act);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        sheet.addView(tvTitle);

        TextView tvMsg = new TextView(act);
        tvMsg.setText(message);
        tvMsg.setTextColor(Color.parseColor("#9BA2B0"));
        tvMsg.setTextSize(14f);
        tvMsg.setLineSpacing(Math.round(3 * d), 1f);
        tvMsg.setPadding(0, Math.round(8 * d), 0, Math.round(22 * d));
        sheet.addView(tvMsg);

        TextView btnPrimary = new TextView(act);
        btnPrimary.setText(primaryLabel);
        btnPrimary.setTextColor(danger ? Color.WHITE : Color.parseColor("#0A0B0E"));
        btnPrimary.setTextSize(15f);
        btnPrimary.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnPrimary.setGravity(Gravity.CENTER);
        btnPrimary.setPadding(dp16, Math.round(14 * d), dp16, Math.round(14 * d));
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(Color.parseColor(danger ? "#DC2626" : "#FFFFFF"));
        pbg.setCornerRadius(12 * d);
        btnPrimary.setBackground(pbg);
        btnPrimary.setOnClickListener(v -> {
            dlg.dismiss();
            if (onConfirm != null) onConfirm.run();
        });
        sheet.addView(btnPrimary, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView btnCancel = new TextView(act);
        btnCancel.setText("Cancelar");
        btnCancel.setTextColor(Color.parseColor("#CBD5E1"));
        btnCancel.setTextSize(15f);
        btnCancel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btnCancel.setGravity(Gravity.CENTER);
        btnCancel.setPadding(dp16, Math.round(14 * d), dp16, Math.round(14 * d));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(Color.parseColor("#1B1D24"));
        cbg.setCornerRadius(12 * d);
        btnCancel.setBackground(cbg);
        btnCancel.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp12;
        sheet.addView(btnCancel, clp);

        dlg.setContentView(sheet);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setFormat(PixelFormat.RGBA_8888);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setDimAmount(0.65f);
        }
        try { dlg.show(); } catch (Exception ignored) {}
    }
}
