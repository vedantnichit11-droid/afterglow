package app.musicbox;

import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.Random;

/**
 * What years of use leave on a CD and its case. Every album has marks of its own, which stay the same: they follow
 * from its name.
 */
final class Wear {
    /** The settings' small pictures. */
    static final int SAMPLE = 7;
    private static final float DESIGN = 236;

    private Wear() {}

    static int of(Song s) {
        String name = s.album != null ? s.album : s.title + "\n" + s.artist;
        return name.trim().toLowerCase(java.util.Locale.ROOT).hashCode();
    }

    /** Neighbouring seeds begin alike, so they are mixed up first. */
    private static Random random(int seed, int what) { return new Random((seed * 31L + what) * 0x9E3779B97F4A7C15L); }

    private static float between(Random r, float from, float to) { return from + (to - from) * r.nextFloat(); }

    /** The booklet was put back by hand. In radians, and never quite straight. */
    static float tilt(int seed) {
        Random r = random(seed, 1);
        return (float) Math.toRadians((r.nextBoolean() ? 1 : -1) * between(r, 0.3f, 0.75f));
    }

    /** How far it is from the middle, sideways or up and down, for a cover this wide. */
    static float shift(int seed, boolean sideways, float size) {
        return between(random(seed, sideways ? 2 : 3), -0.8f, 0.8f) * size / DESIGN;
    }

    /** The print on a disc isn't quite in the middle. That is what sways when it turns. */
    static float[] offCentre(int seed, float size) {
        Random r = random(seed, 4);
        double way = r.nextFloat() * 2 * Math.PI;
        float far = between(r, 0.8f, 1.3f) * size / DESIGN;
        return new float[]{(float) Math.cos(way) * far, (float) Math.sin(way) * far};
    }

    /** The lid, seen only where it mirrors something. Red: scratches. Green: a fingerprint. */
    static Bitmap lid(int seed, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(0xFF000000);
        float u = size / DESIGN;
        canvas.scale(u, u);
        Random r = random(seed, 5);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setBlendMode(BlendMode.PLUS);
        Path path = new Path();

        // Going in and out of a shelf leaves most of them in about the same direction.
        float usual = between(r, -0.5f, 0.5f);
        int lines = 11 + r.nextInt(6);
        for (int i = 0; i < lines; i++) {
            float way = r.nextInt(4) == 0 ? between(r, -1.5f, 1.5f) : usual + between(r, -0.22f, 0.22f);
            float longer = i == 0 ? between(r, 110, 160) : between(r, 14, 75);
            scratch(path, r, between(r, 5, 231), between(r, 5, 231), way, longer);
            paint.setStrokeWidth(i == 0 ? 0.5f : between(r, 0.22f, 0.42f));
            paint.setColor(level(i == 0 ? 0.9f : between(r, 0.25f, 0.8f), 16));
            canvas.drawPath(path, paint);
        }
        // Where something rubbed.
        float x = between(r, 40, 196), y = between(r, 40, 196);
        for (int i = 0; i < 26; i++) {
            scratch(path, r, x + (float) r.nextGaussian() * 13, y + (float) r.nextGaussian() * 9, usual + between(r, -0.7f, 0.7f), between(r, 2, 7));
            paint.setStrokeWidth(0.35f);
            paint.setColor(level(between(r, 0.15f, 0.5f), 16));
            canvas.drawPath(path, paint);
        }

        // A finger, close to where one would open the lid, or hold it.
        canvas.save();
        canvas.translate(between(r, 60, 150), between(r, 35, 130));
        canvas.rotate(between(r, -40, 40));
        // Its lines run around a middle that sits low, and none of them is round or whole. Towards the sides they fade.
        float phase = between(r, 0, 6), second = between(r, 0, 6);
        paint.setStrokeCap(Paint.Cap.BUTT);
        for (int i = 0; i < 17; i++) {
            float wide = 0.7f + i * 1.05f;
            float x0 = 0, y0 = 0, thick = 1, gap = 0;
            for (int k = 0; k <= 36; k++) {
                double at = k * Math.PI / 18;
                float wave = 1 + 0.07f * (float) Math.sin(2 * at + phase) + 0.05f * (float) Math.sin(3 * at + second + i * 0.12f);
                float px = wide * wave * (float) Math.cos(at), py = wide * wave * 1.35f * (float) Math.sin(at) + 5 - i * 0.3f;
                float in = 1 - (px * px / 130 + py * py / 250); // the pad of the finger
                if (gap <= 0 && r.nextInt(12) == 0) gap = between(r, 0.5f, 1.6f);
                if (k % 2 == 0) thick = between(r, 0.55f, 1);
                if (k > 0 && in > 0 && gap-- <= 0) {
                    paint.setStrokeWidth(0.52f * thick);
                    paint.setColor(level(Math.min(1, 1.6f * in) * 0.8f * thick, 8));
                    canvas.drawLine(x0, y0, px, py, paint);
                }
                x0 = px;
                y0 = py;
            }
        }
        canvas.restore();
        return out;
    }

    /** Fine lines on a disc, most of them along the grooves. They turn with it, and light up in its shine. */
    static Bitmap disc(int seed, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
        Canvas canvas = new Canvas(out);
        float u = size / DESIGN;
        canvas.scale(u, u);
        Random r = random(seed, 6);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        Path path = new Path();
        path.addCircle(118, 118, 115, Path.Direction.CW);
        path.addCircle(118, 118, 46, Path.Direction.CCW);
        canvas.clipPath(path);
        int lines = 16 + r.nextInt(7);
        for (int i = 0; i < lines; i++) {
            float far = between(r, 50, 112);
            double at = r.nextFloat() * 2 * Math.PI;
            float along = (float) at + 1.57f + (r.nextInt(5) == 0 ? between(r, -1.2f, 1.2f) : between(r, -0.3f, 0.3f));
            scratch(path, r, 118 + far * (float) Math.cos(at), 118 + far * (float) Math.sin(at), along, between(r, 10, 60));
            paint.setStrokeWidth(between(r, 0.22f, 0.48f));
            paint.setAlpha(Math.round(255 * between(r, 0.35f, 1)));
            canvas.drawPath(path, paint);
        }
        paint.setStyle(Paint.Style.FILL); // dust
        for (int i = 0; i < 14; i++) {
            float far = between(r, 48, 113);
            double at = r.nextFloat() * 2 * Math.PI;
            paint.setAlpha(Math.round(255 * between(r, 0.3f, 0.9f)));
            canvas.drawCircle(118 + far * (float) Math.cos(at), 118 + far * (float) Math.sin(at), between(r, 0.3f, 0.7f), paint);
        }
        return out;
    }

    private static int level(float share, int channel) { return 0xFF000000 | Math.round(255 * share) << channel; }

    /** A line that isn't quite straight, through x and y. */
    private static void scratch(Path path, Random r, float x, float y, float way, float length) {
        float dx = (float) Math.cos(way) * length / 2, dy = (float) Math.sin(way) * length / 2, bow = between(r, -1, 1) * Math.min(0.12f, 3 / length); // long ones are straighter
        path.rewind();
        path.moveTo(x - dx, y - dy);
        path.quadTo(x - dy * bow * 2, y + dx * bow * 2, x + dx, y + dy);
    }

    private static final float KNOCKS = 3.2f;

    /** Something that lands goes a bit too far, comes back, and rests. @param t 0..1 @return about -1..1 */
    static float knock(float t) { return (float) (Math.sin(Math.PI * KNOCKS * t) * Math.exp(-4.2f * t) * (1 - t)); }
}
