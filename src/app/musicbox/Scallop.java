package app.musicbox;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Material's soft shape with twelve waves around it. As a background it can calm down to a circle. */
final class Scallop extends Drawable {
    private static final int WAVES = 12, POINTS = 240;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float wave;
    private float waves = 1;

    Scallop() { this(0); }

    /** @param wave how long each wave is on the edge of a wide shape, in pixels, or 0 for the round one */
    Scallop(float wave) { this.wave = wave; }

    /** Waves around a shape with round ends. */
    private static void traceWide(Path path, Rect b, float wave) {
        float high = wave * 0.15f, half = b.height() / 2f - high;
        Path edge = new Path();
        edge.addRoundRect(b.left + high, b.top + high, b.right - high, b.bottom - high, half, half, Path.Direction.CW);
        PathMeasure along = new PathMeasure(edge, true);
        float length = along.getLength();
        int count = Math.round(length / wave), points = count * 16;
        float[] at = new float[2], way = new float[2];
        path.rewind();
        for (int i = 0; i < points; i++) {
            along.getPosTan(length * i / points, at, way);
            float out = high * (float) Math.cos(2 * Math.PI * i / 16);
            if (i == 0) path.moveTo(at[0] + way[1] * out, at[1] - way[0] * out);
            else path.lineTo(at[0] + way[1] * out, at[1] - way[0] * out);
        }
        path.close();
    }

    /** Middle and height of the waves, both in pixels from the centre. */
    static void trace(Path path, float x, float y, float middle, float high) {
        path.rewind();
        for (int i = 0; i < POINTS; i++) {
            double turn = 2 * Math.PI * i / POINTS, r = middle + high * Math.cos(turn * WAVES);
            float px = (float) (x + r * Math.sin(turn)), py = (float) (y - r * Math.cos(turn));
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        path.close();
    }

    void setColor(int color) {
        paint.setColor(color);
        invalidateSelf();
    }

    /** @param share 1 for all of the waves, 0 for a circle */
    void setWaves(float share) {
        waves = share;
        trace();
        invalidateSelf();
    }

    private void trace() {
        Rect b = getBounds();
        if (wave > 0) {
            if (!b.isEmpty()) traceWide(path, b, wave);
            return;
        }
        float size = Math.min(b.width(), b.height()), high = 0.03f * waves;
        // The circle is as wide as the tops of the waves, so nothing seems to shrink.
        trace(path, b.exactCenterX(), b.exactCenterY(), size * (0.5f - high), size * high);
    }

    @Override protected void onBoundsChange(Rect bounds) { trace(); }

    @Override public void draw(Canvas canvas) { canvas.drawPath(path, paint); }

    @Override public void getOutline(Outline outline) { outline.setOval(getBounds()); }

    @Override public void setAlpha(int alpha) {}

    @Override public void setColorFilter(ColorFilter filter) {}

    @SuppressWarnings("deprecation") // still has to be there
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
