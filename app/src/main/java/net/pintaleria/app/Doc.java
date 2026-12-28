package net.pintaleria.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Un dibujo: tamaño, papel y capas. La capa 0 es la de más abajo. */
final class Doc {
    static final int MAX_LAYERS = 12;
    static final ExecutorService IO = Executors.newSingleThreadExecutor();

    final File dir;
    final int w, h;
    String title;
    int paper = Color.WHITE;
    final List<Layer> layers = new ArrayList<>();
    int active = 0;
    private int nextId = 1;
    /** Zona seleccionada (opaca = dentro) o null. Nunca se modifica: cada cambio crea otra. */
    Bitmap selection;
    static Bitmap clipboard;
    private int frames = -1;
    final History history = new History();

    private Doc(File dir, int w, int h, String title) { this.dir = dir; this.w = w; this.h = h; this.title = title; }

    static File root(Context c) {
        File f = new File(c.getFilesDir(), "dibujos");
        f.mkdirs();
        return f;
    }

    static Doc create(Context c, int w, int h, String title) {
        File dir = new File(root(c), String.valueOf(System.currentTimeMillis()));
        dir.mkdirs();
        Doc d = new Doc(dir, w, h, title);
        d.layers.add(d.newLayer("Capa 1"));
        return d;
    }

    Layer newLayer(String name, Bitmap content) { return new Layer(nextId++, name, content); }

    Layer newLayer(String name) {
        return new Layer(nextId++, name, blank(w, h));
    }

    /** Sin densidad asociada, para que Android nunca reescale los píxeles al dibujar. */
    static Bitmap blank(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.setDensity(Bitmap.DENSITY_NONE);
        return b;
    }

    Layer activeLayer() { return layers.get(active); }

    // ---------- cambios con deshacer ----------

    /** Guarda la zona actual de una capa; llamar antes de modificarla. */
    void recordRegion(Layer layer, Rect area) {
        recordRegion(layer, area, layer.bmp);
    }

    /** Igual, pero el estado anterior viene de una copia porque la capa ya cambió. */
    void recordRegion(Layer layer, Rect area, Bitmap before) {
        final Rect r = new Rect(area);
        if (!r.intersect(0, 0, w, h)) return;
        final Bitmap[] other = {copy(before, r)};
        layer.savedFile = null;
        history.push(new History.Step() {
            void swap() {
                Bitmap now = copy(layer.bmp, r);
                Paint p = new Paint();
                p.setBlendMode(BlendMode.SRC);
                new Canvas(layer.bmp).drawBitmap(other[0], r.left, r.top, p);
                other[0] = now;
                layer.savedFile = null;
                int i = layers.indexOf(layer);
                if (i >= 0) active = i;
            }
            public void undo() { swap(); }
            public void redo() { swap(); }
            public long bytes() { return 4L * r.width() * r.height(); }
        });
    }

    private static Bitmap copy(Bitmap src, Rect r) {
        Bitmap b = blank(r.width(), r.height());
        Paint p = new Paint();
        p.setBlendMode(BlendMode.SRC);
        new Canvas(b).drawBitmap(src, r, new Rect(0, 0, r.width(), r.height()), p);
        return b;
    }

    /** Ejecuta un cambio en la lista de capas y permite deshacerlo completo. */
    void structural(long cost, Runnable change) {
        final List<Layer> before = new ArrayList<>(layers);
        final int activeBefore = active;
        change.run();
        final List<Layer> after = new ArrayList<>(layers);
        final int activeAfter = active;
        history.push(() -> restore(before, activeBefore), () -> restore(after, activeAfter), cost);
    }

    private void restore(List<Layer> list, int act) {
        layers.clear();
        layers.addAll(list);
        active = Math.max(0, Math.min(act, layers.size() - 1));
    }

    boolean addLayer(Layer l) {
        if (layers.size() >= MAX_LAYERS) return false;
        structural(4L * w * h, () -> { layers.add(active + 1, l); active++; });
        return true;
    }

    void deleteActive() {
        if (layers.size() <= 1) return;
        structural(4L * w * h, () -> { layers.remove(active); active = Math.max(0, active - 1); });
    }

