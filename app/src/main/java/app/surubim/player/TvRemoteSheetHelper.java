package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Conectar TV (Wi-Fi Local — R$ 0, zero nuvem, zero polling):
 * - Substitui a antiga Conexão TV na nuvem pelo controle local direto da Fire TV (porta 8765).
 * - Salva IP + PIN de 4 dígitos para reconexão em 1 toque.
 * - Permite enviar filmes, séries e canais direto do app Android para a Fire TV.
 */
public class TvRemoteSheetHelper {

    public static void autoLinkFromDeepLink(final Activity act, final String rawCode) {
        if (act == null || act.isFinishing()) return;
        if (rawCode != null && rawCode.contains(":8765")) {
            LocalTvClient.testAndSave(act, rawCode, "", (ok, msg) -> {
                Toast.makeText(act, msg, Toast.LENGTH_SHORT).show();
                if (ok) show(act, "", true);
            });
        } else {
            showHub(act);
        }
    }

    public static void showHub(final Activity act) {
        if (act == null || act.isFinishing()) return;
        if (LocalTvClient.isConfigured(act)) {
            show(act, "", false);
        } else {
            showSetupDialog(act, null);
        }
    }

    public static void showSendPreview(final Activity act, final String title, final String url, final int type,
                                       final String grp, final String logo, final String seriesName,
                                       final CloudSyncHelper.CastCallback cb) {
        if (act == null || act.isFinishing()) return;
        if (!LocalTvClient.isConfigured(act)) {
            showSetupDialog(act, () -> dispatchNow(act, title, url, type, grp, logo, seriesName, cb));
            return;
        }
        dispatchNow(act, title, url, type, grp, logo, seriesName, cb);
    }

    private static void dispatchNow(final Activity act, final String title, final String url, final int type,
                                    final String grp, final String logo, final String seriesName,
                                    final CloudSyncHelper.CastCallback cb) {
        Toast.makeText(act, "Enviando para a Fire TV (Wi-Fi Local)...", Toast.LENGTH_SHORT).show();
        LocalTvClient.sendPlay(act, title, url, type, grp, logo, seriesName, 0L, (ok, msg) -> {
            if (cb != null) cb.onResult(ok, msg);
            Toast.makeText(act, msg, Toast.LENGTH_SHORT).show();
            if (ok && !act.isFinishing()) {
                show(act, title != null ? title : "", false);
            }
        });
    }

    public static void show(final Activity act, final String initialTitle) {
        show(act, initialTitle, false);
    }

