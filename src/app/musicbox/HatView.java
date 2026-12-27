package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.AnimationUtils;

/**
 * Father Christmas's hat, worn by the cover. It sits so deep that its brim touches the cover everywhere, whatever the
 * cover's shape: on a scallop it rides over the waves, a turning CD drags it along, and it leans when the cover moves.
 */
final class HatView extends View {
    /** Where the cover goes into the hat, as a share of the picture: the middle of the brim's lower edge. */
    private static final float IN_X = 0.435f, IN_Y = 0.94f;
    /** The brim on either side of that, how much lower it is there, and how far the cover reaches in at least. */
    private static final float BRIM = 0.4f, SAG = 0.045f, OVER = 0.035f;
    /** How wide the picture is, as a share of the cover's width. */
    private static final float SIZE = 0.52f, SIZE_SMALL = 0.62f;
    /** In degrees: how it is worn on a corner, and how far round on a disc. */
    private static final float ON_CORNER = 14, ON_DISC = 25;

    private final int shape;
    private final boolean small;
    private final float radius;
    private final CoverView cover;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private Bitmap hat, shadow;
    private final Paint white = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Drift snow;
    private SnowView snowing;
    private int making;
    private boolean on, back;
    /** 0 is off and away, 1 is on. */
    private float there;
    private ValueAnimator drop;

    /** Leaning in degrees and up in the air in shares of its size, both on springs. */
    private float lean, leanSpeed, up, upSpeed, shift;
    private long steppedAt;
    private boolean stepping;
    private final Runnable step = this::step;
    /** Where it sits. */
    private float x, y, turned;

    /** @param radius of the cover's corners, if it has some; the lyrics' card has them as well */
    HatView(Context c, int shape, boolean small, float radius, CoverView cover) {
        super(c);
        this.shape = shape;
        this.small = small;
        this.radius = radius;
        this.cover = cover;
        cover.setMoved(() -> { if (there > 0) invalidate(); });
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(GONE);
    }

