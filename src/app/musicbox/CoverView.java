package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.AnimationUtils;

/**
 * Album cover in one of the CoverArt shapes, that fades from one song to the next. Most shapes can be animated, always
 * in their place: a scallop's edge and a CD turn, light passes over glass, and a case gets the new song's disc.
 */
final class CoverView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final Drawable note = getContext().getDrawable(R.drawable.ic_note).mutate();
    private final Path path = new Path();
    private final int shape;
    private Bitmap now, before;
    /** The same two covers in their shape. Not used for plain round corners. */
    private Bitmap art, artBefore;
    private float shown = 1;
    private int fill;
    private ValueAnimator fade;

    private boolean animated, playing, slow, visible;

    /** @param radius of plain round corners; other shapes bring their own */
    CoverView(Context c, int shape, float radius) {
        super(c);
        this.shape = shape;
        glass = shape == CoverArt.GLASS ? new Glass() : null;
        if (shape != CoverArt.ROUND) return;
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
    }

    Bitmap cover() { return now; }

    /** A shape is one picture. Without this, being see-through would cut off what reaches past this view. */
    @Override public boolean hasOverlappingRendering() { return shape == CoverArt.ROUND; }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        art = artBefore = shine = disc = discBefore = null;
        photo = photoBefore = null;
    }

    // ---- animation ----

    /** Only in the box: the settings' small pictures stand still. */
    void animateIt() { animated = CoverArt.isAnimated(shape); }

    /** Things only move with the music. */
    void setPlaying(boolean on) {
        if (!animated || playing == on) return;
        playing = on;
        if (on) start();
    }

    void setSlow(boolean on) { slow = on; }

    @Override public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visible = isVisible;
        if (!isVisible) {
            speed = 0;
            if (hasLight() && !wiping) stopLight();
        }
        start();
    }

    private void start() {
        removeCallbacks(turn);
        if (!animated || !visible || !playing || now == null) return;
        if (!CoverArt.isRestless(shape)) return;
        turnedAt = AnimationUtils.currentAnimationTimeMillis();
        postOnAnimation(turn);
    }

    /** Shows at once what otherwise takes a while to happen. */
    void demo() {
        if (!animated || now == null) return;
        if (shape == CoverArt.GLASS) {
            light(0);
        } else if (shape == CoverArt.CASE) {
            show(now, true);
        }
    }

    // ---- turning: a CD, and the edge of a scallop ----

    /** In degrees a second, and once the energy saver slows things down. A CD takes 30 seconds, then a minute. */
    private static final float CD_SPEED = 12, SLOW_CD_SPEED = 6, EDGE_SPEED = 12, SLOW_EDGE_SPEED = 5;
    /** Until the next picture, a little less than 1 or 3 of the screen's own at 60 a second. */
    private static final long TURN_FRAME_MS = 12, SLOW_TURN_FRAME_MS = 42;
    /** How quickly it gets going, and comes to rest. */
    private static final float INERTIA_MS = 800;
    /** Shared, so a cover that replaces another carries on. */
    private static float angle;
    private float speed;
    private long turnedAt;
    private final Runnable turn = new Runnable() {
        @Override public void run() {
            long at = AnimationUtils.currentAnimationTimeMillis(); // of this picture, not of this moment
            boolean cd = shape == CoverArt.CD;
            float ms = Math.max(0, Math.min(200, at - turnedAt));
            float wanted = !playing ? 0 : slow ? cd ? SLOW_CD_SPEED : SLOW_EDGE_SPEED : cd ? CD_SPEED : EDGE_SPEED;
            turnedAt = at;
            speed += (wanted - speed) * (1 - (float) Math.exp(-ms / INERTIA_MS));
            angle = (angle + speed * ms / 1000) % 360;
            invalidate();
            if (now != null && (playing || speed > 0.5f)) postOnAnimationDelayed(this, slow ? SLOW_TURN_FRAME_MS : TURN_FRAME_MS);
            else speed = 0;
        }
    };
    private Bitmap shine;
    /** The covers as they are, for the scallop to move over. */
    private Shader photo, photoBefore;

    // ---- light passing over glass ----

    private static final long GLINT_MS = 1_500, WIPE_MS = 1_100;
    /** 0..1 while light passes, otherwise -1. */
    private float passed = -1;
    /** The light brings in the new song's cover on its way. */
    private boolean wiping;
    private final Glass glass;
    private ValueAnimator pass;
    private final Runnable songGlint = this::pass;

    private void pass() {
        stopLight();
        pass = ValueAnimator.ofFloat(0, 1);
        pass.setDuration(GLINT_MS);
        pass.setInterpolator(Motion.GLIDE);
        pass.addUpdateListener(a -> {
            passed = a.getAnimatedFraction() < 1 ? (float) a.getAnimatedValue() : -1;
            invalidate();
        });
        pass.start();
    }

    /** Once for a new song, and never by itself. */
    private void light(long delay) {
        stopLight();
        postDelayed(songGlint, delay);
    }

    private void stopLight() {
        removeCallbacks(songGlint);
        if (pass != null) pass.cancel();
        passed = -1;
    }

    // ---- a new disc for the case ----

    private static final long SWAP_MS = 1_400;
    /** Before something moves, so that the first picture of a new song can take its time. */
    private static final long SETTLE_MS = 50;
    /** From here the old disc is gone, the case shows the new cover, and the new disc goes in. */
    private static final float HALF = 0.4f;
    /** A disc's width as a share of the case's. */
    private static final float DISC = 0.94f;
    private Bitmap disc, discBefore;
    private Shader shade;
    /** 0..1 while the discs change places, otherwise -1. */
    private float swapped = -1;

    /** How far a disc goes, as a share of the case: off the screen, or a little beside a small cover. */
    private static final float FAR = 1.35f, NEAR = 0.6f;
    /** Where a swipe has the disc, -1..1 with 0 inside, and which disc that is. */
    private float pull;
    private Bitmap pulled;
    /** Drawing a disc takes a moment, so it is done before a finger asks for it. */
    private final Runnable prepare = this::prepare;

    private void prepare() {
        if (now == null || shape == CoverArt.ROUND || getWidth() == 0) return;
        if (!(shape == CoverArt.SCALLOP && animated) && art == null) {
            art = CoverArt.make(now, shape, getWidth());
            art.prepareToDraw();
        }
        if (!hasDisc()) return;
        if (shine == null) shine = CoverArt.shine(getWidth());
        if (disc == null) {
            disc = makeDisc(now);
            disc.prepareToDraw();
        }
    }

    /** The discs are changing places by themselves, or are about to. */
    private boolean swapping;

    /** Whether a swipe moves only the disc, while the case stays. */
    boolean hasDisc() { return animated && shape == CoverArt.CASE; }

    private boolean hasLight() { return animated && shape == CoverArt.GLASS; }

    static float discWay(boolean big) { return big ? FAR : NEAR; }

    void setPull(float to) {
        if (pull == 0 && to != 0) {
            if (swapping) fade.end();
            prepare();
            pulled = disc;
        }
        pull = to;
        if (to == 0) pulled = null;
        invalidate();
    }

    /** The old disc is out: from here on the swipe brings in the one of the song that is on now. */
    private void changeDisc() {
        prepare();
        pulled = disc;
    }

    /** Another song from the same album: the same picture, but still another disc, or light on the glass. */
    void again() {
        if (now == null) return;
        if (hasDisc() && pull == 0 && !swapping) show(now, true);
        else if (hasLight()) light(0);
    }

    private Bitmap makeDisc(Bitmap cover) { return CoverArt.make(cover, CoverArt.CD, Math.round(getWidth() * DISC)); }

    private static float part(float from, float to, float at) { return Math.max(0, Math.min(1, (at - from) / (to - from))); }

    /** Behind the case, rolling. @param out from inside, 0, to all the way left, -1, or right, 1 */
    private void drawDisc(Canvas canvas, Bitmap b, float out) {
        float w = getWidth(), size = w * DISC;
        boolean big = w > 120 * getResources().getDisplayMetrics().density;
        // Past the edge of the screen. Beside a small cover there are words, so there it fades on the way.
        float dx = out * w * discWay(big), alpha = big ? 1 : 1 - Math.abs(out);
        paint.setAlpha(Math.round(255 * alpha));
        canvas.save();
        canvas.translate(w / 2 + dx, w / 2);
        canvas.rotate((float) Math.toDegrees(dx / (size / 2)));
        canvas.drawBitmap(b, -b.getWidth() / 2f, -b.getHeight() / 2f, paint);
        canvas.restore();
        canvas.save();
        canvas.translate(dx + (w - size) / 2, (w - size) / 2);
        canvas.scale(DISC, DISC);
        drawShine(canvas, alpha);
        canvas.restore();
        // The case is in front of it, and takes some of its light.
        if (dx == 0) return;
        float wide = 0.13f * w, edge = dx < 0 ? 0 : w, past = dx < 0 ? -wide : w + wide;
        if (shade == null) shade = new LinearGradient(0, 0, 1, 0, 0xB0000000, 0, Shader.TileMode.CLAMP);
        matrix.setScale(past - edge, 1);
        matrix.postTranslate(edge, 0);
        shade.setLocalMatrix(matrix);
        paint.setAlpha(Math.round(255 * alpha));
        paint.setShader(shade);
        canvas.save();
        path.rewind();
        path.addCircle(w / 2 + dx, w / 2, size / 2, Path.Direction.CW);
        canvas.clipPath(path);
        canvas.drawRect(Math.min(edge, past), 0, Math.max(edge, past), w, paint);
        canvas.restore();
        paint.setShader(null);
    }

    private void drawSwap(Canvas canvas) {
        float leaves = part(0, 0.36f, swapped), comes = 1 - part(HALF, 1, swapped);
        if (leaves < 1 && before != null) {
            if (discBefore == null) discBefore = makeDisc(before);
            drawDisc(canvas, discBefore, -leaves * leaves); // as with a swipe to the next song
        } else if (comes < 1) {
            if (disc == null) disc = makeDisc(now);
            drawDisc(canvas, disc, comes * comes);
        }
        float open = part(0.24f, 0.5f, swapped);
        drawCase(canvas, open);
    }

    /** The old one stays under the new one, or a disc would shine through. */
    private void drawCase(Canvas canvas, float open) {
        if (artBefore != null && open < 1) drawArt(canvas, artBefore, 1);
        drawArt(canvas, art, artBefore == null ? 1 : open);
    }

    // ---- the cover ----

    void setColors(int fill, int icon) {
        this.fill = fill;
        note.setTint(icon);
        if (now == null || before == null) invalidate();
    }

    void show(Bitmap b, boolean smooth) { show(b, smooth, true); }

    /** @param another false for a better picture of the same song, which is no reason to change the disc */
    void show(Bitmap b, boolean smooth, boolean another) {
        if (fade != null) fade.cancel();
        before = smooth ? now : null;
        artBefore = before == null ? null : art;
        photoBefore = before == null ? null : photo;
        discBefore = before == null ? null : disc;
        boolean same = b != null && b == before;
        boolean first = now == null;
        now = b;
        if (!same) {
            art = disc = null;
            photo = null;
        }
        removeCallbacks(prepare);
        if (animated) {
            if (getWidth() > 0) prepare(); // now, while nothing moves
            else postDelayed(prepare, 300);
        }
        shown = 1;
        swapped = -1;
        wiping = swapping = false;
        if (hasLight()) stopLight();
        if (first) start();
        if (before != null && b != null) {
            boolean swaps = swapping = another && hasDisc() && pull == 0; // a swipe moves the discs itself
            shown = 0;
            fade = ValueAnimator.ofFloat(0, 1);
            wiping = another && hasLight();
            fade.setDuration(swaps ? SWAP_MS : wiping ? WIPE_MS : 650);
            fade.setInterpolator(swaps ? null : Motion.GLIDE);
            if (animated) fade.setStartDelay(SETTLE_MS);
            fade.addUpdateListener(a -> {
                shown = (float) a.getAnimatedValue();
                swapped = swaps && shown < 1 ? shown : -1;
                if (wiping) passed = shown < 1 ? shown : -1;
                if (shown == 1) {
                    wiping = swapping = false;
                    before = artBefore = discBefore = null;
                    photoBefore = null;
                }
                invalidate();
            });
            fade.start();
        }
        invalidate();
    }

    /** A swipe is about to bring in the new song: a new disc, or a whole cover, which has no need of a fade. */
    void settle() {
        if (hasDisc()) changeDisc();
        else if (fade != null) fade.end();
        if (hasLight()) light(150); // seen once the cover has nearly landed
    }

    @Override protected void onDraw(Canvas canvas) {
        if (shape != CoverArt.ROUND) {
            drawShape(canvas);
            return;
        }
        if (before != null) draw(canvas, before, 1);
        if (now != null) {
            draw(canvas, now, shown);
            return;
        }
        canvas.drawColor(fill);
        drawNote(canvas);
    }

    private void drawNote(Canvas canvas) {
        int size = Math.round(getWidth() * 0.42f), l = (getWidth() - size) / 2, t = (getHeight() - size) / 2;
        note.setBounds(l, t, l + size, t + size);
        note.draw(canvas);
    }

    private void drawShape(Canvas canvas) {
        if (now == null) {
            CoverArt.trace(path, shape, getWidth());
            paint.setAlpha(255);
            paint.setColor(fill);
            canvas.drawPath(path, paint);
            drawNote(canvas);
            return;
        }
        // The last one stays until it is nearly covered, or both would be see-through halfway.
        float old = 1 - shown * shown * shown * shown;
        if (shape == CoverArt.SCALLOP && animated) {
            drawScallop(canvas, old);
            return;
        }
        if (art == null) art = CoverArt.make(now, shape, getWidth());
        if (swapped >= 0) {
            drawSwap(canvas);
            return;
        }
        if (hasDisc()) {
            if (pulled != null) drawDisc(canvas, pulled, pull);
            drawCase(canvas, shown);
            return;
        }
        if (glass != null && canvas.isHardwareAccelerated()) {
            glass.draw(canvas, getWidth(), art, artBefore, shown, passed, wiping);
            return;
        }
        if (glass != null) { // only its outline
            CoverArt.trace(path, shape, getWidth());
            canvas.clipPath(path);
        }
        boolean turned = shape == CoverArt.CD && animated;
        if (turned) {
            canvas.save();
            canvas.rotate(angle, getWidth() / 2f, getHeight() / 2f);
        }
        if (artBefore != null) drawArt(canvas, artBefore, old);
        drawArt(canvas, art, shown);
        if (turned) canvas.restore();
        if (shape == CoverArt.CD) drawShine(canvas, 1);
    }

    private void drawShine(Canvas canvas, float alpha) {
        if (shine == null) shine = CoverArt.shine(getWidth());
        paint.setBlendMode(BlendMode.SCREEN); // light only adds
        drawArt(canvas, shine, alpha);
        paint.setBlendMode(BlendMode.SRC_OVER);
    }

    /** The picture stays upright, only its edge turns. */
    private void drawScallop(Canvas canvas, float old) {
        float mid = getWidth() / 2f;
        CoverArt.trace(path, shape, getWidth());
        matrix.setRotate(angle, mid, mid);
        path.transform(matrix);
        if (photo == null) photo = CoverArt.fill(now, getWidth());
        if (before != null) {
            if (photoBefore == null) photoBefore = CoverArt.fill(before, getWidth());
            fillPath(canvas, photoBefore, old);
        }
        fillPath(canvas, photo, shown);
    }

    private void fillPath(Canvas canvas, Shader s, float alpha) {
        paint.setShader(s);
        paint.setAlpha(Math.round(alpha * 255));
        canvas.drawPath(path, paint);
        paint.setShader(null);
    }

    private void drawArt(Canvas canvas, Bitmap b, float alpha) {
        float spare = (b.getWidth() - getWidth()) / 2f;
        paint.setAlpha(Math.round(alpha * 255));
        canvas.drawBitmap(b, -spare, -spare, paint);
    }

    private void draw(Canvas canvas, Bitmap b, float alpha) {
        float scale = Math.max(getWidth() / (float) b.getWidth(), getHeight() / (float) b.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate((getWidth() - b.getWidth() * scale) / 2, (getHeight() - b.getHeight() * scale) / 2);
        paint.setAlpha(Math.round(alpha * 255));
        canvas.drawBitmap(b, matrix, paint);
    }
}
