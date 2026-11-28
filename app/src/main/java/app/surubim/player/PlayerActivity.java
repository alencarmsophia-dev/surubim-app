package app.surubim.player;

import android.content.SharedPreferences;
import android.content.Context;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.Rational;
import android.os.Build;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.app.PictureInPictureParams;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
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
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Player Cinema Minimalista (v2.3):
 * - Início mais rápido (buffer inicial otimizado para 800ms no modo Rápido)
 * - Controles 100% vetoriais originais (zero botões genéricos de texto)
 * - Duplo toque nas laterais para avançar/voltar 10s
 * - Suporte nativo a streaming online (HTTP/HLS) e arquivos offline locais (file://)
 */
public class PlayerActivity extends AppCompatActivity {
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");
    private static final String[] ASPECT_NAMES = {"Ajustar", "Preencher", "Zoom"};

    private ExoPlayer player;
    private PlayerView playerView;
    private View hudDim;
    private LinearLayout topBar, centerControls, bottomHud, channelDrawer, nextEpPill;
    private FrameLayout btnUnlockWrap;
    private ImageButton btnPlayPause, btnPrevCh, btnChannels, btnAspect, btnLock;
    private TextView tvTitle, tvSub, tvPos, tvDur, tvSeekHint, tvDrawerTitle;
    private ProgressBar pbBuffering;
    private SeekBar seekBar;
    private ScrubPreviewHelper scrubPreview;
    private long scrubStartMs = 0L;
    private long pendingLiveScrubMs = -1L;
    private final Runnable liveScrubTask = () -> {
        if (this.userSeeking && player != null && pendingLiveScrubMs >= 0 && (scrubPreview == null || !scrubPreview.isLocalMode())) {
            player.setSeekParameters(SeekParameters.PREVIOUS_SYNC);
            player.seekTo(pendingLiveScrubMs);
            if (scrubPreview != null) scrubPreview.setOnlineHint("Prévia na tela");
        }
    };
    private RecyclerView rvDrawer;
    private DrawerAdapter drawerAdapter;

    private boolean hudVisible = false, screenLocked = false, userSeeking = false, startFromZero = false;
    private LinearLayout gestureHud;
    private TextView tvGestureLabel;
    private ProgressBar pbGesture;
    private float gStartX = 0f, gStartY = 0f, gInitBright = 0.5f;
    private int gMode = 0, gInitVol = 0, gMaxVol = 15; // 0=none, 1=bright, 2=vol
    private String currentUrl, currentTitle, currentGroup, currentLogo, seriesName;
    private String prevLiveUrl, prevLiveTitle, prevLiveLogo, prevLiveGroup;
    private int currentType, resizeModeIndex = 0, liveIndex = -1, epIndex = -1, retryCount = 0;
    private long lastGoodPos = 0L;
    private boolean stalledOrErrored = false;
    private ConnectivityManager.NetworkCallback netCallback;
    private List<CatalogDb.Item> liveChannels, seriesEpisodes;
    private String[] qualLabels, qualUrls;
    private int qualIdx = 0;
    private TextView btnQuality, btnSleep, btnPip;
    private boolean wasInPipMode = false;
    private int sleepModeIdx = 0; // 0=Off, 1=30m, 2=60m, 3=90m, 4=Fim do ep.
    private final String[] sleepLabels = {"Sleep", "30m", "60m", "90m", "Fim ep."};
    private final long[] sleepDurationsMs = {0L, 30L * 60000L, 60L * 60000L, 90L * 60000L, 0L};
    private final Runnable sleepExpireRunnable = () -> {
        if (!isFinishing() && !isDestroyed()) {
            Toast.makeText(PlayerActivity.this, "Sleep Timer concluído — reprodução encerrada", Toast.LENGTH_LONG).show();
            finish();
        }
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideHudTask = this::hideHud;
    private final Runnable bufferingWatchdog = () -> {
        if (player != null && !isFinishing() && !isDestroyed() && player.getPlaybackState() == Player.STATE_BUFFERING) {
            triggerSmartReconnect("Conexão instável — reconectando...");
        }
    };
    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (hudVisible && player != null && currentType != 0 && !userSeeking) {
                long pos = Math.max(0, player.getCurrentPosition());
                if (pos > 3000) lastGoodPos = pos;
                long dur = Math.max(0, player.getDuration());
                if (dur > 0) {
                    seekBar.setMax((int) Math.min(Integer.MAX_VALUE, dur / 1000L));
                    seekBar.setProgress((int) Math.min(Integer.MAX_VALUE, pos / 1000L));
                    tvPos.setText(fmtTime(pos));
                    tvDur.setText(fmtTime(dur));
                }
            }
            if (hudVisible) handler.postDelayed(this, 800);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (screenLocked) {
                    Toast.makeText(PlayerActivity.this, "Tela bloqueada — toque no cadeado para desbloquear", Toast.LENGTH_SHORT).show();
                    return;
                }
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
            }
        });

        currentTitle = getIntent().getStringExtra("title");
        currentUrl = getIntent().getStringExtra("url");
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

        // Camada de gestos: toque simples alterna HUD, duplo toque esquerdo/direito avança/volta 10s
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
                showSeekFeedback(right ? "+10s" : "-10s");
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
                    float dy = gStartY - ev.getY(); // para cima = positivo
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
        hudDim.setBackgroundColor(Color.parseColor("#5A000000"));
        hudDim.setVisibility(View.GONE);
        root.addView(hudDim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Spinner minimalista dourado
        pbBuffering = new ProgressBar(this);
        pbBuffering.getIndeterminateDrawable().setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
        root.addView(pbBuffering, new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER));

        // Feedback fugaz de duplo toque (-10s / +10s)
        tvSeekHint = new TextView(this);
        tvSeekHint.setTextColor(Color.WHITE);
        tvSeekHint.setTextSize(15);
        tvSeekHint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvSeekHint.setBackgroundResource(R.drawable.bg_glass_btn);
        tvSeekHint.setPadding(dp(18), dp(8), dp(18), dp(8));
        tvSeekHint.setVisibility(View.GONE);
        root.addView(tvSeekHint, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Indicador elegante de Brilho / Volume
        gestureHud = new LinearLayout(this);
        gestureHud.setOrientation(LinearLayout.VERTICAL);
        gestureHud.setGravity(Gravity.CENTER);
        gestureHud.setBackgroundResource(R.drawable.bg_glass_card);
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
        pbGesture.getProgressDrawable().setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams pglp = new LinearLayout.LayoutParams(dp(140), dp(5));
        pglp.topMargin = dp(8);
        gestureHud.addView(pbGesture, pglp);
        root.addView(gestureHud, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Botão minimalista de desbloquear tela (quando bloqueada)
        btnUnlockWrap = new FrameLayout(this);
        btnUnlockWrap.setBackgroundResource(R.drawable.bg_player_center_btn);
        ImageView icUn = new ImageView(this);
        icUn.setImageResource(R.drawable.ic_unlock);
        icUn.setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
        btnUnlockWrap.addView(icUn, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        btnUnlockWrap.setVisibility(View.GONE);
        btnUnlockWrap.setOnClickListener(v -> {
            screenLocked = false;
            btnUnlockWrap.setVisibility(View.GONE);
            showHud();
        });
        FrameLayout.LayoutParams ulp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
        ulp.setMargins(0, dp(20), dp(22), 0);
        root.addView(btnUnlockWrap, ulp);

        // Barra superior minimalista (Voltar + Título + Ícones de ação)
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#CC07090E"), Color.TRANSPARENT}));
        topBar.setPadding(dp(18), dp(16), dp(18), dp(24));
        topBar.setVisibility(View.GONE);

        ImageButton btnBack = makeIconBtn(R.drawable.ic_back, v -> finish());
        topBar.addView(btnBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(14), 0, dp(12), 0);

        tvTitle = new TextView(this);
        tvTitle.setText(currentTitle != null ? currentTitle : "");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(16);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleCol.addView(tvTitle);

        tvSub = new TextView(this);
        tvSub.setTextColor(Color.parseColor("#D9A441"));
        tvSub.setTextSize(11);
        tvSub.setLetterSpacing(0.1f);
        tvSub.setTypeface(Typeface.DEFAULT_BOLD);
        String grpClean = cleanGroup(currentGroup);
        if (currentType == 0) {
            tvSub.setText(grpClean.isEmpty() ? "AO VIVO" : ("AO VIVO  ·  " + grpClean.toUpperCase(Locale.ROOT)));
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
        ImageButton btnCastTop = makeIconBtn(R.drawable.ic_cast, v -> {
            if (player != null) player.pause();
            ExternalPlayerHelper.show(this, currentTitle, currentUrl, currentType, currentGroup, currentLogo, seriesName != null ? seriesName : "");
            resetHudTimer();
        });
        if (currentType == 0 && qualLabels != null && qualUrls != null && qualLabels.length > 1) {
            btnQuality = new TextView(this);
            btnQuality.setText(qualLabels[0]);
            btnQuality.setGravity(Gravity.CENTER);
            btnQuality.setTextColor(Color.parseColor("#D9A441"));
            btnQuality.setTextSize(11.5f);
            btnQuality.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            btnQuality.setBackgroundResource(R.drawable.bg_glass_btn);
            btnQuality.setPadding(dp(12), 0, dp(12), 0);
            btnQuality.setOnClickListener(v -> {
                qualIdx = (qualIdx + 1) % qualLabels.length;
                btnQuality.setText(qualLabels[qualIdx]);
                Toast.makeText(this, "Qualidade: " + qualLabels[qualIdx], Toast.LENGTH_SHORT).show();
                playUrl(currentTitle, qualUrls[qualIdx], currentLogo, currentGroup);
                resetHudTimer();
            });
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            qlp.leftMargin = dp(8);
            topBar.addView(btnQuality, qlp);

        btnSleep = new TextView(this);
        btnSleep.setText(sleepLabels[0]);
        btnSleep.setGravity(Gravity.CENTER);
        btnSleep.setTextColor(Color.parseColor("#CFD6E4"));
        btnSleep.setTextSize(11.5f);
        btnSleep.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        btnSleep.setBackgroundResource(R.drawable.bg_glass_btn);
        btnSleep.setPadding(dp(11), 0, dp(11), 0);
        btnSleep.setOnClickListener(v -> {
            handler.removeCallbacks(sleepExpireRunnable);
            sleepModeIdx = (sleepModeIdx + 1) % sleepLabels.length;
            btnSleep.setText(sleepLabels[sleepModeIdx]);
            btnSleep.setTextColor(sleepModeIdx == 0 ? Color.parseColor("#CFD6E4") : Color.parseColor("#D9A441"));
            if (sleepDurationsMs[sleepModeIdx] > 0L) {
                handler.postDelayed(sleepExpireRunnable, sleepDurationsMs[sleepModeIdx]);
                Toast.makeText(this, "Sleep Timer: desliga em " + sleepLabels[sleepModeIdx], Toast.LENGTH_SHORT).show();
            } else if (sleepModeIdx == 4) {
                Toast.makeText(this, "Sleep Timer: encerra ao fim deste vídeo", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Sleep Timer desativado", Toast.LENGTH_SHORT).show();
            }
            resetHudTimer();
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        slp.leftMargin = dp(8);
        topBar.addView(btnSleep, slp);

        if (Build.VERSION.SDK_INT >= 26 && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            btnPip = new TextView(this);
            btnPip.setText("PiP");
            btnPip.setGravity(Gravity.CENTER);
            btnPip.setTextColor(Color.parseColor("#CFD6E4"));
            btnPip.setTextSize(11.5f);
            btnPip.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            btnPip.setBackgroundResource(R.drawable.bg_glass_btn);
            btnPip.setPadding(dp(11), 0, dp(11), 0);
            btnPip.setOnClickListener(v -> enterPipMode());
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            plp.leftMargin = dp(8);
            topBar.addView(btnPip, plp);
        }
        }
        addTopIcon(topBar, btnCastTop);

        btnAspect = makeIconBtn(R.drawable.ic_aspect, v -> {
            resizeModeIndex = (resizeModeIndex + 1) % 3;
            applyAspect();
            Toast.makeText(this, "Tela: " + ASPECT_NAMES[resizeModeIndex], Toast.LENGTH_SHORT).show();
            resetHudTimer();
        });
        addTopIcon(topBar, btnAspect);

        btnLock = makeIconBtn(R.drawable.ic_lock, v -> {
            screenLocked = true;
            hideHud();
            Toast.makeText(this, "Tela bloqueada", Toast.LENGTH_SHORT).show();
        });
        addTopIcon(topBar, btnLock);

        root.addView(topBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Controles centrais minimalistas (-10s | Play/Pause | +10s)
        centerControls = new LinearLayout(this);
        centerControls.setOrientation(LinearLayout.HORIZONTAL);
        centerControls.setGravity(Gravity.CENTER);
        centerControls.setVisibility(View.GONE);

        if (currentType != 0) {
            ImageButton btnRew = makeCircleTransport(R.drawable.ic_rew_10, 56, 12, v -> {
                seekRel(-10000L);
                resetHudTimer();
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(56), dp(56));
            rlp.rightMargin = dp(42);
            centerControls.addView(btnRew, rlp);
        }

        btnPlayPause = makeCircleTransport(R.drawable.ic_pause_large, 68, 12, v -> {
            if (player != null) {
                if (player.isPlaying()) player.pause(); else player.play();
                updatePlayIcon();
                resetHudTimer();
            }
        });
        centerControls.addView(btnPlayPause, new LinearLayout.LayoutParams(dp(68), dp(68)));

        if (currentType != 0) {
            ImageButton btnFwd = makeCircleTransport(R.drawable.ic_fwd_10, 56, 12, v -> {
                seekRel(10000L);
                resetHudTimer();
            });
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(56), dp(56));
            flp.leftMargin = dp(42);
            centerControls.addView(btnFwd, flp);
        }

        root.addView(centerControls, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Barra inferior minimalista (apenas linha do tempo + próximo episódio quando houver)
        bottomHud = new LinearLayout(this);
        bottomHud.setOrientation(LinearLayout.VERTICAL);
        bottomHud.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Color.parseColor("#DD07090E"), Color.TRANSPARENT}));
        bottomHud.setPadding(dp(20), dp(26), dp(20), dp(18));
        bottomHud.setVisibility(View.GONE);

        if (currentType != 0) {
            LinearLayout seekRow = new LinearLayout(this);
            seekRow.setOrientation(LinearLayout.HORIZONTAL);
            seekRow.setGravity(Gravity.CENTER_VERTICAL);

            tvPos = new TextView(this);
            tvPos.setText("00:00");
            tvPos.setTextColor(Color.WHITE);
            tvPos.setTextSize(12);
            tvPos.setTypeface(Typeface.MONOSPACE);
            seekRow.addView(tvPos);

            seekBar = new SeekBar(this);
            seekBar.getProgressDrawable().setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
            seekBar.setThumb(getDrawable(R.drawable.bg_player_seek_thumb));
            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    long targetMs = progress * 1000L;
                    long durMs = (player != null && player.getDuration() > 0) ? player.getDuration() : (sb.getMax() * 1000L);
                    tvPos.setText(fmtTime(targetMs));
                    if (scrubPreview != null) {
                        scrubPreview.onScrubMove(sb, targetMs, scrubStartMs, durMs);
                        if (!scrubPreview.isLocalMode()) {
                            pendingLiveScrubMs = targetMs;
                            handler.removeCallbacks(liveScrubTask);
                            handler.postDelayed(liveScrubTask, 420);
                        }
                    }
                }
                @Override
                public void onStartTrackingTouch(SeekBar sb) {
                    userSeeking = true;
                    handler.removeCallbacks(hideHudTask);
                    handler.removeCallbacks(liveScrubTask);
                    scrubStartMs = player != null ? Math.max(0L, player.getCurrentPosition()) : (sb.getProgress() * 1000L);
                    long durMs = (player != null && player.getDuration() > 0) ? player.getDuration() : (sb.getMax() * 1000L);
                    if (scrubPreview != null) scrubPreview.onScrubStart(sb, scrubStartMs, durMs);
                }
                @Override
                public void onStopTrackingTouch(SeekBar sb) {
                    userSeeking = false;
                    handler.removeCallbacks(liveScrubTask);
                    pendingLiveScrubMs = -1L;
                    if (scrubPreview != null) scrubPreview.onScrubEnd();
                    if (player != null) {
                        player.setSeekParameters(SeekParameters.DEFAULT);
                        player.seekTo(sb.getProgress() * 1000L);
                    }
                    resetHudTimer();
                }
            });
            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            sblp.setMargins(dp(12), 0, dp(12), 0);
            seekRow.addView(seekBar, sblp);

            tvDur = new TextView(this);
            tvDur.setText("00:00");
            tvDur.setTextColor(Color.parseColor("#9AA3B5"));
            tvDur.setTextSize(12);
            tvDur.setTypeface(Typeface.MONOSPACE);
            seekRow.addView(tvDur);

            bottomHud.addView(seekRow);

            // Pill discreta de Próximo Episódio (só aparece em séries quando há próximo ep.)
            nextEpPill = new LinearLayout(this);
            nextEpPill.setOrientation(LinearLayout.HORIZONTAL);
            nextEpPill.setGravity(Gravity.CENTER);
            nextEpPill.setBackgroundResource(R.drawable.bg_gold_pill);
            nextEpPill.setPadding(dp(14), dp(7), dp(16), dp(7));
            nextEpPill.setVisibility(View.GONE);
            nextEpPill.setOnClickListener(v -> playNextEp());
            ImageView icNx = new ImageView(this);
            icNx.setImageResource(R.drawable.ic_next_ep);
            nextEpPill.addView(icNx, new LinearLayout.LayoutParams(dp(14), dp(14)));
            TextView tvNx = new TextView(this);
            tvNx.setText("Próximo episódio");
            tvNx.setTextColor(Color.parseColor("#120E08"));
            tvNx.setTextSize(12);
            tvNx.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvNx.setPadding(dp(6), 0, 0, 0);
            nextEpPill.addView(tvNx);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.gravity = Gravity.END;
            nlp.topMargin = dp(10);
            bottomHud.addView(nextEpPill, nlp);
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
            channelDrawer.setBackgroundColor(Color.parseColor("#F00A0D14"));
            channelDrawer.setPadding(dp(16), dp(18), dp(14), dp(16));
            channelDrawer.setVisibility(View.GONE);
            tvDrawerTitle = new TextView(this);
            tvDrawerTitle.setText(cleanGroup(currentGroup));
            tvDrawerTitle.setTextColor(Color.parseColor("#D9A441"));
            tvDrawerTitle.setTextSize(14);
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

    private ImageButton makeIconBtn(int resId, View.OnClickListener click) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(resId);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setColorFilter(Color.parseColor("#F5F7FB"), PorterDuff.Mode.SRC_IN);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setOnClickListener(v -> {
            v.animate().scaleX(0.86f).scaleY(0.86f).setDuration(75)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(110).start()).start();
            if (click != null) click.onClick(v);
        });
        return b;
    }

    private void addTopIcon(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(40));
        lp.leftMargin = dp(10);
        row.addView(v, lp);
    }

    private ImageButton makeCircleTransport(int resId, int sizeDp, int padDp, View.OnClickListener click) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(resId);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setColorFilter(Color.parseColor("#F5F7FB"), PorterDuff.Mode.SRC_IN);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int p = dp(padDp);
        b.setPadding(p, p, p, p);
        b.setOnClickListener(v -> {
            v.animate().scaleX(0.86f).scaleY(0.86f).setDuration(75)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()).start();
            if (click != null) click.onClick(v);
        });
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
        gestureHud.animate().alpha(0f).setStartDelay(550).setDuration(260)
                .withEndAction(() -> gestureHud.setVisibility(View.GONE)).start();
    }

    private void showSeekFeedback(String txt) {
        tvSeekHint.setText(txt);
        tvSeekHint.setAlpha(1f);
        tvSeekHint.setVisibility(View.VISIBLE);
        tvSeekHint.animate().cancel();
        tvSeekHint.animate().alpha(0f).setStartDelay(500).setDuration(280).withEndAction(() -> tvSeekHint.setVisibility(View.GONE)).start();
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
        hudDim.setVisibility(View.VISIBLE);
        topBar.setVisibility(View.VISIBLE);
        centerControls.setVisibility(View.VISIBLE);
        bottomHud.setVisibility(View.VISIBLE);
        updatePlayIcon();
        updateButtons();
        handler.removeCallbacks(progressTick);
        handler.post(progressTick);
        resetHudTimer();
    }

    private void hideHud() {
        hudVisible = false;
        hudDim.setVisibility(View.GONE);
        topBar.setVisibility(View.GONE);
        centerControls.setVisibility(View.GONE);
        bottomHud.setVisibility(View.GONE);
        handler.removeCallbacks(hideHudTask);
        handler.removeCallbacks(progressTick);
        hideSystemBars();
    }

    private void resetHudTimer() {
        handler.removeCallbacks(hideHudTask);
        handler.postDelayed(hideHudTask, 4000);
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
        String localUri = DownloadManagerHelper.get(this).getCompletedPlayableUri(next.url);
        playUrl(prefix + next.name, localUri != null ? localUri : next.url, next.logo, next.grp);
    }

    private void initPlayer() {
        int bp = ApiClient.prefs(this).getInt("pref_buffer", 0);
        // Buffer inteligente separado por tipo:
        // - Filmes/Séries: início rápido (1.2s-2.6s) + reserva profunda de 30s a 90s adiante + 15s para trás
        // - Ao Vivo: zapping rápido + colchão anti-oscilação (12s a 35s)
        int minB, maxB, playB, rebufB, bufBytes, backB;
        if (currentType == 0) {
            minB = bp == 2 ? 22000 : (bp == 1 ? 16000 : 12000);
            maxB = bp == 2 ? 45000 : (bp == 1 ? 38000 : 32000);
            playB = bp == 2 ? 2800 : (bp == 1 ? 1800 : 1200);
            rebufB = bp == 2 ? 5000 : (bp == 1 ? 3800 : 3000);
            bufBytes = (bp == 2 ? 32 : 24) * 1024 * 1024;
            backB = 0;
        } else {
            minB = bp == 2 ? 45000 : (bp == 1 ? 35000 : 30000);
            maxB = bp == 2 ? 120000 : (bp == 1 ? 95000 : 80000);
            playB = bp == 2 ? 2600 : (bp == 1 ? 1800 : 1200);
            rebufB = bp == 2 ? 5500 : (bp == 1 ? 4200 : 3500);
            bufBytes = (bp == 2 ? 80 : 64) * 1024 * 1024;
            backB = 15000;
        }

        DefaultLoadControl lc = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(minB, maxB, playB, rebufB)
                .setBackBuffer(backB, true)
                .setTargetBufferBytes(bufBytes)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build();

        DefaultHttpDataSource.Factory hf = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(12000)
                .setReadTimeoutMs(18000)
                .setKeepPostFor302Redirects(true)
                .setUserAgent("Mozilla/5.0 (Linux; Android) Surubim/2.7");

        DefaultMediaSourceFactory msf = new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, hf))
                .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(6));

        DefaultRenderersFactory rf = new DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true);

        player = new ExoPlayer.Builder(this, rf)
                .setLoadControl(lc)
                .setMediaSourceFactory(msf)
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
                    if (currentType != 0 && currentUrl != null) {
                        CatalogDb.get(PlayerActivity.this).clearProgress(currentUrl);
                        if (currentType == 2 && seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size()) {
                            CatalogDb.Item next = seriesEpisodes.get(epIndex + 1);
                            CatalogDb.get(PlayerActivity.this).saveProgress(next.url, 6000L, 0L);
                        }
                        CloudSyncHelper.pushNowAsync(PlayerActivity.this);
                    }
                    if (sleepModeIdx == 4) {
                        Toast.makeText(PlayerActivity.this, "Sleep Timer: vídeo concluído", Toast.LENGTH_SHORT).show();
                        finish();
                        return;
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
        } catch (Exception ignored) {}
    }

    private void triggerSmartReconnect(String customMsg) {
        if (player == null || currentUrl == null || isFinishing() || isDestroyed()) return;
        stalledOrErrored = true;
        if (retryCount < 6) {
            retryCount++;
            long delay = Math.min(5000L, 1000L * retryCount);
            if (customMsg != null) {
                Toast.makeText(this, customMsg, Toast.LENGTH_SHORT).show();
            } else if (currentType != 0 && retryCount <= 2) {
                Toast.makeText(this, "Oscilação de rede — reconectando...", Toast.LENGTH_SHORT).show();
            }
            pbBuffering.setVisibility(View.VISIBLE);
            handler.postDelayed(() -> {
                if (player == null || isFinishing() || isDestroyed()) return;
                player.stop();
                player.setMediaItem(MediaItem.fromUri(currentUrl));
                player.prepare();
                if (currentType != 0 && lastGoodPos > 3000) {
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
        if (player == null || url == null) return;
        currentTitle = title; currentUrl = url; currentLogo = logo;
        if (grp != null && !grp.isEmpty()) currentGroup = grp;
        retryCount = 0;
        stalledOrErrored = false;
        lastGoodPos = 0L;
        tvTitle.setText(title != null ? title : "");
        pbBuffering.setVisibility(View.VISIBLE);

        if (currentType == 0) {
            CatalogDb.get(this).recordLiveRecent(url, title, logo, currentGroup);
            ApiClient.prefs(this).edit()
                    .putString("last_live_url", url)
                    .putString("last_live_title", title != null ? title : "")
                    .putString("last_live_logo", logo != null ? logo : "")
                    .putString("last_live_group", currentGroup != null ? currentGroup : "")
                    .apply();
        }
        if (scrubPreview != null) scrubPreview.setMediaSource(url);
        player.setMediaItem(MediaItem.fromUri(url));
        player.prepare();
        if (currentType != 0) {
            if (startFromZero) {
                startFromZero = false;
                CatalogDb.get(this).clearProgress(url);
            } else {
                long saved = CatalogDb.get(this).getProgress(url);
                if (saved > 10000) player.seekTo(saved);
            }
        }
        player.play();
    }

    private void savePos() {
        if (player != null && currentType != 0 && currentUrl != null) {
            long pos = player.getCurrentPosition();
            long dur = player.getDuration();
            if (dur > 0 && pos >= (long) (dur * 0.92)) {
                CatalogDb.get(this).clearProgress(currentUrl);
                if (currentType == 2 && seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size()) {
                    CatalogDb.Item next = seriesEpisodes.get(epIndex + 1);
                    CatalogDb.get(this).saveProgress(next.url, 6000L, 0L);
                }
                CloudSyncHelper.pushNowAsync(this);
            } else if (pos > 5000 && dur > 0) {
                CatalogDb.get(this).saveProgress(currentUrl, pos, dur);
                CloudSyncHelper.pushNowAsync(this);
            }
        }
    }

    private void enterPipMode() {
        if (Build.VERSION.SDK_INT < 26) return;
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return;
        try {
            if (hudDim != null) hudDim.setVisibility(View.GONE);
            if (topBar != null) topBar.setVisibility(View.GONE);
            if (centerControls != null) centerControls.setVisibility(View.GONE);
            if (bottomHud != null) bottomHud.setVisibility(View.GONE);
            if (channelDrawer != null) channelDrawer.setVisibility(View.GONE);
            if (nextEpPill != null) nextEpPill.setVisibility(View.GONE);
            if (btnUnlockWrap != null) btnUnlockWrap.setVisibility(View.GONE);
            PictureInPictureParams params = new PictureInPictureParams.Builder()
                    .setAspectRatio(new Rational(16, 9))
                    .build();
            enterPictureInPictureMode(params);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (Build.VERSION.SDK_INT >= 26 && player != null && player.isPlaying() && !isFinishing()) {
            enterPipMode();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        wasInPipMode = isInPictureInPictureMode;
        if (isInPictureInPictureMode) {
            if (hudDim != null) hudDim.setVisibility(View.GONE);
            if (topBar != null) topBar.setVisibility(View.GONE);
            if (centerControls != null) centerControls.setVisibility(View.GONE);
            if (bottomHud != null) bottomHud.setVisibility(View.GONE);
            if (channelDrawer != null) channelDrawer.setVisibility(View.GONE);
            if (nextEpPill != null) nextEpPill.setVisibility(View.GONE);
            if (btnUnlockWrap != null) btnUnlockWrap.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        savePos();
        boolean inPip = (Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode());
        if (!inPip && player != null) player.pause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        savePos();
        if (player != null) player.pause();
        if (wasInPipMode && !isFinishing()) {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(sleepExpireRunnable);
        handler.removeCallbacksAndMessages(null);
        if (scrubPreview != null) { scrubPreview.release(); scrubPreview = null; }
        savePos();
        try {
            if (netCallback != null) {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
                netCallback = null;
            }
        } catch (Exception ignored) {}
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
            h.tv.setTextColor(active ? Color.parseColor("#D9A441") : Color.WHITE);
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
}
