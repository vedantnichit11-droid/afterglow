package app.musicbox;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** The clock above the music, in one of eight faces. */
final class ClockView extends LinearLayout {
    static final int PLAIN = 0xFFE6E1E5;

    /** The numbers are stored. 1 and 2 were Elegant and Half words, until 3.17. */
    static final int STACKED = 0, TOWER = 3, NUMERALS = 4, NEON = 5, SLENDER = 6, THIN = 7, STRAIGHT = 8, ONE_BIT = 9;
    /** As they stand in the settings. */
    static final int[] FACES = {STACKED, TOWER, NUMERALS, NEON, SLENDER, THIN, STRAIGHT, ONE_BIT};
    static final String[] NAMES = {"Stacked", null, null, "Tower", "Numerals", "Neon", "Slender", "Light", "Straight", "One bit"};
    /** Leaves room for the big album cover below. */
    private static final float[] SMALL = {0.6f, 1, 1, 0.6f, 0.72f, 0.89f, 0.89f, 0.89f, 0.89f, 0.89f};
    /** Fits a tile of the settings screen. */
    private static final float[] TINY = {0.16f, 1, 1, 0.175f, 0.21f, 0.28f, 0.22f, 0.24f, 0.24f, 0.2f};

    /** Sizes below are for a screen this wide. */
    private static final float DESIGN_DP = 384;
    private static final String[] HOURS = {"twelve", "one", "two", "three", "four", "five", "six", "seven",
            "eight", "nine", "ten", "eleven"};

    private final float unit;
    private final boolean hours24;
    private final List<TextView> texts = new ArrayList<>();
    private Hands hands;
    private Dots dots;
    private TextClock date;