    public static void show(final Activity act, final String initialTitle, final boolean justConnected) {
        if (act == null || act.isFinishing()) return;
        if (!LocalTvClient.isConfigured(act)) {
            showSetupDialog(act, null);
            return;
        }
        final Dialog dlg = makeDialog(act);
        LinearLayout card = makeCard(act);

        String ip = LocalTvClient.getSavedIp(act);
        String pin = LocalTvClient.getSavedPin(act);

        card.addView(makeEyebrow(act, "CONECTAR TV  ·  WI-FI LOCAL"));

        TextView tvTitle = new TextView(act);
        tvTitle.setText(initialTitle != null && !initialTitle.isEmpty() ? initialTitle : "Controle da Fire TV");
        tvTitle.setTextColor(Color.parseColor("#F4F6FA"));
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(2);
        tvTitle.setPadding(0, dp(act, 4), 0, dp(act, 4));
        card.addView(tvTitle);

        TextView tvStatus = new TextView(act);
        tvStatus.setText((justConnected ? "Conectada agora  ·  " : "Conectada  ·  ") + ip + "  ·  PIN " + pin);
        tvStatus.setTextColor(Color.parseColor("#4ADE80"));
        tvStatus.setTextSize(12.5f);
        tvStatus.setTypeface(Typeface.DEFAULT_BOLD);
        tvStatus.setPadding(0, 0, 0, dp(act, 14));
        card.addView(tvStatus);

        // Controles de reprodução 100% locais (zero nuvem)
        LinearLayout row1 = new LinearLayout(act);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        addControlBtn(act, row1, "Play / Pausa", true, v -> sendLocalCmd(act, "toggle_pause", 0L));
        addControlBtn(act, row1, "Fechar vídeo", false, v -> sendLocalCmd(act, "stop", 0L));
        card.addView(row1);

        LinearLayout row2 = new LinearLayout(act);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = dp(act, 8);
        addControlBtn(act, row2, "-15s", false, v -> sendLocalCmd(act, "seek_rel", -15000L));
        addControlBtn(act, row2, "+15s", false, v -> sendLocalCmd(act, "seek_rel", 15000L));
        card.addView(row2, r2lp);

        TextView tip = new TextView(act);
        tip.setText("Dica: toque no ícone de transmitir em qualquer filme, série ou canal do celular para abrir direto na Fire TV pelo Wi-Fi.");
        tip.setTextColor(Color.parseColor("#8D97AB"));
        tip.setTextSize(12f);
        tip.setPadding(0, dp(act, 14), 0, dp(act, 12));
        card.addView(tip);

        LinearLayout foot = new LinearLayout(act);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        addControlBtn(act, foot, "Trocar IP / PIN", false, v -> {
            dlg.dismiss();
            showSetupDialog(act, null);
        });
        addControlBtn(act, foot, "Desconectar", false, v -> {
            LocalTvClient.clearConnection(act);
            dlg.dismiss();
            Toast.makeText(act, "Fire TV desconectada.", Toast.LENGTH_SHORT).show();
        });
        card.addView(foot);

        TextView btnClose = makeTextAction(act, "Fechar", "#9BA5B8");
        btnClose.setOnClickListener(v -> dlg.dismiss());
        card.addView(btnClose);

        dlg.setContentView(card);
        showSized(act, dlg);
    }

    private static void showSetupDialog(final Activity act, final Runnable onConnected) {
        final Dialog dlg = makeDialog(act);
        LinearLayout card = makeCard(act);

        card.addView(makeEyebrow(act, "CONECTAR TV  ·  WI-FI LOCAL (R$ 0)"));

        TextView tvTitle = new TextView(act);
        tvTitle.setText("Vincular Fire TV na rede local");
        tvTitle.setTextColor(Color.parseColor("#F4F6FA"));
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setPadding(0, dp(act, 4), 0, dp(act, 6));
        card.addView(tvTitle);

        TextView tvDesc = new TextView(act);
        tvDesc.setText("Na Fire TV, abra \"Conectar Celular\" e digite abaixo o IP e o PIN de 4 dígitos exibidos na tela (os dois aparelhos devem estar no mesmo Wi-Fi).");
        tvDesc.setTextColor(Color.parseColor("#9BA5B8"));
        tvDesc.setTextSize(12.5f);
        tvDesc.setPadding(0, 0, 0, dp(act, 14));
        card.addView(tvDesc);

        final EditText etIp = makeInput(act, "IP da Fire TV (ex: 192.168.0.15)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        String savedIp = LocalTvClient.getSavedIp(act);
        if (!savedIp.isEmpty()) etIp.setText(savedIp);
        card.addView(etIp);

        final EditText etPin = makeInput(act, "PIN de 4 dígitos (ex: 4821)", InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(act, 10);
        String savedPin = LocalTvClient.getSavedPin(act);
        if (!savedPin.isEmpty()) etPin.setText(savedPin);
        card.addView(etPin, plp);

        final TextView tvErr = new TextView(act);
        tvErr.setTextColor(Color.parseColor("#F87171"));
        tvErr.setTextSize(12f);
        tvErr.setPadding(0, dp(act, 8), 0, 0);
        tvErr.setVisibility(View.GONE);
        card.addView(tvErr);

        final TextView btnConnect = makePrimaryBtn(act, "Conectar na Fire TV");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 46));
        blp.topMargin = dp(act, 14);
        btnConnect.setOnClickListener(v -> {
            String ipVal = etIp.getText() != null ? etIp.getText().toString().trim() : "";
            String pinVal = etPin.getText() != null ? etPin.getText().toString().trim() : "";
            tvErr.setVisibility(View.GONE);
            btnConnect.setEnabled(false);
            btnConnect.setText("Conectando...");
            LocalTvClient.testAndSave(act, ipVal, pinVal, (ok, msg) -> {
                if (act.isFinishing()) return;
                btnConnect.setEnabled(true);
                btnConnect.setText("Conectar na Fire TV");
                if (ok) {
                    dlg.dismiss();
                    Toast.makeText(act, msg, Toast.LENGTH_SHORT).show();
                    if (onConnected != null) onConnected.run();
                    else show(act, "", true);
                } else {
                    tvErr.setText(msg);
                    tvErr.setVisibility(View.VISIBLE);
                }
            });
        });
        card.addView(btnConnect, blp);

        TextView btnCancel = makeTextAction(act, "Cancelar", "#9BA5B8");
        btnCancel.setOnClickListener(v -> dlg.dismiss());
        card.addView(btnCancel);

        dlg.setContentView(card);
        showSized(act, dlg);
    }

