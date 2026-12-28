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
import net.pintaleria.app.core.Smudge;
import net.pintaleria.app.core.StrokeSmoother;
import net.pintaleria.app.core.Symmetry;

/** El lienzo: recibe el S Pen y los dedos, y muestra las capas. */
final class CanvasView extends View {
    enum Tool { BRUSH, ERASER, SMUDGE, BLUR, FILL, PICK, SELECT, LINE, RECT, ELLIPSE, MOVE }

    interface Host {
        void onColorPicked(int color);
        void onDocChanged();
        void onPenSeen();
        void onCanvasTouched();
        void message(String text);
    }

    static final int SEL_RECT = 0, SEL_LASSO = 1, SEL_WAND = 2;
    static final int RULER_OFF = 0, RULER_LINE = 1, RULER_CIRCLE = 2, RULER_RADIAL = 3;

    private final Host host;
    private Doc doc;
    private StrokeBuffer buffer;
    private final Matrix view = new Matrix(), inverse = new Matrix();
    private boolean fitted, flipped;

    Tool tool = Tool.BRUSH;
    Brush brush, eraser, smudge, blur;
    int color = 0xff1d2a44;
    int symmetry = Symmetry.NONE;
    float stabilizer = 0.35f;
    boolean fingerDraws = true;
    boolean fillShapes = false;
    boolean longPressPicks = true;
    int fillTolerance = 56;
    int selShape = SEL_LASSO, selMode = 0;    // modo: 0 nueva, 1 agregar, 2 quitar
    boolean perspective = false;

    // regla, en coordenadas del dibujo
    private int ruler = RULER_OFF;
    private float rulerX, rulerY, rulerAngle;
    private int rulerGrab;            // 0 nada, 1 mover, 2 girar
    private float grabDx, grabDy;
    private float strokeRadius, strokeAngle;

    // trazo en curso
    private boolean stroking, erasing, snapping, smudging;
    private StrokeSmoother smoother;
    private float[][] sym;
    private Smudge finger;
    private Bitmap beforeSmudge;
    private int[] patch;
    private final Rect smudged = new Rect();
    // figura o selección en curso
    private boolean shaping, lassoing;
    private float sx0, sy0, sx1, sy1;
    private Path lasso;
    // mover capa
    private final Matrix xform = new Matrix();
    private boolean xformDirty;
    private Bitmap floating, resting;
    private float lastX, lastY;
    private boolean moving;
    private int corner = -1;
    private RectF frame;
    private int frameOf;
    // vista previa de un filtro
    private Bitmap preview;
    // gestos con dedos
    private boolean gesture, gestureMoved, panning, blocked, turning;
    private int gestureFingers;
    private long gestureStart;
    private float gx, gy, gd, ga, twist;
    private float hoverX, hoverY;
    private boolean hovering;
    // tomar color dejando quieta la punta
    private boolean quickPick;
    private float downX, downY, pickX, pickY;
    private final Runnable holdPick = this::startQuickPick;

