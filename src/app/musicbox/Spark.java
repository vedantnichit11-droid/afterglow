package app.musicbox;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/**
 * Switches the screen on for a box that waits in the dark, and is gone before there is any light.
 *
 * Android keeps a waking screen dark until what comes to the front has drawn. But a window that asks for the light itself
 * doesn't count until the lock screen has answered, and by then that is lit. So this asks, with nothing to show, and
 * Android waits for the box.
 */
public final class Spark extends Activity {
    static void strike(Context c) {
        int plain = Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION;
        // Both at once: one after the other, Android lights the screen in between. And left to come forward by itself, the
        // box would slide in from the side.
        c.startActivities(new Intent[]{
                new Intent(c, Spark.class).addFlags(plain | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION),
                new Intent(c, BoxActivity.class).addFlags(plain)});
    }

    private static Spark burning;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (burning != null) burning.finish();
        burning = this;
        handler.postDelayed(this::finish, 1_500); // should the box never come: this lies over everything, unseen
    }

    /** The box is there. Gone before that, there would be nothing to wait for, and the lock screen would be lit. */
    static void out() {
        if (burning != null) burning.finish();
    }

    @Override protected void onDestroy() {
        if (burning == this) burning = null;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
