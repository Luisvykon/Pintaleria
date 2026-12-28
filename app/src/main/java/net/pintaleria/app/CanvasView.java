package net.pintaleria.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import net.pintaleria.app.core.FloodFill;
import net.pintaleria.app.core.ShapeSnap;
import net.pintaleria.app.core.StrokeSmoother;
import net.pintaleria.app.core.Symmetry;

/** El lienzo: recibe el S Pen y los dedos, y muestra las capas. */
final class CanvasView extends View {
    enum Tool { BRUSH, ERASER, FILL, PICK, LINE, RECT, ELLIPSE, MOVE }

    interface Host {
        void onColorPicked(int color);
        void onDocChanged();
        void onPenSeen();
        void onCanvasTouched();
        void message(String text);
    }

    private final Host host;
    private Doc doc;
    private StrokeBuffer buffer;
    private final Matrix view = new Matrix(), inverse = new Matrix();
    private boolean fitted;

    Tool tool = Tool.BRUSH;
    Brush brush;
    Brush eraser;
    int color = 0xff1d2a44;
    int symmetry = Symmetry.NONE;
    float stabilizer = 0.35f;
    boolean fingerDraws = true;
    boolean fillShapes = false;

    // regla, en coordenadas del dibujo
    private boolean ruler;
    private float rulerX, rulerY, rulerAngle;
    private int rulerGrab;            // 0 nada, 1 mover, 2 girar
    private float grabDx, grabDy;

    // trazo en curso
    private boolean stroking, erasing, snapping;
    private StrokeSmoother smoother;
    private float[][] sym;
    // figura en curso
    private boolean shaping;
    private float sx0, sy0, sx1, sy1;
    // mover capa
    private final Matrix xform = new Matrix();
    private boolean xformDirty;
    private float lastX, lastY;
    private boolean moving;
    // gestos con dedos
    private boolean gesture, gestureMoved, panning, blocked;
    private int gestureFingers;
    private long gestureStart;
    private float gx, gy, gd, ga;
    private float hoverX, hoverY;
    private boolean hovering;

    private final Paint layerPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint strokePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;

    CanvasView(Context c, Host host) {
        super(c);
        this.host = host;
        dp = getResources().getDisplayMetrics().density;
        setContentDescription("Lienzo de dibujo");
        setFocusable(true);
        setFocusableInTouchMode(true);
        if (android.os.Build.VERSION.SDK_INT >= 33) setAutoHandwritingEnabled(false);
    }

    void setDoc(Doc d) {
        doc = d;
        buffer = new StrokeBuffer(d.w, d.h);
        rulerX = d.w / 2f; rulerY = d.h / 2f;
        fitted = false;
        if (getWidth() > 0) fit();
        invalidate();
    }

