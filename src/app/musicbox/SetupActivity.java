package app.musicbox;

import android.Manifest;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/** The first start: one permission after the other, and what each is for. */
public class SetupActivity extends Activity {
    static final String EXTRA_STEP = "step";
    private static final String AWAY = "away";
    static final int START = 0, SONG = 1, ON_TOP = 2, AWAKE = 3, INSTANT = 4, INSTANT_ON = 5, DONE = 6,
            BLOCKED = 7, UPDATES = 9, NOTIFY = 10;
    /** Long enough to see the switch turn on before the next step comes. */
    private static final long SEEN_MS = 650;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable next = this::next;
    private boolean catchesBack;
    private final OnBackInvokedCallback back = this::back;
    private Ui ui;
    private FrameLayout frame;
    private M3Switch light;
    private int step, first;
    /** Whether this step was still to be allowed when it came up. */
    private boolean missing;
    /** They are on Android's page for it now, or were there and it is still off: then it may be blocked. */
    private boolean away, tried;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(ui.surface));
        frame = new FrameLayout(this);
        frame.setFitsSystemWindows(true);
        setContentView(frame);
        WindowInsetsController system = getWindow().getInsetsController();
        int bright = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        if (system != null) system.setSystemBarsAppearance(ui.dark ? 0 : bright, bright);
        ui.colorBars(getWindow());
        away = state != null && state.getBoolean(AWAY);
        first = getIntent().getIntExtra(EXTRA_STEP, START);
        show(state == null ? first : state.getInt(EXTRA_STEP), false);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(EXTRA_STEP, step);
        state.putBoolean(AWAY, away);
    }

    @Override protected void onResume() {
        super.onResume();
        look();
        if (!away) return;
        away = false;
        tried = missing;
        // Android only offers to unblock it once it has refused, so this can't come any sooner.
        if (missing && step == SONG && Allow.mayBeBlocked(this)) show(BLOCKED, true);
    }

    /** Android's question about staying awake is a window on top of this one. */
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) look();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** A no is an answer too. */
    @Override public void onRequestPermissionsResult(int asked, String[] what, int[] answers) {
        super.onRequestPermissionsResult(asked, what, answers);
        if (step == NOTIFY && missing && answers.length > 0 && !Allow.notifies(this)) next();
    }

    private boolean isAllowed() {
        return step == SONG || step == BLOCKED ? Allow.seesSongs(this) : step == ON_TOP ? Allow.opensByItself(this)
                : step == AWAKE ? Allow.staysAwake(this)
                : step == INSTANT || step == INSTANT_ON ? Allow.opensInstantly(this)
                : step == NOTIFY ? Allow.notifies(this) : step == UPDATES && Allow.installsUpdates(this);
    }

    /** Back from Android's page, perhaps with a yes. */
    private void look() {
        if (!missing || !isAllowed()) return;
        missing = false;
        if (light != null) light.setChecked(true);
        handler.removeCallbacks(next);
        handler.postDelayed(next, light != null ? SEEN_MS : 0);
    }

    private void next() {
        boolean instant = step == INSTANT || step == INSTANT_ON;
        boolean news = Allow.mayNotify(this) && !Allow.notifies(this), update = first == INSTANT || first == NOTIFY;
        if (step == DONE || step == UPDATES || update && (step == NOTIFY || !news || Prefs.is(this, Prefs.NOTIFY_ASKED))) {
            finish();
            return;
        }
        tried = false;
        int to = step == BLOCKED ? ON_TOP : instant ? NOTIFY : step == NOTIFY ? DONE : step + 1;
        // Only what is still missing.
        if (to == SONG && Allow.seesSongs(this)) to++;
        if (to == ON_TOP && Allow.opensByItself(this)) to++;
        if (to == AWAKE && Allow.staysAwake(this)) to++;
        if (to == INSTANT && (!Allow.mayOpenInstantly(this) || Allow.opensInstantly(this))) to = NOTIFY;
        if (to == NOTIFY && !news) to = DONE;
        show(to, true);
    }

    private void back() {
        show(step == BLOCKED ? SONG : step == DONE && Allow.mayNotify(this) ? NOTIFY
                : step == DONE || step == NOTIFY ? Allow.mayOpenInstantly(this) ? INSTANT : AWAKE : step - 1, false);
    }

    private void show(int which, boolean moves) {
        handler.removeCallbacks(next);
        step = which;
        missing = !isAllowed();
        light = null;
        if (step == INSTANT) Prefs.set(this, Prefs.INSTANT_ASKED, true);
        if (step == NOTIFY) Prefs.set(this, Prefs.NOTIFY_ASKED, true);
        View page = page();
        View old = frame.getChildAt(0);
        frame.removeAllViews();
        frame.addView(page, new FrameLayout.LayoutParams(-1, -1));
        if (old != null) {
            page.setAlpha(0);
            page.setTranslationX(dp(moves ? 32 : -32));
            page.animate().alpha(1).translationX(0).setDuration(300).setInterpolator(Motion.SOFT);
        }
        boolean catches = step != first;
        if (catches != catchesBack) {
            catchesBack = catches;
            if (catches) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
            else getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        }
    }

    // ---- the pages ----

    private View page() {
        LinearLayout col = new LinearLayout(this), bar = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24), dp(40), dp(24), dp(16));
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(24), dp(20));
        switch (step) {
            case START:
                head(col, 0, "Set up Afterglow", "Android will ask you to allow a few things.");
                row(col, R.drawable.ic_bell, "Notification access", "To see what's playing", 24);
                row(col, R.drawable.ic_layers, "Appear on top", "To show it when the screen turns off", 8);
                row(col, R.drawable.ic_power, "Stay awake", "So it opens every time", 8);
                buttons(bar, null, null, "Start", this::next);
                break;
            case SONG:
                head(col, R.drawable.ic_bell, "See what's playing",
                        "Afterglow gets the song from your music app's notification. It doesn't read your messages.");
                turnOn(col, bar, "Afterglow", BLOCKED, () -> Allow.toSeeSongs(this));
                break;
            case BLOCKED:
                head(col, R.drawable.ic_help, "Can't turn it on?", "Android blocks this at first for apps from outside the Play Store.");
                line(col, "1.  Open App info", 24);
                line(col, "2.  Tap \u22ee at the top", 12);
                line(col, "3.  Tap Allow restricted settings", 12);
                line(col, "4.  Come back and turn it on", 12);
                TextView gone = text("Not there? Try to turn it on once more, then look again.", 14, Fonts.REGULAR, ui.quiet);
                add(col, gone, 24);
                buttons(bar, "Back", this::back, "App info", () -> {
                    Allow.appInfo(this);
                    show(SONG, false); // that is where to go on afterwards
                });
                break;
            case ON_TOP:
                head(col, R.drawable.ic_layers, "Show it on the lock screen", "This lets your music appear when you turn the screen off.");
                toggle(col, "Afterglow", () -> Allow.toOpenByItself(this));
                buttons(bar, "Back", this::back, open(), go(() -> Allow.toOpenByItself(this)));
                break;
            case AWAKE:
                head(col, R.drawable.ic_power, "Let it stay awake", "Your phone may put Afterglow to sleep. "
                        + "Then it doesn't open when the screen turns off or you pick up the phone.");
                buttons(bar, missing ? "Skip" : "Back", missing ? () -> {
                    Prefs.set(this, Prefs.AWAKE_SKIPPED, true);
                    next();
                } : this::back, missing ? "Allow" : "Next", go(() -> Allow.toStayAwake(this)));
                break;
            case INSTANT:
                head(col, R.drawable.ic_layers, "Open faster?", "With Instant open, your music comes up sooner, and the lock screen never flashes first.");
                row(col, R.drawable.ic_layers, "It replaces your assistant", "Google or Gemini won't open with the side button", 24);
                row(col, R.drawable.ic_eyelid, "It doesn't listen", "And it never reads your screen", 8);
                if (missing) buttons(bar, "No thanks", this::next, "Yes", () -> show(INSTANT_ON, true));
                else buttons(bar, null, null, "Next", this::next);
                break;
            case INSTANT_ON:
                head(col, R.drawable.ic_layers, "Turn on Instant open", "Tap Digital assistant app, then choose Afterglow.");
                toggle(col, "Afterglow", () -> Allow.toOpenInstantly(this));
                buttons(bar, "Back", this::back, open(), go(() -> Allow.toOpenInstantly(this)));
                break;
            case NOTIFY:
                head(col, R.drawable.ic_bell, "Hear about updates?", "You get a notification when there's a new version. Nothing else.");
                buttons(bar, missing ? "No thanks" : null, missing ? this::next : null, missing ? "Allow" : "Next",
                        missing ? () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1) : this::next);
                break;
            case UPDATES:
                head(col, R.drawable.ic_update, "Allow updates", "Afterglow isn't in the Play Store, so it installs its own updates from GitHub. You choose when.");
                toggle(col, "Allow from this source", () -> Allow.toInstallUpdates(this));
                buttons(bar, "Later", this::finish, open(), go(() -> Allow.toInstallUpdates(this)));
                break;
            default:
                head(col, R.drawable.ic_done, "You're all set", "Play a song, then press the power button.");
                buttons(bar, null, null, "Done", this::next);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(col);
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        all.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        all.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        return all;
    }

    /** A switch that Android may keep from being turned on. */
    private void turnOn(LinearLayout col, LinearLayout bar, String name, int help, Runnable toSettings) {
        Runnable go = () -> {
            away = missing;
            toSettings.run();
        };
        toggle(col, name, go);
        boolean helps = tried && missing && Allow.mayBeBlocked(this);
        buttons(bar, helps ? "Can't turn it on?" : "Back", helps ? () -> show(help, true) : this::back, open(), go(go));
    }

    private String open() { return missing ? "Open settings" : "Next"; }

    private Runnable go(Runnable toSettings) { return missing ? toSettings : next; }

    private void head(LinearLayout col, int icon, String name, String why) {
        ImageView i = new ImageView(this);
        if (icon == 0) {
            i.setImageResource(R.drawable.ic_app);
            i.setBackground(shape(0xFF000000, 14));
            i.setClipToOutline(true);
        } else {
            i.setImageResource(icon);
            i.setImageTintList(ColorStateList.valueOf(ui.primary));
        }
        int size = dp(icon == 0 ? 48 : 40);
        col.addView(i, new LinearLayout.LayoutParams(size, size));
        TextView t = text(name, 30, Fonts.REGULAR, ui.on);
        t.setAccessibilityHeading(true);
        add(col, t, 16);
        TextView w = text(why, 16, Fonts.REGULAR, ui.quiet);
        w.setLineSpacing(dp(3), 1);
        add(col, w, 12);
    }

    private void row(LinearLayout col, int icon, String name, String why, int above) {
        LinearLayout r = new LinearLayout(this), words = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(10), 0, dp(10));
        ImageView i = new ImageView(this);
        i.setImageResource(icon);
        i.setImageTintList(ColorStateList.valueOf(ui.quiet));
        r.addView(i, new LinearLayout.LayoutParams(dp(24), dp(24)));
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(name, 16, Fonts.REGULAR, ui.on));
        words.addView(text(why, 14, Fonts.REGULAR, ui.quiet));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMarginStart(dp(16));
        r.addView(words, lp);
        add(col, r, above);
    }

    /** Looks like the switch on Android's page, and shows how it stands there. */
    private void toggle(LinearLayout col, String name, Runnable toSettings) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(20), dp(16), dp(20), dp(16));
        r.setBackground(new RippleDrawable(ColorStateList.valueOf(Scheme.alpha(ui.on, 0x1F)), shape(ui.card, 24), null));
        r.setClipToOutline(true);
        ImageView i = new ImageView(this);
        i.setImageResource(R.drawable.ic_app);
        i.setBackground(shape(0xFF000000, 12));
        i.setClipToOutline(true);
        r.addView(i, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(16), 0, dp(16), 0);
        r.addView(text(name, 16, Fonts.REGULAR, ui.on), lp);
        light = new M3Switch(this, ui, !missing);
        light.setClickable(false);
        light.setFocusable(false);
        light.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(light);
        r.setOnClickListener(v -> toSettings.run());
        add(col, r, 32);
    }

    private void line(LinearLayout col, String words, int above) { add(col, text(words, 16, Fonts.REGULAR, ui.on), above); }

    private void buttons(LinearLayout bar, String left, Runnable onLeft, String right, Runnable onRight) {
        if (left != null) bar.addView(button(left, false, onLeft));
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        bar.addView(button(right, true, onRight));
    }

    private TextView button(String name, boolean filled, Runnable onClick) {
        TextView t = text(name, 15, Fonts.MEDIUM, filled ? ui.onPrimary : ui.primary);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setPadding(dp(filled ? 24 : 12), 0, dp(filled ? 24 : 12), 0);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(Scheme.alpha(filled ? ui.onPrimary : ui.primary, 0x33)),
                filled ? shape(ui.primary, 24) : null, filled ? null : shape(0xFFFFFFFF, 24)));
        t.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(v, i);
                i.setClassName("android.widget.Button");
            }
        });
        t.setOnClickListener(v -> onClick.run());
        return t;
    }

    private void add(LinearLayout col, View v, int above) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(above);
        col.addView(v, lp);
    }

    private TextView text(String s, int sp, int weight, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.text(this, weight));
        return t;
    }

    private GradientDrawable shape(int color, int corner) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(corner));
        return d;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
