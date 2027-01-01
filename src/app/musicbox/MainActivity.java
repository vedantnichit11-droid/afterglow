package app.musicbox;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.TileService;
import android.text.SpannableString;
import android.text.style.BulletSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsetsController;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.IntConsumer;

/** Settings, in Material 3 Expressive with the wallpaper's colours. */
public class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable follow = new Runnable() {
        @Override public void run() {
            MediaController player = MediaWatcher.current(MainActivity.this);
            // The song comes with its whole cover, so it is only asked for when there may be something new.
            boolean same = watched != null && player != null && player.getSessionToken().equals(watched.getSessionToken());
            if (!same) watch(player);
            if (!same || !sure) showSong();
            handler.postDelayed(this, 1_000);
        }
    };
    private static final long SETTLE_AFTER_MS = 10_000;
    private final Runnable settle = () -> this.hero.setSlow(true);

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        liven();
    }

    private void liven() {
        handler.removeCallbacks(settle);
        hero.setSlow(Prefs.is(this, Prefs.SAVER));
        handler.postDelayed(settle, SETTLE_AFTER_MS);
    }

    private MediaController watched;
    /** Whether the song that is shown came with its own cover. */
    private boolean sure;
    private final MediaController.Callback songs = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { showSong(); }
    };

    private void watch(MediaController player) {
        if (watched != null) watched.unregisterCallback(songs);
        watched = player;
        if (player != null) player.registerCallback(songs, handler);
    }

    private void showSong() {
        Song song = Song.of(watched);
        sure = song.coverIsSure;
        hero.show(song);
        showSamples(song.cover);
    }

    private Ui ui;
    private HeroView hero;
    private View page, picture;
    private TextView hint;
    private TextView status;
    private View permissions, access, blocked, overlay, awake, keptOff, update;
    private TextView versionLine;
    private static final int LOOK = 0, CLOCK = 1, CONTROLS = 2, SETTINGS = 3;
    private static final String[] TAB_NAMES = {"Look", "Clock", "Controls", "Settings"};
    private TextView[] styles;
    private CoverView[] samples;
    private Bitmap lastCover, sampled;
    private TextView coverLight;
    private LinearLayout facePicker;
    private M3Switch enabled;
    private Tile quick, instant, lyrics, messages, dates, animation, barColour;
    private M3Slider bright;
    private TextView brightness;
    private TextView[] tabs;
    private LinearLayout[] pages;
    private ScrollView scroll;
    private int tab;
    private TextView privacy;
    private AlertDialog popup;
    /** The setup has already come up by itself. */
    private boolean settingUp;
    private static final int ALLOW_UPDATES = 1;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        settingUp = state != null && state.getBoolean("setting_up");
        ui = new Ui(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(ui.surface));
        // On top of the page instead of in it, so it goes on undisturbed when a new theme brings a new page.
        picture = picture();
        page = page();
        FrameLayout all = new FrameLayout(this);
        all.addView(page);
        all.addView(picture, new FrameLayout.LayoutParams(-1, -2));
        setContentView(all);
        showTab(state == null ? 0 : Math.min(state.getInt("tab"), SETTINGS)); // 3.13 had more tabs
        if (state != null) scrollFirst(state.getInt("scroll"));
        WindowInsetsController system = getWindow().getInsetsController();
        int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        if (system != null) system.setSystemBarsAppearance(ui.dark ? 0 : light, light);
        ui.colorBars(getWindow());
    }

    /** Scrolls before the page is seen for the first time. */
    private void scrollFirst(int to) {
        ScrollView s = scroll;
        s.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                s.getViewTreeObserver().removeOnPreDrawListener(this);
                s.scrollTo(0, to);
                return true;
            }
        });
    }

    /** Every part has the old colours, so a new page comes in under the old one, which fades away. */
    private void changeTheme() {
        View old = page;
        FrameLayout all = (FrameLayout) old.getParent();
        Ui before = ui;
        int at = scroll.getScrollY();
        ui = new Ui(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(ui.surface));
        sampled = null; // the new covers have nothing yet
        page = page();
        page.setPadding(old.getPaddingLeft(), old.getPaddingTop(), old.getPaddingRight(), old.getPaddingBottom());
        all.addView(page, 0);
        page.requestApplyInsets();
        showTab(tab);
        scrollFirst(at);
        refresh();
        showUpdates();
        hero.setUi(ui);
        hero.setBehind(before.primaryContainer);

        old.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        old.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        Ui after = ui;
        ArgbEvaluator mix = new ArgbEvaluator();
        ValueAnimator fade = ValueAnimator.ofFloat(0, 1).setDuration(260);
        fade.addUpdateListener(a -> {
            float x = a.getAnimatedFraction();
            old.setAlpha(1 - x);
            if (ui != after) return; // yet another theme has taken over
            hero.setBehind((int) mix.evaluate(x, before.primaryContainer, after.primaryContainer));
            hint.setTextColor((int) mix.evaluate(x, before.onPrimary, after.onPrimary));
            hint.setBackground(shape((int) mix.evaluate(x, before.primary, after.primary), 16, 16));
        });
        fade.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { all.removeView(old); }
        });
        // The first picture of a new page takes longest; the fade starts after it, so none of it is skipped.
        all.postOnAnimation(() -> all.postOnAnimation(fade::start));
    }

    private View page() {
        status = text("", 13, Fonts.REGULAR, ui.quiet);
        access = permission("Notification access", "To see the song and control the player", "Turn on",
                () -> Allow.toSeeSongs(this));
        // Android blocks notification access for apps that didn't come from a store until this is allowed.
        blocked = permission("Is it blocked?", "Tap \u22ee at the top of App info, then Allow restricted settings", "App info",
                () -> Allow.appInfo(this));
        overlay = permission("Appear on top", "To open when the screen turns off", "Turn on", () -> Allow.toOpenByItself(this));
        awake = permission("Stay awake", "Or your phone may put Afterglow to sleep, and it doesn't open", "Allow", () -> Allow.toStayAwake(this));
        permissions = group(access, blocked, overlay, awake);

        // The picture stays put, so every change can be seen while it is made.
        LinearLayout page = new LinearLayout(this) {
            @Override public boolean dispatchTouchEvent(MotionEvent e) { return MainActivity.this.page == this && super.dispatchTouchEvent(e); }
        };
        page.setBackgroundColor(ui.surface);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFitsSystemWindows(true);
        LinearLayout pinned = new LinearLayout(this);
        pinned.setOrientation(LinearLayout.VERTICAL);
        pinned.setPadding(dp(16), dp(8), dp(16), dp(10));
        add(pinned, header(), 0);
        View room = new View(this) {
            @Override protected void onMeasure(int w, int h) {
                hero.measure(w, h);
                setMeasuredDimension(hero.getMeasuredWidth(), hero.getMeasuredHeight());
            }
        };
        add(pinned, room, 12);
        add(pinned, tabs(), 4);
        page.addView(pinned, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), 0, dp(16), dp(16));
        update = group(action(R.drawable.ic_update, "", "", "See", this::showUpdate));
        add(col, update, 0);
        ((LinearLayout.LayoutParams) update.getLayoutParams()).bottomMargin = dp(12);
        keptOff = group(permission("Blocked on the lock screen?", "It looks like your phone keeps Afterglow off it. Allow Show on Lock screen",
                "Open", () -> Allow.toShowOnLockScreen(this)));
        add(col, keptOff, 0);
        ((LinearLayout.LayoutParams) keptOff.getLayoutParams()).bottomMargin = dp(12);
        // Things to compare come first, so they fit on one screen with the picture.
        add(col, permissions, 0);
        ((LinearLayout.LayoutParams) permissions.getLayoutParams()).bottomMargin = dp(12);
        pages = new LinearLayout[TAB_NAMES.length];
        for (int n = 0; n < pages.length; n++) {
            pages[n] = new LinearLayout(this);
            pages[n].setOrientation(LinearLayout.VERTICAL);
            add(col, pages[n], 0);
        }
        LinearLayout look = pages[LOOK], times = pages[CLOCK], settings = pages[SETTINGS];

        add(look, heading("Style"), 0);
        add(look, stylePicker(), 6);
        add(look, heading("Cover"), 16);
        add(look, coverPicker(), 6);
        lyrics = new Tile(R.drawable.ic_lyrics, "Lyrics");
        lyrics.view.setOnClickListener(v -> {
            Prefs.set(this, Prefs.LYRICS, !Prefs.is(this, Prefs.LYRICS));
            showLyrics();
        });
        add(look, pair(toggle(R.drawable.ic_halo, "Halo", "Soft glow", Prefs.HALO), lyrics), 16);

        facePicker = new LinearLayout(this);
        facePicker.setOrientation(LinearLayout.VERTICAL);
        fillFaces();
        add(times, facePicker, 0);
        add(times, pair(clockColour(), hours()), 12);
        add(times, pair(date(), messageIcons()), 6);

        LinearLayout controls = pages[CONTROLS];
        barColour = barColour();
        add(controls, heading("Progress bar"), 0);
        add(controls, barPicker(), 6);
        TextView[] sizes = new TextView[WaveView.SIZE_NAMES.length];
        add(controls, connected(sizes, WaveView.SIZE_NAMES, n -> Prefs.setBarSize(this, n)), 12);
        for (int n = 0; n < sizes.length; n++) sizes[n].setTypeface(Fonts.size(this, n)); // each looks like its bar
        pick(sizes, Prefs.barSize(this));
        add(controls, pair(songTimes(), barColour), 12);
        add(controls, heading("Buttons"), 16);
        add(controls, buttonPicker(), 6);

        add(settings, brightness(), 0);
        add(settings, heading("Battery"), 16);
        add(settings, pair(offTimer(), toggle(R.drawable.ic_leaf, "Energy saver", "Slower and dimmer", Prefs.SAVER)), 6);
        add(settings, pair(toggle(R.drawable.ic_bright, "Auto dim", "After 10 seconds", Prefs.DIM),
                toggle(R.drawable.ic_bolt, "Charging only", "Dark if unplugged", Prefs.CHARGING_ONLY)), 6);
        Tile low = toggle(R.drawable.ic_leaf, "Save when low", "Energy saver on under 10%", Prefs.LOW_SAVER);
        low.view.setMinimumHeight(dp(64));
        add(settings, low.view, 6);
        add(settings, heading("Theme"), 16);
        add(settings, themePicker(), 6);
        add(settings, heading("More"), 16);
        Tile opening = new Tile(R.drawable.ic_animation, "Opening");
        Runnable showOpening = () -> opening.show(Prefs.entrance(this) != Entrance.OFF, Entrance.NAMES[Prefs.entrance(this)]);
        showOpening.run();
        opening.view.setOnClickListener(v -> {
            Prefs.nextEntrance(this);
            showOpening.run();
            hero.enter();
        });
        if (Allow.mayOpenInstantly(this)) {
            add(settings, pair(opening, instant()), 6);
        } else {
            opening.view.setMinimumHeight(dp(64));
            add(settings, opening.view, 6);
        }
        quickButton();
        if (Lift.isPossible(this)) {
            add(settings, pair(toggle(R.drawable.ic_lift, "Lift to show", "When picked up", Prefs.LIFT), quick), 6);
        } else {
            quick.view.setMinimumHeight(dp(64));
            add(settings, quick.view, 6);
        }

        privacy = text("", 13, Fonts.REGULAR, ui.quiet);
        privacy.setGravity(Gravity.CENTER);
        privacy.setPadding(dp(16), 0, dp(16), 0);
        add(col, privacy, 14);
        LinearLayout links = row();
        links.setGravity(Gravity.CENTER);
        links.addView(link("User guide", this::showWholeGuide));
        links.addView(link("What's new", this::showNews));
        links.addView(link("Licences", this::showLicences));
        add(settings, links, 6);
        versionLine = link("", () -> Updater.look(this, true));
        versionLine.setGravity(Gravity.CENTER);
        versionLine.setPadding(dp(14), dp(4), dp(14), dp(14));
        add(settings, versionLine, 0);
        pick(styles, Prefs.style(this));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.addView(col);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            picture.setTranslationY(pinned.getTop() + room.getTop());
        });
        return page;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("tab", tab);
        state.putBoolean("setting_up", settingUp);
        state.putInt("scroll", scroll.getScrollY());
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        handler.post(follow);
        liven();
        if (Updater.isPossible(this)) {
            Updater.cameBack();
            Updater.listener = this::showUpdates;
            Updater.lookNow(this);
        }
        showUpdates();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(follow);
        handler.removeCallbacks(settle);
        watch(null);
        Updater.listener = null;
        super.onPause();
    }

    /** Closing the quick settings panel doesn't resume the screen, but does give it the focus back. */
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) refresh();
    }

    private void showLyrics() {
        boolean on = Prefs.is(this, Prefs.LYRICS);
        lyrics.show(on, Prefs.style(this) == BoxView.COVER ? "Tap the cover" : "Cover style only");
        showPrivacy();
    }

    /** What the open tab's settings do with someone's data. */
    private void showPrivacy() {
        String words = tab == LOOK ? Prefs.is(this, Prefs.LYRICS)
                ? "To find lyrics, Afterglow sends the song's title, artist, album and length to lrclib.net. "
                + "It only does this while lyrics are showing."
                : "While lyrics are off, what you play stays on your phone."
                : tab == CLOCK && MessageIcons.wanted(this)
                ? "Message icons only look at which app a notification is from, not what it says." : "";
        privacy.setText(words);
        privacy.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showMessages() {
        boolean on = MessageIcons.wanted(this), clock = Prefs.is(this, Prefs.CLOCK), date = Prefs.is(this, Prefs.DATE);
        dates.show(clock && date, !clock ? "Pick a clock first" : date ? "Day and date" : "Off");
        messages.show(on, !clock ? "Pick a clock first" : on ? date ? "Under the date" : "Under the clock" : "Off");
        showLyrics();
    }

    private void refresh() {
        showLevel(); // it can also be changed on the box
        hero.setLevel(Prefs.level(this));
        showMessages();
        enabled.setChecked(Prefs.is(this, Prefs.ENABLED));
        boolean added = Prefs.is(this, Prefs.TILE_ADDED);
        quick.show(added, added ? "Added" : "Tap to add");
        if (instant != null) showInstant(Allow.opensInstantly(this));
        boolean a = Allow.seesSongs(this), o = Allow.opensByItself(this);
        access.setVisibility(a ? View.GONE : View.VISIBLE);
        blocked.setVisibility(a || !Allow.mayBeBlocked(this) ? View.GONE : View.VISIBLE);
        overlay.setVisibility(o ? View.GONE : View.VISIBLE);
        boolean sleeps = a && o && !Prefs.is(this, Prefs.AWAKE_SKIPPED) && !Allow.staysAwake(this);
        awake.setVisibility(sleeps ? View.VISIBLE : View.GONE);
        keptOff.setVisibility(a && o && Prefs.is(this, Prefs.KEPT_OFF) ? View.VISIBLE : View.GONE);
        permissions.setVisibility(a && o && !sleeps ? View.GONE : View.VISIBLE);
        status.setText(!a || !o ? "Turn on the permissions below"
                : Prefs.is(this, Prefs.ENABLED) ? "Play a song, then press power"
                : "Turned off");
        if (!a || !o) {
            // Whoever leaves the setup finds the same things to turn on here.
            if (!settingUp && !Prefs.is(this, Prefs.GUIDE_SEEN)) {
                settingUp = true;
                startActivity(new Intent(this, SetupActivity.class));
            }
            return;
        }
        if (!Prefs.is(this, Prefs.GUIDE_SEEN)) {
            Prefs.setNewsSeen(this, Updater.self(this).getLongVersionCode()); // all of it is new to them
            showGuide();
        } else if (Prefs.newsSeen(this) < Updater.self(this).getLongVersionCode()) {
            showNews();
        } else if (popup == null || !popup.isShowing()) { // once each, after an update
            if (Allow.mayOpenInstantly(this) && !Allow.opensInstantly(this) && !Prefs.is(this, Prefs.INSTANT_ASKED)) offer(SetupActivity.INSTANT);
            else if (Allow.mayNotify(this) && !Allow.notifies(this) && !Prefs.is(this, Prefs.NOTIFY_ASKED)) offer(SetupActivity.NOTIFY);
        }
    }

    @Override protected void onDestroy() {
        if (popup != null) popup.dismiss();
        super.onDestroy();
    }

    // ---- sections ----

    private View header() {
        LinearLayout r = row();
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_app);
        mark.setClipToOutline(true);
        mark.setBackground(shape(0xFF000000, 14, 14));
        r.addView(mark, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text("Afterglow", 23, Fonts.BOLD, ui.on));
        words.addView(status);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(12), 0, dp(12), 0);
        r.addView(words, lp);
        enabled = new M3Switch(this, ui, Prefs.is(this, Prefs.ENABLED));
        enabled.setContentDescription("Show when screen turns off");
        enabled.setOnCheckedChangeListener((v, on) -> {
            Prefs.set(this, Prefs.ENABLED, on);
            TileService.requestListeningState(this, QuickTile.component(this));
            refresh();
        });
        r.addView(enabled);
        return r;
    }

    private View picture() {
        hero = new HeroView(this, ui, Song.of(MediaWatcher.current(this)));
        hero.setOnClickListener(v -> startActivity(new Intent(this, BoxActivity.class)
                .putExtra(BoxActivity.EXTRA_PREVIEW, true)));
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(16), 0, dp(16), 0);
        f.addView(hero, new FrameLayout.LayoutParams(-1, -2));
        hint = text("Preview", 13, Fonts.BOLD, ui.onPrimary);
        hint.setPadding(dp(13), dp(7), dp(13), dp(7));
        hint.setBackground(shape(ui.primary, 16, 16));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, dp(12), dp(12));
        f.addView(hint, lp); // taps on it fall through to the picture
        return f;
    }

    private TextView heading(String words) {
        TextView t = text(words, 14, Fonts.BOLD, ui.quiet);
        t.setPadding(dp(6), 0, dp(6), 0);
        t.setAccessibilityHeading(true);
        return t;
    }

    /** How it looks, its clock, its bar and buttons, and how it behaves. */
    private View tabs() {
        LinearLayout r = row();
        tabs = new TextView[TAB_NAMES.length];
        for (int n = 0; n < tabs.length; n++) {
            int picked = n;
            tabs[n] = text(TAB_NAMES[n], 15, Fonts.BOLD, ui.quiet);
            tabs[n].setGravity(Gravity.CENTER);
            tabs[n].setOnClickListener(v -> showTab(picked));
            r.addView(tabs[n], new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        return r;
    }

    /** The open tab has a short line under its name. */
    private void showTab(int picked) {
        if (picked != tab) {
            scroll.scrollTo(0, 0);
        }
        if (picked != tab && scroll.isLaidOut()) { // not when the screen starts, or a new theme would flash
            LinearLayout page = pages[picked];
            page.animate().cancel();
            page.setAlpha(0);
            page.setTranslationY(dp(12));
            page.animate().alpha(1).translationY(0).setDuration(280).setInterpolator(Motion.SOFT);
        }
        tab = picked;
        for (int n = 0; n < tabs.length; n++) {
            boolean on = n == picked;
            pages[n].setVisibility(on ? View.VISIBLE : View.GONE);
            tabs[n].setSelected(on);
            tabs[n].setTextColor(on ? ui.primary : ui.quiet);
            LayerDrawable line = new LayerDrawable(new Drawable[]{shape(on ? ui.primary : 0, 3, 0)});
            line.setLayerGravity(0, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            line.setLayerSize(0, dp(48), dp(3));
            tabs[n].setBackground(new RippleDrawable(ColorStateList.valueOf(Scheme.alpha(ui.on, 0x1F)), line,
                    shape(0xFFFFFFFF, 16, 16)));
        }
        showPrivacy();
    }

    /** Material's connected buttons: the picked one is a full pill. */
    private View stylePicker() {
        styles = new TextView[BoxView.STYLE_NAMES.length];
        return connected(styles, BoxView.STYLE_NAMES, style -> {
            Prefs.setStyle(this, style);
            showLyrics();
        });
    }

    private View connected(TextView[] all, String[] names, IntConsumer set) {
        return connected(all, names, set, n -> pick(all, n));
    }

    private View connected(TextView[] all, String[] names, IntConsumer set, IntConsumer show) {
        LinearLayout r = row();
        for (int n = 0; n < all.length; n++) {
            int mine = n;
            all[n] = text(names[n], 16, Fonts.MEDIUM, ui.on);
            all[n].setGravity(Gravity.CENTER);
            all[n].setOnClickListener(v -> {
                set.accept(mine);
                show.accept(mine);
                hero.rebuild();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
            if (n > 0) lp.setMarginStart(dp(3));
            r.addView(all[n], lp);
        }
        return r;
    }

    private void pick(TextView[] all, int picked) {
        for (int n = 0; n < all.length; n++) {
            boolean on = n == picked;
            float left = on || n == 0 ? 24 : 8, right = on || n == all.length - 1 ? 24 : 8;
            GradientDrawable d = new GradientDrawable();
            d.setColor(on ? ui.primary : ui.card);
            float l = dp(left), rr = dp(right);
            d.setCornerRadii(new float[]{l, l, rr, rr, rr, rr, l, l});
            all[n].setBackground(ripple(d));
            all[n].setTextColor(on ? ui.onPrimary : ui.on);
            all[n].setSelected(on);
        }
    }

    /** Each name has the shape of its buttons: a pill, nothing at all, or a wavy edge. */
    private void pickButtons(TextView[] all, int picked) {
        for (int n = 0; n < all.length; n++) {
            boolean on = n == picked, bare = n == MorphButton.ICONS;
            int fill = on ? ui.primary : ui.card;
            Drawable back = shape(bare ? 0 : fill, 24, 24);
            if (n == MorphButton.SCALLOP) {
                Scallop wavy = new Scallop(dp(12));
                wavy.setColor(fill);
                back = wavy;
            }
            all[n].setBackground(ripple(back));
            all[n].setTextColor(!on ? ui.on : bare ? ui.primary : ui.onPrimary);
            all[n].setTypeface(Fonts.text(this, on && bare ? Fonts.BOLD : Fonts.MEDIUM));
            all[n].setSelected(on);
        }
    }

    private interface Sample { View of(int n); }

    /** Tiles with a picture and a name, in rows. */
    private LinearLayout[] pictures(LinearLayout into, String[] names, String what, int perRow, int tall, Sample samples, IntConsumer set) {
        LinearLayout[] all = new LinearLayout[names.length];
        LinearLayout r = null;
        for (int n = 0; n < all.length; n++) {
            int mine = n;
            boolean starts = n % perRow == 0;
            if (starts) {
                r = row();
                add(into, r, n == 0 ? 0 : 6);
            }
            View sample = samples.of(n);
            sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            TextView label = text(names[n], 12, Fonts.MEDIUM, ui.on);
            label.setSingleLine(true);
            label.setGravity(Gravity.CENTER);

            all[n] = new LinearLayout(this);
            all[n].setOrientation(LinearLayout.VERTICAL);
            all[n].setGravity(Gravity.CENTER_HORIZONTAL);
            all[n].setClipChildren(false); // some covers reach past their place
            all[n].setPadding(0, dp(6), 0, dp(10));
            all[n].setContentDescription(names[n] + what);
            LinearLayout.LayoutParams given = (LinearLayout.LayoutParams) sample.getLayoutParams();
            all[n].addView(sample, given != null ? given : new LinearLayout.LayoutParams(-1, 0, 1));
            all[n].addView(label, new LinearLayout.LayoutParams(-1, -2));
            all[n].setOnClickListener(v -> {
                set.accept(mine);
                mark(all, mine);
                sample.setScaleX(0.86f);
                sample.setScaleY(0.86f);
                sample.animate().scaleX(1).scaleY(1).setDuration(480).setInterpolator(Motion.SPRING);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(tall), 1);
            if (!starts) lp.setMarginStart(dp(6));
            r.addView(all[n], lp);
        }
        // The last row keeps the others' width.
        int spare = (perRow - all.length % perRow) % perRow;
        for (int n = 0; n < spare; n++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1);
            lp.setMarginStart(dp(6));
            r.addView(new View(this), lp);
        }
        return all;
    }

    private void mark(LinearLayout[] all, int picked) {
        for (int n = 0; n < all.length; n++) {
            boolean on = n == picked;
            all[n].setBackground(ripple(shape(on ? ui.primary : ui.card, on ? 26 : 16, on ? 26 : 16)));
            all[n].setSelected(on);
            int color = on ? ui.onPrimary : ui.on;
            View sample = all[n].getChildAt(0);
            if (sample instanceof ClockView) ((ClockView) sample).setColor(color);
            else if (sample instanceof TextView) ((TextView) sample).setTextColor(color);
            else if (sample instanceof WaveView) {
                ((WaveView) sample).setColors(color, Scheme.alpha(color, 0x40), color, 0xFF9B6BE0, 0xFFE2467D, 0xFFF0A153);
            }
            ((TextView) all[n].getChildAt(1)).setTextColor(color);
        }
    }

    /** No clock, then each clock face, in three rows. */
    private void fillFaces() {
        facePicker.removeAllViews();
        int[] all = ClockView.FACES;
        String[] names = new String[1 + all.length];
        names[0] = "No clock";
        int picked = 0;
        for (int n = 1; n < names.length; n++) {
            names[n] = ClockView.NAMES[all[n - 1]];
            if (all[n - 1] == Prefs.face(this)) picked = n;
        }
        LinearLayout[] faces = pictures(facePicker, names, "", 3, 84, n -> {
            if (n > 0) return ClockView.sample(this, all[n - 1]);
            TextView off = text("Off", 17, Fonts.MEDIUM, ui.on);
            off.setGravity(Gravity.CENTER);
            return off;
        }, n -> {
            Prefs.set(this, Prefs.CLOCK, n > 0);
            if (n > 0) Prefs.setFace(this, all[n - 1]);
            showMessages();
            hero.rebuildClock();
        });
        int face = Prefs.is(this, Prefs.CLOCK) ? picked : 0;
        mark(faces, face);
    }

    /** The covers show the song that is playing. */
    private View coverPicker() {
        LinearLayout col = column();
        samples = new CoverView[CoverArt.NAMES.length];
        LinearLayout[] covers = pictures(col, CoverArt.NAMES, " cover", 3, 108, n -> {
            samples[n] = new CoverView(this, n, dp(64) * 32 / 236f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
            lp.setMargins(0, dp(5), 0, dp(7));
            samples[n].setLayoutParams(lp);
            return samples[n];
        }, n -> {
            Prefs.setCover(this, n);
            showAnimation();
            hero.rebuild();
            hero.demo();
        });
        coverLight = text("Might use more battery", 13, Fonts.REGULAR, ui.quiet);
        coverLight.setPadding(dp(6), dp(6), dp(6), 0);
        col.addView(coverLight);
        mark(covers, Prefs.cover(this));
        showSamples(lastCover);
        animation = new Tile(R.drawable.ic_animation, "Animation");
        animation.view.setMinimumHeight(dp(64));
        animation.view.setOnClickListener(v -> {
            Prefs.set(this, Prefs.ANIMATION, !Prefs.is(this, Prefs.ANIMATION));
            showAnimation();
            hero.rebuild();
            hero.demo();
        });
        add(col, animation.view, 6);
        showAnimation();
        return col;
    }

    /** One switch for all covers. It is only there for those that have something to move. */
    private void showAnimation() {
        int cover = Prefs.cover(this);
        boolean on = Prefs.is(this, Prefs.ANIMATION);
        String[] what = {"", "The edge turns", "", "Light passes over it", "The disc spins", "A new disc for each song"};
        animation.view.setVisibility(CoverArt.isAnimated(cover) ? View.VISIBLE : View.GONE);
        animation.show(on, on ? what[cover] : "Off");
        // Only for moving all the time: how much light the styles give off hardly differs.
        coverLight.setVisibility(on && CoverArt.isRestless(cover) ? View.VISIBLE : View.GONE);
    }

    /** Players hand over a new copy of the same cover every time, so it is compared first. */
    private void showSamples(Bitmap cover) {
        if (sampled != null && (cover == lastCover || cover != null && lastCover != null && cover.sameAs(lastCover))) return;
        lastCover = cover;
        sampled = cover != null ? cover : CoverArt.sample();
        for (CoverView v : samples) v.show(sampled, false);
    }

    private View themePicker() {
        LinearLayout col = column();
        LinearLayout[] all = pictures(col, Ui.THEME_NAMES, " theme", 4, 84, n -> new Swatch(this, n), n -> {
            if (n == Prefs.theme(this)) return;
            Prefs.setTheme(this, n);
            changeTheme();
        });
        mark(all, Prefs.theme(this));
        return col;
    }

    private View barPicker() {
        LinearLayout col = column();
        LinearLayout[] bars = pictures(col, WaveView.KIND_NAMES, " progress bar", 3, 84, n -> sampleBar(n), n -> {
            Prefs.setBar(this, n);
            showBarColour();
            hero.rebuild();
        });
        mark(bars, Prefs.bar(this));
        showBarColour();
        return col;
    }

    private View sampleBar(int kind) {
        WaveView v = WaveView.sample(this, kind);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
        lp.setMargins(dp(10), 0, dp(10), 0);
        v.setLayoutParams(lp);
        return v;
    }

    private Tile barColour() {
        Tile t = new Tile(R.drawable.ic_palette, "Bar colour");
        t.view.setOnClickListener(v -> {
            Prefs.set(this, Prefs.PLAIN_BAR, !Prefs.is(this, Prefs.PLAIN_BAR));
            showBarColour();
            hero.rebuild();
        });
        return t;
    }

    private void showBarColour() {
        boolean plain = Prefs.is(this, Prefs.PLAIN_BAR);
        barColour.view.setVisibility(WaveView.hasColour(Prefs.bar(this)) ? View.VISIBLE : View.GONE);
        barColour.show(!plain, plain ? "Like the title" : "From the cover");
    }

    /** Each tap picks the next kind. */
    private Tile songTimes() {
        Tile t = new Tile(R.drawable.ic_timer, "Times");
        String[] what = {"Time left", "Full length", "Hidden"};
        Runnable show = () -> t.show(Prefs.times(this) != Prefs.NO_TIMES, what[Prefs.times(this)]);
        show.run();
        t.view.setOnClickListener(v -> {
            Prefs.nextTimes(this);
            show.run();
            hero.rebuild();
        });
        return t;
    }

    private View buttonPicker() {
        LinearLayout col = column();
        TextView[] all = new TextView[MorphButton.NAMES.length];
        col.addView(connected(all, MorphButton.NAMES, n -> {
            Prefs.setButtons(this, n);
        }, n -> pickButtons(all, n)));
        pickButtons(all, Prefs.buttons(this));
        return col;
    }

    private LinearLayout column() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        return col;
    }

    private Tile clockColour() {
        Tile t = new Tile(R.drawable.ic_palette, "Clock colour");
        Runnable show = () -> t.show(Prefs.is(this, Prefs.TINT), Prefs.is(this, Prefs.TINT) ? "From the cover" : "White");
        show.run();
        t.view.setOnClickListener(v -> {
            Prefs.set(this, Prefs.TINT, !Prefs.is(this, Prefs.TINT));
            show.run();
            hero.refresh();
        });
        return t;
    }

    private Tile hours() {
        Tile t = new Tile(R.drawable.ic_clock, "24-hour");
        Runnable show = () -> t.show(Prefs.hours24(this), Prefs.hours24(this) ? "Like 21:30" : "Now 12-hour");
        show.run();
        t.view.setOnClickListener(v -> {
            Prefs.set(this, Prefs.HOURS24, !Prefs.hours24(this));
            show.run();
            fillFaces();
            hero.rebuildClock();
        });
        return t;
    }

    private Tile date() {
        dates = new Tile(R.drawable.ic_date, "Date");
        dates.view.setOnClickListener(v -> {
            if (!Prefs.is(this, Prefs.CLOCK)) {
                scroll.smoothScrollTo(0, 0); // where the clocks are
                return;
            }
            Prefs.set(this, Prefs.DATE, !Prefs.is(this, Prefs.DATE));
            showMessages();
            hero.rebuildClock();
        });
        return dates;
    }

    private Tile messageIcons() {
        messages = new Tile(R.drawable.ic_message, "Message icons");
        messages.view.setOnClickListener(v -> {
            if (!Prefs.is(this, Prefs.CLOCK)) {
                scroll.smoothScrollTo(0, 0); // where the clocks are
                return;
            }
            Prefs.set(this, Prefs.MESSAGES, !Prefs.is(this, Prefs.MESSAGES));
            showMessages();
            hero.rebuildClock();
        });
        return messages;
    }

    private View brightness() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(12), dp(18), dp(4));
        c.setBackground(shape(ui.card, 24, 24));
        LinearLayout head = row();
        head.addView(text("Brightness", 15, Fonts.MEDIUM, ui.on), new LinearLayout.LayoutParams(0, -2, 1));
        brightness = text("", 14, Fonts.BOLD, ui.primary);
        head.addView(brightness);
        c.addView(head, new LinearLayout.LayoutParams(-1, -2));
        M3Slider bar = bright = new M3Slider(this, ui);
        bar.setMax(100);
        showLevel();
        bar.setContentDescription("Brightness");
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                if (!user) return;
                int level = Prefs.snap(v);
                if (level != v) s.setProgress(level);
                if (level == Prefs.level(MainActivity.this)) return;
                if (level == Prefs.STANDARD) s.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                Prefs.setLevel(MainActivity.this, level);
                brightness.setText(levelName(level));
                hero.setLevel(level);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        c.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    private void showLevel() {
        bright.setProgress(Prefs.level(this));
        brightness.setText(levelName(Prefs.level(this)));
    }

    private static String levelName(int level) {
        int away = (level - Prefs.STANDARD) * 2;
        return away == 0 ? "Standard" : (away > 0 ? "+" : "\u2212") + Math.abs(away);
    }

    private View pair(Tile a, Tile b) {
        LinearLayout r = row();
        r.addView(a.view, new LinearLayout.LayoutParams(0, dp(64), 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(64), 1);
        lp.setMarginStart(dp(6));
        r.addView(b.view, lp);
        return r;
    }

    /** One tap, like the tiles in quick settings. */
    private final class Tile {
        final LinearLayout view = row();
        private final ImageView icon = new ImageView(MainActivity.this);
        private final TextView title, detail;
        private boolean on;

        Tile(int image, String name) {
            icon.setImageResource(image);
            title = text(name, 15, Fonts.MEDIUM, ui.on);
            detail = text("", 12, Fonts.REGULAR, ui.quiet);
            title.setSingleLine(true);
            detail.setSingleLine(true);
            LinearLayout words = new LinearLayout(MainActivity.this);
            words.setOrientation(LinearLayout.VERTICAL);
            words.addView(title);
            words.addView(detail);

            view.setPadding(dp(16), 0, dp(10), 0);
            view.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMarginStart(dp(12));
            view.addView(words, lp);
            view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @SuppressWarnings("deprecation") // its replacement needs Android 16
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName(Switch.class.getName());
                    info.setCheckable(true);
                    info.setChecked(on);
                }
            });
        }

        void show(boolean on, String more) {
            this.on = on;
            detail.setText(more);
            view.setContentDescription(title.getText() + ", " + more);
            view.setBackground(ripple(shape(on ? ui.primary : ui.card, on ? 32 : 18, on ? 32 : 18)));
            icon.setImageTintList(ColorStateList.valueOf(on ? ui.onPrimary : ui.on));
            title.setTextColor(on ? ui.onPrimary : ui.on);
            detail.setTextColor(on ? ui.onPrimary : ui.quiet);
        }
    }

    private Tile toggle(int icon, String name, String detail, String key) {
        Tile t = new Tile(icon, name);
        t.show(Prefs.is(this, key), detail);
        t.view.setOnClickListener(v -> {
            Prefs.set(this, key, !Prefs.is(this, key));
            t.show(Prefs.is(this, key), detail);
            hero.refresh();
            if (Prefs.LIFT.equals(key)) {
                Prefs.set(this, Prefs.AWAKE_SKIPPED, false);
                refresh(); // it can't work without staying awake
            }
        });
        return t;
    }

    /** Each tap picks the next time. */
    private Tile offTimer() {
        Tile t = new Tile(R.drawable.ic_timer, "Auto off");
        Runnable show = () -> {
            int minutes = Prefs.offAfter(this);
            t.show(minutes != 0, Prefs.is(this, Prefs.SAVE_NOW) ? "20 s, until charged" : minutes > 0 ? "After " + minutes + " minutes"
                    : minutes == Prefs.EACH_SONG ? "Each song, 20 s" : "Never");
        };
        show.run();
        t.view.setOnClickListener(v -> {
            Prefs.nextOffAfter(this);
            show.run();
        });
        return t;
    }

    private Tile instant() {
        instant = new Tile(R.drawable.ic_layers, "Instant open");
        instant.view.setOnClickListener(v -> {
            if (!Allow.opensInstantly(this)) offer(SetupActivity.INSTANT);
            else Allow.toOpenInstantly(this); // to choose another assistant
        });
        return instant;
    }

    /** What it is, and how to turn it on. */
    private void offer(int step) {
        startActivity(new Intent(this, SetupActivity.class).putExtra(SetupActivity.EXTRA_STEP, step));
    }

    private void showInstant(boolean on) { instant.show(on, on ? "Faster, no flash" : "Off"); }

    /** Asks Android to put the on/off button in the quick settings panel. */
    private Tile quickButton() {
        quick = new Tile(R.drawable.ic_tile, "Quick button");
        quick.view.setOnClickListener(v -> addQuickButton());
        return quick;
    }

    private void addQuickButton() {
        getSystemService(StatusBarManager.class).requestAddTileService(
                QuickTile.component(this), "Afterglow", Icon.createWithResource(this, R.drawable.ic_tile),
                getMainExecutor(), result -> {
                    if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED
                            || result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                        Prefs.set(this, Prefs.TILE_ADDED, true);
                        refresh();
                    }
                });
    }

    private View permission(String name, String why, String button, Runnable onClick) {
        return action(R.drawable.ic_power, name, why, button, onClick);
    }

    private View action(int icon, String name, String why, String button, Runnable onClick) {
        LinearLayout r = item(icon, name, why);
        TextView go = text(button, 15, Fonts.BOLD, ui.onPrimary);
        go.setPadding(dp(18), dp(10), dp(18), dp(10));
        go.setBackground(shape(ui.primary, 22, 22));
        r.addView(go);
        r.setOnClickListener(v -> onClick.run());
        return r;
    }

    /** For the first start: only what can't be guessed. */
    private void showGuide() {
        Prefs.set(this, Prefs.GUIDE_SEEN, true);
        showPopup(shortGuide(), "Got it");
    }

    private View shortGuide() {
        LinearLayout col = popupColumn("How it works");
        col.addView(item(R.drawable.ic_note, "Swipe the cover", "Next or previous song"));
        col.addView(item(R.drawable.ic_lyrics, "Tap the cover", "Lyrics, from lrclib.net"));
        col.addView(item(R.drawable.ic_volume, "Slide up or down", "Brightness left, volume right"));
        col.addView(item(R.drawable.ic_power, "Tap the black part", "To your lock screen"));
        addTip(col, "More in Settings, under User guide.");
        return col;
    }

    private void showWholeGuide() { showPopup(wholeGuide(), "Close"); }

    /** Goes with every version: what is new has to be in here too. */
    private View wholeGuide() {
        LinearLayout col = popupColumn("User guide");
        addPart(col, "On the black screen");
        addGestures(col);
        col.addView(item(R.drawable.ic_forward, "Drag the progress bar", "To another place in the song, if your music app allows it"));

        addPart(col, "Look");
        col.addView(item(R.drawable.ic_palette, "Style", "Filled, Outlined, or one big Cover"));
        col.addView(item(R.drawable.ic_disc, "Covers that move", "Soft scallop and CD turn while music plays. Glass edge shines once for each new song. "
                + "On CD case only the disc slides out, and the lid mirrors a window. Animation turns it all off"));
        col.addView(item(R.drawable.ic_halo, "Every CD has a past", "Scratches, a fingerprint, a crooked booklet. Each album has its own, and keeps them. Only the light on it is new with every song"));
        col.addView(item(R.drawable.ic_lyrics, "Lyrics", "In Cover style, tap the cover to turn it over. Many songs light up word by word. Drag to look ahead, and it finds its way back. Swipe there for the next song, and with a CD or its case the disc rolls away"));

        addPart(col, "Clock");
        col.addView(item(R.drawable.ic_clock, "Eight clocks, or none", "White or in the cover's colour, 12 or 24 hours, with or without the date"));
        col.addView(item(R.drawable.ic_message, "Message icons", "Small icons for new messages, never what they say"));

        addPart(col, "Controls");
        col.addView(item(R.drawable.ic_timer, "Progress bar", "Nine bars in three sizes, with the time left, the full length, or no times"));
        col.addView(item(R.drawable.ic_play, "Buttons", "Pills, Just icons, or Scallop"));

        addPart(col, "Settings");
        addBattery(col);
        col.addView(item(R.drawable.ic_bolt, "When the battery runs low", "Under 30%, tap the line below your music to save until you charge. Under 10%, Afterglow saves by itself. "
                + "Save when low turns that off"));
        if (Lift.isPossible(this)) col.addView(item(R.drawable.ic_lift, "Lift to show", "Pick up your phone and your music is there, paused songs too, also lying in bed. "
                + "If it stops after a few minutes, allow Stay awake in Settings"));
        col.addView(item(R.drawable.ic_bright, "Theme", "Eight colour schemes for this app"));
        col.addView(item(R.drawable.ic_animation, "Opening", "How your music comes in: Glow, Light, Turn, or none"));
        if (Allow.mayOpenInstantly(this)) col.addView(item(R.drawable.ic_layers, "Instant open", "Covers the lock screen while Afterglow opens, so it's faster and doesn't flash. "
                + "Tap it in Settings, and it shows you how. It takes the place of your digital assistant, like Gemini"));
        col.addView(item(R.drawable.ic_update, "Updates", "You get a notification, if you allowed it, and a small icon on the black screen. To look yourself, tap the version at the bottom"));
        col.addView(item(R.drawable.ic_help, "Only your lock screen?", "Some phones keep apps off it. After a few tries, this app shows you where to allow it"));
        addTip(col, "Play a Christmas song. Just try it.");
        return col;
    }

    private void addPart(LinearLayout col, String name) {
        TextView t = heading(name);
        t.setTextColor(ui.primary);
        t.setPadding(dp(16), dp(14), dp(16), 0);
        col.addView(t);
    }

    private void addTip(LinearLayout col, String words) {
        TextView tip = text(words, 13, Fonts.REGULAR, ui.quiet);
        tip.setPadding(dp(16), dp(10), dp(16), 0);
        col.addView(tip);
    }

    private void addGestures(LinearLayout col) {
        col.addView(item(R.drawable.ic_play, "Play a song, press power", "Your music shows on a black screen"));
        col.addView(item(R.drawable.ic_power, "Tap the black part", "To get to your lock screen"));
        col.addView(item(R.drawable.ic_note, "Swipe the cover to skip", "Hold it to open your music app"));
        col.addView(item(R.drawable.ic_volume, "Slide up or down", "Brightness on the left, volume on the right"));
        col.addView(item(R.drawable.ic_eyelid, "Pull down with two fingers", "To shut its eyes. A touch opens them"));
    }

    private void addBattery(LinearLayout col) {
        col.addView(item(R.drawable.ic_leaf, "Save more battery", "Auto off turns the screen off after a while. Energy saver makes it slower and dimmer"));
        String name = "Quick button", why = "On and off, next to Wi-Fi and torch";
        col.addView(Prefs.is(this, Prefs.TILE_ADDED) ? item(R.drawable.ic_tile, name, why)
                : action(R.drawable.ic_tile, name, why, "Add", () -> {
                    popup.dismiss();
                    addQuickButton();
                }));
    }

    /** What this version brought. Shown once after an update. */
    private void showNews() {
        Prefs.setNewsSeen(this, Updater.self(this).getLongVersionCode());
        LinearLayout col = popupColumn("New in " + Updater.self(this).versionName);
        if (Allow.mayOpenInstantly(this)) col.addView(item(R.drawable.ic_layers, "A new Instant open", "Works without accessibility, which some bank apps don't like. Had it on? Turn it on again"));
        if (Allow.mayNotify(this)) col.addView(item(R.drawable.ic_bell, "Hear about updates", "A notification when there's a new version, if you like"));
        col.addView(item(R.drawable.ic_forward, "Android Auto", "Your music also opens with a car connected"));
        col.addView(item(R.drawable.ic_help, "Not on your lock screen?", "If your phone blocks it, the app shows you where to allow it"));
        showPopup(col, "Got it");
    }

    // ---- updates ----

    private void showUpdates() {
        boolean possible = Updater.isPossible(this);
        Release r = possible ? Updater.newer : null;
        update.setVisibility(r == null ? View.GONE : View.VISIBLE);
        if (r != null) {
            Updater.untell(this);
            if (!r.version.equals(Prefs.updateSeen(this))) Prefs.setUpdateSeen(this, r.version);
            LinearLayout card = (LinearLayout) ((LinearLayout) update).getChildAt(0), words = (LinearLayout) card.getChildAt(1);
            ((TextView) words.getChildAt(0)).setText("Afterglow " + r.version + " is here");
            ((TextView) words.getChildAt(1)).setText(Updater.state == Updater.LOADING ? "Downloading, " + Updater.percent + "%"
                    : Updater.state == Updater.INSTALLING ? "Your phone is getting it ready"
                    : Updater.said != null ? Updater.said : "See what's new and update");
            card.getChildAt(2).setVisibility(Updater.state == Updater.IDLE ? View.VISIBLE : View.GONE);
        }
        String version = "Version " + Updater.self(this).versionName;
        versionLine.setText(!possible ? version : version + "  \u00b7  " + (Updater.state == Updater.LOOKING ? "Checking\u2026"
                : r != null ? "Update available" : Updater.said != null ? Updater.said : "Check for updates"));
        versionLine.setClickable(possible);
    }

    private void showUpdate() {
        Release r = Updater.newer;
        if (r == null || Updater.state != Updater.IDLE) return;
        LinearLayout col = popupColumn("New in " + r.version);
        for (String line : r.news) {
            SpannableString point = new SpannableString(line);
            point.setSpan(new BulletSpan(dp(10)), 0, line.length(), 0);
            TextView t = text("", 15, Fonts.REGULAR, ui.on);
            t.setText(point);
            t.setPadding(dp(16), dp(6), dp(16), dp(6));
            col.addView(t);
        }
        TextView note = text("Downloads " + Math.max(1, r.size / 1_000) + " KB from GitHub. Your settings stay as they are.",
                13, Fonts.REGULAR, ui.quiet);
        note.setPadding(dp(16), dp(10), dp(16), 0);
        col.addView(note);
        showPopup(col, "Update", "Later", () -> {
            if (Allow.installsUpdates(this)) Updater.install(this);
            else startActivityForResult(new Intent(this, SetupActivity.class).putExtra(SetupActivity.EXTRA_STEP, SetupActivity.UPDATES), ALLOW_UPDATES);
        });
    }

    @Override protected void onActivityResult(int asked, int result, Intent data) {
        super.onActivityResult(asked, result, data);
        if (asked == ALLOW_UPDATES && Allow.installsUpdates(this) && Updater.newer != null && Updater.state == Updater.IDLE) {
            Updater.install(this); // they had already tapped Update
        }
    }

    private LinearLayout popupColumn(String name) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(8), dp(24), dp(8), 0);
        TextView title = text(name, 23, Fonts.BOLD, ui.on);
        title.setPadding(dp(16), 0, dp(16), dp(8));
        col.addView(title);
        return col;
    }

    private void showPopup(View content, String button) { showPopup(content, button, null, () -> {}); }

    /** Never higher than two thirds of the screen with its buttons; the rest can be scrolled to. */
    private void showPopup(View content, String button, String other, Runnable onClick) {
        if (popup != null) popup.dismiss();
        int most = getResources().getDisplayMetrics().heightPixels * 2 / 3;
        ScrollView s = new ScrollView(this) {
            @Override protected void onMeasure(int w, int h) {
                int room = Math.min(most - dp(64), MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(h));
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST));
            }
        };
        s.addView(content);
        popup = new AlertDialog.Builder(this).setView(s).setPositiveButton(button, (d, which) -> onClick.run())
                .setNegativeButton(other, null).create();
        popup.getWindow().setBackgroundDrawable(shape(ui.card, 28, 28));
        popup.show();
        popup.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ui.primary);
        popup.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(ui.primary);
    }

    private TextView link(String name, Runnable onClick) {
        TextView t = text(name, 13, Fonts.BOLD, ui.primary);
        t.setPadding(dp(14), dp(14), dp(14), dp(14));
        t.setOnClickListener(v -> onClick.run());
        return t;
    }

    private void showLicences() {
        StringBuilder all = new StringBuilder();
        String[] names = {"Google Sans Flex", "Inter (changed)", "Anton (changed)", "Monoton (changed)", "Imbue (changed)",
                "Material Color Utilities"};
        String[] files = {"GoogleSansFlex-OFL.txt", "Inter-OFL.txt", "Anton-OFL.txt", "Monoton-OFL.txt", "Imbue-OFL.txt",
                "material-color-utilities-Apache-2.0.txt"};
        for (int n = 0; n < files.length; n++) {
            String file = files[n];
            try (InputStream in = getAssets().open(file)) {
                all.append(n == 0 ? "" : "\n\n").append(names[n]).append("\n\n")
                        .append(new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
            } catch (IOException e) {
                all.append(file).append(" could not be read");
            }
        }
        TextView t = text(all.toString(), 12, Fonts.REGULAR, ui.on);
        t.setPadding(dp(24), dp(16), dp(24), dp(16));
        showPopup(t, "Close");
    }

    // ---- pieces ----

    /** Rows that read as one card: round outside, tight inside, a hair apart. */
    private LinearLayout group(View... rows) {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < rows.length; i++) {
            GradientDrawable d = shape(ui.card, i == 0 ? 26 : 6, i == rows.length - 1 ? 26 : 6);
            rows[i].setBackground(rows[i].hasOnClickListeners() ? ripple(d) : d);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lp.topMargin = dp(3);
            g.addView(rows[i], lp);
        }
        return g;
    }

    private LinearLayout item(int icon, String name, String detail) {
        ImageView i = new ImageView(this);
        i.setImageResource(icon);
        i.setImageTintList(ColorStateList.valueOf(ui.onSecondaryContainer));
        i.setPadding(dp(9), dp(9), dp(9), dp(9));
        i.setBackground(shape(ui.secondaryContainer, 21, 21));

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(name, 17, Fonts.MEDIUM, ui.on));
        words.addView(text(detail, 14, Fonts.REGULAR, ui.quiet));

        LinearLayout r = row();
        r.setPadding(dp(16), dp(14), dp(18), dp(14));
        r.addView(i, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(16), 0, dp(12), 0);
        r.addView(words, lp);
        return r;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private GradientDrawable shape(int color, int top, int bottom) {
        float t = dp(top), b = dp(bottom);
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadii(new float[]{t, t, t, t, b, b, b, b});
        return d;
    }

    private RippleDrawable ripple(Drawable d) {
        return new RippleDrawable(ColorStateList.valueOf(Scheme.alpha(ui.on, 0x1F)), d, null);
    }

    private TextView text(String s, int sp, int weight, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.text(this, weight));
        return t;
    }

    private void add(LinearLayout col, View v, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        col.addView(v, lp);
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
