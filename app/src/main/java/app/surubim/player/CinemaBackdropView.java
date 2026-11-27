package app.surubim.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;

/**
 * Fundo sólido obsidiana puro (#05070C): zero brilho radial, zero pixelização e zero vazamento do fundo.
 */
public class CinemaBackdropView extends View {
    public CinemaBackdropView(Context context) {
        super(context);
        setBackgroundColor(Color.parseColor("#05070C"));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(Color.parseColor("#05070C"));
    }
}
