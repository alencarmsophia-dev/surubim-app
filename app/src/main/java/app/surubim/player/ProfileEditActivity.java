package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * TELA 2 (Mobile) — Editar perfil (estilo nativo Netflix OLED #000000):
 * - Top bar limpa: voltar + "Editar perfil" + Salvar
 * - Avatar grande central (112dp, quadrado arredondado) + quadradinho branco com lápis preto no canto inferior direito
 * - Caixa de nome arredondada escura (#262626)
 * - Cards verticais nativos (#161618, raio 12dp, ícone vetorial + título/subtítulo + chevron >)
 * - Abre TELA 3 (ProfileIconPickerActivity) via startActivityForResult
 */
public class ProfileEditActivity extends AppCompatActivity {

    public static final String EXTRA_PROFILE_ID = "profile_id";
    private static final int REQ_PICK_ICON = 4091;
    private static Runnable pendingOnSaved;

    public static void launch(Activity from, String profileId, Runnable onSaved) {
        if (from == null || from.isFinishing() || from.isDestroyed()) return;
        pendingOnSaved = onSaved;
        Intent it = new Intent(from, ProfileEditActivity.class);
        it.putExtra(EXTRA_PROFILE_ID, profileId != null ? profileId : "p1");
        from.startActivity(it);
        try {
            from.overridePendingTransition(R.anim.surubim_slide_in_right, R.anim.surubim_slide_out_left);
        } catch (Throwable ignored) {}
    }

    private String profileId;
    private ProfileManager.Profile targetProfile;
    private String selectedAvatar;
    private String selectedColor;
    private boolean saving = false;

    private ProfilePickerHelper.AvatarCrestView previewAvatar;
    private EditText etName;
    private TextView tvIconSubtitle;
    private TextView tvSyncSubtitle;
    private TextView tvColorSubtitle;
    private TextView tvSave;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applySystemBars();

        profileId = getIntent() != null ? getIntent().getStringExtra(EXTRA_PROFILE_ID) : null;
        if (profileId == null || profileId.trim().isEmpty()) {
            ProfileManager.Profile active = ProfileManager.getActiveProfile(this);
            profileId = active != null ? active.id : "p1";
        }

        targetProfile = findProfile(profileId);
        if (targetProfile == null) {
            finish();
            return;
        }

        selectedAvatar = targetProfile.avatar != null && !targetProfile.avatar.isEmpty()
                ? targetProfile.avatar
                : (targetProfile.isKids ? "orig:panda" : "orig:leao");
        selectedColor = targetProfile.isKids ? "kids"
                : (targetProfile.color != null && !targetProfile.color.isEmpty() ? targetProfile.color : "gold");

        setContentView(buildUi());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) {
            pendingOnSaved = null;
        }
    }

    @Override
    public void finish() {
        super.finish();
        try {
            overridePendingTransition(R.anim.surubim_slide_in_left, R.anim.surubim_slide_out_right);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_ICON && resultCode == RESULT_OK && data != null) {
            String picked = data.getStringExtra(ProfileIconPickerActivity.EXTRA_SELECTED_AVATAR);
            if (picked != null && !picked.trim().isEmpty()) {
                selectedAvatar = picked.trim();
                refreshPreview();
            }
        }
    }

    private void applySystemBars() {
        try {
            Window w = getWindow();
            if (w != null && Build.VERSION.SDK_INT >= 21) {
                w.setStatusBarColor(Color.parseColor("#000000"));
                w.setNavigationBarColor(Color.parseColor("#000000"));
            }
        } catch (Throwable ignored) {}
    }

    private ProfileManager.Profile findProfile(String id) {
        for (ProfileManager.Profile p : ProfileManager.getProfiles(this)) {
            if (p.id.equals(id)) return p;
        }
        return ProfileManager.getActiveProfile(this);
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#000000"));

        // ==================== TOP BAR ====================
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.parseColor("#000000"));
        topBar.setPadding(dp(12), dp(8), dp(16), dp(8));

        FrameLayout btnBack = new FrameLayout(this);
        btnBack.setClickable(true);
        btnBack.setFocusable(true);
        ImageView ivBack = new ImageView(this);
        ivBack.setImageResource(R.drawable.ic_arrow_back_24);
        ivBack.setColorFilter(Color.WHITE);
        btnBack.addView(ivBack, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        btnBack.setOnClickListener(v -> finish());
        topBar.addView(btnBack, new LinearLayout.LayoutParams(dp(42), dp(42)));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Editar perfil");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = dp(10);
        topBar.addView(tvTitle, tLp);

        tvSave = new TextView(this);
        tvSave.setText("Salvar");
        tvSave.setTextColor(Color.WHITE);
        tvSave.setTextSize(15f);
        tvSave.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvSave.setPadding(dp(12), dp(8), dp(6), dp(8));
        tvSave.setClickable(true);
        tvSave.setFocusable(true);
        tvSave.setOnClickListener(v -> saveAndExit());
        topBar.addView(tvSave, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        // ==================== BODY SCROLL ====================
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(16), dp(18), dp(16), dp(36));

        // 1. AVATAR GRANDE CENTRAL (112dp) + QUADRADINHO BRANCO COM LÁPIS PRETO NO CANTO INFERIOR DIREITO
        FrameLayout avatarWrap = new FrameLayout(this);
        avatarWrap.setClipChildren(false);
        avatarWrap.setClipToPadding(false);
        avatarWrap.setClickable(true);
        avatarWrap.setFocusable(true);
        avatarWrap.setOnClickListener(v -> openIconPicker());
        applyPressFeedback(avatarWrap);

        previewAvatar = new ProfilePickerHelper.AvatarCrestView(this, selectedColor, targetProfile.name, selectedAvatar);
        avatarWrap.addView(previewAvatar, new FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER));

        // Quadradinho branco (#FFFFFF, raio 6dp) com lápis vetorial preto (#000000)
        FrameLayout editBadge = new FrameLayout(this);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(Color.WHITE);
        badgeBg.setCornerRadius(dp(6));
        editBadge.setBackground(badgeBg);
        if (Build.VERSION.SDK_INT >= 21) editBadge.setElevation(dp(4));

        ImageView ivPencil = new ImageView(this);
        ivPencil.setImageResource(R.drawable.ic_edit_pencil_24);
        ivPencil.setColorFilter(Color.BLACK);
        editBadge.addView(ivPencil, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));

        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                dp(28), dp(28), Gravity.BOTTOM | Gravity.END);
        bLp.rightMargin = dp(4);
        bLp.bottomMargin = dp(4);
        avatarWrap.addView(editBadge, bLp);

        LinearLayout.LayoutParams awLp = new LinearLayout.LayoutParams(dp(120), dp(120));
        awLp.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(avatarWrap, awLp);

        // 2. CAIXA DE NOME ARREDONDADA ESCURA (#262626)
        etName = new EditText(this);
        etName.setText(targetProfile.name);
        etName.setHint("Nome do perfil");
        etName.setHintTextColor(Color.parseColor("#8E8E93"));
        etName.setTextColor(Color.WHITE);
        etName.setTextSize(16f);
        etName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        etName.setSingleLine(true);
        etName.setGravity(Gravity.CENTER);
        etName.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(18) });
        etName.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#262626"));
        inputBg.setCornerRadius(dp(8));
        etName.setBackground(inputBg);

        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                dp(276), dp(52));
        etLp.topMargin = dp(20);
        etLp.bottomMargin = dp(26);
        etLp.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(etName, etLp);

        // 3. CARDS NATIVOS ESTILO NETFLIX (#161618, raio 12dp)
        boolean cloudAvailable = isCloudAvailable();

        // Card 1: Ícone do perfil -> abre TELA 3
        LinearLayout cardIcon = buildSettingCard(
                R.drawable.ic_profile_avatar_24,
                "Ícone do perfil",
                AvatarCatalog.labelFor(selectedAvatar),
                true,
                v -> openIconPicker()
        );
        tvIconSubtitle = (TextView) cardIcon.getTag();
        body.addView(cardIcon, cardLp(0));

        // Card 2: Sincronização na conta
        LinearLayout cardSync = buildSettingCard(
                R.drawable.ic_cloud_sync_24,
                "Sincronização na conta",
                cloudAvailable ? "Sincronizado no celular e na TV" : "Salvo localmente neste aparelho",
                cloudAvailable,
                v -> {
                    if (!cloudAvailable) {
                        Toast.makeText(this, "Entre na sua conta para sincronizar em outros aparelhos", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (tvSyncSubtitle != null) tvSyncSubtitle.setText("Sincronizando...");
                    CloudSyncHelper.updateProfileRemoteAsync(this, targetProfile.id, currentNameText(), targetProfile.isKids ? "kids" : selectedColor, selectedAvatar, null);
                    v.postDelayed(() -> {
                        if (!isFinishing() && !isDestroyed() && tvSyncSubtitle != null) {
                            tvSyncSubtitle.setText("Sincronizado no celular e na TV");
                        }
                    }, 900L);
                    Toast.makeText(this, "Perfil sincronizado na conta", Toast.LENGTH_SHORT).show();
                }
        );
        tvSyncSubtitle = (TextView) cardSync.getTag();
        body.addView(cardSync, cardLp(10));

        // Card 3: Cor de destaque (oculto no Perfil Kids)
        if (!targetProfile.isKids) {
            LinearLayout cardColor = buildSettingCard(
                    R.drawable.ic_palette_24,
                    "Cor de destaque",
                    colorLabel(selectedColor),
                    true,
                    v -> showColorPickerSheet()
            );
            tvColorSubtitle = (TextView) cardColor.getTag();
            body.addView(cardColor, cardLp(10));
        }

        // Card 4: Modo Kids / Classificação
        LinearLayout cardKids = buildSettingCard(
                R.drawable.ic_kids_shield_24,
                targetProfile.isKids ? "Modo Kids blindado" : "Classificação etária",
                targetProfile.isKids
                        ? "Somente animações e conteúdo livre para crianças"
                        : "Acesso ao catálogo completo da conta",
                false,
                v -> Toast.makeText(this,
                        targetProfile.isKids
                                ? "Este perfil exibe apenas conteúdo infantil seguro"
                                : "Perfil adulto com acesso completo ao catálogo",
                        Toast.LENGTH_SHORT).show()
        );
        body.addView(cardKids, cardLp(10));

        scroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private LinearLayout.LayoutParams cardLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout buildSettingCard(int iconRes, String title, String subtitle, boolean showChevron, View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(15), dp(14), dp(15));
        card.setClickable(true);
        card.setFocusable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#161618"));
        bg.setCornerRadius(dp(12));
        card.setBackground(bg);
        applyPressFeedback(card);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(Color.WHITE);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        iLp.rightMargin = dp(16);
        card.addView(iv, iLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(Color.WHITE);
        tvT.setTextSize(15f);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(tvT);

        TextView tvS = new TextView(this);
        tvS.setText(subtitle);
        tvS.setTextColor(Color.parseColor("#9E9EA3"));
        tvS.setTextSize(12.5f);
        tvS.setPadding(0, dp(2), 0, 0);
        texts.addView(tvS);

        card.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.setTag(tvS);

        if (showChevron) {
            ImageView chev = new ImageView(this);
            chev.setImageResource(R.drawable.ic_chevron_right_24);
            chev.setColorFilter(Color.parseColor("#9E9EA3"));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(20), dp(20));
            cLp.leftMargin = dp(8);
            card.addView(chev, cLp);
        }

        if (onClick != null) card.setOnClickListener(onClick);
        return card;
    }

    private void openIconPicker() {
        Intent it = new Intent(this, ProfileIconPickerActivity.class);
        it.putExtra(ProfileIconPickerActivity.EXTRA_PROFILE_ID, profileId);
        it.putExtra(ProfileIconPickerActivity.EXTRA_CURRENT_AVATAR, selectedAvatar);
        it.putExtra(ProfileIconPickerActivity.EXTRA_CURRENT_COLOR, selectedColor);
        it.putExtra(ProfileIconPickerActivity.EXTRA_PROFILE_NAME, currentNameText());
        it.putExtra(ProfileIconPickerActivity.EXTRA_KIDS_ONLY, targetProfile.isKids);
        startActivityForResult(it, REQ_PICK_ICON);
        try {
            overridePendingTransition(R.anim.surubim_slide_in_right, R.anim.surubim_slide_out_left);
        } catch (Throwable ignored) {}
    }

    private void showColorPickerSheet() {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(true);

        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(Color.parseColor("#99000000"));
        backdrop.setOnClickListener(v -> dlg.dismiss());

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(20), dp(20), dp(20), dp(28));
        GradientDrawable sBg = new GradientDrawable();
        sBg.setColor(Color.parseColor("#161618"));
        sBg.setCornerRadii(new float[]{ dp(18), dp(18), dp(18), dp(18), 0, 0, 0, 0 });
        sheet.setBackground(sBg);
        sheet.setClickable(true);

        TextView title = new TextView(this);
        title.setText("Cor de destaque");
        title.setTextColor(Color.WHITE);
        title.setTextSize(17f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, dp(16));
        sheet.addView(title);

        String[] keys = { "gold", "sapphire", "emerald", "ruby", "amethyst" };
        for (final String ck : keys) {
            boolean active = ck.equals(selectedColor);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(12), dp(12), dp(12));
            GradientDrawable rBg = new GradientDrawable();
            rBg.setColor(Color.parseColor(active ? "#262629" : "#00000000"));
            rBg.setCornerRadius(dp(10));
            row.setBackground(rBg);

            View dot = new View(this);
            GradientDrawable dBg = new GradientDrawable();
            dBg.setShape(GradientDrawable.OVAL);
            dBg.setColor(ProfileManager.primaryColor(ck));
            dot.setBackground(dBg);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(22), dp(22));
            dLp.rightMargin = dp(14);
            row.addView(dot, dLp);

            TextView lbl = new TextView(this);
            lbl.setText(colorLabel(ck));
            lbl.setTextColor(Color.WHITE);
            lbl.setTextSize(15f);
            row.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (active) {
                ImageView chk = new ImageView(this);
                chk.setImageResource(R.drawable.ic_check_24);
                chk.setColorFilter(Color.WHITE);
                row.addView(chk, new LinearLayout.LayoutParams(dp(20), dp(20)));
            }

            row.setOnClickListener(v -> {
                selectedColor = ck;
                refreshPreview();
                dlg.dismiss();
            });
            sheet.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        backdrop.addView(sheet, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        dlg.setContentView(backdrop);
        if (isFinishing() || isDestroyed()) return;
        try { dlg.show(); } catch (Throwable ignored) {}
    }

    private String currentNameText() {
        String s = etName != null && etName.getText() != null ? etName.getText().toString().trim() : "";
        return s.isEmpty() ? targetProfile.name : s;
    }

    private void refreshPreview() {
        if (previewAvatar != null) {
            previewAvatar.update(selectedColor, currentNameText(), selectedAvatar);
        }
        if (tvIconSubtitle != null) {
            tvIconSubtitle.setText(AvatarCatalog.labelFor(selectedAvatar));
        }
        if (tvColorSubtitle != null) {
            tvColorSubtitle.setText(colorLabel(selectedColor));
        }
    }

    private void saveAndExit() {
        if (saving) return;
        String nm = etName != null && etName.getText() != null ? etName.getText().toString().trim() : "";
        if (nm.isEmpty()) nm = targetProfile.name;

        saving = true;
        if (tvSave != null) tvSave.setAlpha(0.5f);

        final String finalColor = targetProfile.isKids ? "kids" : selectedColor;
        ProfileManager.updateProfileLocal(this, targetProfile.id, nm, finalColor, selectedAvatar);
        AvatarCatalog.recordHistory(this, targetProfile.id, selectedAvatar);
        if (isCloudAvailable()) {
            CloudSyncHelper.updateProfileRemoteAsync(this, targetProfile.id, nm, finalColor, selectedAvatar, null);
        }

        Runnable cb = pendingOnSaved;
        pendingOnSaved = null;
        if (cb != null) {
            try { cb.run(); } catch (Throwable ignored) {}
        }

        Toast.makeText(this,
                isCloudAvailable() ? "Perfil salvo e sincronizado" : "Perfil salvo",
                Toast.LENGTH_SHORT).show();
        finish();
    }

    private void applyPressFeedback(View v) {
        v.setOnTouchListener((view, ev) -> {
            int a = ev.getAction();
            if (a == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80L).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(120L).start();
            }
            return false;
        });
    }

    private static String colorLabel(String key) {
        if ("sapphire".equals(key)) return "Safira";
        if ("emerald".equals(key))  return "Esmeralda";
        if ("ruby".equals(key))     return "Rubi";
        if ("amethyst".equals(key)) return "Ametista";
        if ("kids".equals(key))     return "Kids";
        return "Ouro";
    }

    private boolean isCloudAvailable() {
        try {
            String tok = ApiClient.prefs(this).getString("token", "");
            return tok != null && !tok.trim().isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
