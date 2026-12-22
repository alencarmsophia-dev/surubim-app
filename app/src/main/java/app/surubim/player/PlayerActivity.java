package app.surubim.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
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
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Player Cinema Ultra-Leve SURUBIM (v8):
 * - Seek instantâneo com SeekParameters.CLOSEST_SYNC + rebuffer mínimo (750ms) + 30s back-buffer em RAM
 * - Zero interrupção de stream durante arrasto da barra (1 único seek preciso ao soltar)
 * - Barra de progresso ultra-suave (atualização 120ms, precisão 0.1s, trilha de pré-buffer visível)
 * - Visual cinema moderno estilo Netflix/Apple TV+ (fade suave de HUD, dithering OLED, controle de velocidade)
 */
public class PlayerActivity extends AppCompatActivity {
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");
    private static final String[] ASPECT_NAMES = {"Ajustar", "Preencher", "Zoom"};
    private static final float[] PLAYBACK_SPEEDS = {1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 0.75f};

    private ExoPlayer player;
    private PlayerView playerView;
    private View hudDim;
    private LinearLayout topBar, centerControls, bottomHud, channelDrawer, nextEpPill;
    private FrameLayout btnUnlockWrap;
    private ImageButton btnPlayPause, btnPrevCh, btnChannels;
    private TextView tvTitle, tvSub, tvPos, tvDur, tvSeekHint, tvDrawerTitle, btnSpeed, btnAspectLabel;
    private ProgressBar pbBuffering;
    private SeekBar seekBar;
    private ScrubPreviewHelper scrubPreview;
    private long scrubStartMs = 0L;
    private long lastKnownDurMs = 0L;
    private RecyclerView rvDrawer;
    private DrawerAdapter drawerAdapter;

    private boolean hudVisible = false, screenLocked = false, userSeeking = false, startFromZero = false;
    private LinearLayout gestureHud;
    private TextView tvGestureLabel;
    private ProgressBar pbGesture;
    private float gStartX = 0f, gStartY = 0f, gInitBright = 0.5f;
    private int gMode = 0, gInitVol = 0, gMaxVol = 15;
    private String currentUrl, currentCanonicalUrl, currentTitle, currentGroup, currentLogo, seriesName;
    private String smart75TriggeredUrl, smart90TriggeredUrl;
    private String prevLiveUrl, prevLiveTitle, prevLiveLogo, prevLiveGroup;
    private int currentType, resizeModeIndex = 0, speedIdx = 0, liveIndex = -1, epIndex = -1, retryCount = 0;
    private long lastGoodPos = 0L;
    private boolean stalledOrErrored = false;
    private ConnectivityManager.NetworkCallback netCallback;
    private List<CatalogDb.Item> liveChannels, seriesEpisodes;
    private String[] qualLabels, qualUrls;
    private int qualIdx = 0;
    private TextView btnQuality;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideHudTask = this::hideHud;
    private final Runnable bufferingWatchdog = () -> {
        if (player != null && !isFinishing() && !isDestroyed() && player.getPlaybackState() == Player.STATE_BUFFERING) {
            triggerSmartReconnect("Conexão instável — reconectando...");
        }
    };

