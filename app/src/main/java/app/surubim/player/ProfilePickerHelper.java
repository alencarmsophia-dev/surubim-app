package app.surubim.player;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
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
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Tela original de seleção e edição de Perfis (Conta Dupla) para Fire TV:
 * - Avatares vetoriais exclusivos SURUBIM (medalhão geométrico com cor própria e inicial)
 * - Edição de nome e cor diretamente pelo controle da TV (sincroniza na nuvem)
 * - Zero tremor no foco DPAD
 */
public class ProfilePickerHelper {

    public static class AvatarCrestView extends View {
        private String colorKey;
        private String initial;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();

        public AvatarCrestView(Context ctx, String colorKey, String name) {
            super(ctx);
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            ringPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        }

        public void update(String colorKey, String name) {
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            invalidate();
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

            // Fundo medalhão profundo com gradiente sutil
            bgPaint.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    blend(darkC, mainC, 0.24f), darkC, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, bgPaint);

            // Anel metálico externo
            ringPaint.setStrokeWidth(Math.max(2f, r * 0.055f));
            ringPaint.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    lightC, mainC, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r - ringPaint.getStrokeWidth(), ringPaint);

            // Arcos geométricos arquiteturais internos (identidade original SURUBIM)
            float innerR = r * 0.74f;
            oval.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR);
            arcPaint.setStrokeWidth(Math.max(1.5f, r * 0.032f));
            arcPaint.setColor(Color.argb(90, Color.red(lightC), Color.green(lightC), Color.blue(lightC)));
            canvas.drawArc(oval, -52f, 104f, false, arcPaint);
            canvas.drawArc(oval, 128f, 104f, false, arcPaint);

            // Monograma central nítido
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
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Color.parseColor("#0D1018"), Color.parseColor("#06080D"), Color.parseColor("#04060A") }
        );
        root.setBackground(bg);

        final LinearLayout content = new LinearLayout(act);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(act, 20), dp(act, 54), dp(act, 20), dp(act, 36));
        root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Topo: S dourado + SURUBIM
        LinearLayout brandRow = new LinearLayout(act);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        // Cabeçalho limpo SURUBIM no celular
        TextView brand = new TextView(act);
        brand.setText("SURUBIM");
        brand.setTextColor(Color.parseColor("#F3F5FA"));
        brand.setTextSize(15.5f);
        brand.setLetterSpacing(0.24f);
        brand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brand.setPadding(dp(act, 10), 0, 0, 0);
        brandRow.addView(brand);
        content.addView(brandRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView heading = new TextView(act);
        heading.setText("Quem está assistindo?");
        heading.setTextColor(Color.parseColor("#F4F6FA"));
        heading.setTextSize(23f);
        heading.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        heading.setPadding(0, dp(act, 32), 0, dp(act, 28));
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
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 42));
        elp.topMargin = dp(act, 30);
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
                card.setPadding(dp(act, 16), dp(act, 20), dp(act, 16), dp(act, 18));
                card.setFocusable(true);
                card.setClickable(true);
                if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
                card.setBackground(makeProfileCardBg(act, pr.color));

                AvatarCrestView avatar = new AvatarCrestView(act, pr.color, pr.name);
                card.addView(avatar, new LinearLayout.LayoutParams(dp(act, 84), dp(act, 84)));

                TextView tvName = new TextView(act);
                tvName.setText(pr.name);
                tvName.setTextColor(Color.parseColor("#F4F6FA"));
                tvName.setTextSize(18f);
                tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                tvName.setPadding(0, dp(act, 16), 0, dp(act, 4));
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

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(act, 148), ViewGroup.LayoutParams.WRAP_CONTENT);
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

        dlg.setContentView(root);
        dlg.show();
        renderRef[0].run();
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
        norm.setColor(Color.parseColor("#0E131D"));
        norm.setCornerRadius(dp(ctx, 22));
        norm.setStroke(dp(ctx, 2), Color.parseColor("#182030"));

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
        norm.setColor(Color.parseColor("#121722"));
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
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final int accentColor;
        private final int lightColor;

        MiniGoldSView(Context ctx, String colorKey) {
            super(ctx);
            this.accentColor = ProfileManager.primaryColor(colorKey);
            this.lightColor = ProfileManager.accentLightColor(colorKey);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float s = Math.min(w, h) / 100f;
            float ox = (w - 100f * s) / 2f;
            float oy = (h - 100f * s) / 2f;
            c.save();
            c.translate(ox, oy);
            c.scale(s, s);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setShader(new android.graphics.LinearGradient(
                    15f, 8f, 85f, 92f, lightColor, accentColor, android.graphics.Shader.TileMode.CLAMP));
            path.reset();
            // Stylized geometric Surubim S mark (3 sleek diagonal ribbons)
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
        bg.setBackgroundColor(Color.parseColor("#F206080D"));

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
        if (overlay.getWindow() != null) {
            overlay.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            overlay.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        try { overlay.show(); } catch (Exception ignored) {}

        bg.setAlpha(0f);
        bg.animate().alpha(1f).setDuration(140).start();
        sView.animate().scaleX(1.10f).scaleY(1.10f).setDuration(300)
                .withEndAction(() -> sView.animate().scaleX(1.0f).scaleY(1.0f).setDuration(260).start())
                .start();

        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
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
