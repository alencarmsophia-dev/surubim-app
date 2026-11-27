package app.surubim.player;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import android.app.Dialog;
import android.view.Window;
import android.view.WindowManager;

import org.json.JSONObject;

import java.util.Locale;

/**
 * Controle Remoto Cinema da TV (v2.23):
 * - Controla a Fire TV ou LG webOS vinculada sem abrir segunda conexão de vídeo
 * - Mostra estado ao vivo (Reproduzindo/Pausado), barra de minutagem e botão "Ir para este minuto"
 * - Só consulta /api/sync?action=tv_status enquanto o painel estiver aberto na tela
 */
public class TvRemoteSheetHelper {

    public static void show(final Activity act, final String initialTitle) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final float d = act.getResources().getDisplayMetrics().density;
        final Handler handler = new Handler(Looper.getMainLooper());

        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(d, 20), dp(d, 14), dp(d, 20), dp(d, 26));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#0C111B"));
        bg.setCornerRadii(new float[]{dp(d, 22), dp(d, 22), dp(d, 22), dp(d, 22), 0, 0, 0, 0});
        bg.setStroke(dp(d, 1), Color.parseColor("#1FFFFFFF"));
        root.setBackground(bg);

        // Handle
        View handle = new View(act);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(Color.parseColor("#33FFFFFF"));
        hbg.setCornerRadius(dp(d, 4));
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(d, 38), dp(d, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(d, 14);
        root.addView(handle, hlp);

        // Status badge + Title
        final TextView tvStatus = new TextView(act);
        String linked = CloudSyncHelper.getLinkedTvCode(act);
        tvStatus.setText(linked.isEmpty() ? "CONTROLE DA TV  ·  CONECTANDO" : ("TV VINCULADA (" + linked + ")  ·  CONECTANDO"));
        tvStatus.setTextColor(Color.parseColor("#D9A441"));
        tvStatus.setTextSize(10.5f);
        tvStatus.setTypeface(Typeface.DEFAULT_BOLD);
        tvStatus.setLetterSpacing(0.12f);
        root.addView(tvStatus);

        final TextView tvTitle = new TextView(act);
        tvTitle.setText((initialTitle != null && !initialTitle.isEmpty()) ? initialTitle : "Aguardando reprodução na TV...");
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setMaxLines(2);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(d, 4);
        tlp.bottomMargin = dp(d, 16);
        root.addView(tvTitle, tlp);

        // Preview time pill + SeekBar
        final TextView tvTime = new TextView(act);
        tvTime.setText("00:00 / 00:00");
        tvTime.setTextColor(Color.parseColor("#C4CDDE"));
        tvTime.setTextSize(13f);
        tvTime.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvTime.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(tvTime);

        final SeekBar seekBar = new SeekBar(act);
        seekBar.setMax(100);
        seekBar.setProgress(0);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(d, 8);
        slp.bottomMargin = dp(d, 10);
        root.addView(seekBar, slp);

        // Gold "Confirmar minuto" button (shown when user scrubs to a target minute!)
        final TextView btnGoMinute = makePill(act, d, "Ir para este minuto", true);
        btnGoMinute.setVisibility(View.GONE);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 44));
        glp.bottomMargin = dp(d, 14);
        root.addView(btnGoMinute, glp);

        // Transport Controls Row: -15s | Pausar/Continuar | +15s
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        final TextView btnRew = makePill(act, d, "-15s", false);
        final TextView btnPlay = makePill(act, d, "Pausar", true);
        final TextView btnFwd = makePill(act, d, "+15s", false);

        LinearLayout.LayoutParams lpSide = new LinearLayout.LayoutParams(0, dp(d, 46), 1f);
        LinearLayout.LayoutParams lpMid = new LinearLayout.LayoutParams(0, dp(d, 46), 1.4f);
        lpMid.leftMargin = dp(d, 10);
        lpMid.rightMargin = dp(d, 10);
        row.addView(btnRew, lpSide);
        row.addView(btnPlay, lpMid);
        row.addView(btnFwd, lpSide);
        root.addView(row);

        // Stop on TV button
        final TextView btnStop = makePill(act, d, "Encerrar reprodução na TV", false);
        btnStop.setTextColor(Color.parseColor("#F0766E"));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 42));
        stlp.topMargin = dp(d, 12);
        root.addView(btnStop, stlp);

        // State holders
        final long[] state = {0L, 0L, 0L}; // [0]=posMs, [1]=durMs, [2]=pendingTargetMs (-1 if none)
        state[2] = -1L;
        final boolean[] flags = {false, true, false}; // [0]=playing, [1]=paused, [2]=dragging

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && state[1] > 0) {
                    long targetMs = progress * 1000L;
                    state[2] = targetMs;
                    tvTime.setText("Prévia: " + fmtTime(targetMs) + " / " + fmtTime(state[1]));
                    tvTime.setTextColor(Color.parseColor("#D9A441"));
                    btnGoMinute.setText("Ir para " + fmtTime(targetMs) + " na TV");
                    btnGoMinute.setVisibility(View.VISIBLE);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { flags[2] = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) { flags[2] = false; }
        });

        btnGoMinute.setOnClickListener(v -> {
            if (state[2] < 0) return;
            final long target = state[2];
            state[0] = target;
            state[2] = -1L;
            btnGoMinute.setVisibility(View.GONE);
            tvTime.setTextColor(Color.parseColor("#C4CDDE"));
            tvTime.setText(fmtTime(target) + " / " + fmtTime(state[1]));
            CloudSyncHelper.sendTvControlAsync(act, "seek", target, 0L, (ok, msg) ->
                    Toast.makeText(act, ok ? ("TV indo para " + fmtTime(target)) : msg, Toast.LENGTH_SHORT).show());
        });

        btnPlay.setOnClickListener(v -> {
            flags[1] = !flags[1];
            btnPlay.setText(flags[1] ? "Continuar" : "Pausar");
            CloudSyncHelper.sendTvControlAsync(act, "toggle_pause", 0L, 0L, (ok, msg) -> {
                if (!ok) Toast.makeText(act, msg, Toast.LENGTH_SHORT).show();
            });
        });

        btnRew.setOnClickListener(v -> {
            state[0] = Math.max(0L, state[0] - 15000L);
            if (state[1] > 0) {
                seekBar.setProgress((int) (state[0] / 1000L));
                tvTime.setText(fmtTime(state[0]) + " / " + fmtTime(state[1]));
            }
            CloudSyncHelper.sendTvControlAsync(act, "seek_rel", 0L, -15000L, null);
        });

        btnFwd.setOnClickListener(v -> {
            state[0] = state[1] > 0 ? Math.min(state[1], state[0] + 15000L) : (state[0] + 15000L);
            if (state[1] > 0) {
                seekBar.setProgress((int) (state[0] / 1000L));
                tvTime.setText(fmtTime(state[0]) + " / " + fmtTime(state[1]));
            }
            CloudSyncHelper.sendTvControlAsync(act, "seek_rel", 0L, 15000L, null);
        });

        btnStop.setOnClickListener(v -> {
            CloudSyncHelper.sendTvControlAsync(act, "stop", 0L, 0L, (ok, msg) ->
                    Toast.makeText(act, ok ? "Reprodução encerrada na TV" : msg, Toast.LENGTH_SHORT).show());
            dlg.dismiss();
        });

        // Local 1s smooth clock tick (zero network cost!)
        final Runnable localTick = new Runnable() {
            @Override
            public void run() {
                if (!dlg.isShowing()) return;
                if (flags[0] && !flags[1] && !flags[2] && state[2] < 0 && state[1] > 0) {
                    state[0] = Math.min(state[1], state[0] + 1000L);
                    seekBar.setProgress((int) (state[0] / 1000L));
                    tvTime.setText(fmtTime(state[0]) + " / " + fmtTime(state[1]));
                }
                handler.postDelayed(this, 1000L);
            }
        };

        // Lightweight status poll every 6s ONLY while sheet is open
        final Runnable statusPoll = new Runnable() {
            @Override
            public void run() {
                if (!dlg.isShowing()) return;
                CloudSyncHelper.fetchTvStatusAsync(act, st -> {
                    if (!dlg.isShowing()) return;
                    if (st != null && st.optBoolean("playing", false)) {
                        flags[0] = true;
                        flags[1] = st.optBoolean("paused", false);
                        String ttl = st.optString("title", "");
                        if (!ttl.isEmpty()) tvTitle.setText(ttl);
                        tvStatus.setText(flags[1] ? "PAUSADO NA TV" : "REPRODUZINDO NA TV");
                        btnPlay.setText(flags[1] ? "Continuar" : "Pausar");
                        long dur = st.optLong("dur_ms", 0L);
                        long pos = st.optLong("pos_ms", 0L);
                        long age = Math.max(0L, System.currentTimeMillis() - st.optLong("ts", System.currentTimeMillis()));
                        if (!flags[1] && dur > 0) pos = Math.min(dur, pos + age);
                        state[1] = dur;
                        if (!flags[2] && state[2] < 0) {
                            state[0] = pos;
                            if (dur > 0) {
                                seekBar.setEnabled(true);
                                seekBar.setMax((int) Math.max(1L, dur / 1000L));
                                seekBar.setProgress((int) Math.max(0L, pos / 1000L));
                                tvTime.setText(fmtTime(pos) + " / " + fmtTime(dur));
                            } else {
                                seekBar.setEnabled(false);
                                tvTime.setText("AO VIVO NA TV");
                            }
                        }
                    } else {
                        flags[0] = false;
                        tvStatus.setText("AGUARDANDO VÍDEO NA TV");
                    }
                });
                handler.postDelayed(this, 6000L);
            }
        };

        dlg.setOnDismissListener(d1 -> {
            handler.removeCallbacks(localTick);
            handler.removeCallbacks(statusPoll);
        });
        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            dlg.getWindow().setGravity(Gravity.BOTTOM);
        }
        dlg.show();
        handler.post(statusPoll);
        handler.postDelayed(localTick, 1000L);
    }

    private static TextView makePill(Activity act, float d, String text, boolean gold) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(gold ? Color.parseColor("#120E08") : Color.parseColor("#E6ECF6"));
        GradientDrawable g = new GradientDrawable();
        g.setColor(gold ? Color.parseColor("#D9A441") : Color.parseColor("#141B2B"));
        g.setCornerRadius(dp(d, 12));
        if (!gold) g.setStroke(dp(d, 1), Color.parseColor("#1FFFFFFF"));
        tv.setBackground(g);
        return tv;
    }

    private static int dp(float d, int v) { return Math.round(v * d); }

    private static String fmtTime(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long h = sec / 3600L;
        long m = (sec % 3600L) / 60L;
        long s = sec % 60L;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }
}
