package app.musicbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** One theme of the settings screen as a small round sample of its colours. */
final class Swatch extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d = getResources().getDisplayMetrics().density;
    private final Ui of;

    Swatch(Context c, int theme) {
        super(c);
        of = new Ui(c, theme);
    }

    @Override protected void onDraw(Canvas canvas) {
        float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(Math.min(x, y), 19 * d), in = r - 2.5f * d;
        paint.setColor(of.surface); // keeps it apart from a tile of the same colour
        canvas.drawCircle(x, y, r, paint);
        paint.setColor(of.primary);
        canvas.drawArc(x - in, y - in, x + in, y + in, 180, 180, true, paint);
        paint.setColor(of.primaryContainer);
        canvas.drawArc(x - in, y - in, x + in, y + in, 0, 180, true, paint);
    }
}
