package app.surubim.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * Fundo cinematográfico com dithering real via Canvas (ARGB_8888):
 * elimina completamente faixas de cor e pixelização de gradientes XML em telas OLED/AMOLED.
 */
public class CinemaBackdropView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private int lastW = 0, lastH = 0;

    public CinemaBackdropView(Context context) {
        super(context);
        setWillNotDraw(false);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (w != lastW || h != lastH) {
            lastW = w;
            lastH = h;
            float cx = w * 0.5f;
            float cy = h * 0.27f;
            float radius = Math.max(w, h) * 0.68f;
            int[] colors = new int[]{
                    Color.parseColor("#24D9A441"),
                    Color.parseColor("#10141E"),
                    Color.parseColor("#0A0D14"),
                    Color.parseColor("#07090E")
            };
            float[] stops = new float[]{0f, 0.34f, 0.68f, 1f};
            paint.setShader(new RadialGradient(cx, cy, radius, colors, stops, Shader.TileMode.CLAMP));
            paint.setDither(true);
        }
        canvas.drawRect(0, 0, w, h, paint);
    }
}
