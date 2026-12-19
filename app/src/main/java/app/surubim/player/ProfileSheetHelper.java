package app.surubim.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Menu flutuante elegante do Perfil (v2.13):
 * - Cabeçalho com avatar monograma, nome e status da conta
 * - 4 ações claras: Minha Conta, Ativar minha TV, Configurações e Desconectar
 */
public class ProfileSheetHelper {

    public static void show(final Activity act) {
        if (act == null || act.isFinishing()) return;
        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dlg.getWindow().setGravity(Gravity.BOTTOM);
        }

        SharedPreferences sp = ApiClient.prefs(act);
        String username = sp.getString("username", "Usuário");
        String note = sp.getString("user_note", "").trim();
        String display = note.isEmpty() ? username : note;
        String initial = display.isEmpty() ? "S" : display.substring(0, 1).toUpperCase(Locale.ROOT);
        String expLabel = SettingsActivity.formatExpiry(sp.getString("expires_at", ""));

        LinearLayout sheet = new LinearLayout(act);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(Color.parseColor("#0C101B"));
        float r = dp(act, 24);
        sbg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sbg.setStroke(dp(act, 1), Color.parseColor("#22FFFFFF"));
        sheet.setBackground(sbg);
        sheet.setPadding(dp(act, 20), dp(act, 12), dp(act, 20), dp(act, 24));

        // Alça superior minimalista
        View handle = new View(act);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(Color.parseColor("#33FFFFFF"));
        hbg.setCornerRadius(dp(act, 3));
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(act, 40), dp(act, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(act, 18);
        sheet.addView(handle, hlp);

        // Cabeçalho do perfil
        LinearLayout header = new LinearLayout(act);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(act, 2), 0, dp(act, 2), dp(act, 18));

        FrameLayout avatar = new FrameLayout(act);
        avatar.setBackgroundResource(R.drawable.bg_emblem_ring);
        TextView tvInit = new TextView(act);
        tvInit.setText(initial);
        tvInit.setTextColor(Color.parseColor("#D9A441"));
        tvInit.setTextSize(20);
        tvInit.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvInit.setGravity(Gravity.CENTER);
        avatar.addView(tvInit, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(act, 52), dp(act, 52));
        alp.rightMargin = dp(act, 14);
        header.addView(avatar, alp);

        LinearLayout info = new LinearLayout(act);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView tvName = new TextView(act);
        tvName.setText(display);
        tvName.setTextColor(Color.WHITE);
        tvName.setTextSize(17);
        tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        info.addView(tvName);

        TextView tvSub = new TextView(act);
        tvSub.setText("@" + username + "  ·  " + ("Sem vencimento".equals(expLabel) ? "Acesso ativo" : ("Até " + expLabel)));
        tvSub.setTextColor(Color.parseColor("#8A94A8"));
        tvSub.setTextSize(12);
        tvSub.setPadding(0, dp(act, 3), 0, 0);
        info.addView(tvSub);

        header.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sheet.addView(header);

        // Card agrupado com as 3 opções principais
        LinearLayout group = new LinearLayout(act);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackgroundResource(R.drawable.bg_card);
        group.setPadding(dp(act, 14), dp(act, 4), dp(act, 14), dp(act, 4));

        if (ProfileManager.hasDualProfiles(act)) {
            ProfileManager.Profile ap = ProfileManager.getActiveProfile(act);
            String curNm = ap != null ? ap.name : "Perfil 1";
            addRow(act, group, R.drawable.ic_profile, "Trocar Perfil (" + curNm + ")", "Alternar entre perfis ou editar nome e cor", true, v -> {
                dlg.dismiss();
                ProfilePickerHelper.showPickerDialog(act, () -> {
                    if (act instanceof MainActivity) ((MainActivity) act).refreshTopProfileAvatars();
                    if (act instanceof MainActivity) act.recreate();
                });
            });
            addDivider(act, group);
        }

                addRow(act, group, R.drawable.ic_profile, "Minha Conta", "Dados do acesso, validade e atualizações", false, v -> {
            dlg.dismiss();
            Intent i = new Intent(act, SettingsActivity.class);
            i.putExtra("mode", "account");
            act.startActivity(i);
        });
        addDivider(act, group);

        addRow(act, group, R.drawable.ic_live, "Ativar minha TV", "Conectar Fire TV ou TV LG com código de 6 dígitos", true, v -> {
            dlg.dismiss();
            SettingsActivity.openActivateTvDialog(act);
        });
        addDivider(act, group);