    private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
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
        float m = 14 * dp;
        float k = Math.min((getWidth() - 2 * m) / doc.w, (getHeight() - 2 * m) / doc.h);
        view.setScale(k, k);
        view.postTranslate((getWidth() - doc.w * k) / 2, (getHeight() - doc.h * k) / 2);
        if (flipped) view.postScale(-1, 1, getWidth() / 2f, getHeight() / 2f);
        view.invert(inverse);
        fitted = true;
        invalidate();
    }

    /** Espejo solo de la vista, para revisar proporciones; el dibujo no cambia. */
    void flipView() {
        flipped = !flipped;
        view.postScale(-1, 1, getWidth() / 2f, getHeight() / 2f);
        view.invert(inverse);
        invalidate();
    }

    boolean isFlipped() { return flipped; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { fit(); }

    private float scale() { return view.mapRadius(1f); }

    int ruler() { return ruler; }

    void setRuler(int type) {
        ruler = type;
        if (type != RULER_OFF && doc != null) {
            float[] c = toDoc(getWidth() / 2f, getHeight() / 2f);
            rulerX = Math.max(0, Math.min(doc.w, c[0]));
            rulerY = Math.max(0, Math.min(doc.h, c[1]));
            rulerAngle = docAngle(0);
        }
        invalidate();
    }

    void setTool(Tool t) {
        cancelStroke();
        if (t != tool) applyTransform();
        tool = t;
        frame = null;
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
        c.drawRect(-3 * dp * px, -3 * dp * px, doc.w + 3 * dp * px, doc.h + 3 * dp * px, guide);
        c.clipRect(0, 0, doc.w, doc.h);
        guide.setColor(doc.paper);
        c.drawRect(0, 0, doc.w, doc.h, guide);
        boolean special = stroking || shaping || preview != null || xformDirty;
        doc.render(c, special ? doc.activeLayer() : null, this::paintActive);
        if (doc.selection != null && !xformDirty) {
            c.saveLayer(0, 0, doc.w, doc.h, null);
            c.drawColor(0x593a62c8);
            c.drawBitmap(doc.selection, 0, 0, Doc.outside());
            c.restore();
        }
        if (lassoing) drawLasso(c, px);
        if (tool == Tool.MOVE) drawMoveFrame(c, px);
        drawSymmetry(c, px);
        c.restore();
        if (ruler != RULER_OFF) drawRuler(c);
        if (quickPick || (tool == Tool.PICK && pickX > 0 && moving)) drawPick(c);
        else if (hovering && !stroking) drawHover(c);
    }

    /** Contenido de la capa activa mientras se está cambiando. */
    private void paintActive(Canvas c) {
        Bitmap b = doc.activeLayer().bmp;
        if (preview != null) { c.drawBitmap(preview, 0, 0, null); return; }
        if (xformDirty) {
            if (floating != null) {
                c.drawBitmap(resting, 0, 0, null);
                c.drawBitmap(floating, xform, smooth);
            } else c.drawBitmap(b, xform, smooth);
            return;
        }
        c.drawBitmap(b, 0, 0, null);
        if (stroking && !smudging) buffer.draw(c, strokePaint());
        else if (shaping) drawShapes(c);
    }

    private Paint strokePaint() {
        Brush b = erasing ? eraser : brush;
        strokePaint.setAlpha(Math.round(b.opacity * 255));
        strokePaint.setBlendMode(erasing ? BlendMode.DST_OUT : doc.activeLayer().alphaLock ? BlendMode.SRC_ATOP : BlendMode.SRC_OVER);
        return strokePaint;
    }

    private void line(Canvas c, Path p, float px) {
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(3 * dp * px);
        guide.setColor(0xaaffffff);
        c.drawPath(p, guide);
        guide.setStrokeWidth(1.4f * dp * px);
        guide.setColor(0xff2447a8);
        c.drawPath(p, guide);
    }

    private void drawLasso(Canvas c, float px) { line(c, selectionPath(), px); }

    private Path selectionPath() {
        Path p = new Path();
        if (selShape == SEL_LASSO) p.set(lasso);
        else p.addRect(Math.min(sx0, sx1), Math.min(sy0, sy1), Math.max(sx0, sx1), Math.max(sy0, sy1), Path.Direction.CW);
        return p;
    }

    private void drawMoveFrame(Canvas c, float px) {
        float[] q = corners();
        if (q == null) return;
        Path p = new Path();
        p.moveTo(q[0], q[1]);
        for (int i = 1; i < 4; i++) p.lineTo(q[i * 2], q[i * 2 + 1]);
        p.close();
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(2 * dp * px);
        guide.setColor(Ui.ACCENT);
        c.drawPath(p, guide);
        for (int i = 0; i < 4; i++) {
            guide.setStyle(Paint.Style.FILL);
            guide.setColor(Ui.ACCENT);
            c.drawCircle(q[i * 2], q[i * 2 + 1], 9 * dp * px, guide);
            guide.setColor(perspective ? Ui.INK : Color.WHITE);
            c.drawCircle(q[i * 2], q[i * 2 + 1], 5.5f * dp * px, guide);
        }
    }

    private void drawSymmetry(Canvas c, float px) {
        if (symmetry == Symmetry.NONE) return;
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(1.2f * dp * px);
        guide.setColor(0x99ff6b4a);
        float cx = doc.w / 2f, cy = doc.h / 2f;
        if (symmetry == Symmetry.VERTICAL || symmetry == Symmetry.QUAD) c.drawLine(cx, 0, cx, doc.h, guide);
        if (symmetry == Symmetry.HORIZONTAL || symmetry == Symmetry.QUAD) c.drawLine(0, cy, doc.w, cy, guide);
        rays(c, cx, cy, symmetry == Symmetry.RADIAL6 ? 6 : symmetry == Symmetry.MANDALA8 ? 16 : 0);
    }

    private void rays(Canvas c, float cx, float cy, int n) {
        float r = doc.w + doc.h;
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n - Math.PI / 2;
            c.drawLine(cx, cy, cx + (float) (r * Math.cos(a)), cy + (float) (r * Math.sin(a)), guide);
        }
    }

    private static final float RULER_LEN = 330, RULER_H = 64;

    private void drawRuler(Canvas c) {
        float[] o = {rulerX, rulerY};
        view.mapPoints(o);
        if (ruler != RULER_LINE) {
            c.save();
            c.concat(view);
            c.clipRect(0, 0, doc.w, doc.h);
            guide.setStyle(Paint.Style.STROKE);
            guide.setStrokeWidth(1.2f * dp / scale());
            guide.setColor(0x883a62c8);
            if (ruler == RULER_RADIAL) rays(c, rulerX, rulerY, 24);
            else for (int r = 100; r < doc.w + doc.h; r += 100) c.drawCircle(rulerX, rulerY, r, guide);
            c.restore();
            guide.setStyle(Paint.Style.FILL);
            guide.setColor(Ui.ACCENT);
            c.drawCircle(o[0], o[1], 16 * dp, guide);
            guide.setColor(Ui.INK);
            guide.setStrokeWidth(2 * dp);
            c.drawLine(o[0] - 7 * dp, o[1], o[0] + 7 * dp, o[1], guide);
            c.drawLine(o[0], o[1] - 7 * dp, o[0], o[1] + 7 * dp, guide);
            return;
        }
        c.save();
        c.translate(o[0], o[1]);
        c.rotate((float) Math.toDegrees(screenAngle(rulerAngle)));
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

    private void drawPick(Canvas c) {
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(18 * dp);
        guide.setColor(0xffffffff);
        c.drawCircle(pickX, pickY, 46 * dp, guide);
        guide.setStrokeWidth(13 * dp);
        guide.setColor(color);
        c.drawCircle(pickX, pickY, 46 * dp, guide);
    }

    private Brush tip() {
        switch (tool) {
            case BRUSH: return brush;
            case ERASER: return eraser;
            case SMUDGE: return smudge;
            case BLUR: return blur;
            default: return null;
        }
    }

    private void drawHover(Canvas c) {
        Brush b = tip();
        if (b == null) return;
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
                hovering = quickPick = false;
                gesture = gestureMoved = panning = blocked = turning = false;
                twist = 0;
                gestureFingers = 1;
                gestureStart = e.getEventTime();
                downX = e.getX(); downY = e.getY();
                host.onCanvasTouched();
                if (pen) host.onPenSeen();
                if (preview != null) { blocked = true; return true; }
                if (ruler != RULER_OFF && grabRuler(e.getX(), e.getY())) return true;
                if (!pen && !fingerDraws && tool != Tool.MOVE) {
                    panning = true;
                    lastX = e.getX(); lastY = e.getY();
                    if (longPressPicks && tip() != null) postDelayed(holdPick, 520);
                    return true;
                }
                boolean erase = type == MotionEvent.TOOL_TYPE_ERASER || e.getActionMasked() == 211
                        || (pen && (e.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0);
                down(e, pen, erase);
                if (longPressPicks && tip() != null && !blocked && !erase) postDelayed(holdPick, 520);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                removeCallbacks(holdPick);
                if (pen || rulerGrab != 0) return true;
                quickPick = false;
                cancelStroke();
                panning = false;
                gesture = true;
                gestureFingers = Math.max(gestureFingers, e.getPointerCount());
                gestureBase(e, -1);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(e.getX() - downX, e.getY() - downY) > 6 * dp) removeCallbacks(holdPick);
                if (rulerGrab != 0) moveRuler(e.getX(), e.getY());
                else if (gesture) gestureMove(e);
                else if (quickPick) pickAt(e.getX(), e.getY());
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
                removeCallbacks(holdPick);
                if (rulerGrab != 0) { rulerGrab = 0; return true; }
                if (gesture) {
                    if (!gestureMoved && e.getEventTime() - gestureStart < 300) {
                        if (gestureFingers == 2) undo(); else if (gestureFingers == 3) redo();
                    }
                    if (turning) settleTurn();
                    gesture = false;
                } else if (quickPick) { quickPick = false; blocked = false; invalidate(); }
                else if (!panning) up(e, pen);
                panning = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(holdPick);
                cancelStroke();
                rulerGrab = 0; gesture = panning = moving = quickPick = false;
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

    private void startQuickPick() {
        cancelStroke();
        panning = false;
        quickPick = true;
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        pickAt(downX, downY);
    }

    private void pickAt(float x, float y) {
        pickX = x; pickY = y;
        float[] p = toDoc(x, y);
        int c = doc.pick((int) Math.floor(p[0]), (int) Math.floor(p[1]));
        if (c != 0) host.onColorPicked(c);
        invalidate();
    }

    private void down(MotionEvent e, boolean pen, boolean erase) {
        float x = e.getX(), y = e.getY();
        float[] p = toDoc(x, y);
        Tool t = erase && tool == Tool.BRUSH ? Tool.ERASER : tool;
        if (t != Tool.PICK && t != Tool.SELECT && !canPaint()) { blocked = true; return; }
        if (t == Tool.ERASER && doc.activeLayer().alphaLock) {
            host.message("Esta capa tiene la transparencia protegida");
            blocked = true;
            return;
        }
        switch (t) {
            case BRUSH: case ERASER: {
                erasing = t == Tool.ERASER;
                final Brush b = erasing ? eraser : brush;
                sym = Symmetry.transforms(symmetry, doc.w / 2f, doc.h / 2f);
                buffer.begin(b, color, doc.selection);
                smoother = new StrokeSmoother(stabilizer, (pr, ti) -> spacing(b, pr, ti),
                        (dx, dy, pr, ti) -> buffer.stamp(dx, dy, pr, ti, sym));
                beginStroke(e, pen, p);
                break;
            }
            case SMUDGE: case BLUR: {
                final Brush b = t == Tool.SMUDGE ? smudge : blur;
                final boolean drag = t == Tool.SMUDGE, keep = doc.activeLayer().alphaLock;
                try { beforeSmudge = doc.activeLayer().bmp.copy(Bitmap.Config.ARGB_8888, false); }
                catch (OutOfMemoryError o) { host.message("No hay memoria suficiente; une algunas capas"); blocked = true; return; }
                beforeSmudge.setDensity(Bitmap.DENSITY_NONE);
                int n = Math.max(4, Math.min(320, Math.round(b.size)));
                finger = new Smudge(n);
                patch = new int[n * n];
                smudged.setEmpty();
                smudging = true;
                smoother = new StrokeSmoother(stabilizer, (pr, ti) -> Math.max(1, n * b.spacing),
                        (dx, dy, pr, ti) -> smudgeDab(dx, dy, b.opacity * (0.35f + 0.65f * pr), drag, keep));
                beginStroke(e, pen, p);
                break;
            }
            case LINE: case RECT: case ELLIPSE:
                sym = Symmetry.transforms(symmetry, doc.w / 2f, doc.h / 2f);
                shaping = true;
                sx0 = sx1 = p[0]; sy0 = sy1 = p[1];
                break;
            case SELECT:
                sx0 = sx1 = p[0]; sy0 = sy1 = p[1];
                if (selShape != SEL_WAND) {
                    lassoing = true;
                    lasso = new Path();
                    lasso.moveTo(p[0], p[1]);
                }
                break;
            case PICK: moving = true; pickAt(x, y); break;
            case MOVE: moving = true; lastX = p[0]; lastY = p[1]; corner = nearCorner(x, y); break;
            default: break;
        }
        invalidate();
    }

    private static float spacing(Brush b, float pr, float ti) {
        // en los pinceles que esparcen, la distancia depende del tamaño del área y no de cada figura
        return b.dabScale < 1 ? b.size * b.spacing : b.diameter(pr, ti) * b.spacing;
    }

    private void beginStroke(MotionEvent e, boolean pen, float[] p) {
        snapping = ruler > RULER_LINE || (ruler == RULER_LINE && Math.abs(rulerDistance(e.getX(), e.getY())) < 34 * dp);
        strokeRadius = (float) Math.hypot(p[0] - rulerX, p[1] - rulerY);
        strokeAngle = (float) Math.atan2(p[1] - rulerY, p[0] - rulerX);
        stroking = true;
        feed(e.getX(), e.getY(), e.getPressure(), e.getAxisValue(MotionEvent.AXIS_TILT), pen);
    }

    private void move(MotionEvent e, boolean pen) {
        if (blocked) return;
        if (stroking) {
            for (int i = 0; i < e.getHistorySize(); i++)
                feed(e.getHistoricalX(i), e.getHistoricalY(i), e.getHistoricalPressure(i),
                        e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, i), pen);
            feed(e.getX(), e.getY(), e.getPressure(), e.getAxisValue(MotionEvent.AXIS_TILT), pen);
        } else if (lassoing) {
            for (int i = 0; i < e.getHistorySize(); i++) {
                float[] q = toDoc(e.getHistoricalX(i), e.getHistoricalY(i));
                lasso.lineTo(q[0], q[1]);
            }
            float[] q = toDoc(e.getX(), e.getY());
            lasso.lineTo(q[0], q[1]);
            sx1 = q[0]; sy1 = q[1];
        } else {
            float[] p = toDoc(e.getX(), e.getY());
            if (shaping) shapeTo(p);
            else if (tool == Tool.PICK) pickAt(e.getX(), e.getY());
            else if (moving) {
                if (corner >= 0) dragCorner(p);
                else { startTransform(); xform.postTranslate(p[0] - lastX, p[1] - lastY); }
                lastX = p[0]; lastY = p[1];
            }
        }
        invalidate();
    }

    private void feed(float x, float y, float pressure, float tilt, boolean pen) {
        float[] p = toDoc(x, y);
        if (snapping) {
            if (ruler == RULER_LINE) p = ShapeSnap.project(p[0], p[1], rulerX, rulerY, rulerAngle);
            else if (ruler == RULER_RADIAL) p = ShapeSnap.project(p[0], p[1], rulerX, rulerY, strokeAngle);
            else {
                double a = Math.atan2(p[1] - rulerY, p[0] - rulerX);
                p = new float[]{(float) (rulerX + strokeRadius * Math.cos(a)), (float) (rulerY + strokeRadius * Math.sin(a))};
            }
        }
        // curva suave: los toques ligeros del S Pen responden mejor
        float pr = pen ? (float) Math.pow(Math.max(0, Math.min(1, pressure)), 0.75) : 0.65f;
        smoother.add(p[0], p[1], pr, pen ? tilt : 0);
    }

    private void up(MotionEvent e, boolean pen) {
        if (blocked) { blocked = false; return; }
        if (stroking) {
            smoother.finish();
            stroking = false;
            if (smudging) endSmudge();
            else {
                Rect r = buffer.dirty();
                if (!r.isEmpty()) {
                    Layer l = doc.activeLayer();
                    doc.recordRegion(l, r);
                    Canvas c = new Canvas(l.bmp);
                    c.clipRect(r);
                    buffer.draw(c, strokePaint());
                    host.onDocChanged();
                }
                buffer.clear();
            }
        } else if (shaping) {
            shapeTo(toDoc(e.getX(), e.getY()));
            commitShape();
        } else if (tool == Tool.SELECT) {
            endSelection();
        } else if (tool == Tool.FILL) {
            float[] p = toDoc(e.getX(), e.getY());
            fillAt((int) Math.floor(p[0]), (int) Math.floor(p[1]));
        }
        moving = false;
        corner = -1;
        invalidate();
    }

    void cancelStroke() {
        removeCallbacks(holdPick);
        if (stroking && smudging) {
            Canvas c = new Canvas(doc.activeLayer().bmp);
            Paint src = new Paint();
            src.setBlendMode(BlendMode.SRC);
            c.drawBitmap(beforeSmudge, 0, 0, src);
        } else if (stroking && buffer != null) buffer.clear();
        stroking = smudging = shaping = moving = lassoing = false;
        beforeSmudge = null;
        corner = -1;
        blocked = true;
        invalidate();
    }

    // ---------------------------------------------------------------- dedo y desenfoque

    private void smudgeDab(float x, float y, float strength, boolean drag, boolean keepAlpha) {
        int n = finger.size(), x0 = Math.round(x - n / 2f), y0 = Math.round(y - n / 2f);
        int l = Math.max(0, x0), t = Math.max(0, y0), r = Math.min(doc.w, x0 + n), b = Math.min(doc.h, y0 + n);
        if (r <= l || b <= t) return;
        Bitmap bmp = doc.activeLayer().bmp;
        if (r - l < n || b - t < n) java.util.Arrays.fill(patch, 0);
        int off = (t - y0) * n + l - x0;
        bmp.getPixels(patch, off, n, l, t, r - l, b - t);
        if (drag) finger.drag(patch, strength, keepAlpha); else finger.blur(patch, strength, keepAlpha);
        bmp.setPixels(patch, off, n, l, t, r - l, b - t);
        smudged.union(l, t, r, b);
    }

    private void endSmudge() {
        smudging = false;
        if (!smudged.isEmpty()) {
            Layer l = doc.activeLayer();
            doc.keepOutside(l, beforeSmudge, smudged);
            doc.recordRegion(l, smudged, beforeSmudge);
            host.onDocChanged();
        }
        beforeSmudge = null;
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
        Paint group = new Paint();
        group.setAlpha(Math.round(brush.opacity * 255));
        if (doc.activeLayer().alphaLock) group.setBlendMode(BlendMode.SRC_ATOP);
        c.saveLayer(0, 0, doc.w, doc.h, group);
        fillPaint.setColor(color);
        fillPaint.setStyle(solid ? Paint.Style.FILL : Paint.Style.STROKE);
        fillPaint.setStrokeWidth(brush.size);
        fillPaint.setStrokeCap(Paint.Cap.ROUND);
        fillPaint.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(shapePath(), fillPaint);
        if (doc.selection != null) c.drawBitmap(doc.selection, 0, 0, Doc.inside());
        c.restore();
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
        Canvas c = new Canvas(l.bmp);
        c.clipRect(r);
        drawShapes(c);
        host.onDocChanged();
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
            if (doc.selection != null) {
                // lo que está fuera de la selección funciona como borde
                int[] row = new int[doc.w];
                for (int j = 0; j < doc.h; j++) {
                    doc.selection.getPixels(row, 0, doc.w, 0, j, doc.w, 1);
                    for (int i = 0; i < doc.w; i++) if (row[i] >>> 24 < 128) ref[j * doc.w + i] = 0;
                }
                if (ref[y * doc.w + x] == 0) { host.message("Toca dentro de la selección"); return; }
            }
            int[] old = l.alphaLock ? lay.clone() : null;
            int[] z = FloodFill.fill(ref, lay, doc.w, doc.h, x, y, color | 0xff000000, fillTolerance, 3);
            if (z == null) return;
            if (old != null) for (int i = 0; i < n; i++) if (lay[i] != old[i]) lay[i] = old[i] & 0xff000000 | lay[i] & 0xffffff;
            Rect r = new Rect(z[0], z[1], z[2], z[3]);
            Bitmap before = doc.selection == null ? null : l.bmp.copy(Bitmap.Config.ARGB_8888, false);
            if (before != null) before.setDensity(Bitmap.DENSITY_NONE);
            doc.recordRegion(l, r);
            l.bmp.setPixels(lay, r.top * doc.w + r.left, doc.w, r.left, r.top, r.width(), r.height());
            if (before != null) doc.keepOutside(l, before, r);
            host.onDocChanged();
        } catch (OutOfMemoryError e) {
            host.message("No hay memoria suficiente para rellenar; une algunas capas");
        }
    }

    // ---------------------------------------------------------------- selección

    private void endSelection() {
        lassoing = false;
        try {
            Bitmap next = Doc.blank(doc.w, doc.h);
            Canvas c = new Canvas(next);
            if (selMode != 0 && doc.selection != null) c.drawBitmap(doc.selection, 0, 0, null);
            // orilla firme: con orilla suave quedaba una línea tenue al mover lo seleccionado
            Paint p = new Paint();
            p.setAntiAlias(false);
            p.setColor(Color.BLACK);
            if (selMode == 2) p.setBlendMode(BlendMode.DST_OUT);
            if (selShape == SEL_WAND) {
                int x = (int) Math.floor(sx0), y = (int) Math.floor(sy0);
                if (x < 0 || y < 0 || x >= doc.w || y >= doc.h) return;
                int[] ref = new int[doc.w * doc.h];
                Bitmap flat = doc.flatten();
                flat.getPixels(ref, 0, doc.w, 0, 0, doc.w, doc.h);
                byte[] m = FloodFill.region(ref, doc.w, doc.h, x, y, fillTolerance, new int[4]);
                for (int i = 0; i < ref.length; i++) ref[i] = m[i] != 0 ? 0xff000000 : 0;
                Bitmap w = Doc.blank(doc.w, doc.h);
                w.setPixels(ref, 0, doc.w, 0, 0, doc.w, doc.h);
                c.drawBitmap(w, 0, 0, p);
            } else {
                Path path = selectionPath();
                RectF b = new RectF();
                path.computeBounds(b, true);
                if (b.width() < 4 && b.height() < 4) {          // un toque suelto quita la selección
                    if (selMode == 0 && doc.selection != null) { doc.select(null); host.onDocChanged(); }
                    return;
                }
                path.close();
                c.drawPath(path, p);
            }
            if (selMode == 2 && doc.selection == null) return;
            doc.select(next);
            host.onDocChanged();
        } catch (OutOfMemoryError e) { host.message("No hay memoria suficiente para seleccionar; une algunas capas"); }
    }

    void selectAll() {
        ready();
        Bitmap b = Doc.blank(doc.w, doc.h);
        b.eraseColor(Color.BLACK);
        doc.select(b);
        host.onDocChanged();
    }

    void deselect() { ready(); if (doc.selection != null) { doc.select(null); host.onDocChanged(); } }

    void invertSelection() {
        ready();
        if (doc.selection == null) { selectAll(); return; }
        Bitmap b = Doc.blank(doc.w, doc.h);
        b.eraseColor(Color.BLACK);
        new Canvas(b).drawBitmap(doc.selection, 0, 0, Doc.outside());
        doc.select(b);
        host.onDocChanged();
    }

    void copySelection() {
        ready();
        Doc.clipboard = doc.cutOut(doc.activeLayer().bmp, true);
        host.message("Copiado");
    }

    /** Borra lo seleccionado, o la capa completa si no hay selección. */
    void clearSelected() {
        ready();
        if (!canPaint()) return;
        Layer l = doc.activeLayer();
        Rect all = new Rect(0, 0, doc.w, doc.h);
        doc.recordRegion(l, all);
        if (doc.selection == null) l.bmp.eraseColor(0);
        else new Canvas(l.bmp).drawBitmap(doc.selection, 0, 0, Doc.outside());
        host.onDocChanged();
    }

    private void ready() { cancelStroke(); applyTransform(); }

    // ---------------------------------------------------------------- filtros

    void setPreview(Bitmap b) { preview = b; invalidate(); }

    // ---------------------------------------------------------------- mover capa y ver

    boolean hasTransform() { return xformDirty; }

    private void startTransform() {
        if (xformDirty) return;
        xformDirty = true;
        if (doc.selection != null) {
            Bitmap b = doc.activeLayer().bmp;
            floating = doc.cutOut(b, true);
            resting = doc.cutOut(b, false);
        }
    }

    /** Límites de lo que se va a mover, calculados una vez por estado de la capa. */
    private RectF frame() {
        Bitmap b = doc.activeLayer().bmp;
        if (frame != null && (xformDirty || frameOf == b.getGenerationId())) return frame;
        frameOf = b.getGenerationId();
        frame = new RectF(0, 0, doc.w, doc.h);
        Bitmap s = doc.selection == null ? b : doc.cutOut(b, true);
        int[] row = new int[doc.w];
        int l = doc.w, r = -1, t = -1, d = -1;
        for (int y = 0; y < doc.h; y += 2) {
            s.getPixels(row, 0, doc.w, 0, y, doc.w, 1);
            boolean any = false;
            for (int x = 0; x < doc.w; x++) if (row[x] >>> 24 > 8) { l = Math.min(l, x); r = Math.max(r, x); any = true; }
            if (any) { if (t < 0) t = y; d = y; }
        }
        if (r >= 0) frame.set(l, t, r + 1, d + 2);
        return frame;
    }

    private float[] base() {
        RectF f = frame();
        return new float[]{f.left, f.top, f.right, f.top, f.right, f.bottom, f.left, f.bottom};
    }

    private float[] corners() {
        if (doc == null) return null;
        float[] q = base();
        xform.mapPoints(q);
        return q;
    }

    private int nearCorner(float x, float y) {
        float[] q = corners();
        view.mapPoints(q);
        int best = -1;
        double d = 30 * dp;
        for (int i = 0; i < 4; i++) {
            double k = Math.hypot(q[i * 2] - x, q[i * 2 + 1] - y);
            if (k < d) { d = k; best = i; }
        }
        return best;
    }

    private void dragCorner(float[] p) {
        float[] from = base(), q = corners();
        startTransform();
        if (perspective) {
            q[corner * 2] = p[0]; q[corner * 2 + 1] = p[1];
            Matrix m = new Matrix();
            if (convex(q) && m.setPolyToPoly(from, 0, q, 0, 4)) xform.set(m);
            return;
        }
        int o = (corner + 2) % 4;
        float ox = q[o * 2], oy = q[o * 2 + 1];
        double was = Math.hypot(q[corner * 2] - ox, q[corner * 2 + 1] - oy), now = Math.hypot(p[0] - ox, p[1] - oy);
        if (was > 1 && now > 8) xform.postScale((float) (now / was), (float) (now / was), ox, oy);
    }

    private static boolean convex(float[] q) {
        int sign = 0;
        for (int i = 0; i < 4; i++) {
            int a = i * 2, b = (i + 1) % 4 * 2, c = (i + 2) % 4 * 2;
            float z = (q[b] - q[a]) * (q[c + 1] - q[b + 1]) - (q[b + 1] - q[a + 1]) * (q[c] - q[b]);
            if (Math.abs(z) < 60) return false;
            int s = z > 0 ? 1 : -1;
            if (sign != 0 && s != sign) return false;
            sign = s;
        }
        return true;
    }

    void flipContent(boolean horizontal) {
        if (!canPaint()) return;
        float[] q = corners();
        float cx = (q[0] + q[2] + q[4] + q[6]) / 4, cy = (q[1] + q[3] + q[5] + q[7]) / 4;
        startTransform();
        xform.postScale(horizontal ? -1 : 1, horizontal ? 1 : -1, cx, cy);
        host.onDocChanged();
        invalidate();
    }

    void turnContent(float degrees) {
        if (!canPaint()) return;
        float[] q = corners();
        startTransform();
        xform.postRotate(degrees, (q[0] + q[2] + q[4] + q[6]) / 4, (q[1] + q[3] + q[5] + q[7]) / 4);
        host.onDocChanged();
        invalidate();
    }

    private void dropTransform() {
        xform.reset();
        xformDirty = false;
        floating = resting = null;
        frame = null;
    }

    void applyTransform() {
        if (!xformDirty || doc == null) return;
        final Layer l = doc.activeLayer();
        final Bitmap before = l.bmp, after = Doc.blank(doc.w, doc.h);
        final Bitmap selBefore = doc.selection;
        Canvas c = new Canvas(after);
        if (floating != null) {
            c.drawBitmap(resting, 0, 0, null);
            c.drawBitmap(floating, xform, smooth);
            Bitmap s = Doc.blank(doc.w, doc.h);
            new Canvas(s).drawBitmap(selBefore, xform, smooth);
            doc.selection = s;
        } else c.drawBitmap(before, xform, smooth);
        final Bitmap selAfter = doc.selection;
        l.bmp = after;
        l.savedFile = null;
        dropTransform();
        doc.history.push(() -> { l.bmp = before; l.savedFile = null; doc.selection = selBefore; },
                () -> { l.bmp = after; l.savedFile = null; doc.selection = selAfter; }, 8L * doc.w * doc.h);
        host.onDocChanged();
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

    private static float wrap(float a) { return (float) Math.atan2(Math.sin(a), Math.cos(a)); }

    private void gestureMove(MotionEvent e) {
        float ox = gx, oy = gy, od = gd, oa = ga;
        gestureBase(e, -1);
        boolean two = od > 1 && gd > 1;
        if (!gestureMoved) {
            if (Math.hypot(gx - ox, gy - oy) < 9 * dp && Math.abs(gd - od) < 14 * dp && (!two || Math.abs(wrap(ga - oa)) * gd < 16 * dp)) {
                gx = ox; gy = oy; gd = od; ga = oa;
                return;
            }
            gestureMoved = true;
            return;
        }
        float k = two ? gd / od : 1, da = two ? wrap(ga - oa) : 0;
        if (tool == Tool.MOVE && preview == null && !doc.activeLayer().locked && doc.activeLayer().visible) {
            float[] a = toDoc(ox, oy), b = toDoc(gx, gy);
            startTransform();
            xform.postTranslate(b[0] - a[0], b[1] - a[1]);
            xform.postScale(k, k, b[0], b[1]);
            xform.postRotate((float) Math.toDegrees(flipped ? -da : da), b[0], b[1]);
        } else {
            float s = scale() * k;
            if (s < 0.05f || s > 40f) k = 1;
            twist += da;
            if (!turning && Math.abs(twist) > 0.2f) turning = true;
            view.postTranslate(gx - ox, gy - oy);
            view.postScale(k, k, gx, gy);
            if (turning) view.postRotate((float) Math.toDegrees(da), gx, gy);
            view.invert(inverse);
        }
        invalidate();
    }

    /** Al soltar cerca de un cuarto de vuelta, el lienzo queda derecho. */
    private void settleTurn() {
        double a = screenAxis() - Math.PI / 2, n = Math.round(a / (Math.PI / 2)) * Math.PI / 2;
        if (Math.abs(a - n) < Math.toRadians(5)) {
            view.postRotate((float) Math.toDegrees(n - a), gx, gy);
            view.invert(inverse);
            invalidate();
        }
    }

    private double screenAxis() {
        float[] v = {0, 1};
        view.mapVectors(v);
        return Math.atan2(v[1], v[0]);
    }

    // ---------------------------------------------------------------- regla

    private float screenAngle(float a) {
        float[] v = {(float) Math.cos(a), (float) Math.sin(a)};
        view.mapVectors(v);
        return (float) Math.atan2(v[1], v[0]);
    }

    private float docAngle(double a) {
        float[] v = {(float) Math.cos(a), (float) Math.sin(a)};
        inverse.mapVectors(v);
        return (float) Math.atan2(v[1], v[0]);
    }

    private float[] rulerLocal(float x, float y) {
        float[] o = {rulerX, rulerY};
        view.mapPoints(o);
        double t = -screenAngle(rulerAngle), c = Math.cos(t), s = Math.sin(t);
        float dx = x - o[0], dy = y - o[1];
        return new float[]{(float) (dx * c - dy * s), (float) (dx * s + dy * c)};
    }

    private float rulerDistance(float x, float y) {
        float[] p = rulerLocal(x, y);
        return Math.abs(p[0]) > (RULER_LEN + 40) * dp ? Float.MAX_VALUE : p[1];
    }

    private boolean grabRuler(float x, float y) {
        float[] p = rulerLocal(x, y);
        float hy = ruler == RULER_LINE ? RULER_H * dp * 0.62f : 0;
        if (ruler == RULER_LINE && Math.hypot(p[0] - RULER_LEN * dp * 0.86f, p[1] - hy) < 26 * dp) rulerGrab = 2;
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
            double a = docAngle(Math.atan2(y - o[1], x - o[0]) - Math.atan2(RULER_H * 0.62, RULER_LEN * 0.86));
            double unit = Math.PI / 12, n = Math.round(a / unit) * unit;
            rulerAngle = (float) (Math.abs(a - n) < Math.toRadians(2) ? n : a);
        }
        invalidate();
    }

    // ---------------------------------------------------------------- acciones

    void undo() {
        cancelStroke();
        if (preview != null) return;
        if (xformDirty) { dropTransform(); host.onDocChanged(); return; }
        if (doc.history.undo()) { frame = null; host.onDocChanged(); }
    }

    void redo() {
        cancelStroke();
        if (xformDirty || preview != null) return;
        if (doc.history.redo()) { frame = null; host.onDocChanged(); }
    }
}
