package app.musicbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;

/** The settings screen's picture: a dark phone with the real box and clock in it. */
final class HeroView extends ViewGroup implements BoxView.Controls {
    private static final int EDGE_DP = 5, CORNER_DP = 24, TOP_DP = 6, UNDER_BOX_DP = 18, UNDER_PHONE_DP = 18;
    /** Small enough to leave room for the settings under it. */
    private static final float SHARE_OF_SCREEN = 0.34f;
    /** Height of the charging text, which this picture leaves out. */
    private static final int CHARGING_DP = 21;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glass = new Path();
    private Ui ui;
    private int behind;
    private BoxView box;
    private ClockView clock;
    private MessageIcons icons;
    private Song song;
    private int tint = ClockView.PLAIN;
    private float shine = 1, scale = 1;

    /** @param song shown from the start: a sample first would fade over to it, seen as a flash when the theme changes */
    HeroView(Context c, Ui ui, Song song) {
        super(c);
        setUi(ui);
        this.song = song;
        setWillNotDraw(false);
        setContentDescription("Preview");
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(32));
            }
        });
        setClipChildren(false);
        setLevel(Prefs.level(c));
        rebuild();
    }

    /** Starts over with the chosen box style. The clock follows, as its size depends on the style. */
    void rebuild() {
        Context c = getContext();
        if (box != null) removeView(box);
        box = new BoxView(c, Prefs.style(c), Prefs.is(c, Prefs.HALO), this);
        show(song);
        box.setPlaying(true);
        box.setStill();
        box.setSlow(Prefs.is(c, Prefs.SAVER));
        addPicture(box, -1);
        rebuildClock();
    }

    void setUi(Ui u) {
        ui = u;
        setBehind(u.primaryContainer);
    }

    void setBehind(int color) {
        behind = color;
        invalidate();
    }

    void demo() { box.demo(); }

    private Entrance entrance;

    /** Comes out of the dark as the box will. */
    void enter() {
        if (entrance != null) {
            entrance.end();
            removeView(entrance.dark);
        }
        entrance = new Entrance(getContext(), box, clock, icons);
        addPicture(entrance.dark, -1);
        entrance.play(Prefs.entrance(getContext()));
    }

    void rebuildClock() {
        Context c = getContext();
        if (clock != null) removeView(clock);
        clock = new ClockView(c, Prefs.face(c), Prefs.style(c) == BoxView.COVER);
        clock.setVisibility(Prefs.is(c, Prefs.CLOCK) ? VISIBLE : INVISIBLE);
        addPicture(clock, indexOfChild(box)); // a hat may cover a bit of it
        if (icons != null) removeView(icons);
        icons = null;
        if (MessageIcons.wanted(c)) {
            icons = new MessageIcons(c, m -> {});
            icons.show(MessageIcons.samples(c));
            addPicture(icons, -1);
        }
        colorClock();
    }

    /** Reads the settings that don't need new views. */
    void refresh() {
        box.setHalo(Prefs.is(getContext(), Prefs.HALO));
        box.setSlow(Prefs.is(getContext(), Prefs.SAVER));
        colorClock();
    }

    /** @param at -1 for on top of everything */
    private void addPicture(View v, int at) {
        v.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(v, at);
    }

    void show(Song s) {
        song = s;
        box.show(s, s.title == null);
    }

    void setLevel(int level) {
        shine = 0.25f + 0.75f * level / 100;
        invalidate();
    }

    @Override public void colored(Scheme s) {
        tint = s.bright;
        if (clock != null) colorClock();
    }

    private void colorClock() {
        int color = Prefs.is(getContext(), Prefs.TINT) ? tint : ClockView.PLAIN;
        clock.setColor(color);
        if (icons != null) icons.setColor(color);
    }

    @Override public void previous() {}
    @Override public void playOrPause() {}
    @Override public void next() {}
    @Override public void seek(float to) {}

    /** The box is only a picture here: taps go to the preview. */
    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return true; }

    @Override protected void onMeasure(int w, int h) {
        int screen = getResources().getDisplayMetrics().widthPixels;
        int height = Math.round(getResources().getDisplayMetrics().heightPixels * SHARE_OF_SCREEN);
        scale = (height - dp(TOP_DP + UNDER_BOX_DP + UNDER_PHONE_DP)) / (float) clockToBoxBottom();
        setMeasuredDimension(MeasureSpec.getSize(w), height);
        int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        box.measure(MeasureSpec.makeMeasureSpec(BoxActivity.boxWidth(getResources()), MeasureSpec.EXACTLY), free);
        clock.measure(MeasureSpec.makeMeasureSpec(screen, MeasureSpec.EXACTLY), free);
        float fit = clock.fit(clockToBoxBottom() - box.getMeasuredHeight() - dp(BoxActivity.CLOCK_GAP_DP)
                - (icons == null ? 0 : dp(MessageIcons.SPACE_DP)));
        for (View v : new View[]{box, clock}) {
            v.setPivotX(v.getMeasuredWidth() / 2f);
            v.setPivotY(v == box ? v.getMeasuredHeight() : 0);
            v.setScaleX(v == box ? scale : scale * fit);
            v.setScaleY(v == box ? scale : scale * fit);
        }
        if (entrance != null) entrance.dark.measure(MeasureSpec.makeMeasureSpec(Math.round(screen * scale), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        if (icons == null) return;
        icons.measure(MeasureSpec.makeMeasureSpec(screen, MeasureSpec.EXACTLY), free);
        icons.setPivotX(screen / 2f);
        icons.setPivotY(0);
        icons.setScaleX(scale);
        icons.setScaleY(scale);
        icons.setTranslationY(scale * (clock.getMeasuredHeight() * fit + dp(MessageIcons.OFFSET_DP)));
    }

    /** From the top of the clock to the bottom of the box on the real screen, so the picture matches it. */
    private int clockToBoxBottom() {
        int screen = getContext().getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds().height();
        return screen - BoxActivity.clockTop(getResources()) - BoxActivity.columnBottom(getResources())
                - dp(BoxActivity.CHARGING_GAP_DP + CHARGING_DP);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int mid = (r - l) / 2, bottom = getHeight() - dp(UNDER_PHONE_DP + UNDER_BOX_DP), half = box.getMeasuredWidth() / 2;
        box.layout(mid - half, bottom - box.getMeasuredHeight(), mid + half, bottom);
        half = clock.getMeasuredWidth() / 2;
        clock.layout(mid - half, dp(TOP_DP), mid + half, dp(TOP_DP) + clock.getMeasuredHeight());
        if (entrance != null) entrance.dark.layout(mid - entrance.dark.getMeasuredWidth() / 2, 0, mid + entrance.dark.getMeasuredWidth() / 2 + 1, getHeight());
        if (icons != null) icons.layout(mid - half, dp(TOP_DP), mid + half, dp(TOP_DP) + icons.getMeasuredHeight());
    }

    /** The phone's screen, or its frame when drawn a little bigger. Its top is cut off by the picture. */
    private void drawPhone(Canvas canvas, int color, int extra) {
        float mid = getWidth() / 2f, half = getResources().getDisplayMetrics().widthPixels * scale / 2 + extra;
        paint.setColor(color);
        canvas.drawRoundRect(mid - half, -dp(80), mid + half, getHeight() - dp(UNDER_PHONE_DP) + extra,
                dp(CORNER_DP) + extra, dp(CORNER_DP) + extra, paint);
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(behind);
        drawPhone(canvas, ui.dark ? 0xFF2B2A2D : 0xFF3A393C, dp(EDGE_DP));
        drawPhone(canvas, 0xFF000000, 0);
    }

    /** Brightness is a black veil: fading the box itself would cut its halo off at the edges. */
    @Override protected void dispatchDraw(Canvas canvas) {
        // The glow stops where the phone's screen does.
        float mid = getWidth() / 2f, half = getResources().getDisplayMetrics().widthPixels * scale / 2;
        glass.rewind();
        glass.addRoundRect(mid - half, -dp(80), mid + half, getHeight() - dp(UNDER_PHONE_DP),
                dp(CORNER_DP), dp(CORNER_DP), Path.Direction.CW);
        canvas.save();
        canvas.clipPath(glass);
        super.dispatchDraw(canvas);
        canvas.restore();
        drawPhone(canvas, Math.round(255 * (1 - shine)) << 24, 0);
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** Nobody touches the screen: the wave and the cover go on, but at a pace that costs less. */
    void setSlow(boolean on) { box.setSlow(on); }
}
