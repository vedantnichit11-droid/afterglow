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
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.AnimationUtils;

import java.util.ArrayList;
import java.util.List;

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
    /** Of the corners, also those of the lyrics. */
    private final float radius;

    CoverView(Context c, int shape, float radius) {
        super(c);
        this.radius = radius;
        this.shape = shape;
        glass = shape == CoverArt.GLASS ? new Glass() : null;
        jewel = shape == CoverArt.CASE ? new JewelCase() : null;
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
        art = artBefore = shine = shineBefore = disc = discBefore = shiny = shinyBefore = mirrorShine = mirrorBefore = null;
        photo = photoBefore = shining = null;
        marks = null;
    }

    // ---- animation ----

    /** Only in the box: the settings' small pictures stand still. */
    void animateIt() {
        animated = CoverArt.isAnimated(shape);
        if (animated) flare = lastFlare;
    }

    // ---- the light on a disc ----

    /** What is on now, also for a box that is made anew, and what the next song gets. */
    private static int lastFlare = (int) (Math.random() * 360), nextFlare = CoverArt.otherFlare(lastFlare);
    private int flare = CoverArt.FLARE;
    private Bitmap shine, shineBefore, mirrorShine, mirrorBefore;
    /** The disc under the finger is still the last song's. */
    private boolean pulledBefore;
    private final Runnable prepareLight = this::prepareLight;

    /** Every song's disc lies in another light. */
    void relight() {
        if (!animated || !CoverArt.isDisc(shape)) return;
        shineBefore = shine;
        mirrorBefore = mirrorShine;
        shine = mirrorShine = null;
        shining = null;
        pulledBefore = pull != 0;
        lastFlare = flare = nextFlare;
        nextFlare = CoverArt.otherFlare(flare);
        removeCallbacks(prepareLight);
        postDelayed(prepareLight, 1_600); // once the new song has arrived
    }

    /** The next one's, beside everything else. */
    private void prepareLight() {
        removeCallbacks(prepareLight);
        int w = getWidth(), next = nextFlare;
        boolean both = turnable;
        if (w == 0) return;
        Ahead.soon(() -> {
            CoverArt.shine(w, next);
            if (both) CoverArt.mirrorShine(w, next);
        });
    }

    private Bitmap light(boolean last) {
        if (last && (back ? mirrorBefore : shineBefore) != null) return back ? mirrorBefore : shineBefore;
        if (back) return mirrorShine != null ? mirrorShine : (mirrorShine = CoverArt.mirrorShine(getWidth(), flare));
        return shine != null ? shine : (shine = CoverArt.shine(getWidth(), flare));
    }

    /** Things only move with the music. */
    void setPlaying(boolean on) {
        if (!animated || playing == on) return;
        playing = on;
        if (on) start();
    }

    void setSlow(boolean on) { slow = on; }

    /** Whether it needs a new picture all the time while a song plays. */
    boolean isTurning() { return animated && !slow && !back && now != null && (shape == CoverArt.CD || shape == CoverArt.SCALLOP); }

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
        if (!CoverArt.isRestless(shape) || back) return;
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

    /** What a hat on it has to know. */
    private Runnable moved = () -> {};

    void setMoved(Runnable r) { moved = r; }

    float angle() { return animated ? angle : 0; }

    /** 1 is the full speed of a CD, whichever that is right now. */
    float spinning() { return speed / CD_SPEED; }

    float knock() { return knock; }

    // ---- turning: a CD, and the edge of a scallop ----

    /** In degrees a second, and once the energy saver slows things down. A CD takes 30 seconds, then a minute. */
    private static final float CD_SPEED = 12, SLOW_CD_SPEED = 6, EDGE_SPEED = 12, SLOW_EDGE_SPEED = 5;
    /** Until the next picture to save battery, a little less than 3 of the screen's own. Otherwise it is each of them. */
    private static final long SLOW_TURN_FRAME_MS = 42;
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
            stayInside();
            invalidate();
            moved.run();
            if (now != null && !back && (playing || speed > 0.5f)) postOnAnimationDelayed(this, slow ? SLOW_TURN_FRAME_MS : 0);
            else {
                speed = 0;
                mayReachOut();
            }
        }
    };
    /**
     * Android draws the whole screen again for each change in a view that may draw past its own edges. A disc never does,
     * so while nothing around it moves, only its own place needs a new picture.
     */
    private void stayInside() {
        if (!(getParent() instanceof ArtView around)) return;
        around.setClipChildren(!back && around.getChildAt(around.getChildCount() - 1).getVisibility() != VISIBLE); // unless it wears a hat
    }

    private void mayReachOut() {
        if (getParent() instanceof ArtView around) around.setClipChildren(false);
    }

    /** The covers as they are, for the scallop to move over. */
    private Shader photo, photoBefore;

    // ---- light passing over glass ----

    private static final long GLINT_MS = 1_500, WIPE_MS = 1_100;
    /** 0..1 while light passes, otherwise -1. */
    private float passed = -1;
    /** The light brings in the new song's cover on its way. */
    private boolean wiping;
    private final Glass glass;
    private final JewelCase jewel;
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
        if (getWidth() == 0) return;
        removeCallbacks(prepareBack);
        if (back) prepareBack();
        else if (turnable && (shiny == null || shinyWear != wear)) planBack();
        if (now == null || shape == CoverArt.ROUND) return;
        if (animated && CoverArt.isDisc(shape)) {
            removeCallbacks(prepareLight);
            postDelayed(prepareLight, 1_600);
        }
        if (!(shape == CoverArt.SCALLOP && animated) && art == null) {
            art = makeArt(now, wear);
            art.prepareToDraw();
        }
        if (jewel != null) jewel.prepare(getWidth(), art, wear, artBefore, wearBefore);
        if (shape == CoverArt.CD && marks == null) marks = Ahead.take(() -> Wear.disc(wear, getWidth()), "marks", wear, getWidth());
        if (!hasDisc()) return;
        light(false);
        if (disc == null && !back) {
            disc = makeDisc(now, wear);
            disc.prepareToDraw();
        }
    }

    /** The discs are changing places by themselves, or are about to. */
    private boolean swapping;

    /** Whether a swipe moves only the disc, while the case or the lyrics stay. */
    boolean hasDisc() { return animated && (shape == CoverArt.CASE || shape == CoverArt.CD && back); }

    private boolean hasLight() { return animated && shape == CoverArt.GLASS; }

    static float discWay(boolean big) { return big ? FAR : NEAR; }

    void setPull(float to) {
        if (pull == 0 && to != 0) {
            if (swapping) fade.end();
            prepare();
            pulled = back ? shiny(wear) : disc;
            pulledBefore = false;
        }
        pull = to;
        if (to == 0) pulled = null;
        invalidate();
    }

    /** The old disc is out: from here on the swipe brings in the one of the song that is on now. */
    private void changeDisc() {
        prepare();
        pulled = back ? shiny(wear) : disc;
        pulledBefore = false;
    }

    /** Another song from the same album: the same picture, but still another disc, or light on the glass. */
    void again() {
        if (now == null) return;
        if (hasDisc() && pull == 0 && !swapping || shape == CoverArt.CD && animated && !back) change(now, true, true, wear);
        else if (hasLight()) light(0);
    }

    private Bitmap makeArt(Bitmap cover, int wear) { return Ahead.take(() -> CoverArt.make(cover, shape, getWidth(), wear), "art", cover, wear, getWidth()); }

    private Bitmap makeDisc(Bitmap cover, int wear) {
        int size = Math.round(getWidth() * DISC);
        return Ahead.take(() -> CoverArt.make(cover, CoverArt.CD, size, wear), "disc", cover, wear, size);
    }

    /** The same as prepare() and prepareBack() will ask for once this cover is shown. For Ahead. */
    void plan(Bitmap b, int wear, List<Runnable> first, List<Runnable> later) {
        int w = getWidth(), size = Math.round(w * DISC);
        if (w == 0 || !animated) return;
        if (shape != CoverArt.ROUND && shape != CoverArt.SCALLOP) first.add(() -> Ahead.make(() -> CoverArt.make(b, shape, w, wear), "art", b, wear, w));
        if (jewel != null) first.add(() -> Ahead.make(() -> Wear.lid(wear, w), "lid", wear, w));
        if (shape == CoverArt.CD) first.add(() -> Ahead.make(() -> Wear.disc(wear, w), "marks", wear, w));
        if (hasDisc() && !back) first.add(() -> Ahead.make(() -> CoverArt.make(b, CoverArt.CD, size, wear), "disc", b, wear, size));
        if (!turnable) return;
        List<Runnable> behind = back ? first : later;
        behind.add(() -> Ahead.make(() -> CoverArt.back(size, wear), "back", wear, size));
        if (jewel != null) behind.add(() -> Ahead.make(() -> Wear.lid(wear ^ 0x5A5A, w), "lid", wear ^ 0x5A5A, w));
    }

    private static float part(float from, float to, float at) { return Math.max(0, Math.min(1, (at - from) / (to - from))); }

    /** Behind the case, rolling. @param out from inside, 0, to all the way left, -1, or right, 1 @param last the last song's */
    private void drawDisc(Canvas canvas, Bitmap b, float out, boolean last) {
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
        drawShine(canvas, alpha, last);
        canvas.restore();
        // The case is in front of it, and takes some of its light.
        if (dx == 0) return;
        if (jewel == null) {
            shadeByCard(canvas, dx, size, alpha);
            return;
        }
        float wide = 0.13f * w, edge = dx < 0 ? (back ? -0.01f : -0.09f) * w : (back ? 1.09f : 1.01f) * w, past = dx < 0 ? edge - wide : edge + wide;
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

    /** The shadow of the card with the lyrics. It follows the round corners, where the disc can be seen as well. */
    private static final String CARD_SHADE = """
            uniform float size, corner, wide, dark;

            half4 main(float2 p) {
                float2 q = abs(p - size * 0.5) - size * 0.5 + corner;
                float away = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - corner;
                return half4(0.0, 0.0, 0.0, half(dark * (1.0 - clamp(away / wide, 0.0, 1.0))));
            }
            """;
    private RuntimeShader cardShade;

    private void shadeByCard(Canvas canvas, float dx, float size, float alpha) {
        float w = getWidth(), wide = 0.13f * w;
        if (cardShade == null) cardShade = new RuntimeShader(CARD_SHADE);
        cardShade.setFloatUniform("size", w);
        cardShade.setFloatUniform("corner", radius);
        cardShade.setFloatUniform("wide", wide);
        cardShade.setFloatUniform("dark", 0.69f * alpha);
        paint.setAlpha(255);
        paint.setShader(cardShade);
        canvas.save();
        // Only the part that isn't behind the card for sure.
        if (dx < 0) canvas.clipRect(-wide, 0, radius, w);
        else canvas.clipRect(w - radius, 0, w + wide, w);
        canvas.drawCircle(w / 2 + dx, w / 2, size / 2, paint);
        canvas.restore();
        paint.setShader(null);
    }

    private void drawSwap(Canvas canvas) {
        float leaves = part(0, 0.36f, swapped), comes = 1 - part(HALF, 1, swapped);
        if (leaves < 1 && before != null) {
            if (discBefore == null && !back) discBefore = makeDisc(before, wearBefore);
            drawDisc(canvas, back ? shiny(wearBefore) : discBefore, -leaves * leaves, true); // as with a swipe to the next song
        } else if (comes < 1) {
            if (disc == null && !back) disc = makeDisc(now, wear);
            drawDisc(canvas, back ? shiny(wear) : disc, comes * comes, false);
        }
        if (jewel != null) drawCase(canvas, part(0.24f, 0.5f, swapped), leaves < 1 ? leaves * leaves : comes * comes);
    }

    private void drawCase(Canvas canvas, float open, float out) {
        if (back) jewel.drawBehind(canvas, getWidth(), card, wear);
        else if (canvas.isHardwareAccelerated()) jewel.draw(canvas, getWidth(), art, wear, artBefore, wearBefore, open, out + 0.07f * knock);
        else drawArt(canvas, art, 1);
    }

    // ---- landing ----

    private static final long LAND_MS = 750;
    /** A disc turns a bit too far as it lands, and a case gets a small push, which its reflection shows. */
    private float knock;
    private ValueAnimator landing;
    /** Whose marks this cover has, and the one before it. */
    private int wear = Wear.SAMPLE, wearBefore = Wear.SAMPLE;
    private Bitmap marks;
    private Shader shining;

    private void land(long delay) {
        if (landing != null) landing.cancel();
        knock = 0;
        landing = ValueAnimator.ofFloat(0, 1);
        landing.setDuration(LAND_MS);
        landing.setStartDelay(delay);
        landing.setInterpolator(null);
        landing.addUpdateListener(a -> {
            knock = Wear.knock((float) a.getAnimatedValue());
            invalidate();
            moved.run();
        });
        landing.start();
    }

    // ---- the other side ----

    /** Whether the back faces the viewer, whether anyone can turn it, and the colour of the card in a case. */
    private boolean back, turnable;
    private int card;
    private Bitmap shiny, shinyBefore;
    private final Runnable prepareBack = this::prepareBack;
    /** The song whose other side is being made. */
    private Integer planned;
    private int shinyWear, shinyBeforeWear;

    /** With these, a disc comes out from behind the lyrics too. A case has its own back, a CD hides behind a card. */
    static boolean hasBack(int shape) { return shape == CoverArt.CD || shape == CoverArt.CASE; }

    boolean hasBack() { return hasBack(shape); }

    void allowBack() { turnable = hasBack(shape); }

    void setBack(boolean on) {
        back = on && hasBack(shape);
        mayReachOut();
        if (back) prepareBack();
        else postDelayed(prepare, 600); // the front of a song that came meanwhile
        start();
        invalidate();
    }

    private void prepareBack() {
        removeCallbacks(prepareBack);
        if (!turnable || getWidth() == 0) return;
        shiny(wear);
        if (jewel != null) jewel.prepareBehind(getWidth(), wear);
        if (mirrorShine == null) mirrorShine = CoverArt.mirrorShine(getWidth(), flare);
    }

    /** The other side, beside everything else, so that a tap doesn't have to wait for it. */
    private void planBack() {
        if (planned != null && planned == wear) return;
        planned = wear;
        int w = getWidth(), size = Math.round(w * DISC), wear = this.wear, flare = this.flare;
        List<Runnable> steps = new ArrayList<>();
        steps.add(() -> Ahead.make(() -> CoverArt.back(size, wear), "back", wear, size));
        if (jewel != null) steps.add(() -> Ahead.make(() -> Wear.lid(wear ^ 0x5A5A, w), "lid", wear ^ 0x5A5A, w));
        steps.add(() -> CoverArt.mirrorShine(w, flare)); // keeps it itself
        Ahead.soon(() -> {
            for (Runnable r : steps) r.run();
            post(() -> {
                if (this.wear != wear) return; // another song came meanwhile, and plans its own
                planned = null;
                prepareBack();
            });
        });
    }

    void setCard(int color) {
        card = color;
        if (back) invalidate();
    }

    /** The side with the music, of this song's disc or the last one's. */
    private Bitmap shiny(int wear) {
        if (shiny != null && shinyWear == wear) return shiny;
        if (shinyBefore != null && shinyBeforeWear == wear) return shinyBefore;
        shinyBefore = shiny;
        shinyBeforeWear = shinyWear;
        int size = Math.round(getWidth() * DISC);
        shinyWear = wear;
        shiny = Ahead.take(() -> CoverArt.back(size, wear), "back", wear, size);
        shiny.prepareToDraw();
        return shiny;
    }

    // ---- the cover ----

    void setColors(int fill, int icon) {
        this.fill = fill;
        note.setTint(icon);
        if (now == null || before == null) invalidate();
    }

    void show(Bitmap b, boolean smooth) { show(b, smooth, true); }

    /** @param another false for a better picture of the same song, which is no reason to change the disc */
    void show(Bitmap b, boolean smooth, boolean another) { show(b, smooth, another, wear); }

    /** @param wear whose marks it has, see Wear */
    void show(Bitmap b, boolean smooth, boolean another, int wear) {
        if (another && now != null) relight();
        change(b, smooth, another, wear);
    }

    private void change(Bitmap b, boolean smooth, boolean another, int wear) {
        if (fade != null) fade.cancel();
        before = smooth ? now : null;
        artBefore = before == null ? null : art;
        photoBefore = before == null ? null : photo;
        discBefore = before == null ? null : disc;
        if (!another) shineBefore = mirrorBefore = null;
        boolean same = b != null && b == before && wear == this.wear;
        wearBefore = this.wear;
        this.wear = wear;
        boolean first = now == null;
        now = b;
        if (!same) {
            art = disc = marks = null;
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
                    if (swaps) land(0);
                    wiping = swapping = false;
                    before = artBefore = discBefore = shineBefore = mirrorBefore = null;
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
        if (hasDisc()) land(430);
        else if (shape == CoverArt.CD && animated) {
            angle = (float) (Math.random() * 360); // nobody puts it in the same way twice
            land(330);
        }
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
        if (back) {
            if (swapped >= 0) {
                drawSwap(canvas);
                return;
            }
            if (pulled != null) drawDisc(canvas, pulled, pull, pulledBefore);
            if (jewel != null) drawCase(canvas, 1, Math.abs(pull));
            return;
        }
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
        if (art == null) art = makeArt(now, wear);
        if (swapped >= 0) {
            drawSwap(canvas);
            return;
        }
        if (hasDisc()) {
            if (pulled != null) drawDisc(canvas, pulled, pull, pulledBefore);
            drawCase(canvas, shown, Math.abs(pull));
            return;
        }
        if (jewel != null) { // standing still
            drawCase(canvas, shown, 0);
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
            canvas.rotate(angle + 5 * knock, getWidth() / 2f, getHeight() / 2f);
        }
        if (artBefore != null) drawArt(canvas, artBefore, old);
        drawArt(canvas, art, shown);
        if (turned) {
            drawMarks(canvas, angle + 5 * knock);
            canvas.restore();
        } else if (shape == CoverArt.CD) {
            drawMarks(canvas, 0);
        }
        if (shape != CoverArt.CD) return;
        if (shown < 1 && shineBefore != null) drawShine(canvas, 1 - shown, true);
        drawShine(canvas, shineBefore != null ? shown : 1, false);
    }

    /** Scratches turn with the disc, but only light up where the shine is, which stays. */
    private void drawMarks(Canvas canvas, float turned) {
        int w = getWidth();
        if (marks == null) marks = Wear.disc(wear, w);
        if (shining == null) shining = Glass.shader(light(false));
        matrix.setRotate(-turned, w / 2f, w / 2f);
        shining.setLocalMatrix(matrix);
        paint.setShader(shining);
        paint.setAlpha(Math.round(255 * shown));
        paint.setBlendMode(BlendMode.PLUS);
        canvas.drawBitmap(marks, 0, 0, paint);
        paint.setBlendMode(BlendMode.SRC_OVER);
        paint.setShader(null);
        paint.setAlpha(255);
    }

    private void drawShine(Canvas canvas, float alpha, boolean last) {
        Bitmap light = light(last);
        paint.setBlendMode(BlendMode.SCREEN); // light only adds
        drawArt(canvas, light, alpha);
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
