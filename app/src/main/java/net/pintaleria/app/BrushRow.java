package net.pintaleria.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import net.pintaleria.app.core.StrokeSmoother;

/** Renglón de la lista de pinceles con una muestra real del trazo. */
final class BrushRow extends View {
    private static final float[][] ONE = {{1, 0, 0, 0, 1, 0}};
    private final Brush brush;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private Bitmap sample;
    private final boolean on;

    BrushRow(Context c, Brush b, boolean on) {
        super(c);
        brush = b;
        this.on = on;
        setContentDescription(b.name + (on ? ", seleccionado" : ""));
        setFocusable(true);
        setBackground(Ui.box(c, on ? Ui.ACCENT : Ui.RAISED, 12));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (w <= 0 || h <= 0) return;
        StrokeBuffer sb = new StrokeBuffer(w, h);
        sb.begin(brush, on ? Ui.INK : Ui.TEXT, null);
        final float keep = brush.size, d = getResources().getDisplayMetrics().density;
        brush.size = Math.max(3 * d, Math.min((brush.scatter > 0 ? 26 : brush.grain > 2 ? 24 : 17) * d, keep * 0.4f * d));
        StrokeSmoother s = new StrokeSmoother(0, (pr, t) -> brush.diameter(pr, t) * brush.spacing,
                (x, y, pr, t) -> sb.stamp(x, y, pr, t, ONE));
        for (int i = 0; i <= 30; i++) {
            float u = i / 30f;
            s.add(w * (0.56f + 0.36f * u), h * (0.5f + 0.17f * (float) Math.sin(u * 6.28)), 0.15f + 0.8f * (float) Math.sin(u * 3.14), 0);
        }
        s.finish();
        brush.size = keep;
        sample = Doc.blank(w, h);
        p.setAlpha(255);
        sb.draw(new Canvas(sample), p);
    }

    @Override protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        p.setColor(on ? Ui.INK : Ui.TEXT);
        p.setTextSize(15 * getResources().getDisplayMetrics().scaledDensity);
        c.drawText(brush.name, 14 * d, getHeight() / 2f + 5 * d, p);
        if (sample != null) c.drawBitmap(sample, 0, 0, p);
    }
}
