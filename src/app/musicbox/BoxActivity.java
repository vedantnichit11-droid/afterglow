package app.musicbox;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimationControlListener;
import android.view.WindowInsetsAnimationController;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Black screen with the music box. Shown over the lock screen. */
public class BoxActivity extends Activity implements BoxView.Controls {
    static final String EXTRA_PREVIEW = "preview";
    /** Before the energy saver slows things down. */
    private static final long SETTLE_AFTER_MS = 10_000;
    private static final long PAUSED_DARK_MS = 120_000;
    private static final long EACH_SONG_MS = 20_000;
    private static final long DIM_AFTER_MS = 10_000, QUIET_AFTER_MS = 6_000;

    private static BoxActivity current;

    /**
     * True if the box was up when the screen went off (its onStop can arrive before the screen-off
     * broadcast). A preview doesn't count: the real box should follow it.
     */
    static boolean wasShowing() {
        return current != null && !current.isFinishing() && !current.preview
                && (current.visible || current.screenWentOff);
    }

    /** True if the box went dark by itself after showing a song, so it may come back with the next one. */
    static boolean awaitsSong() {
        if (current != null && current.veiled) return current.veiledSongs;
        return current != null && current.resting && !current.pausedDark && !current.eyesShut
                && Prefs.offAfter(current) == Prefs.EACH_SONG;
    }

    /** Picked up while dark, before the screen went off. */
    static void lifted() {
        if (current != null && current.visible && current.resting) current.stir();
    }

    /** True once the box is open and drawn. */
    static boolean isReady(boolean drawnOrNot) {
        return current != null && !current.isFinishing() && (current.drawn || drawnOrNot);
    }

    /** True once the lock screen is in front, has the phone's bar, and the box's window is put away. */
    static boolean isBehindLockScreen() {
        return current != null && !current.barIsOurs && current.putAway;
    }

    /** Lets the box turn the screen on the next time it is brought to the front. */
    static void lightUp() {
        if (current == null) return;
        current.setTurnScreenOn(true);
        if (isBehindLockScreen()) current.waitForBar();
    }

    /**
     * A waking phone stays dark until the window in front has drawn, for a second at most. The lock screen takes
     * almost as long to leave, and then the bar is the box's again. So that is when the box draws.
     */
    private void waitForBar() {
        awaitsBar = true;
        askLast();
        if (Prefs.entrance(this) != Entrance.OFF) entrance.hold(Prefs.entrance(this));
        showOnCover();
    }

    /** Android drops the bar in the same round before a frame. Asked before that, the box would miss this frame. */
    private void askLast() {
        ViewTreeObserver frames = getWindow().getDecorView().getViewTreeObserver();
        frames.removeOnPreDrawListener(barFirst);
        frames.addOnPreDrawListener(barFirst);
    }

    /** The box comes out of the dark behind the lock screen, and is seen in front of it. */
    private void showOnCover() {
        if (!Cover.isBlack() || veiled) return;
        View all = getWindow().getDecorView();
        // Not before Android has its picture: that is what it waits for to light the screen.
        all.getViewTreeObserver().registerFrameCommitCallback(() -> handler.post(() -> {
            if (!Cover.isBlack() || veiled || !visible) return;
            if (entrance.isHeld()) entrance.play(Prefs.entrance(this));
            Cover.show(screen);
        }));
        all.invalidate();
    }

    private void enter() {
        if (entrance.isHeld() && !veiled && hasWindowFocus()) entrance.play(Prefs.entrance(this));
    }

    private final ViewTreeObserver.OnPreDrawListener barFirst = new ViewTreeObserver.OnPreDrawListener() {
        private long since;
        @Override public boolean onPreDraw() {
            long now = SystemClock.elapsedRealtime();
            if (since == 0) since = now;
            // From here on Android waits for the box itself. Any sooner, it may still count as gone.
            if (getWindow().getDecorView().getWindowVisibility() == View.VISIBLE) Spark.out();
            // Android has lit the screen by then anyway, and a phone that never gives the bar away still gets its box.
            boolean late = now - since > 1_200;
            if (!barsDropped && !late && !Cover.isUp()) return false;
            if (late) {
                Log.i("Afterglow", "the bar never came");
                entrance.end();
            }
            since = 0;
            awaitsBar = false;
            getWindow().getDecorView().getViewTreeObserver().removeOnPreDrawListener(this);
            return true;
        }
    };

    /** The same, but nothing can be seen yet. @param songs whether the next song may show it as well */
    static void lightUpBlack(boolean songs) {
        if (current == null) return;
        current.veiledSongs = songs;
        current.veil();
        lightUp();
    }

    /** Shows what is behind the black. */
    static void uncover() {
        if (current != null && current.resting) current.stir();
    }

    static void close() {
        if (current != null) current.dismiss();
    }

    /** From the cover, which lies over this and shows the same. */
    static void touch(MotionEvent e) {
        if (current != null && current.visible) current.dispatchTouchEvent(e);
    }

    /** It got ready for nothing. Unlike after {@link #close}, the phone goes on waiting to be picked up. */
    static void putAway() {
        if (current != null && !current.isFinishing()) current.finish();
    }

    static void unlocked() {
        if (current == null) return;
        current.openNow(); // may come before word that the lock screen is gone
        current.dismiss();
    }

    static void messagesChanged() {
        if (current == null || !current.visible || current.icons == null) return;
        // One message often comes as several changes in a row.
        current.handler.removeCallbacks(current.showMessages);
        current.handler.postDelayed(current.showMessages, 150);
    }

    static int boxWidth(Resources r) {
        return Math.min(Math.round(r.getDisplayMetrics().widthPixels * 0.78f),
                Math.round(360 * r.getDisplayMetrics().density));
    }

    static int clockTop(Resources r) { return Math.round(r.getDisplayMetrics().heightPixels * 0.07f); }

    /** Space under the column that holds the box and the charging text. */
    static int columnBottom(Resources r) { return Math.round(r.getDisplayMetrics().heightPixels * 0.09f); }