    void fit() {
        if (doc == null || getWidth() == 0) return;
        float m = 20 * dp;
        float k = Math.min((getWidth() - 2 * m) / doc.w, (getHeight() - 2 * m) / doc.h);
        view.setScale(k, k);
        view.postTranslate((getWidth() - doc.w * k) / 2, (getHeight() - doc.h * k) / 2);
        view.invert(inverse);
        fitted = true;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { fit(); }

    private float scale() { return view.mapRadius(1f); }

    boolean isRuler() { return ruler; }

    void setRuler(boolean on) {
        ruler = on;
        if (on && doc != null) {
            float[] c = {getWidth() / 2f, getHeight() / 2f};
            inverse.mapPoints(c);
            rulerX = Math.max(0, Math.min(doc.w, c[0]));
            rulerY = Math.max(0, Math.min(doc.h, c[1]));
            rulerAngle = 0;
        }
        invalidate();
    }

    void setTool(Tool t) {
        cancelStroke();
        if (t != tool) applyTransform();
        tool = t;
        invalidate();
    }

    // ---------------------------------------------------------------- dibujo en pantalla

    @Override protected void onDraw(Canvas c) {
        c.drawColor(Ui.WORK);
        if (doc == null) return;
        if (!fitted) fit();
        c.save();
        c.concat(view);
        float px = 1 / scale();
        guide.setStyle(Paint.Style.FILL);
        guide.setColor(0x40000000);
        c.drawRect(-3 * dp * px, -2 * dp * px, doc.w + 3 * dp * px, doc.h + 5 * dp * px, guide);
        c.clipRect(0, 0, doc.w, doc.h);
        guide.setColor(doc.paper);
        c.drawRect(0, 0, doc.w, doc.h, guide);
        Layer act = doc.activeLayer();
        for (Layer l : doc.layers) {
            if (!l.visible) continue;
            layerPaint.setAlpha(l.alpha);
            layerPaint.setBlendMode(Layer.MODES[l.mode]);
            if (l == act && (stroking || shaping)) {
                c.saveLayer(0, 0, doc.w, doc.h, layerPaint);
                c.drawBitmap(l.bmp, 0, 0, null);
                if (stroking) buffer.draw(c, strokePaint());
                else drawShapes(c);
                c.restore();
            } else if (l == act && xformDirty) {
                c.drawBitmap(l.bmp, xform, layerPaint);
            } else c.drawBitmap(l.bmp, 0, 0, layerPaint);
        }
        if (tool == Tool.MOVE) drawMoveFrame(c, px);
        drawSymmetry(c, px);
        c.restore();
        if (ruler) drawRuler(c);
        if (hovering && !stroking) drawHover(c);
    }

    private Paint strokePaint() {
        Brush b = erasing ? eraser : brush;
        strokePaint.setAlpha(Math.round(b.opacity * 255));
        strokePaint.setBlendMode(erasing ? BlendMode.DST_OUT : BlendMode.SRC_OVER);
        return strokePaint;
    }

    private void drawMoveFrame(Canvas c, float px) {
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(2 * dp * px);
        guide.setColor(Ui.ACCENT);
        Path p = new Path();
        p.addRect(0, 0, doc.w, doc.h, Path.Direction.CW);
        p.transform(xform);
        c.drawPath(p, guide);
    }

    private void drawSymmetry(Canvas c, float px) {
        if (symmetry == Symmetry.NONE) return;
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(1.2f * dp * px);
        guide.setColor(0x99ff6b4a);
        float cx = doc.w / 2f, cy = doc.h / 2f, r = doc.w + doc.h;
        if (symmetry == Symmetry.VERTICAL || symmetry == Symmetry.QUAD) c.drawLine(cx, 0, cx, doc.h, guide);
        if (symmetry == Symmetry.HORIZONTAL || symmetry == Symmetry.QUAD) c.drawLine(0, cy, doc.w, cy, guide);
        int n = symmetry == Symmetry.RADIAL6 ? 6 : symmetry == Symmetry.MANDALA8 ? 16 : 0;
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n - Math.PI / 2;
            c.drawLine(cx, cy, cx + (float) (r * Math.cos(a)), cy + (float) (r * Math.sin(a)), guide);
        }
    }

    private static final float RULER_LEN = 330, RULER_H = 64;

    private void drawRuler(Canvas c) {
        float[] o = {rulerX, rulerY};
        view.mapPoints(o);
        c.save();
        c.translate(o[0], o[1]);
        c.rotate((float) Math.toDegrees(rulerAngle));
        float L = RULER_LEN * dp, H = RULER_H * dp;
        guide.setStyle(Paint.Style.FILL);
        guide.setColor(0xd9f3efe6);
        c.drawRoundRect(-L, 0, L, H, 6 * dp, 6 * dp, guide);
        guide.setColor(0xff34363b);
        guide.setStrokeWidth(1.2f * dp);
        for (int i = 0; i * 10 * dp <= L; i++) {
            float len = (i % 5 == 0 ? 14 : 8) * dp;
            c.drawLine(i * 10 * dp, 0, i * 10 * dp, len, guide);
            c.drawLine(-i * 10 * dp, 0, -i * 10 * dp, len, guide);
        }
        guide.setColor(Ui.ACCENT);
        c.drawRect(-L, -1.5f * dp, L, 0, guide);
        c.drawCircle(0, H * 0.62f, 15 * dp, guide);
        c.drawCircle(L * 0.86f, H * 0.62f, 15 * dp, guide);
        guide.setColor(0xff1c1d20);
        guide.setTextAlign(Paint.Align.CENTER);
        guide.setTextSize(11 * dp);
        int deg = Math.round((float) Math.toDegrees(rulerAngle)) % 180;
        if (deg < 0) deg += 180;
        c.drawText(deg + "°", 0, H * 0.62f + 4 * dp, guide);
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(2 * dp);
        float hx = L * 0.86f, hy = H * 0.62f;
        c.drawArc(hx - 7 * dp, hy - 7 * dp, hx + 7 * dp, hy + 7 * dp, -60, 280, false, guide);
        c.restore();
    }

