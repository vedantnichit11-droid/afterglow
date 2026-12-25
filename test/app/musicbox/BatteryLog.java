package app.musicbox;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Test builds only. Writes the battery's current and what the phone is doing to a file every 10 seconds.
 * It never keeps the phone awake, so it doesn't change what it measures.
 */
final class BatteryLog {
    private static final long EVERY_MS = 10_000, EVERY_SHOWING_MS = 5_000;
    /** The box takes turns, so old and new are measured in the same room, with the same music and battery. */
    private static final long TURN_MS = 180_000;
    private static final String[] TURNS = {"Afterglow as before", "Afterglow at 60 Hz", "Afterglow with Energy saver"};
    private static int turn = -1;
    private static long turnAt;
    /** Readings this soon after a change still belong to what was before. */
    private static final long SETTLE_MS = 30_000, SETTLE_OFF_MS = 70_000;
    /** A longer silence means the phone slept; the reading before it says nothing about the sleep. */
    private static final long GAP_MS = 45_000;
    static final String BOX = "Afterglow showing", DARK = "Afterglow gone dark", OFF = "Screen off", USE = "Using the phone";

    private static Context app;
    private static File file;
    private static boolean listening;
    /** The box while it is on screen. */
    static Activity box;

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final Runnable tick = new Runnable() {
        @Override public void run() {
            sample();
            handler.postDelayed(this, box == null ? EVERY_MS : EVERY_SHOWING_MS);
        }
    };
    private static final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { sample(); }
    };

    private BatteryLog() {}

    private static SharedPreferences prefs() { return app.getSharedPreferences("battery_log", Context.MODE_PRIVATE); }

    /** Carries on with a log that was running when Android restarted the app. */
    static void init(Context c) {
        app = c;
        String path = prefs().getString("file", null);
        if (path != null) file = new File(path);
        if (isOn()) listen();
    }

    static boolean isOn() { return prefs().getBoolean("on", false); }

    static void start() {
        File dir = app.getExternalFilesDir("battery");
        file = new File(dir, "battery-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".csv");
        prefs().edit().putBoolean("on", true).putString("file", file.getPath()).apply();
        write("# " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ", style " + Prefs.style(app) + ", clock "
                + (Prefs.is(app, Prefs.CLOCK) ? Prefs.face(app) : -1) + ", brightness " + Prefs.level(app)
                + ", halo " + Prefs.is(app, Prefs.HALO) + ", auto dim " + Prefs.is(app, Prefs.DIM)
                + ", auto off " + Prefs.offAfter(app) + ", lyrics " + Prefs.is(app, Prefs.LYRICS)
                + ", afterglow on " + Prefs.is(app, Prefs.ENABLED));
        write("time,elapsed_ms,state,playing,plugged,level,charge_uah,current_now,current_avg,temp,volt,cpu_ms,box_brightness");
        listen();
    }

    static void stop() {
        sample();
        prefs().edit().putBoolean("on", false).apply();
        handler.removeCallbacks(tick);
        if (listening) app.unregisterReceiver(changes);
        listening = false;
        turn = -1;
    }

    private static void listen() {
        if (!listening) {
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_POWER_CONNECTED);
            f.addAction(Intent.ACTION_POWER_DISCONNECTED);
            app.registerReceiver(changes, f, Context.RECEIVER_NOT_EXPORTED);
            listening = true;
        }
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    private static boolean playing() { return MediaWatcher.hasAccess(app) && MediaWatcher.playing(app) != null; }

    private static String state(boolean playing) {
        Display d = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        // In a pocket the box's screen is off while the phone still counts as awake.
        if (!app.getSystemService(PowerManager.class).isInteractive() || d.getState() == Display.STATE_OFF) return OFF;
        if (box == null) return USE;
        boolean lit = (box.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
        return playing && !lit ? DARK : playing && turn >= 0 ? TURNS[turn] : BOX;
    }

    static void sample() {
        if (app == null || file == null || !isOn()) return;
        BatteryManager b = app.getSystemService(BatteryManager.class);
        Intent i = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return;
        boolean playing = playing();
        write(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + ',' + SystemClock.elapsedRealtime() + ','
                + state(playing) + ',' + (playing ? 1 : 0) + ',' + i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) + ','
                + i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) + ','
                + b.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) + ','
                + b.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) + ','
                + b.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE) + ','
                + i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) + ',' + i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) + ','
                + Process.getElapsedCpuTime() + ','
                + (box == null ? "" : box.getWindow().getAttributes().screenBrightness));
    }

    private static void takeTurns() {
        if (box == null || !playing()) return;
        if (Prefs.offAfter(app) == Prefs.EACH_SONG) return; // measured as it is
        long now = SystemClock.elapsedRealtime();
        if (turn >= 0 && now - turnAt < TURN_MS) return;
        turn = (turn + 1) % TURNS.length;
        turnAt = now;
        applyTurn();
    }

    /** Also for a box that has just opened. */
    static void applyTurn() {
        if (box == null || turn < 0 || !isOn()) return;
        WindowManager.LayoutParams lp = box.getWindow().getAttributes();
        lp.preferredRefreshRate = turn == 0 ? 0 : 60;
        box.getWindow().setAttributes(lp);
        ((BoxActivity) box).stir();
    }

    private static void write(String line) {
        try (FileWriter w = new FileWriter(file, true)) {
            w.write(line + '\n');
        } catch (IOException e) {
            Log.w("Afterglow", "battery log not written", e);
        }
    }

    // ---- summary ----

    private static final class Part { double ms, uaMs, cpu; }

    /** What the log says so far, in plain words. */
    static String summary() {
        if (file == null || !file.exists()) return "Turn on, unplug the phone, play music and lock it.";
        List<String[]> rows = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(file.toPath())) {
                String[] c = line.split(",", -1);
                if (c.length == 13 && !c[0].equals("time")) rows.add(c);
            }
        } catch (IOException e) {
            return "The log can't be read.";
        }
        if (rows.isEmpty()) return "Starting\u2026";
        double scale = scale(rows);
        Map<String, Part> parts = new LinkedHashMap<>();
        double unplugged = 0, slept = 0;
        int from = -1, to = -1;
        String state = "";
        double since = 0;
        for (int n = 1; n < rows.size(); n++) {
            String[] a = rows.get(n - 1), b = rows.get(n);
            String now = a[2] + (a[2].equals(OFF) && a[3].equals("0") ? ", no music" : "");
            if (!now.equals(state)) {
                state = now;
                since = num(a[1]);
            }
            boolean off = a[2].equals(OFF);
            if (!a[4].equals("0") || !b[4].equals("0")) continue;
            double ms = num(b[1]) - num(a[1]);
            if (ms <= 0) continue; // the phone was restarted
            if (from < 0) from = (int) num(a[5]);
            to = (int) num(b[5]);
            unplugged += ms;
            if (num(a[1]) - since < (off ? SETTLE_OFF_MS : SETTLE_MS)) continue;
            if (ms > GAP_MS && !off) {
                slept += ms;
                continue;
            }
            Part p = parts.computeIfAbsent(state, k -> new Part());
            p.ms += ms;
            // With the screen off, the phone is only awake to be read while it is busy: its own average is fairer.
            p.uaMs += Math.abs(num(off ? b[8] : a[7])) * scale * ms;
            p.cpu += Math.max(0, num(b[11]) - num(a[11]));
        }
        if (unplugged < 1000) {
            return rows.get(rows.size() - 1)[4].equals("0") ? "Logging\u2026" : "Unplug the phone, or there is nothing to measure.";
        }
        String[] last = rows.get(rows.size() - 1);
        double full = num(last[6]) / Math.max(1, num(last[5])) * 100; // microamp hours at 100%
        StringBuilder s = new StringBuilder(time(unplugged) + " unplugged, " + from + "% to " + to + "%");
        for (Map.Entry<String, Part> e : parts.entrySet()) {
            Part p = e.getValue();
            double ua = p.uaMs / p.ms;
            s.append(String.format(Locale.US, "\n%s: %s, %.0f mA", e.getKey(), time(p.ms), ua / 1000));
            if (full > 0) s.append(String.format(Locale.US, ", %.1f%% an hour", ua / full * 100));
        }
        if (slept > 0) s.append("\nAsleep, not measured: ").append(time(slept));
        return s.toString();
    }

    /** Phones report the current in microamps or milliamps. No phone in use draws under 5 milliamps. */
    private static double scale(List<String[]> rows) {
        List<Double> all = new ArrayList<>();
        for (String[] r : rows) if (r[4].equals("0")) all.add(Math.abs(num(r[7])));
        if (all.isEmpty()) return 1;
        Collections.sort(all);
        return all.get(all.size() / 2) < 5_000 ? 1000 : 1;
    }

    private static double num(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String time(double ms) {
        long s = Math.round(ms / 1000);
        return s < 60 ? s + " s" : s / 60 + " min";
    }
}
