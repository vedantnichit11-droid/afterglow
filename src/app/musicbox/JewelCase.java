package app.musicbox;

import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;

/**
 * A CD case of clear, shiny plastic: the booklet under a lid that mirrors a window, the tabs that hold it, and the
 * ribbed hinge. It has been used for years, see Wear.
 */
final class JewelCase {
    private static final String PLASTIC = """
            uniform shader cover;
            uniform float size, hinge, rim, tilt, seed;
            uniform float2 shift;

            float rough(float2 p) { return fract(sin(dot(floor(p), float2(12.9898, 78.233)) + seed) * 43758.5453); }

            float box(float2 p, float2 low, float2 high, float corner) {
                float2 q = abs(p - (low + high) * 0.5) - (high - low) * 0.5 + corner;
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - corner;
            }

            half4 main(float2 p) {
                float u = size / 236.0;
                float2 low = float2(-hinge - rim, -rim), high = float2(size + rim);
                float d = box(p, low, high, 4.5 * u);
                float inside = clamp(0.5 - d, 0.0, 1.0);
                if (inside <= 0.0) return half4(0.0);
                float2 q = p / size;
                // Up on the left it is lit, down on the right a little less.
                float2 c = (p - (low + high) * 0.5) / (high - low);
                float lit = clamp(0.5 - (c.x + c.y) * 0.75, 0.0, 1.0);
                float3 color;
                float light = 0.0;

                float seam = -0.8 * u;
                if (p.x < seam) {
                    // The hinge: black ribs under clear plastic, each with its own line of light.
                    float x = (p.x - low.x) / (seam - low.x);
                    float ends = min(p.y - low.y, high.y - p.y);
                    float rib = fract(p.y / (5.0 * u)), round = sin(3.14159 * rib);
                    float ribs = smoothstep(14.0 * u, 14.6 * u, ends) * smoothstep(0.1, 0.16, x) * smoothstep(0.92, 0.86, x);
                    color = float3(0.05, 0.05, 0.057) + ribs * float3(0.1, 0.1, 0.112) * (round - 0.25);
                    light += ribs * pow(max(sin(3.14159 * clamp(rib * 1.25, 0.0, 1.0)), 0.0), 14.0) * (0.1 + 0.3 * lit);
                    // The pins it turns on.
                    float pin = length(float2(p.x - mix(low.x, seam, 0.5), ends - 7.5 * u)) - 3.4 * u;
                    light += smoothstep(0.9 * u, 0.0, abs(pin)) * 0.3 + smoothstep(0.5, -0.5, pin) * 0.05;
                    light += 0.2 * exp(-pow((x - 0.24) / 0.09, 2.0)) * (0.35 + 0.65 * lit);
                } else {
                    // The booklet isn't quite straight.
                    float2 m = p - size * 0.5 - shift;
                    float2 b = float2(m.x * cos(tilt) + m.y * sin(tilt), m.y * cos(tilt) - m.x * sin(tilt)) + size * 0.5;
                    float paper = -box(b, float2(0.0), float2(size), 1.0 * u);
                    float2 at = clamp(b, float2(0.5), float2(size - 0.5));
                    if (paper > 0.0) {
                        color = cover.eval(at).rgb;
                        color *= 1.0 - 0.38 * exp(-paper / (1.8 * u)); // the rim keeps some light away
                    } else {
                        // Clear plastic beside the booklet carries a bit of its colours.
                        float2 near = clamp(b + (at - b) * 5.0, float2(0.5), float2(size - 0.5));
                        color = 0.045 + 0.34 * cover.eval(near).rgb;
                        light += 0.1 * smoothstep(-0.9 * u, 0.0, paper);
                    }
                    // Half-moon tabs hold the booklet, at the top and at the bottom.
                    float2 tab = float2(abs(q.x - 0.5) - 0.24, min(p.y, size - p.y) / size) * size;
                    float moon = length(tab - float2(0.0, -4.0 * u)) - 11.0 * u;
                    if (paper > 0.0) {
                        color *= 1.0 - 0.3 * smoothstep(2.6 * u, 0.0, moon) * step(0.0, moon);
                        light += smoothstep(0.5, -0.5, moon) * 0.1 + smoothstep(1.0 * u, 0.0, abs(moon + 0.5 * u)) * (p.y < size * 0.5 ? 0.2 : 0.36);
                    }
                    // Where the lid begins.
                    light += smoothstep(1.1 * u, 0.0, p.x - seam) * (0.18 + 0.3 * lit);
                    color *= 0.95;
                }

                // The outer edge is round, and catches light from the window and from behind.
                float edge = smoothstep(1.5 * u, 0.0, -d);
                float2 corner = min(p - low, high - p);
                float worn = smoothstep(15.0 * u, 2.0 * u, corner.x + corner.y);
                light += edge * (0.14 + 0.62 * lit * lit) * (0.8 + 0.4 * rough(p / (3.0 * u)));
                // Corners get the knocks: scuffed white, in crumbs.
                light += worn * smoothstep(0.55, 1.0, rough(p / (0.8 * u))) * 0.34 * smoothstep(5.0 * u, 0.0, -d);
                float back = clamp((c.x + c.y) * 1.3 - 0.45, 0.0, 1.0);
                light += edge * 0.42 * back;
                light += 0.05 * smoothstep(0.6, -0.5, c.x + c.y);

                float3 seen = 1.0 - (1.0 - color) * (1.0 - clamp(light, 0.0, 1.0));
                return half4(half3(seen) * half(inside), half(inside));
            }
            """;
    /** From behind: a card with its two sides folded up, in any colour, so this is only light and shadow for on top. */
    private static final String BEHIND = """
            uniform float size, hinge, rim, seed;

            float rough(float2 p) { return fract(sin(dot(floor(p), float2(12.9898, 78.233)) + seed) * 43758.5453); }

            float box(float2 p, float2 low, float2 high, float corner) {
                float2 q = abs(p - (low + high) * 0.5) - (high - low) * 0.5 + corner;
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - corner;
            }

            half4 main(float2 at) {
                float u = size / 236.0;
                float2 p = float2(size - at.x, at.y); // the hinge is on the right now
                float2 low = float2(-hinge - rim, -rim), high = float2(size + rim);
                float d = box(p, low, high, 4.5 * u);
                float inside = clamp(0.5 - d, 0.0, 1.0);
                if (inside <= 0.0) return half4(0.0);
                float2 c = (p - (low + high) * 0.5) / (high - low);
                float lit = clamp(0.5 - (c.y - c.x) * 0.75, 0.0, 1.0);
                float3 color = float3(0.0);
                float dark = 0.0, light = 0.0, seam = -0.8 * u;
                if (p.x < seam) {
                    float x = (p.x - low.x) / (seam - low.x);
                    float ends = min(p.y - low.y, high.y - p.y);
                    float rib = fract(p.y / (5.0 * u));
                    float ribs = smoothstep(14.0 * u, 14.6 * u, ends) * smoothstep(0.1, 0.16, x) * smoothstep(0.92, 0.86, x);
                    dark = 1.0;
                    color = float3(0.05, 0.05, 0.057) + ribs * float3(0.1, 0.1, 0.112) * (sin(3.14159 * rib) - 0.25);
                    light += ribs * pow(max(sin(3.14159 * clamp(rib * 1.25, 0.0, 1.0)), 0.0), 14.0) * (0.1 + 0.3 * lit);
                    light += 0.2 * exp(-pow((x - 0.24) / 0.09, 2.0)) * (0.35 + 0.65 * lit);
                } else {
                    float paper = -box(p, float2(0.0), float2(size), 1.0 * u);
                    dark = paper > 0.0 ? 0.4 * exp(-paper / (1.8 * u)) : 0.5;
                    // The folds: each side leans away behind its line, and the paper is a little worn there.
                    float fold = min(p.x, size - p.x) - 8.5 * u;
                    dark = max(dark, 0.26 * smoothstep(0.4 * u, -0.4 * u, fold));
                    light += smoothstep(0.8 * u, 0.0, abs(fold - 0.5 * u)) * (0.1 + 0.12 * rough(p / (2.2 * u)));
                    light += smoothstep(1.1 * u, 0.0, p.x - seam) * (0.18 + 0.3 * lit);
                }
                float edge = smoothstep(1.5 * u, 0.0, -d);
                float2 corner = min(p - low, high - p);
                float worn = smoothstep(15.0 * u, 2.0 * u, corner.x + corner.y);
                light += edge * (0.14 + 0.62 * lit * lit) * (0.8 + 0.4 * rough(p / (3.0 * u)));
                light += worn * smoothstep(0.55, 1.0, rough(p / (0.8 * u))) * 0.34 * smoothstep(5.0 * u, 0.0, -d);
                light += edge * 0.42 * clamp((c.y - c.x) * 1.3 - 0.45, 0.0, 1.0);
                light = clamp(light, 0.0, 1.0);
                float3 seen = color * dark * (1.0 - light) + light;
                return half4(half3(seen), half(1.0 - (1.0 - dark) * (1.0 - light))) * half(inside);
            }
            """;
    /** What the lid mirrors. Apart from the rest, as it is all that moves with a disc. */
    private static final String MIRRORED = """
            uniform shader marks;
            uniform shader marksBefore;
            uniform float size, slide, share, side, gain;

            // A window behind the viewer, with a bar across it. The plastic isn't quite flat, so its lines bend a little.
            float window(float2 q) {
                float across = q.x * 0.87 + q.y * 0.5 + 0.012 * sin(q.y * 5.0 + 0.6) - slide * 0.55;
                float up = q.y * 0.87 - q.x * 0.5;
                float wide = smoothstep(0.06, 0.07, across) * smoothstep(0.47, 0.462, across) * mix(0.55, 1.0, smoothstep(0.06, 0.47, across));
                float slim = smoothstep(0.495, 0.503, across) * smoothstep(0.605, 0.597, across) * 0.62;
                float far = smoothstep(1.27, 1.28, across) * smoothstep(1.335, 1.325, across) * 0.5;
                float bar = 1.0 - 0.75 * smoothstep(0.013, 0.007, abs(up - 0.13));
                return (wide + slim) * bar * smoothstep(0.92, -0.25, up) + far * smoothstep(-0.5, 0.5, up);
            }

            half4 main(float2 p) {
                float2 q = p / size;
                float w = window(q);
                if (w <= 0.0) return half4(0.0);
                // Scratches throw the light at the viewer, and a fingerprint takes some of it away.
                float x = side > 0.0 ? p.x : size - p.x; // from the hinge
                half4 worn = mix(marksBefore.eval(p), marks.eval(p), half(share)) * half(step(0.0, x) * step(x, size));
                float a = gain * clamp(w * ((x < 0.0 ? 0.28 : 0.37) * (1.0 - 0.42 * worn.g) + 0.42 * worn.r), 0.0, 1.0);
                return half4(0.93, 0.97, 1.0, 1.0) * half(a);
            }
            """;
    /** As shares of the cover's width: left of the cover, and the clear plastic all around. */
    static final float HINGE = 0.08f, RIM = 0.013f;
    private static final float CORNER = 4.5f / 236;

