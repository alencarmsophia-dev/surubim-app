package app.surubim.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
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

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Central Nativa de Conta e Configurações SURUBIM (v5 Cinema):
 * - 100% Activity Android nativa Edge-to-Edge (zero Dialog sobreposto, gesto voltar nativo, transições suaves)
 * - mode="hub"      -> Hub unificado Max + Globoplay (carrossel de perfis, Gerenciar perfis, cartão limpo)
 * - mode="settings" -> Configurações do aplicativo (Reprodutor, Controle Parental, Sistema)
 * - mode="account"  -> Conta e assinatura (perfil, validade, armazenamento offline, atualização)
 */
public class SettingsActivity extends AppCompatActivity {
    public static volatile boolean pendingOpenDownloads = false;

    private static final String[] ASPECT_LABELS = {"Ajustar", "Preencher", "Zoom"};
    private static final String[] BUFFER_LABELS = {"Rápido", "Equilibrado", "Alto"};

    private String mode = "hub";
    private TextView valAspect, valBuffer, valAutoNext, valHideAdult, valPin, valUpdate;
    private LinearLayout hubProfilesRow;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyEdgeToEdge();

        String m = getIntent().getStringExtra("mode");
        if ("account".equals(m)) mode = "account";
        else if ("settings".equals(m)) mode = "settings";
        else mode = "hub";

