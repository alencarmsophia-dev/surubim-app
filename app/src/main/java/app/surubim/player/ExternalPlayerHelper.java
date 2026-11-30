package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Seletor minimalista para assistir ou transmitir em player externo:
 * - Web Video Caster (Chromecast / Smart TV / DLNA)
 * - VLC Player
 * - Outro player instalado no aparelho
 * - Copiar link do vídeo
 */
public class ExternalPlayerHelper {
    private static final String PKG_WVC = "com.instantbits.cast.webvideo";
    private static final String PKG_VLC = "org.videolan.vlc";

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
        if (false) {
            if (act != null) Toast.makeText(act, "Link indisponível para este conteúdo.", Toast.LENGTH_SHORT).show();
            return;
        }
        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_glass_card);
        card.setPadding(dp(act, 20), dp(act, 20), dp(act, 20), dp(act, 14));

        TextView k = new TextView(act);
        k.setText("TRANSMITIR OU ASSISTIR EXTERNO");
        k.setTextColor(Color.parseColor("#D9A441"));
        k.setTextSize(10.5f);
        k.setLetterSpacing(0.16f);
        k.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(k);

        TextView sub = new TextView(act);
        sub.setText(title != null && !title.isEmpty() ? title : "Escolha como deseja reproduzir");
        sub.setTextColor(Color.parseColor("#B5BED0"));
        sub.setTextSize(13.5f);
        sub.setMaxLines(2);
        sub.setPadding(0, dp(act, 4), 0, dp(act, 14));
        card.addView(sub);

        boolean tvReady = LocalTvClient.isConfigured(act);
        String tvSub = tvReady
                ? ("Enviar direto para " + LocalTvClient.getSavedIp(act) + " (sem nuvem)")
                : "Vincular IP + PIN da Fire TV na mesma rede Wi-Fi";
        addOption(act, card, R.drawable.ic_cast, "Assistir na Fire TV (Wi-Fi Local)", tvSub, true, v -> {
            dlg.dismiss();
            TvRemoteSheetHelper.showSendPreview(act, title, url, type, grp, logo, seriesName, null);
        });
        addDivider(act, card);

        addOption(act, card, R.drawable.ic_cast, "Web Video Caster", "Transmitir para TV, Chromecast ou DLNA", false, v -> {
            dlg.dismiss();
            openInPackage(act, PKG_WVC, "Web Video Caster", title, url);
        });
        addDivider(act, card);

        addOption(act, card, R.drawable.ic_play_circle, "VLC Player", "Abrir diretamente no player VLC", false, v -> {
            dlg.dismiss();
            openInPackage(act, PKG_VLC, "VLC", title, url);
        });
        addDivider(act, card);

        addOption(act, card, R.drawable.ic_external, "Outro aplicativo", "Escolher entre os players instalados", false, v -> {
            dlg.dismiss();
            openChooser(act, title, url);
        });
        addDivider(act, card);

        addOption(act, card, R.drawable.ic_copy, "Copiar link do vídeo", "Copiar endereço para colar onde quiser", false, v -> {
            dlg.dismiss();
            copyLink(act, url);
        });

        TextView cancel = new TextView(act);
        cancel.setText("Fechar");
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(Color.parseColor("#7D879C"));
        cancel.setTextSize(13);
        cancel.setPadding(0, dp(act, 14), 0, dp(act, 6));
        cancel.setOnClickListener(v -> dlg.dismiss());
        card.addView(cancel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dlg.setContentView(card);
        if (dlg.getWindow() != null) {
            int w = Math.min(act.getResources().getDisplayMetrics().widthPixels - dp(act, 40), dp(act, 360));
            dlg.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
    }

    private static void addOption(Activity act, LinearLayout parent, int iconRes, String title, String desc, boolean accent, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(act, 4), dp(act, 12), dp(act, 4), dp(act, 12));
        row.setOnClickListener(click);

        ImageView iv = new ImageView(act);
        iv.setImageResource(iconRes);
        iv.setColorFilter(accent ? Color.parseColor("#D9A441") : Color.parseColor("#C7D0E0"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(act, 21), dp(act, 21));
        ilp.rightMargin = dp(act, 14);
        row.addView(iv, ilp);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(act);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(14.5f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(t);

        TextView d = new TextView(act);
        d.setText(desc);
        d.setTextColor(Color.parseColor("#7D879C"));
        d.setTextSize(11.5f);
        d.setPadding(0, dp(act, 2), 0, 0);
        col.addView(d);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addDivider(Activity act, LinearLayout parent) {
        View v = new View(act);
        v.setBackgroundColor(Color.parseColor("#182032"));
        parent.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 1)));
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
