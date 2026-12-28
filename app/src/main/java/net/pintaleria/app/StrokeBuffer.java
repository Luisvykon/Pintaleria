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
import java.util.Random;

/** El trazo en curso, en mosaicos: solo se redibuja la parte que cambió y por eso no se retrasa. */
final class StrokeBuffer {
    private static final int T = 256;
    private final int w, h, cols, rows;
    private final Bitmap[] tiles;
    private final Canvas[] canvases;
    private final List<Integer> used = new ArrayList<>();
    private final boolean[] isUsed;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint plain = new Paint(Paint.FILTER_BITMAP_FLAG), inPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final RectF bounds = new RectF();
    private Brush brush;
    private int color;
    private Bitmap selection;
    private final Random rnd = new Random();
    private final float[] hsv = new float[3];
    private float lastX, lastY, heading;
    private boolean moved;

    StrokeBuffer(int w, int h) {
        this.w = w; this.h = h;
        inPaint.setBlendMode(BlendMode.DST_IN);
        cols = (w + T - 1) / T; rows = (h + T - 1) / T;
        tiles = new Bitmap[cols * rows];
        canvases = new Canvas[cols * rows];
        isUsed = new boolean[cols * rows];
    }

    void begin(Brush b, int color, Bitmap selection) {
        clear();
        brush = b;
        this.color = color;
        this.selection = selection;
        moved = false;
        heading = 0;
        paint.setColor(color | 0xff000000);
    }

    /** Una marca del pincel, repetida según la simetría. Las variaciones al azar son iguales en todas las copias. */
    void stamp(float x, float y, float pressure, float tilt, float[][] sym) {
        Brush b = brush;
        float d = b.diameter(pressure, tilt), al = b.dabAlpha(pressure, tilt), ang = b.angle;
        if (b.angleMode == Brush.RANDOM) ang += rnd.nextFloat() * 6.2832f;
        else if (b.angleMode == Brush.FOLLOW) {
            if (moved && Math.hypot(x - lastX, y - lastY) > 0.3) heading = (float) Math.atan2(y - lastY, x - lastX);
            ang += heading;
        }
        lastX = x; lastY = y; moved = true;
        if (b.sizeJitter > 0) d *= 1 - b.sizeJitter * rnd.nextFloat();
        if (b.scatter > 0) {
            double a = rnd.nextFloat() * 6.2832, r = Math.sqrt(rnd.nextFloat()) * b.scatter * b.size;
            x += (float) (r * Math.cos(a)); y += (float) (r * Math.sin(a));
        }
        if (b.hueJitter > 0) {
            Color.colorToHSV(color, hsv);
            hsv[0] = (hsv[0] + (rnd.nextFloat() - 0.5f) * 720 * b.hueJitter + 720) % 360;
            hsv[2] = Math.max(0, Math.min(1, hsv[2] * (0.88f + 0.24f * rnd.nextFloat())));
            paint.setColor(Color.HSVToColor(hsv));
        }
        float c = (float) Math.cos(ang), s = (float) Math.sin(ang);
        for (float[] m : sym) {
            float a = b.angleMode == 0 ? 0 : (float) Math.toDegrees(Math.atan2(m[3] * c + m[4] * s, m[0] * c + m[1] * s));
            dab(m[0] * x + m[1] * y + m[2], m[3] * x + m[4] * y + m[5], d, al, a);
        }
    }

    private void dab(float x, float y, float d, float alpha, float degrees) {
        float q = (degrees == 0 ? d / 2 : d * 0.72f) + 1;
        if (x + q < 0 || y + q < 0 || x - q > w || y - q > h) return;
        r.set(x - d / 2, y - d / 2, x + d / 2, y + d / 2);
        if (bounds.isEmpty()) bounds.set(x - q, y - q, x + q, y + q);
        else bounds.union(x - q, y - q, x + q, y + q);
        paint.setAlpha(Math.max(1, Math.min(255, Math.round(alpha * 255))));
        int x0 = Math.max(0, (int) ((x - q) / T)), x1 = Math.min(cols - 1, (int) ((x + q) / T));
        int y0 = Math.max(0, (int) ((y - q) / T)), y1 = Math.min(rows - 1, (int) ((y + q) / T));
        for (int ty = y0; ty <= y1; ty++) for (int tx = x0; tx <= x1; tx++) {
            Canvas c = tile(tx, ty);
            if (brush.shape == 0) { c.drawCircle(x, y, d / 2, paint); continue; }
            if (degrees != 0) { c.save(); c.rotate(degrees, x, y); }
            c.drawBitmap(Brush.mask(brush.shape, d), null, r, paint);
            if (degrees != 0) c.restore();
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
        if (brush == null || (brush.grain == 0 && selection == null)) { tiles(c, p); return; }
        c.saveLayer(0, 0, w, h, p);
        tiles(c, plain);
        if (brush.grain > 0) {
            // la textura queda fija al papel: es un mosaico del mismo tamaño que los del trazo
            Bitmap g = Brush.grainTile(brush.grain);
            for (int i : used) c.drawBitmap(g, (i % cols) * T, (i / cols) * T, inPaint);
        }
        if (selection != null) c.drawBitmap(selection, 0, 0, inPaint);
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
