package app.musicbox;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Log;
import android.view.Display;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Kept alive by Android while notification access is on. Opens the box when the screen turns off. */
public class MediaWatcher extends NotificationListenerService {
    private static final String TAG = "Afterglow";
    private static final long LOCK_WAIT_MS = 10_000;

    private static MediaWatcher instance;
    /** True from screen off until the box lights up. */
    static boolean waiting;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock cpu;
    private boolean registered, asleep;
    /** When the screen last came on. */
    private boolean wasLocked;
    private long screenOffAt;
    /** When it last heard of the screen going off. The broadcast about the same time comes well within HEARD_MS. */
    private long asleepAt;
    private static final long HEARD_MS = 3_000;

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_POWER_CONNECTED.equals(i.getAction())) {
                Prefs.charged(c); // the box may stay closed the whole time
                return;
            }
            checkScreen();
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) catchUp(true);
            KeyguardManager km = getSystemService(KeyguardManager.class);
            // A phone without a lock screen says this each time it wakes up, for the box as well.
            if (Intent.ACTION_USER_PRESENT.equals(i.getAction()) && !km.isKeyguardLocked() && (wasLocked || km.isKeyguardSecure())) {
                kept = null;
                BoxActivity.unlocked();
            }
        }
    };

    /** Hears about the screen going dark well before the screen-off broadcast arrives. */
    private final DisplayManager.DisplayListener display = new DisplayManager.DisplayListener() {
        @Override public void onDisplayChanged(int id) {
            if (id != Display.DEFAULT_DISPLAY) return;
            checkScreen();
            catchUp(false);
        }
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
    };

    /**
     * Some phones put the app to sleep as well. It then hears of the screen coming on only when that is off again, and this
     * time would look like the one before. Only if it went off just now: nothing may light up long after that, in a pocket.
     * @param off whether Android says that it went off, not only that something about the screen has changed
     */
    private void catchUp(boolean off) {
        if (!asleep || waiting || SystemClock.elapsedRealtime() - asleepAt < HEARD_MS) return;
        KeyguardManager km = getSystemService(KeyguardManager.class);
        // Not yet locked: a message can light a locked screen as well, and that is no reason to open.
        boolean justNow = km.isKeyguardSecure() && !km.isKeyguardLocked() && (off
                || getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getState() == Display.STATE_ON);
        if (!justNow) return;
        Log.i(TAG, "missed the screen coming on");
        asleepAt = SystemClock.elapsedRealtime();
        onScreenOff();
    }

    /** Runs once each time the phone goes to sleep or wakes, whichever signal comes first. */
    private void checkScreen() {
        boolean nowAsleep = Car.isPhoneAsleep(this);
        if (nowAsleep == asleep) return;
        asleep = nowAsleep;
        if (nowAsleep) {
            asleepAt = SystemClock.elapsedRealtime();
            onScreenOff();
        } else {
            wasLocked = getSystemService(KeyguardManager.class).isKeyguardLocked();
            stopAwaitingSong();
            if (dawning) return; // still black, and still waiting to be picked up
            stopAwaitingLift();
            if (!waiting) {
                if (Car.isConnected()) BoxActivity.screenCameOn();
                return;
            }
            // Someone turned the screen on before the box was lit: leave them alone.
            stopWaiting();
            BoxActivity.close();
            Cover.drop();
        }
    }

    private Car car;

    /** With a car, sleep is told apart in another way. Nothing may light up only because one came or went. */
    private void carChanged() {
        if (!registered) return;
        if (asleep || !Car.isPhoneAsleep(this)) {
            checkScreen();
            return;
        }
        asleep = true;
        asleepAt = SystemClock.elapsedRealtime();
        awaitLift();
    }

    /** The box no longer keeps watch for pockets: if the screen is dark now, the phone is asleep. */
    static void lookAgain() { if (Car.isConnected() && instance != null && instance.registered) instance.checkScreen(); }

    /** With a car, a dark screen may also mean that the phone is at someone's ear. Then the box opens only once it is locked. */
    private boolean unsure;

    /** Lights the screen once the phone is locked and the box is ready behind the dark screen. */
    private final Runnable lightWhenReady = new Runnable() {
        @Override public void run() {
            KeyguardManager km = getSystemService(KeyguardManager.class);
            // Lighting up before the lock kicks in would leave the phone unlocked behind the box.
            boolean locked = km.isKeyguardLocked() || !km.isKeyguardSecure();
            long waited = SystemClock.elapsedRealtime() - screenOffAt;
            if (locked && unsure) {
                unsure = false;
                openBox();
            }
            if (locked && (isLockScreenThere() || waited > 1_500) && BoxActivity.isReady(waited > 600)
                    && (!Cover.isComing() || waited > 1_000)) {
                // First of all: woken while it is still locking, the lock screen leaves in half the time.
                boolean struck = BoxActivity.isBehindLockScreen();
                if (struck) Spark.strike(MediaWatcher.this);
                Log.i(TAG, "lighting screen");
                Cover.lit();
                stopWaiting();
                BoxActivity.lightUp();
                if (!struck) openBox();
                handler.removeCallbacks(blocked);
                if (km.isKeyguardLocked()) handler.postDelayed(blocked, ARRIVES_MS);
            } else if (waited < LOCK_WAIT_MS) {
                handler.postDelayed(this, waited < 1_500 ? 8 : 150);
            } else {
                Log.i(TAG, "phone did not lock in time, box not shown");
                stopWaiting();
                BoxActivity.close();
                Cover.drop();
                if (asleep) awaitLift();
            }
        }
    };

    /** Some phones, Xiaomi's for one, keep apps off the lock screen until that is allowed, and don't say so. The screen may stay dark then. */
    private static final long ARRIVES_MS = 4_000;
    private static final int BLOCKED_TIMES = 3;
    private int notArrived;
    private final Runnable blocked = () -> {
        if (!getSystemService(KeyguardManager.class).isKeyguardLocked() || ++notArrived < BLOCKED_TIMES) return;
        Log.i(TAG, "the phone seems to keep the box off the lock screen");
        Prefs.set(this, Prefs.KEPT_OFF, true);
    };

    /** The box has the focus. While the phone is locked, it only gets that in front of the lock screen: so it may be there. */
    static void boxIsSeen(Context c) {
        if (!c.getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        if (instance != null) {
            instance.handler.removeCallbacks(instance.blocked);
            instance.notArrived = 0;
        }
        if (Prefs.is(c, Prefs.KEPT_OFF)) Prefs.set(c, Prefs.KEPT_OFF, false);
    }

    private void onScreenOff() {
        // Screen turned off while the box was up: the user wants it off, until they pick the phone up again.
        boolean wasShowing = BoxActivity.wasShowing(), awaits = BoxActivity.awaitsSong();
        BoxActivity.close();
        endDawn();
        if (!wasShowing) {
            lightBox();
            return;
        }
        if (awaits) awaitSong(); // it went dark by itself
        awaitLift();
    }

    // ---- picking the phone up ----

    private Lift lift;

    private void awaitLift() {
        if (!Prefs.is(this, Prefs.LIFT) || !Prefs.is(this, Prefs.ENABLED)) return;
        followMusic();
        if (current(this) != null) lift.start();
    }

    private void stopAwaitingLift() {
        lift.stop();
        unfollowMusic();
    }

    /** Everything that can play, while waiting for a lift: music may stop, and start again much later. */
    private final List<MediaController> players = new ArrayList<>();
    private boolean following;

    private final MediaController.Callback music = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { if (isPlaying(s)) musicPlays(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged = all -> {
        for (MediaController m : players) m.unregisterCallback(music);
        players.clear();
        if (all == null) return;
        for (MediaController m : all) {
            players.add(m);
            m.registerCallback(music, handler);
        }
        if (playing(this) != null) musicPlays();
    };

    private void musicPlays() {
        if (!following || waiting) return;
        if (lift.isWaiting()) lift.musicPlays();
        else lift.start();
    }

    private void followMusic() {
        if (following) return;
        try {
            getSystemService(MediaSessionManager.class).addOnActiveSessionsChangedListener(sessionsChanged, component(this), handler);
        } catch (SecurityException e) {
            return; // no access any more
        }
        following = true;
        for (MediaController m : sessions(this)) {
            players.add(m);
            m.registerCallback(music, handler);
        }
    }

    private void unfollowMusic() {
        if (!following) return;
        following = false;
        getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(sessionsChanged);
        for (MediaController m : players) m.unregisterCallback(music);
        players.clear();
    }

    /** The box is getting ready in the dark, because the phone moves and may be picked up. */
    private boolean preparing;

    private void prepareBox() {
        if (!asleep || waiting || !mayShow() || current(this) == null) return;
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (!km.isKeyguardLocked() && km.isKeyguardSecure()) return;
        preparing = waiting = true;
        handler.removeCallbacks(dawn);
        openBox();
    }

    /** Turned so far that it is probably being picked up. */
    private void lightEarly() {
        if (!preparing) return;
        boolean wrongLately = dawnedAt != 0 && SystemClock.elapsedRealtime() - dawnedAt <= DAWN_AGAIN_MS;
        if (!wrongLately && BoxActivity.canSwitchOff()) handler.post(dawn);
    }

    /**
     * Switching the screen on takes the phone a while. So that begins, still black, as soon as the box is drawn and
     * nothing covers the phone, and the box shows once it surely is picked up. If not, the screen goes off again.
     * Any sooner, and the lock screen is still in front of the box: it would be seen for a moment.
     */
    private boolean dawning;
    private long dawnedAt;
    /** After a wrong guess it waits to be sure for a while: someone may be walking around with it. */
    private static final long DAWN_AGAIN_MS = 60_000;

    static boolean isDawning() { return instance != null && instance.dawning; }

    private final Runnable dawn = new Runnable() {
        @Override public void run() {
            if (!preparing || !asleep) return;
            if (!BoxActivity.isReady(false) || !isLockScreenThere() || lift.isCovered()) {
                handler.postDelayed(this, 10);
                return;
            }
            Log.i(TAG, "lighting screen, still black");
            stopWaiting();
            cpu.acquire(3_000);
            dawning = true;
            dawnedAt = SystemClock.elapsedRealtime();
            handler.postDelayed(noDawn, 3_000);
            Cover.up();
            Cover.lit();
            BoxActivity.lightUpBlack(awaited != null);
            light();
        }
    };

    /** The screen didn't come on. */
    private final Runnable noDawn = () -> {
        if (!dawning || !asleep) return;
        endDawn();
        BoxActivity.close();
        awaitLift();
    };

    private void endDawn() {
        dawning = false;
        handler.removeCallbacks(noDawn);
    }

    /** Surely picked up, or a new song came. */
    private void showNow() {
        Log.i(TAG, "showing the box");
        endDawn();
        dawnedAt = 0;
        stopAwaitingSong();
        stopAwaitingLift();
        BoxActivity.uncover();
    }

    private void putBoxAway() {
        if (!preparing) return;
        Log.i(TAG, "not picked up after all");
        stopWaiting();
        BoxActivity.putAway();
    }

    private void onLifted() {
        if (!Prefs.is(this, Prefs.LIFT)) {
            stopAwaitingLift();
        } else if (current(this) == null) {
            Log.i(TAG, "nothing to show"); // but there may be again
        } else if (dawning) {
            showNow();
        } else if (asleep) {
            lightBox();
        } else {
            BoxActivity.lifted();
        }
    }

    /** The box went dark, though the screen may still be on. */
    static void boxWentDark() { if (instance != null && instance.registered) instance.awaitLift(); }

    /** Seen again, perhaps by a touch or a new song: then the early light was no wrong guess. */
    static void boxIsBack() {
        if (instance != null && instance.dawning) instance.dawnedAt = 0;
        boxIsNotDark();
    }

    /** The box is back, or gone for good. */
    static void boxIsNotDark() {
        if (instance == null || !instance.registered) return;
        instance.endDawn();
        instance.stopAwaitingLift();
    }

    private boolean mayShow() {
        if (!Prefs.is(this, Prefs.ENABLED) || !Settings.canDrawOverlays(this)) return false;
        if (Prefs.is(this, Prefs.CHARGING_ONLY) && !isPluggedIn()) return false;
        // Ringing or in a call: a lit box would be in the way, or against someone's face.
        return getSystemService(AudioManager.class).getMode() == AudioManager.MODE_NORMAL;
    }

    private void lightBox() {
        if (!mayShow()) return;
        if (current(this) == null) {
            Log.i(TAG, "no music notification, staying away");
            if (asleep && !following) awaitLift(); // it may begin while the phone sleeps
            return;
        }
        if (dawning) {
            showNow();
            return;
        }
        screenOffAt = SystemClock.elapsedRealtime();
        boolean ready = preparing;
        preparing = false;
        waiting = true;
        cpu.acquire(LOCK_WAIT_MS + 2_000);
        stopAwaitingSong();
        stopAwaitingLift();
        Cover.up();
        // Open the box while the screen is dark, so the lock screen never shows before it.
        Log.i(TAG, ready ? "box is prepared" : "opening box");
        KeyguardManager km = getSystemService(KeyguardManager.class);
        unsure = !ready && Car.isConnected() && km.isKeyguardSecure() && !km.isKeyguardLocked();
        if (!ready && !unsure) openBox();
        handler.removeCallbacks(lightWhenReady);
        handler.postDelayed(lightWhenReady, ready ? 0 : 40);
    }

    // ---- a look at each new song ----

    /** The player that is listened to while the screen is off, and the song that was last shown. */
    private MediaController awaited;
    private String lastSong;

    private final MediaController.Callback songs = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { check(); }
        /** A song that takes long to load has its name before it plays. */
        @Override public void onPlaybackStateChanged(PlaybackState s) { if (isPlaying(s)) check(); }

        private void check() {
            if (awaited == null || name(awaited).equals(lastSong)) return;
            // Players send a song in pieces.
            cpu.acquire(2_000);
            handler.removeCallbacks(newSong);
            handler.postDelayed(newSong, 700);
        }
        @Override public void onSessionDestroyed() { stopAwaitingSong(); }
    };

    private final Runnable newSong = this::showNewSong;

    private void showNewSong() {
        if (awaited == null) return;
        if (!isPlaying(awaited.getPlaybackState())) {
            Log.i(TAG, "new song not playing yet");
            return;
        }
        String song = name(awaited);
        if (song.equals(lastSong)) return;
        lastSong = song;
        ifNotCovered(() -> {
            if (awaited == null || !asleep) return;
            stopAwaitingSong();
            Log.i(TAG, "new song");
            lightBox();
        });
    }

    /** Without the length and album, which players may send later. */
    private static String name(MediaController m) {
        Song s = Song.of(m);
        return s.title + "\n" + s.artist;
    }

    private void awaitSong() {
        stopAwaitingSong();
        awaited = playing(this);
        if (awaited == null) return;
        lastSong = name(awaited);
        awaited.registerCallback(songs, handler);
        Log.i(TAG, "dark until the next song");
    }

    private void stopAwaitingSong() {
        if (awaited != null) awaited.unregisterCallback(songs);
        awaited = null;
        handler.removeCallbacks(newSong);
    }

    /** In a pocket or face down there is nobody to see it: waits for the next song. */
    private void ifNotCovered(Runnable then) {
        SensorManager sensors = getSystemService(SensorManager.class);
        Sensor near = sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        if (near == null) {
            then.run();
            return;
        }
        cpu.acquire(2_000);
        boolean[] answered = {false};
        SensorEventListener once = new SensorEventListener() {
            @Override public void onSensorChanged(SensorEvent e) {
                if (answered[0]) return;
                answered[0] = true;
                sensors.unregisterListener(this);
                if (e.values[0] >= Math.min(5, near.getMaximumRange())) then.run();
                else Log.i(TAG, "covered, staying dark");
            }
            @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
        };
        sensors.registerListener(once, near, SensorManager.SENSOR_DELAY_NORMAL, handler);
        // The sensor only speaks up when something changes on some phones. The box itself also watches for pockets.
        handler.postDelayed(() -> {
            sensors.unregisterListener(once);
            if (answered[0]) return;
            Log.i(TAG, "no word from the distance sensor");
            then.run();
        }, 1_000);
    }

    /** Lit before it is, it would come up in front of the box. True as well if there is none. */
    private boolean isLockScreenThere() {
        return !getSystemService(KeyguardManager.class).isKeyguardLocked() || BoxActivity.isBehindLockScreen();
    }

    private void light() {
        if (BoxActivity.isBehindLockScreen()) Spark.strike(this);
        else openBox();
    }

    private void openBox() {
        startActivity(new Intent(this, BoxActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    private boolean isPluggedIn() {
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    private void stopWaiting() {
        waiting = preparing = false;
        handler.removeCallbacks(lightWhenReady);
        if (cpu != null && cpu.isHeld()) cpu.release();
    }

    @Override public void onListenerConnected() {
        instance = this;
        if (registered) return;
        cpu = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Afterglow:lockwait");
        cpu.setReferenceCounted(false);
        lift = new Lift(this, handler, () -> playing(this) != null, () -> current(this) != null, this::prepareBox, this::lightEarly, this::putBoxAway, this::onLifted);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        // The unlock message comes from the lock screen's own app, which counts as a stranger. Only
        // parts of Android may send any of these.
        registerReceiver(screen, f, Context.RECEIVER_EXPORTED);
        asleep = Car.isPhoneAsleep(this);
        getSystemService(DisplayManager.class).registerDisplayListener(display, handler);
        registered = true;
        car = new Car(this, this::carChanged);
        car.watch();
        if (asleep) awaitLift(); // started again by an update, perhaps
        Log.i(TAG, "watching");
    }

    @Override public void onNotificationPosted(StatusBarNotification n) { BoxActivity.messagesChanged(); }
    @Override public void onNotificationRemoved(StatusBarNotification n) { BoxActivity.messagesChanged(); }
    @Override public void onNotificationRemoved(StatusBarNotification n, RankingMap r, int reason) {
        onNotificationRemoved(n);
        if (reason != REASON_APP_CANCEL && reason != REASON_APP_CANCEL_ALL) return; // the user doesn't want it any more
        if (!registered || !(lift.isWaiting() || BoxActivity.wasShowing())) return;
        if (!n.getNotification().extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return;
        Log.i(TAG, "the player took its notification away, keeping the song");
        kept = n.getPackageName();
        keptAt = SystemClock.elapsedRealtime();
    }

    /**
     * Spotify takes its notification away a minute after a pause. While the phone just lies there, that doesn't mean
     * the user is done with the song. Ends once the phone is unlocked.
     */
    private static String kept;
    private static long keptAt;

    private static boolean isKept(String pkg) {
        return pkg.equals(kept) && SystemClock.elapsedRealtime() - keptAt < Lift.PAUSED_MS;
    }
    @Override public void onNotificationRankingUpdate(RankingMap r) { BoxActivity.messagesChanged(); }

    @Override public void onListenerDisconnected() { shutDown(); }

    @Override public void onDestroy() {
        shutDown();
        super.onDestroy();
    }

    private void shutDown() {
        if (registered) {
            stopWaiting();
            Cover.drop();
            endDawn();
            stopAwaitingSong();
            stopAwaitingLift();
            unregisterReceiver(screen);
            car.stop();
            getSystemService(DisplayManager.class).unregisterDisplayListener(display);
            registered = false;
        }
        instance = null;
    }

    // ---- helpers shared with the box ----

    static ComponentName component(Context c) { return new ComponentName(c, MediaWatcher.class); }

    static boolean hasAccess(Context c) {
        return c.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(component(c));
    }

    static List<MediaController> sessions(Context c) {
        if (!hasAccess(c)) return Collections.emptyList();
        try {
            return c.getSystemService(MediaSessionManager.class).getActiveSessions(component(c));
        } catch (SecurityException e) {
            return Collections.emptyList();
        }
    }

    static boolean isPlaying(PlaybackState s) {
        if (s == null) return false;
        switch (s.getState()) {
            case PlaybackState.STATE_PLAYING:
            case PlaybackState.STATE_BUFFERING:
            case PlaybackState.STATE_CONNECTING:
            case PlaybackState.STATE_SKIPPING_TO_NEXT:
            case PlaybackState.STATE_SKIPPING_TO_PREVIOUS:
            case PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM:
                return true;
            default:
                return false;
        }
    }

    static MediaController playing(Context c) {
        for (MediaController m : sessions(c)) if (isPlaying(m.getPlaybackState())) return m;
        return null;
    }

    /**
     * The playing song, or else a paused one whose notification is still there. Players keep a song
     * loaded long after their notification is gone, and by then the user is done with it, unless it is {@link #kept}.
     */
    static MediaController current(Context c) {
        MediaController playing = playing(c);
        if (playing != null) return playing;
        for (MediaController m : sessions(c)) {
            PlaybackState s = m.getPlaybackState();
            MediaMetadata song = m.getMetadata();
            if (s == null || song == null || s.getState() == PlaybackState.STATE_NONE) continue;
            if (!TextUtils.isEmpty(song.getText(MediaMetadata.METADATA_KEY_TITLE))
                    || !TextUtils.isEmpty(song.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE))) {
                if (musicNotification(m.getPackageName()) != null || isKept(m.getPackageName())) return m;
            }
        }
        return null;
    }

    private static Notification musicNotification(String pkg) {
        if (instance == null) return null;
        try {
            for (StatusBarNotification n : instance.getActiveNotifications()) {
                if (n.getPackageName().equals(pkg)
                        && n.getNotification().extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
                    return n.getNotification();
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "could not read notifications", e);
        }
        return null;
    }

    /** The newest notification of each app, newest app first. Looks at whose they are, never at what they say. */
    static List<MessageIcons.Message> messages() {
        List<MessageIcons.Message> found = new ArrayList<>();
        if (instance == null) return found;
        try {
            StatusBarNotification[] all = instance.getActiveNotifications();
            RankingMap ranks = instance.getCurrentRanking();
            Arrays.sort(all, (a, b) -> Long.compare(b.getPostTime(), a.getPostTime()));
            Map<String, StatusBarNotification> newest = new HashMap<>();
            List<String> apps = new ArrayList<>();
            for (StatusBarNotification n : all) {
                if (!isMessage(n, ranks)) continue;
                String app = n.getPackageName() + n.getUser();
                StatusBarNotification known = newest.get(app);
                if (known == null) apps.add(app);
                // The heading of a group opens the app, one of its messages opens that chat.
                if (known == null || isHeading(known) && !isHeading(n)) newest.put(app, n);
            }
            for (String app : apps) {
                StatusBarNotification n = newest.get(app);
                Notification body = n.getNotification();
                found.add(new MessageIcons.Message(app, "New from " + appName(n.getPackageName()), n.getKey(), icon(body),
                        body.contentIntent, (body.flags & Notification.FLAG_AUTO_CANCEL) != 0));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "could not read notifications", e);
        }
        return found;
    }

    private static boolean isHeading(StatusBarNotification n) {
        return (n.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
    }

    /** Something that made a sound or popped up. Not music, downloads, silent ones, or what the phone itself hides. */
    private static boolean isMessage(StatusBarNotification n, RankingMap ranks) {
        Notification body = n.getNotification();
        if (n.isOngoing() || !n.isClearable() || n.getPackageName().equals(instance.getPackageName())) return false;
        if (body.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                || Notification.CATEGORY_TRANSPORT.equals(body.category)
                || Notification.CATEGORY_PROGRESS.equals(body.category)) return false;
        if (body.visibility == Notification.VISIBILITY_SECRET) return false;
        Ranking r = new Ranking();
        return ranks != null && ranks.getRanking(n.getKey(), r)
                && r.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT
                && r.matchesInterruptionFilter() && !r.isSuspended()
                && r.getLockscreenVisibilityOverride() != Notification.VISIBILITY_SECRET;
    }

    private static Drawable icon(Notification n) {
        Drawable d = null;
        try {
            if (n.getSmallIcon() != null) d = n.getSmallIcon().loadDrawable(instance);
        } catch (RuntimeException e) {
            Log.w(TAG, "no icon from notification", e);
        }
        return d != null ? d.mutate() : instance.getDrawable(R.drawable.ic_message);
    }

    private static String appName(String pkg) {
        PackageManager pm = instance.getPackageManager();
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return "an app";
        }
    }

    /** Opening a notification anywhere but in Android's own list leaves it there. */
    static void clear(String key) {
        if (instance != null) instance.cancelNotification(key);
    }

    /** Opens the player: its own choice of screen, or else what a tap on its notification opens. */
    static PendingIntent playerApp(MediaController m) {
        if (m.getSessionActivity() != null) return m.getSessionActivity();
        Notification n = musicNotification(m.getPackageName());
        return n == null ? null : n.contentIntent;
    }

    /** Cover from the player's notification, for players that don't put it in the session. */
    static Bitmap notificationCover(String pkg) {
        Notification n = musicNotification(pkg);
        if (n == null || n.getLargeIcon() == null) return null;
        try {
            Drawable d = n.getLargeIcon().loadDrawable(instance);
            if (d == null) return null;
            Bitmap b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 256, 256);
            d.draw(new Canvas(b));
            return b;
        } catch (RuntimeException e) {
            Log.w(TAG, "no cover from notification", e);
            return null;
        }
    }
}
