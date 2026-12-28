package net.pintaleria.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

final class LayersPanel extends LinearLayout {
    interface Host {
        /** Deja la capa lista (aplica movimientos pendientes) antes de cambiar la estructura. */
        void beforeChange();
        void afterChange();
        void renameLayer(Layer l);
        void message(String s);
        int currentColor();
    }

    private final Host host;
    private Doc doc;
    private final LinearLayout list;
    private final SliderView opacity;
    private final TextView mode, clip, protect;
    private int alphaBefore = -1;

    LayersPanel(Context c, Host host) {
        super(c);
        this.host = host;
        setOrientation(VERTICAL);
        LinearLayout bar = new LinearLayout(c);
        bar.addView(action(R.drawable.ic_add, "Agregar capa", v -> change(() -> {
            if (!doc.addLayer(doc.newLayer("Capa " + (doc.layers.size() + 1)))) full();
        })));
        bar.addView(action(R.drawable.ic_copy, "Duplicar capa", v -> change(() -> {
            if (doc.layers.size() >= Doc.MAX_LAYERS || !doc.duplicateActive()) full();
        })));
        bar.addView(action(R.drawable.ic_up, "Subir capa", v -> change(() -> doc.moveActive(1))));
        bar.addView(action(R.drawable.ic_down, "Bajar capa", v -> change(() -> doc.moveActive(-1))));
        bar.addView(action(R.drawable.ic_merge, "Unir con la capa de abajo", v -> change(() -> {
            if (!doc.mergeDown()) host.message("No hay otra capa debajo");
        })));
        bar.addView(action(R.drawable.ic_trash, "Eliminar capa", v -> change(() -> {
            if (doc.layers.size() <= 1) host.message("El dibujo necesita al menos una capa");
            else doc.deleteActive();
        })));
        addView(bar);

        opacity = new SliderView(c, "Opacidad de la capa", v -> Math.round(v * 100) + " %", (v, done) -> {
            final Layer l = doc.activeLayer();
            if (alphaBefore < 0) alphaBefore = l.alpha;
            l.alpha = Math.round(v * 255);
            if (done) {
                final int a = alphaBefore, b = l.alpha;
                alphaBefore = -1;
                if (a != b) doc.history.push(() -> l.alpha = a, () -> l.alpha = b, 16);
            }
            host.afterChange();
        });
        LayoutParams op = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        op.topMargin = Ui.dp(c, 8);
        addView(opacity, op);

        mode = Ui.button(c, "", false, this::pickMode);
        LayoutParams mp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        mp.topMargin = Ui.dp(c, 6);
        addView(mode, mp);
        clip = Ui.button(c, "", false, v -> flag(true));
        protect = Ui.button(c, "", false, v -> flag(false));
        LayoutParams cp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        cp.topMargin = Ui.dp(c, 6);
        addView(clip, cp);
        LayoutParams pp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        pp.topMargin = Ui.dp(c, 6);
        pp.bottomMargin = Ui.dp(c, 10);
        addView(protect, pp);

        list = new LinearLayout(c);
        list.setOrientation(VERTICAL);
        addView(list);
    }

    private void full() { host.message("El máximo es de " + Doc.MAX_LAYERS + " capas"); }

    private void change(Runnable r) {
        host.beforeChange();
        try { r.run(); } catch (OutOfMemoryError e) { host.message("No hay memoria suficiente; une algunas capas"); }
        host.afterChange();
        refresh();
    }

    private View action(int icon, String label, OnClickListener l) {
        ImageButton b = Ui.icon(getContext(), icon, label, l);
        b.setLayoutParams(new LayoutParams(0, Ui.dp(getContext(), 48), 1));
        return b;
    }

    private void flag(boolean isClip) {
        if (isClip && doc.active == 0) { host.message("La capa de hasta abajo no tiene otra a la cual recortarse"); return; }
        host.beforeChange();
        final Layer l = doc.activeLayer();
        final boolean v = isClip ? l.clip : l.alphaLock;
        Runnable off = () -> { if (isClip) l.clip = v; else l.alphaLock = v; };
        Runnable on = () -> { if (isClip) l.clip = !v; else l.alphaLock = !v; };
        on.run();
        doc.history.push(off, on, 16);
        host.afterChange();
        refresh();
    }

    private void mark(TextView v, String text, boolean on) {
        v.setText(text + (on ? ": sí" : ": no"));
        v.setTextColor(on ? Ui.ACCENT : Ui.TEXT);
    }

    private void pickMode(View anchor) {
        PopupMenu m = new PopupMenu(getContext(), anchor);
        for (int i = 0; i < Layer.MODE_NAMES.length; i++) m.getMenu().add(0, i, i, Layer.MODE_NAMES[i]);
        m.setOnMenuItemClickListener(it -> {
            final Layer l = doc.activeLayer();
            final int a = l.mode, b = it.getItemId();
            if (a != b) {
                l.mode = b;
                doc.history.push(() -> l.mode = a, () -> l.mode = b, 16);
                host.afterChange();
                refresh();
            }
            return true;
        });
        m.show();
    }

