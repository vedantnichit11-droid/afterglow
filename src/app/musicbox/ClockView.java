package app.musicbox;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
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

/** The clock above the music, in one of seven faces. */
final class ClockView extends LinearLayout {
    static final int PLAIN = 0xFFE6E1E5;

    static final int STACKED = 0, ELEGANT = 1, HALF_WORDS = 2, TOWER = 3, NUMERALS = 4, NEON = 5, SLENDER = 6;
    static final String[] NAMES = {"Stacked", "Elegant", "Half words", "Tower", "Numerals", "Neon", "Slender"};
    /** Light of the whole screen compared with Elegant, measured over six albums. */
    static final float[] LIGHT = {1.23f, 1, 1, 1.17f, 0.93f, 1.06f, 1.12f};
    /** Leaves room for the big album cover below. */
    private static final float[] SMALL = {0.6f, 0.89f, 0.66f, 0.6f, 0.72f, 0.89f, 0.89f};
    /** Fits a tile of the settings screen. */
    private static final float[] TINY = {0.16f, 0.29f, 0.21f, 0.175f, 0.21f, 0.28f, 0.22f};

    /** Sizes below are for a screen this wide. */
    private static final float DESIGN_DP = 384;
    private static final String[] HOURS = {"twelve", "one", "two", "three", "four", "five", "six", "seven",
            "eight", "nine", "ten", "eleven"};

    private final float unit;
    private final boolean hours24;
    private final List<TextView> texts = new ArrayList<>();
    private TextView word;
    private Hands hands;
    private TextClock date;

    /** Word and hands don't run by themselves as a TextClock does. */
    private final BroadcastReceiver minute = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { showTime(); }
    };

    /** @param small leaves room for the big album cover below */
    ClockView(Context c, int face, boolean small) { this(c, face, small ? SMALL[face] : 1, true); }

    static ClockView sample(Context c, int face) {
        ClockView v = new ClockView(c, face, TINY[face], false);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    private ClockView(Context c, int face, float scale, boolean withDate) {
        super(c);
        setOrientation(VERTICAL);
        hours24 = Prefs.hours24(c);
        float width = getResources().getDisplayMetrics().widthPixels;
        unit = scale * Math.min(getResources().getDisplayMetrics().density, width / DESIGN_DP);
        float dateGap = 18;
        switch (face) {
            case ELEGANT:
                time(Fonts.clock(c, "elegant.ttf"), 120.5f, "h:mm", "HH:mm", 0);
                break;
            case HALF_WORDS:
                word = new TextView(c);
                // Room for the tail of the g in "eight", taken back by the digits below.
                word.setPadding(0, 0, 0, Math.round(24 * unit));
                place(word, Fonts.clock(c, "elegant.ttf"), 110, 0);
                time(Fonts.clock(c, "elegant.ttf"), 128, "mm", "mm", -12);
                break;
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
            default:
                Typeface wide = Fonts.flex(c, "'wght' 900, 'wdth' 125, 'ROND' 100");
                time(wide, 124, "hh", "HH", 0);
                time(wide, 124, "mm", "mm", -49.6f);
                for (TextView t : texts) t.setFontFeatureSettings("tnum"); // lines the digits up
                dateGap = 0; // this font brings its own
        }
        if (withDate) {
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
        if (date != null) date.setTextColor(Scheme.alpha(color, 0xC0));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (word == null && hands == null) return;
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        getContext().registerReceiver(minute, f, Context.RECEIVER_NOT_EXPORTED);
        showTime();
    }

    @Override protected void onDetachedFromWindow() {
        if (word != null || hands != null) getContext().unregisterReceiver(minute);
        super.onDetachedFromWindow();
    }

    private void showTime() {
        Calendar now = Calendar.getInstance();
        if (word != null) word.setText(HOURS[now.get(Calendar.HOUR)]);
        if (hands != null) hands.setTime(now.get(Calendar.HOUR), now.get(Calendar.MINUTE));
    }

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
}