    boolean duplicateActive() {
        Layer s = activeLayer();
        Layer n = new Layer(nextId++, s.name + " copia", s.bmp.copy(Bitmap.Config.ARGB_8888, true));
        n.alpha = s.alpha; n.mode = s.mode; n.clip = s.clip; n.alphaLock = s.alphaLock;
        return addLayer(n);
    }

    void moveActive(int delta) {
        int to = active + delta;
        if (to < 0 || to >= layers.size()) return;
        structural(64, () -> { Layer l = layers.remove(active); layers.add(to, l); active = to; });
    }

    boolean mergeDown() {
        if (active == 0) return false;
        final Layer top = activeLayer(), low = layers.get(active - 1);
        final Layer m = newLayer(low.name);
        Canvas c = new Canvas(m.bmp);
        Paint p = new Paint();
        p.setAlpha(low.alpha);
        if (low.visible) c.drawBitmap(low.bmp, 0, 0, p);
        if (top.visible) {
            c.saveLayer(0, 0, w, h, paintOf(top));
            c.drawBitmap(top.bmp, 0, 0, null);
            if (top.clip && !low.clip) c.drawBitmap(low.bmp, 0, 0, inside());
            c.restore();
        }
        m.mode = low.mode; m.clip = low.clip; m.alphaLock = low.alphaLock;
        structural(4L * w * h, () -> { layers.remove(active); active--; layers.set(active, m); });
        return true;
    }

    void setPaper(int color) {
        final int old = paper;
        if (old == color) return;
        paper = color;
        history.push(() -> paper = old, () -> paper = color, 16);
    }

    // ---------- composición ----------

    void drawTo(Canvas c, boolean withPaper) {
        if (withPaper) { Paint bg = new Paint(); bg.setColor(paper); c.drawRect(0, 0, w, h, bg); }
        render(c, null, null);
    }

    interface Painter { void paint(Canvas c); }

    private Paint paintOf(Layer l) {
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setAlpha(l.alpha);
        p.setBlendMode(Layer.MODES[l.mode]);
        return p;
    }

    static Paint inside() {
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setBlendMode(BlendMode.DST_IN);
        return p;
    }

    static Paint outside() {
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setBlendMode(BlendMode.DST_OUT);
        return p;
    }

    /** Dibuja las capas en orden. La capa special se pinta con painter (trazo en curso, movimiento o filtro). */
    void render(Canvas c, Layer special, Painter painter) {
        for (int i = 0; i < layers.size(); ) {
            Layer base = layers.get(i++);
            int end = i;
            while (end < layers.size() && layers.get(end).clip) end++;
            boolean clips = false;
            for (int k = i; k < end; k++) clips |= layers.get(k).visible;
            if (base.visible) {
                if (!clips && base != special) c.drawBitmap(base.bmp, 0, 0, paintOf(base));
                else {
                    c.saveLayer(0, 0, w, h, paintOf(base));
                    content(c, base, special, painter);
                    for (int k = i; k < end && clips; k++) {
                        Layer l = layers.get(k);
                        if (!l.visible) continue;
                        c.saveLayer(0, 0, w, h, paintOf(l));
                        content(c, l, special, painter);
                        c.saveLayer(0, 0, w, h, inside());
                        content(c, base, special, painter);
                        c.restore();
                        c.restore();
                    }
                    c.restore();
                }
            }
            i = end;
        }
    }

    private static final Paint SMOOTH = new Paint(Paint.FILTER_BITMAP_FLAG);

    private void content(Canvas c, Layer l, Layer special, Painter painter) {
        if (l == special) painter.paint(c); else c.drawBitmap(l.bmp, 0, 0, SMOOTH);
    }

    // ---------- selección ----------

    void select(Bitmap next) {
        final Bitmap old = selection;
        if (old == next) return;
        selection = next;
        history.push(() -> selection = old, () -> selection = next, 4L * w * h);
    }

