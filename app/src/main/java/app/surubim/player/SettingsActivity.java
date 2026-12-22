package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Central Nativa OLED Pura (#000000) de Conta e Configurações SURUBIM (v7):
 * - Preto OLED sólido #000000 + PixelFormat.RGBA_8888 (ZERO gradient banding / ZERO pixelização)
 * - ZERO caixas genéricas com bordas e ZERO AlertDialog cinza do sistema
 * - Switches nativos (SwitchCompat), bottom sheets nativos escuros e tela nativa cheia para Ativar TV
 */
public class SettingsActivity extends AppCompatActivity {
    public static volatile boolean pendingOpenDownloads = false;

    private static final String[] ASPECT_LABELS = {"Ajustar", "Preencher", "Zoom"};
    private static final String[] BUFFER_LABELS = {"Rápido", "Equilibrado", "Alto"};

    private String mode = "hub";
    private TextView valAspect, valBuffer, valPin, valUpdate;
    private SwitchCompat swAutoNext, swHideAdult;
    private boolean updatingSwitches = false;
    private LinearLayout hubProfilesRow;
    private ProfilePickerHelper.AvatarCrestView accountHeroAvatar;
    private java.io.File pendingUpdateApk;
    private java.util.concurrent.atomic.AtomicBoolean updateCancelFlag;
    private boolean updateDownloading = false;
    private TextView tvUpdStatus, tvUpdSub, tvUpdProgress, btnUpdAction;
    private android.widget.ProgressBar pbUpdBar;
    private String updRemoteName = "", updApkUrl = "", updNotes = "";
    private int updRemoteCode = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyEdgeToEdge();

        String m = getIntent().getStringExtra("mode");
        if ("account".equals(m)) mode = "account";
        else if ("settings".equals(m)) mode = "settings";
        else if ("activate_tv".equals(m)) mode = "activate_tv";
        else if ("update".equals(m)) mode = "update";
        else mode = "hub";

        if ("hub".equals(mode)) buildHubUi();
        else if ("account".equals(mode)) buildAccountUi();
        else if ("activate_tv".equals(mode)) buildActivateTvUi();
        else if ("update".equals(mode)) buildUpdateUi();
        else buildSettingsUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if ("hub".equals(mode) && hubProfilesRow != null) {
            renderHubProfiles();
        } else if ("account".equals(mode) && accountHeroAvatar != null) {
            ProfileManager.Profile ap = ProfileManager.getActiveDisplayProfile(this);
            if (ap != null) accountHeroAvatar.update(ap.color, ap.name, ap.avatar);
        } else if ("settings".equals(mode)) {
            refreshSettingsValues();
        } else if ("update".equals(mode) && pendingUpdateApk != null && pendingUpdateApk.exists() && !updateDownloading) {
            if (tvUpdStatus != null) tvUpdStatus.setText("Pronto para instalar");
            if (btnUpdAction != null) btnUpdAction.setText("Instalar agora");
        }
    }

    @Override
    protected void onDestroy() {
        if (updateCancelFlag != null) updateCancelFlag.set(true);
        super.onDestroy();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.surubim_slide_in_left, R.anim.surubim_slide_out_right);
    }

    private void applyEdgeToEdge() {
        Window w = getWindow();
        if (w == null) return;
        w.setFormat(PixelFormat.RGBA_8888);
        w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
    }

    /** Fundo preto OLED puro #000000: zero banding, zero pixelização, 100% nativo. */
    private LinearLayout createOledRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#000000"));
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        final int fallbackTop = resId > 0 ? getResources().getDimensionPixelSize(resId) : dp(28);
        root.setPadding(0, fallbackTop, 0, dp(16));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bot = insets.getSystemWindowInsetBottom();
            v.setPadding(0, top > 0 ? top : fallbackTop, 0, bot);
            return insets;
        });
        return root;
    }

    private LinearLayout buildHeader(String titleText) {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(10), dp(10), dp(20), dp(10));

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setColorFilter(Color.WHITE);
        btnBack.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btnBack.setPadding(dp(10), dp(10), dp(10), dp(10));
        btnBack.setBackground(null);
        btnBack.setOnClickListener(v -> finish());
        top.addView(btnBack, new LinearLayout.LayoutParams(dp(44), dp(44)));

        if (titleText != null && !titleText.isEmpty()) {
            TextView ttl = new TextView(this);
            ttl.setText(titleText);
            ttl.setTextColor(Color.WHITE);
            ttl.setTextSize(19.5f);
            ttl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            ttl.setPadding(dp(8), 0, 0, 0);
            top.addView(ttl);
        }
        return top;
    }

    // ==================== TELA 0: HUB UNIFICADO (OLED PURO MAX + GLOBOPLAY) ====================
    private void buildHubUi() {
        LinearLayout root = createOledRoot();
        root.addView(buildHeader(null));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(4), 0, dp(40));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Carrossel horizontal centralizado de perfis
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setFillViewport(true);

        LinearLayout centerWrap = new LinearLayout(this);
        centerWrap.setOrientation(LinearLayout.HORIZONTAL);
        centerWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        centerWrap.setPadding(dp(16), dp(8), dp(16), dp(8));

        hubProfilesRow = new LinearLayout(this);
        hubProfilesRow.setOrientation(LinearLayout.HORIZONTAL);
        hubProfilesRow.setGravity(Gravity.CENTER_VERTICAL);
        centerWrap.addView(hubProfilesRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hsv.addView(centerWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        renderHubProfiles();

        // Botões nativos "Editar perfil" + "Gerenciar perfis"
        LinearLayout profActions = new LinearLayout(this);
        profActions.setOrientation(LinearLayout.HORIZONTAL);
        profActions.setGravity(Gravity.CENTER);

        TextView btnEditNow = new TextView(this);
        btnEditNow.setText("Editar perfil");
        btnEditNow.setTextColor(Color.parseColor("#05070C"));
        btnEditNow.setTextSize(13.5f);
        btnEditNow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnEditNow.setGravity(Gravity.CENTER);
        btnEditNow.setPadding(dp(22), dp(11), dp(22), dp(11));
        GradientDrawable editPillBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#F6D98E"), Color.parseColor("#D9A441")}
        );
        editPillBg.setCornerRadius(dp(12));
        btnEditNow.setBackground(editPillBg);
        btnEditNow.setOnClickListener(v -> {
            ProfileManager.Profile ap = ProfileManager.getActiveDisplayProfile(this);
            ProfileEditActivity.launch(this, ap != null ? ap.id : "p1", () -> {
                if (!isFinishing() && !isDestroyed()) renderHubProfiles();
            });
        });
        profActions.addView(btnEditNow);

        if (ProfileManager.hasDualProfiles(this)) {
            TextView btnManage = new TextView(this);
            btnManage.setText("Gerenciar perfis");
            btnManage.setTextColor(Color.WHITE);
            btnManage.setTextSize(13.5f);
            btnManage.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            btnManage.setGravity(Gravity.CENTER);
            btnManage.setPadding(dp(20), dp(11), dp(20), dp(11));
            GradientDrawable pillBg = new GradientDrawable();
            pillBg.setColor(Color.parseColor("#1D1F26"));
            pillBg.setCornerRadius(dp(12));
            btnManage.setBackground(pillBg);
            btnManage.setOnClickListener(v -> ProfilePickerHelper.showPickerDialog(this, () -> {
                if (!isFinishing() && !isDestroyed()) {
                    renderHubProfiles();
                }
            }));
            LinearLayout.LayoutParams mgLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mgLp.leftMargin = dp(10);
            profActions.addView(btnManage, mgLp);
        }

        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.gravity = Gravity.CENTER_HORIZONTAL;
        mlp.topMargin = dp(18);
        mlp.bottomMargin = dp(28);
        col.addView(profActions, mlp);

        // Lista nativa limpa full-bleed (sem caixas pesadas com bordas)
        addHairlineDivider(col, 0);
        addNativeNavRow(col, "Configurações do aplicativo", null, false, v -> openSubScreen("settings"));
        addHairlineDivider(col, 22);
        addNativeNavRow(col, "Conta e assinatura", null, false, v -> openSubScreen("account"));
        addHairlineDivider(col, 22);
        addNativeNavRow(col, "Ativar TV por código", null, false, v -> openSubScreen("activate_tv"));
        addHairlineDivider(col, 22);
        addNativeNavRow(col, "Meus Downloads", null, false, v -> {
            pendingOpenDownloads = true;
            finish();
        });
        addHairlineDivider(col, 22);
        addNativeNavRow(col, "Sobre o SURUBIM", null, false, v -> ProfileSheetHelper.confirmOpenAbout(this));
        addHairlineDivider(col, 22);
        addNativeNavRow(col, "Sair", null, true, v -> ProfileSheetHelper.confirmLogout(this));
        addHairlineDivider(col, 0);

        // Rodapé silencioso nativo
        SharedPreferences sp = ApiClient.prefs(this);
        String username = sp.getString("username", "").trim();
        String exp = formatExpiry(sp.getString("expires_at", ""));

        TextView tvVer = new TextView(this);
        tvVer.setText("Versão do aplicativo " + getAppVersionName());
        tvVer.setTextColor(Color.parseColor("#737987"));
        tvVer.setTextSize(12.5f);
        tvVer.setPadding(dp(22), dp(26), dp(22), dp(3));
        col.addView(tvVer);

        if (!username.isEmpty()) {
            TextView tvSub = new TextView(this);
            tvSub.setText("@" + username + "  •  Válido até " + exp);
            tvSub.setTextColor(Color.parseColor("#4F5563"));
            tvSub.setTextSize(11.5f);
            tvSub.setPadding(dp(22), 0, dp(22), dp(8));
            col.addView(tvSub);
        }

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void renderHubProfiles() {
        if (hubProfilesRow == null) return;
        hubProfilesRow.removeAllViews();
        List<ProfileManager.Profile> profiles = ProfileManager.getProfiles(this);
        String activeId = ProfileManager.getActiveProfileId(this);

        for (int i = 0; i < profiles.size(); i++) {
            final ProfileManager.Profile pr = profiles.get(i);
            final boolean isActive = pr.id.equals(activeId);

            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(dp(12), dp(6), dp(12), dp(6));
            item.setClickable(true);
            item.setFocusable(true);

            int sz = dp(isActive ? 104 : 88);
            FrameLayout ringWrap = new FrameLayout(this);
            if (isActive) {
                GradientDrawable halo = new GradientDrawable();
                halo.setShape(GradientDrawable.RECTANGLE);
                halo.setCornerRadius(dp(22));
                halo.setStroke(dp(2), Color.parseColor(pr.isKids ? "#38BDF8" : "#FFFFFF"));
                halo.setColor(Color.TRANSPARENT);
                ringWrap.setBackground(halo);
                ringWrap.setPadding(dp(4), dp(4), dp(4), dp(4));
            }
            ProfilePickerHelper.AvatarCrestView av = new ProfilePickerHelper.AvatarCrestView(this, pr.color, pr.name, pr.avatar);
            av.setAlpha(isActive ? 1f : 0.70f);
            ringWrap.addView(av, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(sz, sz);
            avLp.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(ringWrap, avLp);

            TextView tvName = new TextView(this);
            tvName.setText(pr.name);
            tvName.setTextColor(Color.parseColor(isActive ? "#FFFFFF" : "#808694"));
            tvName.setTextSize(isActive ? 15f : 13.5f);
            tvName.setTypeface(Typeface.create("sans-serif-medium", isActive ? Typeface.BOLD : Typeface.NORMAL));
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(10);
            item.addView(tvName, nlp);

            item.setOnClickListener(v -> {
                if (isActive) {
                    ProfileEditActivity.launch(this, pr.id, () -> {
                        if (!isFinishing() && !isDestroyed()) renderHubProfiles();
                    });
                    return;
                }
                final boolean[] done = {false};
                ProfileManager.switchToProfile(this, pr.id, () -> {
                    if (done[0] || isFinishing() || isDestroyed()) return;
                    done[0] = true;
                    finish();
                });
            });

            hubProfilesRow.addView(item);
        }
    }

    private void openSubScreen(String subMode) {
        Intent i = new Intent(this, SettingsActivity.class);
        i.putExtra("mode", subMode);
        startActivity(i);
        overridePendingTransition(R.anim.surubim_slide_in_right, R.anim.surubim_slide_out_left);
    }

    // ==================== TELA 1: CONTA E ASSINATURA (OLED NATIVA SEM CAIXAS) ====================
    private void buildAccountUi() {
        LinearLayout root = createOledRoot();
        root.addView(buildHeader("Conta e assinatura"));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(8), 0, dp(40));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        SharedPreferences sp = ApiClient.prefs(this);
        String username = sp.getString("username", "-");
        String note = sp.getString("user_note", "").trim();
        String display = note.isEmpty() ? username : note;
        String exp = formatExpiry(sp.getString("expires_at", ""));
        String ver = getAppVersionName();
        String offlineUsed = DownloadManagerHelper.formatBytes(DownloadManagerHelper.get(this).getTotalStorageBytes());

        ProfileManager.Profile active = ProfileManager.getActiveDisplayProfile(this);
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(dp(22), dp(14), dp(22), dp(28));

        String avCol = active != null ? active.color : "gold";
        String avNam = active != null ? active.name : display;
        String avId  = active != null ? active.avatar : "orig:surubim";
        accountHeroAvatar = new ProfilePickerHelper.AvatarCrestView(this, avCol, avNam, avId);
        accountHeroAvatar.setOnClickListener(v -> ProfileEditActivity.launch(
                this, active != null ? active.id : "p1", null));
        hero.addView(accountHeroAvatar, new LinearLayout.LayoutParams(dp(102), dp(102)));

        TextView tvDisp = new TextView(this);
        tvDisp.setText(display);
        tvDisp.setTextColor(Color.WHITE);
        tvDisp.setTextSize(21f);
        tvDisp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvDisp.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(12);
        hero.addView(tvDisp, dlp);

        TextView tvStatus = new TextView(this);
        tvStatus.setText("●  Assinatura ativa");
        tvStatus.setTextColor(Color.parseColor("#34D399"));
        tvStatus.setTextSize(12.5f);
        tvStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(6);
        hero.addView(tvStatus, slp);
        col.addView(hero);

        col.addView(makeSec("DETALHES DA CONTA"));
        addHairlineDivider(col, 0);
        addKvRow(col, "Usuário", username);
        addHairlineDivider(col, 22);
        addKvRow(col, "Validade", exp);
        addHairlineDivider(col, 22);
        addKvRow(col, "Downloads offline", offlineUsed);
        addHairlineDivider(col, 22);
        addKvRow(col, "Versão do aplicativo", "v" + ver);
        addHairlineDivider(col, 0);

        col.addView(makeSec("AÇÕES"));
        addHairlineDivider(col, 0);
        addNativeNavRow(col, "Ativar TV por código", null, false, v -> openSubScreen("activate_tv"));
        addHairlineDivider(col, 22);
        valUpdate = addNativeNavRow(col, "Verificar atualização", "v" + ver, false, v -> openSubScreen("update"));
        addHairlineDivider(col, 0);

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    // ==================== TELA 2: CONFIGURAÇÕES DO APLICATIVO (SWITCHES NATIVOS + SHEETS) ====================
    private void buildSettingsUi() {
        LinearLayout root = createOledRoot();
        root.addView(buildHeader("Configurações"));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(4), 0, dp(40));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        col.addView(makeSec("REPRODUÇÃO"));
        addHairlineDivider(col, 0);
        valAspect = addNativeNavRow(col, "Proporção da tela", "", false, v -> showChoiceSheet(
                "Proporção da tela", ASPECT_LABELS, ApiClient.prefs(this).getInt("pref_aspect", 0), idx -> {
                    ApiClient.prefs(this).edit().putInt("pref_aspect", idx).apply();
                    refreshSettingsValues();
                }));
        addHairlineDivider(col, 22);
        valBuffer = addNativeNavRow(col, "Perfil de conexão", "", false, v -> showChoiceSheet(
                "Perfil de conexão", BUFFER_LABELS, ApiClient.prefs(this).getInt("pref_buffer", 0), idx -> {
                    ApiClient.prefs(this).edit().putInt("pref_buffer", idx).apply();
                    refreshSettingsValues();
                }));
        addHairlineDivider(col, 22);
        swAutoNext = addNativeSwitchRow(col, "Próximo episódio automático", "Avança sozinho ao finalizar o episódio", checked -> {
            if (updatingSwitches) return;
            ApiClient.prefs(this).edit().putBoolean("pref_auto_next", checked).apply();
        });
        addHairlineDivider(col, 0);

        col.addView(makeSec("CONTROLE PARENTAL"));
        addHairlineDivider(col, 0);
        swHideAdult = addNativeSwitchRow(col, "Ocultar categorias adultas (+18)", "Protegido pelo PIN de segurança", checked -> {
            if (updatingSwitches) return;
            handleToggleAdult(checked);
        });
        addHairlineDivider(col, 22);
        valPin = addNativeNavRow(col, "PIN de segurança", "", false, v -> handleManagePin());
        addHairlineDivider(col, 0);

        col.addView(makeSec("SISTEMA E ARMAZENAMENTO"));
        addHairlineDivider(col, 0);
        valUpdate = addNativeNavRow(col, "Atualizar aplicativo", "v" + getAppVersionName(), false, v -> openSubScreen("update"));
        addHairlineDivider(col, 22);
        addNativeNavRow(col, "Sincronizar catálogo", "Wi-Fi", false, v ->
                CatalogSyncManager.startForegroundWifiSync(this, true));
        addHairlineDivider(col, 22);
        addNativeNavRow(col, "Limpar cache de imagens", null, false, v -> {
            AppExecutors.io(() -> {
                for (String sub : new String[]{"posters_hd", "posters", "img_cache"}) {
                    File dir = new File(getCacheDir(), sub);
                    if (dir.exists() && dir.isDirectory()) {
                        File[] fs = dir.listFiles();
                        if (fs != null) for (File f : fs) f.delete();
                    }
                }
                File heroDir = new File(getFilesDir(), "surubim_hero_cache_v1");
                if (heroDir.exists() && heroDir.isDirectory()) {
                    File[] fs = heroDir.listFiles();
                    if (fs != null) for (File f : fs) f.delete();
                }
            });
            Toast.makeText(this, "Cache de imagens limpo.", Toast.LENGTH_SHORT).show();
        });
        addHairlineDivider(col, 0);

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        refreshSettingsValues();
    }

    // ==================== TELA 3: ATIVAR TV POR CÓDIGO (TELA NATIVA FULL-SCREEN) ====================
    private void buildActivateTvUi() {
        LinearLayout root = createOledRoot();
        root.addView(buildHeader("Ativar TV"));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(24), dp(36), dp(24), dp(40));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Conectar sua TV");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(24f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setGravity(Gravity.CENTER);
        col.addView(tvTitle);

        TextView tvDesc = new TextView(this);
        tvDesc.setText("Digite o código de 6 dígitos exibido na tela da sua TV para entrar automaticamente na sua conta.");
        tvDesc.setTextColor(Color.parseColor("#9BA2B0"));
        tvDesc.setTextSize(14.5f);
        tvDesc.setGravity(Gravity.CENTER);
        tvDesc.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(32);
        col.addView(tvDesc, dlp);

        final EditText etCode = new EditText(this);
        etCode.setHint("000000");
        etCode.setHintTextColor(Color.parseColor("#474D5C"));
        etCode.setTextColor(Color.WHITE);
        etCode.setInputType(InputType.TYPE_CLASS_NUMBER);
        etCode.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        etCode.setGravity(Gravity.CENTER);
        etCode.setTextSize(28f);
        etCode.setLetterSpacing(0.35f);
        etCode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        etCode.setPadding(dp(20), dp(18), dp(20), dp(18));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(Color.parseColor("#12141A"));
        inBg.setCornerRadius(dp(14));
        inBg.setStroke(dp(1), Color.parseColor("#2A2F3D"));
        etCode.setBackground(inBg);
        col.addView(etCode, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView btnAct = new TextView(this);
        btnAct.setText("Ativar agora");
        btnAct.setTextColor(Color.parseColor("#0A0B0E"));
        btnAct.setTextSize(15.5f);
        btnAct.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnAct.setGravity(Gravity.CENTER);
        btnAct.setPadding(dp(20), dp(15), dp(20), dp(15));
        GradientDrawable bbg = new GradientDrawable();
        bbg.setColor(Color.WHITE);
        bbg.setCornerRadius(dp(12));
        btnAct.setBackground(bbg);
        btnAct.setOnClickListener(v -> {
            String code = etCode.getText().toString().replaceAll("\\D", "").trim();
            if (code.length() != 6) {
                Toast.makeText(this, "Digite os 6 números exibidos na TV.", Toast.LENGTH_SHORT).show();
                return;
            }
            approveTvCodeAsync(this, code);
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(22);
        col.addView(btnAct, blp);

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    // ==================== COMPONENTES NATIVOS OLED (ZERO CAIXAS FEIAS) ====================
    private void addHairlineDivider(LinearLayout parent, int insetDp) {
        View d = new View(this);
        d.setBackgroundColor(Color.parseColor("#14FFFFFF"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        if (insetDp > 0) {
            lp.leftMargin = dp(insetDp);
            lp.rightMargin = dp(insetDp);
        }
        parent.addView(d, lp);
    }

    private TextView addNativeNavRow(LinearLayout parent, String title, String valueText, boolean danger, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(58));
        row.setPadding(dp(22), dp(14), dp(20), dp(14));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(null);
        row.setOnClickListener(v -> {
            v.animate().cancel();
            v.animate().alpha(0.52f).setDuration(85).withEndAction(() -> {
                v.animate().alpha(1f).setDuration(170).start();
                if (click != null) click.onClick(v);
            }).start();
        });

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(Color.parseColor(danger ? "#F87171" : "#F4F6FA"));
        tv.setTextSize(15.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(this);
        val.setText(valueText != null ? valueText : "");
        val.setTextColor(Color.parseColor("Conectada".equals(valueText) ? "#34D399" : "#8E95A5"));
        val.setTextSize(14f);
        val.setPadding(dp(10), 0, dp(8), 0);
        val.setVisibility(valueText != null ? View.VISIBLE : View.GONE);
        row.addView(val);

        ImageView chev = new ImageView(this);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(Color.parseColor(danger ? "#88F87171" : "#5A6070"));
        row.addView(chev, new LinearLayout.LayoutParams(dp(18), dp(18)));

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return val;
    }

    private interface SwitchListener { void onChanged(boolean checked); }

    private SwitchCompat addNativeSwitchRow(LinearLayout parent, String title, String sub, final SwitchListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(62));
        row.setPadding(dp(22), dp(12), dp(18), dp(12));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText(title);
        t1.setTextColor(Color.parseColor("#F4F6FA"));
        t1.setTextSize(15.5f);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(t1);

        if (sub != null && !sub.isEmpty()) {
            TextView t2 = new TextView(this);
            t2.setText(sub);
            t2.setTextColor(Color.parseColor("#737987"));
            t2.setTextSize(12.5f);
            t2.setPadding(0, dp(2), 0, 0);
            texts.addView(t2);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        SwitchCompat sw = new SwitchCompat(this);
        int[][] states = new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{Color.WHITE, Color.parseColor("#9BA2B0")}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{Color.parseColor("#D9A441"), Color.parseColor("#2A2D36")}));
        sw.setOnCheckedChangeListener((b, isChecked) -> {
            if (listener != null) listener.onChanged(isChecked);
        });
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sw;
    }

    private void addKvRow(LinearLayout parent, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setPadding(dp(22), dp(14), dp(22), dp(14));

        TextView t1 = new TextView(this);
        t1.setText(label);
        t1.setTextColor(Color.parseColor("#8E95A5"));
        t1.setTextSize(14.5f);
        row.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t2 = new TextView(this);
        t2.setText(value);
        t2.setTextColor(Color.WHITE);
        t2.setTextSize(14.5f);
        t2.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        row.addView(t2);

        parent.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private TextView makeSec(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(Color.parseColor("#737987"));
        tv.setTextSize(11.5f);
        tv.setLetterSpacing(0.12f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(dp(22), dp(24), dp(22), dp(10));
        return tv;
    }

    private interface ChoiceCallback { void onPick(int index); }

    private void showChoiceSheet(String title, String[] options, int selectedIdx, ChoiceCallback cb) {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(true);

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(0, dp(12), 0, dp(26));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#111217"));
        bg.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0});
        sheet.setBackground(bg);

        View handle = new View(this);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(Color.parseColor("#33FFFFFF"));
        hbg.setCornerRadius(dp(99));
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(18);
        sheet.addView(handle, hlp);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setPadding(dp(22), 0, dp(22), dp(14));
        sheet.addView(tvTitle);

        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            boolean sel = (i == selectedIdx);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(54));
            row.setPadding(dp(22), dp(12), dp(22), dp(12));
            row.setBackground(null);
            row.setOnClickListener(v -> {
                dlg.dismiss();
                if (cb != null) cb.onPick(idx);
            });

            TextView tv = new TextView(this);
            tv.setText(options[i]);
            tv.setTextColor(Color.parseColor(sel ? "#FFFFFF" : "#A2A9B8"));
            tv.setTextSize(15.5f);
            tv.setTypeface(Typeface.create("sans-serif-medium", sel ? Typeface.BOLD : Typeface.NORMAL));
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (sel) {
                ImageView ck = new ImageView(this);
                ck.setImageResource(R.drawable.ic_check);
                ck.setColorFilter(Color.parseColor("#D9A441"));
                row.addView(ck, new LinearLayout.LayoutParams(dp(20), dp(20)));
            }
            sheet.addView(row);
            if (i < options.length - 1) addHairlineDivider(sheet, 22);
        }

        dlg.setContentView(sheet);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setFormat(PixelFormat.RGBA_8888);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setDimAmount(0.65f);
        }
        try { if (dlg.getWindow() != null) dlg.getWindow().setWindowAnimations(R.style.SurubimDialogFadeAnim);
        dlg.show(); } catch (Exception ignored) {}
    }

    private void refreshSettingsValues() {
        if (valAspect == null) return;
        SharedPreferences sp = ApiClient.prefs(this);
        valAspect.setText(ASPECT_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_aspect", 0)))]);
        valAspect.setVisibility(View.VISIBLE);
        valBuffer.setText(BUFFER_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_buffer", 0)))]);
        valBuffer.setVisibility(View.VISIBLE);
        valPin.setText(sp.getString("pref_parental_pin", "").length() == 4 ? "Configurado" : "Não definido");
        valPin.setVisibility(View.VISIBLE);

        updatingSwitches = true;
        if (swAutoNext != null) swAutoNext.setChecked(sp.getBoolean("pref_auto_next", true));
        if (swHideAdult != null) swHideAdult.setChecked(sp.getBoolean("hide_adult", true));
        updatingSwitches = false;
    }

    private String getAppVersionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (pi.versionName != null && !pi.versionName.isEmpty()) return pi.versionName;
        } catch (Exception ignored) {}
        return "2.9.0";
    }

    private void handleToggleAdult(boolean wantHide) {
        SharedPreferences sp = ApiClient.prefs(this);
        String pin = sp.getString("pref_parental_pin", "");
        if (!wantHide && pin.length() == 4) {
            // Reverte visualmente até confirmar o PIN
            refreshSettingsValues();
            promptPin("PIN de segurança", "Digite o PIN de 4 dígitos para exibir categorias adultas.", entered -> {
                if (pin.equals(entered)) {
                    sp.edit().putBoolean("hide_adult", false).apply();
                    refreshSettingsValues();
                    Toast.makeText(this, "Categorias adultas liberadas.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "PIN incorreto.", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            sp.edit().putBoolean("hide_adult", wantHide).apply();
            refreshSettingsValues();
        }
    }

    private void handleManagePin() {
        SharedPreferences sp = ApiClient.prefs(this);
        String cur = sp.getString("pref_parental_pin", "");
        if (cur.length() == 4) {
            promptPin("Remover PIN", "Digite o PIN atual de 4 dígitos para remover a proteção.", entered -> {
                if (cur.equals(entered)) {
                    sp.edit().remove("pref_parental_pin").apply();
                    refreshSettingsValues();
                    Toast.makeText(this, "PIN removido.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "PIN incorreto.", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            promptPin("Criar PIN", "Defina um PIN de 4 números para proteger categorias adultas.", entered -> {
                if (entered != null && entered.matches("\\d{4}")) {
                    sp.edit().putString("pref_parental_pin", entered).putBoolean("hide_adult", true).apply();
                    refreshSettingsValues();
                    Toast.makeText(this, "PIN salvo com sucesso.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Informe exatamente 4 números.", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    private interface PinCallback { void onPin(String pin); }

    /** Bottom sheet nativo escuro para PIN (zero AlertDialog cinza). */
    private void promptPin(String title, String subtitle, PinCallback cb) {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(true);

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(22), dp(12), dp(22), dp(28));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#111217"));
        bg.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0});
        sheet.setBackground(bg);

        View handle = new View(this);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(Color.parseColor("#33FFFFFF"));
        hbg.setCornerRadius(dp(99));
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(18);
        sheet.addView(handle, hlp);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        sheet.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText(subtitle);
        tvSub.setTextColor(Color.parseColor("#9BA2B0"));
        tvSub.setTextSize(13.5f);
        tvSub.setPadding(0, dp(6), 0, dp(18));
        sheet.addView(tvSub);

        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        et.setGravity(Gravity.CENTER);
        et.setTextColor(Color.WHITE);
        et.setHint("••••");
        et.setHintTextColor(Color.parseColor("#474D5C"));
        et.setTextSize(24f);
        et.setLetterSpacing(0.4f);
        et.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(Color.parseColor("#1A1C24"));
        inBg.setCornerRadius(dp(12));
        et.setBackground(inBg);
        sheet.addView(et, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView btnOk = new TextView(this);
        btnOk.setText("Confirmar");
        btnOk.setTextColor(Color.parseColor("#0A0B0E"));
        btnOk.setTextSize(15f);
        btnOk.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnOk.setGravity(Gravity.CENTER);
        btnOk.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable obg = new GradientDrawable();
        obg.setColor(Color.WHITE);
        obg.setCornerRadius(dp(12));
        btnOk.setBackground(obg);
        btnOk.setOnClickListener(v -> {
            dlg.dismiss();
            if (cb != null) cb.onPin(et.getText().toString().trim());
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(18);
        sheet.addView(btnOk, olp);

        dlg.setContentView(sheet);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setFormat(PixelFormat.RGBA_8888);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setDimAmount(0.65f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        try { if (dlg.getWindow() != null) dlg.getWindow().setWindowAnimations(R.style.SurubimDialogFadeAnim);
        dlg.show(); } catch (Exception ignored) {}
    }

    /** Compatibilidade: abre a tela nativa Ativar TV em vez do AlertDialog antigo. */
    public static void openActivateTvDialog(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        Intent i = new Intent(act, SettingsActivity.class);
        i.putExtra("mode", "activate_tv");
        act.startActivity(i);
        act.overridePendingTransition(R.anim.surubim_slide_in_right, R.anim.surubim_slide_out_left);
    }

    private static void approveTvCodeAsync(final Activity act, final String code) {
        final String tok = ApiClient.prefs(act).getString("token", "");
        if (tok.isEmpty()) {
            Toast.makeText(act, "Sessão expirada. Faça login novamente.", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(act, "Ativando TV...", Toast.LENGTH_SHORT).show();
        AppExecutors.io(() -> {
            HttpURLConnection c = null;
            try {
                JSONObject body = new JSONObject();
                body.put("action", "approve");
                body.put("code", code);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/qr").openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = c.getOutputStream()) { os.write(bytes); }

                int status = c.getResponseCode();
                java.io.InputStream is = (status >= 200 && status < 300) ? c.getInputStream() : c.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (is != null) {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        String line; while ((line = br.readLine()) != null) sb.append(line);
                    }
                }
                JSONObject res = sb.length() > 0 ? new JSONObject(sb.toString()) : new JSONObject();
                final boolean ok = (status == 200 && res.optBoolean("ok", false));
                final String msg = ok
                        ? "TV ativada! Ela já vai entrar automaticamente na sua conta."
                        : res.optString("error", "Código inválido ou expirado.");
                act.runOnUiThread(() -> {
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
                        if (ok && act instanceof SettingsActivity) act.finish();
                    }
                });
            } catch (Exception e) {
                act.runOnUiThread(() -> {
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        Toast.makeText(act, "Erro de conexão ao ativar a TV.", Toast.LENGTH_LONG).show();
                    }
                });
            } finally {
                if (c != null) c.disconnect();
            }
        });
    }

    public static void openUpdateScreen(Activity act, String remoteName, int remoteCode, String apkUrl, String notes) {
        if (act == null || act.isFinishing()) return;
        Intent i = new Intent(act, SettingsActivity.class);
        i.putExtra("mode", "update");
        if (remoteName != null) i.putExtra("upd_remote_name", remoteName);
        i.putExtra("upd_remote_code", remoteCode);
        if (apkUrl != null) i.putExtra("upd_apk_url", apkUrl);
        if (notes != null) i.putExtra("upd_notes", notes);
        act.startActivity(i);
        act.overridePendingTransition(R.anim.cinema_fade_in, R.anim.cinema_fade_out);
    }

    private void buildUpdateUi() {
        LinearLayout root = createOledRoot();
        root.addView(buildHeader("Atualização do aplicativo"));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(22), dp(24), dp(22), dp(36));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Card Cinema OLED principal
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(22), dp(26), dp(22), dp(24));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#11131A"));
        cardBg.setCornerRadius(dp(18));
        cardBg.setStroke(dp(1), Color.parseColor("#33E5B853"));
        card.setBackground(cardBg);

        FrameLayout iconWrap = new FrameLayout(this);
        GradientDrawable icBg = new GradientDrawable();
        icBg.setShape(GradientDrawable.OVAL);
        icBg.setColor(Color.parseColor("#241F14"));
        icBg.setStroke(dp(1), Color.parseColor("#55E5B853"));
        iconWrap.setBackground(icBg);
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_download);
        iv.setColorFilter(Color.parseColor("#E5B853"), android.graphics.PorterDuff.Mode.SRC_IN);
        iconWrap.addView(iv, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        card.addView(iconWrap, new LinearLayout.LayoutParams(dp(58), dp(58)));

        tvUpdStatus = new TextView(this);
        tvUpdStatus.setText("Verificando atualizações...");
        tvUpdStatus.setTextColor(Color.WHITE);
        tvUpdStatus.setTextSize(20f);
        tvUpdStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvUpdStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(16);
        card.addView(tvUpdStatus, stLp);

        tvUpdSub = new TextView(this);
        tvUpdSub.setText("Versão instalada: v" + getAppVersionName());
        tvUpdSub.setTextColor(Color.parseColor("#9BA2B0"));
        tvUpdSub.setTextSize(14f);
        tvUpdSub.setGravity(Gravity.CENTER);
        tvUpdSub.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(8);
        card.addView(tvUpdSub, subLp);

        pbUpdBar = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pbUpdBar.setMax(100);
        pbUpdBar.setProgress(0);
        pbUpdBar.getProgressDrawable().setColorFilter(
                Color.parseColor("#E5B853"), android.graphics.PorterDuff.Mode.SRC_IN);
        pbUpdBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        pbLp.topMargin = dp(20);
        card.addView(pbUpdBar, pbLp);

        tvUpdProgress = new TextView(this);
        tvUpdProgress.setTextColor(Color.parseColor("#E5B853"));
        tvUpdProgress.setTextSize(12.5f);
        tvUpdProgress.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvUpdProgress.setGravity(Gravity.CENTER);
        tvUpdProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = dp(8);
        card.addView(tvUpdProgress, prLp);

        btnUpdAction = new TextView(this);
        btnUpdAction.setText("Verificando...");
        btnUpdAction.setTextColor(Color.parseColor("#0A0C12"));
        btnUpdAction.setTextSize(15f);
        btnUpdAction.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnUpdAction.setGravity(Gravity.CENTER);
        btnUpdAction.setPadding(dp(20), dp(14), dp(20), dp(14));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(Color.parseColor("#E5B853"));
        btnBg.setCornerRadius(dp(12));
        btnUpdAction.setBackground(btnBg);
        btnUpdAction.setEnabled(false);
        btnUpdAction.setAlpha(0.55f);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(24);
        card.addView(btnUpdAction, bLp);

        col.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView foot = new TextView(this);
        foot.setText("O download e a instalação acontecem diretamente dentro do aplicativo SURUBIM, sem precisar abrir o navegador.");
        foot.setTextColor(Color.parseColor("#6B7280"));
        foot.setTextSize(12.5f);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(18);
        col.addView(foot, fLp);

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        updRemoteName = getIntent().getStringExtra("upd_remote_name");
        updRemoteCode = getIntent().getIntExtra("upd_remote_code", 0);
        updApkUrl = getIntent().getStringExtra("upd_apk_url");
        updNotes = getIntent().getStringExtra("upd_notes");

        long localCode = MobileAppUpdater.installedVersionCode(this);
        if (updRemoteCode > localCode && updApkUrl != null && !updApkUrl.isEmpty()) {
            renderUpdateReadyState(updRemoteName, updApkUrl, updNotes);
        } else {
            runUpdateCheckInScreen();
        }
    }

    private void runUpdateCheckInScreen() {
        if (updateDownloading) return;
        pendingUpdateApk = null;
        tvUpdStatus.setText("Verificando atualizações...");
        tvUpdSub.setText("Versão instalada: v" + getAppVersionName());
        pbUpdBar.setVisibility(View.GONE);
        tvUpdProgress.setVisibility(View.GONE);
        btnUpdAction.setText("Verificando...");
        btnUpdAction.setEnabled(false);
        btnUpdAction.setAlpha(0.55f);

        MobileAppUpdater.checkForUpdateAsync(this, (info, err) -> {
            if (isFinishing() || isDestroyed()) return;
            if (err != null || info == null) {
                tvUpdStatus.setText("Não foi possível verificar");
                tvUpdSub.setText("Verifique sua conexão com a internet e tente novamente.");
                btnUpdAction.setText("Tentar novamente");
                btnUpdAction.setEnabled(true);
                btnUpdAction.setAlpha(1f);
                btnUpdAction.setOnClickListener(v -> runUpdateCheckInScreen());
                return;
            }
            if (info.hasUpdate) {
                updRemoteName = info.remoteName;
                updRemoteCode = info.remoteCode;
                updApkUrl = info.apkUrl;
                updNotes = info.notes;
                renderUpdateReadyState(info.remoteName, info.apkUrl, info.notes);
            } else {
                tvUpdStatus.setText("Aplicativo atualizado");
                tvUpdSub.setText("Você já está usando a versão mais recente (v" + info.localName + ").");
                btnUpdAction.setText("Verificar novamente");
                btnUpdAction.setEnabled(true);
                btnUpdAction.setAlpha(1f);
                btnUpdAction.setOnClickListener(v -> runUpdateCheckInScreen());
            }
        });
    }

    private void renderUpdateReadyState(String remoteName, final String apkUrl, String notes) {
        String verTag = (remoteName != null && !remoteName.isEmpty())
                ? (remoteName.startsWith("v") ? remoteName : ("v" + remoteName))
                : "Nova versão";
        tvUpdStatus.setText("Nova versão " + verTag + " disponível");
        StringBuilder desc = new StringBuilder();
        desc.append("Instalada: v").append(getAppVersionName()).append("  →  Nova: ").append(verTag);
        if (notes != null && !notes.trim().isEmpty()) {
            desc.append("\n\n").append(notes.trim());
        } else {
            desc.append("\n\nToque no botão abaixo para confirmar, baixar e instalar direto pelo app.");
        }
        tvUpdSub.setText(desc.toString());
        pbUpdBar.setVisibility(View.GONE);
        tvUpdProgress.setVisibility(View.GONE);
        btnUpdAction.setText("Baixar e instalar");
        btnUpdAction.setEnabled(true);
        btnUpdAction.setAlpha(1f);
        btnUpdAction.setOnClickListener(v -> {
            if (pendingUpdateApk != null && pendingUpdateApk.exists()) {
                MobileAppUpdater.installApk(SettingsActivity.this, pendingUpdateApk);
            } else {
                startInAppDownload(apkUrl);
            }
        });
    }

    private void startInAppDownload(final String apkUrl) {
        if (updateDownloading) return;
        updateDownloading = true;
        pendingUpdateApk = null;
        updateCancelFlag = new java.util.concurrent.atomic.AtomicBoolean(false);

        tvUpdStatus.setText("Baixando atualização...");
        pbUpdBar.setIndeterminate(true);
        pbUpdBar.setVisibility(View.VISIBLE);
        tvUpdProgress.setText("Conectando ao servidor...");
        tvUpdProgress.setVisibility(View.VISIBLE);
        btnUpdAction.setText("Cancelar download");
        btnUpdAction.setEnabled(true);
        btnUpdAction.setAlpha(1f);
        btnUpdAction.setOnClickListener(v -> {
            if (updateCancelFlag != null) updateCancelFlag.set(true);
        });

        MobileAppUpdater.downloadApkAsync(this, apkUrl, updateCancelFlag, new MobileAppUpdater.DownloadCallback() {
            @Override
            public void onProgress(int percent, long downloadedBytes, long totalBytes) {
                if (isFinishing() || isDestroyed()) return;
                if (percent >= 0) {
                    pbUpdBar.setIndeterminate(false);
                    pbUpdBar.setProgress(percent);
                    tvUpdProgress.setText(percent + "%  ·  " + MobileAppUpdater.fmtMb(downloadedBytes)
                            + " / " + MobileAppUpdater.fmtMb(totalBytes));
                } else {
                    pbUpdBar.setIndeterminate(true);
                    tvUpdProgress.setText("Baixado: " + MobileAppUpdater.fmtMb(downloadedBytes));
                }
            }

            @Override
            public void onSuccess(java.io.File apkFile) {
                updateDownloading = false;
                if (isFinishing() || isDestroyed()) return;
                pendingUpdateApk = apkFile;
                pbUpdBar.setIndeterminate(false);
                pbUpdBar.setProgress(100);
                tvUpdStatus.setText("Download concluído");
                tvUpdProgress.setText("100%  ·  " + MobileAppUpdater.fmtMb(apkFile.length()));
                btnUpdAction.setText("Instalar agora");
                btnUpdAction.setOnClickListener(v -> MobileAppUpdater.installApk(SettingsActivity.this, pendingUpdateApk));
                MobileAppUpdater.installApk(SettingsActivity.this, apkFile);
            }

            @Override
            public void onError(String errorMsg, boolean cancelled) {
                updateDownloading = false;
                if (isFinishing() || isDestroyed()) return;
                pbUpdBar.setVisibility(View.GONE);
                tvUpdProgress.setVisibility(View.GONE);
                tvUpdStatus.setText(cancelled ? "Download cancelado" : "Erro no download");
                if (!cancelled) {
                    Toast.makeText(SettingsActivity.this, errorMsg, Toast.LENGTH_LONG).show();
                }
                btnUpdAction.setText("Baixar e instalar");
                btnUpdAction.setOnClickListener(v -> startInAppDownload(apkUrl));
            }
        });
    }

    public static String formatExpiry(String iso) {
        if (iso == null || iso.trim().isEmpty() || "null".equalsIgnoreCase(iso.trim())) return "Sem vencimento";
        try {
            if (iso.length() >= 10) {
                String[] p = iso.substring(0, 10).split("-");
                if (p.length == 3) return p[2] + "/" + p[1] + "/" + p[0];
            }
        } catch (Exception ignored) {}
        return iso;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
