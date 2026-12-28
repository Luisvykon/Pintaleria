package net.pintaleria.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import net.pintaleria.app.core.Symmetry;

import java.io.File;
import java.io.OutputStream;
import java.util.EnumMap;
import java.util.Map;

public final class EditorActivity extends Activity implements CanvasView.Host, LayersPanel.Host {
    static final String EXTRA_DIR = "carpeta";
    private static final int PICK_PHOTO = 7;

    private Doc doc;
    private boolean unsaved, closing;
    private CanvasView canvas;
    private ColorPanel colors;
    private LayersPanel layers;
    private LinearLayout brushList;
    private View brushPanel, colorPanel, layersPanel, loading, moveBar;
    private SliderView size, opacity, steady;
    private TextView title, status;
    private ImageButton undo, redo, symmetryBtn, rulerBtn, brushBtn, layersBtn;
    private View colorBtn;
    private final Map<CanvasView.Tool, ImageButton> tools = new EnumMap<>(CanvasView.Tool.class);
    private Brush[] brushes;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable autosave = this::save;
    private Uri pendingPhoto;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("ajustes", MODE_PRIVATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        brushes = Brush.all();
        canvas = new CanvasView(this, this);
        canvas.eraser = Brush.eraser();
        loadBrush(canvas.eraser);
        for (Brush b : brushes) loadBrush(b);
        canvas.brush = brushes[Math.max(0, Math.min(brushes.length - 1, prefs.getInt("pincel", 1)))];
        canvas.color = prefs.getInt("color", canvas.color);
        canvas.stabilizer = prefs.getFloat("pulso", canvas.stabilizer);
        canvas.fingerDraws = prefs.getBoolean("dedo", true);
        setContentView(build());
        hideBars();
        canvas.requestFocus();
        selectTool(CanvasView.Tool.BRUSH);
        showColor();

        final File dir = new File(getIntent().getStringExtra(EXTRA_DIR));
        Doc.IO.execute(() -> {
            try {
                Doc d = Doc.open(dir);
                ui.post(() -> { if (!isDestroyed()) opened(d); });
            } catch (Exception | OutOfMemoryError e) {
                ui.post(() -> { Toast.makeText(this, "No se pudo abrir el dibujo", Toast.LENGTH_LONG).show(); finish(); });
            }
        });
    }

    private void opened(Doc d) {
        doc = d;
        doc.history.onChange = this::refreshHistory;
        canvas.setDoc(d);
        layers.setDoc(d);
        layers.refresh();
        title.setText(d.title);
        loading.setVisibility(View.GONE);
        refreshHistory();
        if (pendingPhoto != null) { Uri u = pendingPhoto; pendingPhoto = null; importPhoto(u); }
    }

    private void loadBrush(Brush b) {
        b.size = prefs.getFloat("t_" + b.key, b.size);
        b.opacity = prefs.getFloat("o_" + b.key, b.opacity);
    }

    private void hideBars() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController k = getWindow().getInsetsController();
            if (k != null) {
                k.hide(WindowInsets.Type.systemBars());
                k.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean has) { super.onWindowFocusChanged(has); if (has) hideBars(); }