        if ("hub".equals(mode)) buildHubUi();
        else if ("account".equals(mode)) buildAccountUi();
        else buildSettingsUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if ("hub".equals(mode) && hubProfilesRow != null) {
            renderHubProfiles();
        } else if ("settings".equals(mode)) {
            refreshSettingsValues();
        }
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.surubim_slide_in_left, R.anim.surubim_slide_out_right);
    }

    private void applyEdgeToEdge() {
        Window w = getWindow();
        if (w == null) return;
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

    private LinearLayout createCinemaRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#11141E"), Color.parseColor("#090A0F"), Color.parseColor("#06070B")}
        );
        root.setBackground(bg);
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
        top.setPadding(dp(12), dp(10), dp(16), dp(8));

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setColorFilter(Color.parseColor("#F1F5F9"));
        btnBack.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btnBack.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        btnBack.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#2AFFFFFF")), null, mask));
        btnBack.setOnClickListener(v -> finish());
        top.addView(btnBack, new LinearLayout.LayoutParams(dp(44), dp(44)));

        if (titleText != null && !titleText.isEmpty()) {
            TextView ttl = new TextView(this);
            ttl.setText(titleText);
            ttl.setTextColor(Color.parseColor("#F8FAFC"));
            ttl.setTextSize(19f);
            ttl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            ttl.setPadding(dp(8), 0, 0, 0);
            top.addView(ttl);
        }
        return top;
    }

    // ==================== TELA 0: HUB UNIFICADO (MAX + GLOBOPLAY NATIVO) ====================
    private void buildHubUi() {
        LinearLayout root = createCinemaRoot();
        root.addView(buildHeader(null));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(4), dp(20), dp(36));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Carrossel horizontal centralizado de perfis (estilo Max)
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setFillViewport(true);

        LinearLayout centerWrap = new LinearLayout(this);
        centerWrap.setOrientation(LinearLayout.HORIZONTAL);
        centerWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        centerWrap.setPadding(dp(4), dp(6), dp(4), dp(6));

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

        // Botão centralizado "Gerenciar perfis" (pill minimalista Max)
        TextView btnManage = new TextView(this);
        btnManage.setText("Gerenciar perfis");
        btnManage.setTextColor(Color.parseColor("#F8FAFC"));
        btnManage.setTextSize(14f);
        btnManage.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnManage.setGravity(Gravity.CENTER);
        btnManage.setPadding(dp(26), dp(12), dp(26), dp(12));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.parseColor("#212531"));
        pillBg.setCornerRadius(dp(12));
        pillBg.setStroke(dp(1), Color.parseColor("#2E3344"));
        btnManage.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#33FFFFFF")), pillBg, null));
        btnManage.setOnClickListener(v -> ProfilePickerHelper.showPickerDialog(this, () -> {
            if (!isFinishing() && !isDestroyed()) {
                renderHubProfiles();
            }
        }));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.gravity = Gravity.CENTER_HORIZONTAL;
        mlp.topMargin = dp(18);
        mlp.bottomMargin = dp(26);
        col.addView(btnManage, mlp);

        // Cartão principal limpo e espaçoso (sem subtítulos poluídos)
        LinearLayout mainCard = makeCleanCard();
        addHubMenuRow(mainCard, "Configurações do aplicativo", null, false, v -> openSubScreen("settings"));
        addHairlineDivider(mainCard);
        addHubMenuRow(mainCard, "Conta e assinatura", null, false, v -> openSubScreen("account"));
        addHairlineDivider(mainCard);
        addHubMenuRow(mainCard, "Ativar TV por código", null, false, v -> openActivateTvDialog(this));
        addHairlineDivider(mainCard);
        String tvBadge = LocalTvClient.isConfigured(this) ? "Conectada" : null;
        addHubMenuRow(mainCard, "Conectar TV (Wi-Fi Local)", tvBadge, false, v -> TvRemoteSheetHelper.showHub(this));
        addHairlineDivider(mainCard);
        addHubMenuRow(mainCard, "Meus Downloads", null, false, v -> {
            pendingOpenDownloads = true;
            finish();
        });
        addHairlineDivider(mainCard);
        addHubMenuRow(mainCard, "Sobre o SURUBIM", null, false, v -> ProfileSheetHelper.confirmOpenAbout(this));
        col.addView(mainCard);

        // Cartão isolado para ação de sair (visual calmo e elegante)
        LinearLayout exitCard = makeCleanCard();
        LinearLayout.LayoutParams exitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        exitLp.topMargin = dp(14);
        addHubMenuRow(exitCard, "Sair", null, true, v -> ProfileSheetHelper.confirmLogout(this));
        col.addView(exitCard, exitLp);

        // Rodapé minimalista com versão real + conta
        SharedPreferences sp = ApiClient.prefs(this);
        String username = sp.getString("username", "").trim();
        String exp = formatExpiry(sp.getString("expires_at", ""));

        TextView tvVer = new TextView(this);
        tvVer.setText("Versão do aplicativo " + getAppVersionName());
        tvVer.setTextColor(Color.parseColor("#8A93A6"));
        tvVer.setTextSize(12.5f);
        tvVer.setPadding(dp(4), dp(22), dp(4), dp(4));
        col.addView(tvVer);

        if (!username.isEmpty()) {
            TextView tvSub = new TextView(this);
            tvSub.setText("@" + username + "  •  Válido até " + exp);
            tvSub.setTextColor(Color.parseColor("#5C6476"));
            tvSub.setTextSize(11.5f);
            tvSub.setPadding(dp(4), 0, dp(4), dp(8));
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

            int sz = dp(isActive ? 82 : 70);
            FrameLayout ringWrap = new FrameLayout(this);
            if (isActive) {
                GradientDrawable halo = new GradientDrawable();
                halo.setShape(GradientDrawable.OVAL);
                halo.setStroke(dp(2), Color.parseColor(pr.isKids ? "#38BDF8" : "#F8FAFC"));
                halo.setColor(Color.TRANSPARENT);
                ringWrap.setBackground(halo);
                ringWrap.setPadding(dp(3), dp(3), dp(3), dp(3));
            }
            ProfilePickerHelper.AvatarCrestView av = new ProfilePickerHelper.AvatarCrestView(this, pr.color, pr.name, pr.avatar);
            av.setAlpha(isActive ? 1f : 0.62f);
            ringWrap.addView(av, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(sz, sz);
            avLp.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(ringWrap, avLp);

            TextView tvName = new TextView(this);
            tvName.setText(pr.name);
            tvName.setTextColor(Color.parseColor(isActive ? "#FFFFFF" : "#8F98AA"));
            tvName.setTextSize(isActive ? 13.5f : 12.5f);
            tvName.setTypeface(Typeface.create("sans-serif-medium", isActive ? Typeface.BOLD : Typeface.NORMAL));
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(10);
            item.addView(tvName, nlp);

            item.setOnClickListener(v -> {
                if (isActive) return;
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

    // ==================== TELA 1: CONTA E ASSINATURA ====================
    private void buildAccountUi() {
        LinearLayout root = createCinemaRoot();
        root.addView(buildHeader("Conta e assinatura"));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(8), dp(20), dp(36));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        SharedPreferences sp = ApiClient.prefs(this);
        String username = sp.getString("username", "-");
        String note = sp.getString("user_note", "").trim();
        String display = note.isEmpty() ? username : note;
        String exp = formatExpiry(sp.getString("expires_at", ""));
        String ver = getAppVersionName();
        String offlineUsed = DownloadManagerHelper.formatBytes(DownloadManagerHelper.get(this).getTotalStorageBytes());

        ProfileManager.Profile active = ProfileManager.getActiveProfile(this);
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(0, dp(10), 0, dp(22));

        ProfilePickerHelper.AvatarCrestView avatar = new ProfilePickerHelper.AvatarCrestView(
                this, active.color, active.name, active.avatar);
        hero.addView(avatar, new LinearLayout.LayoutParams(dp(78), dp(78)));

        TextView tvDisp = new TextView(this);
        tvDisp.setText(display);
        tvDisp.setTextColor(Color.WHITE);
        tvDisp.setTextSize(20f);
        tvDisp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvDisp.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(12);
        hero.addView(tvDisp, dlp);

        TextView tvPill = new TextView(this);
        tvPill.setText("Acesso ativo");
        tvPill.setTextColor(Color.parseColor("#34D399"));
        tvPill.setTextSize(11.5f);
        tvPill.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(Color.parseColor("#1A34D399"));
        pbg.setCornerRadius(dp(99));
        tvPill.setBackground(pbg);
        tvPill.setPadding(dp(12), dp(4), dp(12), dp(4));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(8);
        hero.addView(tvPill, plp);
        col.addView(hero);

        col.addView(makeSec("ASSINATURA"));
        LinearLayout infoCard = makeCleanCard();
        addKvRow(infoCard, "Usuário", username);
        addHairlineDivider(infoCard);
        addKvRow(infoCard, "Validade", exp);
        addHairlineDivider(infoCard);
        addKvRow(infoCard, "Downloads offline", offlineUsed);
        addHairlineDivider(infoCard);
        addKvRow(infoCard, "Versão", "v" + ver);
        col.addView(infoCard);

        col.addView(makeSec("ATALHOS"));
        LinearLayout actCard = makeCleanCard();
        addSettingRow(actCard, "Ativar minha TV", "Conectar com código de 6 dígitos", "Ativar", v -> openActivateTvDialog(this));
        addHairlineDivider(actCard);
        valUpdate = addSettingRow(actCard, "Atualizar aplicativo", "Verificar nova versão disponível", "Verificar", v -> checkAppUpdateNow());
        col.addView(actCard);

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    // ==================== TELA 2: CONFIGURAÇÕES DO APLICATIVO ====================
    private void buildSettingsUi() {
        LinearLayout root = createCinemaRoot();
        root.addView(buildHeader("Configurações do aplicativo"));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(4), dp(20), dp(36));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        col.addView(makeSec("REPRODUTOR"));
        LinearLayout gPlayer = makeCleanCard();
        valAspect = addSettingRow(gPlayer, "Proporção da tela", "Formato padrão de exibição do vídeo", "", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putInt("pref_aspect", (sp.getInt("pref_aspect", 0) + 1) % 3).apply();
            refreshSettingsValues();
        });
        addHairlineDivider(gPlayer);
        valBuffer = addSettingRow(gPlayer, "Perfil de conexão", "Ajuste de reserva para Wi-Fi ou 4G", "", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putInt("pref_buffer", (sp.getInt("pref_buffer", 0) + 1) % 3).apply();
            refreshSettingsValues();
        });
        addHairlineDivider(gPlayer);
        valAutoNext = addSettingRow(gPlayer, "Próximo episódio automático", "Avança sozinho ao finalizar o episódio", "", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putBoolean("pref_auto_next", !sp.getBoolean("pref_auto_next", true)).apply();
            refreshSettingsValues();
        });
        col.addView(gPlayer);

        col.addView(makeSec("CONTROLE PARENTAL"));
        LinearLayout gParent = makeCleanCard();
        valHideAdult = addSettingRow(gParent, "Ocultar categorias adultas (+18)", "Protegido por PIN de 4 dígitos", "", v -> handleToggleAdult());
        addHairlineDivider(gParent);
        valPin = addSettingRow(gParent, "PIN de segurança", "Definir ou remover senha de 4 dígitos", "", v -> handleManagePin());
        col.addView(gParent);

        col.addView(makeSec("SISTEMA E ARMAZENAMENTO"));
        LinearLayout gSys = makeCleanCard();
        valUpdate = addSettingRow(gSys, "Atualizar aplicativo", "Versão instalada v" + getAppVersionName(), "Verificar", v -> checkAppUpdateNow());
        addHairlineDivider(gSys);
        addSettingRow(gSys, "Sincronizar catálogo", "Atualiza em segundo plano no Wi-Fi", "Atualizar", v ->
                CatalogSyncManager.startForegroundWifiSync(this, true));
        addHairlineDivider(gSys);
        addSettingRow(gSys, "Limpar cache de imagens", "Libera espaço temporário sem apagar downloads", "Limpar", v -> {
            new Thread(() -> {
                for (String sub : new String[]{"posters_hd", "posters", "img_cache"}) {
                    File dir = new File(getCacheDir(), sub);
                    if (dir.exists() && dir.isDirectory()) {
                        File[] fs = dir.listFiles();
                        if (fs != null) for (File f : fs) f.delete();
                    }
                }
            }).start();
            Toast.makeText(this, "Cache de imagens limpo.", Toast.LENGTH_SHORT).show();
        });
        col.addView(gSys);

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        refreshSettingsValues();
    }

    // ==================== COMPONENTES VISUAIS CINEMA ====================
    private LinearLayout makeCleanCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#141720"));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.parseColor("#212636"));
        card.setBackground(bg);
        card.setClipToOutline(true);
        return card;
    }

    private void addHairlineDivider(LinearLayout card) {
        View d = new View(this);
        d.setBackgroundColor(Color.parseColor("#16FFFFFF"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(20);
        lp.rightMargin = dp(20);
        card.addView(d, lp);
    }

    private void addHubMenuRow(LinearLayout card, String title, String badgeText, boolean danger, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(58));
        row.setPadding(dp(20), dp(14), dp(18), dp(14));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#1FFFFFFF")), null, null));
        row.setOnClickListener(click);

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(Color.parseColor(danger ? "#F87171" : "#F3F5FA"));
        tv.setTextSize(15.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (badgeText != null && !badgeText.isEmpty()) {
            TextView b = new TextView(this);
            b.setText(badgeText);
            b.setTextColor(Color.parseColor("#34D399"));
            b.setTextSize(11.5f);
            b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            GradientDrawable bbg = new GradientDrawable();
            bbg.setColor(Color.parseColor("#1F34D399"));
            bbg.setCornerRadius(dp(99));
            b.setBackground(bbg);
            b.setPadding(dp(10), dp(4), dp(10), dp(4));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.rightMargin = dp(10);
            row.addView(b, blp);
        }

        ImageView chev = new ImageView(this);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(Color.parseColor(danger ? "#99F87171" : "#6E778B"));
        row.addView(chev, new LinearLayout.LayoutParams(dp(18), dp(18)));

        card.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void addKvRow(LinearLayout card, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(15), dp(20), dp(15));

        TextView t1 = new TextView(this);
        t1.setText(label);
        t1.setTextColor(Color.parseColor("#949EB2"));
        t1.setTextSize(14f);
        row.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t2 = new TextView(this);
        t2.setText(value);
        t2.setTextColor(Color.parseColor("#F8FAFC"));
        t2.setTextSize(14.5f);
        t2.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        row.addView(t2);

        card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private TextView addSettingRow(LinearLayout card, String title, String sub, String initialVal, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(15), dp(18), dp(15));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#1FFFFFFF")), null, null));
        row.setOnClickListener(click);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText(title);
        t1.setTextColor(Color.parseColor("#F3F5FA"));
        t1.setTextSize(15f);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(t1);

        if (sub != null && !sub.isEmpty()) {
            TextView t2 = new TextView(this);
            t2.setText(sub);
            t2.setTextColor(Color.parseColor("#7D879B"));
            t2.setTextSize(12f);
            t2.setPadding(0, dp(3), 0, 0);
            texts.addView(t2);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(this);
        val.setText(initialVal);
        val.setTextColor(Color.parseColor("#E6BA5E"));
        val.setTextSize(12.5f);
        val.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        GradientDrawable vbg = new GradientDrawable();
        vbg.setColor(Color.parseColor("#1CE6BA5E"));
        vbg.setCornerRadius(dp(99));
        val.setBackground(vbg);
        val.setPadding(dp(11), dp(5), dp(11), dp(5));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.leftMargin = dp(12);
        row.addView(val, vlp);

        card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return val;
    }

    private TextView makeSec(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(Color.parseColor("#8A94A8"));
        tv.setTextSize(11f);
        tv.setLetterSpacing(0.14f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(dp(6), dp(20), 0, dp(9));
        return tv;
    }

    private void refreshSettingsValues() {
        if (valAspect == null) return;
        SharedPreferences sp = ApiClient.prefs(this);
        valAspect.setText(ASPECT_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_aspect", 0)))]);
        valBuffer.setText(BUFFER_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_buffer", 0)))]);
        valAutoNext.setText(sp.getBoolean("pref_auto_next", true) ? "Ativado" : "Desativado");
        valHideAdult.setText(sp.getBoolean("hide_adult", true) ? "Ativado" : "Desativado");
        valPin.setText(sp.getString("pref_parental_pin", "").length() == 4 ? "Configurado" : "Não definido");
    }

    private String getAppVersionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (pi.versionName != null && !pi.versionName.isEmpty()) return pi.versionName;
        } catch (Exception ignored) {}
        return "2.13";
    }

    private void handleToggleAdult() {
        SharedPreferences sp = ApiClient.prefs(this);
        String pin = sp.getString("pref_parental_pin", "");
        boolean cur = sp.getBoolean("hide_adult", true);
        if (cur && pin.length() == 4) {
            promptPin("Digite o PIN de 4 dígitos para exibir categorias adultas", entered -> {
                if (pin.equals(entered)) {
                    sp.edit().putBoolean("hide_adult", false).apply();
                    refreshSettingsValues();
                    Toast.makeText(this, "Categorias adultas liberadas.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "PIN incorreto.", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            sp.edit().putBoolean("hide_adult", !cur).apply();
            refreshSettingsValues();
        }
    }

    private void handleManagePin() {
        SharedPreferences sp = ApiClient.prefs(this);
        String cur = sp.getString("pref_parental_pin", "");
        if (cur.length() == 4) {
            promptPin("Digite o PIN atual para remover", entered -> {
                if (cur.equals(entered)) {
                    sp.edit().remove("pref_parental_pin").apply();
                    refreshSettingsValues();
                    Toast.makeText(this, "PIN removido.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "PIN incorreto.", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            promptPin("Crie um PIN de 4 dígitos", entered -> {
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

    private void promptPin(String title, PinCallback cb) {
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        et.setGravity(Gravity.CENTER);
        et.setTextSize(20);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("Confirmar", (d, w) -> cb.onPin(et.getText().toString().trim()))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    public static void openActivateTvDialog(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final EditText et = new EditText(act);
        et.setHint("000000");
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        et.setGravity(Gravity.CENTER);
        et.setTextSize(22);
        et.setLetterSpacing(0.25f);
        et.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        int p = Math.round(16 * act.getResources().getDisplayMetrics().density);
        et.setPadding(p, p, p, p);

        new AlertDialog.Builder(act)
                .setTitle("Ativar minha TV")
                .setMessage("Digite o código de 6 dígitos exibido na sua TV:")
                .setView(et)
                .setPositiveButton("Ativar agora", (d, w) -> {
                    String code = et.getText().toString().replaceAll("\\D", "").trim();
                    if (code.length() != 6) {
                        Toast.makeText(act, "Digite os 6 números exibidos na TV.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    approveTvCodeAsync(act, code);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private static void approveTvCodeAsync(final Activity act, final String code) {
        final String tok = ApiClient.prefs(act).getString("token", "");
        if (tok.isEmpty()) {
            Toast.makeText(act, "Sessão expirada. Faça login novamente.", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(act, "Ativando TV...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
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
        }).start();
    }

    private void checkAppUpdateNow() {
        if (valUpdate != null) valUpdate.setText("Verificando...");
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/app-version.json?t=" + System.currentTimeMillis()).openConnection();
                c.setConnectTimeout(7000);
                c.setReadTimeout(7000);
                if (c.getResponseCode() != 200) throw new Exception("Servidor indisponível");
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                int remoteCode = j.optInt("versionCode", 0);
                String remoteName = j.optString("versionName", "");
                String apkUrl = j.optString("apkUrl", ApiClient.SITE + "/Surubim.apk");
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                long localCode = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                String localName = pi.versionName;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (valUpdate != null) valUpdate.setText("Verificar");
                    if (remoteCode > localCode && !apkUrl.isEmpty()) {
                        new AlertDialog.Builder(this)
                                .setTitle("Nova versão disponível")
                                .setMessage("A versão v" + remoteName + " está disponível.\n\nVocê está na v" + localName + ". Deseja baixar agora?")
                                .setPositiveButton("Baixar atualização", (d, w) ->
                                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))))
                                .setNegativeButton("Agora não", null)
                                .show();
                    } else {
                        Toast.makeText(this, "Você já está na versão mais recente (v" + localName + ")", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (valUpdate != null) valUpdate.setText("Verificar");
                    Toast.makeText(this, "Não foi possível verificar atualizações agora.", Toast.LENGTH_SHORT).show();
                });
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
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