    private final RuntimeShader plastic = new RuntimeShader(PLASTIC), mirrored = new RuntimeShader(MIRRORED);
    private final Paint paint = new Paint(), light = new Paint();
    /** The case with a booklet in it. Drawing that takes a while, so the phone keeps the picture of it. */
    private RenderNode now = node(), before = node();
    private Bitmap inNow, inBefore, marks, marksBefore;
    private int wearNow, wearBefore;
    private float size;

    private final RuntimeShader behind = new RuntimeShader(BEHIND), mirroredBehind = new RuntimeShader(MIRRORED);
    private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RenderNode back;
    private float backSize;
    private int wearBack;

    private static RenderNode node() {
        RenderNode n = new RenderNode("case");
        n.setUseCompositingLayer(true, null);
        return n;
    }

    /**
     * @param last the booklet before this one, or null
     * @param wear whose marks it has, see Wear
     * @param share how much of the new one there is, 0..1
     * @param out how far the disc is out of the case, 0..1: what the lid mirrors moves along
     */
    void draw(Canvas canvas, float size, Bitmap cover, int wear, Bitmap last, int lastWear, float share, float out) {
        prepare(size, cover, wear, last, lastWear);
        if (!now.hasDisplayList()) fill(now, cover, wear);
        if (last != null && share < 1) {
            if (!before.hasDisplayList()) fill(before, last, lastWear);
            before.setAlpha(1);
            canvas.drawRenderNode(before);
        }
        now.setAlpha(last == null ? 1 : share);
        canvas.drawRenderNode(now);

        mirrored.setFloatUniform("size", size);
        mirrored.setFloatUniform("side", 1);
        mirrored.setFloatUniform("gain", 1);
        mirrored.setFloatUniform("slide", out);
        mirrored.setFloatUniform("share", last == null ? 1 : share);
        light.setShader(mirrored);
        light.setBlendMode(BlendMode.SCREEN);
        light.setAntiAlias(true);
        canvas.drawRoundRect(-(HINGE + RIM) * size, -RIM * size, (1 + RIM) * size, (1 + RIM) * size, CORNER * size, CORNER * size, light);
    }

