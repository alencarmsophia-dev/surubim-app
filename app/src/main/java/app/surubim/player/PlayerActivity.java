package app.surubim.player;

import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class PlayerActivity extends AppCompatActivity {
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");

    private ExoPlayer player;
    private PlayerView playerView;
    private LinearLayout topBar, bottomHud, seekRow, channelDrawer;
    private TextView tvTitle, tvTime, tvDrawerTitle;
    private ProgressBar pbBuffering;
    private SeekBar seekBar;
    private Button btnPlayPause, btnRew, btnFwd, btnChannels, btnPrevCh, btnAspect, btnNextEp, btnLock, btnUnlock;
    private RecyclerView rvDrawer;
    private DrawerAdapter drawerAdapter;

    private boolean hudVisible = false, screenLocked = false, userSeeking = false;
    private String currentUrl, currentTitle, currentGroup, currentLogo, seriesName;
    private String prevLiveUrl, prevLiveTitle, prevLiveLogo, prevLiveGroup;
    private int currentType, resizeModeIndex = 0, liveIndex = -1, epIndex = -1, retryCount = 0;
    private List<CatalogDb.Item> liveChannels, seriesEpisodes;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideHudTask = this::hideHud;
    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (hudVisible && player != null && currentType != 0 && !userSeeking) {
                long pos = Math.max(0, player.getCurrentPosition());
                long dur = Math.max(0, player.getDuration());
                if (dur > 0) {
                    seekBar.setMax((int) Math.min(Integer.MAX_VALUE, dur / 1000L));
                    seekBar.setProgress((int) Math.min(Integer.MAX_VALUE, pos / 1000L));
                    tvTime.setText(fmtTime(pos) + " / " + fmtTime(dur));
                }
            }
            if (hudVisible) handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();

        currentTitle = getIntent().getStringExtra("title");
        currentUrl = getIntent().getStringExtra("url");
        currentType = getIntent().getIntExtra("type", 1);
        currentGroup = getIntent().getStringExtra("group");
        currentLogo = getIntent().getStringExtra("logo");
        seriesName = getIntent().getStringExtra("series_name");

        if (currentType == 0) {
            SharedPreferences sp = ApiClient.prefs(this);
            String lastU = sp.getString("last_live_url", "");
            if (!lastU.isEmpty() && !lastU.equals(currentUrl)) {
                prevLiveUrl = lastU;
                prevLiveTitle = sp.getString("last_live_title", "");
                prevLiveLogo = sp.getString("last_live_logo", "");
                prevLiveGroup = sp.getString("last_live_group", currentGroup);
            }
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        playerView = new PlayerView(this);
        playerView.setKeepScreenOn(true);
        playerView.setUseController(false);
        playerView.setControllerAutoShow(false);
        root.addView(playerView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Área de toque para abrir/fechar controles
        View tapLayer = new View(this);
        tapLayer.setOnClickListener(v -> {
            if (screenLocked) {
                btnUnlock.setVisibility(View.VISIBLE);
                handler.removeCallbacks(hideHudTask);
                handler.postDelayed(() -> btnUnlock.setVisibility(View.GONE), 2500);
                return;
            }
            if (channelDrawer != null && channelDrawer.getVisibility() == View.VISIBLE) {
                channelDrawer.setVisibility(View.GONE);
                return;
            }
            if (hudVisible) hideHud(); else showHud();
        });
        root.addView(tapLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        pbBuffering = new ProgressBar(this);
        root.addView(pbBuffering, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Barra superior discreta (Voltar + Título + Cadeado)
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(18), dp(14), dp(18), dp(10));
        topBar.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#CC080A0F"), Color.TRANSPARENT}));
        topBar.setVisibility(View.GONE);

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_pill);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> finish());
        topBar.addView(btnBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

        tvTitle = new TextView(this);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(15);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setPadding(dp(12), 0, dp(12), 0);
        topBar.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnLock = makeHudBtn("Bloquear tela", false);
        btnLock.setOnClickListener(v -> {
            screenLocked = true;
            hideHud();
            Toast.makeText(this, "Tela bloqueada contra toques", Toast.LENGTH_SHORT).show();
        });
        topBar.addView(btnLock, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        root.addView(topBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Botão flutuante para desbloquear tela
        btnUnlock = makeHudBtn("Desbloquear tela", true);
        btnUnlock.setVisibility(View.GONE);
        btnUnlock.setOnClickListener(v -> {
            screenLocked = false;
            btnUnlock.setVisibility(View.GONE);
            showHud();
        });
        FrameLayout.LayoutParams ulp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ulp.bottomMargin = dp(24);
        root.addView(btnUnlock, ulp);

        // Barra inferior limpa (ZERO botões no meio do vídeo!)
        bottomHud = new LinearLayout(this);
        bottomHud.setOrientation(LinearLayout.VERTICAL);
        bottomHud.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.parseColor("#CC080A0F"), Color.parseColor("#F2080A0F")}));
        bottomHud.setPadding(dp(20), dp(22), dp(20), dp(14));
        bottomHud.setVisibility(View.GONE);

        seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        seekRow.setPadding(0, 0, 0, dp(8));

        seekBar = new SeekBar(this);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && player != null) tvTime.setText(fmtTime(progress * 1000L) + " / " + fmtTime(Math.max(0, player.getDuration())));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userSeeking = true; resetHudTimer(); }
            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                if (player != null) player.seekTo(sb.getProgress() * 1000L);
                resetHudTimer();
            }
        });
        seekRow.addView(seekBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvTime = new TextView(this);
        tvTime.setText("00:00 / 00:00");
        tvTime.setTextColor(Color.parseColor("#C8D0DF"));
        tvTime.setTextSize(12);
        tvTime.setTypeface(Typeface.MONOSPACE);
        tvTime.setPadding(dp(10), 0, 0, 0);
        seekRow.addView(tvTime);
        if (currentType == 0) seekRow.setVisibility(View.GONE);
        bottomHud.addView(seekRow);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        btnPlayPause = makeHudBtn("Pausar", true);
        btnPlayPause.setOnClickListener(v -> {
            if (player != null) { if (player.isPlaying()) player.pause(); else player.play(); updatePlayLabel(); }
            resetHudTimer();
        });
        btnRow.addView(btnPlayPause, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));

        if (currentType != 0) {
            btnRew = makeHudBtn("-15s", false);
            btnRew.setOnClickListener(v -> { seekRel(-15000); resetHudTimer(); });
            addMarginBtn(btnRow, btnRew);
            btnFwd = makeHudBtn("+15s", false);
            btnFwd.setOnClickListener(v -> { seekRel(15000); resetHudTimer(); });
            addMarginBtn(btnRow, btnFwd);
        } else {
            btnChannels = makeHudBtn("Canais", false);
            btnChannels.setOnClickListener(v -> openChannelDrawer());
            addMarginBtn(btnRow, btnChannels);
            btnPrevCh = makeHudBtn("Anterior", false);
            btnPrevCh.setVisibility(View.GONE);
            btnPrevCh.setOnClickListener(v -> { switchPrev(); resetHudTimer(); });
            addMarginBtn(btnRow, btnPrevCh);
        }

        btnRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        btnAspect = makeHudBtn("Tela: Ajustar", false);
        resizeModeIndex = ApiClient.prefs(this).getInt("pref_aspect", 0);
        applyAspect();
        btnAspect.setOnClickListener(v -> { resizeModeIndex = (resizeModeIndex + 1) % 3; applyAspect(); resetHudTimer(); });
        btnRow.addView(btnAspect, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));

        btnNextEp = makeHudBtn("Próximo ep.", true);
        btnNextEp.setVisibility(View.GONE);
        btnNextEp.setOnClickListener(v -> playNextEp());
        addMarginBtn(btnRow, btnNextEp);

        bottomHud.addView(btnRow);
        root.addView(bottomHud, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // Gaveta lateral de canais (Ao Vivo)
        if (currentType == 0) {
            channelDrawer = new LinearLayout(this);
            channelDrawer.setOrientation(LinearLayout.VERTICAL);
            channelDrawer.setBackgroundColor(Color.parseColor("#EC0B0F17"));
            channelDrawer.setPadding(dp(16), dp(18), dp(14), dp(16));
            channelDrawer.setVisibility(View.GONE);
            tvDrawerTitle = new TextView(this);
            tvDrawerTitle.setText(cleanGroup(currentGroup));
            tvDrawerTitle.setTextColor(Color.parseColor("#D9A441"));
            tvDrawerTitle.setTextSize(15);
            tvDrawerTitle.setTypeface(Typeface.DEFAULT_BOLD);
            channelDrawer.addView(tvDrawerTitle);
            rvDrawer = new RecyclerView(this);
            rvDrawer.setLayoutManager(new LinearLayoutManager(this));
            drawerAdapter = new DrawerAdapter();
            rvDrawer.setAdapter(drawerAdapter);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            rlp.topMargin = dp(10);
            channelDrawer.addView(rvDrawer, rlp);
            root.addView(channelDrawer, new FrameLayout.LayoutParams(
                    dp(280), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START));
        }

        setContentView(root);
        initPlayer();
        playUrl(currentTitle, currentUrl, currentLogo, currentGroup);

        if (currentType == 0) {
            new Thread(() -> {
                liveChannels = CatalogDb.get(this).getChannelsInGroup(currentGroup, 400);
                for (int i = 0; i < liveChannels.size(); i++) {
                    if (currentUrl != null && currentUrl.equals(liveChannels.get(i).url)) { liveIndex = i; break; }
                }
                runOnUiThread(() -> { if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged(); updateButtons(); });
            }).start();
        } else if (currentType == 2 && seriesName != null && !seriesName.isEmpty()) {
            new Thread(() -> {
                seriesEpisodes = CatalogDb.get(this).getEpisodes(seriesName);
                for (int i = 0; i < seriesEpisodes.size(); i++) {
                    if (currentUrl != null && currentUrl.equals(seriesEpisodes.get(i).url)) { epIndex = i; break; }
                }
                runOnUiThread(this::updateButtons);
            }).start();
        }
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void addMarginBtn(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        lp.leftMargin = dp(8);
        row.addView(v, lp);
    }

    private Button makeHudBtn(String text, boolean gold) {
        Button b = new Button(this);
        b.setText(text); b.setAllCaps(false); b.setTextSize(12);
        b.setTextColor(gold ? Color.parseColor("#14110A") : Color.WHITE);
        b.setBackgroundResource(gold ? R.drawable.bg_btn : R.drawable.bg_card);
        b.setPadding(dp(14), 0, dp(14), 0);
        return b;
    }

    private void applyAspect() {
        if (resizeModeIndex == 1) { playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL); btnAspect.setText("Tela: Preencher"); }
        else if (resizeModeIndex == 2) { playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM); btnAspect.setText("Tela: Zoom"); }
        else { playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT); btnAspect.setText("Tela: Ajustar"); }
    }

    private void showHud() {
        hudVisible = true;
        topBar.setVisibility(View.VISIBLE);
        bottomHud.setVisibility(View.VISIBLE);
        updatePlayLabel(); updateButtons();
        handler.removeCallbacks(progressTick);
        handler.post(progressTick);
        resetHudTimer();
    }

    private void hideHud() {
        hudVisible = false;
        topBar.setVisibility(View.GONE);
        bottomHud.setVisibility(View.GONE);
        handler.removeCallbacks(hideHudTask);
        handler.removeCallbacks(progressTick);
        hideSystemBars();
    }

    private void resetHudTimer() {
        handler.removeCallbacks(hideHudTask);
        handler.postDelayed(hideHudTask, 4500);
    }

    private void updatePlayLabel() {
        if (btnPlayPause != null && player != null) btnPlayPause.setText(player.isPlaying() ? "Pausar" : "Continuar");
    }

    private void updateButtons() {
        if (btnPrevCh != null) {
            boolean hasPrev = prevLiveUrl != null && !prevLiveUrl.isEmpty() && !prevLiveUrl.equals(currentUrl);
            btnPrevCh.setVisibility(hasPrev ? View.VISIBLE : View.GONE);
        }
        boolean hasNext = seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size();
        btnNextEp.setVisibility(hasNext ? View.VISIBLE : View.GONE);
    }

    private void seekRel(long delta) {
        if (player == null || currentType == 0) return;
        long t = Math.max(0, player.getCurrentPosition() + delta);
        long d = player.getDuration();
        if (d > 0 && t > d) t = d;
        player.seekTo(t);
    }

    private void openChannelDrawer() {
        if (channelDrawer == null || liveChannels == null || liveChannels.isEmpty()) return;
        hideHud();
        channelDrawer.setVisibility(View.VISIBLE);
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
        rvDrawer.scrollToPosition(Math.max(0, liveIndex));
    }

    private void switchLive(String title, String url, String logo, String grp, int idx) {
        if (url == null || url.equals(currentUrl)) return;
        if (currentUrl != null && !currentUrl.isEmpty()) {
            prevLiveUrl = currentUrl; prevLiveTitle = currentTitle; prevLiveLogo = currentLogo; prevLiveGroup = currentGroup;
        }
        if (idx >= 0) liveIndex = idx;
        playUrl(title, url, logo, grp != null ? grp : currentGroup);
        updateButtons();
    }

    private void switchPrev() {
        if (prevLiveUrl == null || prevLiveUrl.isEmpty()) return;
        switchLive(prevLiveTitle, prevLiveUrl, prevLiveLogo, prevLiveGroup, -1);
    }

    private void playNextEp() {
        if (seriesEpisodes == null || epIndex < 0 || epIndex + 1 >= seriesEpisodes.size()) return;
        savePos();
        epIndex++;
        CatalogDb.Item next = seriesEpisodes.get(epIndex);
        String prefix = (next.season > 0 && next.episode > 0) ? String.format("T%02d · E%02d — ", next.season, next.episode) : "";
        Toast.makeText(this, "Próximo: " + prefix + next.name, Toast.LENGTH_SHORT).show();
        playUrl(prefix + next.name, next.url, next.logo, next.grp);
    }

    private void initPlayer() {
        int bp = ApiClient.prefs(this).getInt("pref_buffer", 0);
        int minB = bp == 2 ? 25000 : (bp == 1 ? 15000 : 10000);
        int maxB = bp == 2 ? 50000 : (bp == 1 ? 35000 : 25000);
        int playB = bp == 2 ? 3500 : (bp == 1 ? 2500 : 2000);
        int rebufB = bp == 2 ? 6000 : (bp == 1 ? 5000 : 4000);
        int bufBytes = (bp == 2 ? 32 : (bp == 1 ? 24 : 16)) * 1024 * 1024;
        DefaultLoadControl lc = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(minB, maxB, playB, rebufB)
                .setTargetBufferBytes(bufBytes)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build();
        DefaultHttpDataSource.Factory hf = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000).setReadTimeoutMs(15000)
                .setUserAgent("Mozilla/5.0 (Linux; Android) Surubim/2.0");
        player = new ExoPlayer.Builder(this).setLoadControl(lc)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, hf))).build();
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) pbBuffering.setVisibility(View.VISIBLE);
                else if (state == Player.STATE_READY) { pbBuffering.setVisibility(View.GONE); retryCount = 0; updatePlayLabel(); }
                else if (state == Player.STATE_ENDED) {
                    pbBuffering.setVisibility(View.GONE);
                    if (ApiClient.prefs(PlayerActivity.this).getBoolean("pref_auto_next", true)
                            && currentType == 2 && seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size()) {
                        playNextEp();
                    }
                }
            }
            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                if (retryCount < 2) {
                    retryCount++;
                    Toast.makeText(PlayerActivity.this, "Reconectando (" + retryCount + "/2)...", Toast.LENGTH_SHORT).show();
                    handler.postDelayed(() -> { if (player != null) { player.prepare(); player.play(); } }, 1800);
                } else {
                    pbBuffering.setVisibility(View.GONE);
                    Toast.makeText(PlayerActivity.this, "Não foi possível reproduzir este conteúdo.", Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void playUrl(String title, String url, String logo, String grp) {
        if (player == null || url == null) return;
        currentTitle = title; currentUrl = url; currentLogo = logo;
        if (grp != null && !grp.isEmpty()) currentGroup = grp;
        retryCount = 0;
        tvTitle.setText(title != null ? title : "");
        pbBuffering.setVisibility(View.VISIBLE);

        if (currentType == 0) {
            final String u = url, t = title, l = logo, g = currentGroup;
            ApiClient.prefs(this).edit().putString("last_live_url", u).putString("last_live_title", t != null ? t : "")
                    .putString("last_live_logo", l != null ? l : "").putString("last_live_group", g != null ? g : "").apply();
            new Thread(() -> CatalogDb.get(this).recordLiveRecent(u, t, l, g)).start();
        }
        player.setMediaItem(MediaItem.fromUri(url));
        if (currentType != 0) {
            long pos = CatalogDb.get(this).getProgress(url);
            if (pos > 10000) player.seekTo(pos);
        }
        player.prepare();
        player.play();
    }

    private class DrawerAdapter extends RecyclerView.Adapter<DrawerAdapter.VH> {
        class VH extends RecyclerView.ViewHolder { final TextView tv; VH(TextView t) { super(t); tv = t; } }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            TextView tv = new TextView(p.getContext());
            tv.setTextSize(13); tv.setSingleLine(true); tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(12), dp(11), dp(12), dp(11));
            tv.setBackgroundResource(R.drawable.bg_card);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            tv.setLayoutParams(lp);
            return new VH(tv);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = liveChannels.get(pos);
            boolean active = (pos == liveIndex);
            h.tv.setText(it.name);
            h.tv.setTextColor(active ? Color.parseColor("#D9A441") : Color.WHITE);
            h.tv.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            h.tv.setOnClickListener(v -> { switchLive(it.name, it.url, it.logo, it.grp, pos); channelDrawer.setVisibility(View.GONE); });
        }
        @Override public int getItemCount() { return liveChannels != null ? liveChannels.size() : 0; }
    }

    private static String fmtTime(long ms) {
        long s = Math.max(0, ms / 1000L), h = s / 3600, m = (s % 3600) / 60, r = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, r) : String.format(Locale.US, "%02d:%02d", m, r);
    }

    private static String cleanGroup(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "Canais";
        String c = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        return c.isEmpty() ? raw.trim() : c;
    }

    private void savePos() {
        if (player != null && currentType != 0 && currentUrl != null) {
            long pos = player.getCurrentPosition(), dur = player.getDuration();
            if (pos > 5000) CatalogDb.get(this).saveProgress(currentUrl, pos, Math.max(0, dur));
        }
    }

    @Override protected void onPause() { super.onPause(); savePos(); if (player != null) player.pause(); }
    @Override protected void onDestroy() {
        super.onDestroy(); handler.removeCallbacksAndMessages(null); savePos();
        if (player != null) { player.release(); player = null; }
    }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
