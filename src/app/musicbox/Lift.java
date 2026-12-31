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
 * While music plays the processor is awake anyway, so the motion sensor and the gyroscope watch all the time. Once
 * the music is paused they do so for an hour more. After that the phone sleeps, and only two sensors can
 * wake it: tilt, which needs a turn of about 35 degrees, and on some phones grip, which feels a hand. After either,
 * the others have a short look.
 */
final class Lift implements SensorEventListener {
    private static final String TAG = "Afterglow";
    /** Android's number for the tilt sensor. It has no public name. */
    private static final int TILT = 22;
    private static final String GRIP = "com.samsung.sensor.grip";
    /** The movement that made it go dark, such as putting it down, doesn't count as a turn. */
    private static final long IGNORE_FIRST_MS = 1_500;
    private static final long LOOK_MS = 2_500, LONGEST_LOOK_MS = 7_000, ASK_MS = 1_000;
    /** How long it watches closely once the music is paused, and how often it looks after itself. */
    static final long PAUSED_MS = 60 * 60_000;
    private static final long CHECK_MS = 60_000;
    /** Readings come 25 times a second. After this long without any, something stopped them. */
    private static final long SILENT_MS = 3_000;
    /** After this long it isn't going to be a lift any more. */
    private static final long MISSED_MS = 1_200;
    /** Tilt counts from how the phone lay when it was last asked to watch, or last spoke. */
    private static final float NEW_PLACE = 8;
    private static final int EVERY_US = 40_000;

    private final SensorManager sensors;
    private final Sensor tilt, motion, gyro, near, grip;
    private final Handler handler;
    private final PowerManager.WakeLock lookLock, watchLock;
    private final BooleanSupplier isPlaying, hasSong;
    private final Runnable coming, likely, missed, lifted;
    private final Pickup pickup = new Pickup();
    /** Waiting; with the motion sensor on all the time; having a short look; after a hand was felt. */
    private boolean waiting, watching, looking, touched;
    /** The distance sensor is on; it has spoken; and says that something is right in front of the phone. */
    private boolean asking, answered, covered;
    /** Word went out that it may be picked up, last seen so at that time; and that it probably is. */
    private boolean announced, probable;
    private long likelyAt;
    /** Moved, but not picked up. For a while after that, moving alone is no reason to get ready. */
    private long comingSince, onlyMovedAt = -CALM_MS;
    private static final long CALM_MS = 20_000, READY_MS = 3_000;
    private long since, lookedAt, playedAt;
    /** By the clock that goes on in sleep. */
    private long heardAt;
    /** The way down when tilt began to watch, or null if that isn't known. */
    private double[] tiltFrom;
    /** When it left the table, for the log. */
    private long risingSince;

    private final Runnable giveUp = new Runnable() {
        @Override public void run() {
            // Still on its way up: slow hands take four seconds.
            if (pickup.isRising() && SystemClock.elapsedRealtime() - lookedAt < LONGEST_LOOK_MS) {
                lookLock.acquire(2_000);
                handler.postDelayed(this, 500);
                return;
            }
            notLifted();
        }
    };

    private void notLifted() {
        Log.i(TAG, (touched ? "touched" : "tilted") + (covered ? ", but covered" : ", but not held up")
                + ", leaning " + Math.round(pickup.leans) + ", turned " + Math.round(pickup.turn) + (answered ? "" : ", distance unknown"));
        stopLooking();
        if (!watching) armTilt(); // it lies somewhere else now, perhaps
    }

    private final Runnable stopAsking = new Runnable() {
        @Override public void run() {
            // Asking anew would lose the answer.
            if (asking && pickup.isRising()) handler.postDelayed(this, 500);
            else stopAsking();
        }
    };
    private final Runnable check = this::check;

    static boolean isPossible(Context c) {
        SensorManager s = c.getSystemService(SensorManager.class);
        return s.getDefaultSensor(TILT, true) != null && s.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null;
    }

