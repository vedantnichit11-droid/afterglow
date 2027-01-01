package app.musicbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/**
 * Lies over the lock screen while that leaves: black at first, then it looks like the box. Only the phone's digital
 * assistant may draw there, see {@link Assistant}. Without that, none of this does anything.
 */
final class Cover {
    private static final String TAG = "Afterglow";
    /** Whatever happens, it doesn't stay: while the phone locks, and once the screen has been asked for. */
    private static final long DARK_MS = 12_000, LIT_MS = 3_000;
    /** The lock screen needs up to 0.9 s to leave after the box has come. Any sooner, it would get the bars, and show them. */
    private static final long LEAVES_MS = 1_000;

    private Cover() {}

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final Runnable tooLong = () -> { Log.i(TAG, "cover stayed too long"); remove(); };
    private static final Runnable letGo = Cover::letGo;
    private static final Painter painter = new Painter();

    private static View cover;
    private static AssistantWindow.Session session;
    /** Asked for, and not sent away since. Android takes a moment to bring it. */
    private static boolean wanted;
    /** It is there, and has been drawn. */
    private static boolean up;
    /** All of the box's screen, once it may be seen. */
    private static View box;
    /** What it shows. Stays a little longer than {@link #box}: Android takes a moment to put the window away. */
    private static View picture;
    private static boolean touched;
    /** Goes as soon as the box itself has a picture again. */
    private static boolean leaving;
    /** As bright as the box. Android goes by what is in front, and would take the phone's own brightness until this is gone. */
    private static float brightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;

    static boolean isUp() { return up; }

    /** Lit before it is there, the lock screen would be seen. */
    static boolean isComing() { return wanted && !up; }

    /** All black, from now on. */
    static void up() {
        handler.removeCallbacks(tooLong);
        if (!wanted && !Assistant.cover()) return;
        wanted = true;
        handler.postDelayed(tooLong, DARK_MS);
    }

    /** The screen was asked for. */
    static void lit() {
        if (!wanted) return;
        handler.removeCallbacks(tooLong);
        handler.postDelayed(tooLong, LIT_MS);
    }

    static boolean isBlack() { return up && box == null; }

    /** From now on it looks like this, whatever that does. */
    static void show(View all) {
        if (!isBlack()) return;
        Log.i(TAG, "cover shows the box");
        box = picture = all;
        cover.invalidate();
        all.invalidate();
    }

    /** Whether it lies over this and shows the same. Drawing both takes longer than a frame lasts, and everything would jerk. */
    static boolean hides(View all) { return up && box == all && !leaving; }

    /**
     * The box is in front of everything but this, and takes the focus. Until then it is here, and so the phone's bars are
     * hidden from the start: they would be seen on top of this, fading, while the lock screen hands them over.
     */
    static void handOver() {
        handler.removeCallbacks(letGo);
        if (wanted) handler.postDelayed(letGo, LEAVES_MS);
    }

    /** The box draws itself again. Once it has, this can go. */
    static void leave() {
        if (!up) return;
        leaving = true;
        if (box != null) box.invalidate();
    }

    static void setBrightness(float to) {
        brightness = to;
        if (session != null) dim();
    }

    /** Also once the box itself can be seen. */
    static void drop() { if (wanted) remove(); }

    // ---- what Android's window tells ----

    static View view(Context c) {
        cover = new View(c) {
            @Override protected void onDraw(Canvas c) {
                c.drawColor(Color.BLACK);
                if (picture == null) return;
                painter.draw(c, picture);
                postInvalidateOnAnimation();
            }

            // Under this, touches would still go to the lock screen for a while.
            @Override public boolean dispatchTouchEvent(MotionEvent e) {
                int what = e.getActionMasked();
                touched = what != MotionEvent.ACTION_UP && what != MotionEvent.ACTION_CANCEL;
                if (box != null) BoxActivity.touch(e);
                return true;
            }
        };
        return cover;
    }

    static void isHere(AssistantWindow.Session s) {
        session = s;
        if (!wanted) { // sent away before it came
            s.hide();
            return;
        }
        picture = null;
        dim();
        focus(true);
        cover.getViewTreeObserver().registerFrameCommitCallback(() -> handler.post(() -> {
            if (!wanted || session != s || up) return;
            up = true;
            Log.i(TAG, "cover up");
        }));
        cover.invalidate();
    }

    static void isGone(AssistantWindow.Session s) {
        if (!wanted) picture = null;
        if (session != s) return;
        session = null;
        if (wanted) remove(); // not by this
    }

    private static void letGo() {
        if (session == null) return;
        if (touched) handler.postDelayed(letGo, 100); // gone now, it would take the finger's move with it
        else focus(false);
    }

    private static void focus(boolean here) {
        Window w = session.getWindow().getWindow();
        if (here) w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        else w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
    }

    private static void dim() {
        Window w = session.getWindow().getWindow();
        WindowManager.LayoutParams lp = w.getAttributes();
        if (lp.screenBrightness == brightness) return;
        lp.screenBrightness = brightness;
        w.setAttributes(lp);
    }

    private static void remove() {
        handler.removeCallbacks(tooLong);
        handler.removeCallbacks(letGo);
        View shown = box;
        boolean drewIt = shown != null && !leaving;
        wanted = up = leaving = touched = false;
        box = null;
        if (drewIt) shown.invalidate();
        AssistantWindow.Session s = session;
        session = null;
        if (s != null) s.hide();
        Log.i(TAG, "cover gone");
    }
}
