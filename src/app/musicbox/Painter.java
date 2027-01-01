package app.musicbox;

import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;

/**
 * Draws the box once more in another window, see {@link Cover}. Android keeps a drawing of each view for the window it is
 * in, so here each of them draws itself anew, the way Android would place it.
 */
final class Painter {
    private final Path path = new Path();
    private final Outline outline = new Outline();
    private final Rect edge = new Rect();

    void draw(Canvas c, View v) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0) return;
        int w = v.getWidth(), h = v.getHeight(), before = c.save();
        c.translate(v.getLeft(), v.getTop());
        if (!v.getMatrix().isIdentity()) c.concat(v.getMatrix());
        if (v.getParent() instanceof ViewGroup in && in.getClipChildren()) c.clipRect(0, 0, w, h);
        if (v.getClipToOutline()) clip(c, v);
        // Some draw past their edges, though never by half their size.
        if (v.getAlpha() < 1) c.saveLayerAlpha(-w / 2f, -h / 2f, w * 1.5f, h * 1.5f, Math.round(255 * v.getAlpha()));
        if (v instanceof BoxView box) box.drawHalo(c);
        if (v instanceof ViewGroup group) {
            if (v.getBackground() != null) v.getBackground().draw(c);
            for (int i = 0; i < group.getChildCount(); i++) draw(c, group.getChildAt(i));
        } else {
            c.translate(-v.getScrollX(), -v.getScrollY());
            v.draw(c);
        }
        c.restoreToCount(before);
    }

    private void clip(Canvas c, View v) {
        outline.setEmpty();
        v.getOutlineProvider().getOutline(v, outline);
        if (outline.isEmpty() || !outline.getRect(edge)) return;
        float r = Math.max(0, outline.getRadius());
        path.rewind();
        path.addRoundRect(new RectF(edge), r, r, Path.Direction.CW);
        c.clipPath(path);
    }
}