    /**
     * The other side, with a card in this colour. The light on it is weak, as there are words to read, and
     * stands still, as the words need the time that it would take.
     */
    void drawBehind(Canvas canvas, float size, int color, int wear) {
        prepareBehind(size, wear);
        float left = -RIM * size, end = (1 + HINGE + RIM) * size, low = (1 + RIM) * size, corner = CORNER * size;
        card.setColor(color);
        canvas.drawRoundRect(left, left, end, low, corner, corner, card);
        if (!canvas.isHardwareAccelerated()) return;
        if (!back.hasDisplayList()) fillBehind();
        canvas.drawRenderNode(back);
    }

    void prepareBehind(float size, int wear) {
        if (back != null && backSize == size && wearBack == wear) return;
        if (back == null) back = node();
        backSize = size;
        wearBack = wear;
        Bitmap worn = lid(wear ^ 0x5A5A, size); // its own scratches
        mirroredBehind.setInputShader("marks", Glass.shader(worn));
        mirroredBehind.setInputShader("marksBefore", Glass.shader(worn));
        mirroredBehind.setFloatUniform("size", size);
        mirroredBehind.setFloatUniform("share", 1);
        mirroredBehind.setFloatUniform("side", -1);
        mirroredBehind.setFloatUniform("gain", 0.42f);
        fillBehind();
    }

