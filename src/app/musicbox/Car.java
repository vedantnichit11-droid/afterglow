package app.musicbox;

import android.content.AsyncQueryHandler;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;

/**
 * Android Auto. The car's screen counts as one of the phone's, and as long as any of them is on, Android says that the
 * phone is awake, and not a word when its own screen goes off. So with a car, only that screen itself is asked.
 *
 * Not without one: a screen also goes dark at someone's ear, and the phone isn't asleep then.
 */
final class Car {
    private static final Uri STATE = Uri.parse("content://androidx.car.app.connection");
    private static final String COLUMN = "CarConnectionState", CHANGED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED";

    /** Once it is gone, Android goes on for a moment saying that the phone is awake. Believed, it would seem to fall asleep anew. */
    private static final long LEAVING_MS = 10_000;

    private static boolean connected;
    /** When it went, 0 if it didn't. */
    private static long goneAt;

    private final Context context;
    private final Runnable changed;
    private final AsyncQueryHandler question;
    private final BroadcastReceiver news = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { ask(); }
    };

    /** @param changed called when a car was connected or is gone */
    Car(Context c, Runnable changed) {
        context = c;
        this.changed = changed;
        question = new AsyncQueryHandler(c.getContentResolver()) {
            @Override protected void onQueryComplete(int token, Object cookie, Cursor answer) { heard(answer); }
        };
    }

    void watch() {
        context.registerReceiver(news, new IntentFilter(CHANGED), Context.RECEIVER_EXPORTED); // it comes from Android Auto
        ask();
    }

    void stop() {
        context.unregisterReceiver(news);
        question.cancelOperation(0);
        connected = false;
        goneAt = 0;
    }

    private void ask() {
        question.cancelOperation(0);
        question.startQuery(0, null, STATE, new String[]{COLUMN}, null, null, null);
    }

    /** No answer on a phone without Android Auto. */
    private void heard(Cursor answer) {
        boolean now = false;
        if (answer != null) {
            try (answer) {
                int column = answer.getColumnIndex(COLUMN);
                now = column >= 0 && answer.moveToNext() && answer.getInt(column) != 0;
            } catch (RuntimeException e) {
                Log.w("Afterglow", "no word about the car", e);
            }
        }
        if (now == connected) return;
        connected = now;
        goneAt = now ? 0 : SystemClock.elapsedRealtime();
        Log.i("Afterglow", now ? "car connected" : "car gone");
        changed.run();
    }

    /** Also just after that. */
    static boolean isConnected() { return connected || goneAt != 0 && SystemClock.elapsedRealtime() - goneAt < LEAVING_MS; }

    /** Whether the phone itself is asleep, whatever the car shows. */
    static boolean isPhoneAsleep(Context c) {
        if (!c.getSystemService(PowerManager.class).isInteractive()) return true;
        if (!isConnected() || BoxActivity.isGuarding()) return false; // dark in a pocket, and back without it
        int screen = c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getState();
        return screen == Display.STATE_OFF || screen == Display.STATE_DOZE || screen == Display.STATE_DOZE_SUSPEND;
    }
}