    // Atualização ultra-suave (120ms) com precisão de 0.1s + barra secundária de pré-buffer visível
    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (hudVisible && player != null && currentType != 0 && !userSeeking) {
                long pos = Math.max(0L, player.getCurrentPosition());
                if (pos > 3000L) lastGoodPos = pos;
                long dur = Math.max(0L, player.getDuration());
                long buf = Math.max(pos, player.getBufferedPosition());
                if (dur > 0L) {
                    lastKnownDurMs = dur;
                    int maxSteps = (int) Math.min(Integer.MAX_VALUE, dur / 100L);
                    int posSteps = (int) Math.min(maxSteps, pos / 100L);
                    int bufSteps = (int) Math.min(maxSteps, buf / 100L);
                    if (seekBar.getMax() != maxSteps) seekBar.setMax(maxSteps);
                    seekBar.setProgress(posSteps);
                    seekBar.setSecondaryProgress(bufSteps);
                    tvPos.setText(fmtTime(pos));
                    tvDur.setText("-" + fmtTime(Math.max(0L, dur - pos)));
                }
            }
            if (hudVisible) handler.postDelayed(this, 120L);
        }
    };

    // Monitoramento leve de afinidade (15s, independente do HUD) para Download Inteligente >= 75% e auto-limpeza >= 90%
    private final Runnable smartTick = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || player == null || currentType != 2) return;
            try {
                if (player.isPlaying()) {
                    long dur = player.getDuration();
                    long pos = player.getCurrentPosition();
                    String trackUrl = getCanonicalUrl();
                    if (dur > 60000L && pos > 0L && trackUrl != null && !trackUrl.isEmpty()
                            && !trackUrl.startsWith("file://") && seriesName != null && !seriesName.trim().isEmpty()) {
                        double ratio = (double) pos / (double) dur;
                        int curSeason = 0, curEp = 0;
                        if (seriesEpisodes != null && epIndex >= 0 && epIndex < seriesEpisodes.size()) {
                            CatalogDb.Item ep = seriesEpisodes.get(epIndex);
                            if (ep != null) {
                                curSeason = ep.season;
                                curEp = ep.episode;
                            }
                        }
                        if (ratio >= 0.75 && !trackUrl.equals(smart75TriggeredUrl)) {
                            smart75TriggeredUrl = trackUrl;
                            SmartDownloadEngine.onEpisodeThreshold75(
                                    PlayerActivity.this, seriesName, trackUrl, curSeason, curEp);
                        }
                        if (ratio >= 0.90 && !trackUrl.equals(smart90TriggeredUrl)) {
                            smart90TriggeredUrl = trackUrl;
                            SmartDownloadEngine.onEpisodeThreshold90(
                                    PlayerActivity.this, seriesName, trackUrl);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            handler.postDelayed(this, 15000L);
        }
    };

    private String getCanonicalUrl() {
        if (currentCanonicalUrl != null && !currentCanonicalUrl.isEmpty()) return currentCanonicalUrl;
        return currentUrl;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        if (w != null) {
            w.setFormat(PixelFormat.RGBA_8888);
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
        }
        hideSystemBars();

        currentTitle = getIntent().getStringExtra("title");
        currentUrl = getIntent().getStringExtra("url");
        String canonicalExtra = getIntent().getStringExtra("canonical_url");
        currentCanonicalUrl = (canonicalExtra != null && !canonicalExtra.isEmpty()) ? canonicalExtra : currentUrl;
        currentType = getIntent().getIntExtra("type", 1);
        currentGroup = getIntent().getStringExtra("group");
        currentLogo = getIntent().getStringExtra("logo");
        seriesName = getIntent().getStringExtra("series_name");
        startFromZero = getIntent().getBooleanExtra("start_from_zero", false);
        qualLabels = getIntent().getStringArrayExtra("qual_labels");
        qualUrls = getIntent().getStringArrayExtra("qual_urls");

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

        // Camada de gestos: toque simples alterna HUD, duplo toque lateral avança/volta 10s, deslize vertical brilho/volume
        View tapLayer = new View(this);
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                if (screenLocked) {
                    btnUnlockWrap.setVisibility(View.VISIBLE);
                    handler.removeCallbacks(hideHudTask);
                    handler.postDelayed(() -> btnUnlockWrap.setVisibility(View.GONE), 2500);
                    return true;
                }
                if (channelDrawer != null && channelDrawer.getVisibility() == View.VISIBLE) {
                    channelDrawer.setVisibility(View.GONE);
                    hideSystemBars();
                    return true;
                }
                if (hudVisible) hideHud(); else showHud();
                return true;
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                if (screenLocked || currentType == 0) return false;
                boolean right = e.getX() >= (tapLayer.getWidth() * 0.5f);
                seekRel(right ? 10000L : -10000L);
                showSeekFeedback(right ? "+10s" : "-10s", right);
                return true;
            }
        });
        final AudioManager audioMgr = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audioMgr != null) gMaxVol = Math.max(1, audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC));

        tapLayer.setOnTouchListener((v, ev) -> {
            if (!screenLocked) {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    gStartX = ev.getX();
                    gStartY = ev.getY();
                    gMode = 0;
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    gInitBright = lp.screenBrightness >= 0f ? lp.screenBrightness : 0.5f;
                    if (audioMgr != null) gInitVol = audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC);
                } else if (act == MotionEvent.ACTION_MOVE) {
                    float dx = ev.getX() - gStartX;
                    float dy = gStartY - ev.getY();
                    if (gMode == 0 && Math.abs(dy) > dp(18) && Math.abs(dy) > Math.abs(dx) * 1.4f) {
                        gMode = (gStartX < tapLayer.getWidth() * 0.5f) ? 1 : 2;
                    }
                    if (gMode == 1) {
                        float delta = dy / Math.max(dp(180), tapLayer.getHeight() * 0.55f);
                        float nb = Math.max(0.05f, Math.min(1.0f, gInitBright + delta));
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.screenBrightness = nb;
                        getWindow().setAttributes(lp);
                        showGestureOverlay("Brilho", Math.round(nb * 100));
                        return true;
                    } else if (gMode == 2 && audioMgr != null) {
                        float delta = dy / Math.max(dp(180), tapLayer.getHeight() * 0.55f);
                        int nv = Math.max(0, Math.min(gMaxVol, gInitVol + Math.round(delta * gMaxVol)));
                        audioMgr.setStreamVolume(AudioManager.STREAM_MUSIC, nv, 0);
                        showGestureOverlay("Volume", Math.round((nv * 100f) / gMaxVol));
                        return true;
                    }
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    if (gMode != 0) {
                        gMode = 0;
                        hideGestureOverlayDelayed();
                        return true;
                    }
                }
            }
            gd.onTouchEvent(ev);
            return true;
        });
        root.addView(tapLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Véu sutil quando controles estão visíveis
        hudDim = new View(this);
        hudDim.setBackgroundColor(Color.parseColor("#54000000"));
        hudDim.setVisibility(View.GONE);
        root.addView(hudDim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Spinner limpo branco-cinema
        pbBuffering = new ProgressBar(this);
        pbBuffering.getIndeterminateDrawable().setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        root.addView(pbBuffering, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));

        // Feedback de duplo toque (-10s / +10s)
        tvSeekHint = new TextView(this);
        tvSeekHint.setTextColor(Color.WHITE);
        tvSeekHint.setTextSize(15f);
        tvSeekHint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        GradientDrawable shBg = new GradientDrawable();
        shBg.setColor(Color.parseColor("#B80C0E14"));
        shBg.setCornerRadius(dp(99));
        shBg.setStroke(dp(1), Color.parseColor("#2AFFFFFF"));
        tvSeekHint.setBackground(shBg);
        tvSeekHint.setPadding(dp(20), dp(9), dp(20), dp(9));
        tvSeekHint.setVisibility(View.GONE);
        root.addView(tvSeekHint, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Indicador elegante de Brilho / Volume
        gestureHud = new LinearLayout(this);
        gestureHud.setOrientation(LinearLayout.VERTICAL);
        gestureHud.setGravity(Gravity.CENTER);
        GradientDrawable ghBg = new GradientDrawable();
        ghBg.setColor(Color.parseColor("#CC0D0F15"));
        ghBg.setCornerRadius(dp(16));
        ghBg.setStroke(dp(1), Color.parseColor("#22FFFFFF"));
        gestureHud.setBackground(ghBg);
        gestureHud.setPadding(dp(22), dp(14), dp(22), dp(14));
        gestureHud.setVisibility(View.GONE);
        tvGestureLabel = new TextView(this);
        tvGestureLabel.setTextColor(Color.WHITE);
        tvGestureLabel.setTextSize(13.5f);
        tvGestureLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvGestureLabel.setGravity(Gravity.CENTER);
        gestureHud.addView(tvGestureLabel);
        pbGesture = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pbGesture.setMax(100);
        pbGesture.getProgressDrawable().setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams pglp = new LinearLayout.LayoutParams(dp(136), dp(4));
        pglp.topMargin = dp(8);
        gestureHud.addView(pbGesture, pglp);
        root.addView(gestureHud, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Botão desbloquear tela (quando bloqueada)
        btnUnlockWrap = new FrameLayout(this);
        GradientDrawable unBg = new GradientDrawable();
        unBg.setShape(GradientDrawable.OVAL);
        unBg.setColor(Color.parseColor("#AA0E1017"));
        unBg.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        btnUnlockWrap.setBackground(unBg);
        ImageView icUn = new ImageView(this);
        icUn.setImageResource(R.drawable.ic_unlock);
        icUn.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        btnUnlockWrap.addView(icUn, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        btnUnlockWrap.setVisibility(View.GONE);
        btnUnlockWrap.setOnClickListener(v -> {
            screenLocked = false;
            btnUnlockWrap.setVisibility(View.GONE);
            showHud();
        });
        FrameLayout.LayoutParams ulp = new FrameLayout.LayoutParams(dp(46), dp(46), Gravity.TOP | Gravity.END);
        ulp.setMargins(0, dp(20), dp(26), 0);
        root.addView(btnUnlockWrap, ulp);

        // ==================== BARRA SUPERIOR CINEMA (DITHERED SCRIM) ====================
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable topGd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#D8000000"), Color.parseColor("#66000000"), Color.TRANSPARENT});
        topGd.setDither(true);
        topBar.setBackground(topGd);
        topBar.setPadding(dp(22), dp(18), dp(22), dp(28));
        topBar.setVisibility(View.GONE);

        ImageButton btnBack = makeIconBtn(R.drawable.ic_back, v -> finish());
        topBar.addView(btnBack, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(14), 0, dp(14), 0);

        tvTitle = new TextView(this);
        tvTitle.setText(currentTitle != null ? currentTitle : "");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(16.5f);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleCol.addView(tvTitle);

        tvSub = new TextView(this);
        tvSub.setTextColor(Color.parseColor("#B8C0D0"));
        tvSub.setTextSize(12f);
        tvSub.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        String grpClean = cleanGroup(currentGroup);
        if (currentType == 0) {
            tvSub.setText(grpClean.isEmpty() ? "AO VIVO" : ("AO VIVO  •  " + grpClean.toUpperCase(Locale.ROOT)));
            tvSub.setTextColor(Color.parseColor("#E5B853"));
        } else if (seriesName != null && !seriesName.isEmpty()) {
            tvSub.setText(seriesName);
        } else {
            tvSub.setVisibility(View.GONE);
        }
        titleCol.addView(tvSub);
        topBar.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (currentType == 0) {
            btnPrevCh = makeIconBtn(R.drawable.ic_prev_channel, v -> { switchPrev(); resetHudTimer(); });
            btnPrevCh.setVisibility(View.GONE);
            addTopIcon(topBar, btnPrevCh);

            btnChannels = makeIconBtn(R.drawable.ic_channels, v -> openChannelDrawer());
            addTopIcon(topBar, btnChannels);
        }

        resizeModeIndex = ApiClient.prefs(this).getInt("pref_aspect", 0);
        applyAspect();

        if (currentType == 0 && qualLabels != null && qualUrls != null && qualLabels.length > 1) {
            btnQuality = new TextView(this);
            btnQuality.setText(qualLabels[0]);
            btnQuality.setGravity(Gravity.CENTER);
            btnQuality.setTextColor(Color.WHITE);
            btnQuality.setTextSize(11.5f);
            btnQuality.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            GradientDrawable qbg = new GradientDrawable();
            qbg.setColor(Color.parseColor("#2BFFFFFF"));
            qbg.setCornerRadius(dp(8));
            btnQuality.setBackground(qbg);
            btnQuality.setPadding(dp(12), dp(6), dp(12), dp(6));
            btnQuality.setOnClickListener(v -> {
                qualIdx = (qualIdx + 1) % qualLabels.length;
                btnQuality.setText(qualLabels[qualIdx]);
                Toast.makeText(this, "Qualidade: " + qualLabels[qualIdx], Toast.LENGTH_SHORT).show();
                playUrl(currentTitle, qualUrls[qualIdx], currentLogo, currentGroup);
                resetHudTimer();
            });
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qlp.leftMargin = dp(8);
            topBar.addView(btnQuality, qlp);
        }

        ImageButton btnCastTop = makeIconBtn(R.drawable.ic_cast, v -> {
            if (player != null) player.pause();
            ExternalPlayerHelper.show(this, currentTitle, currentUrl, currentType, currentGroup, currentLogo, seriesName != null ? seriesName : "");
            resetHudTimer();
        });
        addTopIcon(topBar, btnCastTop);

        root.addView(topBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // ==================== CONTROLES CENTRAIS CINEMA (VIDRO ESCURO + RESPOSTA RÁPIDA) ====================
        centerControls = new LinearLayout(this);
        centerControls.setOrientation(LinearLayout.HORIZONTAL);
        centerControls.setGravity(Gravity.CENTER);
        centerControls.setVisibility(View.GONE);

        if (currentType != 0) {
            ImageButton btnRew = makeCinemaTransport(R.drawable.ic_rew_10, 56, 8, false, v -> {
                seekRel(-10000L);
                showSeekFeedback("-10s", false);
                resetHudTimer();
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(56), dp(56));
            rlp.rightMargin = dp(48);
            centerControls.addView(btnRew, rlp);

            btnPlayPause = makeCinemaTransport(R.drawable.ic_pause_large, 68, 8, true, v -> {
                if (player != null) {
                    if (player.isPlaying()) player.pause(); else player.play();
                    updatePlayIcon();
                    resetHudTimer();
                }
            });
            centerControls.addView(btnPlayPause, new LinearLayout.LayoutParams(dp(68), dp(68)));

            ImageButton btnFwd = makeCinemaTransport(R.drawable.ic_fwd_10, 56, 8, false, v -> {
                seekRel(10000L);
                showSeekFeedback("+10s", true);
                resetHudTimer();
            });
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(56), dp(56));
            flp.leftMargin = dp(48);
            centerControls.addView(btnFwd, flp);
        }

        root.addView(centerControls, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // ==================== BARRA INFERIOR CINEMA (TIMELINE 60FPS + AÇÕES MODERNAS) ====================
        bottomHud = new LinearLayout(this);
        bottomHud.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable botGd = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Color.parseColor("#E6000000"), Color.parseColor("#78000000"), Color.TRANSPARENT});
        botGd.setDither(true);
        bottomHud.setBackground(botGd);
        bottomHud.setPadding(dp(24), dp(32), dp(24), dp(18));
        bottomHud.setVisibility(View.GONE);

        if (currentType != 0) {
            LinearLayout seekRow = new LinearLayout(this);
            seekRow.setOrientation(LinearLayout.HORIZONTAL);
            seekRow.setGravity(Gravity.CENTER_VERTICAL);

            tvPos = new TextView(this);
            tvPos.setText("00:00");
            tvPos.setTextColor(Color.WHITE);
            tvPos.setTextSize(12.5f);
            tvPos.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            seekRow.addView(tvPos);

            seekBar = new SeekBar(this);
            seekBar.setProgressDrawable(buildCinemaSeekDrawable());
            seekBar.setThumb(buildCinemaThumb(false));
            seekBar.setSplitTrack(false);
            seekBar.setPadding(dp(10), dp(8), dp(10), dp(8));
            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    long targetMs = progress * 100L;
                    long durMs = (player != null && player.getDuration() > 0) ? player.getDuration() : lastKnownDurMs;
                    tvPos.setText(fmtTime(targetMs));
                    if (durMs > 0) tvDur.setText("-" + fmtTime(Math.max(0L, durMs - targetMs)));
                    if (scrubPreview != null) {
                        scrubPreview.onScrubMove(sb, targetMs, scrubStartMs, durMs);
                    }
                }
                @Override
                public void onStartTrackingTouch(SeekBar sb) {
                    userSeeking = true;
                    sb.setThumb(buildCinemaThumb(true));
                    handler.removeCallbacks(hideHudTask);
                    scrubStartMs = player != null ? Math.max(0L, player.getCurrentPosition()) : (sb.getProgress() * 100L);
                    long durMs = (player != null && player.getDuration() > 0) ? player.getDuration() : lastKnownDurMs;
                    if (scrubPreview != null) scrubPreview.onScrubStart(sb, scrubStartMs, durMs);
                }
                @Override
                public void onStopTrackingTouch(SeekBar sb) {
                    userSeeking = false;
                    sb.setThumb(buildCinemaThumb(false));
                    if (scrubPreview != null) scrubPreview.onScrubEnd();
                    if (player != null) {
                        // CLOSEST_SYNC: seek instantâneo no keyframe mais próximo (5x-10x mais rápido!)
                        player.setSeekParameters(SeekParameters.CLOSEST_SYNC);
                        player.seekTo(sb.getProgress() * 100L);
                    }
                    resetHudTimer();
                }
            });
            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            sblp.setMargins(dp(10), 0, dp(10), 0);
            seekRow.addView(seekBar, sblp);

            tvDur = new TextView(this);
            tvDur.setText("-00:00");
            tvDur.setTextColor(Color.parseColor("#B0B7C6"));
            tvDur.setTextSize(12.5f);
            tvDur.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            seekRow.addView(tvDur);

            bottomHud.addView(seekRow);

            // Barra de ações inferiores estilo Netflix (Velocidade, Bloquear, Tela, Próximo episódio)
            LinearLayout actionBar = new LinearLayout(this);
            actionBar.setOrientation(LinearLayout.HORIZONTAL);
            actionBar.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            abLp.topMargin = dp(8);

            btnSpeed = makeBottomActionText("Velocidade 1.0x", v -> {
                speedIdx = (speedIdx + 1) % PLAYBACK_SPEEDS.length;
                float spVal = PLAYBACK_SPEEDS[speedIdx];
                if (player != null) player.setPlaybackSpeed(spVal);
                btnSpeed.setText(String.format(Locale.US, "Velocidade %sx",
                        (spVal == Math.floor(spVal)) ? String.valueOf((int) spVal) + ".0" : String.valueOf(spVal)));
                resetHudTimer();
            });
            actionBar.addView(btnSpeed);

            TextView btnLockLbl = makeBottomActionText("Bloquear", v -> {
                screenLocked = true;
                hideHud();
                Toast.makeText(this, "Tela bloqueada", Toast.LENGTH_SHORT).show();
            });
            actionBar.addView(btnLockLbl);

            btnAspectLabel = makeBottomActionText("Tela: " + ASPECT_NAMES[resizeModeIndex], v -> {
                resizeModeIndex = (resizeModeIndex + 1) % 3;
                applyAspect();
                btnAspectLabel.setText("Tela: " + ASPECT_NAMES[resizeModeIndex]);
                resetHudTimer();
            });
            actionBar.addView(btnAspectLabel);

            View spacer = new View(this);
            actionBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

            nextEpPill = new LinearLayout(this);
            nextEpPill.setOrientation(LinearLayout.HORIZONTAL);
            nextEpPill.setGravity(Gravity.CENTER);
            GradientDrawable nxBg = new GradientDrawable();
            nxBg.setColor(Color.WHITE);
            nxBg.setCornerRadius(dp(99));
            nextEpPill.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(Color.parseColor("#33000000")), nxBg, null));
            nextEpPill.setPadding(dp(14), dp(8), dp(16), dp(8));
            nextEpPill.setVisibility(View.GONE);
            nextEpPill.setOnClickListener(v -> playNextEp());
            ImageView icNx = new ImageView(this);
            icNx.setImageResource(R.drawable.ic_next_ep);
            icNx.setColorFilter(Color.parseColor("#0A0B0E"), PorterDuff.Mode.SRC_IN);
            nextEpPill.addView(icNx, new LinearLayout.LayoutParams(dp(14), dp(14)));
            TextView tvNx = new TextView(this);
            tvNx.setText("Próximo");
            tvNx.setTextColor(Color.parseColor("#0A0B0E"));
            tvNx.setTextSize(12.5f);
            tvNx.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvNx.setPadding(dp(6), 0, 0, 0);
            nextEpPill.addView(tvNx);
            actionBar.addView(nextEpPill);

            bottomHud.addView(actionBar, abLp);
        } else {
            // Ao Vivo: barra inferior compacta com Tela + Bloquear
            LinearLayout liveActions = new LinearLayout(this);
            liveActions.setOrientation(LinearLayout.HORIZONTAL);
            liveActions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            btnAspectLabel = makeBottomActionText("Tela: " + ASPECT_NAMES[resizeModeIndex], v -> {
                resizeModeIndex = (resizeModeIndex + 1) % 3;
                applyAspect();
                btnAspectLabel.setText("Tela: " + ASPECT_NAMES[resizeModeIndex]);
                resetHudTimer();
            });
            liveActions.addView(btnAspectLabel);
            liveActions.addView(makeBottomActionText("Bloquear", v -> {
                screenLocked = true;
                hideHud();
                Toast.makeText(this, "Tela bloqueada", Toast.LENGTH_SHORT).show();
            }));
            bottomHud.addView(liveActions);
        }

        root.addView(bottomHud, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        if (currentType != 0) {
            scrubPreview = new ScrubPreviewHelper(this);
            scrubPreview.attachTo(root);
        }

        // Gaveta lateral de canais (Ao Vivo)
        if (currentType == 0) {
            channelDrawer = new LinearLayout(this);
            channelDrawer.setOrientation(LinearLayout.VERTICAL);
            channelDrawer.setBackgroundColor(Color.parseColor("#F2090B10"));
            channelDrawer.setPadding(dp(16), dp(18), dp(14), dp(16));
            channelDrawer.setVisibility(View.GONE);
            tvDrawerTitle = new TextView(this);
            tvDrawerTitle.setText(cleanGroup(currentGroup));
            tvDrawerTitle.setTextColor(Color.parseColor("#E5B853"));
            tvDrawerTitle.setTextSize(14f);
            tvDrawerTitle.setLetterSpacing(0.08f);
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
                    dp(275), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START));
        }

        setContentView(root);
        initPlayer();
        playUrlWithCanonical(currentTitle, currentUrl, currentCanonicalUrl, currentLogo, currentGroup);

        if (currentType == 0) {
            AppExecutors.io(() -> {
                liveChannels = ChannelGrouper.filterLiveItems(CatalogDb.get(this).getChannelsInGroup(currentGroup, 400));
                for (int i = 0; i < liveChannels.size(); i++) {
                    if (currentUrl != null && currentUrl.equals(liveChannels.get(i).url)) { liveIndex = i; break; }
                }
                runOnUiThread(() -> { if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged(); updateButtons(); });
            });
        } else if (currentType == 2 && seriesName != null && !seriesName.isEmpty()) {
            AppExecutors.io(() -> {
                seriesEpisodes = CatalogDb.get(this).getEpisodes(seriesName);
                for (int i = 0; i < seriesEpisodes.size(); i++) {
                    String matchUrl = getCanonicalUrl();
                    if (matchUrl != null && matchUrl.equals(seriesEpisodes.get(i).url)) { epIndex = i; break; }
                }
                runOnUiThread(this::updateButtons);
            });
        }
    }

    /** Trilha cinema moderna com barra de pré-buffer visível (estilo Netflix/YouTube). */
    private LayerDrawable buildCinemaSeekDrawable() {
        int h = dp(3);
        int r = dp(2);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#38FFFFFF"));
        bg.setCornerRadius(r);
        bg.setSize(-1, h);

        GradientDrawable sec = new GradientDrawable();
        sec.setColor(Color.parseColor("#6EFFFFFF"));
        sec.setCornerRadius(r);
        sec.setSize(-1, h);

        GradientDrawable prog = new GradientDrawable();
        prog.setColor(Color.parseColor("#E5B853"));
        prog.setCornerRadius(r);
        prog.setSize(-1, h);

        LayerDrawable ld = new LayerDrawable(new android.graphics.drawable.Drawable[]{
                bg,
                new ClipDrawable(sec, Gravity.START, ClipDrawable.HORIZONTAL),
                new ClipDrawable(prog, Gravity.START, ClipDrawable.HORIZONTAL)
        });
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.secondaryProgress);
        ld.setId(2, android.R.id.progress);
        return ld;
    }

    private GradientDrawable buildCinemaThumb(boolean active) {
        int sz = dp(active ? 18 : 13);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(sz, sz);
        thumb.setColor(Color.WHITE);
        if (active) thumb.setStroke(dp(2), Color.parseColor("#E5B853"));
        return thumb;
    }

    private TextView makeBottomActionText(String label, View.OnClickListener click) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.parseColor("#E2E6F0"));
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(8));
        tv.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#2AFFFFFF")), null, mask));
        tv.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private ImageButton makeIconBtn(int resId, View.OnClickListener click) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(resId);
        b.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        b.setScaleType(ImageView.ScaleType.CENTER);
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#2AFFFFFF")), null, mask));
        b.setOnClickListener(click);
        return b;
    }

    private void addTopIcon(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(42));
        lp.leftMargin = dp(8);
        row.addView(v, lp);
    }

    private ImageButton makeCinemaTransport(int resId, int sizeDp, int padDp, boolean primary, View.OnClickListener click) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(resId);
        b.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = dp(padDp);
        b.setPadding(pad, pad, pad, pad);

        GradientDrawable rippleMask = new GradientDrawable();
        rippleMask.setShape(GradientDrawable.OVAL);
        rippleMask.setColor(Color.WHITE);
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#24FFFFFF")), null, rippleMask));

        b.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.90f).scaleY(0.90f).setDuration(80).start();
            } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
            }
            return false;
        });
        b.setOnClickListener(click);
        return b;
    }

    private void showGestureOverlay(String label, int pct) {
        if (gestureHud == null) return;
        gestureHud.animate().cancel();
        gestureHud.setAlpha(1f);
        gestureHud.setVisibility(View.VISIBLE);
        tvGestureLabel.setText(label + "  " + pct + "%");
        pbGesture.setProgress(Math.max(0, Math.min(100, pct)));
    }

    private void hideGestureOverlayDelayed() {
        if (gestureHud == null) return;
        gestureHud.animate().cancel();
        gestureHud.animate().alpha(0f).setStartDelay(500).setDuration(220)
                .withEndAction(() -> gestureHud.setVisibility(View.GONE)).start();
    }

    private void showSeekFeedback(String txt, boolean rightSide) {
        tvSeekHint.setText(txt);
        tvSeekHint.setTranslationX(rightSide ? dp(90) : -dp(90));
        tvSeekHint.setScaleX(0.92f);
        tvSeekHint.setScaleY(0.92f);
        tvSeekHint.setAlpha(1f);
        tvSeekHint.setVisibility(View.VISIBLE);
        tvSeekHint.animate().cancel();
        tvSeekHint.animate().scaleX(1f).scaleY(1f).setDuration(120).withEndAction(() ->
                tvSeekHint.animate().alpha(0f).setStartDelay(380).setDuration(240)
                        .withEndAction(() -> tvSeekHint.setVisibility(View.GONE)).start()
        ).start();
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void applyAspect() {
        if (resizeModeIndex == 1) playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL);
        else if (resizeModeIndex == 2) playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
        else playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
    }

    private void showHud() {
        hudVisible = true;
        fadeInView(hudDim);
        fadeInView(topBar);
        fadeInView(centerControls);
        fadeInView(bottomHud);
        updatePlayIcon();
        updateButtons();
        handler.removeCallbacks(progressTick);
        handler.post(progressTick);
        resetHudTimer();
    }

    private void hideHud() {
        hudVisible = false;
        fadeOutView(hudDim);
        fadeOutView(topBar);
        fadeOutView(centerControls);
        fadeOutView(bottomHud);
        handler.removeCallbacks(hideHudTask);
        handler.removeCallbacks(progressTick);
        hideSystemBars();
    }

    private void fadeInView(View v) {
        if (v == null) return;
        v.animate().cancel();
        if (v.getVisibility() != View.VISIBLE) {
            v.setAlpha(0f);
            v.setVisibility(View.VISIBLE);
        }
        v.animate().alpha(1f).setDuration(170).start();
    }

    private void fadeOutView(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return;
        v.animate().cancel();
        v.animate().alpha(0f).setDuration(200).withEndAction(() -> {
            if (!hudVisible) v.setVisibility(View.GONE);
        }).start();
    }

    private void resetHudTimer() {
        handler.removeCallbacks(hideHudTask);
        handler.postDelayed(hideHudTask, 3800);
    }

    private void updatePlayIcon() {
        if (btnPlayPause != null && player != null) {
            btnPlayPause.setImageResource(player.isPlaying() ? R.drawable.ic_pause_large : R.drawable.ic_play_large);
        }
    }

    private void updateButtons() {
        if (btnPrevCh != null) {
            boolean hasPrev = prevLiveUrl != null && !prevLiveUrl.isEmpty() && !prevLiveUrl.equals(currentUrl);
            btnPrevCh.setVisibility(hasPrev ? View.VISIBLE : View.GONE);
        }
        if (nextEpPill != null) {
            boolean hasNext = seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size();
            nextEpPill.setVisibility(hasNext ? View.VISIBLE : View.GONE);
        }
    }

    private void seekRel(long delta) {
        if (player == null || currentType == 0) return;
        long t = Math.max(0L, player.getCurrentPosition() + delta);
        long d = player.getDuration();
        if (d > 0L && t > d) t = d;
        player.setSeekParameters(SeekParameters.CLOSEST_SYNC);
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
        String localUri = DownloadManagerHelper.get(this).getCompletedPlayableUri(next.url);
        playUrlWithCanonical(prefix + next.name, localUri != null ? localUri : next.url, next.url, next.logo, next.grp);
    }

    private void initPlayer() {
        int bp = ApiClient.prefs(this).getInt("pref_buffer", 0);
        // Motor ultra-leve estilo TV Pro / Netflix:
        // - Início quase instantâneo (550ms-1100ms) e retomada pós-seek ultrarrápida (750ms-1500ms)
        // - Pré-aquecimento contínuo de 45s a 90s à frente + 30s de back-buffer em RAM (-10s em 0ms!)
        // Estratégia anti-oscilação: colchão real de pré-carregamento no Ao Vivo (3s-4.2s) e VOD (1.6s-2.6s)
        int minB, maxB, playB, rebufB, backB;
        if (currentType == 0) {
            minB = bp == 2 ? 30000 : (bp == 1 ? 24000 : 20000);
            maxB = bp == 2 ? 55000 : (bp == 1 ? 45000 : 38000);
            playB = bp == 2 ? 4200 : (bp == 1 ? 3500 : 3000);
            rebufB = bp == 2 ? 6000 : (bp == 1 ? 5000 : 4200);
            backB = 0;
        } else {
            minB = bp == 2 ? 50000 : (bp == 1 ? 40000 : 35000);
            maxB = bp == 2 ? 120000 : (bp == 1 ? 95000 : 80000);
            playB = bp == 2 ? 2600 : (bp == 1 ? 2000 : 1600);
            rebufB = bp == 2 ? 4200 : (bp == 1 ? 3400 : 2600);
            backB = 30000;
        }

        DefaultLoadControl lc = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(minB, maxB, playB, rebufB)
                .setBackBuffer(backB, true)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();

        DefaultHttpDataSource.Factory hf = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(18000)
                .setKeepPostFor302Redirects(true)
                .setUserAgent("Mozilla/5.0 (Linux; Android) Surubim/2.9");

        DefaultMediaSourceFactory msf = new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, hf))
                .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(8));

        DefaultRenderersFactory rf = new DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true);

        player = new ExoPlayer.Builder(this, rf)
                .setLoadControl(lc)
                .setMediaSourceFactory(msf)
                .setSeekParameters(SeekParameters.CLOSEST_SYNC)
                .setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(), true)
                .build();
        playerView.setPlayer(player);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    pbBuffering.setVisibility(View.VISIBLE);
                    handler.removeCallbacks(bufferingWatchdog);
                    handler.postDelayed(bufferingWatchdog, 14000);
                } else if (state == Player.STATE_READY) {
                    pbBuffering.setVisibility(View.GONE);
                    handler.removeCallbacks(bufferingWatchdog);
                    retryCount = 0;
                    stalledOrErrored = false;
                    updatePlayIcon();
                } else if (state == Player.STATE_ENDED) {
                    pbBuffering.setVisibility(View.GONE);
                    handler.removeCallbacks(bufferingWatchdog);
                    String trackUrl = getCanonicalUrl();
                    if (currentType != 0 && trackUrl != null) {
                        CatalogDb.get(PlayerActivity.this).clearProgress(trackUrl);
                        if (currentType == 2 && seriesName != null && !seriesName.trim().isEmpty()) {
                            if (!trackUrl.equals(smart90TriggeredUrl)) {
                                smart90TriggeredUrl = trackUrl;
                                SmartDownloadEngine.onEpisodeThreshold90(PlayerActivity.this, seriesName, trackUrl);
                            }
                            if (seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size()) {
                                CatalogDb.Item next = seriesEpisodes.get(epIndex + 1);
                                CatalogDb.get(PlayerActivity.this).saveProgress(next.url, 6000L, 0L);
                            }
                        }
                        CloudSyncHelper.pushNowAsync(PlayerActivity.this);
                    }
                    if (ApiClient.prefs(PlayerActivity.this).getBoolean("pref_auto_next", true)
                            && currentType == 2 && seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size()) {
                        playNextEp();
                    }
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                handler.removeCallbacks(bufferingWatchdog);
                if (player != null && currentType != 0) {
                    long cur = player.getCurrentPosition();
                    if (cur > 3000) lastGoodPos = cur;
                }
                triggerSmartReconnect(null);
            }
        });

        registerNetworkWatcher();
    }

    private void registerNetworkWatcher() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    handler.post(() -> {
                        if (stalledOrErrored && player != null && !isFinishing() && !isDestroyed()) {
                            retryCount = 0;
                            triggerSmartReconnect("Conexão restabelecida — retomando...");
                        }
                    });
                }
            };
            cm.registerDefaultNetworkCallback(netCallback);
        } catch (Exception ignored) { android.util.Log.w("SurubimApp", "SurubimApp err: " + ignored.getMessage()); }
    }

    private void triggerSmartReconnect(String customMsg) {
        if (player == null || currentUrl == null || isFinishing() || isDestroyed()) return;
        stalledOrErrored = true;
        if (retryCount < 6) {
            retryCount++;
            long delay = Math.min(5000L, 1000L * retryCount);
            if (customMsg != null) {
                Toast.makeText(this, customMsg, Toast.LENGTH_SHORT).show();
            } else if (retryCount <= 3) {
                Toast.makeText(this, "Oscilação de rede — reconectando (" + retryCount + "/6)...", Toast.LENGTH_SHORT).show();
            }
            pbBuffering.setVisibility(View.VISIBLE);
            handler.postDelayed(() -> {
                if (player == null || isFinishing() || isDestroyed()) return;
                player.stop();
                player.setMediaItem(buildCinemaMediaItem(currentUrl));
                player.prepare();
                if (currentType != 0 && lastGoodPos > 3000) {
                    player.setSeekParameters(SeekParameters.CLOSEST_SYNC);
                    player.seekTo(lastGoodPos);
                }
                player.play();
            }, delay);
        } else {
            pbBuffering.setVisibility(View.GONE);
            Toast.makeText(this, "Sinal indisponível no momento. Aguardando rede ou toque em Voltar.", Toast.LENGTH_LONG).show();
        }
    }

    private void playUrl(String title, String url, String logo, String grp) {
        playUrlWithCanonical(title, url, url, logo, grp);
    }

    private void playUrlWithCanonical(String title, String url, String canonicalUrl, String logo, String grp) {
        if (player == null || url == null) return;
        currentTitle = title;
        currentUrl = url;
        currentCanonicalUrl = (canonicalUrl != null && !canonicalUrl.isEmpty()) ? canonicalUrl : url;
        currentLogo = logo;
        if (grp != null && !grp.isEmpty()) currentGroup = grp;
        retryCount = 0;
        stalledOrErrored = false;
        lastGoodPos = 0L;
        lastKnownDurMs = 0L;
        tvTitle.setText(title != null ? title : "");
        pbBuffering.setVisibility(View.VISIBLE);

        String trackUrl = getCanonicalUrl();
        if (currentType == 0) {
            CatalogDb.get(this).recordLiveRecent(trackUrl, title, logo, currentGroup);
            ApiClient.prefs(this).edit()
                    .putString("last_live_url", trackUrl)
                    .putString("last_live_title", title != null ? title : "")
                    .putString("last_live_logo", logo != null ? logo : "")
                    .putString("last_live_group", currentGroup != null ? currentGroup : "")
                    .apply();
        }
        if (scrubPreview != null) scrubPreview.setMediaSource(url);
        player.setSeekParameters(SeekParameters.CLOSEST_SYNC);
        player.setMediaItem(buildCinemaMediaItem(url));
        player.prepare();
        if (currentType != 0) {
            if (startFromZero) {
                startFromZero = false;
                CatalogDb.get(this).clearProgress(trackUrl);
            } else {
                long saved = CatalogDb.get(this).getProgress(trackUrl);
                if (saved > 10000) player.seekTo(saved);
            }
        }
        player.play();
        handler.removeCallbacks(smartTick);
        if (currentType == 2) {
            handler.postDelayed(smartTick, 15000L);
        }
    }

    private void savePos() {
        String trackUrl = getCanonicalUrl();
        if (player != null && currentType != 0 && trackUrl != null) {
            long pos = player.getCurrentPosition();
            long dur = player.getDuration();
            if (currentType == 2 && dur > 60000L && pos > 0L && !trackUrl.startsWith("file://")
                    && seriesName != null && !seriesName.trim().isEmpty()) {
                double ratio = (double) pos / (double) dur;
                int curSeason = 0, curEp = 0;
                if (seriesEpisodes != null && epIndex >= 0 && epIndex < seriesEpisodes.size()) {
                    CatalogDb.Item ep = seriesEpisodes.get(epIndex);
                    if (ep != null) { curSeason = ep.season; curEp = ep.episode; }
                }
                if (ratio >= 0.75 && !trackUrl.equals(smart75TriggeredUrl)) {
                    smart75TriggeredUrl = trackUrl;
                    SmartDownloadEngine.onEpisodeThreshold75(this, seriesName, trackUrl, curSeason, curEp);
                }
                if (ratio >= 0.90 && !trackUrl.equals(smart90TriggeredUrl)) {
                    smart90TriggeredUrl = trackUrl;
                    SmartDownloadEngine.onEpisodeThreshold90(this, seriesName, trackUrl);
                }
            }
            if (dur > 0 && pos >= (long) (dur * 0.92)) {
                CatalogDb.get(this).clearProgress(trackUrl);
                if (currentType == 2 && seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size()) {
                    CatalogDb.Item next = seriesEpisodes.get(epIndex + 1);
                    CatalogDb.get(this).saveProgress(next.url, 6000L, 0L);
                }
                CloudSyncHelper.pushNowAsync(this);
            } else if (pos > 5000 && dur > 0) {
                CatalogDb.get(this).saveProgress(trackUrl, pos, dur);
                CloudSyncHelper.pushNowAsync(this);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(smartTick);
        savePos();
        if (player != null) player.pause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        if (scrubPreview != null) { scrubPreview.release(); scrubPreview = null; }
        savePos();
        try {
            if (netCallback != null) {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
                netCallback = null;
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimApp", "SurubimApp err: " + ignored.getMessage()); }
        if (player != null) { player.release(); player = null; }
    }

    private static String fmtTime(long ms) {
        long s = ms / 1000L;
        long h = s / 3600L, m = (s % 3600L) / 60L, sec = s % 60L;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
                : String.format(Locale.US, "%02d:%02d", m, sec);
    }

    private static final Pattern CAT_PREFIX_RE = Pattern.compile("(?i)^(?:canais|canal|filmes|filme|s[eé]ries|s[eé]rie|tv|ao\\s+vivo)\\s*(?:[|\\-–—:•·/]+\\s*)+");

    private static String cleanGroup(String raw) {
        if (raw == null) return "";
        String c = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        String stripped = CAT_PREFIX_RE.matcher(c).replaceFirst("").trim();
        if (!stripped.isEmpty()) c = stripped;
        c = LEAD_DOTS.matcher(c).replaceFirst("").trim();
        return c.isEmpty() ? raw.trim() : c;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private class DrawerAdapter extends RecyclerView.Adapter<DrawerAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            TextView tv;
            VH(TextView v) { super(v); this.tv = v; }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            TextView tv = new TextView(PlayerActivity.this);
            tv.setTextSize(13.5f);
            tv.setPadding(dp(12), dp(11), dp(12), dp(11));
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            tv.setLayoutParams(lp);
            return new VH(tv);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            CatalogDb.Item it = liveChannels.get(position);
            boolean active = currentUrl != null && currentUrl.equals(it.url);
            h.tv.setText(it.name);
            h.tv.setTextColor(active ? Color.parseColor("#E5B853") : Color.WHITE);
            h.tv.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
            h.tv.setBackgroundResource(active ? R.drawable.bg_card : 0);
            h.tv.setOnClickListener(v -> {
                channelDrawer.setVisibility(View.GONE);
                switchLive(it.name, it.url, it.logo, it.grp, position);
                hideSystemBars();
            });
        }
        @Override
        public int getItemCount() { return liveChannels == null ? 0 : liveChannels.size(); }
    }

    private MediaItem buildCinemaMediaItem(String rawUrl) {
        String resolved = ProfileManager.rewriteUrl(PlayerActivity.this, rawUrl);
        MediaItem.Builder mb = new MediaItem.Builder().setUri(resolved);
        if (currentType == 0) {
            mb.setLiveConfiguration(new MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(6000L)
                    .setMinOffsetMs(3500L)
                    .setMaxOffsetMs(15000L)
                    .setMinPlaybackSpeed(0.97f)
                    .setMaxPlaybackSpeed(1.03f)
                    .build());
        }
        return mb.build();
    }
}