        boolean localTvOn = LocalTvClient.isConfigured(act);
        String connSub = localTvOn
                ? ("Conectada  ·  " + LocalTvClient.getSavedName(act) + "  ·  Abrir controle")
                : "Envie filmes, séries e canais para a Fire TV pelo Wi-Fi";
        addRow(act, group, R.drawable.ic_cast, "Conectar TV (Wi-Fi Local)", connSub, localTvOn, v -> {
            dlg.dismiss();
            TvRemoteSheetHelper.showHub(act);
        });
        addDivider(act, group);
        addRow(act, group, R.drawable.ic_settings, "Configurações", "Reprodutor, controle parental e armazenamento", false, v -> {
            dlg.dismiss();
            Intent i = new Intent(act, SettingsActivity.class);
            i.putExtra("mode", "settings");
            act.startActivity(i);
        });

        addDivider(act, group);
        addRow(act, group, R.drawable.ic_settings, "Sobre nós",
                "Conheça a história, novidades e canais oficiais", true, v -> {
                    dlg.dismiss();
                    confirmOpenAbout(act);
                });

        sheet.addView(group, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Botão discreto e claro de Desconectar
        LinearLayout btnOut = new LinearLayout(act);
        btnOut.setOrientation(LinearLayout.HORIZONTAL);
        btnOut.setGravity(Gravity.CENTER);
        btnOut.setBackgroundResource(R.drawable.bg_card);
        btnOut.setPadding(dp(act, 16), dp(act, 13), dp(act, 16), dp(act, 13));
        btnOut.setOnClickListener(v -> {
            dlg.dismiss();
            confirmLogout(act);
        });
        ImageView icOut = new ImageView(act);
        icOut.setImageResource(R.drawable.ic_close);
        icOut.setColorFilter(Color.parseColor("#E07A7A"), PorterDuff.Mode.SRC_IN);
        btnOut.addView(icOut, new LinearLayout.LayoutParams(dp(act, 16), dp(act, 16)));
        TextView tvOut = new TextView(act);
        tvOut.setText("Desconectar da conta");
        tvOut.setTextColor(Color.parseColor("#E07A7A"));
        tvOut.setTextSize(14);
        tvOut.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvOut.setPadding(dp(act, 8), 0, 0, 0);
        btnOut.addView(tvOut);

        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(act, 12);
        sheet.addView(btnOut, olp);

        dlg.setContentView(sheet);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
    }

    private static void addRow(Activity act, LinearLayout parent, int iconRes, String title, String sub, boolean gold, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(act, 2), dp(act, 13), dp(act, 2), dp(act, 13));
        row.setOnClickListener(click);

        ImageView iv = new ImageView(act);
        iv.setImageResource(iconRes);
        iv.setColorFilter(gold ? Color.parseColor("#D9A441") : Color.parseColor("#C7D0E0"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(act, 21), dp(act, 21));
        ilp.rightMargin = dp(act, 14);
        row.addView(iv, ilp);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(act);
        t1.setText(title);
        t1.setTextColor(Color.WHITE);
        t1.setTextSize(14.5f);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(t1);
        TextView t2 = new TextView(act);
        t2.setText(sub);
        t2.setTextColor(Color.parseColor("#7D879C"));
        t2.setTextSize(11.5f);
        t2.setPadding(0, dp(act, 2), 0, 0);
        col.addView(t2);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chev = new ImageView(act);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(Color.parseColor("#545F75"), PorterDuff.Mode.SRC_IN);
        row.addView(chev, new LinearLayout.LayoutParams(dp(act, 18), dp(act, 18)));

        parent.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addDivider(Context ctx, LinearLayout parent) {
        View d = new View(ctx);
        d.setBackgroundColor(Color.parseColor("#182032"));
        parent.addView(d, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1)));
    }

    public static void confirmLogout(final Activity act) {
        new AlertDialog.Builder(act)
                .setTitle("Desconectar da conta?")
                .setMessage("Você precisará informar usuário e senha para entrar novamente.")
                .setPositiveButton("Desconectar", (d, w) -> {
                    final android.content.Context appCtx = act.getApplicationContext();
                    ApiClient.prefs(appCtx).edit()
                            .remove("token")
                            .putBoolean("catalog_ready", false)
                            .apply();
                    ProfileManager.clear(appCtx);
                    AppExecutors.io(() -> {
                        try { CatalogDb.get(appCtx).clearAll(); } catch (Exception e) {
                            android.util.Log.w("SurubimApp", "logout clearAll err: " + e.getMessage());
                        }
                    });
                    Intent i = new Intent(act, LoginActivity.class);
                    i.putExtra("force_login", true);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    act.startActivity(i);
                    act.finish();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    public static void confirmOpenAbout(final Activity act) {
        new AlertDialog.Builder(act)
                .setTitle("Abrir no navegador?")
                .setMessage("Você será redirecionado para a página oficial Sobre Nós do Sistema SURUBIM no navegador do seu celular.")
                .setPositiveButton("Abrir site", (d, w) -> {
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://surubim-online.vercel.app/quem-somos"));
                        act.startActivity(i);
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("Agora não", null)
                .show();
    }

}
