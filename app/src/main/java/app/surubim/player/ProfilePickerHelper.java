package app.surubim.player;

import android.animation.ObjectAnimator;
import android.view.animation.LinearInterpolator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.util.Map;
import java.util.HashMap;
import android.widget.HorizontalScrollView;
import android.graphics.Path;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Tela de seleção e edição de Perfis (Conta Dupla) para Celular:
 * - Tela cheia real (edge-to-edge, sem vazar fundo da Home no topo/status bar)
 * - Banner cinematográfico mesclado em degradê na parte inferior com transição lenta e suave (sem texto/botões)
 * - Avatares vetoriais exclusivos SURUBIM
 */
public class ProfilePickerHelper {

    private static final String PREF_BANNERS = "surubim_profile_banners";
    private static final String KEY_URLS = "urls_json";
    private static final String KEY_TS = "urls_ts";
    private static final long BANNER_TTL_MS = 12L * 60L * 60L * 1000L;
    private static final String[] TMDB_KEYS = {
            "1924847c6443ccece618e3d11fd1157c",
            "2e4bd757fb3c9abfc765e99a37fd8cec",
            "b95bdc9e0ea55b5e22569d1caf0a47c9"
    };

    public static class AvatarCrestView extends View {
        private static final Map<String, Bitmap> AVATAR_BMP_CACHE = new HashMap<>();
        private String colorKey;
        private String initial;
        private String avatarId;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF oval = new RectF();
        private final Path clipPath = new Path();

        public AvatarCrestView(Context ctx, String colorKey, String name) {
            this(ctx, colorKey, name, "");
        }

        public AvatarCrestView(Context ctx, String colorKey, String name, String avatarId) {
            super(ctx);
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            this.avatarId = avatarId != null ? avatarId : "";
            ringPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        }

        public void update(String colorKey, String name) {
            update(colorKey, name, this.avatarId);
        }

        public void update(String colorKey, String name, String avatarId) {
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            this.avatarId = avatarId != null ? avatarId : "";
            invalidate();
        }

        private static int avatarResId(String id) {
            if ("astro".equals(id)) return R.drawable.av_astro;
            if ("cat".equals(id)) return R.drawable.av_cat;
            if ("fox".equals(id)) return R.drawable.av_fox;
            if ("robot".equals(id)) return R.drawable.av_robot;
            if ("lion".equals(id)) return R.drawable.av_lion;
            if ("owl".equals(id)) return R.drawable.av_owl;
            return 0;
        }

        private static Bitmap getAvatarBitmap(Context ctx, String id) {
            int resId = avatarResId(id);
            if (resId == 0 || ctx == null) return null;
            synchronized (AVATAR_BMP_CACHE) {
                Bitmap b = AVATAR_BMP_CACHE.get(id);
                if (b != null && !b.isRecycled()) return b;
                try {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inPreferredConfig = Bitmap.Config.RGB_565;
                    b = BitmapFactory.decodeResource(ctx.getResources(), resId, opts);
                    if (b != null) AVATAR_BMP_CACHE.put(id, b);
                    return b;
                } catch (Exception ignored) {
                    return null;
                }
            }
        }

        private static String extractInitial(String name) {
            if (name == null) return "S";
            String t = name.trim();
            return t.isEmpty() ? "S" : t.substring(0, 1).toUpperCase();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w * 0.5f, cy = h * 0.5f;
            float r = Math.min(w, h) * 0.48f;
            int mainC = ProfileManager.primaryColor(colorKey);
            int lightC = ProfileManager.accentLightColor(colorKey);
            int darkC = ProfileManager.darkSurfaceColor(colorKey);
            float stroke = Math.max(2f, r * 0.055f);

            Bitmap avBmp = getAvatarBitmap(getContext(), avatarId);
            if (avBmp != null && !avBmp.isRecycled()) {
                float imgR = r - stroke * 0.5f;
                clipPath.reset();
                clipPath.addCircle(cx, cy, imgR, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clipPath);
                oval.set(cx - imgR, cy - imgR, cx + imgR, cy + imgR);
                canvas.drawBitmap(avBmp, null, oval, bmpPaint);
                canvas.restore();

                ringPaint.setStrokeWidth(stroke);
                ringPaint.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                        lightC, mainC, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, r - stroke, ringPaint);
                return;
            }

            bgPaint.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    blend(darkC, mainC, 0.24f), darkC, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, bgPaint);