    /** @param atOnce as nobody can see the cover right now */
    void wear(boolean to, boolean atOnce) {
        if (on == to) return;
        on = to;
        if (drop != null) drop.cancel();
        if (atOnce) set(on ? 1 : 0);
        if (on) {
            setVisibility(VISIBLE);
            prepare();
        } else {
            making++;
            if (!atOnce) fall();
        }
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { if (on) prepare(); }

    /** Gets the picture, which takes a moment, and only then lets it fall. */
    private void prepare() {
        if (getWidth() == 0) return;
        int made = ++making;
        new Thread(() -> {
            Bitmap[] both = load();
            post(() -> {
                if (made != making) return;
                hat = both[0];
                shadow = both[1];
                if (there < 1) fall();
                invalidate();
            });
        }, "hat").start();
    }

    /** @return the hat in the size it is shown in, and its shadow */
    private Bitmap[] load() {
        BitmapFactory.Options as = new BitmapFactory.Options();
        as.inScaled = false;
        Bitmap b = BitmapFactory.decodeResource(getResources(), R.drawable.hat, as);
        int w = Math.max(1, Math.round(getWidth() * (small ? SIZE_SMALL : SIZE))), h = Math.round(w * b.getHeight() / (float) b.getWidth());
        // In halves, or fine hairs would flicker.
        while (b.getWidth() > 2 * w) b = Bitmap.createScaledBitmap(b, b.getWidth() / 2, b.getHeight() / 2, true);
        b = Bitmap.createScaledBitmap(b, w, h, true);
        Paint soft = new Paint();
        soft.setMaskFilter(new BlurMaskFilter(w * 0.05f, BlurMaskFilter.Blur.NORMAL));
        int[] off = new int[2];
        Bitmap blurred = b.extractAlpha(soft, off);
        int edge = -off[0];
        Bitmap dark = Bitmap.createBitmap(w + 2 * edge, h + 2 * edge, Bitmap.Config.ALPHA_8);
        new Canvas(dark).drawBitmap(blurred, 0, 0, null);
        return new Bitmap[]{b, dark};
    }

    private void fall() {
        if (drop != null) drop.cancel();
        drop = ValueAnimator.ofFloat(there, on ? 1 : 0);
        drop.setDuration(on ? 1_000 : 420);
        drop.setInterpolator(null);
        drop.addUpdateListener(a -> set((float) a.getAnimatedValue()));
        drop.start();
    }

    void setSnow(SnowView from, Drift lying) {
        snowing = from;
        snow = lying;
    }

    /** From behind, everything is the other way round. */
    void setBack(boolean to) {
        back = to;
        invalidate();
    }

    private void set(float to) {
        there = to;
        if (there == 0 && !on) {
            hat = shadow = null;
            lean = leanSpeed = up = upSpeed = 0;
            setVisibility(GONE);
        }
        invalidate();
    }

    @Override public boolean hasOverlappingRendering() { return false; }

    // ---- it isn't glued on ----

    /** The cover has been moved to here. What is on top of it comes a little later. */
    void follow(float to) {
        float by = to - shift;
        shift = to;
        if (there < 1 || Math.abs(by) > getWidth() * 0.5f) return; // that one is a new cover from the other side
        leanSpeed -= by / getWidth() * 240;
        start();
    }

    /** A small jump, as something has changed underneath. */
    void hop() {
        if (there < 1) return;
        upSpeed = 0.95f;
        leanSpeed += 26;
        start();
    }

    private void start() {
        if (stepping) return;
        stepping = true;
        steppedAt = AnimationUtils.currentAnimationTimeMillis();
        postOnAnimation(step);
    }

    private void step() {
        long at = AnimationUtils.currentAnimationTimeMillis();
        float left = Math.min(0.05f, (at - steppedAt) / 1000f);
        steppedAt = at;
        for (; left > 0; left -= 0.004f) {
            float s = Math.min(0.004f, left);
            leanSpeed += (-190 * lean - 9 * leanSpeed) * s;
            lean = Math.max(-13, Math.min(13, lean + leanSpeed * s));
            upSpeed -= 9 * s; // falls
            up += upSpeed * s;
            if (up <= 0) {
                up = 0;
                upSpeed = upSpeed < -0.25f ? -0.28f * upSpeed : 0;
            }
        }
        invalidate();
        stepping = there > 0 && (Math.abs(lean) > 0.05f || Math.abs(leanSpeed) > 0.5f || up > 0 || upSpeed > 0);
        if (stepping) postOnAnimation(step);
        else lean = leanSpeed = 0;
    }

    // ---- where it sits ----

    private boolean isDisc() { return !back && (shape == CoverArt.CD || shape == CoverArt.SCALLOP); }

    /** Finds the place where the brim touches the cover all along, and not deeper than that. */
    private void sit() {
        float w = getWidth(), size = hat.getWidth(), brim = BRIM * size;
        float ax, ay;
        turned = lean + 2.5f * cover.knock();
        if (isDisc()) {
            float round = ON_DISC;
            if (shape == CoverArt.CD) {
                // Dragged along, and it trembles a little as the disc rubs against it.
                float speed = cover.spinning();
                round += speed * (4 + 0.8f * (float) Math.sin(Math.toRadians(cover.angle() * 15)));
            } else {
                // Lies on two waves, one of which is higher.
                double wide = Math.asin(Math.min(1, brim / (w / 2)));
                double a = Math.toRadians(round - 90);
                turned += 0.75f * (float) Math.toDegrees(Math.atan2(edge(a - wide) - edge(a + wide), 2 * brim));
            }
            double a = Math.toRadians(round);
            turned += round;
            ax = w / 2 + (float) Math.sin(a) * w * 0.62f;
            ay = w / 2 - (float) Math.cos(a) * w * 0.62f;
        } else {
            turned += ON_CORNER;
            double a = Math.toRadians(ON_CORNER);
            ax = right() - 0.012f * w - brim * (float) Math.cos(a) + 0.12f * w * (float) Math.sin(a);
            ay = -0.12f * w;
        }
        double a = Math.toRadians(turned);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a), deep = 0, by = 0.04f * w;
        while (deep < 0.5f * w && !fits(ax - sin * deep, ay + cos * deep, cos, sin, size)) deep += by;
        for (float from = deep - by, i = 0; i < 9; i++) { // closer and closer
            float mid = (from + deep) / 2;
            if (fits(ax - sin * mid, ay + cos * mid, cos, sin, size)) deep = mid;
            else from = mid;
        }
        x = ax - sin * deep;
        y = ay + cos * deep;
    }

