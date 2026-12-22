package app.surubim.player;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.util.DisplayMetrics;
import android.view.ViewGroup;

/**
 * Helper leve de responsividade para tablets (sw600dp+).
 * Em celulares (< 600dp), retorna exatamente os mesmos valores originais (escala 1.0f).
 */
public final class UiScale {
    private UiScale() {}

    public static boolean isTablet(Context ctx) {
        if (ctx == null) return false;
        return ctx.getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    public static boolean isLargeTablet(Context ctx) {
        if (ctx == null) return false;
        return ctx.getResources().getConfiguration().smallestScreenWidthDp >= 720;
    }

    public static boolean isLandscape(Context ctx) {
        if (ctx == null) return false;
        return ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    public static float factor(Context ctx) {
        if (!isTablet(ctx)) return 1.0f;
        return isLargeTablet(ctx) ? 1.38f : 1.28f;
    }

    public static int dp(Context ctx, int baseDp) {
        float d = ctx.getResources().getDisplayMetrics().density;
        return Math.round(baseDp * d);
    }

    public static int sdp(Context ctx, int baseDp) {
        return Math.round(dp(ctx, baseDp) * factor(ctx));
    }

    public static float ssp(Context ctx, float baseSp) {
        if (!isTablet(ctx)) return baseSp;
        return baseSp * (isLargeTablet(ctx) ? 1.20f : 1.14f);
    }

    public static int liveGridSpan(Context ctx) {
        if (!isTablet(ctx)) return 2;
        return isLandscape(ctx) ? 4 : 3;
    }

    public static int maxDockWidthPx(Context ctx) {
        if (!isTablet(ctx)) return ViewGroup.LayoutParams.MATCH_PARENT;
        return dp(ctx, isLargeTablet(ctx) ? 480 : 440);
    }

    public static int heroHeightPx(Context ctx, int phoneDp) {
        if (!isTablet(ctx)) return dp(ctx, phoneDp);
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int screenH = dm.heightPixels;
        if (isLandscape(ctx)) {
            return Math.min(dp(ctx, 500), Math.max(dp(ctx, 400), Math.round(screenH * 0.62f)));
        }
        return Math.min(dp(ctx, 640), Math.max(dp(ctx, 540), Math.round(screenH * 0.56f)));
    }

    public static int top10CardWidthPx(Context ctx, int screenW) {
        if (!isTablet(ctx)) {
            return Math.min(dp(ctx, 304), Math.max(dp(ctx, 248), (int) (screenW * 0.76f)));
        }
        int minW = dp(ctx, 340);
        int maxW = dp(ctx, isLargeTablet(ctx) ? 440 : 400);
        float pct = isLandscape(ctx) ? 0.36f : 0.46f;
        return Math.min(maxW, Math.max(minW, Math.round(screenW * pct)));
    }

    public static void applyTabletOrientation(Activity act) {
        if (act == null) return;
        if (isTablet(act)) {
            act.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
        }
    }
}
