package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Conexão TV unificada (v2.25):
 * 1) autoLinkFromDeepLink(act, code): vincula automaticamente ao escanear o QR Code da TV (surubim://vincular?code=XXXXXX)
 * 2) showHub(act): vinculação guiada por código de 6 dígitos -> Mini-Tutorial visual pós-conexão + Controle da TV
 * 3) showSendPreview(act, ...): prévia de minutagem ANTES de enviar para a TV + botão "Enviar e iniciar na TV"
 * 4) show(act, title, justConnected): controle remoto ao vivo + mini-tutorial claro para o usuário nunca ficar perdido
 * Usa apenas android.app.Dialog nativo (zero dependência Material, zero segunda conexão de vídeo).
 */
public class TvRemoteSheetHelper {

    public static void autoLinkFromDeepLink(final Activity act, final String rawCode) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final String code = rawCode == null ? "" : rawCode.replaceAll("[^0-9A-Za-z]", "").toUpperCase();
        if (code.isEmpty()) {
            showHub(act);
            return;
        }
        Toast.makeText(act, "Conectando à TV (" + code + ")...", Toast.LENGTH_SHORT).show();
        CloudSyncHelper.verifyTvCodeAsync(act, code, (ok, msg) -> {
            if (act.isFinishing() || act.isDestroyed()) return;
            Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
            if (ok) {
                show(act, null, true);
            } else {
                showLinkSetup(act, code);
            }
        });
    }

    public static void showHub(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        String linked = CloudSyncHelper.getLinkedTvCode(act);
        if (linked.isEmpty()) showLinkSetup(act, "");
        else show(act, null, false);
    }

    private static void showLinkSetup(final Activity act, final String prefillCode) {
        final float d = act.getResources().getDisplayMetrics().density;
        final Dialog dlg = makeBottomDialog(act);
        LinearLayout root = makeRoot(act, d);

        root.addView(makeEyebrow(act, "CONEXÃO TV  ·  PASSO 1 DE 2"));
        root.addView(makeTitle(act, d, "Conectar seu celular à TV"));

        TextView desc = new TextView(act);
        desc.setText("Na Fire TV ou TV LG, abra o Surubim e toque em \"Conectar Celular\" no topo da tela inicial. Você pode escanear o QR Code com a câmera ou digitar o código de 6 dígitos abaixo:");
        desc.setTextColor(Color.parseColor("#9BA5B8"));
        desc.setTextSize(13.5f);
        desc.setLineSpacing(dp(d, 3), 1f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.bottomMargin = dp(d, 16);
        root.addView(desc, dlp);

        final EditText inp = new EditText(act);
        inp.setHint("Digite o código de 6 dígitos (ex: 482910)");
        inp.setHintTextColor(Color.parseColor("#6E788E"));
        inp.setTextColor(Color.WHITE);
        inp.setTextSize(17f);
        inp.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        inp.setGravity(Gravity.CENTER);
        inp.setInputType(InputType.TYPE_CLASS_NUMBER);
        inp.setSingleLine(true);
        if (prefillCode != null && !prefillCode.isEmpty()) {
            inp.setText(prefillCode);
            inp.setSelection(prefillCode.length());
        }
        GradientDrawable ibg = new GradientDrawable();
        ibg.setColor(Color.parseColor("#111726"));
        ibg.setCornerRadius(dp(d, 12));
        ibg.setStroke(dp(d, 1), Color.parseColor("#33FFFFFF"));
        inp.setBackground(ibg);
        inp.setPadding(dp(d, 16), dp(d, 14), dp(d, 16), dp(d, 14));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.bottomMargin = dp(d, 14);
        root.addView(inp, ilp);

        final TextView btnConnect = makePill(act, d, "Conectar à TV", true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 48));
        clp.bottomMargin = dp(d, 10);
        root.addView(btnConnect, clp);

        TextView btnCancel = makePill(act, d, "Agora não", false);
        root.addView(btnCancel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 42)));

        btnCancel.setOnClickListener(v -> dlg.dismiss());
        btnConnect.setOnClickListener(v -> {
            String code = inp.getText().toString().trim();
            btnConnect.setText("Verificando código...");
            btnConnect.setEnabled(false);
            CloudSyncHelper.verifyTvCodeAsync(act, code, (ok, msg) -> {
                Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
                if (ok) {
                    dlg.dismiss();
                    show(act, null, true);
                } else {
                    btnConnect.setText("Conectar à TV");
                    btnConnect.setEnabled(true);
                }
            });
        });

        attachAndShow(dlg, root);
    }

    /**
     * Prévia de minutagem ANTES de mandar o filme ou episódio para a TV:
     * O usuário escolhe o minuto inicial desejado e confirma em "Enviar e iniciar na TV".
     */
    public static void showSendPreview(final Activity act, final String title, final String url, final int type,
                                       final String grp, final String logo, final String seriesName,
                                       final CloudSyncHelper.CastCallback cb) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final float d = act.getResources().getDisplayMetrics().density;
        final Dialog dlg = makeBottomDialog(act);
        LinearLayout root = makeRoot(act, d);

        String linked = CloudSyncHelper.getLinkedTvCode(act);
        root.addView(makeEyebrow(act, linked.isEmpty() ? "ENVIAR PARA A TV" : ("ENVIAR PARA TV CONECTADA  ·  " + linked)));
        root.addView(makeTitle(act, d, (title != null && !title.isEmpty()) ? title : "Enviar vídeo"));

        long savedMs = 0L;
        try {
            long p = CatalogDb.get(act).getProgress(url);
            if (p > 5000L) savedMs = p;
        } catch (Exception ignored) {}
        final long maxMs = Math.max(savedMs + 30 * 60000L, (type == 2) ? (60L * 60000L) : (150L * 60000L));
        final long[] chosenMs = { savedMs };

        TextView sub = new TextView(act);
        sub.setText("Escolha o minuto em que o vídeo deve iniciar na TV e confirme abaixo.");
        sub.setTextColor(Color.parseColor("#9BA5B8"));
        sub.setTextSize(13f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.bottomMargin = dp(d, 14);
        root.addView(sub, subLp);

        final TextView tvChosen = new TextView(act);
        tvChosen.setText(chosenMs[0] > 0 ? ("Iniciar na TV em " + fmtTime(chosenMs[0])) : "Iniciar do começo (00:00)");
        tvChosen.setTextColor(Color.parseColor("#D9A441"));
        tvChosen.setTextSize(15f);
        tvChosen.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvChosen.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(tvChosen);

        final SeekBar sb = new SeekBar(act);
        sb.setMax((int) (maxMs / 1000L));
        sb.setProgress((int) (chosenMs[0] / 1000L));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(d, 8);
        slp.bottomMargin = dp(d, 10);
        root.addView(sb, slp);

        LinearLayout chips = new LinearLayout(act);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        String[] chipLabels = {"00:00", "+15m", "+30m", "+1h"};
        long[] chipDeltas = {0L, 15 * 60000L, 30 * 60000L, 60 * 60000L};
        for (int i = 0; i < chipLabels.length; i++) {
            final int idx = i;
            TextView ch = makePill(act, d, chipLabels[i], false);
            ch.setTextSize(12f);
            ch.setOnClickListener(v -> {
                if (idx == 0) chosenMs[0] = 0L;
                else chosenMs[0] = Math.min(maxMs, chosenMs[0] + chipDeltas[idx]);
                sb.setProgress((int) (chosenMs[0] / 1000L));
                tvChosen.setText(chosenMs[0] > 0 ? ("Iniciar na TV em " + fmtTime(chosenMs[0])) : "Iniciar do começo (00:00)");
            });
            LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(0, dp(d, 36), 1f);
            if (i > 0) chLp.leftMargin = dp(d, 8);
            chips.addView(ch, chLp);
        }
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipsLp.bottomMargin = dp(d, 16);
        root.addView(chips, chipsLp);

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    chosenMs[0] = progress * 1000L;
                    tvChosen.setText(chosenMs[0] > 0 ? ("Iniciar na TV em " + fmtTime(chosenMs[0])) : "Iniciar do começo (00:00)");
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        final TextView btnSend = makePill(act, d, "Enviar e iniciar na TV", true);
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 48));
        sendLp.bottomMargin = dp(d, 10);
        root.addView(btnSend, sendLp);

        TextView btnCancel = makePill(act, d, "Cancelar", false);
        root.addView(btnCancel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 42)));

        btnCancel.setOnClickListener(v -> dlg.dismiss());
        btnSend.setOnClickListener(v -> {
            dlg.dismiss();
            CloudSyncHelper.dispatchCastNowAsync(act, title, url, type, grp, logo, seriesName, chosenMs[0], cb);
        });

        attachAndShow(dlg, root);
    }

    public static void show(final Activity act, final String initialTitle) {
        show(act, initialTitle, false);
    }

    public static void show(final Activity act, final String initialTitle, final boolean justConnected) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final float d = act.getResources().getDisplayMetrics().density;
        final Handler handler = new Handler(Looper.getMainLooper());
        final Dialog dlg = makeBottomDialog(act);
        LinearLayout root = makeRoot(act, d);

        // Header row: status badge + "Trocar TV" pill
        LinearLayout topRow = new LinearLayout(act);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        final String linked = CloudSyncHelper.getLinkedTvCode(act);
        final TextView tvStatus = makeEyebrow(act, linked.isEmpty() ? "CONEXÃO TV  ·  MESMA CONTA" : ("TV CONECTADA  ·  CÓDIGO " + linked));
        topRow.addView(tvStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnSwitch = makePill(act, d, linked.isEmpty() ? "Vincular código" : "Trocar TV", false);
        btnSwitch.setTextSize(11.5f);
        btnSwitch.setPadding(dp(d, 12), 0, dp(d, 12), 0);
        btnSwitch.setOnClickListener(v -> {
            dlg.dismiss();
            if (linked.isEmpty()) {
                showLinkSetup(act, "");
            } else {
                new androidx.appcompat.app.AlertDialog.Builder(act)
                        .setTitle("TV conectada (" + linked + ")")
                        .setMessage("Deseja trocar o código da TV ou desvincular este celular?")
                        .setPositiveButton("Trocar código", (d1, w1) -> showLinkSetup(act, ""))
                        .setNeutralButton("Desvincular", (d1, w1) -> {
                            CloudSyncHelper.setLinkedTvCode(act, "");
                            Toast.makeText(act, "TV desvinculada", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("Cancelar", null)
                        .show();
            }
        });
        topRow.addView(btnSwitch, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30)));
        root.addView(topRow);

        String defaultHeading = justConnected ? "TV conectada com sucesso" : "Pronto para transmitir para a TV";
        final TextView tvTitle = makeTitle(act, d, (initialTitle != null && !initialTitle.isEmpty()) ? initialTitle : defaultHeading);
        root.addView(tvTitle);

        // Mini-Tutorial visual pós-conexão (3 passos claros + botão dourado para escolher conteúdo)
        final LinearLayout tutorialCard = new LinearLayout(act);
        tutorialCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setColor(Color.parseColor("#0A0F1A"));
        tbg.setCornerRadius(dp(d, 14));
        tbg.setStroke(dp(d, 1), Color.parseColor("#2A354B"));
        tutorialCard.setBackground(tbg);
        tutorialCard.setPadding(dp(d, 14), dp(d, 14), dp(d, 14), dp(d, 14));

        TextView tutHead = new TextView(act);
        tutHead.setText("Como transmitir agora");
        tutHead.setTextColor(Color.parseColor("#E8BE68"));
        tutHead.setTextSize(12.5f);
        tutHead.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams thLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        thLp.bottomMargin = dp(d, 10);
        tutorialCard.addView(tutHead, thLp);

        tutorialCard.addView(makeStepRow(act, d, "1", "Escolha um filme, série ou canal", "Navegue pelo catálogo do app normalmente."));
        tutorialCard.addView(makeStepRow(act, d, "2", "Toque na opção Transmitir para a TV", "Escolha o minuto inicial e confirme para abrir na TV."));
        tutorialCard.addView(makeStepRow(act, d, "3", "Controle tudo por aqui", "Volte em Perfil → Conexão TV para pausar, avançar ou encerrar."));

        TextView btnPickNow = makePill(act, d, "Escolher filme ou série agora", true);
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 46));
        pickLp.topMargin = dp(d, 8);
        btnPickNow.setOnClickListener(v -> dlg.dismiss());
        tutorialCard.addView(btnPickNow, pickLp);

        LinearLayout.LayoutParams tutLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tutLp.bottomMargin = dp(d, 12);
        tutorialCard.setVisibility(initialTitle == null ? View.VISIBLE : View.GONE);
        root.addView(tutorialCard, tutLp);

        // Painel de controle ativo (aparece assim que algo estiver tocando na TV)
        final LinearLayout ctrlWrap = new LinearLayout(act);
        ctrlWrap.setOrientation(LinearLayout.VERTICAL);
        ctrlWrap.setVisibility(initialTitle != null ? View.VISIBLE : View.GONE);

        final TextView tvTime = new TextView(act);
        tvTime.setText("00:00 / 00:00");
        tvTime.setTextColor(Color.parseColor("#C4CDDE"));
        tvTime.setTextSize(13f);
        tvTime.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvTime.setGravity(Gravity.CENTER_HORIZONTAL);
        ctrlWrap.addView(tvTime);

        final SeekBar seekBar = new SeekBar(act);
        seekBar.setMax(100);
        seekBar.setProgress(0);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(d, 8);
        slp.bottomMargin = dp(d, 10);
        ctrlWrap.addView(seekBar, slp);

        final TextView btnGoMinute = makePill(act, d, "Ir para este minuto", true);
        btnGoMinute.setVisibility(View.GONE);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 44));
        glp.bottomMargin = dp(d, 14);
        ctrlWrap.addView(btnGoMinute, glp);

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
        ctrlWrap.addView(row);

        final TextView btnStop = makePill(act, d, "Encerrar reprodução na TV", false);
        btnStop.setTextColor(Color.parseColor("#F0766E"));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 42));
        stlp.topMargin = dp(d, 12);
        ctrlWrap.addView(btnStop, stlp);
        root.addView(ctrlWrap);

        final long[] state = {0L, 0L, -1L};
        final boolean[] flags = {false, true, false};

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

        final Runnable statusPoll = new Runnable() {
            @Override
            public void run() {
                if (!dlg.isShowing()) return;
                CloudSyncHelper.fetchTvStatusAsync(act, st -> {
                    if (!dlg.isShowing()) return;
                    if (st != null && st.optBoolean("playing", false)) {
                        flags[0] = true;
                        flags[1] = st.optBoolean("paused", false);
                        tutorialCard.setVisibility(View.GONE);
                        ctrlWrap.setVisibility(View.VISIBLE);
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
                        tutorialCard.setVisibility(View.VISIBLE);
                        ctrlWrap.setVisibility(initialTitle != null ? View.VISIBLE : View.GONE);
                    }
                });
                handler.postDelayed(this, 6000L);
            }
        };

        dlg.setOnDismissListener(d1 -> {
            handler.removeCallbacks(localTick);
            handler.removeCallbacks(statusPoll);
        });
        attachAndShow(dlg, root);
        handler.post(statusPoll);
        handler.postDelayed(localTick, 1000L);
    }

    private static LinearLayout makeStepRow(Activity act, float d, String num, String heading, String sub) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(d, 10);
        row.setLayoutParams(rlp);

        TextView badge = new TextView(act);
        badge.setText(num);
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(12f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(Color.parseColor("#120E08"));
        GradientDrawable bbg = new GradientDrawable();
        bbg.setColor(Color.parseColor("#D9A441"));
        bbg.setShape(GradientDrawable.OVAL);
        badge.setBackground(bbg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(d, 22), dp(d, 22));
        blp.topMargin = dp(d, 2);
        blp.rightMargin = dp(d, 10);
        row.addView(badge, blp);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tvH = new TextView(act);
        tvH.setText(heading);
        tvH.setTextColor(Color.parseColor("#F1F5FA"));
        tvH.setTextSize(13.5f);
        tvH.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        col.addView(tvH);

        TextView tvS = new TextView(act);
        tvS.setText(sub);
        tvS.setTextColor(Color.parseColor("#8F9AB0"));
        tvS.setTextSize(12.2f);
        col.addView(tvS);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private static Dialog makeBottomDialog(Activity act) {
        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dlg;
    }

    private static void attachAndShow(Dialog dlg, View root) {
        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            dlg.getWindow().setGravity(Gravity.BOTTOM);
        }
        dlg.show();
    }

    private static LinearLayout makeRoot(Activity act, float d) {
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(d, 20), dp(d, 14), dp(d, 20), dp(d, 26));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#0C111B"));
        bg.setCornerRadii(new float[]{dp(d, 22), dp(d, 22), dp(d, 22), dp(d, 22), 0, 0, 0, 0});
        bg.setStroke(dp(d, 1), Color.parseColor("#1FFFFFFF"));
        root.setBackground(bg);

        View handle = new View(act);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(Color.parseColor("#33FFFFFF"));
        hbg.setCornerRadius(dp(d, 4));
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(d, 38), dp(d, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(d, 14);
        root.addView(handle, hlp);
        return root;
    }

    private static TextView makeEyebrow(Activity act, String txt) {
        TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setTextColor(Color.parseColor("#D9A441"));
        tv.setTextSize(10.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLetterSpacing(0.12f);
        return tv;
    }

    private static TextView makeTitle(Activity act, float d, String txt) {
        TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setTextColor(Color.parseColor("#F8FAFC"));
        tv.setTextSize(18.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setMaxLines(2);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(d, 4);
        lp.bottomMargin = dp(d, 14);
        tv.setLayoutParams(lp);
        return tv;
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