    // ---------------------------------------------------------------- interfaz

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.PANEL);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), 0, dp(6), 0);
        top.addView(icon(R.drawable.ic_back, "Volver a mis dibujos", v -> close()));
        title = Ui.title(this, "", 20);
        title.setSingleLine();
        title.setPadding(dp(8), 0, dp(12), 0);
        title.setOnClickListener(v -> renameDoc());
        top.addView(title);
        status = Ui.text(this, "", 13, Ui.MUTED);
        top.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        undo = icon(R.drawable.ic_undo, "Deshacer", v -> canvas.undo());
        redo = icon(R.drawable.ic_redo, "Rehacer", v -> canvas.redo());
        symmetryBtn = icon(R.drawable.ic_symmetry, "Simetría", this::pickSymmetry);
        rulerBtn = icon(R.drawable.ic_ruler, "Regla", v -> {
            canvas.setRuler(!canvas.isRuler());
            rulerBtn.setSelected(canvas.isRuler());
        });
        layersBtn = icon(R.drawable.ic_layers, "Capas", v -> toggle(layersPanel));
        top.addView(undo);
        top.addView(redo);
        top.addView(gap());
        top.addView(symmetryBtn);
        top.addView(rulerBtn);
        top.addView(icon(R.drawable.ic_photo, "Agregar una foto", v -> pickPhoto()));
        top.addView(gap());
        top.addView(layersBtn);
        top.addView(icon(R.drawable.ic_share, "Guardar o compartir", this::exportMenu));
        top.addView(icon(R.drawable.ic_more, "Más opciones", this::moreMenu));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        LinearLayout mid = new LinearLayout(this);
        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setPadding(dp(6), dp(4), dp(6), dp(8));
        brushBtn = tool(rail, CanvasView.Tool.BRUSH, R.drawable.ic_brush, "Pincel");
        tool(rail, CanvasView.Tool.ERASER, R.drawable.ic_eraser, "Borrador");
        tool(rail, CanvasView.Tool.FILL, R.drawable.ic_fill, "Rellenar");
        tool(rail, CanvasView.Tool.PICK, R.drawable.ic_picker, "Tomar color del dibujo");
        tool(rail, CanvasView.Tool.LINE, R.drawable.ic_line, "Línea recta");
        tool(rail, CanvasView.Tool.RECT, R.drawable.ic_rect, "Rectángulo");
        tool(rail, CanvasView.Tool.ELLIPSE, R.drawable.ic_ellipse, "Elipse");
        tool(rail, CanvasView.Tool.MOVE, R.drawable.ic_move, "Mover capa");
        colorBtn = new View(this);
        colorBtn.setContentDescription("Color");
        colorBtn.setFocusable(true);
        colorBtn.setOnClickListener(v -> toggle(colorPanel));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(44), dp(44));
        cp.setMargins(dp(2), dp(10), dp(2), 0);
        rail.addView(colorBtn, cp);
        ScrollView rs = new ScrollView(this);
        rs.setVerticalScrollBarEnabled(false);
        rs.addView(rail);
        mid.addView(rs, new LinearLayout.LayoutParams(dp(60), -1));

        FrameLayout stage = new FrameLayout(this);
        stage.addView(canvas, new FrameLayout.LayoutParams(-1, -1));
        brushPanel = panel(buildBrushes(), "Pinceles", 272, Gravity.START);
        colors = new ColorPanel(this, prefs, c -> { canvas.color = c; prefs.edit().putInt("color", c).apply(); showColorButton(); });
        colorPanel = panel(colors, "Color", 312, Gravity.START);
        layers = new LayersPanel(this, this);
        layersPanel = panel(layers, "Capas", 320, Gravity.END);
        stage.addView(brushPanel);
        stage.addView(colorPanel);
        stage.addView(layersPanel);

        LinearLayout mv = new LinearLayout(this);
        mv.setGravity(Gravity.CENTER_VERTICAL);
        mv.setBackground(Ui.box(this, Ui.PANEL, 16));
        mv.setPadding(dp(18), dp(8), dp(8), dp(8));
        TextView hint = Ui.text(this, "Arrastra para mover. Con dos dedos cambias tamaño y giro.", 14, Ui.TEXT);
        hint.setPadding(0, 0, dp(16), 0);
        mv.addView(hint);
        mv.addView(Ui.button(this, "Listo", true, v -> selectTool(CanvasView.Tool.BRUSH)));
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ml.bottomMargin = dp(20);
        moveBar = mv;
        moveBar.setVisibility(View.GONE);
        stage.addView(moveBar, ml);

        TextView ld = Ui.title(this, "Abriendo tu dibujo…", 24);
        ld.setGravity(Gravity.CENTER);
        ld.setBackgroundColor(Ui.WORK);
        ld.setClickable(true);
        loading = ld;
        stage.addView(ld, new FrameLayout.LayoutParams(-1, -1));
        mid.addView(stage, new LinearLayout.LayoutParams(0, -1, 1));
        root.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = in.getInsets(WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, b.bottom);
            }
            return in;
        });
        return root;
    }

    private View buildBrushes() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        brushList = new LinearLayout(this);
        brushList.setOrientation(LinearLayout.VERTICAL);
        size = new SliderView(this, "Tamaño", v -> Math.round(sizeOf(v)) + " px", (v, done) -> {
            Brush b = current();
            b.size = sizeOf(v);
            if (done) prefs.edit().putFloat("t_" + b.key, b.size).apply();
        });
        opacity = new SliderView(this, "Opacidad", v -> Math.round(Math.max(0.02f, v) * 100) + " %", (v, done) -> {
            Brush b = current();
            b.opacity = Math.max(0.02f, v);
            if (done) prefs.edit().putFloat("o_" + b.key, b.opacity).apply();
        });
        steady = new SliderView(this, "Pulso firme", v -> Math.round(v * 100) + " %", (v, done) -> {
            canvas.stabilizer = v;
            if (done) prefs.edit().putFloat("pulso", v).apply();
        });
        steady.set(canvas.stabilizer);
        box.addView(size);
        box.addView(opacity);
        box.addView(steady);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        box.addView(brushList, p);
        return box;
    }

    private static float sizeOf(float v) { return 1 + 399 * v * v; }
    private static float sliderOf(float s) { return (float) Math.sqrt((s - 1) / 399); }

    private Brush current() { return canvas.tool == CanvasView.Tool.ERASER ? canvas.eraser : canvas.brush; }

    private void refreshBrushes() {
        size.set(sliderOf(current().size));
        opacity.set(current().opacity);
        brushList.removeAllViews();
        if (canvas.tool == CanvasView.Tool.ERASER) return;
        for (int i = 0; i < brushes.length; i++) {
            final int n = i;
            boolean on = brushes[i] == canvas.brush;
            BrushRow r = new BrushRow(this, brushes[i], on);
            r.setOnClickListener(v -> {
                canvas.brush = brushes[n];
                prefs.edit().putInt("pincel", n).apply();
                refreshBrushes();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(54));
            p.bottomMargin = dp(4);
            brushList.addView(r, p);
        }
        if (canvas.tool == CanvasView.Tool.RECT || canvas.tool == CanvasView.Tool.ELLIPSE) {
            TextView t = Ui.button(this, canvas.fillShapes ? "Figura rellena" : "Solo contorno", false, v -> {
                canvas.fillShapes = !canvas.fillShapes;
                refreshBrushes();
            });
            brushList.addView(t, 0);
        }
    }

    private View panel(View content, String name, int width, int side) {
        LinearLayout in = new LinearLayout(this);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setPadding(dp(16), dp(14), dp(16), dp(16));
        TextView t = Ui.title(this, name, 20);
        t.setPadding(0, 0, 0, dp(10));
        in.addView(t);
        in.addView(content, new LinearLayout.LayoutParams(-1, -2));
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        s.setBackground(Ui.box(this, Ui.PANEL, 18));
        s.setClipToOutline(true);
        s.setElevation(dp(8));
        s.addView(in);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(width), -2, Gravity.TOP | side);
        p.setMargins(dp(10), dp(10), dp(10), dp(10));
        s.setLayoutParams(p);
        s.setVisibility(View.GONE);
        return s;
    }

    private void toggle(View p) {
        boolean show = p.getVisibility() != View.VISIBLE;
        closePanels();
        if (!show) return;
        if (p == layersPanel) { canvas.applyTransform(); layers.refresh(); layersBtn.setSelected(true); }
        if (p == brushPanel) refreshBrushes();
        p.setVisibility(View.VISIBLE);
    }

    private boolean closePanels() {
        boolean any = false;
        for (View p : new View[]{brushPanel, colorPanel, layersPanel}) {
            any |= p.getVisibility() == View.VISIBLE;
            p.setVisibility(View.GONE);
        }
        layersBtn.setSelected(false);
        releaseKeyboard();
        return any;
    }

    private void releaseKeyboard() {
        canvas.requestFocus();
        android.view.inputmethod.InputMethodManager k = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (k != null) k.hideSoftInputFromWindow(canvas.getWindowToken(), 0);
    }

    private ImageButton tool(LinearLayout rail, CanvasView.Tool t, int icon, String label) {
        ImageButton b = Ui.icon(this, icon, label, v -> {
            boolean paints = t != CanvasView.Tool.FILL && t != CanvasView.Tool.PICK && t != CanvasView.Tool.MOVE;
            if (canvas.tool == t && paints) toggle(brushPanel);
            else selectTool(t);
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(48), dp(48));
        p.topMargin = dp(4);
        rail.addView(b, p);
        tools.put(t, b);
        return b;
    }

    private void selectTool(CanvasView.Tool t) {
        closePanels();
        canvas.setTool(t);
        for (Map.Entry<CanvasView.Tool, ImageButton> e : tools.entrySet()) e.getValue().setSelected(e.getKey() == t);
        moveBar.setVisibility(t == CanvasView.Tool.MOVE ? View.VISIBLE : View.GONE);
    }

    private ImageButton icon(int res, String label, View.OnClickListener l) {
        ImageButton b = Ui.icon(this, res, label, l);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return b;
    }

    private View gap() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(14), 1));
        return v;
    }

    private int dp(float v) { return Ui.dp(this, v); }

    private void showColor() { colors.show(canvas.color); showColorButton(); }

    private void showColorButton() {
        android.graphics.drawable.GradientDrawable d = Ui.box(this, canvas.color, 22);
        d.setStroke(dp(3), Ui.TEXT);
        colorBtn.setBackground(d);
    }

    private void refreshHistory() {
        undo.setEnabled(doc != null && (doc.history.canUndo() || canvas.hasTransform()));
        redo.setEnabled(doc != null && doc.history.canRedo());
    }

    // ---------------------------------------------------------------- avisos del lienzo y de las capas

    @Override public void onColorPicked(int c) { canvas.color = c; prefs.edit().putInt("color", c).apply(); showColor(); }

    @Override public void onDocChanged() {
        dirty();
        refreshHistory();
        if (canvas.tool == CanvasView.Tool.BRUSH || canvas.tool == CanvasView.Tool.FILL) colors.used(canvas.color);
        if (layersPanel.getVisibility() == View.VISIBLE) layers.refresh();
        canvas.invalidate();
    }

    @Override public void onCanvasTouched() {
        if (brushPanel.getVisibility() == View.VISIBLE || colorPanel.getVisibility() == View.VISIBLE) {
            brushPanel.setVisibility(View.GONE);
            colorPanel.setVisibility(View.GONE);
            releaseKeyboard();
        }
    }

    @Override public void onPenSeen() {
        if (prefs.contains("dedo")) return;
        // la primera vez que se usa el S Pen, la mano deja de pintar
        canvas.fingerDraws = false;
        prefs.edit().putBoolean("dedo", false).apply();
        message("S Pen detectado: el dedo ahora mueve el lienzo");
    }

    @Override public void beforeChange() { canvas.cancelStroke(); canvas.applyTransform(); }

    @Override public void afterChange() { dirty(); refreshHistory(); canvas.invalidate(); }

    @Override public int currentColor() { return canvas.color; }

    @Override public void message(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override public void renameLayer(Layer l) {
        ask("Nombre de la capa", l.name, n -> { l.name = n; dirty(); layers.refresh(); });
    }

    private void renameDoc() {
        if (doc != null) ask("Nombre del dibujo", doc.title, n -> { doc.title = n; title.setText(n); dirty(); });
    }

    private void ask(String what, String value, java.util.function.Consumer<String> ok) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setSingleLine();
        e.selectAll();
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(22), dp(6), dp(22), 0);
        f.addView(e);
        new AlertDialog.Builder(this).setTitle(what).setView(f)
                .setPositiveButton("Guardar", (d, w) -> {
                    String t = e.getText().toString().trim();
                    if (!t.isEmpty()) ok.accept(t);
                }).setNegativeButton("Cancelar", null).show();
    }

    // ---------------------------------------------------------------- menús

    private void pickSymmetry(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        for (int i = 0; i < Symmetry.NAMES.length; i++) m.getMenu().add(0, i, i, Symmetry.NAMES[i]);
        m.getMenu().setGroupCheckable(0, true, true);
        m.getMenu().findItem(canvas.symmetry).setChecked(true);
        m.setOnMenuItemClickListener(it -> {
            canvas.symmetry = it.getItemId();
            symmetryBtn.setSelected(canvas.symmetry != Symmetry.NONE);
            canvas.invalidate();
            return true;
        });
        m.show();
    }

    private void moreMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Ver todo el lienzo");
        m.getMenu().add(0, 2, 1, "Dibujar con el dedo").setCheckable(true).setChecked(canvas.fingerDraws);
        m.getMenu().add(0, 3, 2, "Cambiar nombre");
        m.getMenu().add(0, 4, 3, "Ayuda");
        m.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1: canvas.fit(); break;
                case 2:
                    canvas.fingerDraws = !canvas.fingerDraws;
                    prefs.edit().putBoolean("dedo", canvas.fingerDraws).apply();
                    break;
                case 3: renameDoc(); break;
                default:
                    new AlertDialog.Builder(this).setTitle("Gestos").setMessage(
                            "Dos dedos: mover y acercar el lienzo\n"
                                    + "Toque con dos dedos: deshacer\n"
                                    + "Toque con tres dedos: rehacer\n"
                                    + "Botón del S Pen mientras dibujas: borrar\n"
                                    + "S Pen acostado con Lápiz: sombrear\n"
                                    + "Tocar otra vez la herramienta: tamaño y tipo de pincel\n"
                                    + "Mantener oprimida una capa: cambiar su nombre")
                            .setPositiveButton("Entendido", null).show();
            }
            return true;
        });
        m.show();
    }

    private void exportMenu(View anchor) {
        if (doc == null) return;
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Guardar imagen en la Galería");
        m.getMenu().add(0, 2, 1, "Compartir imagen");
        m.setOnMenuItemClickListener(it -> { export(it.getItemId() == 2); return true; });
        m.show();
    }

    private void export(boolean share) {
        canvas.applyTransform();
        final Bitmap b;
        try { b = doc.flatten(); } catch (OutOfMemoryError e) { message("No hay memoria suficiente para exportar"); return; }
        final String name = doc.title.replaceAll("[\\\\/:*?\"<>|]", "-") + ".png";
        Doc.IO.execute(() -> {
            Uri u = null;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Pintaleria");
                v.put(MediaStore.Images.Media.IS_PENDING, 1);
                u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (u == null) throw new java.io.IOException("Galería no disponible");
                try (OutputStream o = getContentResolver().openOutputStream(u)) {
                    if (o == null || !b.compress(Bitmap.CompressFormat.PNG, 100, o)) throw new java.io.IOException("PNG");
                }
                v.clear();
                v.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(u, v, null, null);
                final Uri done = u;
                ui.post(() -> {
                    message("Imagen guardada en la Galería, álbum Pintaleria");
                    if (share && !isDestroyed()) startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("image/png")
                            .putExtra(Intent.EXTRA_STREAM, done).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir dibujo"));
                });
            } catch (Exception e) {
                if (u != null) getContentResolver().delete(u, null, null);
                ui.post(() -> message("No se pudo guardar la imagen"));
            }
        });
    }

    // ---------------------------------------------------------------- fotos

    static Intent photoIntent() {
        if (android.os.Build.VERSION.SDK_INT >= 33) return new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
    }

    private void pickPhoto() {
        if (doc == null) return;
        if (doc.layers.size() >= Doc.MAX_LAYERS) { message("Ya hay " + Doc.MAX_LAYERS + " capas; une o elimina una primero"); return; }
        startActivityForResult(photoIntent(), PICK_PHOTO);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_PHOTO && res == RESULT_OK && data != null && data.getData() != null) {
            if (doc == null) pendingPhoto = data.getData(); else importPhoto(data.getData());
        }
    }

    static Bitmap decode(android.content.Context c, Uri u, int max) throws java.io.IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(), u), (d, info, s) -> {
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            float k = Math.min(1, (float) max / Math.max(w, h));
            d.setTargetSize(Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)));
        });
    }

    private void importPhoto(Uri u) {
        Doc.IO.execute(() -> {
            try {
                Bitmap b = decode(this, u, 2560);
                Bitmap full = Doc.blank(doc.w, doc.h);
                Doc.drawFitted(b, full);
                ui.post(() -> {
                    if (isDestroyed()) return;
                    beforeChange();
                    Layer l = doc.newLayer("Foto", full);
                    if (doc.addLayer(l)) { afterChange(); selectTool(CanvasView.Tool.MOVE); }
                });
            } catch (Exception | OutOfMemoryError e) { ui.post(() -> message("No se pudo abrir esa foto")); }
        });
    }

    // ---------------------------------------------------------------- guardado

    private void dirty() {
        unsaved = true;
        status.setText("");
        ui.removeCallbacks(autosave);
        ui.postDelayed(autosave, 8000);
    }

    private void save() { save(null); }

    private void save(Runnable then) {
        ui.removeCallbacks(autosave);
        if (doc == null || !unsaved) { if (then != null) then.run(); return; }
        unsaved = false;
        doc.save(err -> {
            if (err != null) {
                unsaved = true;
                closing = false;
                message("No se pudo guardar. Revisa el espacio libre de la tablet");
                return;
            }
            if (!unsaved) status.setText("Guardado");
            if (then != null) then.run();
        });
    }

    private void close() {
        if (closing) return;
        closing = true;
        canvas.cancelStroke();
        canvas.applyTransform();
        save(this::finish);
    }

    @Override public void onBackPressed() { if (!closePanels()) close(); }

    @Override protected void onPause() {
        super.onPause();
        if (doc != null && !closing) { canvas.cancelStroke(); canvas.applyTransform(); save(); }
    }

    @Override protected void onDestroy() {
        ui.removeCallbacks(autosave);
        super.onDestroy();
    }
}