            ringPaint.setStrokeWidth(stroke);
            ringPaint.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    lightC, mainC, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r - stroke, ringPaint);

            float innerR = r * 0.74f;
            oval.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR);
            arcPaint.setStrokeWidth(Math.max(1.5f, r * 0.032f));
            arcPaint.setColor(Color.argb(90, Color.red(lightC), Color.green(lightC), Color.blue(lightC)));
            canvas.drawArc(oval, -52f, 104f, false, arcPaint);
            canvas.drawArc(oval, 128f, 104f, false, arcPaint);

            textPaint.setTextSize(r * 0.88f);
            textPaint.setColor(Color.parseColor("#F7F9FC"));
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float ty = cy - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(initial, cx, ty, textPaint);
        }

        private static int blend(int c1, int c2, float ratio) {
            float inv = 1f - ratio;
            return Color.rgb(
                    Math.round(Color.red(c1) * inv + Color.red(c2) * ratio),
                    Math.round(Color.green(c1) * inv + Color.green(c2) * ratio),
                    Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio)
            );
        }
    }

    private static class LoadingRingView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();

        LoadingRingView(Context ctx) {
            super(ctx);
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setColor(Color.parseColor("#24FFFFFF"));
            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            arcPaint.setColor(Color.parseColor("#E8BC66"));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float stroke = Math.max(2.5f, Math.min(w, h) * 0.08f);
            trackPaint.setStrokeWidth(stroke);
            arcPaint.setStrokeWidth(stroke);
            float pad = stroke * 0.8f;
            oval.set(pad, pad, w - pad, h - pad);
            canvas.drawArc(oval, 0f, 360f, false, trackPaint);
            canvas.drawArc(oval, -90f, 115f, false, arcPaint);
        }
    }

    private static void applyEdgeToEdgeWindow(Dialog dlg) {
        Window w = dlg.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(Color.parseColor("#06080D")));
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        w.setStatusBarColor(Color.parseColor("#06080D"));
        w.setNavigationBarColor(Color.parseColor("#04060A"));
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
    }

    private static int getStatusBarHeight(Context ctx) {
        int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return resId > 0 ? ctx.getResources().getDimensionPixelSize(resId) : dp(ctx, 28);
    }

    public static void showPickerDialog(final Activity act, final Runnable onSelected) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final List<ProfileManager.Profile> profiles = ProfileManager.getProfiles(act);
        if (profiles.size() < 2) {
            if (onSelected != null) onSelected.run();
            return;
        }

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(true);

        final FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#06080D"));

        // Palco completo do seletor (banner + perfis), revelado suavemente só após o 1º banner carregar
        final FrameLayout pickerStage = new FrameLayout(act);
        pickerStage.setAlpha(0f);
        pickerStage.setVisibility(View.INVISIBLE);
        root.addView(pickerStage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ==================== CAMADA 1: BANNER CINEMATOGRÁFICO MESCLADO EMBAIXO ====================
        // Sem texto, sem botões, sem bordas quadradas — degradê suave conectando ao fundo obsidian
        int screenH = act.getResources().getDisplayMetrics().heightPixels;
        int bannerH = Math.max(dp(act, 260), Math.round(screenH * 0.45f));

        final FrameLayout bannerStage = new FrameLayout(act);
        bannerStage.setClickable(false);
        bannerStage.setFocusable(false);

        final ImageView imgA = new ImageView(act);
        imgA.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imgA.setAlpha(0f);
        bannerStage.addView(imgA, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final ImageView imgB = new ImageView(act);
        imgB.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imgB.setAlpha(0f);
        bannerStage.addView(imgB, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Degradê superior suave (funde o banner organicamente no fundo #06080D sem linha reta!)
        View topBlend = new View(act);
        topBlend.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        Color.parseColor("#FF06080D"),
                        Color.parseColor("#F506080D"),
                        Color.parseColor("#B806080D"),
                        Color.parseColor("#3806080D"),
                        Color.parseColor("#0006080D")
                }
        ));
        bannerStage.addView(topBlend, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(bannerH * 0.56f), Gravity.TOP));

        // Vinheta inferior sutil para acabamento cinematográfico
        View botBlend = new View(act);
        botBlend.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{
                        Color.parseColor("#D804060A"),
                        Color.parseColor("#5504060A"),
                        Color.parseColor("#0004060A")
                }
        ));
        bannerStage.addView(botBlend, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(bannerH * 0.28f), Gravity.BOTTOM));

        pickerStage.addView(bannerStage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, bannerH, Gravity.BOTTOM));

        // ==================== CAMADA 2: CONTEÚDO DOS PERFIS (ACIMA DO BANNER) ====================
        final LinearLayout content = new LinearLayout(act);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        int topPad = getStatusBarHeight(act) + dp(act, 30);
        content.setPadding(dp(act, 20), topPad, dp(act, 20), dp(act, 24));
        pickerStage.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout brandRow = new LinearLayout(act);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = new TextView(act);
        brand.setText("SURUBIM");
        brand.setTextColor(Color.parseColor("#F3F5FA"));
        brand.setTextSize(15.5f);
        brand.setLetterSpacing(0.24f);
        brand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brandRow.addView(brand);
        content.addView(brandRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView heading = new TextView(act);
        heading.setText("Quem está assistindo?");
        heading.setTextColor(Color.parseColor("#F4F6FA"));
        heading.setTextSize(22f);
        heading.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        heading.setPadding(0, dp(act, 24), 0, dp(act, 22));
        content.addView(heading, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout cardsRow = new LinearLayout(act);
        cardsRow.setOrientation(LinearLayout.HORIZONTAL);
        cardsRow.setGravity(Gravity.CENTER);
        content.addView(cardsRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final boolean[] editMode = { false };
        final Button btnEdit = new Button(act);
        btnEdit.setText("Editar perfis");
        btnEdit.setAllCaps(false);
        btnEdit.setTextColor(Color.parseColor("#C8D1E2"));
        btnEdit.setTextSize(13.5f);
        btnEdit.setPadding(dp(act, 24), 0, dp(act, 24), 0);
        btnEdit.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) btnEdit.setDefaultFocusHighlightEnabled(false);
        btnEdit.setBackground(makePillBg(act));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 40));
        elp.topMargin = dp(act, 22);
        content.addView(btnEdit, elp);

        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            cardsRow.removeAllViews();
            List<ProfileManager.Profile> curList = ProfileManager.getProfiles(act);
            String activeId = ProfileManager.getActiveProfileId(act);
            View firstCard = null;

            for (int i = 0; i < curList.size(); i++) {
                final ProfileManager.Profile pr = curList.get(i);
                LinearLayout card = new LinearLayout(act);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setGravity(Gravity.CENTER_HORIZONTAL);
                card.setPadding(dp(act, 16), dp(act, 18), dp(act, 16), dp(act, 16));
                card.setFocusable(true);
                card.setClickable(true);
                if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
                card.setBackground(makeProfileCardBg(act, pr.color));

                AvatarCrestView avatar = new AvatarCrestView(act, pr.color, pr.name, pr.avatar);
                card.addView(avatar, new LinearLayout.LayoutParams(dp(act, 80), dp(act, 80)));

                TextView tvName = new TextView(act);
                tvName.setText(pr.name);
                tvName.setTextColor(Color.parseColor("#F4F6FA"));
                tvName.setTextSize(17.5f);
                tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                tvName.setPadding(0, dp(act, 14), 0, dp(act, 4));
                card.addView(tvName);

                TextView tvSub = new TextView(act);
                if (editMode[0]) {
                    tvSub.setText("Alterar nome e cor");
                    tvSub.setTextColor(Color.parseColor("#E6BE6A"));
                } else {
                    tvSub.setText(pr.id.equals(activeId) ? "Perfil ativo" : "Entrar");
                    tvSub.setTextColor(Color.parseColor(pr.id.equals(activeId) ? "#D9A441" : "#7E899E"));
                }
                tvSub.setTextSize(12f);
                card.addView(tvSub);

                card.setOnClickListener(v -> {
                    if (editMode[0]) {
                        showEditProfileDialog(act, pr, () -> renderRef[0].run());
                    } else {
                        dlg.dismiss();
                        showSwitchOverlayAndRun(act, pr, onSelected);
                    }
                });

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(act, 146), ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) clp.leftMargin = dp(act, 14);
                cardsRow.addView(card, clp);
                if (i == 0) firstCard = card;
            }
            heading.setText(editMode[0] ? "Selecione um perfil para editar" : "Quem está assistindo?");
            btnEdit.setText(editMode[0] ? "Concluir edição" : "Editar perfis");
            if (firstCard != null) firstCard.requestFocus();
        };

        btnEdit.setOnClickListener(v -> {
            editMode[0] = !editMode[0];
            renderRef[0].run();
        });

        // ==================== SLIDESHOW LENTO E SUAVE DOS BANNERS EMBAIXO ====================
        final Handler slideHandler = new Handler(Looper.getMainLooper());
        final boolean[] alive = { true };
        final List<String> bannerUrls = new ArrayList<>();
        final int[] curIdx = { 0 };
        final boolean[] useA = { true };
        final Runnable[] cycleTask = new Runnable[1];

        cycleTask[0] = () -> {
            if (!alive[0] || !dlg.isShowing() || bannerUrls.isEmpty()) return;
            String nextUrl = bannerUrls.get(curIdx[0] % bannerUrls.size());
            curIdx[0] = (curIdx[0] + 1) % bannerUrls.size();

            ImageLoader.get(act).loadHeroWithCallback(nextUrl, bmp -> {
                if (!alive[0] || !dlg.isShowing() || bmp == null) {
                    if (alive[0] && dlg.isShowing()) slideHandler.postDelayed(cycleTask[0], 3500L);
                    return;
                }
                ImageView inView = useA[0] ? imgA : imgB;
                ImageView outView = useA[0] ? imgB : imgA;
                useA[0] = !useA[0];

                inView.animate().cancel();
                outView.animate().cancel();
                inView.setImageBitmap(bmp);
                inView.setAlpha(0f);
                inView.setScaleX(1.0f);
                inView.setScaleY(1.0f);
                inView.bringToFront();
                topBlend.bringToFront();
                botBlend.bringToFront();

                // Transição bem lenta e suave (1.8s crossfade independente + leve zoom panorâmico de 9s)
                ObjectAnimator fadeIn = ObjectAnimator.ofFloat(inView, "alpha", 0f, 0.78f);
                fadeIn.setDuration(1800L);
                fadeIn.start();
                inView.animate()
                        .scaleX(1.06f)
                        .scaleY(1.06f)
                        .setDuration(9000L)
                        .start();
                ObjectAnimator fadeOut = ObjectAnimator.ofFloat(outView, "alpha", outView.getAlpha(), 0f);
                fadeOut.setDuration(1800L);
                fadeOut.start();

                slideHandler.postDelayed(cycleTask[0], 7500L);
            });
        };

        // ==================== CAMADA 3: ANIMAÇÃO DE CARREGAMENTO (PRÉ-CARREGA 1º BANNER) ====================
        final LinearLayout preloadOverlay = new LinearLayout(act);
        preloadOverlay.setOrientation(LinearLayout.VERTICAL);
        preloadOverlay.setGravity(Gravity.CENTER);
        preloadOverlay.setBackgroundColor(Color.parseColor("#06080D"));
        preloadOverlay.setClickable(true);

        TextView loadBrand = new TextView(act);
        loadBrand.setText("SURUBIM");
        loadBrand.setTextColor(Color.parseColor("#E8BC66"));
        loadBrand.setTextSize(17f);
        loadBrand.setLetterSpacing(0.28f);
        loadBrand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        preloadOverlay.addView(loadBrand, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LoadingRingView loadRing = new LoadingRingView(act);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(act, 34), dp(act, 34));
        rlp.topMargin = dp(act, 20);
        preloadOverlay.addView(loadRing, rlp);

        root.addView(preloadOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final ObjectAnimator ringSpin = ObjectAnimator.ofFloat(loadRing, "rotation", 0f, 360f);
        ringSpin.setDuration(950L);
        ringSpin.setRepeatCount(ObjectAnimator.INFINITE);
        ringSpin.setInterpolator(new LinearInterpolator());

        final boolean[] revealed = { false };
        final Runnable[] revealFallback = new Runnable[1];

        final java.util.function.Consumer<Bitmap> revealPicker = (firstBmp) -> {
            if (!alive[0] || !dlg.isShowing() || revealed[0]) return;
            revealed[0] = true;
            if (revealFallback[0] != null) slideHandler.removeCallbacks(revealFallback[0]);

            if (firstBmp != null) {
                imgA.setImageBitmap(firstBmp);
                imgA.setAlpha(0.78f);
                imgA.setScaleX(1.0f);
                imgA.setScaleY(1.0f);
                imgA.bringToFront();
                topBlend.bringToFront();
                botBlend.bringToFront();
                useA[0] = false;
                imgA.animate().scaleX(1.06f).scaleY(1.06f).setDuration(9000L).start();
                slideHandler.postDelayed(cycleTask[0], 7500L);
            } else if (!bannerUrls.isEmpty()) {
                slideHandler.post(cycleTask[0]);
            }

            pickerStage.setVisibility(View.VISIBLE);
            pickerStage.animate().alpha(1f).setDuration(380L).start();
            preloadOverlay.animate().alpha(0f).setDuration(320L).withEndAction(() -> {
                ringSpin.cancel();
                preloadOverlay.setVisibility(View.GONE);
            }).start();
        };

        revealFallback[0] = () -> revealPicker.accept(null);

        final Runnable startFirstBannerPreload = () -> {
            if (!alive[0] || !dlg.isShowing() || revealed[0] || bannerUrls.isEmpty()) return;
            String firstUrl = bannerUrls.get(0);
            curIdx[0] = 1 % bannerUrls.size();
            ImageLoader.get(act).loadHeroWithCallback(firstUrl, bmp -> {
                if (!alive[0] || !dlg.isShowing() || revealed[0]) return;
                revealPicker.accept(bmp);
            });
        };

        dlg.setOnDismissListener(d -> {
            alive[0] = false;
            ringSpin.cancel();
            slideHandler.removeCallbacksAndMessages(null);
            imgA.animate().cancel();
            imgB.animate().cancel();
            pickerStage.animate().cancel();
            preloadOverlay.animate().cancel();
        });

        dlg.setContentView(root);
        applyEdgeToEdgeWindow(dlg);
        dlg.show();
        renderRef[0].run();
        ringSpin.start();

        // Timeout de segurança (2.6s) para nunca travar em internet lenta ou offline
        slideHandler.postDelayed(revealFallback[0], 2600L);

        // Pré-carrega o 1º banner antes de revelar os perfis; renova lista em segundo plano se TTL > 12h
        List<String> cached = readCachedBanners(act);
        if (!cached.isEmpty()) {
            Collections.shuffle(cached);
            bannerUrls.addAll(cached);
            startFirstBannerPreload.run();
        }
        refreshBannersAsync(act, fresh -> {
            if (!alive[0] || !dlg.isShowing() || fresh == null || fresh.isEmpty()) return;
            boolean wasEmpty = bannerUrls.isEmpty();
            bannerUrls.clear();
            bannerUrls.addAll(fresh);
            Collections.shuffle(bannerUrls);
            if (wasEmpty) {
                curIdx[0] = 0;
                if (!revealed[0]) {
                    startFirstBannerPreload.run();
                } else {
                    slideHandler.post(cycleTask[0]);
                }
            }
        });
    }

    private interface BannerListCallback {
        void onResult(List<String> urls);
    }

    private static List<String> readCachedBanners(Context ctx) {
        List<String> out = new ArrayList<>();
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_BANNERS, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_URLS, "");
            if (raw != null && !raw.isEmpty()) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String u = arr.optString(i, "");
                    if (u.startsWith("http")) out.add(u);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void refreshBannersAsync(final Context ctx, final BannerListCallback cb) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_BANNERS, Context.MODE_PRIVATE);
            long ts = sp.getLong(KEY_TS, 0L);
            if (ts > 0 && (System.currentTimeMillis() - ts) < BANNER_TTL_MS && !readCachedBanners(ctx).isEmpty()) {
                return;
            }
        } catch (Exception ignored) {}

        AppExecutors.io(() -> {
            List<String> fetched = new ArrayList<>();
            for (String key : TMDB_KEYS) {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL("https://api.themoviedb.org/3/trending/all/week?api_key=" + key + "&language=pt-BR");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(4500);
                    conn.setReadTimeout(4500);
                    conn.setRequestProperty("Accept", "application/json");
                    if (conn.getResponseCode() == 200) {
                        BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        br.close();
                        JSONObject json = new JSONObject(sb.toString());
                        JSONArray res = json.optJSONArray("results");
                        if (res != null) {
                            for (int i = 0; i < res.length() && fetched.size() < 12; i++) {
                                JSONObject item = res.optJSONObject(i);
                                if (item == null) continue;
                                String bp = item.optString("backdrop_path", "");
                                if (bp != null && bp.startsWith("/") && !bp.equals("null")) {
                                    fetched.add("https://image.tmdb.org/t/p/w780" + bp);
                                }
                            }
                        }
                        if (!fetched.isEmpty()) break;
                    }
                } catch (Exception ignored) {
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
            if (!fetched.isEmpty()) {
                try {
                    JSONArray arr = new JSONArray();
                    for (String u : fetched) arr.put(u);
                    ctx.getSharedPreferences(PREF_BANNERS, Context.MODE_PRIVATE).edit()
                            .putString(KEY_URLS, arr.toString())
                            .putLong(KEY_TS, System.currentTimeMillis())
                            .apply();
                } catch (Exception ignored) {}
                new Handler(Looper.getMainLooper()).post(() -> cb.onResult(fetched));
            }
        });
    }

    private static void showEditProfileDialog(final Activity act, final ProfileManager.Profile pr, final Runnable onSaved) {
        final Dialog ed = new Dialog(act);
        ed.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(act, 26), dp(act, 24), dp(act, 26), dp(act, 22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#0D1320"));
        bg.setCornerRadius(dp(act, 18));
        bg.setStroke(dp(act, 2), Color.parseColor("#2A354D"));
        box.setBackground(bg);

        TextView title = new TextView(act);
        title.setText("Editar " + pr.name);
        title.setTextColor(Color.parseColor("#F4F6FA"));
        title.setTextSize(18f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        box.addView(title);

        final EditText etName = new EditText(act);
        etName.setText(pr.name);
        etName.setHint("Nome do perfil");
        etName.setHintTextColor(Color.parseColor("#6B778D"));
        etName.setTextColor(Color.WHITE);
        etName.setSingleLine(true);
        etName.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(24) });
        etName.setPadding(dp(act, 14), dp(act, 10), dp(act, 14), dp(act, 10));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(Color.parseColor("#131B2C"));
        inBg.setCornerRadius(dp(act, 12));
        inBg.setStroke(dp(act, 1), Color.parseColor("#2E3B56"));
        etName.setBackground(inBg);
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(dp(act, 268), dp(act, 46));
        inLp.topMargin = dp(act, 14);
        box.addView(etName, inLp);

        TextView lblColor = new TextView(act);
        lblColor.setText("Cor do avatar");
        lblColor.setTextColor(Color.parseColor("#8A94A6"));
        lblColor.setTextSize(12.5f);
        lblColor.setPadding(0, dp(act, 16), 0, dp(act, 10));
        box.addView(lblColor);

        final String[] pickedColor = { pr.color };
        final LinearLayout colorRow = new LinearLayout(act);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        final View[] swatches = new View[ProfileManager.COLORS.length];

        for (int i = 0; i < ProfileManager.COLORS.length; i++) {
            final String ck = ProfileManager.COLORS[i];
            View sw = new View(act);
            sw.setFocusable(true);
            sw.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) sw.setDefaultFocusHighlightEnabled(false);
            swatches[i] = sw;
            sw.setOnClickListener(v -> {
                pickedColor[0] = ck;
                for (int k = 0; k < swatches.length; k++) {
                    updateSwatchBg(act, swatches[k], ProfileManager.COLORS[k], ProfileManager.COLORS[k].equals(pickedColor[0]));
                }
            });
            updateSwatchBg(act, sw, ck, ck.equals(pickedColor[0]));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(act, 38), dp(act, 38));
            if (i > 0) slp.leftMargin = dp(act, 12);
            colorRow.addView(sw, slp);
        }
        box.addView(colorRow);

        TextView lblAvatar = new TextView(act);
        lblAvatar.setText("Foto do perfil");
        lblAvatar.setTextColor(Color.parseColor("#8A94A6"));
        lblAvatar.setTextSize(12.5f);
        lblAvatar.setPadding(0, dp(act, 16), 0, dp(act, 10));
        box.addView(lblAvatar);

        final String[] pickedAvatar = { pr.avatar != null ? pr.avatar : "" };
        HorizontalScrollView avScroll = new HorizontalScrollView(act);
        avScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout avRow = new LinearLayout(act);
        avRow.setOrientation(LinearLayout.HORIZONTAL);
        avRow.setPadding(dp(act, 2), dp(act, 4), dp(act, 2), dp(act, 4));
        final FrameLayout[] avWraps = new FrameLayout[ProfileManager.AVATARS.length];
        final AvatarCrestView[] avViews = new AvatarCrestView[ProfileManager.AVATARS.length];

        for (int i = 0; i < ProfileManager.AVATARS.length; i++) {
            final String ak = ProfileManager.AVATARS[i];
            final FrameLayout wrap = new FrameLayout(act);
            wrap.setPadding(dp(act, 3), dp(act, 3), dp(act, 3), dp(act, 3));
            wrap.setFocusable(true);
            wrap.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) wrap.setDefaultFocusHighlightEnabled(false);

            final AvatarCrestView avv = new AvatarCrestView(act, pickedColor[0], pr.name, ak);
            wrap.addView(avv, new FrameLayout.LayoutParams(dp(act, 48), dp(act, 48), Gravity.CENTER));
            avWraps[i] = wrap;
            avViews[i] = avv;

            final Runnable refreshAvBorders = () -> {
                for (int k = 0; k < avWraps.length; k++) {
                    boolean sel = ProfileManager.AVATARS[k].equals(pickedAvatar[0]);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setShape(GradientDrawable.OVAL);
                    gd.setColor(Color.TRANSPARENT);
                    if (sel) gd.setStroke(dp(act, 2), Color.parseColor("#E8BC66"));
                    else if (avWraps[k].hasFocus()) gd.setStroke(dp(act, 2), Color.parseColor("#94A3B8"));
                    avWraps[k].setBackground(gd);
                }
            };

            wrap.setOnFocusChangeListener((v, has) -> refreshAvBorders.run());
            wrap.setOnClickListener(v -> {
                pickedAvatar[0] = ak;
                refreshAvBorders.run();
            });

            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(act, 54), dp(act, 54));
            if (i > 0) alp.leftMargin = dp(act, 10);
            avRow.addView(wrap, alp);
            if (i == ProfileManager.AVATARS.length - 1) refreshAvBorders.run();
        }
        avScroll.addView(avRow);
        box.addView(avScroll, new LinearLayout.LayoutParams(dp(act, 280), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btnRow = new LinearLayout(act);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = dp(act, 22);

        Button btnNo = new Button(act);
        btnNo.setText("Cancelar");
        btnNo.setAllCaps(false);
        btnNo.setTextColor(Color.parseColor("#9AA5B8"));
        btnNo.setBackground(makePillBg(act));
        btnNo.setPadding(dp(act, 18), 0, dp(act, 18), 0);
        btnNo.setOnClickListener(v -> ed.dismiss());
        btnRow.addView(btnNo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 40)));

        Button btnOk = new Button(act);
        btnOk.setText("Salvar");
        btnOk.setAllCaps(false);
        btnOk.setTextColor(Color.parseColor("#14110A"));
        btnOk.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable okBg = new GradientDrawable(); okBg.setColor(Color.parseColor("#D9A441")); okBg.setCornerRadius(dp(act, 20)); btnOk.setBackground(okBg);
        btnOk.setPadding(dp(act, 22), 0, dp(act, 22), 0);
        btnOk.setOnClickListener(v -> {
            String nm = etName.getText().toString().trim();
            if (nm.isEmpty()) nm = pr.name;
            ProfileManager.setAvatarId(act, pr.id, pickedAvatar[0]);
            ProfileManager.updateProfileLocal(act, pr.id, nm, pickedColor[0]);
            CloudSyncHelper.updateProfileRemoteAsync(act, pr.id, nm, pickedColor[0]);
            ed.dismiss();
            Toast.makeText(act, "Perfil atualizado", Toast.LENGTH_SHORT).show();
            if (onSaved != null) onSaved.run();
        });
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 40));
        okLp.leftMargin = dp(act, 10);
        btnRow.addView(btnOk, okLp);
        box.addView(btnRow, brlp);

        ed.setContentView(box);
        if (ed.getWindow() != null) ed.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        ed.show();
    }

    private static void updateSwatchBg(Context ctx, View v, String colorKey, boolean selected) {
        GradientDrawable foc = new GradientDrawable();
        foc.setShape(GradientDrawable.OVAL);
        foc.setColor(ProfileManager.primaryColor(colorKey));
        foc.setStroke(dp(ctx, 3), Color.WHITE);

        GradientDrawable norm = new GradientDrawable();
        norm.setShape(GradientDrawable.OVAL);
        norm.setColor(ProfileManager.primaryColor(colorKey));
        norm.setStroke(dp(ctx, selected ? 2 : 1), selected ? Color.parseColor("#F4F6FA") : Color.parseColor("#2A354D"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        v.setBackground(sld);
    }

    private static StateListDrawable makeProfileCardBg(Context ctx, String colorKey) {
        int accent = ProfileManager.primaryColor(colorKey);
        GradientDrawable foc = new GradientDrawable();
        foc.setColor(ProfileManager.darkSurfaceColor(colorKey));
        foc.setCornerRadius(dp(ctx, 22));
        foc.setStroke(dp(ctx, 2), accent);

        GradientDrawable norm = new GradientDrawable();
        norm.setColor(Color.parseColor("#E60E131D"));
        norm.setCornerRadius(dp(ctx, 22));
        norm.setStroke(dp(ctx, 2), Color.parseColor("#1D2638"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        return sld;
    }

    private static StateListDrawable makePillBg(Context ctx) {
        GradientDrawable foc = new GradientDrawable();
        foc.setColor(Color.parseColor("#221D15"));
        foc.setCornerRadius(dp(ctx, 22));
        foc.setStroke(dp(ctx, 2), Color.parseColor("#D9A441"));

        GradientDrawable norm = new GradientDrawable();
        norm.setColor(Color.parseColor("#E6121722"));
        norm.setCornerRadius(dp(ctx, 22));
        norm.setStroke(dp(ctx, 2), Color.parseColor("#222C40"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        return sld;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    private static class MiniGoldSView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final int accentColor;
        private final int lightColor;

        MiniGoldSView(Context ctx, String colorKey) {
            super(ctx);
            this.accentColor = ProfileManager.primaryColor(colorKey);
            this.lightColor = ProfileManager.accentLightColor(colorKey);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float s = Math.min(w, h) / 100f;
            float ox = (w - 100f * s) / 2f;
            float oy = (h - 100f * s) / 2f;
            c.save();
            c.translate(ox, oy);
            c.scale(s, s);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(
                    15f, 8f, 85f, 92f, lightColor, accentColor, Shader.TileMode.CLAMP));
            path.reset();
            path.moveTo(22f, 20f); path.lineTo(78f, 20f); path.lineTo(68f, 34f); path.lineTo(12f, 34f); path.close();
            path.moveTo(20f, 43f); path.lineTo(80f, 43f); path.lineTo(70f, 57f); path.lineTo(10f, 57f); path.close();
            path.moveTo(22f, 66f); path.lineTo(78f, 66f); path.lineTo(68f, 80f); path.lineTo(12f, 80f); path.close();
            c.drawPath(path, paint);
            paint.setShader(null);
            c.restore();
        }
    }

    private static void showSwitchOverlayAndRun(final Activity act, final ProfileManager.Profile target, final Runnable onSelected) {
        if (act == null || act.isFinishing() || act.isDestroyed()) {
            ProfileManager.switchToProfile(act, target.id, onSelected);
            return;
        }
        String curPid = ProfileManager.getActiveProfileId(act);
        if (curPid != null && curPid.equals(target.id)) {
            ProfileManager.switchToProfile(act, target.id, onSelected);
            return;
        }
        final Dialog overlay = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        overlay.requestWindowFeature(Window.FEATURE_NO_TITLE);
        overlay.setCancelable(false);

        FrameLayout bg = new FrameLayout(act);
        bg.setBackgroundColor(Color.parseColor("#FF06080D"));

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);

        MiniGoldSView sView = new MiniGoldSView(act, target.color);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(act, 68), dp(act, 68));
        slp.bottomMargin = dp(act, 16);
        box.addView(sView, slp);

        TextView tvMsg = new TextView(act);
        tvMsg.setText("Trocando para " + target.name + "...");
        tvMsg.setTextColor(Color.parseColor("#E6EAF2"));
        tvMsg.setTextSize(16);
        tvMsg.setTypeface(Typeface.DEFAULT_BOLD);
        tvMsg.setGravity(Gravity.CENTER);
        box.addView(tvMsg);

        bg.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        overlay.setContentView(bg);
        applyEdgeToEdgeWindow(overlay);
        try { overlay.show(); } catch (Exception ignored) {}

        bg.setAlpha(0f);
        bg.animate().alpha(1f).setDuration(140).start();
        sView.animate().scaleX(1.10f).scaleY(1.10f).setDuration(300)
                .withEndAction(() -> sView.animate().scaleX(1.0f).scaleY(1.0f).setDuration(260).start())
                .start();

        final Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(() -> {
            if (!act.isFinishing() && !act.isDestroyed()) {
                ProfileManager.switchToProfile(act, target.id, onSelected);
            }
        }, 140L);
        h.postDelayed(() -> {
            try {
                if (overlay.isShowing()) {
                    bg.animate().alpha(0f).setDuration(160).withEndAction(() -> {
                        try { if (overlay.isShowing()) overlay.dismiss(); } catch (Exception ignored) {}
                    }).start();
                }
            } catch (Exception ignored) {}
        }, 620L);
    }
}
