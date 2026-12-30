package app.musicbox;

import android.app.PendingIntent;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/** A quiet row under the date: one small icon for each app with something new, or a new Afterglow. Never what it says. */
final class MessageIcons extends LinearLayout {
    /** An app's newest notification. */
    static final class Message {
        /** The app, the same for all its notifications. */
        final String app;
        /** For those who can't see the icon. */
        final String label;
        final String key;
        final Drawable icon;
        final PendingIntent open;
        /** Goes away once opened. */
        final boolean clears;

        Message(String app, String label, String key, Drawable icon, PendingIntent open, boolean clears) {
            this.app = app;
            this.label = label;
            this.key = key;
            this.icon = icon;
            this.open = open;
            this.clears = clears;
        }
    }

    private static final int MOST = 3;
    /** The icons are small, but the area to tap reaches well past them: a near miss would close the box. */
    private static final int ICON_DP = 18, TAP_WIDTH_DP = 36, HEIGHT_DP = 40, GAP_DP = 8;
    /** Kept free under the clock while the icons are on, so it stays the same size when one arrives. */
    static final int SPACE_DP = ICON_DP + GAP_DP;
    /** From the bottom of the date to the top of this view. */
    static final int OFFSET_DP = GAP_DP - (HEIGHT_DP - ICON_DP) / 2;

    private final Consumer<Message> opener;
    private List<Message> messages = new ArrayList<>();
    private List<String> shown;
    private int color = ClockView.PLAIN;

    /** Only together with a clock. */
    static boolean wanted(Context c) { return Prefs.is(c, Prefs.MESSAGES) && Prefs.is(c, Prefs.CLOCK); }

    MessageIcons(Context c, Consumer<Message> opener) {
        super(c);
        this.opener = opener;
        setGravity(Gravity.CENTER);
        setMinimumHeight(dp(HEIGHT_DP));
    }

    /** Stand-ins, for pictures of the box. */
    static List<Message> samples(Context c) {
        return Arrays.asList(new Message("1", "Sample", "", c.getDrawable(R.drawable.ic_message), null, false),
                new Message("2", "Sample", "", c.getDrawable(R.drawable.ic_mail), null, false));
    }

    void show(List<Message> list) {
        messages = list;
        List<String> apps = new ArrayList<>();
        for (Message m : list) apps.add(m.app);
        if (apps.equals(shown)) return;
        List<String> before = shown;
        shown = apps;
        removeAllViews();
        for (int n = 0; n < Math.min(MOST, list.size()); n++) {
            int at = n;
            ImageView i = new ImageView(getContext());
            i.setImageDrawable(list.get(n).icon);
            i.setPadding(dp((TAP_WIDTH_DP - ICON_DP) / 2), dp((HEIGHT_DP - ICON_DP) / 2),
                    dp((TAP_WIDTH_DP - ICON_DP) / 2), dp((HEIGHT_DP - ICON_DP) / 2));
            i.setContentDescription(list.get(n).label);
            i.setOnClickListener(v -> { if (at < messages.size()) opener.accept(messages.get(at)); });
            addView(i, new LayoutParams(dp(TAP_WIDTH_DP), dp(HEIGHT_DP)));
            if (before != null && !before.contains(apps.get(n))) fadeIn(i);
        }
        if (list.size() > MOST) {
            // Not a button: a tap here goes to the lock screen, which has them all.
            TextView more = new TextView(getContext());
            more.setText("+" + (list.size() - MOST));
            more.setTextSize(13);
            more.setTypeface(Fonts.text(getContext(), Fonts.MEDIUM));
            more.setPadding(dp(5), 0, dp(9), 0);
            addView(more);
        }
        setColor(color);
    }

    private static void fadeIn(View v) {
        v.setAlpha(0);
        v.animate().alpha(1).setDuration(600);
    }

    /** The clock's colour, a little quieter than the date. */
    void setColor(int color) {
        this.color = color;
        int quiet = Scheme.alpha(color, 0xA0);
        for (int n = 0; n < getChildCount(); n++) {
            View v = getChildAt(n);
            if (v instanceof ImageView) ((ImageView) v).setImageTintList(ColorStateList.valueOf(quiet));
            else ((TextView) v).setTextColor(quiet);
        }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
