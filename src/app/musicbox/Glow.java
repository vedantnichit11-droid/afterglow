package app.musicbox;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.util.DisplayMetrics;

/**
 * One big dim light behind everything, in the cover's average colour. It is round and fades out
 * towards the ends of the screen, so it never traces the cover's outline. Drawn by the graphics
 * chip once per song and then reused.
 */
final class Glow {
    /** At its middle, which the cover hides. */
    private static final float STRENGTH = 0.26f;
    /** Half the light's size, as a share of the screen's. */
    private static final float WIDE = 0.95f, TALL = 0.5f;
    /** Extra on each side, for when the box drifts. */
    private static final int SPARE_DP = 24;

    /**
     * The curve is flat at both ends, so there is no point where the light seems to stop. Dark
     * shades are far apart on a screen: grain finer than one step hides the bands between them.
     */
    private static final String LIGHT = """
            uniform float2 radius;
            uniform float strength;
            layout(color) uniform half4 tint;

            half4 main(float2 p) {
                float x = clamp(length(p / radius), 0.0, 1.0);
                float light = strength * (1.0 - x * x * x * (x * (x * 6.0 - 15.0) + 10.0));
                float grain = fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5;
                float3 color = clamp(float3(tint.rgb) * light + grain / 255.0, 0.0, light);
                return half4(half3(color), half(light));
            }
            """;

    private final int halfWidth, halfHeight;
    private final float wide;
    private Light now, before;
    private float mix = 1;

    Glow(Resources r) {
        DisplayMetrics m = r.getDisplayMetrics();
        halfWidth = m.widthPixels / 2 + Math.round(SPARE_DP * m.density);
        halfHeight = Math.round(m.heightPixels * TALL);
        wide = m.widthPixels * WIDE;
    }

    /** @param spare used when there is no cover */
    void show(Bitmap cover, int spare, boolean smooth) {
        before = smooth ? now : null;
        now = new Light(cover == null ? spare : Ahead.take(() -> average(cover), "glow", cover));
        mix = before == null ? 1 : 0;
    }

    /** From the last song's light, 0, to this one's, 1. */
    void setMix(float f) {
        mix = f;
        if (f == 1) before = null;
    }

    /** @param share how much of it */
    void draw(Canvas canvas, float middleX, float middleY, float share) {
        if (now == null || !canvas.isHardwareAccelerated()) return;
        canvas.save();
        canvas.translate(middleX - halfWidth, middleY - halfHeight);
        if (before != null) before.draw(canvas, (1 - mix) * share);
        now.draw(canvas, mix * share);
        canvas.restore();
    }

    /** How much light a cover gives off, from 0 for black to 1 for white. */
    static float light(Bitmap cover) {
        Bitmap b = cover.getConfig() == Bitmap.Config.HARDWARE ? cover.copy(Bitmap.Config.ARGB_8888, false) : cover;
        int size = 32;
        int[] px = new int[size * size];
        Bitmap.createScaledBitmap(b, size, size, true).getPixels(px, 0, size, 0, 0, size, size);
        float sum = 0;
        for (int c : px) sum += Color.luminance(c);
        return sum / px.length;
    }

    /** The cover's average colour, a bit richer, as averaging greys colours out. */
    static int average(Bitmap cover) {
        Bitmap b = cover.getConfig() == Bitmap.Config.HARDWARE ? cover.copy(Bitmap.Config.ARGB_8888, false) : cover;
        // Halving it each time counts every part of it.
        for (int size = 256; size >= 1; size /= 2) b = Bitmap.createScaledBitmap(b, size, size, true);
        int c = b.getPixel(0, 0);
        float[] rgb = {Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f};
        float grey = 0.3f * rgb[0] + 0.59f * rgb[1] + 0.11f * rgb[2], most = 0;
        for (int i = 0; i < 3; i++) {
            rgb[i] = Math.max(0, Math.min(1, grey + (rgb[i] - grey) * 1.6f));
            most = Math.max(most, rgb[i]);
        }
        // Covers give about the same light, but very dark ones stay a little darker.
        float scale = 0.8f / Math.max(most, 0.35f);
        return Color.rgb(rgb[0] * scale, rgb[1] * scale, rgb[2] * scale);
    }

    private final class Light {
        private final int color;
        private final RenderNode node = new RenderNode("glow");

        Light(int color) { this.color = color; }

        void draw(Canvas canvas, float share) {
            if (!node.hasDisplayList()) record();
            node.setAlpha(share);
            canvas.drawRenderNode(node);
        }

        private void record() {
            RuntimeShader light = new RuntimeShader(LIGHT);
            light.setFloatUniform("radius", wide, halfHeight);
            light.setFloatUniform("strength", STRENGTH);
            light.setColorUniform("tint", color);
            Paint paint = new Paint();
            paint.setShader(light);
            node.setPosition(0, 0, 2 * halfWidth, 2 * halfHeight);
            node.setUseCompositingLayer(true, null);
            RecordingCanvas canvas = node.beginRecording();
            try {
                canvas.translate(halfWidth, halfHeight);
                canvas.drawRect(-halfWidth, -halfHeight, halfWidth, halfHeight, paint);
            } finally {
                node.endRecording();
            }
        }
    }
}
