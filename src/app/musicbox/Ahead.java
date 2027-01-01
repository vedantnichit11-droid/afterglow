package app.musicbox;

import android.graphics.Bitmap;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Pictures and colours that take a while to make. They are made beside everything else before the song they belong to
 * is shown, so that nothing on the screen has to wait. What isn't there when it is needed is made on the spot.
 */
final class Ahead {
    private static final Map<List<Object>, Object> made = new ConcurrentHashMap<>();
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "ahead"));
    private static volatile int turn;

    private Ahead() {}

    /** Hands it over, so each can be had once. */
    @SuppressWarnings("unchecked")
    static <T> T take(Supplier<T> make, Object... what) {
        Object found = made.remove(List.of(what));
        return found != null ? (T) found : make.get();
    }

    /** Only from what is given to {@link #run}. */
    static void make(Supplier<?> make, Object... what) {
        if (made.containsKey(List.of(what))) return;
        Object o = make.get();
        if (o instanceof Bitmap) ((Bitmap) o).prepareToDraw(); // it goes to the graphics chip in advance as well
        made.put(List.of(what), o);
    }

    /** For what keeps its picture itself. */
    static void soon(Runnable r) { worker.execute(r); }

    /** Whatever was being made for another song isn't needed any more. */
    static void run(List<Runnable> steps) {
        int mine = ++turn;
        worker.execute(() -> {
            if (mine == turn) made.clear();
            for (Runnable r : steps) if (mine == turn) r.run();
        });
    }
}
