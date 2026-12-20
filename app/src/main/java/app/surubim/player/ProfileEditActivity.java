package app.surubim.player;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * Tela nativa dedicada de Edição de Perfil (estilo Netflix com identidade SURUBIM).
 * Suporta avatares quadrados arredondados (Originais SURUBIM + Séries TMDB + Animações Kids)
 * e sincronização R$ 0 entre dispositivos na mesma conta via /api/sync.
 */
public class ProfileEditActivity extends AppCompatActivity {

    public static final String EXTRA_PROFILE_ID = "profile_id";
    private static Runnable pendingOnSaved;

    public static void launch(Activity from, String profileId, Runnable onSaved) {
        if (from == null) return;
        pendingOnSaved = onSaved;
        Intent it = new Intent(from, ProfileEditActivity.class);
        if (profileId != null && !profileId.isEmpty()) {
            it.putExtra(EXTRA_PROFILE_ID, profileId);
        }
        from.startActivity(it);
        try {
            from.overridePendingTransition(R.anim.surubim_slide_in_right, R.anim.surubim_slide_out_left);
        } catch (Throwable ignored) {}
    }

    private ProfileManager.Profile targetProfile;
    private String selectedAvatar;
    private String selectedColor;
    private EditText etName;
    private ProfilePickerHelper.AvatarCrestView previewAvatar;
    private TextView tvAvatarCaption;
    private TextView tvSaveBtn;
    private final List<AvatarSlot> allSlots = new ArrayList<>();
    private final List<ColorChip> colorChips = new ArrayList<>();
    private boolean saving = false;

    private static class AvatarSlot {
        final String id;
        final FrameLayout frame;
        final ProfilePickerHelper.AvatarCrestView crest;
        final TextView label;
        final View checkBadge;
        AvatarSlot(String id, FrameLayout frame, ProfilePickerHelper.AvatarCrestView crest, TextView label, View checkBadge) {
            this.id = id;
            this.frame = frame;
            this.crest = crest;
            this.label = label;
            this.checkBadge = checkBadge;
        }
    }

    private static class ColorChip {
        final String key;
        final View swatch;
        final TextView label;
        final LinearLayout container;
        ColorChip(String key, View swatch, TextView label, LinearLayout container) {
            this.key = key;
            this.swatch = swatch;
            this.label = label;
            this.container = container;
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        if (w != null) {
            w.setStatusBarColor(Color.parseColor("#05070C"));
            w.setNavigationBarColor(Color.parseColor("#05070C"));
        }

        String reqId = getIntent().getStringExtra(EXTRA_PROFILE_ID);
        List<ProfileManager.Profile> list = ProfileManager.getDisplayProfiles(this);
        if (reqId != null && !reqId.isEmpty()) {
            for (ProfileManager.Profile p : list) {
                if (reqId.equals(p.id)) {
                    targetProfile = p;
                    break;
                }
            }
        }
        if (targetProfile == null) {
            targetProfile = ProfileManager.getActiveDisplayProfile(this);
        }
        if (targetProfile == null) {
            finish();
            return;
        }

        selectedColor = targetProfile.isKids ? "kids" : (targetProfile.color != null ? targetProfile.color : "gold");
        selectedAvatar = (targetProfile.avatar != null && !targetProfile.avatar.isEmpty())
                ? targetProfile.avatar
                : (targetProfile.isKids ? "orig:panda" : ProfileManager.defaultAvatarFor(targetProfile.id));

        buildUi();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setFitsSystemWindows(true);

        // ── 1. TOP BAR NATIVA ────────────────────────────────────────────────
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(14), dp(12), dp(16), dp(12));
        topBar.setBackgroundColor(Color.parseColor("#090C14"));

