package app.musicbox;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.util.function.BooleanSupplier;

/**
 * Notices that the phone was picked up to be looked at, with nothing covering it.
 *
 * While music plays the processor is awake anyway, so the motion sensor watches all the time. Once
 * the music is paused it does so for a few minutes more. After that the phone sleeps, and only two sensors can
 * wake it: tilt, which needs a turn of about 35 degrees, and on some phones grip, which feels a hand. After either,
 * the motion sensor has a short look.
 */
final class Lift implements SensorEventListener {
    private static final String TAG = "Afterglow";
    /** Android's number for the tilt sensor. It has no public name. */
    private static final int TILT = 22;
    private static final String GRIP = "com.samsung.sensor.grip";
    /** The movement that made it go dark, such as putting it down, doesn't count as a turn. */
    private static final long IGNORE_FIRST_MS = 1_500;
    private static final long LOOK_MS = 2_500, ASK_MS = 1_000, WATCH_MS = 10 * 60_000;
    private static final int EVERY_US = 40_000;

    private final SensorManager sensors;
    private final Sensor tilt, motion, near, grip;
    private final Handler handler;
    private final PowerManager.WakeLock lookLock, watchLock;
    private final BooleanSupplier isPlaying;
    private final Runnable lifted;
    private final Pickup pickup = new Pickup();
    /** Waiting; with the motion sensor on all the time; having a short look; after a hand was felt. */
    private boolean waiting, watching, looking, touched;
    /** The distance sensor is on; it has spoken; and says that something is right in front of the phone. */
    private boolean asking, answered, covered;
    private long since;
    /** When it left the table, for the log. */
    private long risingSince;

    private final Runnable giveUp = () -> {
        Log.i(TAG, (touched ? "touched" : "tilted") + (covered ? ", but covered" : ", but not held up"));
        stopLooking();
    };
    private final Runnable stopAsking = this::stopAsking;
    private final Runnable watchOn = this::watchOn;

    static boolean isPossible(Context c) {
        SensorManager s = c.getSystemService(SensorManager.class);
        return s.getDefaultSensor(TILT, true) != null && s.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null;
    }

    Lift(Context c, Handler handler, BooleanSupplier isPlaying, Runnable lifted) {
        this.handler = handler;
        this.isPlaying = isPlaying;
        this.lifted = lifted;
        sensors = c.getSystemService(SensorManager.class);
        tilt = sensors.getDefaultSensor(TILT, true);
        motion = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        near = sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        Sensor hand = null;
        for (Sensor s : sensors.getSensorList(Sensor.TYPE_ALL)) {
            if (GRIP.equals(s.getStringType()) && s.isWakeUpSensor()) hand = s;
        }
        grip = hand;
        PowerManager pm = c.getSystemService(PowerManager.class);
        lookLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Afterglow:look");
        watchLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Afterglow:watch");
        lookLock.setReferenceCounted(false);
        watchLock.setReferenceCounted(false);
    }

    void start() {
        if (tilt == null || motion == null) return;
        stop();
        since = SystemClock.elapsedRealtime();
        waiting = sensors.registerListener(this, tilt, SensorManager.SENSOR_DELAY_NORMAL, handler);
        if (grip != null) sensors.registerListener(this, grip, SensorManager.SENSOR_DELAY_NORMAL, handler);
        watching = sensors.registerListener(this, motion, EVERY_US, handler);
        watchLock.acquire(WATCH_MS + 5_000);
        handler.postDelayed(watchOn, WATCH_MS);
        Log.i(TAG, "waiting to be picked up");
    }

    void stop() {
        stopLooking();
        stopAsking();
        handler.removeCallbacks(watchOn);
        if (waiting || watching) sensors.unregisterListener(this);
        if (watchLock.isHeld()) watchLock.release();
        waiting = watching = false;
        pickup.reset();
    }

    /** As long as there is music, and not much longer. */
    private void watchOn() {
        if (isPlaying.getAsBoolean()) {
            watchLock.acquire(WATCH_MS + 5_000);
            handler.postDelayed(watchOn, WATCH_MS);
            return;
        }
        Log.i(TAG, "no music, watching less closely");
        watching = false;
        if (!looking) sensors.unregisterListener(this, motion);
        if (watchLock.isHeld()) watchLock.release();
    }

    private void look(boolean byHand) {
        if (looking || SystemClock.elapsedRealtime() - since < IGNORE_FIRST_MS) return;
        looking = true;
        touched = byHand;
        lookLock.acquire(LOOK_MS + 1_000);
        ask();
        if (!watching) sensors.registerListener(this, motion, EVERY_US, handler);
        handler.postDelayed(giveUp, LOOK_MS);
    }

    private void stopLooking() {
        if (!looking) return;
        looking = false;
        handler.removeCallbacks(giveUp);
        if (!watching) sensors.unregisterListener(this, motion);
        if (lookLock.isHeld()) lookLock.release();
    }

    /** Whether something covers it. The answer takes a moment. */
    private void ask() {
        if (near == null) return;
        handler.removeCallbacks(stopAsking);
        handler.postDelayed(stopAsking, looking ? LOOK_MS : ASK_MS);
        if (asking) return;
        answered = covered = false;
        asking = sensors.registerListener(this, near, SensorManager.SENSOR_DELAY_FASTEST, handler);
    }

    private void stopAsking() {
        handler.removeCallbacks(stopAsking);
        if (asking) sensors.unregisterListener(this, near);
        asking = false;
    }

    @Override public void onSensorChanged(SensorEvent e) {
        if (!waiting) return; // was already on its way
        switch (e.sensor.getType()) {
            case Sensor.TYPE_PROXIMITY:
                answered = true;
                covered = e.values[0] < Math.min(5, near.getMaximumRange());
                break;
            case Sensor.TYPE_ACCELEROMETER:
                moved(e);
                break;
            default:
                look(e.sensor.getType() != TILT);
        }
    }

    private void moved(SensorEvent e) {
        boolean rising = pickup.isRising();
        boolean up = pickup.moved(e.values[0], e.values[1], e.values[2], e.timestamp,
                looking && touched, looking && !touched, answered || near == null, covered);
        if (pickup.isRising() && !rising) risingSince = e.timestamp;
        if (pickup.isRising() && (!rising || !asking)) ask();
        if (!up) return;
        Log.i(TAG, "picked up, leaning " + Math.round(pickup.leans) + (pickup.wasAway ? "" : ", after a turn")
                + ", " + (e.timestamp - risingSince) / 1_000_000 + " ms" + (answered ? "" : ", distance unknown"));
        pickup.reset();
        lifted.run(); // before the phone may fall asleep again
        stopLooking();
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
}