    private void drawHover(Canvas c) {
        if (tool != Tool.BRUSH && tool != Tool.ERASER) return;
        Brush b = tool == Tool.ERASER ? eraser : brush;
        float r = Math.max(2 * dp, b.size * scale() / 2);
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(2.4f * dp);
        guide.setColor(0x66ffffff);
        c.drawCircle(hoverX, hoverY, r, guide);
        guide.setStrokeWidth(1 * dp);
        guide.setColor(0xcc000000);
        c.drawCircle(hoverX, hoverY, r, guide);
    }

    // ---------------------------------------------------------------- entrada

    @Override public boolean onHoverEvent(MotionEvent e) {
        hovering = e.getActionMasked() != MotionEvent.ACTION_HOVER_EXIT;
        hoverX = e.getX(); hoverY = e.getY();
        invalidate();
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (doc == null) return false;
        int a = e.getActionMasked();
        // Samsung usa 211-214 cuando el botón del S Pen está oprimido durante el contacto
        if (a == 211) a = MotionEvent.ACTION_DOWN;
        else if (a == 212) a = MotionEvent.ACTION_UP;
        else if (a == 213) a = MotionEvent.ACTION_MOVE;
        else if (a == 214) a = MotionEvent.ACTION_CANCEL;
        int type = e.getToolType(0);
        boolean pen = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER;
        switch (a) {
            case MotionEvent.ACTION_DOWN:
                requestUnbufferedDispatch(e);
                hovering = false;
                gesture = gestureMoved = panning = blocked = false;
                gestureFingers = 1;
                gestureStart = e.getEventTime();
                host.onCanvasTouched();
                if (pen) host.onPenSeen();
                if (ruler && grabRuler(e.getX(), e.getY())) return true;
                if (!pen && !fingerDraws && tool != Tool.MOVE) {
                    panning = true;
                    lastX = e.getX(); lastY = e.getY();
                    return true;
                }
                boolean erase = type == MotionEvent.TOOL_TYPE_ERASER || e.getActionMasked() == 211
                        || (pen && (e.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0);
                down(e, pen, erase);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (pen || rulerGrab != 0) return true;
                cancelStroke();
                panning = false;
                gesture = true;
                gestureFingers = Math.max(gestureFingers, e.getPointerCount());
                gestureBase(e, -1);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (rulerGrab != 0) moveRuler(e.getX(), e.getY());
                else if (gesture) gestureMove(e);
                else if (panning) {
                    view.postTranslate(e.getX() - lastX, e.getY() - lastY);
                    view.invert(inverse);
                    lastX = e.getX(); lastY = e.getY();
                    invalidate();
                } else move(e, pen);
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (gesture) gestureBase(e, e.getActionIndex());
                return true;
            case MotionEvent.ACTION_UP:
                if (rulerGrab != 0) { rulerGrab = 0; return true; }
                if (gesture) {
                    if (!gestureMoved && e.getEventTime() - gestureStart < 300) {
                        if (gestureFingers == 2) undo(); else if (gestureFingers == 3) redo();
                    }
                    gesture = false;
                } else if (!panning) up(e, pen);
                panning = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancelStroke();
                rulerGrab = 0; gesture = panning = moving = false;
                return true;
            default:
                return true;
        }
    }

    private float[] toDoc(float x, float y) {
        float[] p = {x, y};
        inverse.mapPoints(p);
        return p;
    }

    private boolean canPaint() {
        Layer l = doc.activeLayer();
        if (l.locked) { host.message("La capa «" + l.name + "» está bloqueada"); return false; }
        if (!l.visible) { host.message("La capa «" + l.name + "» está oculta"); return false; }
        return true;
    }

    private void down(MotionEvent e, boolean pen, boolean erase) {
        float[] p = toDoc(e.getX(), e.getY());
        Tool t = erase && tool == Tool.BRUSH ? Tool.ERASER : tool;
        if (t != Tool.PICK && !canPaint()) { blocked = true; return; }
        switch (t) {
            case BRUSH: case ERASER: {
                erasing = t == Tool.ERASER;
                final Brush b = erasing ? eraser : brush;
                sym = Symmetry.transforms(symmetry, doc.w / 2f, doc.h / 2f);
                buffer.begin(b, color);
                snapping = ruler && Math.abs(rulerDistance(e.getX(), e.getY())) < 34 * dp;
                smoother = new StrokeSmoother(stabilizer,
                        (pr, ti) -> b.diameter(pr, ti) * b.spacing,
                        (x, y, pr, ti) -> {
                            float d = b.diameter(pr, ti), al = b.dabAlpha(pr, ti);
                            for (float[] m : sym) buffer.dab(Symmetry.mapX(m, x, y), Symmetry.mapY(m, x, y), d, al);
                        });
                stroking = true;
                feed(e.getX(), e.getY(), e.getPressure(), e.getAxisValue(MotionEvent.AXIS_TILT), pen);
                break;
            }
            case LINE: case RECT: case ELLIPSE:
                sym = Symmetry.transforms(symmetry, doc.w / 2f, doc.h / 2f);
                shaping = true;
                sx0 = sx1 = p[0]; sy0 = sy1 = p[1];
                break;
            case PICK: pick(p); break;
            case MOVE: moving = true; lastX = p[0]; lastY = p[1]; break;
            default: break;
        }
        invalidate();
    }

    private void move(MotionEvent e, boolean pen) {
        if (blocked) return;
        if (stroking) {
            for (int i = 0; i < e.getHistorySize(); i++)
                feed(e.getHistoricalX(i), e.getHistoricalY(i), e.getHistoricalPressure(i),
                        e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, i), pen);
            feed(e.getX(), e.getY(), e.getPressure(), e.getAxisValue(MotionEvent.AXIS_TILT), pen);
        } else {
            float[] p = toDoc(e.getX(), e.getY());
            if (shaping) shapeTo(p);
            else if (tool == Tool.PICK) pick(p);
            else if (moving) {
                xform.postTranslate(p[0] - lastX, p[1] - lastY);
                xformDirty = true;
                lastX = p[0]; lastY = p[1];
            }
        }
        invalidate();
    }