    private static void sendLocalCmd(Activity act, String op, long deltaMs) {
        LocalTvClient.sendCmd(act, op, deltaMs, (ok, msg) -> {
            if (!act.isFinishing()) Toast.makeText(act, msg, Toast.LENGTH_SHORT).show();
        });
    }

    private static Dialog makeDialog(Activity act) {
        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        return dlg;
    }

    private static void showSized(Activity act, Dialog dlg) {
        dlg.show();
        if (dlg.getWindow() != null) {
            int w = (int) (act.getResources().getDisplayMetrics().widthPixels * 0.92f);
            dlg.getWindow().setLayout(Math.min(w, dp(act, 420)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private static LinearLayout makeCard(Activity act) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_glass_card);
        card.setPadding(dp(act, 20), dp(act, 20), dp(act, 20), dp(act, 14));
        return card;
    }

    private static TextView makeEyebrow(Activity act, String text) {
        TextView k = new TextView(act);
        k.setText(text);
        k.setTextColor(Color.parseColor("#D9A441"));
        k.setTextSize(10.5f);
        k.setLetterSpacing(0.14f);
        k.setTypeface(Typeface.DEFAULT_BOLD);
        return k;
    }

    private static EditText makeInput(Activity act, String hint, int inputType) {
        EditText et = new EditText(act);
        et.setHint(hint);
        et.setHintTextColor(Color.parseColor("#6B768C"));
        et.setTextColor(Color.parseColor("#F4F6FA"));
        et.setTextSize(14.5f);
        et.setSingleLine(true);
        et.setInputType(inputType);
        et.setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#0D1322"));
        bg.setCornerRadius(dp(act, 10));
        bg.setStroke(dp(act, 1), Color.parseColor("#2A354B"));
        et.setBackground(bg);
        return et;
    }

    private static TextView makePrimaryBtn(Activity act, String text) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextColor(Color.parseColor("#120E08"));
        b.setTextSize(14f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#D9A441"));
        bg.setCornerRadius(dp(act, 10));
        b.setBackground(bg);
        return b;
    }

    private static void addControlBtn(Activity act, LinearLayout row, String label, boolean gold, View.OnClickListener onClick) {
        TextView b = new TextView(act);
        b.setText(label);
        b.setTextColor(gold ? Color.parseColor("#120E08") : Color.parseColor("#F4F6FA"));
        b.setTextSize(13f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(act, 8), dp(act, 12), dp(act, 8), dp(act, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(gold ? Color.parseColor("#D9A441") : Color.parseColor("#141D30"));
        bg.setCornerRadius(dp(act, 10));
        if (!gold) bg.setStroke(dp(act, 1), Color.parseColor("#283550"));
        b.setBackground(bg);
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(act, 8);
        row.addView(b, lp);
    }

    private static TextView makeTextAction(Activity act, String text, String hexColor) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextColor(Color.parseColor(hexColor));
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(act, 12), 0, dp(act, 4));
        return tv;
    }

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
