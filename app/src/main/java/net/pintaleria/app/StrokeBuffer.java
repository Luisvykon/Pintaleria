package net.pintaleria.app;

import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/** El trazo en curso, en mosaicos: solo se redibuja la parte que cambió y por eso no se retrasa. */
final class StrokeBuffer {
    private static final int T = 256;
    private final int w, h, cols, rows;
    private final Bitmap[] tiles;
    private final Canvas[] canvases;
    private final List<Integer> used = new ArrayList<>();
    private final boolean[] isUsed;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint plain = new Paint(Paint.FILTER_BITMAP_FLAG), grainPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final RectF bounds = new RectF();
    private Brush brush;

    StrokeBuffer(int w, int h) {
        this.w = w; this.h = h;
        grainPaint.setBlendMode(BlendMode.DST_IN);
        cols = (w + T - 1) / T; rows = (h + T - 1) / T;
        tiles = new Bitmap[cols * rows];
        canvases = new Canvas[cols * rows];
        isUsed = new boolean[cols * rows];
    }

    void begin(Brush b, int color) {
        clear();
        brush = b;
        paint.setColor(color | 0xff000000);
    }

    void dab(float x, float y, float d, float alpha) {
        float q = d / 2 + 1;
        if (x + q < 0 || y + q < 0 || x - q > w || y - q > h) return;
        r.set(x - d / 2, y - d / 2, x + d / 2, y + d / 2);
        if (bounds.isEmpty()) bounds.set(x - q, y - q, x + q, y + q);
        else bounds.union(x - q, y - q, x + q, y + q);
        paint.setAlpha(Math.max(1, Math.min(255, Math.round(alpha * 255))));
        int x0 = Math.max(0, (int) ((x - q) / T)), x1 = Math.min(cols - 1, (int) ((x + q) / T));
        int y0 = Math.max(0, (int) ((y - q) / T)), y1 = Math.min(rows - 1, (int) ((y + q) / T));
        for (int ty = y0; ty <= y1; ty++) for (int tx = x0; tx <= x1; tx++) {
            Canvas c = tile(tx, ty);
            if (brush.shape == 0) c.drawCircle(x, y, d / 2, paint);
            else c.drawBitmap(Brush.mask(brush.shape, d), null, r, paint);
        }
    }

    private Canvas tile(int tx, int ty) {
        int i = ty * cols + tx;
        if (tiles[i] == null) {
            tiles[i] = Doc.blank(T, T);
            canvases[i] = new Canvas(tiles[i]);
            canvases[i].translate(-tx * T, -ty * T);
        }
        if (!isUsed[i]) { isUsed[i] = true; used.add(i); }
        return canvases[i];
    }

    void draw(Canvas c, Paint p) {
        if (brush == null || brush.grain == 0) { tiles(c, p); return; }
        // la textura queda fija al papel: es un mosaico del mismo tamaño que los del trazo
        c.saveLayer(0, 0, w, h, p);
        tiles(c, plain);
        Bitmap g = Brush.grainTile(brush.grain);
        for (int i : used) c.drawBitmap(g, (i % cols) * T, (i / cols) * T, grainPaint);
        c.restore();
    }

    private void tiles(Canvas c, Paint p) {
        for (int i : used) c.drawBitmap(tiles[i], (i % cols) * T, (i / cols) * T, p);
    }

    /** Zona tocada por el trazo, recortada al lienzo. */
    Rect dirty() {
        Rect o = new Rect();
        bounds.roundOut(o);
        if (!o.intersect(0, 0, w, h)) o.setEmpty();
        return o;
    }

    void clear() {
        for (int i : used) { tiles[i].eraseColor(Color.TRANSPARENT); isUsed[i] = false; }
        used.clear();
        bounds.setEmpty();
    }
}
