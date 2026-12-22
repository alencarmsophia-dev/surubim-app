package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Seletor minimalista OLED para transmitir ou abrir o video em outro app/TV:
 * 1. Web Video Caster (Chromecast / Smart TV / DLNA) — destaque principal
 * 2. Transmitir Tela do Android (Smart View / Cast / Tela sem fio nativo)
 * 3. VLC Player
 * 4. Outro aplicativo instalado no Android
 * 5. Copiar link do video
 */
public class ExternalPlayerHelper {
    private static final String PKG_WVC = "com.instantbits.cast.webvideo";
    private static final String PKG_VLC = "org.videolan.vlc";

    private static final int C_SHEET_BG   = Color.parseColor("#121318");
    private static final int C_ICON_BG    = Color.parseColor("#1D1F26");
    private static final int C_ACCENT_BG  = Color.parseColor("#241F14");
    private static final int C_GOLD       = Color.parseColor("#E5B853");
    private static final int C_WHITE      = Color.WHITE;
    private static final int C_TEXT_MUTED = Color.parseColor("#9CA3AF");
    private static final int C_DIVIDER    = Color.parseColor("#14FFFFFF");

    public static void show(final Activity act, final String title, final String url) {
        show(act, title, url, 1, "", "", "");
    }

    public static void show(final Activity act, final String title, final String rawUrl, final int type,
                            final String grp, final String logo, final String seriesName) {
        if (act == null || act.isFinishing() || rawUrl == null || rawUrl.trim().isEmpty()) {
            if (act != null) Toast.makeText(act, "Link indisponível para este conteúdo.", Toast.LENGTH_SHORT).show();
            return;
        }
        final String url = ProfileManager.rewriteUrl(act, rawUrl);

        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheet = new LinearLayout(act);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(C_SHEET_BG);
        float r = dp(act, 22);
        sheetBg.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        sheet.setBackground(sheetBg);
        sheet.setPadding(0, dp(act, 10), 0, dp(act, 24));

        // Alca minimalista no topo
        View handle = new View(act);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(Color.parseColor("#3DFFFFFF"));
        handleBg.setCornerRadius(dp(act, 3));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(act, 38), dp(act, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(act, 14);
        sheet.addView(handle, hlp);

        // Cabecalho limpo
        LinearLayout header = new LinearLayout(act);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(act, 20), 0, dp(act, 20), dp(act, 14));

        TextView heading = new TextView(act);
        heading.setText("Transmitir");
        heading.setTextColor(C_WHITE);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        header.addView(heading);

        TextView sub = new TextView(act);
        sub.setText(title != null && !title.trim().isEmpty() ? title.trim() : "Escolha onde deseja reproduzir");
        sub.setTextColor(C_TEXT_MUTED);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, dp(act, 3), 0, 0);
        header.addView(sub);

        sheet.addView(header);

