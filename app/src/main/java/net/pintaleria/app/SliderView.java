package net.pintaleria.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.Function;

/** Control horizontal con etiqueta y valor. value va de 0 a 1. */
final class SliderView extends View {
    interface Change { void to(float value, boolean finished); }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String label;
    private final Function<Float, String> format;
    private final Change change;
    private final float dp;
    private float value;
    /** En una sola línea, para la barra de abajo. */
    boolean compact;

    SliderView(Context c, String label, Function<Float, String> format, Change change) {
        super(c);
        this.label = label; this.format = format; this.change = change;
        dp = getResources().getDisplayMetrics().density;
        setFocusable(true);
        describe();
    }

    void set(float v) { value = Math.max(0, Math.min(1, v)); describe(); invalidate(); }

    private void describe() { setContentDescription(label + ", " + format.apply(value)); }

    @Override protected void onMeasure(int ws, int hs) {
        setMeasuredDimension(MeasureSpec.getSize(ws), Math.round((compact ? 48 : 58) * dp));
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), m = 11 * dp, y = compact ? 34 * dp : 40 * dp, x = m + value * (w - 2 * m);
        float top = compact ? 15 * dp : 17 * dp, r = compact ? 9 * dp : 10 * dp;
        p.setTextSize(13 * getResources().getDisplayMetrics().scaledDensity);
        p.setColor(Ui.MUTED);
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText(label, 0, top, p);
        p.setColor(Ui.TEXT);
        p.setTextAlign(Paint.Align.RIGHT);
        c.drawText(format.apply(value), w, top, p);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(4 * dp);
        p.setColor(Ui.LINE);
        c.drawLine(m, y, w - m, y, p);
        p.setColor(Ui.ACCENT);
        c.drawLine(m, y, x, y, p);
        p.setColor(Ui.TEXT);
        c.drawCircle(x, y, r, p);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
        if (a == MotionEvent.ACTION_CANCEL) { change.to(value, true); return true; }
        float m = 11 * dp;
        set((e.getX() - m) / Math.max(1, getWidth() - 2 * m));
        change.to(value, a == MotionEvent.ACTION_UP);
        return true;
    }
}