    /** Después de cambiar una zona completa, devuelve lo que estaba fuera de la selección. */
    void keepOutside(Layer l, Bitmap before, Rect r) {
        if (selection == null) return;
        Canvas c = new Canvas(l.bmp);
        c.clipRect(r);
        c.drawBitmap(selection, 0, 0, inside());
        Paint plus = new Paint();
        plus.setBlendMode(BlendMode.PLUS);
        c.saveLayer(0, 0, w, h, plus);
        c.drawBitmap(before, 0, 0, null);
        c.drawBitmap(selection, 0, 0, outside());
        c.restore();
    }

    Bitmap cutOut(Bitmap src, boolean in) {
        Bitmap b = blank(w, h);
        Canvas c = new Canvas(b);
        c.drawBitmap(src, 0, 0, null);
        if (selection != null) c.drawBitmap(selection, 0, 0, in ? inside() : outside());
        return b;
    }

    // ---------- grabación del proceso ----------

    static final int MAX_FRAMES = 800;

    /** Toma un cuadro para el video; el archivo se escribe en segundo plano. */
    void captureFrame() {
        float k = Math.min(1, 1280f / Math.max(w, h));
        final Bitmap b;
        try {
            b = Bitmap.createBitmap(Math.round(w * k), Math.round(h * k), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.scale(k, k);
            drawTo(c, true);
        } catch (OutOfMemoryError e) { return; }
        IO.execute(() -> {
            File[] all = frameFiles(dir);
            if (frames < 0) frames = all.length == 0 ? 0 : Integer.parseInt(all[all.length - 1].getName().substring(7, 14)) + 1;
            // al llegar al tope se conserva uno de cada dos: el video sigue cubriendo todo el proceso
            if (all.length >= MAX_FRAMES) for (int i = 1; i < all.length; i += 2) all[i].delete();
            File f = new File(dir, String.format(java.util.Locale.ROOT, "cuadro_%07d.jpg", frames++));
            try (OutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 82, o); }
            catch (IOException e) { f.delete(); }
        });
    }

    static File[] frameFiles(File dir) {
        File[] a = dir.listFiles((d, n) -> n.startsWith("cuadro_") && n.endsWith(".jpg"));
        if (a == null) return new File[0];
        java.util.Arrays.sort(a);
        return a;
    }

    Bitmap flatten() {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        drawTo(new Canvas(b), true);
        return b;
    }

    Bitmap thumb() {
        float k = 640f / Math.max(w, h);
        Bitmap b = Bitmap.createBitmap(Math.round(w * k), Math.round(h * k), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(k, k);
        drawTo(c, true);
        return b;
    }

    int pick(int x, int y) {
        if (x < 0 || y < 0 || x >= w || y >= h) return 0;
        Bitmap b = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.translate(-x, -y);
        drawTo(c, true);
        return b.getPixel(0, 0) | 0xff000000;
    }

    // ---------- guardar y abrir ----------

    /** Llamar en el hilo principal: copia lo modificado y escribe el archivo en segundo plano. */
    void save(java.util.function.Consumer<Exception> done) {
        final List<Object[]> writes = new ArrayList<>();
        final JSONObject meta = new JSONObject();
        final Set<String> keep = new HashSet<>();
        final Bitmap th;
        try {
            JSONArray arr = new JSONArray();
            for (Layer l : layers) {
                if (l.savedFile == null) {
                    l.savedFile = "capa_" + l.id + "_" + System.nanoTime() + ".png";
                    writes.add(new Object[]{l, l.savedFile, l.bmp.copy(Bitmap.Config.ARGB_8888, false)});
                }
                keep.add(l.savedFile);
                arr.put(new JSONObject().put("id", l.id).put("nombre", l.name).put("archivo", l.savedFile)
                        .put("visible", l.visible).put("bloqueada", l.locked).put("alfa", l.alpha).put("modo", l.mode)
                        .put("recorte", l.clip).put("protegida", l.alphaLock));
            }
            meta.put("ancho", w).put("alto", h).put("titulo", title).put("papel", paper)
                    .put("activa", active).put("siguiente", nextId).put("capas", arr);
            th = thumb();
        } catch (Exception | OutOfMemoryError e) {
            for (Object[] o : writes) ((Layer) o[0]).savedFile = null;
            if (done != null) done.accept(new IOException("No se pudo preparar el guardado", e));
            return;
        }
        final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
        IO.execute(() -> {
            Exception err = null;
            try {
                dir.mkdirs();
                for (Object[] o : writes) writePng(new File(dir, (String) o[1]), (Bitmap) o[2]);
                writePng(new File(dir, "mini.tmp"), th);
                move("mini.tmp", "mini.png");
                Files.write(new File(dir, "dibujo.tmp").toPath(), meta.toString().getBytes(StandardCharsets.UTF_8));
                move("dibujo.tmp", "dibujo.json");
                File[] fs = dir.listFiles();
                if (fs != null) for (File f : fs)
                    if (f.getName().startsWith("capa_") && !keep.contains(f.getName())) f.delete();
            } catch (Exception e) { err = e; }
            final Exception result = err;
            ui.post(() -> {
                if (result != null) for (Object[] o : writes) {
                    Layer l = (Layer) o[0];
                    if (o[1].equals(l.savedFile)) l.savedFile = null;
                }
                if (done != null) done.accept(result);
            });
        });
    }

    private void move(String a, String b) throws IOException {
        Files.move(new File(dir, a).toPath(), new File(dir, b).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static void writePng(File f, Bitmap b) throws IOException {
        try (OutputStream o = new FileOutputStream(f)) {
            if (!b.compress(Bitmap.CompressFormat.PNG, 100, o)) throw new IOException("PNG");
        }
    }

    static JSONObject readMeta(File dir) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(new File(dir, "dibujo.json").toPath()), StandardCharsets.UTF_8));
    }