    private static Bitmap lid(int wear, float size) {
        int w = Math.round(size);
        return Ahead.take(() -> Wear.lid(wear, w), "lid", wear, w);
    }

    private void fillBehind() {
        int top = (int) Math.floor(-RIM * backSize) - 1;
        int right = (int) Math.ceil((1 + HINGE + RIM) * backSize) + 1, bottom = (int) Math.ceil((1 + RIM) * backSize) + 1;
        behind.setFloatUniform("size", backSize);
        behind.setFloatUniform("seed", (wearBack & 1023) / 211f);
        behind.setFloatUniform("hinge", HINGE * backSize);
        behind.setFloatUniform("rim", RIM * backSize);
        mirroredBehind.setFloatUniform("slide", 0);
        back.setPosition(top, top, right, bottom);
        Canvas c = back.beginRecording();
        c.translate(-top, -top);
        paint.setShader(mirroredBehind);
        float left = -RIM * backSize, corner = CORNER * backSize;
        c.drawRoundRect(left, left, (1 + HINGE + RIM) * backSize, (1 + RIM) * backSize, corner, corner, paint);
        paint.setShader(behind);
        c.drawRect(top, top, right, bottom, paint);
        back.endRecording();
    }

    /** Everything that takes a while, to be done before something moves. */
    void prepare(float size, Bitmap cover, int wear, Bitmap last, int lastWear) {
        if (this.size != size) {
            inNow = inBefore = marks = marksBefore = null;
            this.size = size;
        }
        if (last != null && inNow == last && wearNow == lastWear && (cover != last || wear != lastWear)) { // the one that was just on
            RenderNode n = before;
            before = now;
            now = n;
            inNow = null;
            inBefore = last;
            wearBefore = wearNow;
            marksBefore = marks;
        }
        if (last != null && (inBefore != last || wearBefore != lastWear)) {
            if (marksBefore == null || wearBefore != lastWear) marksBefore = lastWear == wearNow && marks != null ? marks : lid(lastWear, size);
            fill(before, inBefore = last, wearBefore = lastWear);
            mirrored.setInputShader("marksBefore", Glass.shader(marksBefore));
        }
        if (inNow != cover || wearNow != wear) {
            if (marks == null || wearNow != wear) marks = lid(wear, size);
            fill(now, inNow = cover, wearNow = wear);
            mirrored.setInputShader("marks", Glass.shader(marks));
            mirrored.setInputShader("marksBefore", Glass.shader(marksBefore == null ? marks : marksBefore));
        }
    }

    private void fill(RenderNode n, Bitmap cover, int wear) {
        int left = (int) Math.floor(-(HINGE + RIM) * size) - 1, top = (int) Math.floor(-RIM * size) - 1;
        int end = (int) Math.ceil((1 + RIM) * size) + 1;
        n.setPosition(left, top, end, end);
        plastic.setInputShader("cover", Glass.shader(cover));
        plastic.setFloatUniform("size", size);
        plastic.setFloatUniform("tilt", Wear.tilt(wear));
        plastic.setFloatUniform("shift", Wear.shift(wear, true, size), Wear.shift(wear, false, size));
        plastic.setFloatUniform("seed", (wear & 1023) / 163f);
        plastic.setFloatUniform("hinge", HINGE * size);
        plastic.setFloatUniform("rim", RIM * size);
        paint.setShader(plastic);
        Canvas c = n.beginRecording();
        c.translate(-left, -top);
        c.drawRect(left, top, end, end, paint);
        n.endRecording();
    }
}