        View topDiv = new View(act);
        topDiv.setBackgroundColor(C_DIVIDER);
        sheet.addView(topDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 1)));

        // 1. Web Video Caster em primeiro lugar (destaque dourado)
        addOption(act, sheet, R.drawable.ic_cast, "Web Video Caster", "Chromecast, Smart TV ou DLNA", true, v -> {
            dlg.dismiss();
            openInPackage(act, PKG_WVC, "Web Video Caster", title, url);
        });
        addInsetDivider(act, sheet);

        // 2. Transmissao nativa do Android (Smart View / Cast / Tela sem fio)
        addOption(act, sheet, R.drawable.ic_cast, "Transmitir Tela (Android)", "Smart View, Chromecast ou Tela sem fio", false, v -> {
            dlg.dismiss();
            openNativeAndroidCast(act);
        });
        addInsetDivider(act, sheet);

        // 3. VLC Player
        addOption(act, sheet, R.drawable.ic_play_circle, "VLC Player", "Abrir diretamente no player VLC", false, v -> {
            dlg.dismiss();
            openInPackage(act, PKG_VLC, "VLC", title, url);
        });
        addInsetDivider(act, sheet);

        // 4. Outro aplicativo instalado
        addOption(act, sheet, R.drawable.ic_external, "Outro aplicativo", "Escolher entre os players instalados", false, v -> {
            dlg.dismiss();
            openChooser(act, title, url);
        });
        addInsetDivider(act, sheet);

        // 5. Copiar link do video
        addOption(act, sheet, R.drawable.ic_copy, "Copiar link do vídeo", "Copiar endereço para a área de transferência", false, v -> {
            dlg.dismiss();
            copyLink(act, url);
        });

        // Botao Fechar em pilula discreta
        TextView cancel = new TextView(act);
        cancel.setText("Fechar");
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(Color.parseColor("#E5E7EB"));
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        cancel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        GradientDrawable cancelBg = new GradientDrawable();
        cancelBg.setColor(C_ICON_BG);
        cancelBg.setCornerRadius(dp(act, 8));
        cancel.setBackground(cancelBg);
        cancel.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 44));
        clp.setMargins(dp(act, 20), dp(act, 14), dp(act, 20), 0);
        sheet.addView(cancel, clp);

        dlg.setContentView(sheet, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setDimAmount(0.72f);
            w.setWindowAnimations(R.style.SurubimDialogFadeAnim);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private static void addOption(Activity act, LinearLayout parent, int iconRes, String title,
                                  String desc, boolean accent, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(act, 20), dp(act, 12), dp(act, 20), dp(act, 12));
        row.setOnClickListener(click);

        FrameLayout iconBox = new FrameLayout(act);
        GradientDrawable ibg = new GradientDrawable();
        ibg.setColor(accent ? C_ACCENT_BG : C_ICON_BG);
        ibg.setCornerRadius(dp(act, 10));
        if (accent) {
            ibg.setStroke(dp(act, 1), Color.parseColor("#4DE5B853"));
        }
        iconBox.setBackground(ibg);

        ImageView iv = new ImageView(act);
        iv.setImageResource(iconRes);
        iv.setColorFilter(accent ? C_GOLD : C_WHITE, PorterDuff.Mode.SRC_IN);
        iconBox.addView(iv, new FrameLayout.LayoutParams(dp(act, 20), dp(act, 20), Gravity.CENTER));

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(act, 40), dp(act, 40));
        ilp.rightMargin = dp(act, 14);
        row.addView(iconBox, ilp);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(act);
        t.setText(title);
        t.setTextColor(C_WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        col.addView(t);

        TextView d = new TextView(act);
        d.setText(desc);
        d.setTextColor(C_TEXT_MUTED);
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        d.setMaxLines(1);
        d.setEllipsize(TextUtils.TruncateAt.END);
        d.setPadding(0, dp(act, 2), 0, 0);
        col.addView(d);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addInsetDivider(Activity act, LinearLayout parent) {
        View v = new View(act);
        v.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 1));
        lp.leftMargin = dp(act, 74);
        lp.rightMargin = dp(act, 20);
        parent.addView(v, lp);
    }

    private static void openNativeAndroidCast(Activity act) {
        // 1. Samsung Smart View direto (quando disponivel em aparelhos Galaxy)
        try {
            Intent sv = new Intent("com.samsung.wfd.LAUNCH_WFD_PICKER_DLG");
            sv.putExtra("showdialog", true);
            if (sv.resolveActivity(act.getPackageManager()) != null) {
                act.startActivity(sv);
                return;
            }
        } catch (Exception ignored) {}

        // 2. Transmissao / Cast nativo padrao do Android (Pixel, Motorola, Xiaomi, Samsung, etc.)
        try {
            Intent cast = new Intent(Settings.ACTION_CAST_SETTINGS);
            if (cast.resolveActivity(act.getPackageManager()) != null) {
                act.startActivity(cast);
                return;
            }
        } catch (Exception ignored) {}

        // 3. Fallback Miracast / Tela sem fio (Xiaomi / Android alternativo)
        try {
            Intent wfd = new Intent("android.settings.WIFI_DISPLAY_SETTINGS");
            if (wfd.resolveActivity(act.getPackageManager()) != null) {
                act.startActivity(wfd);
                return;
            }
        } catch (Exception ignored) {}

        // 4. Fallback Samsung SmartMirroring
        try {
            Intent sm = new Intent();
            sm.setComponent(new ComponentName(
                    "com.samsung.android.smartmirroring",
                    "com.samsung.android.smartmirroring.CastingDialog"));
            if (sm.resolveActivity(act.getPackageManager()) != null) {
                act.startActivity(sm);
                return;
            }
        } catch (Exception ignored) {}

        // 5. Fallback seguro: configuracoes de tela do aparelho
        try {
            act.startActivity(new Intent(Settings.ACTION_DISPLAY_SETTINGS));
            Toast.makeText(act, "Toque em Transmitir ou Smart View para escolher sua TV.", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(act, "Transmissão de tela não disponível neste aparelho.", Toast.LENGTH_SHORT).show();
        }
    }

    private static void openInPackage(Activity act, String pkg, String appName, String title, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse(url), "video/*");
            i.setPackage(pkg);
            if (title != null && !title.isEmpty()) i.putExtra("title", title);
            act.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(act, appName + " não encontrado — abrindo na Play Store", Toast.LENGTH_SHORT).show();
            try {
                act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)));
            } catch (Exception ex) {
                act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)));
            }
        }
    }

    private static void openChooser(Activity act, String title, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse(url), "video/*");
            if (title != null && !title.isEmpty()) i.putExtra("title", title);
            act.startActivity(Intent.createChooser(i, "Abrir com"));
        } catch (Exception e) {
            Toast.makeText(act, "Nenhum player externo encontrado.", Toast.LENGTH_SHORT).show();
        }
    }

    private static void copyLink(Activity act, String url) {
        try {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Surubim", url));
                Toast.makeText(act, "Link copiado para a área de transferência", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(act, "Não foi possível copiar o link.", Toast.LENGTH_SHORT).show();
        }
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
