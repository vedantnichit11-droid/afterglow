package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The music box itself, used on the dark screen and, smaller, on the settings screen. */
final class BoxView extends LinearLayout {
    /** Filled with the cover's colour. */
    static final int FILLED = 0;
    /** Black with a coloured edge. */
    static final int OUTLINED = 1;
    /** Big cover, no box. */
    static final int COVER = 2;
    static final String[] STYLE_NAMES = {"Filled", "Outlined", "Cover"};

    interface Controls {
        void previous();
        void playOrPause();
        void next();
        /** 0..1 */
        void seek(float to);
        /** Called whenever the colours change, many times during a fade. */
        void colored(Scheme s);
        /** The cover was turned over, or back. */
        /** The cover starts to turn over to the lyrics. */
        default void turning() {}
        default void flipped(boolean toLyrics) {}
        /** The cover was held. Returns whether there is a music app to open. */
        default boolean openPlayer() { return false; }
        /** The buttons went away, or came back. */
        default void quieted(boolean quiet) {}
    }

    private final int style, buttons;
    private final Controls controls;
    private final float d = getResources().getDisplayMetrics().density;
    private final GradientDrawable shape = new GradientDrawable();
    private final Glow glow = new Glow(getResources());
    private final LinearLayout top;
    private final CoverView cover;
    /** Holds the cover and, on its back, the lyrics. */
    private final ArtView art;
    private final LyricsView lyrics;
    /** Only for Christmas songs, as is the snow, which isn't in the box but on all of the screen. */
    private final HatView hat;
    private SnowView snow;
    private final TextView title, artist, played, left;
    private final LinearLayout names;
    private ValueAnimator oldNames;
    /** Which times to show, and whether the bar has the text's colour. */
    private final int times;
    private final boolean plainBar;
    /** The next song, while the last one's cover is still on its way out. */
    private Song waiting;
    private final WaveView line;
    private final MorphButton prev, play, next;

    private Scheme scheme;
    private ValueAnimator fade;
    private long length, at;
    /** Of the cover, see setShaded. */
    private static final float MOST_LIGHT = 0.3f;
    private float shade = 1;
    private boolean slow, snowing, halo, playing, stateShown, shaded, calm, flipped, turnable;
    /** Buttons hidden; a finger is down; this touch only brings the buttons back. */
    private boolean quiet, touched, swallow;

    BoxView(Context c, int style, boolean halo, Controls controls) {
        super(c);
        this.style = style;
        buttons = Prefs.buttons(c);
        this.halo = halo;
        this.controls = controls;
        boolean big = style == COVER;
        setOrientation(VERTICAL);
        setWillNotDraw(false); // the halo is drawn here even when there is no background
        setClickable(true); // a near miss on a button must not close the box

        title = text(big ? 22 : 18, Fonts.BOLD);
        artist = text(big ? 16 : 14, Fonts.MEDIUM);
        for (TextView t : new TextView[]{title, artist}) {
            // Too long to fit: scroll through once, then rest.
            t.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            t.setMarqueeRepeatLimit(1);
            t.setHorizontalFadingEdgeEnabled(true);
            t.setSelected(true);
            // Always as tall as at full size, so a smaller title moves nothing.
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.addOnLayoutChangeListener((v, l, tp, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) t.post(this::fitNames); });
        }
        names = new LinearLayout(c);
        names.setOrientation(VERTICAL);
        names.addView(title, new LayoutParams(-1, height(title)));
        names.addView(artist, new LayoutParams(-1, height(artist)));

