package app.surubim.player;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.util.List;

/**
 * TELA 3 (Mobile) — Escolha um ícone (estilo nativo Netflix OLED #000000):
 * - Top bar limpa: ic_arrow_back_24 + "Escolha um ícone"
 * - Fileiras horizontais (avatares quadrados 100dp, raio 10dp, gap 8dp, ZERO texto embaixo):
 *   1. Originais SURUBIM
 *   2. Histórico (oculto se vazio)
 *   3. 1 fileira por série icônica com LOGO OFICIAL PNG da série via TMDB + 3 retratos de personagens
 *      (Séries adultas ocultas no Modo Kids; animações Kids usam artes do desenho, nunca dubladores)
 */
public class ProfileIconPickerActivity extends AppCompatActivity {

    public static final String EXTRA_PROFILE_ID      = "profile_id";
    public static final String EXTRA_CURRENT_AVATAR  = "current_avatar";
    public static final String EXTRA_CURRENT_COLOR   = "current_color";
    public static final String EXTRA_PROFILE_NAME    = "profile_name";
    public static final String EXTRA_KIDS_ONLY       = "kids_only";
    public static final String EXTRA_SELECTED_AVATAR = "selected_avatar";

    private String profileId;
    private String currentAvatar;
    private String currentColor;
    private String profileName;
    private boolean kidsOnly;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Window w = getWindow();
            if (w != null && Build.VERSION.SDK_INT >= 21) {
                w.setStatusBarColor(Color.parseColor("#000000"));
                w.setNavigationBarColor(Color.parseColor("#000000"));
            }
        } catch (Throwable ignored) {}

        Intent it = getIntent();
        profileId     = it != null ? it.getStringExtra(EXTRA_PROFILE_ID) : "p1";
        currentAvatar = it != null ? it.getStringExtra(EXTRA_CURRENT_AVATAR) : "orig:leao";
        currentColor  = it != null ? it.getStringExtra(EXTRA_CURRENT_COLOR) : "gold";
        profileName   = it != null ? it.getStringExtra(EXTRA_PROFILE_NAME) : "Perfil";
        kidsOnly      = it != null && it.getBooleanExtra(EXTRA_KIDS_ONLY, false);

        if (currentAvatar == null) currentAvatar = "";
        if (currentColor == null) currentColor = kidsOnly ? "kids" : "gold";
        if (profileName == null || profileName.isEmpty()) profileName = "Perfil";

        setContentView(buildUi());
    }

    @Override
    public void finish() {
        super.finish();
        try {
            overridePendingTransition(R.anim.surubim_slide_in_left, R.anim.surubim_slide_out_right);
        } catch (Throwable ignored) {}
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
        tvTitle.setText("Escolha um ícone");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = dp(10);
        topBar.addView(tvTitle, tLp);

        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        // ==================== CARROSSÉIS ====================
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(8), 0, dp(32));

        // 1. Originais SURUBIM
        addTextHeader(content, "Os clássicos", false);
        LinearLayout origRow = createHorizontalRow(content);
        for (AvatarCatalog.AvatarOption opt : AvatarCatalog.getOriginals()) {
            origRow.addView(buildIconTile(opt.id), tileLp(origRow.getChildCount() > 0));
        }

        // 2. Histórico (oculto se vazio)
        List<String> history = AvatarCatalog.getHistory(this, profileId, kidsOnly);
        if (!history.isEmpty()) {
            addTextHeader(content, "Histórico", true);
            LinearLayout histRow = createHorizontalRow(content);
            for (String avId : history) {
                histRow.addView(buildIconTile(avId), tileLp(histRow.getChildCount() > 0));
            }
        }

        // 3. Fileiras por série com LOGO OFICIAL PNG (TMDB) + 3 personagens/artes
        List<AvatarCatalog.SeriesShelf> shelves = AvatarCatalog.getSeriesShelves(kidsOnly);
        for (AvatarCatalog.SeriesShelf shelf : shelves) {
            addSeriesLogoHeader(content, shelf);
            LinearLayout row = createHorizontalRow(content);
            for (AvatarCatalog.AvatarOption opt : shelf.slots) {
                row.addView(buildIconTile(opt.id), tileLp(row.getChildCount() > 0));
            }
        }

        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private void addTextHeader(LinearLayout parent, String text, boolean withTopMargin) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(16f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(14);
        lp.topMargin = dp(withTopMargin ? 22 : 6);
        lp.bottomMargin = dp(10);
        parent.addView(tv, lp);
    }

    private void addSeriesLogoHeader(LinearLayout parent, AvatarCatalog.SeriesShelf shelf) {
        FrameLayout headerBox = new FrameLayout(this);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(32));
        hLp.leftMargin = dp(14);
        hLp.rightMargin = dp(14);
        hLp.topMargin = dp(22);
        hLp.bottomMargin = dp(10);

        // Fallback tipográfico elegante (visível imediatamente enquanto logo PNG carrega)
        final TextView fallbackTv = new TextView(this);
        fallbackTv.setText(shelf.title.toUpperCase());
        fallbackTv.setTextColor(Color.parseColor("#F5F5F5"));
        fallbackTv.setTextSize(14.5f);
        fallbackTv.setLetterSpacing(0.08f);
        fallbackTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        headerBox.addView(fallbackTv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL));

        final ImageView logoIv = new ImageView(this);
        logoIv.setAdjustViewBounds(true);
        logoIv.setScaleType(ImageView.ScaleType.FIT_START);
        logoIv.setMaxWidth(dp(200));
        logoIv.setMaxHeight(dp(28));
        logoIv.setVisibility(View.GONE);
        headerBox.addView(logoIv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28), Gravity.START | Gravity.CENTER_VERTICAL));

        if (shelf.logoRes != 0) {
            logoIv.setImageResource(shelf.logoRes);
            logoIv.setAlpha(1f);
            logoIv.setVisibility(View.VISIBLE);
            fallbackTv.setVisibility(View.GONE);
        } else {
            AvatarCatalog.loadSeriesLogoAsync(this, shelf.tvId, (tvId, bmp) -> {
                if (!isFinishing() && !isDestroyed() && bmp != null && !bmp.isRecycled()) {
                    logoIv.setImageBitmap(bmp);
                    logoIv.setAlpha(0f);
                    logoIv.setVisibility(View.VISIBLE);
                    logoIv.animate().alpha(1f).setDuration(200L).start();
                    fallbackTv.setVisibility(View.GONE);
                }
            });
        }

        parent.addView(headerBox, hLp);
    }

    private LinearLayout createHorizontalRow(LinearLayout parent) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false);
        hsv.setPadding(dp(14), 0, dp(14), 0);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        hsv.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private LinearLayout.LayoutParams tileLp(boolean addGap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(100), dp(100));
        if (addGap) lp.leftMargin = dp(8);
        return lp;
    }

    private View buildIconTile(final String avatarId) {
        boolean isSelected = avatarId.equals(currentAvatar);

        FrameLayout box = new FrameLayout(this);
        box.setClickable(true);
        box.setFocusable(true);
        box.setContentDescription(AvatarCatalog.labelFor(avatarId));

        ProfilePickerHelper.AvatarCrestView crest = new ProfilePickerHelper.AvatarCrestView(
                this, currentColor, profileName, avatarId);
        box.addView(crest, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Borda branca discreta + ic_check_24 apenas no ícone atualmente selecionado
        if (isSelected) {
            View border = new View(this);
            GradientDrawable bGd = new GradientDrawable();
            bGd.setColor(Color.TRANSPARENT);
            bGd.setCornerRadius(dp(10));
            bGd.setStroke(dp(2), Color.parseColor(kidsOnly ? "#38BDF8" : "#FFFFFF"));
            border.setBackground(bGd);
            box.addView(border, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            FrameLayout chkWrap = new FrameLayout(this);
            GradientDrawable cBg = new GradientDrawable();
            cBg.setColor(Color.parseColor(kidsOnly ? "#38BDF8" : "#FFFFFF"));
            cBg.setCornerRadius(dp(99));
            chkWrap.setBackground(cBg);

            ImageView chkIv = new ImageView(this);
            chkIv.setImageResource(R.drawable.ic_check_24);
            chkIv.setColorFilter(Color.BLACK);
            chkWrap.addView(chkIv, new FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER));

            FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                    dp(20), dp(20), Gravity.TOP | Gravity.END);
            cLp.topMargin = dp(5);
            cLp.rightMargin = dp(5);
            box.addView(chkWrap, cLp);
        }

        box.setOnTouchListener((v, ev) -> {
            int a = ev.getAction();
            if (a == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80L).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start();
            }
            return false;
        });

        box.setOnClickListener(v -> {
            Intent res = new Intent();
            res.putExtra(EXTRA_SELECTED_AVATAR, avatarId);
            setResult(RESULT_OK, res);
            finish();
        });

        return box;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
