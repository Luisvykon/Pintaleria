package net.pintaleria.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import net.pintaleria.app.core.Filters;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lista de filtros con vista previa sobre el propio dibujo. */
final class FilterPanel extends LinearLayout {
    interface Host { void onFilterApplied(); void onFilterClosed(); void message(String s); }

    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final CanvasView canvas;
    private final Host host;
    private Doc doc;
    private int kind = -1, wanted, shown;
    private float[] values;
    private int[] source;
    private Bitmap result;
    private boolean busy, applying;

    FilterPanel(Context c, CanvasView canvas, Host host) {
        super(c);
        this.canvas = canvas; this.host = host;
        setOrientation(VERTICAL);
    }

    void setDoc(Doc d) { doc = d; }

    void showList() {
        close();
        removeAllViews();
        addView(Ui.text(getContext(), doc.selection == null ? "Se aplica a la capa activa." : "Se aplica a lo seleccionado.", 13, Ui.MUTED));
        for (int i = 0; i < Filters.ALL.length; i++) {
            final int k = i;
            add(Ui.button(getContext(), Filters.ALL[i].name, false, v -> open(k)));
        }
    }

    private void add(TextView v) {
        v.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        LayoutParams p = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.dp(getContext(), 6);
        addView(v, p);
    }

    private void open(int k) {
        Layer l = doc.activeLayer();
        if (l.locked || !l.visible) { host.message("La capa «" + l.name + "» está " + (l.locked ? "bloqueada" : "oculta")); return; }
        try {
            source = new int[doc.w * doc.h];
            l.bmp.getPixels(source, 0, doc.w, 0, 0, doc.w, doc.h);
        } catch (OutOfMemoryError e) { source = null; host.message("No hay memoria suficiente; une algunas capas"); return; }
        canvas.setPreview(l.bmp);     // bloquea el lienzo mientras se calcula
        kind = k;
        Filters.Def d = Filters.ALL[k];
        values = d.initial.clone();
        removeAllViews();
        addView(Ui.text(getContext(), d.name, 17, Ui.TEXT));
        for (int i = 0; i < d.params.length; i++) {
            final int n = i;
            SliderView s = new SliderView(getContext(), d.params[i], v -> Math.round(v * 100) + " %", (v, done) -> { values[n] = v; request(); });
            s.set(values[i]);
            LayoutParams p = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            p.topMargin = Ui.dp(getContext(), 8);
            addView(s, p);
        }
        LinearLayout row = new LinearLayout(getContext());
        row.addView(Ui.button(getContext(), "Cancelar", false, v -> showList()), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        LayoutParams p = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = Ui.dp(getContext(), 8);
        row.addView(Ui.button(getContext(), "Aplicar", true, v -> { applying = true; finishIfReady(); }), p);
        LayoutParams rp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rp.topMargin = Ui.dp(getContext(), 14);
        addView(row, rp);
        request();
    }

    private void request() { wanted++; if (!busy) compute(); }

    private void compute() {
        busy = true;
        final int id = wanted, k = kind;
        final float[] v = values.clone();
        final int[] src = source;
        final Layer l = doc.activeLayer();
        final Bitmap original = l.bmp, sel = doc.selection;
        WORK.execute(() -> {
            Bitmap out = null;
            try {
                int[] px = Filters.apply(k, src, doc.w, doc.h, v);
                out = Doc.blank(doc.w, doc.h);
                out.setPixels(px, 0, doc.w, 0, 0, doc.w, doc.h);
                if (sel != null) {
                    Canvas c = new Canvas(out);
                    c.drawBitmap(sel, 0, 0, Doc.inside());
                    Paint plus = new Paint();
                    plus.setBlendMode(BlendMode.PLUS);
                    c.saveLayer(0, 0, doc.w, doc.h, plus);
                    c.drawBitmap(original, 0, 0, null);
                    c.drawBitmap(sel, 0, 0, Doc.outside());
                    c.restore();
                }
            } catch (OutOfMemoryError e) { out = null; }
            final Bitmap r = out;
            ui.post(() -> {
                busy = false;
                if (kind != k || source != src) { if (kind >= 0) compute(); return; }
                if (r == null) { host.message("No hay memoria suficiente para este filtro"); showList(); return; }
                result = r;
                shown = id;
                canvas.setPreview(r);
                if (wanted != shown) compute(); else finishIfReady();
            });
        });
    }

    private void finishIfReady() {
        if (!applying || busy || result == null || shown != wanted) return;
        Layer l = doc.activeLayer();
        doc.recordRegion(l, new Rect(0, 0, doc.w, doc.h));
        Paint p = new Paint();
        p.setBlendMode(BlendMode.SRC);
        new Canvas(l.bmp).drawBitmap(result, 0, 0, p);
        close();
        host.onFilterApplied();
    }

    boolean isOpen() { return kind >= 0; }

    void close() {
        boolean was = kind >= 0;
        kind = -1;
        applying = false;
        source = null;
        result = null;
        canvas.setPreview(null);
        if (was) host.onFilterClosed();
    }
}