    /** Between the box and the charging text. */
    static final int CHARGING_GAP_DP = 32;
    /** Least space between the clock and the music. */
    static final int CLOCK_GAP_DP = 16;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private boolean preview, visible, screenWentOff;
    /** Gone dark by itself. */
    private boolean resting, swallow;
    /** What the moment asks for, of the brightness chosen in the settings; and what the room's light asks for. */
    private float share = 1, room = 1;
    private MediaController controller;
    /** The song whose lyrics are shown or being looked for. */
    private String lyricsOf;
    private MediaSessionManager sessionManager;
    private PowerManager.WakeLock pocket;
    private boolean resumed;

    /**
     * Blanks the screen in a pocket. Not before the box is seen: it starts the distance sensor anew, which then never
     * answers Lift.
     */
    private void guard() {
        if (pocket == null || preview || !resumed || pocket.isHeld() || MediaWatcher.isDawning()) return;
        if (!Car.isPhoneAsleep(this)) pocket.acquire();
    }

    /** With a car, the box may come to the front before its screen counts as on, which is too early to guard it. */
    static void screenCameOn() { if (current != null) current.guard(); }

    /** Whether a dark screen may only mean that something covers it. */
    static boolean isGuarding() { return current != null && current.pocket != null && current.pocket.isHeld(); }

    /** The music app or a message, waiting for the phone to be unlocked. */
    private PendingIntent opening;
    /** The message's notification, if it goes away once opened. */
    private String openingKey;

    /** Everything there is to see. */
    private View screen;
    private BoxView box;
    private LinearLayout column;
    private ClockView clock;
    /** Null while turned off. */
    private MessageIcons icons;
    private int driftX, driftY, iconsTop;
    private SnowView snow;
    /** How it charges, or the offer to save. */
    private TextView underBox;
    private View curtain;
    private Entrance entrance;
    private EyelidsView eyelids;
    private SideLine sideLine;
    /** Shut by hand: a new song doesn't open them. */
    private boolean eyesShut;
    /** Two fingers are on the screen, or one of them still is; where they began, and where and when they were last. */
    private boolean pulling;
    private float pullFrom, pullAt, pullSpeed;
    private long pullTime;
    private volatile boolean drawn;
    private boolean barsDropped;
    /** Android is done with bringing the box in. */
    private boolean arrived;
    /** Whether Android says that the phone's bar is this box's. While the lock screen is in front, it is the lock screen's. */
    private boolean barIsOurs;
    /** While the first picture is held back for it. */
    private boolean awaitsBar;
    /** Until Android has heard that the box stopped, it keeps its last picture, and wouldn't wait for a new one. */
    private boolean putAway;
    private final Runnable isPutAway = () -> putAway = true;
    /** The chosen brightness, see Prefs.level. Kept once the finger lets go. */
    private int level;
    private final SideSlide slide = new SideSlide(Resources.getSystem().getDisplayMetrics().density, new SideSlide.Target() {
        @Override public float value(boolean right) { return right ? volume() / (float) mostVolume() : level / 100f; }
        @Override public float set(boolean right, float to) {
            float now = right ? setVolume(to) : setLevel(to);
            sideLine.show(right, now);
            return now;
        }
        @Override public void ended(boolean right) {
            sideLine.hide();
            if (!right) Prefs.setLevel(BoxActivity.this, level);
        }
    });

    private long wentBackAt;
    private final Runnable startedOver = () -> {
        if (box.isBetweenSongs() && this.coming == null && box.isShowing(Song.of(controller).title)) box.startedOver();
    };

    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { showSong(false); }
        @Override public void onPlaybackStateChanged(PlaybackState s) {
            showState();
            if (s == null || !box.isBetweenSongs()) return;
            if (s.getState() != PlaybackState.STATE_PLAYING && MediaWatcher.isPlaying(s)) box.keepWaiting(); // still loading
            // Going back starts a song over that has played for a while. A new title may still follow, though.
            if (wentBackAt != 0 && s.getPosition() < 1_500 && s.getLastPositionUpdateTime() >= wentBackAt) {
                handler.removeCallbacks(startedOver);
                handler.postDelayed(startedOver, 350);
            }
        }
        @Override public void onSessionDestroyed() { pickSession(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged = list -> pickSession();

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { showBattery(i); }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            showProgress();
            if (!preview) LiveCount.tick(BoxActivity.this);
            // With the numbers hidden, the line finds its own way.
            handler.postDelayed(this, box.isQuiet() && !box.isFlipped() ? 10_000 : 1_000);
        }
    };

    /** Nothing may burn in, so everything wanders about. One pixel at a time, or it would look like a jolt. */
    private final Runnable drift = new Runnable() {
        @Override public void run() {
            if (driftX == toX && driftY == toY) {
                toX = dp(random.nextInt(13) - 6);
                toY = dp(random.nextInt(25) - 12);
            }
            driftX += Integer.signum(toX - driftX);
            driftY += Integer.signum(toY - driftY);
            for (View v : new View[]{column, clock}) {
                v.setTranslationX(driftX);
                v.setTranslationY(driftY);
            }
            placeIcons();
            snow.follow();
            handler.postDelayed(this, DRIFT_MS);
        }
    };
    private static final long DRIFT_MS = 5_000;
    private int toX, toY;

    /** Leaves only the song. A screen reader needs the buttons to stay. */
    private final Runnable hush = new Runnable() {
        @Override public void run() {
            if (getSystemService(AccessibilityManager.class).isTouchExplorationEnabled()) return;
            if (box.isTouched()) handler.postDelayed(this, QUIET_AFTER_MS);
            else box.setQuiet(true);
        }
    };

    /** Nobody has touched it for a while: the wave drifts, and the screen gets a little darker. */
    private final Runnable settle = () -> {
        if (!isSaving()) return;
        box.setSlow(true);
        box.setShaded(true);
        setBrightness(Math.min(share, 0.75f));
    };

