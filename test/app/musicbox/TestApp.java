package app.musicbox;

import android.app.Activity;
import android.app.Application;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Test builds only (build.ps1 -Test): puts a Battery log switch on the settings screen. The app's own code is unchanged. */
public class TestApp extends Application {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable refresh;

    @Override public void onCreate() {
        super.onCreate();
        BatteryLog.init(this);
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityPostCreated(Activity a, Bundle b) { if (a instanceof MainActivity) addSwitch(a); }
            @Override public void onActivityStarted(Activity a) {
                if (!(a instanceof BoxActivity)) return;
                BatteryLog.box = a;
                BatteryLog.applyTurn();
                BatteryLog.sample();
            }
            @Override public void onActivityStopped(Activity a) {
                if (BatteryLog.box != a) return;
                BatteryLog.box = null;
                BatteryLog.sample();
            }
            @Override public void onActivityResumed(Activity a) {
                if (a instanceof MainActivity && refresh != null) handler.post(refresh);
            }
            @Override public void onActivityPaused(Activity a) {
                if (a instanceof MainActivity && refresh != null) handler.removeCallbacks(refresh);
            }
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
    }

    /** First in the list under the picture. */
    private void addSwitch(Activity a) {
        Ui ui = new Ui(a);
        float d = a.getResources().getDisplayMetrics().density;
        int pad = Math.round(16 * d);

        TextView title = text(a, "Battery log (test)", 15, Fonts.MEDIUM, ui.on);
        TextView detail = text(a, BatteryLog.summary(), 13, Fonts.REGULAR, ui.quiet);
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(title);
        words.addView(detail);

        M3Switch on = new M3Switch(a, ui, BatteryLog.isOn());
        on.setContentDescription("Battery log");
        on.setOnCheckedChangeListener((v, checked) -> {
            if (checked) BatteryLog.start();
            else BatteryLog.stop();
            detail.setText(BatteryLog.summary());
        });

        LinearLayout card = new LinearLayout(a);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(pad, pad * 3 / 4, pad, pad * 3 / 4);
        GradientDrawable back = new GradientDrawable();
        back.setColor(ui.card);
        back.setCornerRadius(18 * d);
        card.setBackground(back);
        card.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(-2, -2);
        right.setMarginStart(pad * 3 / 4);
        card.addView(on, right);

        ViewGroup page = (ViewGroup) ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
        LinearLayout col = (LinearLayout) ((ViewGroup) page.getChildAt(1)).getChildAt(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = pad * 3 / 4;
        col.addView(card, 0, lp);

        refresh = new Runnable() {
            @Override public void run() {
                detail.setText(BatteryLog.summary());
                handler.postDelayed(this, 5_000);
            }
        };
    }

    private static TextView text(Activity a, String s, int sp, int weight, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.text(a, weight));
        return t;
    }
}