    private void feed(float x, float y, float pressure, float tilt, boolean pen) {
        float[] p = toDoc(x, y);
        if (snapping) p = ShapeSnap.project(p[0], p[1], rulerX, rulerY, rulerAngle);
        // curva suave: los toques ligeros del S Pen responden mejor
        float pr = pen ? (float) Math.pow(Math.max(0, Math.min(1, pressure)), 0.75) : 0.65f;
        smoother.add(p[0], p[1], pr, pen ? tilt : 0);
    }

    private void up(MotionEvent e, boolean pen) {
        if (blocked) { blocked = false; return; }
        if (stroking) {
            smoother.finish();
            stroking = false;
            Rect r = buffer.dirty();
            if (!r.isEmpty()) {
                Layer l = doc.activeLayer();
                doc.recordRegion(l, r);
                buffer.draw(new Canvas(l.bmp), strokePaint());
                changed();
            }
            buffer.clear();
        } else if (shaping) {
            shapeTo(toDoc(e.getX(), e.getY()));
            commitShape();
        } else if (tool == Tool.FILL) {
            float[] p = toDoc(e.getX(), e.getY());
            fillAt((int) Math.floor(p[0]), (int) Math.floor(p[1]));
        }
        moving = false;
        invalidate();
    }

    void cancelStroke() {
        if (stroking && buffer != null) buffer.clear();
        stroking = shaping = moving = false;
        blocked = true;
        invalidate();
    }