        cover = new CoverView(c, Prefs.cover(c), dp(big ? 32 : 18));
        if (Prefs.is(c, Prefs.ANIMATION)) cover.animateIt();
        lyrics = new LyricsView(c, Prefs.cover(c), dp(32));
        lyrics.setVisibility(INVISIBLE);
        art = new ArtView(c, big, discWay(), new ArtView.Gestures() {
            @Override public void tapped() { if (turnable) flip(); }
            @Override public boolean held() { return controls.openPlayer(); }
            @Override public void swiped(boolean toNext) {
                if (toNext) controls.next();
                else controls.previous();
            }
            @Override public void scrolled(float dy) { if (flipped) lyrics.dragBy(dy); }
            @Override public void flung(float speed) { if (flipped) lyrics.fling(speed); }
            @Override public void left() {
                Song song = waiting;
                waiting = null;
                if (song != null) show(song, false);
            }
            @Override public void entering() { cover.settle(); }
            @Override public void pulled(float share) { cover.setPull(share); }
        });
        cover.setContentDescription("Album cover");
        cover.setOnLongClickListener(v -> controls.openPlayer());
        art.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        if (big) art.addView(lyrics, new FrameLayout.LayoutParams(-1, -1));
        hat = new HatView(c, Prefs.cover(c), !big, dp(big ? 32 : 18), cover);
        art.addView(hat, new FrameLayout.LayoutParams(-1, -1));
        top = new LinearLayout(c);
        // A swiped cover leaves its place, and while turning its near edge is a little taller than it.
        top.setClipChildren(false);
        setClipChildren(false);
        setClipToPadding(false);
        if (big) {
            top.setOrientation(VERTICAL);
            top.setGravity(Gravity.CENTER_HORIZONTAL);
            title.setGravity(Gravity.CENTER);
            artist.setGravity(Gravity.CENTER);
            top.addView(art, new LayoutParams(dp(236), dp(236)));
            art.setCameraDistance(12_000 * d);
            LayoutParams namesLp = new LayoutParams(-1, -2);
            namesLp.topMargin = dp(18);
            top.addView(names, namesLp);
        } else {
            setPadding(dp(18), dp(18), dp(18), dp(18));
            shape.setCornerRadius(dp(32));
            setBackground(shape);
            top.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams coverLp = new LayoutParams(dp(68), dp(68));
            coverLp.setMarginEnd(dp(14));
            top.addView(art, coverLp);
            top.addView(names, new LayoutParams(0, -2, 1));
        }
        addView(top, new LayoutParams(-1, -2));

        times = Prefs.times(c);
        plainBar = Prefs.is(c, Prefs.PLAIN_BAR);
        played = text(12, Fonts.MEDIUM);
        left = text(12, Fonts.MEDIUM);
        line = new WaveView(c, (to, done) -> {
            showTimes((long) (to * length));
            if (done) controls.seek(to);
        });
        LayoutParams lineLp = new LayoutParams(-1, dp(34));
        lineLp.topMargin = dp(6);
        addView(line, lineLp);

        LinearLayout under = new LinearLayout(c);
        for (TextView t : new TextView[]{played, left}) t.setFontFeatureSettings("tnum");
        left.setGravity(Gravity.END);
        under.addView(played, new LayoutParams(0, -2, 1));
        under.addView(left, new LayoutParams(0, -2, 1));
        LayoutParams timesLp = new LayoutParams(-1, -2);
        timesLp.topMargin = -dp(4);
        addView(under, timesLp);

