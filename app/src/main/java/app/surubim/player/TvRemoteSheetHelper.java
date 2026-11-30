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

import java.util.List;

/**
 * Conectar TV (Wi-Fi Local multi-TV — R$ 0, zero nuvem, zero polling):
 * - Suporta 1 ou várias Fire TVs salvas com apelido (ex.: Sala, Quarto).
 * - Se houver 2+ TVs salvas, pergunta em 1 toque qual TV abrir ao enviar um vídeo.
 */
public class TvRemoteSheetHelper {

    public static void autoLinkFromDeepLink(final Activity act, final String rawCode) {
        if (act == null || act.isFinishing()) return;
        if (rawCode != null && rawCode.contains(":8765")) {
            LocalTvClient.testAndSave(act, "", rawCode, "", (ok, msg) -> {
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
        List<LocalTvClient.TvDevice> list = LocalTvClient.getSavedDevices(act);
        if (list.isEmpty()) {
            showSetupDialog(act, () -> dispatchNow(act, title, url, type, grp, logo, seriesName, cb));
            return;
        }
        if (list.size() == 1) {
            LocalTvClient.selectActive(act, list.get(0));
            dispatchNow(act, title, url, type, grp, logo, seriesName, cb);
            return;
        }
        showTvPickerForSend(act, list, title, url, type, grp, logo, seriesName, cb);
    }

    private static void showTvPickerForSend(final Activity act, final List<LocalTvClient.TvDevice> list,
                                            final String title, final String url, final int type,
                                            final String grp, final String logo, final String seriesName,
                                            final CloudSyncHelper.CastCallback cb) {
        final Dialog dlg = makeDialog(act);
        LinearLayout card = makeCard(act);
        card.addView(makeEyebrow(act, "ESCOLHER FIRE TV  ·  WI-FI LOCAL"));

        TextView tvTitle = new TextView(act);
        tvTitle.setText("Em qual TV deseja assistir?");
        tvTitle.setTextColor(Color.parseColor("#F4F6FA"));
        tvTitle.setTextSize(17.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setPadding(0, dp(act, 4), 0, dp(act, 12));
        card.addView(tvTitle);

        String activeIp = LocalTvClient.getSavedIp(act);
        for (final LocalTvClient.TvDevice dev : list) {
            boolean isAct = dev.ip.equals(activeIp);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(act, 14), dp(act, 11), dp(act, 14), dp(act, 11));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(isAct ? Color.parseColor("#1D1910") : Color.parseColor("#121A2B"));
            bg.setCornerRadius(dp(act, 10));
            bg.setStroke(dp(act, 1), isAct ? Color.parseColor("#D9A441") : Color.parseColor("#26324A"));
            row.setBackground(bg);

            TextView n = new TextView(act);
            n.setText(dev.name + (isAct ? "  ·  Ativa" : ""));
            n.setTextColor(isAct ? Color.parseColor("#E8BC66") : Color.parseColor("#F4F6FA"));
            n.setTextSize(14.5f);
            n.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(n);

            TextView sub = new TextView(act);
            sub.setText(dev.ip + "  ·  PIN " + dev.pin);
            sub.setTextColor(Color.parseColor("#8D97AB"));
            sub.setTextSize(12f);
            row.addView(sub);

            row.setOnClickListener(v -> {
                dlg.dismiss();
                LocalTvClient.selectActive(act, dev);
                dispatchNow(act, title, url, type, grp, logo, seriesName, cb);
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(act, 8);
            card.addView(row, rlp);
        }

        TextView btnAdd = makeTextAction(act, "+ Adicionar outra TV", "#D9A441");
        btnAdd.setOnClickListener(v -> {
            dlg.dismiss();
            showSetupDialog(act, () -> dispatchNow(act, title, url, type, grp, logo, seriesName, cb));
        });
        card.addView(btnAdd);

        TextView btnCancel = makeTextAction(act, "Cancelar", "#9BA5B8");
        btnCancel.setOnClickListener(v -> dlg.dismiss());
        card.addView(btnCancel);

        dlg.setContentView(card);
        showSized(act, dlg);
    }

    private static void dispatchNow(final Activity act, final String title, final String url, final int type,
                                    final String grp, final String logo, final String seriesName,
                                    final CloudSyncHelper.CastCallback cb) {
        Toast.makeText(act, "Enviando para " + LocalTvClient.getSavedName(act) + "...", Toast.LENGTH_SHORT).show();
        LocalTvClient.sendPlay(act, title, url, type, grp, logo, seriesName, 0L, (ok, msg) -> {
            if (cb != null) cb.onDone(ok, msg);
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

        final String ip = LocalTvClient.getSavedIp(act);
        final String pin = LocalTvClient.getSavedPin(act);
        final String name = LocalTvClient.getSavedName(act);

        card.addView(makeEyebrow(act, "CONECTAR TV  ·  WI-FI LOCAL"));

        TextView tvTitle = new TextView(act);
        tvTitle.setText(initialTitle != null && !initialTitle.isEmpty() ? initialTitle : name);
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

        List<LocalTvClient.TvDevice> saved = LocalTvClient.getSavedDevices(act);
        if (saved.size() > 1) {
            TextView lblSw = new TextView(act);
            lblSw.setText("TROCAR TV SALVA");
            lblSw.setTextColor(Color.parseColor("#8D97AB"));
            lblSw.setTextSize(10.5f);
            lblSw.setTypeface(Typeface.DEFAULT_BOLD);
            lblSw.setPadding(0, dp(act, 14), 0, dp(act, 6));
            card.addView(lblSw);

            for (final LocalTvClient.TvDevice dev : saved) {
                if (dev.ip.equals(ip)) continue;
                TextView chip = new TextView(act);
                chip.setText("Mudar para " + dev.name + " (" + dev.ip + ")");
                chip.setTextColor(Color.parseColor("#E8BC66"));
                chip.setTextSize(12.5f);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setPadding(dp(act, 12), dp(act, 9), dp(act, 12), dp(act, 9));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#141D30"));
                bg.setCornerRadius(dp(act, 8));
                bg.setStroke(dp(act, 1), Color.parseColor("#2B3854"));
                chip.setBackground(bg);
                chip.setOnClickListener(v -> {
                    LocalTvClient.selectActive(act, dev);
                    dlg.dismiss();
                    show(act, "", false);
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.bottomMargin = dp(act, 6);
                card.addView(chip, clp);
            }
        }

        LinearLayout foot = new LinearLayout(act);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(act, 12);
        addControlBtn(act, foot, "+ Adicionar TV", false, v -> {
            dlg.dismiss();
            showSetupDialog(act, null);
        });
        addControlBtn(act, foot, "Remover esta", false, v -> {
            LocalTvClient.removeDevice(act, ip);
            dlg.dismiss();
            Toast.makeText(act, name + " removida.", Toast.LENGTH_SHORT).show();
        });
        card.addView(foot, flp);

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
        tvTitle.setText("Adicionar Fire TV na rede local");
        tvTitle.setTextColor(Color.parseColor("#F4F6FA"));
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setPadding(0, dp(act, 4), 0, dp(act, 6));
        card.addView(tvTitle);

        TextView tvDesc = new TextView(act);
        tvDesc.setText("Na Fire TV, abra \"Conectar Celular\" e informe abaixo o apelido (opcional), o IP e o PIN de 4 dígitos exibidos na tela.");
        tvDesc.setTextColor(Color.parseColor("#9BA5B8"));
        tvDesc.setTextSize(12.5f);
        tvDesc.setPadding(0, 0, 0, dp(act, 12));
        card.addView(tvDesc);

        final EditText etName = makeInput(act, "Apelido (ex: TV da Sala, Quarto)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        card.addView(etName);

        final EditText etIp = makeInput(act, "IP da Fire TV (ex: 192.168.0.15)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(act, 9);
        card.addView(etIp, ilp);

        final EditText etPin = makeInput(act, "PIN de 4 dígitos (ex: 4821)", InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(act, 9);
        card.addView(etPin, plp);

        final TextView tvErr = new TextView(act);
        tvErr.setTextColor(Color.parseColor("#F87171"));
        tvErr.setTextSize(12f);
        tvErr.setPadding(0, dp(act, 8), 0, 0);
        tvErr.setVisibility(View.GONE);
        card.addView(tvErr);

        final TextView btnConnect = makePrimaryBtn(act, "Conectar e salvar TV");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 46));
        blp.topMargin = dp(act, 14);
        btnConnect.setOnClickListener(v -> {
            String nameVal = etName.getText() != null ? etName.getText().toString().trim() : "";
            String ipVal = etIp.getText() != null ? etIp.getText().toString().trim() : "";
            String pinVal = etPin.getText() != null ? etPin.getText().toString().trim() : "";
            tvErr.setVisibility(View.GONE);
            btnConnect.setEnabled(false);
            btnConnect.setText("Conectando...");
            LocalTvClient.testAndSave(act, nameVal, ipVal, pinVal, (ok, msg) -> {
                if (act.isFinishing()) return;
                btnConnect.setEnabled(true);
                btnConnect.setText("Conectar e salvar TV");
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