        TextView btnBack = new TextView(this);
        btnBack.setText("\u2190");
        btnBack.setTextColor(Color.parseColor("#F5F7FA"));
        btnBack.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        btnBack.setGravity(Gravity.CENTER);
        GradientDrawable backBg = new GradientDrawable();
        backBg.setShape(GradientDrawable.OVAL);
        backBg.setColor(Color.parseColor("#14FFFFFF"));
        btnBack.setBackground(backBg);
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        btnBack.setLayoutParams(backLp);
        btnBack.setOnClickListener(v -> finishWithSlide());
        topBar.addView(btnBack);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Editar perfil");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(14);
        tvTitle.setLayoutParams(titleLp);
        topBar.addView(tvTitle);

        tvSaveBtn = new TextView(this);
        tvSaveBtn.setText("Salvar");
        tvSaveBtn.setTextColor(Color.parseColor("#05070C"));
        tvSaveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvSaveBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvSaveBtn.setGravity(Gravity.CENTER);
        tvSaveBtn.setPadding(dp(18), dp(9), dp(18), dp(9));
        GradientDrawable saveBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                targetProfile.isKids
                        ? new int[]{Color.parseColor("#38BDF8"), Color.parseColor("#2DD4BF")}
                        : new int[]{Color.parseColor("#F6D98E"), Color.parseColor("#D9A441")}
        );
        saveBg.setCornerRadius(dp(22));
        tvSaveBtn.setBackground(saveBg);
        tvSaveBtn.setOnClickListener(v -> saveAndExit());
        topBar.addView(tvSaveBtn);

        root.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View topDivider = new View(this);
        topDivider.setBackgroundColor(Color.parseColor("#16FFFFFF"));
        root.addView(topDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        // ── 2. CONTEÚDO ROLÁVEL ──────────────────────────────────────────────
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(22), dp(20), dp(36));

        // 2A. Hero Preview quadrado arredondado central
        LinearLayout heroBox = new LinearLayout(this);
        heroBox.setOrientation(LinearLayout.VERTICAL);
        heroBox.setGravity(Gravity.CENTER_HORIZONTAL);

        FrameLayout previewWrap = new FrameLayout(this);
        LinearLayout.LayoutParams pwLp = new LinearLayout.LayoutParams(dp(120), dp(120));
        previewWrap.setLayoutParams(pwLp);

        previewAvatar = new ProfilePickerHelper.AvatarCrestView(this, selectedColor, targetProfile.name, selectedAvatar);
        previewWrap.addView(previewAvatar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Selo sutil no canto inferior direito do preview
        TextView badgeEdit = new TextView(this);
        badgeEdit.setText("\u270E");
        badgeEdit.setTextColor(Color.parseColor("#05070C"));
        badgeEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        badgeEdit.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(targetProfile.isKids ? Color.parseColor("#38BDF8") : Color.parseColor("#F1C970"));
        badgeBg.setStroke(dp(2), Color.parseColor("#05070C"));
        badgeEdit.setBackground(badgeBg);
        FrameLayout.LayoutParams beLp = new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM | Gravity.END);
        beLp.rightMargin = dp(4);
        beLp.bottomMargin = dp(4);
        previewWrap.addView(badgeEdit, beLp);
        heroBox.addView(previewWrap);

        tvAvatarCaption = new TextView(this);
        tvAvatarCaption.setTextColor(Color.parseColor("#A6B3C8"));
        tvAvatarCaption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvAvatarCaption.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        capLp.topMargin = dp(10);
        heroBox.addView(tvAvatarCaption, capLp);

        if (targetProfile.isKids) {
            TextView kidsTag = new TextView(this);
            kidsTag.setText("PERFIL KIDS BLINDADO");
            kidsTag.setTextColor(Color.parseColor("#E0F2FE"));
            kidsTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            kidsTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            kidsTag.setLetterSpacing(0.12f);
            kidsTag.setPadding(dp(12), dp(5), dp(12), dp(5));
            GradientDrawable ktBg = new GradientDrawable();
            ktBg.setColor(Color.parseColor("#2438BDF8"));
            ktBg.setCornerRadius(dp(99));
            ktBg.setStroke(dp(1), Color.parseColor("#8038BDF8"));
            kidsTag.setBackground(ktBg);
            LinearLayout.LayoutParams ktLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ktLp.topMargin = dp(8);
            heroBox.addView(kidsTag, ktLp);
        }

