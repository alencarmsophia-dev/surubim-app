package app.surubim.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Menu flutuante Cinema Edition do Perfil:
 * - Cartão de membro Black & Gold com selo ATIVO e barra de validade
 * - 2 atalhos de TV em destaque lado a lado (Ativar minha TV e Conectar TV Wi-Fi)
 * - Lista agrupada com ícones distintos (Minha Conta, Configurações, Sobre nós)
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
        String rawExp = sp.getString("expires_at", "");
        String expLabel = SettingsActivity.formatExpiry(rawExp);
        boolean kidsMode = ProfileManager.isKidsMode(act);
        int accentColor = Color.parseColor(kidsMode ? "#38BDF8" : "#E8BC66");

        LinearLayout sheet = new LinearLayout(act);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(Color.parseColor("#0B0F1A"));
        float r = dp(act, 24);
        sbg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sbg.setStroke(dp(act, 1), Color.parseColor("#2AFFFFFF"));
        sheet.setBackground(sbg);
        sheet.setPadding(dp(act, 18), dp(act, 12), dp(act, 18), dp(act, 22));

        // Alça superior minimalista
        View handle = new View(act);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(Color.parseColor("#38FFFFFF"));
        hbg.setCornerRadius(dp(act, 3));
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(act, 42), dp(act, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(act, 16);
        sheet.addView(handle, hlp);

        // 1. Cartão de Membro Black & Gold
        LinearLayout memberCard = new LinearLayout(act);
        memberCard.setOrientation(LinearLayout.VERTICAL);
        memberCard.setBackgroundResource(R.drawable.bg_member_card);
        memberCard.setPadding(dp(act, 16), dp(act, 15), dp(act, 16), dp(act, 14));

        LinearLayout header = new LinearLayout(act);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout avatar = new FrameLayout(act);
        avatar.setBackgroundResource(R.drawable.bg_emblem_ring);
        TextView tvInit = new TextView(act);
        tvInit.setText(initial);
        tvInit.setTextColor(accentColor);
        tvInit.setTextSize(20);
        tvInit.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvInit.setGravity(Gravity.CENTER);
        avatar.addView(tvInit, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(act, 48), dp(act, 48));
        alp.rightMargin = dp(act, 13);
        header.addView(avatar, alp);

        LinearLayout info = new LinearLayout(act);
        info.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nameRow = new LinearLayout(act);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvName = new TextView(act);
        tvName.setText(display);
        tvName.setTextColor(Color.WHITE);
        tvName.setTextSize(16.5f);
        tvName.setMaxLines(1);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nameRow.addView(tvName);

        TextView badge = new TextView(act);
        badge.setText(kidsMode ? "KIDS" : "ATIVO");
        badge.setTextColor(kidsMode ? Color.parseColor("#38BDF8") : Color.parseColor("#4ADE80"));
        badge.setTextSize(9.5f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setLetterSpacing(0.08f);
        badge.setPadding(dp(act, 8), dp(act, 2), dp(act, 8), dp(act, 2));
        GradientDrawable bbg = new GradientDrawable();
        bbg.setColor(kidsMode ? Color.parseColor("#2438BDF8") : Color.parseColor("#224ADE80"));
        bbg.setStroke(dp(act, 1), kidsMode ? Color.parseColor("#5538BDF8") : Color.parseColor("#554ADE80"));
        bbg.setCornerRadius(dp(act, 99));
        badge.setBackground(bbg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = dp(act, 9);
        nameRow.addView(badge, blp);
        info.addView(nameRow);

        TextView tvSub = new TextView(act);
        tvSub.setText("@" + username + "  ·  " + ("Sem vencimento".equals(expLabel) ? "Acesso ativo" : ("Até " + expLabel)));
        tvSub.setTextColor(Color.parseColor("#9AA4B8"));
        tvSub.setTextSize(12);
        tvSub.setPadding(0, dp(act, 3), 0, 0);
        info.addView(tvSub);

        header.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        memberCard.addView(header);

        // Barra fina dourada de validade
        float progress = computeExpiryProgress(rawExp);
        LinearLayout barTrack = new LinearLayout(act);
        barTrack.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setColor(Color.parseColor("#22FFFFFF"));
        tbg.setCornerRadius(dp(act, 4));
        barTrack.setBackground(tbg);
        View barFill = new View(act);
        GradientDrawable fbg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                kidsMode
                        ? new int[]{Color.parseColor("#38BDF8"), Color.parseColor("#2DD4BF")}
                        : new int[]{Color.parseColor("#C89230"), Color.parseColor("#F6D98E")});
        fbg.setCornerRadius(dp(act, 4));
        barFill.setBackground(fbg);
        barTrack.addView(barFill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, progress));
        if (progress < 0.999f) {
            View barRest = new View(act);
            barTrack.addView(barRest, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - progress));
        }
        LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 4));
        btlp.topMargin = dp(act, 13);
        memberCard.addView(barTrack, btlp);

        LinearLayout.LayoutParams mclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mclp.bottomMargin = dp(act, 12);
        sheet.addView(memberCard, mclp);

        // 2. Dois cards rápidos de TV em destaque lado a lado
        LinearLayout tvRow = new LinearLayout(act);
        tvRow.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout cardActTv = makeQuickTvCard(act, R.drawable.ic_live, "Ativar minha TV", "Código de 6 dígitos", accentColor, v -> {
            dlg.dismiss();
            SettingsActivity.openActivateTvDialog(act);
        });
        LinearLayout.LayoutParams c1lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        c1lp.rightMargin = dp(act, 6);
        tvRow.addView(cardActTv, c1lp);

        boolean localTvOn = LocalTvClient.isConfigured(act);
        String connSub = localTvOn
                ? ("Conectada · " + LocalTvClient.getSavedName(act))
                : "Transmitir na rede local";
        LinearLayout cardConnTv = makeQuickTvCard(act, R.drawable.ic_cast, "Conectar TV (Wi-Fi)", connSub,
                localTvOn ? Color.parseColor("#4ADE80") : accentColor, v -> {
                    dlg.dismiss();
                    TvRemoteSheetHelper.showHub(act);
                });
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        c2lp.leftMargin = dp(act, 6);
        tvRow.addView(cardConnTv, c2lp);

        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.bottomMargin = dp(act, 12);
        sheet.addView(tvRow, trlp);

        // 3. Card agrupado com ações de conta e configurações (ícones distintos!)
        LinearLayout group = new LinearLayout(act);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackgroundResource(R.drawable.bg_card);
        group.setPadding(dp(act, 14), dp(act, 4), dp(act, 14), dp(act, 4));

        if (ProfileManager.hasDualProfiles(act)) {
            ProfileManager.Profile ap = ProfileManager.getActiveProfile(act);
            String curNm = ap != null ? ap.name : "Perfil 1";
            addRow(act, group, R.drawable.ic_profile, "Trocar Perfil (" + curNm + ")", "Alternar entre perfis ou editar nome e cor", accentColor, v -> {
                dlg.dismiss();
                ProfilePickerHelper.showPickerDialog(act, () -> {
                    if (act instanceof MainActivity) ((MainActivity) act).refreshTopProfileAvatars();
                    if (act instanceof MainActivity) act.recreate();
                });
            });
            addDivider(act, group);
        }

        addRow(act, group, R.drawable.ic_profile, "Minha Conta", "Dados do acesso, validade e atualizações", accentColor, v -> {
            dlg.dismiss();
            Intent i = new Intent(act, SettingsActivity.class);
            i.putExtra("mode", "account");
            act.startActivity(i);
        });
        addDivider(act, group);

        addRow(act, group, R.drawable.ic_settings, "Configurações", "Reprodutor, controle parental e armazenamento", accentColor, v -> {
            dlg.dismiss();
            Intent i = new Intent(act, SettingsActivity.class);
            i.putExtra("mode", "settings");
            act.startActivity(i);
        });
        addDivider(act, group);

        addRow(act, group, R.drawable.ic_info, "Sobre nós", "Conheça a história, novidades e canais oficiais", accentColor, v -> {
            dlg.dismiss();
            confirmOpenAbout(act);
        });

        sheet.addView(group, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4. Botão discreto de Desconectar
        LinearLayout btnOut = new LinearLayout(act);
        btnOut.setOrientation(LinearLayout.HORIZONTAL);
        btnOut.setGravity(Gravity.CENTER);
        GradientDrawable obg = new GradientDrawable();
        obg.setColor(Color.parseColor("#1BE05A5A"));
        obg.setStroke(dp(act, 1), Color.parseColor("#3BE05A5A"));
        obg.setCornerRadius(dp(act, 13));
        btnOut.setBackground(obg);
        btnOut.setPadding(dp(act, 16), dp(act, 12), dp(act, 16), dp(act, 12));
        btnOut.setOnClickListener(v -> {
            dlg.dismiss();
            confirmLogout(act);
        });
        ImageView icOut = new ImageView(act);
        icOut.setImageResource(R.drawable.ic_close);
        icOut.setColorFilter(Color.parseColor("#F08A8A"), PorterDuff.Mode.SRC_IN);
        btnOut.addView(icOut, new LinearLayout.LayoutParams(dp(act, 15), dp(act, 15)));
        TextView tvOut = new TextView(act);
        tvOut.setText("Desconectar da conta");
        tvOut.setTextColor(Color.parseColor("#F08A8A"));
        tvOut.setTextSize(13.5f);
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

    private static LinearLayout makeQuickTvCard(Activity act, int iconRes, String title, String sub, int tint, View.OnClickListener click) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackgroundResource(R.drawable.bg_quick_tv_card);
        card.setPadding(dp(act, 12), dp(act, 14), dp(act, 12), dp(act, 13));
        card.setOnClickListener(click);

        ImageView iv = new ImageView(act);
        iv.setImageResource(iconRes);
        iv.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(act, 22), dp(act, 22));
        ilp.bottomMargin = dp(act, 8);
        card.addView(iv, ilp);

        TextView t1 = new TextView(act);
        t1.setText(title);
        t1.setTextColor(Color.WHITE);
        t1.setTextSize(13);
        t1.setGravity(Gravity.CENTER);
        t1.setMaxLines(1);
        t1.setEllipsize(TextUtils.TruncateAt.END);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        card.addView(t1);

        TextView t2 = new TextView(act);
        t2.setText(sub);
        t2.setTextColor(Color.parseColor("#8A94A8"));
        t2.setTextSize(10.5f);
        t2.setGravity(Gravity.CENTER);
        t2.setMaxLines(1);
        t2.setEllipsize(TextUtils.TruncateAt.END);
        t2.setPadding(0, dp(act, 3), 0, 0);
        card.addView(t2);

        return card;
    }

    private static float computeExpiryProgress(String iso) {
        if (iso == null || iso.trim().isEmpty() || "null".equalsIgnoreCase(iso.trim())) return 1f;
        try {
            if (iso.length() >= 10) {
                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
                Date d = sdf.parse(iso.substring(0, 10));
                if (d != null) {
                    long days = (d.getTime() - System.currentTimeMillis()) / 86400000L;
                    if (days <= 0) return 0.08f;
                    float ratio = days / 365f;
                    if (ratio < 0.12f) return 0.12f;
                    if (ratio > 1f) return 1f;
                    return ratio;
                }
            }
        } catch (Exception ignored) {}
        return 0.85f;
    }

    private static void addRow(Activity act, LinearLayout parent, int iconRes, String title, String sub, int iconColor, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(act, 2), dp(act, 12), dp(act, 2), dp(act, 12));
        row.setOnClickListener(click);

        ImageView iv = new ImageView(act);
        iv.setImageResource(iconRes);
        iv.setColorFilter(iconColor, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(act, 20), dp(act, 20));
        ilp.rightMargin = dp(act, 13);
        row.addView(iv, ilp);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(act);
        t1.setText(title);
        t1.setTextColor(Color.WHITE);
        t1.setTextSize(14f);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(t1);
        TextView t2 = new TextView(act);
        t2.setText(sub);
        t2.setTextColor(Color.parseColor("#7D879C"));
        t2.setTextSize(11.2f);
        t2.setPadding(0, dp(act, 2), 0, 0);
        col.addView(t2);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chev = new ImageView(act);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(Color.parseColor("#545F75"), PorterDuff.Mode.SRC_IN);
        row.addView(chev, new LinearLayout.LayoutParams(dp(act, 17), dp(act, 17)));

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
