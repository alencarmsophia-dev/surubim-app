package app.surubim.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * Hub de Conta & Configurações SURUBIM (Fusão Ultra-Moderna Max + Globoplay):
 * - Tela cheia nativa Edge-to-Edge com carrossel horizontal de perfis e troca instantânea
 * - Botão central "Gerenciar perfis" + badge de status da assinatura
 * - Cartão agrupado moderno em vidro escuro com ícones limpos, subtítulos e chevrons
 */
public class ProfileSheetHelper {

    public static void show(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        configureEdgeToEdge(dlg);

        SharedPreferences sp = ApiClient.prefs(act);
        String username = sp.getString("username", "Usuário");
        String note = sp.getString("user_note", "").trim();
        String display = note.isEmpty() ? username : note;
        String expLabel = SettingsActivity.formatExpiry(sp.getString("expires_at", ""));

        FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#07090E"));

        // Sutil brilho ambiente no topo
        View topGlow = new View(act);
        topGlow.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#2A1F2B40"), Color.parseColor("#12101522"), Color.TRANSPARENT}));
        root.addView(topGlow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 300), Gravity.TOP));

        ScrollView scroll = new ScrollView(act);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        int topInset = getStatusBarHeight(act);
        int botInset = getNavBarHeight(act);
        col.setPadding(dp(act, 18), topInset + dp(act, 10), dp(act, 18), botInset + dp(act, 28));

        // 1. Topo limpo com seta Voltar
        LinearLayout topBar = new LinearLayout(act);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        ImageButton btnBack = new ImageButton(act);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundColor(Color.TRANSPARENT);
        btnBack.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> dlg.dismiss());
        topBar.addView(btnBack, new LinearLayout.LayoutParams(dp(act, 42), dp(act, 42)));

        TextView tvTopTitle = new TextView(act);
        tvTopTitle.setText("Minha Conta");
        tvTopTitle.setTextColor(Color.WHITE);
        tvTopTitle.setTextSize(18);
        tvTopTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTopTitle.setPadding(dp(act, 8), 0, 0, 0);
        topBar.addView(tvTopTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        col.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. Carrossel Horizontal de Perfis (estilo Max) com troca instantânea
        List<ProfileManager.Profile> profiles = ProfileManager.getProfiles(act);
        ProfileManager.Profile activeProf = ProfileManager.getActiveProfile(act);
        String activeId = activeProf != null ? activeProf.id : "";

        HorizontalScrollView profScroll = new HorizontalScrollView(act);
        profScroll.setHorizontalScrollBarEnabled(false);
        profScroll.setFillViewport(true);
        profScroll.setClipToPadding(false);

        LinearLayout profRow = new LinearLayout(act);
        profRow.setOrientation(LinearLayout.HORIZONTAL);
        profRow.setGravity(Gravity.CENTER);
        profRow.setPadding(dp(act, 6), dp(act, 16), dp(act, 6), dp(act, 8));

        if (profiles != null && !profiles.isEmpty()) {
            for (int i = 0; i < profiles.size(); i++) {
                final ProfileManager.Profile pr = profiles.get(i);
                boolean isCur = pr.id != null && pr.id.equals(activeId);

                LinearLayout pItem = new LinearLayout(act);
                pItem.setOrientation(LinearLayout.VERTICAL);
                pItem.setGravity(Gravity.CENTER_HORIZONTAL);
                pItem.setAlpha(isCur ? 1f : 0.68f);

                FrameLayout ring = new FrameLayout(act);
                if (isCur) {
                    GradientDrawable rBg = new GradientDrawable();
                    rBg.setShape(GradientDrawable.OVAL);
                    rBg.setColor(Color.TRANSPARENT);
                    rBg.setStroke(dp(act, 2), Color.parseColor(pr.isKids ? "#38BDF8" : "#F8FAFC"));
                    ring.setBackground(rBg);
                    ring.setPadding(dp(act, 3), dp(act, 3), dp(act, 3), dp(act, 3));
                }
                int avSize = isCur ? dp(act, 82) : dp(act, 72);
                ProfilePickerHelper.AvatarCrestView crest = new ProfilePickerHelper.AvatarCrestView(
                        act, pr.color, pr.name, pr.avatar != null ? pr.avatar : "");
                ring.addView(crest, new FrameLayout.LayoutParams(avSize, avSize, Gravity.CENTER));

                int ringDim = isCur ? dp(act, 90) : dp(act, 78);
                pItem.addView(ring, new LinearLayout.LayoutParams(ringDim, ringDim));

                TextView tvPName = new TextView(act);
                tvPName.setText(pr.name);
                tvPName.setTextColor(isCur ? Color.WHITE : Color.parseColor("#B0BACB"));
                tvPName.setTextSize(isCur ? 14f : 13f);
                tvPName.setTypeface(Typeface.create("sans-serif-medium", isCur ? Typeface.BOLD : Typeface.NORMAL));
                tvPName.setGravity(Gravity.CENTER);
                tvPName.setMaxLines(1);
                tvPName.setPadding(0, dp(act, 8), 0, 0);
                pItem.addView(tvPName);

                pItem.setOnClickListener(v -> {
                    if (isCur) return;
                    dlg.dismiss();
                    final boolean[] done = { false };
                    ProfileManager.switchToProfile(act, pr.id, () -> {
                        if (done[0] || act.isFinishing() || act.isDestroyed()) return;
                        done[0] = true;
                        if (act instanceof MainActivity) {
                            ((MainActivity) act).refreshTopProfileAvatars();
                            act.recreate();
                        }
                    });
                });

                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(act, 102), ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) plp.leftMargin = dp(act, 10);
                profRow.addView(pItem, plp);
            }
        } else {
            // Fallback perfil único
            LinearLayout single = new LinearLayout(act);
            single.setOrientation(LinearLayout.VERTICAL);
            single.setGravity(Gravity.CENTER_HORIZONTAL);
            ProfilePickerHelper.AvatarCrestView crest = new ProfilePickerHelper.AvatarCrestView(act, "gold", display, "");
            single.addView(crest, new LinearLayout.LayoutParams(dp(act, 82), dp(act, 82)));
            TextView tvN = new TextView(act);
            tvN.setText(display);
            tvN.setTextColor(Color.WHITE);
            tvN.setTextSize(15f);
            tvN.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvN.setPadding(0, dp(act, 8), 0, 0);
            single.addView(tvN);
            profRow.addView(single);
        }

        LinearLayout centerWrap = new LinearLayout(act);
        centerWrap.setOrientation(LinearLayout.HORIZONTAL);
        centerWrap.setGravity(Gravity.CENTER);
        centerWrap.addView(profRow);
        profScroll.addView(centerWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams pslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pslp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(profScroll, pslp);

        // Status discreto da conta
        TextView tvAccountSub = new TextView(act);
        String statusText = "Sem vencimento".equals(expLabel) ? "Assinatura ativa" : ("Válido até " + expLabel);
        tvAccountSub.setText("@" + username + "  •  " + statusText);
        tvAccountSub.setTextColor(Color.parseColor("#8F98A8"));
        tvAccountSub.setTextSize(12.5f);
        tvAccountSub.setGravity(Gravity.CENTER);
        tvAccountSub.setPadding(0, dp(act, 6), 0, dp(act, 14));
        col.addView(tvAccountSub);

        // 3. Botões de ação rápida no topo (Gerenciar perfis — estilo Max + Globoplay)
        if (ProfileManager.hasDualProfiles(act)) {
            TextView btnManage = new TextView(act);
            btnManage.setText("Gerenciar perfis");
            btnManage.setTextColor(Color.WHITE);
            btnManage.setTextSize(14f);
            btnManage.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            btnManage.setGravity(Gravity.CENTER);
            btnManage.setPadding(dp(act, 26), dp(act, 12), dp(act, 26), dp(act, 12));
            GradientDrawable mgBg = new GradientDrawable();
            mgBg.setColor(Color.parseColor("#232938"));
            mgBg.setCornerRadius(dp(act, 12));
            mgBg.setStroke(dp(act, 1), Color.parseColor("#26FFFFFF"));
            btnManage.setBackground(mgBg);
            btnManage.setOnClickListener(v -> {
                dlg.dismiss();
                final boolean[] done = { false };
                ProfilePickerHelper.showPickerDialog(act, () -> {
                    if (done[0] || act.isFinishing() || act.isDestroyed()) return;
                    done[0] = true;
                    if (act instanceof MainActivity) {
                        ((MainActivity) act).refreshTopProfileAvatars();
                        act.recreate();
                    }
                });
            });
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.gravity = Gravity.CENTER_HORIZONTAL;
            mlp.bottomMargin = dp(act, 22);
            col.addView(btnManage, mlp);
        }

        // 4. Card Agrupado Principal (vidro escuro com ícones limpos + chevrons — fusão Max + Globoplay)
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#121722"));
        cardBg.setCornerRadius(dp(act, 16));
        cardBg.setStroke(dp(act, 1), Color.parseColor("#1EFFFFFF"));
        card.setBackground(cardBg);

        addModernRow(act, card, R.drawable.ic_settings, "Configurações do aplicativo",
                "Player, qualidade, controle parental e cache", false, v -> {
                    dlg.dismiss();
                    Intent i = new Intent(act, SettingsActivity.class);
                    i.putExtra("mode", "settings");
                    act.startActivity(i);
                });
        addDivider(act, card);

        addModernRow(act, card, R.drawable.ic_profile, "Conta e assinatura",
                "Dados do acesso, validade e atualizações", false, v -> {
                    dlg.dismiss();
                    Intent i = new Intent(act, SettingsActivity.class);
                    i.putExtra("mode", "account");
                    act.startActivity(i);
                });
        addDivider(act, card);

        addModernRow(act, card, R.drawable.ic_live, "Ativar TV por código",
                "Conectar Smart TV ou TV Box com código de 6 dígitos", true, v -> {
                    dlg.dismiss();
                    SettingsActivity.openActivateTvDialog(act);
                });
        addDivider(act, card);

        boolean localTvOn = LocalTvClient.isConfigured(act);
        String connSub = localTvOn
                ? ("Conectada  •  " + LocalTvClient.getSavedName(act))
                : "Enviar filmes, séries e canais para a TV no Wi-Fi";
        addModernRow(act, card, R.drawable.ic_cast, "Conectar TV (Wi-Fi Local)",
                connSub, localTvOn, v -> {
                    dlg.dismiss();
                    TvRemoteSheetHelper.showHub(act);
                });
        addDivider(act, card);

        addModernRow(act, card, R.drawable.ic_download, "Meus Downloads",
                "Gerenciar episódios e filmes salvos offline", false, v -> {
                    dlg.dismiss();
                    if (act instanceof MainActivity) {
                        ((MainActivity) act).openDownloadsFromProfile();
                    }
                });
        addDivider(act, card);

        addModernRow(act, card, R.drawable.ic_search, "Sobre o SURUBIM",
                "História, novidades e canais oficiais", false, v -> {
                    dlg.dismiss();
                    confirmOpenAbout(act);
                });
        addDivider(act, card);

        addLogoutRow(act, card, v -> {
            dlg.dismiss();
            confirmLogout(act);
        });

        col.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 5. Rodapé elegante com versão real do aplicativo
        TextView tvVer = new TextView(act);
        tvVer.setText("Versão do aplicativo " + getAppVersionName(act) + "  •  SURUBIM");
        tvVer.setTextColor(Color.parseColor("#677286"));
        tvVer.setTextSize(12f);
        tvVer.setGravity(Gravity.CENTER);
        tvVer.setPadding(0, dp(act, 24), 0, dp(act, 8));
        col.addView(tvVer);

        scroll.addView(col, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dlg.show();
        root.setAlpha(0f);
        root.setTranslationY(dp(act, 18));
        root.animate().alpha(1f).translationY(0f).setDuration(200).start();
    }

    private static void addModernRow(Activity act, LinearLayout parent, int iconRes,
                                     String title, String sub, boolean gold, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(act, 18), dp(act, 15), dp(act, 16), dp(act, 15));
        row.setOnClickListener(click);

        ImageView iv = new ImageView(act);
        iv.setImageResource(iconRes);
        iv.setColorFilter(gold ? Color.parseColor("#E8BC66") : Color.parseColor("#DCE3F0"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(act, 22), dp(act, 22));
        ilp.rightMargin = dp(act, 16);
        row.addView(iv, ilp);

        LinearLayout txtCol = new LinearLayout(act);
        txtCol.setOrientation(LinearLayout.VERTICAL);

        TextView t1 = new TextView(act);
        t1.setText(title);
        t1.setTextColor(Color.WHITE);
        t1.setTextSize(15.5f);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        txtCol.addView(t1);

        if (sub != null && !sub.isEmpty()) {
            TextView t2 = new TextView(act);
            t2.setText(sub);
            t2.setTextColor(Color.parseColor("#8A94A8"));
            t2.setTextSize(12f);
            t2.setPadding(0, dp(act, 2), 0, 0);
            txtCol.addView(t2);
        }
        row.addView(txtCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chev = new ImageView(act);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(Color.parseColor("#6E788E"), PorterDuff.Mode.SRC_IN);
        row.addView(chev, new LinearLayout.LayoutParams(dp(act, 20), dp(act, 20)));

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addLogoutRow(Activity act, LinearLayout parent, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(act, 18), dp(act, 16), dp(act, 16), dp(act, 16));
        row.setOnClickListener(click);

        ImageView iv = new ImageView(act);
        iv.setImageResource(R.drawable.ic_close);
        iv.setColorFilter(Color.parseColor("#F87171"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(act, 20), dp(act, 20));
        ilp.rightMargin = dp(act, 16);
        row.addView(iv, ilp);

        TextView t1 = new TextView(act);
        t1.setText("Sair");
        t1.setTextColor(Color.parseColor("#F87171"));
        t1.setTextSize(15.5f);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        row.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chev = new ImageView(act);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(Color.parseColor("#88F87171"), PorterDuff.Mode.SRC_IN);
        row.addView(chev, new LinearLayout.LayoutParams(dp(act, 20), dp(act, 20)));

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addDivider(Context ctx, LinearLayout parent) {
        View d = new View(ctx);
        d.setBackgroundColor(Color.parseColor("#18FFFFFF"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1));
        lp.leftMargin = dp(ctx, 18);
        lp.rightMargin = dp(ctx, 18);
        parent.addView(d, lp);
    }

    private static void configureEdgeToEdge(Dialog dlg) {
        Window w = dlg.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(Color.parseColor("#07090E")));
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            w.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private static int getStatusBarHeight(Context ctx) {
        int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return resId > 0 ? ctx.getResources().getDimensionPixelSize(resId) : dp(ctx, 28);
    }

    private static int getNavBarHeight(Context ctx) {
        int resId = ctx.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return resId > 0 ? ctx.getResources().getDimensionPixelSize(resId) : dp(ctx, 18);
    }

    private static String getAppVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (pi != null && pi.versionName != null && !pi.versionName.isEmpty()) return pi.versionName;
        } catch (Exception ignored) {}
        return "2.2";
    }

    public static void confirmLogout(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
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
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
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