    /** What is drawn here doesn't run by itself as a TextClock does. */
    private final BroadcastReceiver minute = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { showTime(); }
    };

    /** @param small leaves room for the big album cover below */
    ClockView(Context c, int face, boolean small) { this(c, face, small ? SMALL[face] : 1, false); }

    static ClockView sample(Context c, int face) {
        ClockView v = new ClockView(c, face, TINY[face], true);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    /** @param sample only the time, to choose from */
    private ClockView(Context c, int face, float scale, boolean sample) {
        super(c);
        setOrientation(VERTICAL);
        hours24 = Prefs.hours24(c);
        float width = getResources().getDisplayMetrics().widthPixels;
        unit = scale * Math.min(getResources().getDisplayMetrics().density, width / DESIGN_DP);
        float dateGap = 18;
        switch (face) {
            case TOWER:
                time(Fonts.clock(c, "tower.ttf"), 134, "hh", "HH", 0);
                time(Fonts.clock(c, "tower.ttf"), 134, "mm", "mm", 3);
                break;
            case NUMERALS:
                hands = new Hands(c);
                LayoutParams lp = new LayoutParams(Math.round(240 * unit), Math.round(240 * unit));
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                addView(hands, lp);
                break;
            case NEON:
                time(Fonts.clock(c, "neon.ttf"), 92.4f, "h:mm", "HH:mm", 0);
                break;
            case SLENDER:
                time(Fonts.clock(c, "slender.ttf"), 198, "h:mm", "HH:mm", 0);
                break;
            case THIN:
                time(Fonts.flex(c, "'wght' 200, 'wdth' 100, 'ROND' 100"), 146, "h:mm", "HH:mm", 0);
                texts.get(0).setLetterSpacing(-0.04f);
                dateGap = -4; // this font brings its own
                break;
            case STRAIGHT:
                time(Fonts.clock(c, "straight.ttf"), 132, "h:mm", "HH:mm", 0);
                texts.get(0).setLetterSpacing(-0.05f);
                dateGap = 2;
                break;
            case ONE_BIT:
                dots = new Dots(c, Math.max(1, Math.round(3.4f * unit)), sample);
                LayoutParams size = new LayoutParams(Dots.WIDE * dots.cell, Dots.TALL * dots.cell);
                size.gravity = Gravity.CENTER_HORIZONTAL;
                size.topMargin = Math.round(18 * unit);
                addView(dots, size);
                dateGap = 24;
                break;
            default:
                Typeface wide = Fonts.flex(c, "'wght' 900, 'wdth' 125, 'ROND' 100");
                time(wide, 124, "hh", "HH", 0);
                time(wide, 124, "mm", "mm", -49.6f);
                for (TextView t : texts) t.setFontFeatureSettings("tnum"); // lines the digits up
                dateGap = 0; // this font brings its own
        }
        if (!sample && Prefs.is(c, Prefs.DATE)) {
            date = new TextClock(c);
            date.setFormat12Hour("EEEE, d MMMM");
            date.setFormat24Hour("EEEE, d MMMM");
            date.setTextSize(16);
            date.setTypeface(Fonts.text(c, Fonts.MEDIUM));
            date.setGravity(Gravity.CENTER);
            LayoutParams lp = new LayoutParams(-1, -2);
            lp.topMargin = Math.round(dateGap * unit);
            addView(date, lp);
        }
        showTime();
        setColor(PLAIN);
    }

    /** Shrinks the clock if it is taller than the space above the music, as on short phones. */
    float fit(float space) {
        return getMeasuredHeight() <= space ? 1 : Math.max(0.3f, space / getMeasuredHeight());
    }

    void setColor(int color) {
        for (TextView t : texts) t.setTextColor(color);
        if (hands != null) hands.setColor(color);
        if (dots != null) dots.setColor(color);
        if (date != null) date.setTextColor(Scheme.alpha(color, 0xC0));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (hands == null && dots == null) return;
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        getContext().registerReceiver(minute, f, Context.RECEIVER_NOT_EXPORTED);
        showTime();
    }

    @Override protected void onDetachedFromWindow() {
        if (hands != null || dots != null) getContext().unregisterReceiver(minute);
        super.onDetachedFromWindow();
    }

    private void showTime() {
        Calendar now = Calendar.getInstance();
        if (hands != null) hands.setTime(now.get(Calendar.HOUR), now.get(Calendar.MINUTE));
        if (dots == null) return;
        int hour = hours24 ? now.get(Calendar.HOUR_OF_DAY) : now.get(Calendar.HOUR) == 0 ? 12 : now.get(Calendar.HOUR);
        dots.setTime(hours24 ? two(hour) : "" + hour, two(now.get(Calendar.MINUTE)));
    }

    private static String two(int n) { return n < 10 ? "0" + n : "" + n; }

    private void time(Typeface font, float size, String format12, String format24, float gap) {
        TextClock t = new TextClock(getContext());
        // The same for both, so the app's own choice counts and not the phone's.
        t.setFormat12Hour(hours24 ? format24 : format12);
        t.setFormat24Hour(hours24 ? format24 : format12);
        place(t, font, size, gap);
    }

    private void place(TextView t, Typeface font, float size, float gap) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * unit);
        t.setTypeface(font);
        t.setIncludeFontPadding(false);
        t.setMaxLines(1);
        t.setGravity(Gravity.CENTER);
        LayoutParams lp = new LayoutParams(-1, -2);
        lp.topMargin = Math.round(gap * unit);
        addView(t, lp);
        texts.add(t);
    }

    /** A dial of four big numbers. Drawn on a square of 100 by 100. */
    private static final class Hands extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int color, hour, minute;

        Hands(Context c) {
            super(c);
            paint.setTypeface(Fonts.flex(c, "'wght' 800, 'wdth' 100, 'ROND' 100"));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setTextSize(19);
        }

        void setColor(int color) {
            this.color = color;
            invalidate();
        }

        void setTime(int hour, int minute) {
            this.hour = hour;
            this.minute = minute;
            setContentDescription(HOURS[hour] + " " + (minute < 10 ? "oh " : "") + minute);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.scale(getWidth() / 100f, getHeight() / 100f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Scheme.alpha(color, 0x80));
            canvas.drawText("12", 50, 15, paint);
            canvas.drawText("3", 91, 57, paint);
            canvas.drawText("6", 50, 98, paint);
            canvas.drawText("9", 9, 57, paint);
            hand(canvas, hour * 30 + minute / 2f, 17, 6.5f, 0xFF);
            hand(canvas, minute * 6, 28, 3.4f, 0xCC);
        }

        private void hand(Canvas canvas, float angle, float length, float thick, int alpha) {
            paint.setColor(Scheme.alpha(color, alpha));
            paint.setStrokeWidth(thick);
            canvas.save();
            canvas.rotate(angle, 50, 50);
            canvas.drawLine(50, 50, 50, 50 - length, paint);
            canvas.restore();
        }
    }

    /** Pixel digits that thin out into dots, as pictures did on screens with only black and white. */
    private static final class Dots extends View {
        /** In pixels of its own. */
        static final int WIDE = 76, TALL = 42;
        private static final int FADES_AT = 14;
        /** Seven rows of five each. */
        private static final String[] DIGITS = {
                "01110110111101111011110111101101110", "00110011100011000110001100011001111",
                "01110110110001100110011001100011111", "11110000110001101110000110001111110",
                "00111011111101111011111110001100011", "11111110001111000011000111101101110",
                "01110110001100011110110111101101110", "11111000110001100110001100110001100",
                "01110110111101101110110111101101110", "01110110111101101111000110001101110"};
        /** Which of 16 neighbours goes first as it fades, evenly spread. */
        private static final int[] ORDER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};

        final int cell;
        /** In one colour: a tile's. Otherwise the cover's colour only comes in further down. */
        private final boolean even;
        private final Bitmap picture = Bitmap.createBitmap(WIDE, TALL, Bitmap.Config.ARGB_8888);
        private final Paint hard = new Paint(); // no smoothing between the pixels
        private final Rect place = new Rect();
        private String hours = "", minutes = "";
        private int color;

        Dots(Context c, int cell, boolean even) {
            super(c);
            this.cell = cell;
            this.even = even;
            hard.setFilterBitmap(false);
        }

        void setColor(int to) {
            if (to == color) return;
            color = to;
            paint();
        }

        void setTime(String h, String m) {
            if (h.equals(hours) && m.equals(minutes)) return;
            hours = h;
            minutes = m;
            setContentDescription(h + ":" + m);
            paint();
        }

        private void paint() {
            picture.eraseColor(0);
            int big = hours.length() > 1 ? 3 : 4; // pixels to a dot of the letters
            int x = (WIDE - (6 * (hours.length() + 2) + 1) * big) / 2;
            for (int i = 0; i < hours.length(); i++, x += 6 * big) digit(hours.charAt(i) - '0', x, big);
            block(x, 2 * 6, big);
            block(x, 4 * 6, big);
            x += 2 * big;
            for (int i = 0; i < minutes.length(); i++, x += 6 * big) digit(minutes.charAt(i) - '0', x, big);
            invalidate();
        }

        private void digit(int n, int x, int big) {
            for (int i = 0; i < 35; i++) if (DIGITS[n].charAt(i) == '1') block(x + i % 5 * big, i / 5 * 6, big);
        }

        private void block(int left, int top, int big) {
            for (int y = top; y < top + 6; y++) {
                float stays = 1.1f - Math.max(0, y - FADES_AT) / 38f, tinted = Math.max(0, y - 8) / 34f;
                int c = even ? color : Scheme.mix(PLAIN, color, tinted);
                for (int x = left; x < left + big; x++) {
                    if ((ORDER[(y & 3) * 4 + (x & 3)] + 0.5f) / 16 < stays) picture.setPixel(x, y, c);
                }
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            place.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(picture, null, place, hard);
        }
    }
}