    private void pick(float[] p) {
        int c = doc.pick((int) p[0], (int) p[1]);
        if (c != 0) host.onColorPicked(c);
    }

    // ---------------------------------------------------------------- figuras y relleno

    private void shapeTo(float[] p) {
        float[] q = tool == Tool.LINE ? ShapeSnap.line(sx0, sy0, p[0], p[1]) : ShapeSnap.box(sx0, sy0, p[0], p[1]);
        sx1 = q[0]; sy1 = q[1];
    }

    private Path shapePath() {
        Path p = new Path();
        RectF r = new RectF(Math.min(sx0, sx1), Math.min(sy0, sy1), Math.max(sx0, sx1), Math.max(sy0, sy1));
        if (tool == Tool.LINE) { p.moveTo(sx0, sy0); p.lineTo(sx1, sy1); }
        else if (tool == Tool.RECT) p.addRect(r, Path.Direction.CW);
        else p.addOval(r, Path.Direction.CW);
        Path all = new Path();
        Matrix m = new Matrix();
        for (float[] t : sym) {
            m.setValues(new float[]{t[0], t[1], t[2], t[3], t[4], t[5], 0, 0, 1});
            all.addPath(p, m);
        }
        return all;
    }

    private void drawShapes(Canvas c) {
        boolean solid = fillShapes && tool != Tool.LINE;
        fillPaint.setColor(color);
        fillPaint.setAlpha(Math.round(brush.opacity * 255));
        fillPaint.setStyle(solid ? Paint.Style.FILL : Paint.Style.STROKE);
        fillPaint.setStrokeWidth(brush.size);
        fillPaint.setStrokeCap(Paint.Cap.ROUND);
        fillPaint.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(shapePath(), fillPaint);
    }

    private void commitShape() {
        shaping = false;
        if (Math.hypot(sx1 - sx0, sy1 - sy0) < 2) return;
        RectF b = new RectF();
        shapePath().computeBounds(b, true);
        b.inset(-brush.size - 2, -brush.size - 2);
        Rect r = new Rect();
        b.roundOut(r);
        if (!r.intersect(0, 0, doc.w, doc.h)) return;
        Layer l = doc.activeLayer();
        doc.recordRegion(l, r);
        drawShapes(new Canvas(l.bmp));
        changed();
    }

    private void fillAt(int x, int y) {
        if (x < 0 || y < 0 || x >= doc.w || y >= doc.h) return;
        try {
            Layer l = doc.activeLayer();
            int n = doc.w * doc.h;
            int[] ref = new int[n], lay = new int[n];
            Bitmap flat = doc.flatten();
            flat.getPixels(ref, 0, doc.w, 0, 0, doc.w, doc.h);
            flat.recycle();
            l.bmp.getPixels(lay, 0, doc.w, 0, 0, doc.w, doc.h);
            int[] z = FloodFill.fill(ref, lay, doc.w, doc.h, x, y, color | 0xff000000, 56, 3);
            if (z == null) return;
            Rect r = new Rect(z[0], z[1], z[2], z[3]);
            doc.recordRegion(l, r);
            l.bmp.setPixels(lay, r.top * doc.w + r.left, doc.w, r.left, r.top, r.width(), r.height());
            changed();
        } catch (OutOfMemoryError e) {
            host.message("No hay memoria suficiente para rellenar; une algunas capas");
        }
    }

    // ---------------------------------------------------------------- mover capa y ver

    boolean hasTransform() { return xformDirty; }