    static void writeTitle(File dir, String title) throws Exception {
        JSONObject m = readMeta(dir).put("titulo", title);
        Files.write(new File(dir, "titulo.tmp").toPath(), m.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(new File(dir, "titulo.tmp").toPath(), new File(dir, "dibujo.json").toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** Llamar fuera del hilo principal. */
    static Doc open(File dir) throws Exception {
        JSONObject m = readMeta(dir);
        Doc d = new Doc(dir, m.getInt("ancho"), m.getInt("alto"), m.getString("titulo"));
        d.paper = m.getInt("papel");
        d.nextId = m.getInt("siguiente");
        JSONArray a = m.getJSONArray("capas");
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            BitmapFactory.Options op = new BitmapFactory.Options();
            op.inMutable = true;
            op.inScaled = false;
            Bitmap b = BitmapFactory.decodeFile(new File(dir, o.getString("archivo")).getPath(), op);
            if (b == null) throw new IOException("Falta una capa del dibujo");
            if (b.getConfig() != Bitmap.Config.ARGB_8888 || !b.isMutable()) b = b.copy(Bitmap.Config.ARGB_8888, true);
            b.setHasAlpha(true);
            b.setDensity(Bitmap.DENSITY_NONE);
            Layer l = new Layer(o.getInt("id"), o.getString("nombre"), b);
            l.savedFile = o.getString("archivo");
            l.visible = o.getBoolean("visible");
            l.locked = o.getBoolean("bloqueada");
            l.alpha = o.getInt("alfa");
            l.mode = Math.min(o.getInt("modo"), Layer.MODES.length - 1);
            l.clip = o.optBoolean("recorte");
            l.alphaLock = o.optBoolean("protegida");
            d.layers.add(l);
        }
        d.active = Math.max(0, Math.min(m.getInt("activa"), d.layers.size() - 1));
        return d;
    }

    /** Coloca una imagen centrada y completa dentro del lienzo. */
    static void drawFitted(Bitmap src, Bitmap dst) {
        float k = Math.min((float) dst.getWidth() / src.getWidth(), (float) dst.getHeight() / src.getHeight());
        float w = src.getWidth() * k, h = src.getHeight() * k;
        float x = (dst.getWidth() - w) / 2, y = (dst.getHeight() - h) / 2;
        new Canvas(dst).drawBitmap(src, null, new RectF(x, y, x + w, y + h),
                new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
    }
}