    /** The box only ever gets darker than chosen, never brighter. */
    private final SensorEventListener light = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            float lux = e.values[0];
            // Once dark, it takes clearly more light to count as bright again, or it would flicker.
            float wanted = lux < (room < 0.5f ? 8 : 4) ? 0.45f : lux < (room < 1 ? 60 : 35) ? 0.7f : 1;
            if (wanted == nextRoom) return; // already so, or about to be
            handler.removeCallbacks(newRoom);
            nextRoom = wanted;
            if (wanted != room) handler.postDelayed(newRoom, 1_500); // a hand passing over it isn't a dark room
        }
        @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
    };
    private float nextRoom = 1;
    private final Runnable newRoom = () -> {
        room = isSaving() ? nextRoom : 1;
        setBrightness(share);
    };

    /** Someone rings, or a call starts: the call screen needs the place. */
    private final AudioManager.OnModeChangedListener calls = mode -> {
        if (mode != AudioManager.MODE_NORMAL && !preview) dismiss();
    };

    private final Runnable dim = () -> {
        setBrightness(0.35f);
        box.setCalm(true);
    };
    /**
     * An app can't switch the screen off, but a black picture lights nothing on this kind of screen.
     * With the keep-on flag gone, Android then switches it off after its usual timeout.
     */
    private final Runnable rest = new Runnable() {
        @Override public void run() {
            goDark();
            curtain.setAlpha(0);
            curtain.setVisibility(View.VISIBLE);
            curtain.animate().alpha(1).setDuration(800).withEndAction(() -> setBrightness(0));
        }
    };

    /**
     * Black still costs about half of what a lit box does, so after a while the screen goes off for real. A touch can
     * bring the box back until then. Between two songs nobody needs that for long.
     */
    private static final long OFF_SOON_MS = 4_000, OFF_LATER_MS = 60_000;
    private final Runnable switchOff = () -> { if (resting && !preview) setTimeout(3_000); };
    private boolean hurried;

    /** How long Android leaves the screen on without a touch. Its own lock screen does it this way; elsewhere nothing happens. */
    private void setTimeout(long ms) {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            WindowManager.LayoutParams.class.getField("userActivityTimeout").setLong(lp, ms);
            getWindow().setAttributes(lp);
            hurried = ms >= 0;
        } catch (ReflectiveOperationException e) {
            Log.i("Afterglow", "the screen goes off when Android wants");
        }
    }

    /** Whether a screen that was lit for nothing can be switched off again. */
    static boolean canSwitchOff() {
        try {
            WindowManager.LayoutParams.class.getField("userActivityTimeout");
            return true;
        } catch (NoSuchFieldException e) {
            return false;
        }
    }

    /** Lit up in advance: black, and off again very soon unless someone picks up the phone or touches it. */
    private boolean veiled, veiledSongs;
    private static final long VEILED_MS = 1_500;

    private void veil() {
        darken();
        veiled = true;
        curtain.animate().cancel();
        curtain.setAlpha(1);
        curtain.setVisibility(View.VISIBLE);
        setBrightness(0);
        handler.removeCallbacks(switchOff);
        setTimeout(VEILED_MS);
    }

    private void goDark() {
        darken();
        if (!preview) MediaWatcher.boxWentDark();
    }

    private void darken() {
        resting = true;
        handler.removeCallbacks(dim);
        handler.removeCallbacks(settle);
        handler.removeCallbacks(tick);
        box.setCalm(true);
        box.stopLyrics();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        handler.removeCallbacks(switchOff);
        handler.postDelayed(switchOff, Prefs.offAfter(this) == Prefs.EACH_SONG && !pausedDark && !eyesShut ? OFF_SOON_MS : OFF_LATER_MS);
    }

    /** Whoever is reading the lyrics isn't done yet. */
    private final Runnable restAfterSong = new Runnable() {
        @Override public void run() {
            if (box.isFlipped() || box.isTouched()) handler.postDelayed(this, EACH_SONG_MS);
            else if (!resting) rest.run();
        }
    };

    private final Runnable showMessages = () -> {
        List<MessageIcons.Message> list = MessageIcons.wanted(this) ? MediaWatcher.messages() : new ArrayList<>();
        if (list.isEmpty() && preview) list = MessageIcons.samples(this);
        String update = preview ? null : Updater.unheard(this);
        if (update != null) {
            PendingIntent settings = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            list.add(0, new MessageIcons.Message(getPackageName(), "Afterglow " + update + " is here", null,
                    getDrawable(R.drawable.ic_update), settings, false));
        }
        icons.show(list);
    };
    private final Runnable lookForUpdate = () -> Updater.lookQuietly(this);

    /** Paused and left alone: goes dark, and comes back with the music. */
    private boolean pausedDark;
    private final Runnable restPaused = () -> {
        if (!isSaving() || resting) return;
        pausedDark = true;
        rest.run();
    };

    /** Pictures a second. Only what follows a finger, or a new song, is fast enough to need more. */
    private static final float CALM_FRAMES = 60;
    private static final long LIVELY_MS = 2_000;
    private float frames;
    private final Runnable calmDown = () -> setFrames(CALM_FRAMES);

    private void setFrames(float wanted) {
        if (frames == wanted) return;
        frames = wanted;
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.preferredRefreshRate = wanted;
        getWindow().setAttributes(lp);
    }

    /** As many as the screen can, for a moment. */
    private void quicken() {
        handler.removeCallbacks(calmDown);
        handler.postDelayed(calmDown, LIVELY_MS);
        float most = CALM_FRAMES;
        if (getDisplay() != null) {
            Display.Mode now = getDisplay().getMode();
            for (Display.Mode m : getDisplay().getSupportedModes()) {
                if (m.getPhysicalWidth() == now.getPhysicalWidth()) most = Math.max(most, m.getRefreshRate());
            }
        }
        setFrames(Math.min(most, 120));
    }

    private final Runnable stopWaitingForCover = () -> showSong(true);

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        current = this;
        preview = getIntent().getBooleanExtra(EXTRA_PREVIEW, false);
        sessionManager = getSystemService(MediaSessionManager.class);

        level = Prefs.level(this);
        setBrightness(1);
        setFrames(CALM_FRAMES);
        screen = buildUi();
        setContentView(screen);
        hideBars();
        WindowInsetsController bars = getWindow().getInsetsController();
        if (bars != null) bars.addOnControllableInsetsChangedListener(this::barsChanged);
        getWindow().getDecorView().getViewTreeObserver().registerFrameCommitCallback(() -> drawn = true);
        // The screen was turned on again before we got here.
        if (!preview && !MediaWatcher.waiting) dismiss();

        PowerManager pm = getSystemService(PowerManager.class);
        if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            pocket = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "Afterglow:pocket");
            pocket.setReferenceCounted(false);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        screenWentOff = false;
        showBattery(registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
        if (MediaWatcher.hasAccess(this)) {
            sessionManager.addOnActiveSessionsChangedListener(sessionsChanged, MediaWatcher.component(this));
        }
        getSystemService(AudioManager.class).addOnModeChangedListener(getMainExecutor(), calls);
        nextRoom = room; // a change that was waiting is gone
        senseLight(isSaving());
        pickSession();
        if (icons != null) showMessages.run();
        // Once everything that moves has settled.
        if (!preview && Updater.isPossible(this)) handler.postDelayed(lookForUpdate, 6_000);
        LiveCount.begin();
        handler.post(tick);
        handler.postDelayed(drift, DRIFT_MS);
        if (!preview && MediaWatcher.isDawning()) veil();
        else stir();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        guard();
    }

    @Override protected void onPause() {
        resumed = false;
        if (pocket != null && pocket.isHeld()) pocket.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY);
        MediaWatcher.lookAgain();
        super.onPause();
    }

    @Override protected void onStop() {
        super.onStop();
        visible = false;
        handler.removeCallbacksAndMessages(null);
        barsDropped = arrived = false; // both come again with the light
        entrance.end();
        coming = null;
        setFrames(CALM_FRAMES);
        box.stopLyrics();
        unregisterReceiver(battery);
        getSystemService(AudioManager.class).removeOnModeChangedListener(calls);
        senseLight(false);
        sessionManager.removeOnActiveSessionsChangedListener(sessionsChanged);
        follow(null);
        if (isFinishing() || isChangingConfigurations()) return; // built again: closing this one would close the new one
        if (Car.isPhoneAsleep(this)) {
            screenWentOff = true; // MediaWatcher closes us
            return;
        }
        // Either left with a swipe, or a leftover stop from the phone falling asleep just before
        // we lit it. In the second case Android starts us again right away.
        // With a car, the screen may also go dark only after this. Until that is clear, the box counts as up.
        screenWentOff = Car.isConnected();
        handler.postDelayed(() -> {
            if (visible || Car.isPhoneAsleep(this)) return;
            screenWentOff = false;
            // Behind the unlock screen, the box waits to see how that ends.
            if (opening == null) dismiss();
        }, 700);
    }

    @Override protected void onDestroy() {
        if (current == this) current = null;
        super.onDestroy();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) return;
        hideBars();
        if (!preview) MediaWatcher.boxIsSeen(this);
        enter();
    }

    /** The first touch after going dark only brings the box back, so it can't skip a song by accident. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        quicken();
        snow.follow(); // it falls off what is touched
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            entrance.end();
            pulling = false;
            swallow = resting;
            opening = null; // back on the box, so the phone wasn't unlocked
            openingKey = null;
        }
        if (swallow) {
            if (resting) stir();
            return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            Rect place = placeOfBox();
            float x = e.getX() - place.left, y = e.getY() - place.top;
            missedBy = box.missedBy(x, y);
            if (offering && missedBy > dp(20)) missedBy = 0; // the offer to save begins there
            nearButtons = box.isNearButtons(x, y);
        }
        e.offsetLocation(0, -missedBy);
        if (!pulling && e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN && e.getPointerCount() == 2 && !resting) {
            if (slide.isSliding()) slide.end();
            else cancelTouch(e);
            pulling = true;
            pullFrom = pullAt = middle(e);
            pullTime = e.getEventTime();
            pullSpeed = 0;
            return true;
        }
        if (!pulling) return slides(e) || super.dispatchTouchEvent(e);
        pull(e);
        return true;
    }

    /** The first finger may have begun a tap or a swipe on something. */
    private void cancelTouch(MotionEvent e) {
        MotionEvent cancel = MotionEvent.obtain(e);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
    }

    /** Of the touch that is going on. */
    private float missedBy;
    private boolean nearButtons;

    private Rect placeOfBox() {
        Rect place = new Rect(driftX, driftY, 0, 0);
        ((ViewGroup) getWindow().getDecorView()).offsetDescendantRectToMyCoords(box, place);
        return place;
    }

    private boolean slides(MotionEvent e) {
        View all = getWindow().getDecorView();
        boolean already = slide.isSliding();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                Rect place = placeOfBox();
                slide.down(e, all.getHeight(), box.isFreeAt(e.getX() - place.left, e.getY() - place.top));
            }
            case MotionEvent.ACTION_MOVE -> {
                if (!slide.move(e, all.getWidth(), all.getHeight())) return false;
                if (!already) cancelTouch(e);
                return true;
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> slide.end();
            default -> {}
        }
        return already;
    }

    private float setLevel(float to) {
        int was = level;
        level = Math.round(to * 100);
        if (level == was) return to;
        if ((level - Prefs.STANDARD) * (was - Prefs.STANDARD) <= 0 && was != Prefs.STANDARD) tickle();
        setBrightness(1);
        return to;
    }

    // ---- volume ----

    /** Music on a speaker or TV elsewhere has a volume of its own. */
    private MediaController.PlaybackInfo elsewhere() {
        MediaController.PlaybackInfo i = controller == null ? null : controller.getPlaybackInfo();
        return i != null && i.getPlaybackType() == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE && i.getMaxVolume() > 0 ? i : null;
    }

    private int volumeSet;

    private int volume() {
        MediaController.PlaybackInfo i = elsewhere();
        volumeSet = i != null ? i.getCurrentVolume()
                : getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_MUSIC);
        return volumeSet;
    }

    private int mostVolume() {
        MediaController.PlaybackInfo i = elsewhere();
        return i != null ? i.getMaxVolume()
                : Math.max(1, getSystemService(AudioManager.class).getStreamMaxVolume(AudioManager.STREAM_MUSIC));
    }

    private float setVolume(float to) {
        int most = mostVolume(), step = Math.round(to * most);
        if (step == volumeSet) return to;
        if (elsewhere() != null) {
            controller.setVolumeTo(step, 0);
        } else {
            AudioManager sound = getSystemService(AudioManager.class);
            try {
                sound.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0);
            } catch (SecurityException e) {
                Log.w("Afterglow", "the volume can't be changed now", e);
            }
            // Android may stop it where it gets too loud for headphones.
            int now = sound.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (now != step) {
                volumeSet = now;
                return now / (float) most;
            }
        }
        volumeSet = step;
        tickle();
        return to;
    }

    private void tickle() { getWindow().getDecorView().performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); }

    private static float middle(MotionEvent e) { return (e.getY(0) + e.getY(1)) / 2; }

    /** Two fingers down the screen pull the eyelids shut. */
    private void pull(MotionEvent e) {
        if (pullFrom < 0) return; // decided: waits for the last finger to go
        float way = getWindow().getDecorView().getHeight() * 0.4f;
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && e.getPointerCount() >= 2) {
            float y = middle(e);
            long ms = e.getEventTime() - pullTime;
            if (ms > 0) pullSpeed = 0.6f * (y - pullAt) / ms + 0.4f * pullSpeed;
            pullAt = y;
            pullTime = e.getEventTime();
            eyelids.setShut(0.9f * (y - pullFrom) / way); // the rest of the way is theirs
        } else if (e.getActionMasked() == MotionEvent.ACTION_POINTER_UP || e.getActionMasked() == MotionEvent.ACTION_UP
                || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            float went = (pullAt - pullFrom) / way;
            boolean flung = pullSpeed > 0.5f * getResources().getDisplayMetrics().density && went > 0.1f;
            boolean shut = e.getActionMasked() != MotionEvent.ACTION_CANCEL && (went > 0.45f || flung) && pullSpeed > -0.2f;
            pullFrom = -1;
            if (shut) shutEyes();
            else eyelids.moveTo(0, () -> {});
        }
    }

    private void shutEyes() {
        for (Runnable r : new Runnable[]{hush, rest, restAfterSong, restPaused}) handler.removeCallbacks(r);
        eyesShut = true;
        pausedDark = false;
        goDark();
        eyelids.moveTo(1, () -> {
            if (preview) dismiss();
            else setBrightness(0);
        });
    }

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        if (!eyesShut) stir(); // the volume buttons work with the eyes shut
    }

    private void dismiss() {
        if (!preview) MediaWatcher.boxIsNotDark();
        if (!preview) Cover.drop();
        if (!isFinishing()) finish();
    }

    /**
     * If the phone was unlocked just before, Android brings the box in growing, with the lock screen's wallpaper
     * around it, although it was asked not to. So the cover waits for that as well as for the bars.
     */
    private void dropCover() {
        if (!barsDropped || !arrived || !Cover.isUp()) return;
        Cover.leave();
        View all = getWindow().getDecorView();
        all.getViewTreeObserver().registerFrameCommitCallback(() -> handler.post(Cover::drop));
        all.invalidate();
    }

    @Override public void onEnterAnimationComplete() {
        super.onEnterAnimationComplete();
        arrived = true;
        Log.i("Afterglow", "box arrived");
        if (!preview) Cover.handOver();
        dropCover();
    }

    private void hideBars() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c == null) return;
        c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.hide(WindowInsets.Type.systemBars());
    }

    private void barsChanged(WindowInsetsController c, int types) {
        barIsOurs = (types & WindowInsets.Type.statusBars()) != 0;
        Log.i("Afterglow", barIsOurs ? "the bar is ours" : "the bar is the lock screen's");
        if (!barIsOurs) barsDropped = false;
        dropBars(c, types);
        if (awaitsBar) askLast();
    }

    /**
     * Android only lets go of its bars once the screen is on, and then fades them out on top of the box.
     * Whoever takes over that fading can end it at once.
     */
    private void dropBars(WindowInsetsController c, int types) {
        int bars = types & WindowInsets.Type.systemBars();
        if (bars == 0 || barsDropped) return;
        WindowInsetsAnimationControlListener end = new WindowInsetsAnimationControlListener() {
            @Override public void onReady(WindowInsetsAnimationController c, int which) { c.finish(false); }
            @Override public void onFinished(WindowInsetsAnimationController c) {
                barsDropped = true; // later they only come when they are swiped in
                Log.i("Afterglow", "bars dropped");
                dropCover();
            }
            /** The first time it is often too early. Android then says once more that it can be done. In here it takes no other wish. */
            @Override public void onCancelled(WindowInsetsAnimationController all) { handler.post(BoxActivity.this::hideBars); }
        };
        try {
            c.controlWindowInsetsAnimation(bars, 0, null, null, end);
        } catch (IllegalStateException e) { // it is just doing something else with them: then they fade
            Log.w("Afterglow", "bars not dropped", e);
        }
    }

    /** On opening and on every touch: full brightness, and the timers start over. */
    void stir() {
        handler.removeCallbacks(dim);
        handler.removeCallbacks(rest);
        handler.removeCallbacks(hush);
        handler.postDelayed(hush, QUIET_AFTER_MS);
        handler.removeCallbacks(restPaused);
        box.setScrolling(true);
        if (resting) {
            resting = veiled = false;
            handler.removeCallbacks(switchOff);
            if (hurried) setTimeout(-1);
            pausedDark = false;
            if (!preview) MediaWatcher.boxIsBack();
            enter();
            showOnCover();
            guard();
            if (eyesShut) eyelids.moveTo(0, () -> {});
            eyesShut = false;
            box.setQuiet(false);
            curtain.animate().cancel();
            curtain.setVisibility(View.GONE);
            handler.removeCallbacks(tick);
            handler.post(tick);
            showState();
            // Without a touch, Android would still switch off when the last one is long enough ago.
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            handler.postDelayed(this::showState, 1_000);
        }
        setBrightness(1);
        box.setCalm(false);
        liven();
        if (!preview && controller != null && !MediaWatcher.isPlaying(controller.getPlaybackState())) {
            handler.postDelayed(restPaused, PAUSED_DARK_MS);
        }
        if (Prefs.is(this, Prefs.DIM)) handler.postDelayed(dim, DIM_AFTER_MS);
        int minutes = Prefs.offAfter(this);
        if (minutes > 0 && !preview) handler.postDelayed(rest, minutes * 60_000L);
        handler.removeCallbacks(restAfterSong);
        if (minutes == Prefs.EACH_SONG && !preview) handler.postDelayed(restAfterSong, EACH_SONG_MS);
    }

    /** Full speed for a moment, after a touch or with a new song. */
    private void liven() {
        handler.removeCallbacks(settle);
        box.setSlow(false);
        box.setShaded(false);
        handler.postDelayed(settle, SETTLE_AFTER_MS);
    }

    /** The phone's own battery saver asks for the same. */
    private boolean isSaving() {
        return Prefs.is(this, Prefs.SAVER) || Prefs.is(this, Prefs.SAVE_NOW) || low && Prefs.is(this, Prefs.LOW_SAVER)
                || getSystemService(PowerManager.class).isPowerSaveMode();
    }

    /** Nearly empty and not charging. */
    private static final int LOW_PERCENT = 10;
    private boolean low, sensing;

    private void setLow(boolean now) {
        if (now == low) return;
        boolean before = isSaving();
        low = now;
        followSaving(before);
    }

    private void followSaving(boolean before) {
        if (isSaving() == before) return;
        Log.i("Afterglow", before ? "no need to save any more" : "saving battery");
        if (!visible) return;
        senseLight(isSaving());
        if (!isSaving()) nextRoom = room = 1;
        setBrightness(share);
        if (!resting) liven(); // slows down again by itself if it should
    }

    /** How bright the room is only matters for saving. */
    private void senseLight(boolean on) {
        SensorManager sensors = getSystemService(SensorManager.class);
        Sensor s = sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
        if (s == null || on == sensing) return;
        sensing = on;
        handler.removeCallbacks(newRoom);
        if (on) sensors.registerListener(light, s, SensorManager.SENSOR_DELAY_NORMAL, 1_000_000, handler);
        else sensors.unregisterListener(light);
    }

    private void setBrightness(float share) {
        this.share = share;
        float wanted = Math.max(0.01f, Prefs.brightness(level) * share * (isSaving() ? room : 1));
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (!preview) Cover.setBrightness(wanted);
        if (lp.screenBrightness == wanted) return;
        lp.screenBrightness = wanted;
        getWindow().setAttributes(lp);
    }

    // ---- buttons ----

    @Override public void previous() {
        wentBackAt = SystemClock.elapsedRealtime();
        if (controller != null) controller.getTransportControls().skipToPrevious();
    }

    @Override public void playOrPause() {
        if (controller == null) return;
        if (MediaWatcher.isPlaying(controller.getPlaybackState())) controller.getTransportControls().pause();
        else controller.getTransportControls().play();
    }

    @Override public void next() {
        wentBackAt = 0;
        if (controller != null) controller.getTransportControls().skipToNext();
    }

    @Override public void seek(float to) {
        if (controller != null) controller.getTransportControls().seekTo((long) (to * length()));
    }

    @Override public void quieted(boolean quiet) {
        BoxView.fade(underBox, !quiet);
        if (quiet) return;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override public boolean openPlayer() {
        PendingIntent app = controller == null ? null : MediaWatcher.playerApp(controller);
        if (app == null) return false;
        open(app, null);
        return true;
    }

    private void openMessage(MessageIcons.Message m) {
        if (m.open != null) open(m.open, m.clears ? m.key : null);
        else if (!preview) dismiss(); // nothing to open: the lock screen has the rest
    }

    /** Asks to unlock the phone first. */
    private void open(PendingIntent app, String key) {
        opening = app;
        openingKey = key;
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (!km.isKeyguardLocked()) {
            openNow();
            return;
        }
        km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { openNow(); }
            @Override public void onDismissCancelled() { stayHere(); }
            @Override public void onDismissError() { stayHere(); }
        });
    }

    private void stayHere() {
        opening = null;
        openingKey = null;
        // Android brings the box back by itself; if it doesn't, it isn't wanted any more.
        handler.postDelayed(() -> {
            if (!visible && !Car.isPhoneAsleep(this)) dismiss();
        }, 700);
    }

    @SuppressWarnings("deprecation") // the only mode Android 14 and 15 know
    private void openNow() {
        PendingIntent app = opening;
        String key = openingKey;
        opening = null;
        openingKey = null;
        if (app == null) return;
        ActivityOptions o = ActivityOptions.makeBasic();
        if (Build.VERSION.SDK_INT >= 36) {
            o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
        } else if (Build.VERSION.SDK_INT >= 34) {
            o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        }
        try {
            app.send(this, 0, null, null, null, null, o.toBundle());
            if (key != null) MediaWatcher.clear(key);
        } catch (PendingIntent.CanceledException e) {
            Log.w("Afterglow", "it can't be opened any more", e);
        }
    }

    @Override public void colored(Scheme s) {
        if (sideLine != null) sideLine.setColor(s.bright);
        if (clock == null || !Prefs.is(this, Prefs.TINT)) return;
        clock.setColor(s.bright);
        if (icons != null) icons.setColor(s.bright);
    }

    @Override public void turning() { findLyrics(Song.of(controller)); }

    @Override public void flipped(boolean toLyrics) {
        if (toLyrics) findLyrics(Song.of(controller));
        else box.stopLyrics();
        showState(); // reading keeps the screen on
    }

    /** Asks only once the cover turns over to the lyrics, so songs nobody turns over are never sent anywhere. */
    private void findLyrics(Song song) {
        String key = song.key();
        if (!key.equals(lyricsOf)) {
            lyricsOf = key;
            box.showLyrics(Lyrics.message(Lyrics.FINDING));
            Lyrics.find(this, song, found -> {
                if (!key.equals(lyricsOf) || isFinishing()) return;
                box.showLyrics(found);
                if (found.failed) lyricsOf = null; // try again on the next turn
            }, better -> {
                if (key.equals(lyricsOf) && !isFinishing()) box.improveLyrics(better);
            });
        }
        showProgress();
    }

    // ---- what's playing ----

    private void pickSession() {
        MediaController playing = MediaWatcher.playing(this);
        if (playing != null) {
            follow(playing);
        } else {
            // Stay on the paused player as long as it exists, so play still works.
            boolean alive = false;
            for (MediaController m : MediaWatcher.sessions(this)) alive |= isCurrent(m);
            if (!alive) follow(MediaWatcher.current(this));
        }
        if (controller == null && !preview) {
            dismiss();
            return;
        }
        showSong(false);
        showState();
    }

    private boolean isCurrent(MediaController m) {
        return controller != null && m.getSessionToken().equals(controller.getSessionToken());
    }

    private void follow(MediaController m) {
        if (m != null && isCurrent(m)) return;
        if (controller != null) controller.unregisterCallback(mediaCallback);
        controller = m;
        if (m != null) m.registerCallback(mediaCallback, handler);
    }

    /** The song that is being got ready, and whether there was news about it meanwhile. */
    private Song coming;
    private boolean news;

    private void showSong(boolean ready) {
        Song song = Song.of(controller);
        if (coming != null && song.title != null && song.title.equals(coming.title) && song.coverIsSure == coming.coverIsSure) {
            news = true;
            return;
        }
        if (song.title != null && !box.isShowing(song.title)) box.keepWaiting();
        // After a skip, players send the new title first and its cover a moment later. Keep the last
        // song up until both are here, so the box changes once instead of flickering.
        if (!ready && controller != null && box.isPainted() && box.hasCover() && !song.coverIsSure) {
            if (!box.isShowing(song.title) && !handler.hasCallbacks(stopWaitingForCover)) {
                handler.postDelayed(stopWaitingForCover, 1_000);
            }
            return;
        }
        handler.removeCallbacks(stopWaitingForCover);
        if (box.isPainted() && !box.isShowing(song.title)) {
            // Dark, but the screen isn't off yet.
            if (awaitsSong()) stir();
            if (!resting) {
                if (isSaving()) box.setScrolling(false);
                liven();
                if (handler.hasCallbacks(restAfterSong)) {
                    handler.removeCallbacks(restAfterSong);
                    handler.postDelayed(restAfterSong, EACH_SONG_MS);
                }
            }
        }
        if (box.isPainted() && !box.isShowing(song.title)) quicken();
        boolean sample = controller == null;
        coming = song;
        news = false;
        Runnable show = () -> {
            if (coming != song) return; // another one was faster
            coming = null;
            box.show(song, sample);
            if (box.isFlipped()) findLyrics(song);
            showProgress();
            if (news) showSong(true);
        };
        box.prepare(song, () -> {
            if (handler.getLooper().isCurrentThread()) show.run();
            else handler.post(show);
        });
    }

    private void showState() {
        PlaybackState s = controller == null ? null : controller.getPlaybackState();
        boolean playing = MediaWatcher.isPlaying(s);
        box.setPlaying(playing || controller == null);
        box.setSeekable(s != null && (s.getActions() & PlaybackState.ACTION_SEEK_TO) != 0 && length() > 0);
        // When paused, the box stays up until the phone's own screen timeout.
        if (playing && !resting && holdsScreen()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (playing) {
            handler.removeCallbacks(restPaused);
            if (resting && pausedDark) stir();
        } else if (!resting && !preview && !handler.hasCallbacks(restPaused)) {
            handler.postDelayed(restPaused, PAUSED_DARK_MS);
        }
        showProgress();
    }

    /**
     * Letting go of the screen starts Android's whole timeout, so with a look at each song the box doesn't hold it
     * at all, unless the timeout would cut that look short or someone is reading the lyrics.
     */
    private boolean holdsScreen() {
        return preview || Prefs.offAfter(this) != Prefs.EACH_SONG || box.isFlipped()
                || Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 30_000)
                        < EACH_SONG_MS + 2_000;
    }

    private long length() {
        MediaMetadata m = controller == null ? null : controller.getMetadata();
        return m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
    }

    private void showProgress() {
        if (controller == null) {
            box.setTime(preview ? 84_000 : 0, preview ? 210_000 : 0, 0);
            return;
        }
        PlaybackState s = controller.getPlaybackState();
        long length = length();
        if (s == null || length <= 0) {
            box.setTime(0, 0, 0);
            return;
        }
        long at = s.getPosition();
        float speed = s.getState() == PlaybackState.STATE_PLAYING ? s.getPlaybackSpeed() : 0;
        if (speed != 0) {
            at += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * speed);
        }
        box.setTime(at, length, speed);
    }

    private void showBattery(Intent i) {
        if (i == null) return;
        boolean plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
        int scale = Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        int percent = Math.round(100f * level / scale);
        setLow(!plugged && percent < LOW_PERCENT);
        if (plugged || percent >= OFFER_PERCENT) {
            offering = false;
            handler.removeCallbacks(offered);
            boolean before = isSaving(), saved = Prefs.is(this, Prefs.SAVE_NOW);
            Prefs.charged(this);
            if (saved) followChoice(before);
        } else if (!offering && !preview && !Prefs.is(this, Prefs.OFFERED) && Prefs.offAfter(this) != Prefs.EACH_SONG) {
            offering = true;
        }
        if (offering && !handler.hasCallbacks(offered)) handler.postDelayed(offered, OFFERED_MS);
        this.percent = percent;
        underBox.setText(offering ? offer() : percent >= 100 ? "Fully charged" : "Charging at " + percent + "%");
        underBox.setCompoundDrawablesRelative(offering ? leaf : null, null, null, null);
        underBox.setClickable(offering);
        underBox.setVisibility(offering || plugged ? View.VISIBLE : View.INVISIBLE);
    }

    // ---- the offer to save, once between two charges ----

    private static final int OFFER_PERCENT = 30;
    private static final long OFFERED_MS = 4_000;
    private boolean offering;
    private int percent;
    private Drawable leaf;
    /** Seen for long enough. It stays while this box does. */
    private final Runnable offered = () -> Prefs.set(this, Prefs.OFFERED, true);

    private String offer() {
        return Prefs.is(this, Prefs.SAVE_NOW) ? "Saving until you charge" : percent + "% \u00b7 Tap to save battery";
    }

    /** Each song for a moment, then dark, and everything slower. A second tap takes it back. */
    private void saveOrNot() {
        if (!offering) return;
        if (box.isQuiet()) { // it can't be seen, so it can't be meant
            box.setQuiet(false);
            return;
        }
        boolean before = isSaving();
        Prefs.set(this, Prefs.SAVE_NOW, !Prefs.is(this, Prefs.SAVE_NOW));
        Prefs.set(this, Prefs.OFFERED, true);
        underBox.setText(offer());
        tickle();
        followChoice(before);
    }

    /** The screen timers go by the new choice. */
    private void followChoice(boolean before) {
        followSaving(before);
        if (!visible || resting) return;
        stir();
        showState();
    }

    // ---- looks ----

    private View buildUi() {
        FrameLayout root = new FrameLayout(this) {
            @Override protected void dispatchDraw(Canvas c) { if (!Cover.hides(this)) super.dispatchDraw(c); }

            @Override protected void onWindowVisibilityChanged(int now) {
                super.onWindowVisibilityChanged(now);
                putAway = false;
                handler.removeCallbacks(isPutAway);
                // What tells Android is next in line, and takes it about 4 ms.
                if (now != VISIBLE) handler.postDelayed(isPutAway, 8);
            }
        };
        root.setBackgroundColor(Color.BLACK);
        root.setDefaultFocusHighlightEnabled(false); // with a keyboard, it would make all of the black grey
        root.setContentDescription("Close Afterglow");
        root.setOnClickListener(v -> { if (!nearButtons) dismiss(); });

        box = new BoxView(this, Prefs.style(this), Prefs.is(this, Prefs.HALO), this);
        if (Prefs.is(this, Prefs.LYRICS)) box.allowLyrics();
        snow = new SnowView(this, Prefs.is(this, Prefs.ANIMATION));
        box.setSnow(snow);
        root.addView(snow, new FrameLayout.LayoutParams(-1, -1)); // behind everything

        underBox = new TextView(this);
        underBox.setTextSize(14);
        underBox.setTypeface(Fonts.text(this, Fonts.MEDIUM));
        underBox.setTextColor(0xFFAEA9B1);
        underBox.setGravity(Gravity.CENTER);

        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(box, new LinearLayout.LayoutParams(-1, -2));
        underBox.setCompoundDrawablePadding(dp(6));
        int around = dp(14); // easier to hit, without taking more room
        underBox.setPadding(around, around, around, around);
        underBox.setOnClickListener(v -> saveOrNot());
        underBox.setClickable(false);
        leaf = getDrawable(R.drawable.ic_leaf);
        leaf.setBounds(0, 0, dp(14), dp(14)); // not taller than the text, or the cover would move
        leaf.setTint(0xFFAEA9B1);
        LinearLayout.LayoutParams chargingLp = new LinearLayout.LayoutParams(-2, -2);
        chargingLp.gravity = Gravity.CENTER_HORIZONTAL;
        chargingLp.topMargin = dp(CHARGING_GAP_DP) - around;
        chargingLp.bottomMargin = -around;
        column.addView(underBox, chargingLp);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                boxWidth(getResources()), -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = columnBottom(getResources());
        root.addView(column, lp);

        // The halo is wider than the box.
        root.setClipChildren(false);
        column.setClipChildren(false);

        clock = new ClockView(this, Prefs.face(this), Prefs.style(this) == BoxView.COVER);
        clock.setVisibility(Prefs.is(this, Prefs.CLOCK) ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams clockLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        clockLp.topMargin = clockTop(getResources());
        root.addView(clock, root.indexOfChild(column), clockLp); // a hat may cover a bit of it
        if (MessageIcons.wanted(this) || !preview && Updater.unheard(this) != null) {
            // On its own, so an icon coming or going moves nothing else.
            icons = new MessageIcons(this, this::openMessage);
            FrameLayout.LayoutParams iconsLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
            iconsLp.topMargin = clockTop(getResources());
            root.addView(icons, iconsLp);
        }
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            float scale = clock.fit(column.getTop() - clock.getTop() - dp(CLOCK_GAP_DP)
                    - (icons == null ? 0 : dp(MessageIcons.SPACE_DP)));
            clock.setPivotX(clock.getWidth() / 2f);
            clock.setPivotY(0);
            clock.setScaleX(scale);
            clock.setScaleY(scale);
            iconsTop = clock.getVisibility() == View.GONE ? 0 : Math.round(clock.getHeight() * scale) + dp(MessageIcons.OFFSET_DP);
            placeIcons();
        });

        sideLine = new SideLine(this, (getResources().getDisplayMetrics().widthPixels - boxWidth(getResources())) / 4f);
        root.addView(snow.glass, new FrameLayout.LayoutParams(-1, -1));
        root.addView(sideLine, new FrameLayout.LayoutParams(-1, -1));
        entrance = new Entrance(this, box, clock, icons, underBox);
        root.addView(entrance.dark, new FrameLayout.LayoutParams(-1, -1));
        curtain = new View(this);
        curtain.setBackgroundColor(Color.BLACK);
        curtain.setVisibility(View.GONE);
        root.addView(curtain, new FrameLayout.LayoutParams(-1, -1));
        eyelids = new EyelidsView(this);
        root.addView(eyelids, new FrameLayout.LayoutParams(-1, -1));
        return root;
    }

    private void placeIcons() {
        if (icons == null) return;
        icons.setTranslationX(driftX);
        icons.setTranslationY(driftY + iconsTop);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