    void applyTransform() {
        if (!xformDirty || doc == null) return;
        final Layer l = doc.activeLayer();
        final Bitmap before = l.bmp, after = Doc.blank(doc.w, doc.h);
        new Canvas(after).drawBitmap(before, xform, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        l.bmp = after;
        l.savedFile = null;
        xform.reset();
        xformDirty = false;
        doc.history.push(() -> { l.bmp = before; l.savedFile = null; },
                () -> { l.bmp = after; l.savedFile = null; }, 8L * doc.w * doc.h);
        changed();
    }

    private void gestureBase(MotionEvent e, int skip) {
        float x = 0, y = 0; int n = 0;
        float[] xs = new float[2], ys = new float[2];
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i == skip) continue;
            if (n < 2) { xs[n] = e.getX(i); ys[n] = e.getY(i); }
            n++;
        }
        n = Math.min(n, 2);
        for (int i = 0; i < n; i++) { x += xs[i]; y += ys[i]; }
        gx = x / n; gy = y / n;
        gd = n < 2 ? 0 : (float) Math.hypot(xs[1] - xs[0], ys[1] - ys[0]);
        ga = n < 2 ? 0 : (float) Math.atan2(ys[1] - ys[0], xs[1] - xs[0]);
    }

    private void gestureMove(MotionEvent e) {
        float ox = gx, oy = gy, od = gd, oa = ga;
        gestureBase(e, -1);
        if (!gestureMoved) {
            if (Math.hypot(gx - ox, gy - oy) < 9 * dp && Math.abs(gd - od) < 14 * dp) {
                gx = ox; gy = oy; gd = od; ga = oa;
                return;
            }
            gestureMoved = true;
            return;
        }
        float k = od > 1 && gd > 1 ? gd / od : 1;
        if (tool == Tool.MOVE && !doc.activeLayer().locked && doc.activeLayer().visible) {
            float[] a = toDoc(ox, oy), b = toDoc(gx, gy);
            xform.postTranslate(b[0] - a[0], b[1] - a[1]);
            xform.postScale(k, k, b[0], b[1]);
            if (od > 1 && gd > 1) xform.postRotate((float) Math.toDegrees(ga - oa), b[0], b[1]);
            xformDirty = true;
        } else {
            float s = scale() * k;
            if (s < 0.08f || s > 24f) k = 1;
            view.postTranslate(gx - ox, gy - oy);
            view.postScale(k, k, gx, gy);
            view.invert(inverse);
        }
        invalidate();
    }

    // ---------------------------------------------------------------- regla

    private float[] rulerLocal(float x, float y) {
        float[] o = {rulerX, rulerY};
        view.mapPoints(o);
        double c = Math.cos(-rulerAngle), s = Math.sin(-rulerAngle);
        float dx = x - o[0], dy = y - o[1];
        return new float[]{(float) (dx * c - dy * s), (float) (dx * s + dy * c)};
    }

    private float rulerDistance(float x, float y) {
        float[] p = rulerLocal(x, y);
        return Math.abs(p[0]) > (RULER_LEN + 40) * dp ? Float.MAX_VALUE : p[1];
    }

    private boolean grabRuler(float x, float y) {
        float[] p = rulerLocal(x, y);
        float hy = RULER_H * dp * 0.62f;
        if (Math.hypot(p[0] - RULER_LEN * dp * 0.86f, p[1] - hy) < 26 * dp) rulerGrab = 2;
        else if (Math.hypot(p[0], p[1] - hy) < 26 * dp) rulerGrab = 1;
        else return false;
        float[] d = toDoc(x, y);
        grabDx = rulerX - d[0]; grabDy = rulerY - d[1];
        return true;
    }

    private void moveRuler(float x, float y) {
        if (rulerGrab == 1) {
            float[] d = toDoc(x, y);
            rulerX = Math.max(0, Math.min(doc.w, d[0] + grabDx));
            rulerY = Math.max(0, Math.min(doc.h, d[1] + grabDy));
        } else {
            float[] o = {rulerX, rulerY};
            view.mapPoints(o);
            double a = Math.atan2(y - o[1], x - o[0]) - Math.atan2(RULER_H * 0.62, RULER_LEN * 0.86);
            double unit = Math.PI / 12, n = Math.round(a / unit) * unit;
            rulerAngle = (float) (Math.abs(a - n) < Math.toRadians(2) ? n : a);
        }
        invalidate();
    }

    // ---------------------------------------------------------------- acciones

    void undo() {
        cancelStroke();
        if (xformDirty) { xform.reset(); xformDirty = false; host.onDocChanged(); return; }
        if (doc.history.undo()) host.onDocChanged();
    }

    void redo() {
        cancelStroke();
        if (xformDirty) return;
        if (doc.history.redo()) host.onDocChanged();
    }

    private void changed() { host.onDocChanged(); }
}
