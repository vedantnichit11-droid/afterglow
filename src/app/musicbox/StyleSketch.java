package app.musicbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A tiny drawing of one of the BoxView styles, for picking it. */
final class StyleSketch extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d = getResources().getDisplayMetrics().density;
    private final int style;
    private int color;

    StyleSketch(Context c, int style) {
        super(c);
        this.style = style;
    }

    void setColor(int color) {
        this.color = color;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.translate(getWidth() / 2f, getHeight() / 2f);
        if (style == BoxView.COVER) {
            bar(canvas, 0xFF, -17, -33, 34, 34, 7);
            bar(canvas, 0xFF, -12, 7, 24, 4, 2);
            bar(canvas, 0x66, -28, 17, 56, 3, 1.5f);
            buttons(canvas, 25);
            return;
        }
        if (style == BoxView.OUTLINED) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * d);
        }
        bar(canvas, style == BoxView.OUTLINED ? 0xFF : 0x38, -36, -27, 72, 54, 12);
        paint.setStyle(Paint.Style.FILL);
        bar(canvas, 0xFF, -28, -19, 16, 16, 4);
        bar(canvas, 0xFF, -7, -17, 28, 4, 2);
        bar(canvas, 0x88, -7, -9, 18, 3, 1.5f);
        bar(canvas, 0x66, -28, 3, 56, 3, 1.5f);
        buttons(canvas, 11);
    }

    private void buttons(Canvas canvas, float y) {
        bar(canvas, 0x66, -28, y, 13, 9, 4.5f);
        bar(canvas, 0xFF, -12, y, 24, 9, 4.5f);
        bar(canvas, 0x66, 15, y, 13, 9, 4.5f);
    }

    private void bar(Canvas canvas, int alpha, float x, float y, float w, float h, float round) {
        paint.setColor(Scheme.alpha(color, alpha));
        canvas.drawRoundRect(x * d, y * d, (x + w) * d, (y + h) * d, round * d, round * d, paint);
    }
}