    void setDoc(Doc d) { doc = d; }

    void refresh() {
        if (doc == null) return;
        if (alphaBefore >= 0) return;   // se está arrastrando la opacidad
        list.removeAllViews();
        for (int i = doc.layers.size() - 1; i >= 0; i--) list.addView(row(i));
        list.addView(paperRow());
        opacity.set(doc.activeLayer().alpha / 255f);
        mark(clip, "Recortar a la de abajo", doc.activeLayer().clip);
        mark(protect, "Proteger transparencia", doc.activeLayer().alphaLock);
        mode.setText("Mezcla: " + Layer.MODE_NAMES[doc.activeLayer().mode]);
    }

    private LinearLayout baseRow(boolean selected) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int g = Ui.dp(c, 8);
        r.setPadding(g, g, 0, g);
        GradientDrawable d = Ui.box(c, selected ? Ui.RAISED : Ui.PANEL, 12);
        if (selected) d.setStroke(Ui.dp(c, 2), Ui.ACCENT);
        r.setBackground(d);
        LayoutParams p = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        p.bottomMargin = Ui.dp(c, 6);
        r.setLayoutParams(p);
        return r;
    }

    private View row(int index) {
        Context c = getContext();
        final Layer l = doc.layers.get(index);
        LinearLayout r = baseRow(index == doc.active);
        if (l.clip && index > 0) {
            View mark = new View(c);
            mark.setBackground(Ui.box(c, Ui.ACCENT, 2));
            LayoutParams k = new LayoutParams(Ui.dp(c, 4), Ui.dp(c, 44));
            k.rightMargin = Ui.dp(c, 8);
            r.addView(mark, k);
        }
        ImageView th = new ImageView(c);
        th.setImageBitmap(mini(l.bmp));
        th.setAlpha(l.visible ? 1f : 0.35f);
        r.addView(th, new LayoutParams(Ui.dp(c, 64), Ui.dp(c, 44)));
        TextView n = Ui.text(c, l.name, 14, l.visible ? Ui.TEXT : Ui.MUTED);
        n.setMaxLines(2);
        n.setPadding(Ui.dp(c, 10), 0, 0, 0);
        r.addView(n, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        r.addView(toggle(l.locked ? R.drawable.ic_lock : R.drawable.ic_unlock,
                l.locked ? "Desbloquear " + l.name : "Bloquear " + l.name, l.locked, v -> {
                    host.beforeChange();
                    l.locked = !l.locked;
                    host.afterChange();
                    refresh();
                }));
        r.addView(toggle(l.visible ? R.drawable.ic_eye : R.drawable.ic_eye_off,
                l.visible ? "Ocultar " + l.name : "Mostrar " + l.name, false, v -> {
                    host.beforeChange();
                    l.visible = !l.visible;
                    host.afterChange();
                    refresh();
                }));
        r.setFocusable(true);
        r.setOnClickListener(v -> {
            int i = doc.layers.indexOf(l);
            if (i == doc.active) return;
            host.beforeChange();
            doc.active = i;
            host.afterChange();
            refresh();
        });
        r.setOnLongClickListener(v -> { host.renameLayer(l); return true; });
        return r;
    }

    private View toggle(int icon, String label, boolean on, OnClickListener l) {
        ImageButton b = Ui.icon(getContext(), icon, label, l);
        if (on) b.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        b.setLayoutParams(new LayoutParams(Ui.dp(getContext(), 44), Ui.dp(getContext(), 48)));
        return b;
    }

    private View paperRow() {
        Context c = getContext();
        LinearLayout r = baseRow(false);
        View s = new View(c);
        GradientDrawable d = Ui.box(c, doc.paper, 6);
        d.setStroke(Ui.dp(c, 1), Ui.LINE);
        s.setBackground(d);
        r.addView(s, new LayoutParams(Ui.dp(c, 64), Ui.dp(c, 44)));
        TextView n = Ui.text(c, "Papel", 14, Ui.TEXT);
        n.setPadding(Ui.dp(c, 10), 0, 0, 0);
        r.addView(n, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        TextView b = Ui.button(c, "Usar color", false, v -> {
            doc.setPaper(host.currentColor());
            host.afterChange();
            refresh();
        });
        r.addView(b);
        return r;
    }

    private Bitmap mini(Bitmap src) {
        int w = Ui.dp(getContext(), 64), h = Ui.dp(getContext(), 44);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = Math.min((float) w / src.getWidth(), (float) h / src.getHeight());
        float iw = src.getWidth() * k, ih = src.getHeight() * k;
        RectF r = new RectF((w - iw) / 2, (h - ih) / 2, (w + iw) / 2, (h + ih) / 2);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColor(doc.paper);
        c.drawRect(r, p);
        c.drawBitmap(src, null, r, p);
        return b;
    }
}
