package app.musicbox;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * Lies over the lock screen while that leaves: black at first, then it looks like the box. Only an accessibility
 * service may draw there. Nothing happens in here unless the user has turned it on in Android's settings.
 */
public final class Cover extends AccessibilityService {
    private static final String TAG = "Afterglow";
    /** Whatever happens, it doesn't stay: while the phone locks, and once the screen has been asked for. */
    private static final long DARK_MS = 12_000, LIT_MS = 2_500;

    private static Cover instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tooLong = () -> { Log.i(TAG, "cover stayed too long"); remove(); };
    private View cover;
    private final Painter painter = new Painter();
    /** All of the box's screen, once it may be seen. */
    private View box;
    /** Goes as soon as the box itself has a picture again. */
    private boolean leaving;
    private WindowManager.LayoutParams place;
    /** As bright as the box. Android goes by what is in front, and would take the phone's own brightness until this is gone. */
    private static float brightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;

    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}

    @Override public boolean onUnbind(Intent i) {
        remove();
        instance = null;
        return super.onUnbind(i);
    }

    /** Turns it off in Android's settings. */
    static boolean turnOff() {
        if (instance == null) return false;
        instance.disableSelf();
        return true;
    }

    static boolean isUp() { return instance != null && instance.cover != null; }

    /** All black, from now on. */
    static void up() { if (instance != null) instance.add(); }

    /** The screen was asked for. */
    static void lit() {
        if (!isUp()) return;
        instance.handler.removeCallbacks(instance.tooLong);
        instance.handler.postDelayed(instance.tooLong, LIT_MS);
    }

    static boolean isBlack() { return isUp() && instance.box == null; }

    /** From now on it looks like this, whatever that does. */
    static void show(View box) {
        if (!isBlack()) return;
        Log.i(TAG, "cover shows the box");
        instance.box = box;
        instance.cover.invalidate();
        box.invalidate();
    }

    /** Whether it lies over this and shows the same. Drawing both takes longer than a frame lasts, and everything would jerk. */
    static boolean hides(View box) { return isUp() && instance.box == box && !instance.leaving; }

    /** The box draws itself again. Once it has, this can go. */
    static void leave() {
        if (!isUp()) return;
        instance.leaving = true;
        if (instance.box != null) instance.box.invalidate();
    }

    static void setBrightness(float to) {
        brightness = to;
        if (!isUp() || instance.place.screenBrightness == to) return;
        instance.place.screenBrightness = to;
        instance.getSystemService(WindowManager.class).updateViewLayout(instance.cover, instance.place);
    }

    /** Also once the box itself can be seen. */
    static void drop() { if (isUp()) instance.remove(); }

    private void add() {
        handler.removeCallbacks(tooLong);
        handler.postDelayed(tooLong, DARK_MS);
        if (cover != null) return;
        View v = new View(this) {
            @Override protected void onDraw(Canvas c) {
                c.drawColor(Color.BLACK);
                if (box == null) return;
                painter.draw(c, box);
                postInvalidateOnAnimation();
            }
        };
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        lp.setFitInsetsTypes(0);
        lp.screenBrightness = brightness;
        lp.setTitle("Afterglow cover");
        try {
            getSystemService(WindowManager.class).addView(v, lp);
        } catch (RuntimeException e) { // turned off just now: then it goes without
            Log.w(TAG, "no cover", e);
            return;
        }
        cover = v;
        place = lp;
        Log.i(TAG, "cover up");
    }

    private void remove() {
        handler.removeCallbacks(tooLong);
        if (cover == null) return;
        View v = cover, shown = box;
        cover = null;
        box = null;
        if (shown != null && !leaving) shown.invalidate();
        leaving = false;
        getSystemService(WindowManager.class).removeViewImmediate(v);
        Log.i(TAG, "cover gone");
    }
}