    /**
     * @param hasSong whether there is anything to show, playing or not
     * @param coming it begins to move: time to get ready
     * @param likely it is probably being picked up
     * @param missed no, it wasn't
     */
    Lift(Context c, Handler handler, BooleanSupplier isPlaying, BooleanSupplier hasSong, Runnable coming, Runnable likely, Runnable missed, Runnable lifted) {
        this.handler = handler;
        this.isPlaying = isPlaying;
        this.hasSong = hasSong;
        this.coming = coming;
        this.likely = likely;
        this.missed = missed;
        this.lifted = lifted;
        sensors = c.getSystemService(SensorManager.class);
        tilt = sensors.getDefaultSensor(TILT, true);
        motion = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        gyro = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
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

    /** Something is right in front of the phone. The distance sensor takes a fifth of a second to say so. */
    boolean isCovered() { return answered && covered; }

    void start() {
        if (tilt == null || motion == null) return;
        stop();
        since = playedAt = SystemClock.elapsedRealtime();
        waiting = true;
        armTilt();
        if (grip != null) sensors.registerListener(this, grip, SensorManager.SENSOR_DELAY_NORMAL, handler);
        watch();
        Log.i(TAG, "waiting to be picked up");
    }

    void stop() {
        stopLooking();
        stopAsking();
        handler.removeCallbacks(check);
        if (waiting) sensors.unregisterListener(this);
        if (watchLock.isHeld()) watchLock.release();
        waiting = watching = false;
        pickup.forget();
        takeBack();
    }

    boolean isWaiting() { return waiting; }

    /** There is music again, so it is worth watching closely. */
    void musicPlays() {
        if (!waiting) return;
        playedAt = SystemClock.elapsedRealtime();
        if (watching) return;
        Log.i(TAG, "music again, watching closely");
        watch();
    }

    private void watch() {
        watching = true;
        hold();
        if (!looking) listen();
        handler.removeCallbacks(check);
        handler.postDelayed(check, CHECK_MS);
    }

    /** For longer than until the next check, which holds on again. */
    private void hold() { watchLock.acquire(2 * CHECK_MS); }

    private void listen() {
        heardAt = SystemClock.elapsedRealtime();
        sensors.registerListener(this, motion, EVERY_US, handler);
        if (gyro != null) sensors.registerListener(this, gyro, EVERY_US, handler);
    }

    private void stopListening() {
        sensors.unregisterListener(this, motion);
        if (gyro != null) sensors.unregisterListener(this, gyro);
    }

    /** Tilt measures from here on. */
    private void armTilt() {
        sensors.unregisterListener(this, tilt);
        sensors.registerListener(this, tilt, SensorManager.SENSOR_DELAY_NORMAL, handler);
        tiltFrom = null;
    }

    /** Every minute, while watching closely. */
    private void check() {
        long now = SystemClock.elapsedRealtime();
        if (isPlaying.getAsBoolean()) playedAt = now;
        if (now - playedAt > PAUSED_MS || !hasSong.getAsBoolean()) {
            Log.i(TAG, "no music, watching less closely");
            watching = false;
            if (!looking) stopListening();
            armTilt();
            if (watchLock.isHeld()) watchLock.release();
            return;
        }
        hold();
        if (now - heardAt > SILENT_MS) {
            Log.i(TAG, "the sensors went silent " + (now - heardAt) / 1000 + " s ago, asking again");
            stopListening();
            listen();
        }
        handler.postDelayed(check, CHECK_MS);
    }

    private void look(boolean byHand) {
        if (looking || SystemClock.elapsedRealtime() - since < IGNORE_FIRST_MS) return;
        looking = true;
        touched = byHand;
        lookedAt = SystemClock.elapsedRealtime();
        lookLock.acquire(LOOK_MS + 1_000);
        ask();
        if (!watching || lookedAt - heardAt > SILENT_MS) {
            if (watching) Log.i(TAG, "the sensors were silent for " + (lookedAt - heardAt) / 1000 + " s");
            stopListening();
            pickup.forget();
            listen();
        }
        if (byHand) pickup.mark();
        handler.postDelayed(giveUp, LOOK_MS);
    }

    private void stopLooking() {
        if (!looking) return;
        looking = false;
        handler.removeCallbacks(giveUp);
        if (!watching) {
            stopListening();
            takeBack();
        }
        if (lookLock.isHeld()) lookLock.release();
    }

    private void takeBack() {
        if (!announced) return;
        announced = probable = false;
        missed.run();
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
            case Sensor.TYPE_GYROSCOPE:
                pickup.turned(e.values[0], e.values[1], e.values[2], e.timestamp);
                break;
            case Sensor.TYPE_ACCELEROMETER:
                moved(e);
                break;
            default:
                look(e.sensor.getType() != TILT);
        }
    }

    private void moved(SensorEvent e) {
        long now = SystemClock.elapsedRealtime();
        if (now - heardAt > SILENT_MS) Log.i(TAG, "readings again after " + (now - heardAt) / 1000 + " s");
        heardAt = now;
        boolean rising = pickup.isRising();
        boolean up = pickup.moved(e.values[0], e.values[1], e.values[2], e.timestamp,
                looking && !touched, answered || near == null, covered);
        if (watching && pickup.isResting()) {
            // Or a lift after the phone has fallen asleep would be measured from how it was held before.
            if (tiltFrom != null && pickup.awayFrom(tiltFrom) > NEW_PLACE) armTilt();
            if (tiltFrom == null) tiltFrom = pickup.pull();
        }
        if (pickup.isRising() && !rising) risingSince = e.timestamp;
        if (pickup.isRising() && (!rising || !asking)) ask();
        boolean moves = pickup.isRising() && !pickup.isRough() && now - onlyMovedAt > CALM_MS;
        if ((pickup.isLikely() || moves) && !(answered && covered)) {
            likelyAt = now;
            if (!announced) {
                announced = true;
                comingSince = now;
                coming.run();
            }
            if (pickup.isLikely() && !probable) {
                probable = true;
                likely.run();
            }
            if (!probable && now - comingSince > READY_MS) { // walking about, say
                onlyMovedAt = now;
                takeBack();
            }
        } else if (announced && now - likelyAt > MISSED_MS) {
            if (!probable) onlyMovedAt = now;
            takeBack();
        }
        if (!up) return;
        Log.i(TAG, "picked up, leaning " + Math.round(pickup.leans) + ", turned " + Math.round(pickup.turn) + (pickup.isBlind(e.timestamp) ? ", no gyroscope" : "")
                + (pickup.isRough() ? ", on the move" : "") + ", " + (e.timestamp - risingSince) / 1_000_000 + " ms" + (answered ? "" : ", distance unknown"));
        pickup.reset();
        lifted.run(); // before the phone may fall asleep again
        takeBack();
        stopLooking();
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
}