        // Aviso elegante de sincronização entre dispositivos (Celular <-> TV)
        LinearLayout syncPill = new LinearLayout(this);
        syncPill.setOrientation(LinearLayout.HORIZONTAL);
        syncPill.setGravity(Gravity.CENTER_VERTICAL);
        syncPill.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable spBg = new GradientDrawable();
        spBg.setColor(Color.parseColor("#111726"));
        spBg.setCornerRadius(dp(14));
        spBg.setStroke(dp(1), Color.parseColor("#2410B981"));
        syncPill.setBackground(spBg);

        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor("#10B981"));
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotLp.rightMargin = dp(9);
        syncPill.addView(dot, dotLp);

        TextView tvSync = new TextView(this);
        tvSync.setText("Sincronizado na sua conta \u00B7 Mesmo visual no celular e na TV");
        tvSync.setTextColor(Color.parseColor("#C7D4E5"));
        tvSync.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        syncPill.addView(tvSync);

        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.topMargin = dp(14);
        heroBox.addView(syncPill, spLp);

        body.addView(heroBox);

        // 2B. Campo Nome do Perfil
        body.addView(makeSectionTitle("NOME DO PERFIL", dp(24)));

        etName = new EditText(this);
        etName.setText(targetProfile.name != null ? targetProfile.name : "");
        etName.setSelection(etName.getText().length());
        etName.setHint("Digite o nome do perfil");
        etName.setHintTextColor(Color.parseColor("#5C6A80"));
        etName.setTextColor(Color.WHITE);
        etName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        etName.setSingleLine(true);
        etName.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        etName.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        etName.setPadding(dp(16), dp(14), dp(16), dp(14));
        etName.setBackground(makeInputBg(false));
        etName.setOnFocusChangeListener((v, hasFocus) -> etName.setBackground(makeInputBg(hasFocus)));
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = dp(8);
        body.addView(etName, nameLp);

        // 2C. Prateleiras de Avatares (Originais SURUBIM + Séries TMDB + Kids)
        addAvatarShelf(body, AvatarCatalog.CAT_ORIGINALS, "Exclusivos do ecossistema", false);
        if (!targetProfile.isKids) {
            addAvatarShelf(body, AvatarCatalog.CAT_SERIES, "Via TMDB \u00B7 Alta definição", false);
        }
        addAvatarShelf(body, AvatarCatalog.CAT_KIDS, "Classificação livre", true);

        // 2D. Cor de destaque (se não for perfil Kids)
        if (!targetProfile.isKids) {
            body.addView(makeSectionTitle("COR DO PERFIL", dp(24)));
            HorizontalScrollView hsvColors = new HorizontalScrollView(this);
            hsvColors.setHorizontalScrollBarEnabled(false);
            LinearLayout colorRow = new LinearLayout(this);
            colorRow.setOrientation(LinearLayout.HORIZONTAL);
            colorRow.setPadding(dp(2), dp(10), dp(2), dp(6));

            String[][] colorDefs = {
                    {"gold",     "Ouro"},
                    {"sapphire", "Safira"},
                    {"emerald",  "Esmeralda"},
                    {"ruby",     "Rubi"},
                    {"amethyst", "Ametista"}
            };
            for (String[] cd : colorDefs) {
                final String cKey = cd[0];
                final String cName = cd[1];
                LinearLayout chip = new LinearLayout(this);
                chip.setOrientation(LinearLayout.HORIZONTAL);
                chip.setGravity(Gravity.CENTER_VERTICAL);
                chip.setPadding(dp(12), dp(9), dp(14), dp(9));

                View sw = new View(this);
                GradientDrawable swBg = new GradientDrawable();
                swBg.setShape(GradientDrawable.OVAL);
                swBg.setColor(ProfileManager.primaryColor(cKey));
                sw.setBackground(swBg);
                LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dp(16), dp(16));
                swLp.rightMargin = dp(8);
                chip.addView(sw, swLp);

                TextView lbl = new TextView(this);
                lbl.setText(cName);
                lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                chip.addView(lbl);

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(10);
                colorRow.addView(chip, clp);

                colorChips.add(new ColorChip(cKey, sw, lbl, chip));
                chip.setOnClickListener(v -> {
                    selectedColor = cKey;
                    refreshSelections();
                });
            }
            hsvColors.addView(colorRow);
            body.addView(hsvColors, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        refreshSelections();
    }

    private void addAvatarShelf(LinearLayout parent, String category, String subtitle, boolean kidsOnly) {
        List<AvatarCatalog.AvatarOption> items = AvatarCatalog.getByCategory(category, kidsOnly);
        if (items.isEmpty()) return;

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(24);
        hdr.setLayoutParams(hlp);

        TextView tvCat = new TextView(this);
        tvCat.setText(category.toUpperCase());
        tvCat.setTextColor(Color.parseColor("#E8EEF7"));
        tvCat.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvCat.setLetterSpacing(0.14f);
        tvCat.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hdr.addView(tvCat, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvSub = new TextView(this);
        tvSub.setText(subtitle);
        tvSub.setTextColor(Color.parseColor("#7E8DA6"));
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        hdr.addView(tvSub);
        parent.addView(hdr);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false);
        hsv.setClipChildren(false);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipToPadding(false);
        row.setClipChildren(false);
        row.setPadding(dp(2), dp(12), dp(6), dp(6));

        for (final AvatarCatalog.AvatarOption opt : items) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setClipChildren(false);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(dp(90), ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.rightMargin = dp(12);
            card.setLayoutParams(cardLp);

            FrameLayout frame = new FrameLayout(this);
            frame.setPadding(dp(3), dp(3), dp(3), dp(3));
            LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(dp(86), dp(86));
            frame.setLayoutParams(fLp);

            ProfilePickerHelper.AvatarCrestView crest = new ProfilePickerHelper.AvatarCrestView(
                    this, selectedColor, targetProfile.name, opt.id);
            frame.addView(crest, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TextView chk = new TextView(this);
            chk.setText("\u2713");
            chk.setTextColor(Color.parseColor("#05070C"));
            chk.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            chk.setTypeface(Typeface.DEFAULT_BOLD);
            chk.setGravity(Gravity.CENTER);
            GradientDrawable chkBg = new GradientDrawable();
            chkBg.setShape(GradientDrawable.OVAL);
            chkBg.setColor(targetProfile.isKids ? Color.parseColor("#38BDF8") : Color.parseColor("#F1C970"));
            chk.setBackground(chkBg);
            FrameLayout.LayoutParams chkLp = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.END);
            chkLp.topMargin = dp(4);
            chkLp.rightMargin = dp(4);
            frame.addView(chk, chkLp);

            card.addView(frame);

            TextView lbl = new TextView(this);
            lbl.setText(opt.label);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            lbl.setGravity(Gravity.CENTER);
            lbl.setMaxLines(1);
            lbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lblLp.topMargin = dp(6);
            card.addView(lbl, lblLp);

            allSlots.add(new AvatarSlot(opt.id, frame, crest, lbl, chk));
            card.setOnClickListener(v -> {
                selectedAvatar = opt.id;
                refreshSelections();
            });
            row.addView(card);
        }

        hsv.addView(row);
        parent.addView(hsv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private TextView makeSectionTitle(String text, int topMarginPx) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#E8EEF7"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setLetterSpacing(0.14f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMarginPx;
        tv.setLayoutParams(lp);
        return tv;
    }

    private GradientDrawable makeInputBg(boolean focused) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor("#0D1320"));
        gd.setCornerRadius(dp(14));
        int strokeCol = focused
                ? (targetProfile.isKids ? Color.parseColor("#38BDF8") : Color.parseColor("#E5B85C"))
                : Color.parseColor("#22FFFFFF");
        gd.setStroke(dp(focused ? 2 : 1), strokeCol);
        return gd;
    }

    private void refreshSelections() {
        String currentName = (etName != null && etName.getText().length() > 0)
                ? etName.getText().toString().trim()
                : targetProfile.name;
        if (previewAvatar != null) {
            previewAvatar.update(selectedColor, currentName, selectedAvatar);
        }
        if (tvAvatarCaption != null) {
            String sourceTag = (selectedAvatar != null && selectedAvatar.startsWith("tmdb:"))
                    ? "TMDB"
                    : "SURUBIM";
            tvAvatarCaption.setText(AvatarCatalog.labelFor(selectedAvatar) + " \u00B7 " + sourceTag);
        }

        int accent = targetProfile.isKids
                ? Color.parseColor("#38BDF8")
                : Color.parseColor("#F1C970");

        for (AvatarSlot slot : allSlots) {
            boolean sel = slot.id.equals(selectedAvatar);
            if ("mono".equals(slot.id)) {
                slot.crest.update(selectedColor, currentName, "mono");
            }
            GradientDrawable fg = new GradientDrawable();
            fg.setColor(Color.TRANSPARENT);
            fg.setCornerRadius(dp(18));
            fg.setStroke(dp(sel ? 2 : 1), sel ? accent : Color.parseColor("#18FFFFFF"));
            slot.frame.setBackground(fg);
            slot.checkBadge.setVisibility(sel ? View.VISIBLE : View.GONE);
            slot.label.setTextColor(sel ? Color.WHITE : Color.parseColor("#8A97AD"));
            slot.label.setTypeface(Typeface.create("sans-serif-medium", sel ? Typeface.BOLD : Typeface.NORMAL));
            slot.frame.animate().scaleX(sel ? 1.05f : 1.0f).scaleY(sel ? 1.05f : 1.0f).setDuration(140).start();
        }

        for (ColorChip chip : colorChips) {
            boolean sel = chip.key.equals(selectedColor);
            int c = ProfileManager.primaryColor(chip.key);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(sel ? Color.parseColor("#1A2234") : Color.parseColor("#0D1320"));
            bg.setCornerRadius(dp(99));
            bg.setStroke(dp(sel ? 2 : 1), sel ? c : Color.parseColor("#1CFFFFFF"));
            chip.container.setBackground(bg);
            chip.label.setTextColor(sel ? Color.WHITE : Color.parseColor("#9BA8BC"));
        }
    }

    private void saveAndExit() {
        if (saving) return;
        saving = true;
        String nm = etName.getText().toString().trim();
        if (nm.isEmpty()) nm = targetProfile.name;
        final String finalName = nm;
        final String finalColor = targetProfile.isKids ? "kids" : selectedColor;
        final String finalAvatar = selectedAvatar;

        ProfileManager.updateProfileLocal(this, targetProfile.id, finalName, finalColor, finalAvatar);
        if (tvSaveBtn != null) tvSaveBtn.setText("Salvando...");

        CloudSyncHelper.updateProfileRemoteAsync(this, targetProfile.id, finalName, finalColor, finalAvatar, synced -> {
            if (isFinishing() || isDestroyed()) return;
            Toast.makeText(
                    ProfileEditActivity.this,
                    synced ? "Perfil salvo e sincronizado na conta" : "Perfil salvo localmente",
                    Toast.LENGTH_SHORT
            ).show();
            Runnable cb = pendingOnSaved;
            pendingOnSaved = null;
            if (cb != null) {
                try { cb.run(); } catch (Throwable ignored) {}
            }
            finishWithSlide();
        });
    }

    private void finishWithSlide() {
        finish();
        try {
            overridePendingTransition(R.anim.surubim_slide_in_left, R.anim.surubim_slide_out_right);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onBackPressed() {
        finishWithSlide();
    }
}
