package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.PathInterpolator;

/** Two black lids that close over the picture from above and below, and open again. */
final class EyelidsView extends View {
    private final Paint black = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path lid = new Path();
    /** From open, 0, to shut, 1. */
    private float shut;
    private ValueAnimator move;

    EyelidsView(Context c) {
        super(c);
        black.setColor(0xFF000000);
        setVisibility(GONE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Follows the fingers. */
    void setShut(float to) {
        if (move != null) move.cancel();
        show(Math.max(0, Math.min(1, to)));
    }

    void moveTo(float to, Runnable then) {
        if (move != null) move.cancel();
        move = ValueAnimator.ofFloat(shut, to);
        move.setDuration(Math.round(180 + 300 * Math.abs(to - shut)));
        move.setInterpolator(new PathInterpolator(0.3f, 0.15f, 0.2f, 1));
        ValueAnimator mine = move;
        move.addUpdateListener(a -> {
            if (mine != move) return;
            show((float) a.getAnimatedValue());
            if (a.getAnimatedFraction() < 1) return;
            move = null;
            then.run();
        });
        move.start();
    }

    private void show(float to) {
        shut = to;
        setVisibility(to == 0 ? GONE : VISIBLE);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (shut >= 1) {
            canvas.drawColor(0xFF000000);
            return;
        }
        // Like a real eye, the upper lid does most of the way. The edges are round until they meet.
        float meet = h * 0.62f, bend = h * 0.16f * (1 - shut);
        float top = (meet + bend) * shut - bend, bottom = h - (h - meet + bend) * shut + bend;
        lid.rewind();
        lid.lineTo(0, top + bend);
        lid.quadTo(w / 2, top - bend, w, top + bend);
        lid.lineTo(w, 0);
        lid.close();
        canvas.drawPath(lid, black);
        lid.rewind();
        lid.moveTo(0, h);
        lid.lineTo(0, bottom - bend);
        lid.quadTo(w / 2, bottom + bend, w, bottom - bend);
        lid.lineTo(w, h);
        lid.close();
        canvas.drawPath(lid, black);
    }
}