        boolean icons = buttons == MorphButton.ICONS, scallop = buttons == MorphButton.SCALLOP;
        int side = icons || scallop ? MorphButton.SIZE : MorphButton.CORNER;
        float rest = side == MorphButton.SIZE ? 1 : 28, pressed = side == MorphButton.SIZE ? 0.88f : 10;
        prev = new MorphButton(c, icons ? R.drawable.ic_rewind : R.drawable.ic_prev, "Previous song",
                side, rest, pressed, icons ? 38 : 24, 56, controls::previous);
        play = new MorphButton(c, R.drawable.ic_pause, "Pause",
                scallop ? MorphButton.WAVES : side, playRest(true), scallop ? 0.3f : pressed,
                icons ? 46 : scallop ? 32 : 24, scallop ? 72 : 56, controls::playOrPause);
        next = new MorphButton(c, icons ? R.drawable.ic_forward : R.drawable.ic_next, "Next song",
                side, rest, pressed, icons ? 38 : 24, 56, controls::next);
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false); // the scallop is taller than the row, so that nothing else moves for it
        row.addView(prev, scallop ? new LayoutParams(dp(56), dp(56)) : new LayoutParams(0, dp(56), 1));
        LayoutParams playLp = scallop ? new LayoutParams(dp(72), dp(72)) : new LayoutParams(0, dp(56), 1.7f);
        playLp.setMargins(dp(scallop ? 30 : 8), 0, dp(scallop ? 30 : 8), 0);
        row.addView(play, playLp);
        row.addView(next, scallop ? new LayoutParams(dp(56), dp(56)) : new LayoutParams(0, dp(56), 1));
        LayoutParams rowLp = new LayoutParams(-1, dp(56));
        rowLp.topMargin = dp(12);
        addView(row, rowLp);
    }

    /** What the play button looks like when nobody presses it. See MorphButton. */
    private float playRest(boolean playing) {
        return buttons == MorphButton.ICONS ? 1 : buttons == MorphButton.SCALLOP ? playing ? 1 : 0 : playing ? 20 : 28;
    }

    /** Lets a tap turn the cover over. Only the big cover has room for lyrics. */
    void allowLyrics() {
        if (style != COVER) return;
        turnable = true;
        cover.allowBack();
        cover.setOnClickListener(v -> flip());
        lyrics.setOnClickListener(v -> flip());
        cover.setContentDescription("Album cover, tap for lyrics");
        lyrics.setContentDescription("Lyrics, tap for the album cover");
    }

    boolean isFlipped() { return flipped; }

    void showLyrics(Lyrics l) { lyrics.show(l); }

    void improveLyrics(Lyrics l) { lyrics.improve(l); }

    /** It stays lying on what has a straight upper edge, until someone touches that. */
    void setSnow(SnowView v) {
        snow = v;
        int shape = Prefs.cover(getContext());
        boolean disc = shape == CoverArt.CD || shape == CoverArt.SCALLOP;
        if (style == COVER) {
            float radius = shape == CoverArt.CASE ? 4 * d : shape == CoverArt.SHADOW ? 20 * d : dp(32);
            hat.setSnow(v, v.addLedge(art, radius, () -> (!disc || flipped) && art.getTranslationX() == 0 && art.getRotationY() == 0, SnowView.ITSELF));
        } else {
            v.addLedge(this, dp(32), () -> true, SnowView.BEHIND); // or it would lie on the hat
        }
        if (buttons == MorphButton.ICONS || buttons == MorphButton.SCALLOP) return;
        for (MorphButton b : new MorphButton[]{prev, play, next}) v.addLedge(b, dp(b == play ? 20 : 28), () -> !b.isPressed() && b.getAlpha() == 1, SnowView.FRONT); // it falls off when the button fades away
    }

    void stopLyrics() { lyrics.stop(); }

    private void flip() {
        if (!flipped) controls.turning();
        art.flip(flipped, () -> {
            flipped = !flipped;
            cover.setBack(flipped);
            line.setAlong(snowing || cover.isTurning());
            hat.setBack(flipped);
            art.setDisc(discWay()); // a CD now comes out from behind the lyrics
            cover.setVisibility(flipped && !cover.hasBack() ? INVISIBLE : VISIBLE);
            cover.setImportantForAccessibility(flipped ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            lyrics.setVisibility(flipped ? VISIBLE : INVISIBLE);
            controls.flipped(flipped);
        });
    }

    /** How far a disc goes in pixels, or 0 if a swipe moves the whole cover. */
    private float discWay() {
        boolean big = style == COVER;
        return cover.hasDisc() ? dp(big ? 236 : 68) * CoverView.discWay(big) : 0;
    }

    // ---- the quiet view ----

    boolean isTouched() { return touched; }

    boolean isQuiet() { return quiet; }

    /** Fades everything but the song and its line. Nothing moves, so it can come back in place. */
    void setQuiet(boolean on) {
        if (quiet == on) return;
        quiet = on;
        if (!on) showTimes(at);
        for (View v : new View[]{played, left, prev, next}) fade(v, !on);
        fade(play, !on || !playing); // a paused song can always be started again
        controls.quieted(on);
    }

    static void fade(View v, boolean in) { v.animate().alpha(in ? 1 : 0).setDuration(in ? 180 : 600); }

    /** A touch on something hidden only brings it back. But who aims at the pause button or the cover means it. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touched = true;
            swallow = quiet && !isOn(art, e) && !isOn(line, e) && !isOn(play, e)
                    && !(isSeen(prev) && (isOn(prev, e) || isOn(next, e))); // they take a moment to fade
            setQuiet(false);
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            touched = false;
        }
        return swallow || super.dispatchTouchEvent(e);
    }

    private static boolean isSeen(View v) { return v.getAlpha() > 0.4f; }

    /** Fingers land a little lower than they aim. Below the buttons is the outside, which closes the box. */
    private static final int MISSED_DP = 20, NEAR_DP = 40;

    /** How far below its row a touch is that was surely meant for a button, or less than 0 above it, where the scallop reaches. */
    float missedBy(float x, float y) {
        Rect row = placeOf(prev);
        for (View v : new View[]{prev, play, next}) {
            Rect r = placeOf(v);
            if (x < r.left || x >= r.right) continue;
            if (y >= row.bottom && y < r.bottom + dp(MISSED_DP)) return y - row.bottom + dp(4);
            if (y >= r.top && y < row.top) return y - row.top - dp(4);
        }
        return 0;
    }

    /** Too close to the buttons to be meant for the outside. */
    boolean isNearButtons(float x, float y) {
        Rect r = placeOf(play);
        return y >= r.top && y < r.bottom + dp(NEAR_DP) && x >= -dp(MISSED_DP) && x < getWidth() + dp(MISSED_DP);
    }

    private boolean isOn(View v, MotionEvent e) { return placeOf(v).contains((int) e.getX(), (int) e.getY()); }

    private Rect placeOf(View v) {
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        offsetDescendantRectToMyCoords(v, r);
        return r;
    }

    /** Whether up and down on this place is free: not on the bar and buttons, nor on lyrics, which scroll. */
    boolean isFreeAt(float x, float y) {
        if (x < 0 || y < 0 || x >= getWidth() || y >= getHeight()) return true;
        return y < placeOf(line).top && !(flipped && placeOf(art).contains((int) x, (int) y));
    }

    boolean isPainted() { return scheme != null; }

    /** The cover was swiped away, and no other has come yet. */
    boolean isBetweenSongs() { return art.isAway(); }

    /** The next song will come, but takes a while. */
    void keepWaiting() { art.keepWaiting(); }

    /** Swiping back only took this song to its beginning. */
    void startedOver() { art.arrive(); }

    boolean hasCover() { return cover.cover() != null; }

    boolean isShowing(String t) { return t != null && t.contentEquals(title.getText()); }

    /**
     * Gets ready for a song beside everything else.
     * @param then to show it, also when there is nothing to do
     */
    void prepare(Song song, Runnable then) {
        Bitmap next = song.cover, last = cover.cover();
        if (!isPainted() || next == null || last == next) {
            then.run();
            return;
        }
        List<Runnable> first = new ArrayList<>(), later = new ArrayList<>(), all = new ArrayList<>();
        first.add(() -> Ahead.make(() -> Scheme.of(next, false, style == FILLED), "scheme", next, style));
        first.add(() -> Ahead.make(() -> Glow.average(next), "glow", next));
        cover.plan(next, Wear.of(song), first, later);
        boolean[] known = {false}; // players often send the same picture again
        all.add(() -> known[0] = same(next, last));
        for (Runnable r : first) all.add(() -> { if (!known[0]) r.run(); });
        all.add(then);
        for (Runnable r : later) all.add(() -> { if (!known[0]) r.run(); });
        Ahead.run(all);
    }

    void show(Song song, boolean sample) {
        if (art.isLeaving()) { // comes with left()
            waiting = song;
            return;
        }
        String name = song.title != null ? song.title : sample ? "Your song here" : "Unknown song";
        boolean another = !isShowing(name);
        if (another && scheme != null) fadeNames();
        set(title, name);
        line.setSong(name.hashCode());
        set(artist, song.artist != null ? song.artist : sample ? "Artist" : "");
        artist.setVisibility(artist.length() > 0 ? VISIBLE : style == COVER ? INVISIBLE : GONE); // the big cover stays where it is
        fitNames();
        boolean christmas = Christmas.is(song);
        hat.wear(christmas, art.isOutOfSight() || !Prefs.is(getContext(), Prefs.ANIMATION));
        if (another && !art.isOutOfSight()) hat.hop();
        if (snow != null) snow.setOn(christmas, another);
        snowing = christmas && snow != null;
        setSlow(slow);
        if (scheme != null && same(song.cover, cover.cover())) {
            if (!another) return;
            cover.relight(); // the next song of the same album
            if (!art.arrive()) cover.again();
            return;
        }
        cover.show(song.cover, scheme != null, another, Wear.of(song));
        line.setAlong(snowing || cover.isTurning());
        Scheme to = song.cover == null ? Scheme.of(null, sample, style == FILLED)
                : Ahead.take(() -> Scheme.of(song.cover, sample, style == FILLED), "scheme", song.cover, style);
        glow.show(song.cover, to.outline, scheme != null);
        if (shaded) setShaded(true); // the cover came late
        fadeTo(to);
        art.arrive();
    }

    /** The last song's names fade away on top, while the new ones come up from just below. */
    private void fadeNames() {
        if (oldNames != null) oldNames.end();
        if (!isShown() || names.getWidth() == 0 || names.getHeight() == 0) return;
        Bitmap b = Bitmap.createBitmap(names.getWidth(), names.getHeight(), Bitmap.Config.ARGB_8888);
        names.draw(new Canvas(b));
        BitmapDrawable old = new BitmapDrawable(getResources(), b);
        Rect place = placeOf(names);
        getOverlay().add(old);
        oldNames = ValueAnimator.ofFloat(0, 1);
        oldNames.setDuration(420);
        oldNames.setInterpolator(null);
        oldNames.addUpdateListener(a -> {
            float at = (float) a.getAnimatedValue(), away = Motion.SOFT.getInterpolation(Math.min(1, at / 0.5f));
            float come = Motion.SOFT.getInterpolation(Math.max(0, (at - 0.2f) / 0.8f));
            old.setAlpha(Math.round(255 * (1 - away)));
            old.setBounds(place.left, place.top - Math.round(dp(5) * away), place.right, place.bottom - Math.round(dp(5) * away));
            names.setAlpha(come);
            names.setTranslationY(dp(7) * (1 - come));
            if (at == 1) getOverlay().remove(old);
        });
        names.setAlpha(0);
        oldNames.start();
    }

    /** Players hand over a new copy of the same cover every time. */
    private static boolean same(Bitmap a, Bitmap b) { return a == b || a != null && b != null && a.sameAs(b); }

    /** Of one line at its full size. */
    private static int height(TextView t) {
        t.setLayoutParams(new LayoutParams(-2, -2)); // a TextView can't be measured without
        t.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
        return t.getMeasuredHeight();
    }

    /** A long name gets up to a quarter smaller before it has to scroll. */
    private void fitNames() {
        fit(title, style == COVER ? 22 : 18);
        fit(artist, style == COVER ? 16 : 14);
    }

    private void fit(TextView t, float most) {
        int room = t.getWidth();
        if (room == 0) return;
        float now = t.getTextSize(), full = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, most, getResources().getDisplayMetrics());
        float needed = t.getPaint().measureText(t.getText().toString()) * full / now + d;
        float wanted = full * Math.max(0.75f, Math.min(1, room / needed));
        if (Math.abs(wanted - now) > 0.5f) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, wanted);
    }

    /** Scrolling a long name takes as much power as minutes of the slow wave, so it isn't done for every song. */
    void setScrolling(boolean on) {
        title.setSelected(on);
        artist.setSelected(on);
    }

    /** Leaves unchanged text alone, so a long title doesn't start scrolling again. */
    private static void set(TextView t, String s) {
        if (!s.contentEquals(t.getText())) t.setText(s);
    }

    void setPlaying(boolean on) {
        if (stateShown && playing == on) return; // players repeat themselves every few seconds
        stateShown = true;
        playing = on;
        play.setIcon(on ? R.drawable.ic_pause : R.drawable.ic_play);
        play.setContentDescription(on ? "Pause" : "Play");
        play.setRest(playRest(on));
        move();
        if (quiet) fade(play, !on);
    }

    /** Slows the wave and the cover down to save battery, while they still look alive. */
    void setSlow(boolean on) {
        slow = on;
        line.setSlow(on);
        cover.setSlow(on && !snowing); // with snow there is a new picture each time anyway
        line.setAlong(snowing || cover.isTurning());
    }

    /** Shows the cover's animation right away. */
    void demo() { cover.demo(); }

    private void move() {
        line.setWaving(playing && !calm);
        cover.setPlaying(playing && !calm);
        if (snow != null) snow.setFalling(playing && !calm);
    }

    /**
     * A white cover gives off seven times the light of a dark one, and light is what this kind of screen
     * spends its power on. So bright covers get darker, and dark ones stay as they are.
     */
    void setShaded(boolean on) {
        shaded = on;
        Bitmap b = cover.cover();
        float light = on && b != null ? Glow.light(b) : 0;
        float to = light <= MOST_LIGHT ? 1 : Math.max(0.7f, (float) Math.pow(MOST_LIGHT / light, 1 / 2.2));
        if (to == shade) return;
        shade = to;
        cover.animate().alpha(to).setDuration(on ? 1_500 : 180);
    }

    /** Stops the wave and the cover to save battery. */
    void setCalm(boolean on) {
        calm = on;
        move();
    }

    /** @param speed 1 is normal, 0 when the song stands still */
    void setTime(long at, long length, float speed) {
        this.length = length;
        if (line.isBusy()) return;
        if (flipped) lyrics.setTime(at, speed);
        if (length <= 0) line.setProgress(0, 0);
        else line.setProgress(Math.max(0, Math.min(at, length)) / (float) length, speed / length);
        this.at = at;
        if (!quiet) showTimes(at); // hidden numbers would still cost a new picture every second
    }

    /** For pictures: a made-up song standing at its middle. */
    void setStill() {
        length = 210_000;
        line.setStill(0.5f);
        showTimes(length / 2);
    }

    private void showTimes(long at) {
        int visibility = length > 0 && times != Prefs.NO_TIMES ? VISIBLE : INVISIBLE; // keeps its place, or the cover would move
        played.setVisibility(visibility);
        left.setVisibility(visibility);
        if (visibility != VISIBLE) return;
        long now = Math.max(0, Math.min(at, length)) / 1000;
        set(played, clock(now));
        set(left, times == Prefs.TOTAL ? clock(length / 1000) : "-" + clock(length / 1000 - now));
    }

    private static String clock(long s) {
        return s < 3600 ? String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    void setSeekable(boolean on) { line.setSeekable(on); }

    void setHalo(boolean on) {
        halo = on;
        invalidate();
    }

    private void fadeTo(Scheme to) {
        if (fade != null) fade.cancel();
        if (scheme == null) {
            paint(to);
            return;
        }
        Scheme from = scheme;
        fade = ValueAnimator.ofFloat(0, 1);
        fade.setDuration(650);
        fade.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            glow.setMix(f);
            paint(Scheme.mix(from, to, f));
        });
        fade.start();
    }

    private void paint(Scheme s) {
        scheme = s;
        shape.setColor(s.container);
        if (style == OUTLINED) shape.setStroke(dp(2), s.outline);
        title.setTextColor(s.on);
        artist.setTextColor(s.quiet);
        played.setTextColor(s.quiet);
        left.setTextColor(s.quiet);
        line.setColors(plainBar ? s.on : s.active, s.track, s.on, s.first, s.second, s.third);
        cover.setColors(style == FILLED ? s.tonal : s.track, s.active);
        lyrics.setColors(s.tonal, s.active, s.quiet);
        cover.setCard(s.tonal);
        boolean icons = buttons == MorphButton.ICONS;
        prev.setColors(icons ? 0 : s.tonal, icons ? s.on : s.active);
        next.setColors(icons ? 0 : s.tonal, icons ? s.on : s.active);
        play.setColors(icons ? 0 : s.accent, icons ? s.on : s.onAccent);
        controls.colored(s);
        invalidate();
    }

    /** How much of the halo is there, see enter. */
    private float glowing = 1;

    /** The cover's light. */
    int light() { return scheme == null ? 0xFFFFFFFF : scheme.bright; }

    /**
     * Comes out of the dark: first the halo, then the cover, and then the rest from top to bottom.
     * @param kind one of the Entrance kinds @param ms since it began, far more than it takes for all of it
     */
    void enter(int kind, float ms) {
        boolean each = kind == Entrance.GLOW || kind == Entrance.TURN, big = style == COVER;
        glowing = each ? Entrance.part(ms, 20, 330) : 1;
        float come = kind == Entrance.LIGHT ? Entrance.part(ms, 30, 320) : each ? Entrance.part(ms, 0, 320) : 1;
        float size = kind == Entrance.LIGHT ? 0.95f + 0.05f * come : each ? 0.86f + 0.14f * come : 1;
        // The cover itself isn't faded, or its coloured shadow would be cut off: the dark over it goes away instead.
        if (big) { // a card is as large as the settings' small picture of it says
            art.setScaleX(size);
            art.setScaleY(size);
            art.setRotationY(kind == Entrance.TURN ? -88 * (1 - Motion.SPRING.getInterpolation(Math.min(1, ms / 350))) : 0);
            View[] rest = {names, line, (View) played.getParent(), (View) play.getParent()};
            for (int i = 0; i < rest.length; i++) {
                float in = each ? Entrance.part(ms, 40 + 25 * i, 230) : 1;
                rest[i].setAlpha(in);
                rest[i].setTranslationY(dp(12) * (1 - in));
            }
        }
        invalidate();
    }

    /** The halo goes under everything, and past this view's edges. */
    @Override public void draw(Canvas canvas) {
        drawHalo(canvas);
        super.draw(canvas);
    }

    void drawHalo(Canvas canvas) {
        if (halo && glowing > 0) {
            float x = getWidth() / 2f, y = style == COVER ? top.getTop() + art.getTop() + art.getHeight() / 2f : getHeight() / 2f;
            glow.draw(canvas, x, y, glowing);
        }
    }

    private TextView text(int sp, int weight) {
        TextView t = new TextView(getContext());
        t.setTextSize(sp);
        t.setTypeface(Fonts.text(getContext(), weight));
        t.setSingleLine(true);
        return t;
    }

    private int dp(float v) { return Math.round(v * d); }
}
