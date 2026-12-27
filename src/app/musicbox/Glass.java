package app.musicbox;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

/**
 * A thick piece of glass with rounded edges, lying on the cover. Its edge works like a lens: it bends the picture
 * under it, splits the colours a little, and catches the light. Light can also pass over it, and bring a new cover.
 */
final class Glass {
    private static final String SLAB = """
            uniform shader cover;
            uniform shader last;
            uniform float size, corner, bevel, share, wiping, beam, strength, swing;

            // How far a point is from the edge, below 0 inside, and the way out to it.
            float3 edge(float2 c) {
                float2 q = abs(c) - size * 0.5 + corner;
                float2 way = q.x > 0.0 && q.y > 0.0 ? normalize(q) : q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
                return float3(length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - corner, way * float2(c.x < 0.0 ? -1.0 : 1.0, c.y < 0.0 ? -1.0 : 1.0));
            }

            half3 picture(float2 p, float fresh) {
                p = clamp(p, float2(0.5), float2(size - 0.5));
                return mix(last.eval(p).rgb, cover.eval(p).rgb, half(fresh));
            }

            half4 main(float2 p) {
                float2 c = p - size * 0.5;
                float3 e = edge(c);
                float inside = clamp(0.5 - e.x, 0.0, 1.0);
                if (inside <= 0.0) return half4(0.0);
                float2 way = e.yz;

                // The edge is a quarter of a circle: steep at the rim, level where the flat part begins.
                float in01 = clamp(-e.x / bevel, 0.0, 1.0);
                float side = 1.0 - in01, up = sqrt(max(0.0, 1.0 - side * side));
                float bend = bevel * 0.45 * (1.0 - up);

                // A slanted beam of light, which bends at the edge as well.
                float2 along = float2(0.94, 0.342);
                float at = dot(c - way * bend * 1.6, along) - beam;
                float fresh = wiping > 0.5 ? smoothstep(0.05 * size, -0.05 * size, at) : share;

                half3 color;
                color.r = picture(p - way * bend * 0.92, fresh).r;
                color.g = picture(p - way * bend, fresh).g;
                color.b = picture(p - way * bend * 1.09, fresh).b;

                // A lamp up on the left, and the dim light of a room from the other side.
                float2 lamp2 = float2(-0.64 * cos(swing) + 0.77 * sin(swing), -0.77 * cos(swing) - 0.64 * sin(swing));
                float3 normal = float3(way * side, up);
                float3 lamp = normalize(float3(lamp2, 0.62)), room = normalize(float3(-lamp2, 0.5));
                float3 eye = float3(0.0, 0.0, 1.0);
                float shine = pow(max(dot(normal, normalize(lamp + eye)), 0.0), 26.0) * side;
                float back = pow(max(dot(normal, normalize(room + eye)), 0.0), 34.0) * side;
                float facing = dot(way, lamp2);
                float rim = smoothstep(0.11 * bevel, 0.0, -e.x);

                // The side turned away is darker. Light that went through the glass gathers there, just inside.
                color *= half(1.0 - 0.34 * side * side * (0.6 - 0.4 * facing));
                float gathered = smoothstep(0.35, 0.8, in01) * smoothstep(1.0, 0.8, in01) * max(-facing, 0.0);
                float sheen = 0.13 * smoothstep(0.25, -0.75, dot(c, -lamp2) / size) * up;
                float light = shine * 0.95 + back * 0.4 + gathered * 0.16 + sheen
                        + rim * (0.16 + 0.62 * max(facing, 0.0) + 0.34 * max(-facing, 0.0)) + 0.1 * side * side * side;

                // The beam: a bright core in a soft glow, its colours a hair apart, stronger on the curve.
                float wide = 0.045 * size, more = strength * (1.0 + 0.7 * side);
                float3 off = (float3(at) + float3(-0.007, 0.0, 0.007) * size) / wide;
                float3 beamed = (0.5 * exp(-off * off) + 0.16 * exp(-off * off * 0.09)) * more;

                float3 lit = 1.0 - (1.0 - float3(color)) * (1.0 - clamp(light, 0.0, 1.0)) * (1.0 - clamp(beamed, 0.0, 1.0));
                return half4(half3(lit) * half(inside), half(inside));
            }
            """;
    /** For a cover 236 wide. The bevel has to be smaller than the corner. */
    private static final float DESIGN = 236, CORNER = 32, BEVEL = 19;

    private final RuntimeShader slab = new RuntimeShader(SLAB);
    private final Paint paint = new Paint();
    private Bitmap cover, last;

    /**
     * @param last the cover before this one, or null
     * @param share how much of the new one there is, 0..1
     * @param passed 0..1 while light passes, otherwise -1
     * @param wipes whether the light brings the new cover, instead of a fade
     */
    void draw(Canvas canvas, float size, Bitmap cover, Bitmap last, float share, float passed, boolean wipes) {
        if (this.cover != cover) slab.setInputShader("cover", shader(cover));
        if (this.last != last || last == null && this.cover != cover) slab.setInputShader("last", shader(last == null ? cover : last));
        this.cover = cover;
        this.last = last;
        boolean lit = passed >= 0;
        slab.setFloatUniform("size", size);
        slab.setFloatUniform("corner", CORNER / DESIGN * size);
        slab.setFloatUniform("bevel", BEVEL / DESIGN * size);
        slab.setFloatUniform("share", last == null ? 1 : share);
        slab.setFloatUniform("wiping", wipes && lit && last != null ? 1 : 0);
        slab.setFloatUniform("beam", (passed * 2.2f - 1.1f) * size);
        slab.setFloatUniform("strength", lit ? 1 : 0);
        // The lamp follows the beam a little and comes back, so the light runs along the edge.
        slab.setFloatUniform("swing", lit ? 0.9f * (float) Math.sin(Math.PI * passed) : 0);
        paint.setShader(slab);
        canvas.drawRect(0, 0, size, size, paint);
    }

    private static Shader shader(Bitmap b) {
        BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return s;
    }
}