    /** Whether the cover is behind all of the brim's lower edge. */
    private boolean fits(float px, float py, float cos, float sin, float size) {
        for (int i = -8; i <= 8; i++) {
            float t = i / 8f, along = t * BRIM * size, down = SAG * size * Math.abs(t * t * t) - OVER * size;
            if (!covers(px + cos * along - sin * down, py + sin * along + cos * down)) return false;
        }
        return true;
    }

    private boolean covers(float px, float py) {
        float w = getWidth();
        if (isDisc()) {
            float dx = px - w / 2, dy = py - w / 2;
            return Math.hypot(dx, dy) < (shape == CoverArt.CD ? w / 2 : edge(Math.atan2(dy, dx)));
        }
        float r = corner(), dx = px - (right() - r), dy = r - py;
        if (py < 0 || px > right()) return false;
        return dx <= 0 || dy <= 0 || dx * dx + dy * dy < r * r;
    }

    /** How far the edge of a scallop is from its middle in this direction. */
    private float edge(double a) { return getWidth() * (0.473f + 0.027f * (float) Math.cos(12 * (a - Math.toRadians(cover.angle())))); }

    /** The clear case is a little wider than the cover. */
    private float right() { return getWidth() * (shape == CoverArt.CASE ? 1 + JewelCase.RIM : 1); }

    private float corner() {
        if (shape == CoverArt.CASE) return getWidth() * 0.02f;
        return shape == CoverArt.SHADOW && !back ? getWidth() * CoverArt.corner(shape) : shape == CoverArt.GLASS && !back ? getWidth() * CoverArt.corner(shape) : radius;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (snow != null && snowing.share() > 0) { // what lies on the cover, under the hat
            canvas.save();
            canvas.translate(-snow.left(), -snow.top());
            white.setAlpha(Math.round(255 * snowing.share()));
            snow.draw(canvas, white);
            canvas.restore();
        }
        if (hat == null || there == 0) return;
        sit();
        float size = hat.getWidth();
        float fallen = Math.min(1, there / 0.42f), high = 1 - fallen * fallen; // falls, then rocks until it sits
        float rock = there < 0.42f ? 0 : (float) (Math.sin((there - 0.42f) / 0.58f * Math.PI * 3) * Math.pow(1 - (there - 0.42f) / 0.58f, 2));
        canvas.save();
        if (back) canvas.scale(-1, 1, getWidth() / 2f, 0);
        canvas.translate(x, y - (0.6f * high + up) * size);
        canvas.rotate(turned + 12 * high - 5 * rock);
        float left = -IN_X * size, top = -IN_Y * hat.getHeight(), edge = (shadow.getWidth() - size) / 2;
        float seen = Math.min(1, there / 0.2f);
        paint.setColor(Scheme.alpha(0xFF000000, Math.round(165 * seen * fallen / (1 + 6 * up))));
        canvas.drawBitmap(shadow, left - edge - 0.01f * size, top - edge + (0.04f + 0.4f * up) * size, paint);
        paint.setColor(Scheme.alpha(0xFF000000, Math.round(255 * seen)));
        canvas.drawBitmap(hat, left, top, paint);
        canvas.restore();
    }
}
