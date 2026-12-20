package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Conectar TV (Wi-Fi Local multi-TV — R$ 0, zero nuvem, zero polling):
 * - Suporta 1 ou várias TVs salvas com apelido (ex.: Sala, Quarto).
 * - Visual nativo OLED (#111217 sólido com cantos arredondados, alça superior e foco dourado).
 */
public class TvRemoteSheetHelper {

    private static final int C_SHEET = Color.parseColor("#111217");
    private static final int C_INPUT = Color.parseColor("#181A22");
    private static final int C_ELEV = Color.parseColor("#1A1C24");
    private static final int C_STROKE = Color.parseColor("#1FFFFFFF");
    private static final int C_GOLD = Color.parseColor("#E5B853");
    private static final int C_TEXT = Color.parseColor("#FFFFFF");
    private static final int C_MUTED = Color.parseColor("#9BA5B8");
    private static final int C_DIM = Color.parseColor("#646D80");
    private static final int C_OK = Color.parseColor("#34D399");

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
        final Dialog dlg = makeBottomSheetDialog(act);
        LinearLayout panel = makeSheetPanel(act);
        panel.addView(makeEyebrow(act, "ESCOLHER TV  ·  WI-FI LOCAL"));

        TextView tvTitle = makeSheetTitle(act, "Em qual TV deseja assistir?");
        panel.addView(tvTitle);

        String activeIp = LocalTvClient.getSavedIp(act);
        for (final LocalTvClient.TvDevice dev : list) {
            boolean isAct = dev.ip.equals(activeIp);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12));
            row.setBackground(rippleBg(act,
                    isAct ? Color.parseColor("#1AE5B853") : C_INPUT,
                    14,
                    isAct ? C_GOLD : C_STROKE,
                    1,
                    Color.parseColor("#24FFFFFF")));

            TextView n = new TextView(act);
            n.setText(dev.name + (isAct ? "  ·  Ativa" : ""));
            n.setTextColor(isAct ? C_GOLD : C_TEXT);
            n.setTextSize(14.5f);
            n.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            row.addView(n);

            TextView sub = new TextView(act);
            sub.setText(dev.ip + "  ·  PIN " + dev.pin);
            sub.setTextColor(C_MUTED);
            sub.setTextSize(12f);
            sub.setPadding(0, dp(act, 2), 0, 0);
            row.addView(sub);

            row.setOnClickListener(v -> {
                dlg.dismiss();
                LocalTvClient.selectActive(act, dev);
                dispatchNow(act, title, url, type, grp, logo, seriesName, cb);
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(act, 8);
            panel.addView(row, rlp);
        }

        TextView btnAdd = makeTextAction(act, "+ Adicionar outra TV", C_GOLD);
        btnAdd.setOnClickListener(v -> {
            dlg.dismiss();
            showSetupDialog(act, () -> dispatchNow(act, title, url, type, grp, logo, seriesName, cb));
        });
        panel.addView(btnAdd);

        TextView btnCancel = makeTextAction(act, "Cancelar", C_MUTED);
        btnCancel.setOnClickListener(v -> dlg.dismiss());
        panel.addView(btnCancel);

        showAsBottomSheet(act, dlg, panel);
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
        final Dialog dlg = makeBottomSheetDialog(act);
        LinearLayout panel = makeSheetPanel(act);

        final String ip = LocalTvClient.getSavedIp(act);
        final String pin = LocalTvClient.getSavedPin(act);
        final String name = LocalTvClient.getSavedName(act);

        panel.addView(makeEyebrow(act, "CONECTAR TV  ·  WI-FI LOCAL"));
        panel.addView(makeSheetTitle(act, initialTitle != null && !initialTitle.isEmpty() ? initialTitle : name));

        TextView tvStatus = new TextView(act);
        tvStatus.setText("●  " + (justConnected ? "Conectada agora  ·  " : "Conectada  ·  ") + ip + "  ·  PIN " + pin);
        tvStatus.setTextColor(C_OK);
        tvStatus.setTextSize(12.5f);
        tvStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvStatus.setPadding(0, 0, 0, dp(act, 16));
        panel.addView(tvStatus);

        LinearLayout row1 = new LinearLayout(act);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        addControlBtn(act, row1, "Play / Pausa", true, v -> sendLocalCmd(act, "toggle_pause", 0L));
        addControlBtn(act, row1, "Fechar vídeo", false, v -> sendLocalCmd(act, "stop", 0L));
        panel.addView(row1);

        LinearLayout row2 = new LinearLayout(act);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = dp(act, 8);
        addControlBtn(act, row2, "-15s", false, v -> sendLocalCmd(act, "seek_rel", -15000L));
        addControlBtn(act, row2, "+15s", false, v -> sendLocalCmd(act, "seek_rel", 15000L));
        panel.addView(row2, r2lp);

        List<LocalTvClient.TvDevice> saved = LocalTvClient.getSavedDevices(act);
        if (saved.size() > 1) {
            TextView lblSw = new TextView(act);
            lblSw.setText("TROCAR TV SALVA");
            lblSw.setTextColor(C_DIM);
            lblSw.setTextSize(10.5f);
            lblSw.setLetterSpacing(0.08f);
            lblSw.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            lblSw.setPadding(0, dp(act, 16), 0, dp(act, 8));
            panel.addView(lblSw);

            for (final LocalTvClient.TvDevice dev : saved) {
                if (dev.ip.equals(ip)) continue;
                TextView chip = new TextView(act);
                chip.setText("Mudar para " + dev.name + " (" + dev.ip + ")");
                chip.setTextColor(C_GOLD);
                chip.setTextSize(13f);
                chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                chip.setPadding(dp(act, 14), dp(act, 11), dp(act, 14), dp(act, 11));
                chip.setBackground(rippleBg(act, C_INPUT, 12, C_STROKE, 1, Color.parseColor("#24FFFFFF")));
                chip.setOnClickListener(v -> {
                    LocalTvClient.selectActive(act, dev);
                    dlg.dismiss();
                    show(act, "", false);
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.bottomMargin = dp(act, 6);
                panel.addView(chip, clp);
            }
        }

        LinearLayout foot = new LinearLayout(act);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(act, 14);
        addControlBtn(act, foot, "+ Adicionar TV", false, v -> {
            dlg.dismiss();
            showSetupDialog(act, null);
        });
        addControlBtn(act, foot, "Remover esta", false, v -> {
            LocalTvClient.removeDevice(act, ip);
            dlg.dismiss();
            Toast.makeText(act, name + " removida.", Toast.LENGTH_SHORT).show();
        });
        panel.addView(foot, flp);

        TextView btnClose = makeTextAction(act, "Fechar", C_MUTED);
        btnClose.setOnClickListener(v -> dlg.dismiss());
        panel.addView(btnClose);

        showAsBottomSheet(act, dlg, panel);
    }

    private static void showSetupDialog(final Activity act, final Runnable onConnected) {
        final Dialog dlg = makeBottomSheetDialog(act);
        LinearLayout panel = makeSheetPanel(act);

        panel.addView(makeEyebrow(act, "CONECTAR TV  ·  WI-FI LOCAL"));
        panel.addView(makeSheetTitle(act, "Adicionar TV na rede local"));

        TextView tvDesc = new TextView(act);
        tvDesc.setText("Na sua TV, abra \"Conectar Celular\" e informe abaixo o apelido (opcional), o IP e o PIN de 4 dígitos exibidos na tela.");
        tvDesc.setTextColor(C_MUTED);
        tvDesc.setTextSize(13f);
        tvDesc.setLineSpacing(dp(act, 2), 1f);
        tvDesc.setPadding(0, 0, 0, dp(act, 16));
        panel.addView(tvDesc);

        final EditText etName = makeInput(act, "Apelido (ex: TV da Sala, Quarto)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        panel.addView(etName);

        final EditText etIp = makeInput(act, "IP da TV (ex: 192.168.0.15)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(act, 10);
        panel.addView(etIp, ilp);

        final EditText etPin = makeInput(act, "PIN de 4 dígitos (ex: 4821)", InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(act, 10);
        panel.addView(etPin, plp);

        final TextView tvErr = new TextView(act);
        tvErr.setTextColor(Color.parseColor("#F87171"));
        tvErr.setTextSize(12.5f);
        tvErr.setPadding(0, dp(act, 10), 0, 0);
        tvErr.setVisibility(View.GONE);
        panel.addView(tvErr);

        final TextView btnConnect = makePrimaryBtn(act, "Conectar e salvar TV");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 48));
        blp.topMargin = dp(act, 16);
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
        panel.addView(btnConnect, blp);

        TextView btnCancel = makeTextAction(act, "Cancelar", C_MUTED);
        btnCancel.setOnClickListener(v -> dlg.dismiss());
        panel.addView(btnCancel);

        showAsBottomSheet(act, dlg, panel);
    }

    private static void sendLocalCmd(Activity act, String op, long deltaMs) {
        LocalTvClient.sendCmd(act, op, deltaMs, (ok, msg) -> {
            if (!act.isFinishing()) Toast.makeText(act, msg, Toast.LENGTH_SHORT).show();
        });
    }

    private static Dialog makeBottomSheetDialog(Activity act) {
        Dialog dlg = new Dialog(act, android.R.style.Theme_Translucent_NoTitleBar);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dlg;
    }

    private static LinearLayout makeSheetPanel(Activity act) {
        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(C_SHEET);
        bg.setCornerRadii(new float[]{dp(act, 24), dp(act, 24), dp(act, 24), dp(act, 24), 0, 0, 0, 0});
        bg.setStroke(dp(act, 1), C_STROKE);
        bg.setDither(true);
        panel.setBackground(bg);
        panel.setPadding(dp(act, 22), dp(act, 12), dp(act, 22), dp(act, 24));
        panel.setClickable(true);

        View handle = new View(act);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(Color.parseColor("#38FFFFFF"));
        hBg.setCornerRadius(dp(act, 99));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(act, 40), dp(act, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(act, 16);
        panel.addView(handle, hlp);

        return panel;
    }

    private static void showAsBottomSheet(Activity act, final Dialog dlg, final LinearLayout panel) {
        FrameLayout backdrop = new FrameLayout(act);
        backdrop.setBackgroundColor(Color.parseColor("#CC000000"));
        backdrop.setOnClickListener(v -> dlg.dismiss());

        ScrollView sc = new ScrollView(act);
        sc.setVerticalScrollBarEnabled(false);
        sc.addView(panel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        backdrop.addView(sc, slp);
        dlg.setContentView(backdrop);

        if (dlg.getWindow() != null) {
            dlg.getWindow().setFormat(PixelFormat.RGBA_8888);
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        panel.setTranslationY(dp(act, 260));
        if (act.isFinishing() || act.isDestroyed()) return;
        try { dlg.show(); } catch (Throwable ignored) { return; }
        panel.animate().translationY(0f).setDuration(220).setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    private static TextView makeEyebrow(Activity act, String text) {
        TextView k = new TextView(act);
        k.setText(text);
        k.setTextColor(C_GOLD);
        k.setTextSize(10.5f);
        k.setLetterSpacing(0.12f);
        k.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return k;
    }

    private static TextView makeSheetTitle(Activity act, String text) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextColor(C_TEXT);
        tv.setTextSize(20f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setMaxLines(2);
        tv.setPadding(0, dp(act, 6), 0, dp(act, 8));
        return tv;
    }

    private static EditText makeInput(final Activity act, String hint, int inputType) {
        final EditText et = new EditText(act);
        et.setHint(hint);
        et.setHintTextColor(C_DIM);
        et.setTextColor(C_TEXT);
        et.setTextSize(14.5f);
        et.setSingleLine(true);
        et.setInputType(inputType);
        et.setPadding(dp(act, 14), dp(act, 13), dp(act, 14), dp(act, 13));
        et.setBackground(roundBg(act, C_INPUT, 12, C_STROKE, 1));
        et.setOnFocusChangeListener((v, hasFocus) ->
                et.setBackground(roundBg(act, C_INPUT, 12, hasFocus ? C_GOLD : C_STROKE, 1)));
        return et;
    }

    private static TextView makePrimaryBtn(Activity act, String text) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextColor(Color.BLACK);
        b.setTextSize(14.5f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setBackground(rippleBg(act, C_GOLD, 12, 0, 0, Color.parseColor("#33000000")));
        return b;
    }

    private static void addControlBtn(Activity act, LinearLayout row, String label, boolean gold, View.OnClickListener onClick) {
        TextView b = new TextView(act);
        b.setText(label);
        b.setTextColor(gold ? Color.BLACK : C_TEXT);
        b.setTextSize(13f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(act, 10), dp(act, 13), dp(act, 10), dp(act, 13));
        b.setBackground(rippleBg(act,
                gold ? C_GOLD : C_ELEV,
                12,
                gold ? 0 : C_STROKE,
                gold ? 0 : 1,
                gold ? Color.parseColor("#33000000") : Color.parseColor("#24FFFFFF")));
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(act, 8);
        row.addView(b, lp);
    }

    private static TextView makeTextAction(Activity act, String text, int color) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(act, 14), 0, dp(act, 4));
        return tv;
    }

    private static GradientDrawable roundBg(Activity act, int fill, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(act, radiusDp));
        if (strokeDp > 0 && strokeColor != 0) g.setStroke(dp(act, strokeDp), strokeColor);
        g.setDither(true);
        return g;
    }

    private static RippleDrawable rippleBg(Activity act, int fill, int radiusDp, int strokeColor, int strokeDp, int ripple) {
        GradientDrawable content = roundBg(act, fill, radiusDp, strokeColor, strokeDp);
        GradientDrawable mask = roundBg(act, Color.WHITE, radiusDp, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(ripple), content, mask);
    }

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
