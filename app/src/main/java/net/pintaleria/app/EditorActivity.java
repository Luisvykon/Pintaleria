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

public final class EditorActivity extends Activity implements CanvasView.Host, LayersPanel.Host, FilterPanel.Host {
    static final String EXTRA_DIR = "carpeta";
    private static final int PICK_PHOTO = 7;

    private Doc doc;
    private boolean unsaved, closing;
    private CanvasView canvas;
    private ColorPanel colors;
    private LayersPanel layers;
    private LinearLayout brushList;
    private View brushPanel, colorPanel, layersPanel, filterPanel, loading, moveBar, selectBar;
    private FilterPanel filters;
    private LinearLayout chips;
    private TextView selShapeBtn, selModeBtn, perspectiveBtn;
    private SliderView quickSize, quickOpacity, thin;
    private ImageButton swapBtn;
    private int group;
    private final Runnable record = this::recordFrame;
    private long lastFrame;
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
        canvas.smudge = Brush.smudge();
        canvas.blur = Brush.blur();
        canvas.longPressPicks = prefs.getBoolean("cuentagotas", true);
        canvas.fillTolerance = prefs.getInt("tolerancia", canvas.fillTolerance);
        for (Brush b : new Brush[]{canvas.eraser, canvas.smudge, canvas.blur}) loadBrush(b);
        for (Brush b : brushes) loadBrush(b);
        canvas.brush = brushes[Math.max(0, Math.min(brushes.length - 1, prefs.getInt("pincel", 1)))];
        group = canvas.brush.group;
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
        filters.setDoc(d);
        title.setText(d.title);
        loading.setVisibility(View.GONE);
        refreshHistory();
        if (pendingPhoto != null) { Uri u = pendingPhoto; pendingPhoto = null; importPhoto(u); }
    }

    private void loadBrush(Brush b) {
        b.size = prefs.getFloat("t_" + b.key, b.size);
        b.opacity = prefs.getFloat("o_" + b.key, b.opacity);
        b.minSize = prefs.getFloat("m_" + b.key, b.minSize);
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
        rulerBtn = icon(R.drawable.ic_ruler, "Regla", this::pickRuler);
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
        tool(rail, CanvasView.Tool.SMUDGE, R.drawable.ic_smudge, "Dedo");
        tool(rail, CanvasView.Tool.BLUR, R.drawable.ic_blur, "Desenfocar");
        tool(rail, CanvasView.Tool.FILL, R.drawable.ic_fill, "Rellenar");
        tool(rail, CanvasView.Tool.PICK, R.drawable.ic_picker, "Tomar color del dibujo");
        tool(rail, CanvasView.Tool.SELECT, R.drawable.ic_select, "Seleccionar");
        tool(rail, CanvasView.Tool.LINE, R.drawable.ic_line, "Línea recta");
        tool(rail, CanvasView.Tool.RECT, R.drawable.ic_rect, "Rectángulo");
        tool(rail, CanvasView.Tool.ELLIPSE, R.drawable.ic_ellipse, "Elipse");
        tool(rail, CanvasView.Tool.MOVE, R.drawable.ic_move, "Mover capa");
        for (ImageButton b : new ImageButton[]{icon(R.drawable.ic_text, "Texto", v -> addText()), icon(R.drawable.ic_filter, "Filtros", v -> toggle(filterPanel))}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(48), dp(48));
            p.topMargin = dp(4);
            rail.addView(b, p);
        }
        ScrollView rs = new ScrollView(this);
        rs.setVerticalScrollBarEnabled(false);
        rs.addView(rail);
        mid.addView(rs, new LinearLayout.LayoutParams(dp(60), -1));

        FrameLayout stage = new FrameLayout(this);
        stage.addView(canvas, new FrameLayout.LayoutParams(-1, -1));
        brushPanel = panel(buildBrushes(), "Pinceles", 300, Gravity.START);
        colors = new ColorPanel(this, prefs, c -> { canvas.color = c; prefs.edit().putInt("color", c).apply(); showColorButton(); });
        colorPanel = panel(colors, "Color", 312, Gravity.START);
        layers = new LayersPanel(this, this);
        layersPanel = panel(layers, "Capas", 320, Gravity.END);
        stage.addView(brushPanel);
        stage.addView(colorPanel);
        stage.addView(layersPanel);
        filters = new FilterPanel(this, canvas, this);
        filterPanel = panel(filters, "Filtros", 300, Gravity.END);
        stage.addView(filterPanel);

        LinearLayout mv = new LinearLayout(this);
        mv.setGravity(Gravity.CENTER_VERTICAL);
        mv.setBackground(Ui.box(this, Ui.PANEL, 16));
        mv.setPadding(dp(18), dp(8), dp(8), dp(8));
        TextView hint = Ui.text(this, "Arrastra, o usa las esquinas", 14, Ui.TEXT);
        hint.setPadding(0, 0, dp(16), 0);
        mv.addView(hint);
        perspectiveBtn = Ui.button(this, "Perspectiva: no", false, v -> {
            canvas.perspective = !canvas.perspective;
            perspectiveBtn.setText(canvas.perspective ? "Perspectiva: sí" : "Perspectiva: no");
            canvas.invalidate();
        });
        barButton(mv, perspectiveBtn);
        mv.addView(icon(R.drawable.ic_flip_h, "Voltear a lo ancho", v -> canvas.flipContent(true)));
        mv.addView(icon(R.drawable.ic_flip_v, "Voltear a lo alto", v -> canvas.flipContent(false)));
        mv.addView(icon(R.drawable.ic_turn, "Girar 90 grados", v -> canvas.turnContent(90)));
        mv.addView(Ui.button(this, "Listo", true, v -> selectTool(CanvasView.Tool.BRUSH)));
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ml.bottomMargin = dp(20);
        moveBar = mv;
        moveBar.setVisibility(View.GONE);
        stage.addView(moveBar, ml);

        LinearLayout sb = new LinearLayout(this);
        sb.setGravity(Gravity.CENTER_VERTICAL);
        sb.setBackground(Ui.box(this, Ui.PANEL, 16));
        sb.setPadding(dp(8), dp(8), dp(8), dp(8));
        selShapeBtn = Ui.button(this, "", false, v -> choose(v, new String[]{"Rectángulo", "Lazo", "Varita mágica"}, k -> { canvas.selShape = k; showSelection(); }));
        selModeBtn = Ui.button(this, "", false, v -> choose(v, new String[]{"Nueva", "Agregar", "Quitar"}, k -> { canvas.selMode = k; showSelection(); }));
        barButton(sb, selShapeBtn);
        barButton(sb, selModeBtn);
        sb.addView(icon(R.drawable.ic_all, "Seleccionar todo", v -> canvas.selectAll()));
        sb.addView(icon(R.drawable.ic_invert, "Invertir selección", v -> canvas.invertSelection()));
        sb.addView(icon(R.drawable.ic_deselect, "Quitar selección", v -> canvas.deselect()));
        sb.addView(icon(R.drawable.ic_copy, "Copiar", v -> canvas.copySelection()));
        sb.addView(icon(R.drawable.ic_paste, "Pegar en capa nueva", v -> paste()));
        sb.addView(icon(R.drawable.ic_trash, "Borrar lo seleccionado", v -> canvas.clearSelected()));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        sl.bottomMargin = dp(14);
        selectBar = sb;
        selectBar.setVisibility(View.GONE);
        stage.addView(selectBar, sl);
        showSelection();

        TextView ld = Ui.title(this, "Abriendo tu dibujo…", 24);
        ld.setGravity(Gravity.CENTER);
        ld.setBackgroundColor(Ui.WORK);
        ld.setClickable(true);
        loading = ld;
        stage.addView(ld, new FrameLayout.LayoutParams(-1, -1));
        mid.addView(stage, new LinearLayout.LayoutParams(0, -1, 1));
        root.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(quickBar(), new LinearLayout.LayoutParams(-1, dp(56)));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = in.getInsets(WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, b.bottom);
            }
            return in;
        });
        return root;
    }

    /** Barra de abajo: lo que más se usa, siempre a la mano. */
    private View quickBar() {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(6), 0, dp(12), 0);
        swapBtn = icon(R.drawable.ic_swap, "Cambiar entre pintar y borrar", v ->
                selectTool(canvas.tool == CanvasView.Tool.ERASER ? CanvasView.Tool.BRUSH : CanvasView.Tool.ERASER));
        b.addView(swapBtn);
        colorBtn = new View(this);
        colorBtn.setContentDescription("Color");
        colorBtn.setFocusable(true);
        colorBtn.setOnClickListener(v -> toggle(colorPanel));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(44), dp(44));
        cp.setMargins(dp(8), 0, dp(18), 0);
        b.addView(colorBtn, cp);
        quickSize = new SliderView(this, "Grosor", v -> Math.round(sizeOf(v)) + " px", (v, done) -> { setSize(v, done); size.set(v); });
        quickOpacity = new SliderView(this, "Opacidad", v -> Math.round(Math.max(0.02f, v) * 100) + " %", (v, done) -> { setOpacity(v, done); opacity.set(v); });
        quickSize.compact = quickOpacity.compact = true;
        b.addView(quickSize, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(0, -2, 1);
        op.leftMargin = dp(28);
        b.addView(quickOpacity, op);
        ImageButton flip = icon(R.drawable.ic_flip_h, "Ver en espejo", null);
        flip.setOnClickListener(v -> { canvas.flipView(); flip.setSelected(canvas.isFlipped()); });
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(dp(48), dp(48));
        fp.leftMargin = dp(18);
        b.addView(flip, fp);
        b.addView(icon(R.drawable.ic_fit, "Ver todo el lienzo", v -> canvas.fit()));
        return b;
    }

    private void setSize(float v, boolean done) {
        Brush b = current();
        b.size = sizeOf(v);
        if (done) prefs.edit().putFloat("t_" + b.key, b.size).apply();
    }

    private void setOpacity(float v, boolean done) {
        Brush b = current();
        b.opacity = Math.max(0.02f, v);
        if (done) prefs.edit().putFloat("o_" + b.key, b.opacity).apply();
    }

    private void barButton(LinearLayout bar, View v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin = dp(6);
        bar.addView(v, p);
    }

    private void choose(View anchor, String[] names, java.util.function.IntConsumer pick) {
        PopupMenu m = new PopupMenu(this, anchor);
        for (int i = 0; i < names.length; i++) m.getMenu().add(0, i, i, names[i]);
        m.setOnMenuItemClickListener(it -> { pick.accept(it.getItemId()); return true; });
        m.show();
    }

    private void showSelection() {
        selShapeBtn.setText(new String[]{"Rectángulo", "Lazo", "Varita mágica"}[canvas.selShape]);
        selModeBtn.setText(new String[]{"Nueva", "Agregar", "Quitar"}[canvas.selMode]);
    }

    private void paste() {
        Bitmap b = Doc.clipboard;
        if (doc == null || b == null) { message("Primero copia algo"); return; }
        beforeChange();
        try {
            Bitmap full = Doc.blank(doc.w, doc.h);
            new android.graphics.Canvas(full).drawBitmap(b, (doc.w - b.getWidth()) / 2f, (doc.h - b.getHeight()) / 2f, null);
            Bitmap old = doc.selection;
            if (!doc.addLayer(doc.newLayer("Pegado", full))) { message("El máximo es de " + Doc.MAX_LAYERS + " capas"); return; }
            if (old != null) doc.select(null);
            afterChange();
            selectTool(CanvasView.Tool.MOVE);
        } catch (OutOfMemoryError e) { message("No hay memoria suficiente; une algunas capas"); }
    }

    private void addText() {
        if (doc == null) return;
        closePanels();
        EditText e = new EditText(this);
        e.setHint("Escribe aquí");
        e.setMinLines(2);
        e.setContentDescription("Texto");
        final int[] style = {0, 0};
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(22), dp(6), dp(22), 0);
        f.addView(e);
        final String[] fonts = {"Moderna", "Clásica", "Manuscrita", "Máquina de escribir", "Condensada"};
        final String[] edges = {"Sin borde", "Borde blanco", "Borde negro"};
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(12), 0, 0);
        TextView font = Ui.button(this, "Letra: " + fonts[0], false, null), edge = Ui.button(this, edges[0], false, null);
        font.setOnClickListener(v -> choose(v, fonts, k -> { style[0] = k; font.setText("Letra: " + fonts[k]); e.setTypeface(face(k)); }));
        edge.setOnClickListener(v -> choose(v, edges, k -> { style[1] = k; edge.setText(edges[k]); }));
        barButton(row, font);
        barButton(row, edge);
        f.addView(row);
        new AlertDialog.Builder(this).setTitle("Agregar texto").setView(f)
                .setPositiveButton("Agregar", (d, w) -> {
                    String t = e.getText().toString();
                    if (!t.trim().isEmpty()) placeText(t, face(style[0]), style[1]);
                }).setNegativeButton("Cancelar", null).show();
    }

    private static android.graphics.Typeface face(int k) {
        String[] f = {"sans-serif-medium", "serif", "cursive", "monospace", "sans-serif-condensed"};
        return android.graphics.Typeface.create(f[k], android.graphics.Typeface.BOLD);
    }

    private void placeText(String t, android.graphics.Typeface face, int edge) {
        beforeChange();
        try {
            Bitmap full = Doc.blank(doc.w, doc.h);
            android.graphics.Canvas c = new android.graphics.Canvas(full);
            android.text.TextPaint p = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(face);
            int width = Math.round(doc.w * 0.86f);
            float px = doc.h * 0.13f;
            android.text.StaticLayout l;
            do {
                p.setTextSize(px);
                l = android.text.StaticLayout.Builder.obtain(t, 0, t.length(), p, width)
                        .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).build();
                px *= 0.85f;
            } while (l.getHeight() > doc.h * 0.86f && px > 12);
            c.translate((doc.w - width) / 2f, (doc.h - l.getHeight()) / 2f);
            if (edge > 0) {
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                p.setStrokeWidth(p.getTextSize() * 0.16f);
                p.setColor(edge == 1 ? android.graphics.Color.WHITE : android.graphics.Color.BLACK);
                l.draw(c);
                p.setStyle(android.graphics.Paint.Style.FILL);
            }
            p.setColor(canvas.color);
            l.draw(c);
            String n = t.trim().replace('\n', ' ');
            if (!doc.addLayer(doc.newLayer(n.length() > 18 ? n.substring(0, 18) + "…" : n, full))) { message("El máximo es de " + Doc.MAX_LAYERS + " capas"); return; }
            if (doc.selection != null) doc.select(null);
            afterChange();
            selectTool(CanvasView.Tool.MOVE);
        } catch (OutOfMemoryError e) { message("No hay memoria suficiente; une algunas capas"); }
    }

    private View buildBrushes() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        brushList = new LinearLayout(this);
        brushList.setOrientation(LinearLayout.VERTICAL);
        size = new SliderView(this, "Tamaño", v -> Math.round(sizeOf(v)) + " px", (v, done) -> { setSize(v, done); quickSize.set(v); });
        opacity = new SliderView(this, "Opacidad", v -> Math.round(Math.max(0.02f, v) * 100) + " %", (v, done) -> { setOpacity(v, done); quickOpacity.set(v); });
        thin = new SliderView(this, "Grosor con poca presión", v -> Math.round(v * 100) + " %", (v, done) -> {
            Brush b = current();
            b.minSize = Math.max(0.02f, v);
            if (done) prefs.edit().putFloat("m_" + b.key, b.minSize).apply();
        });
        steady = new SliderView(this, "Pulso firme", v -> Math.round(v * 100) + " %", (v, done) -> {
            canvas.stabilizer = v;
            if (done) prefs.edit().putFloat("pulso", v).apply();
        });
        steady.set(canvas.stabilizer);
        box.addView(size);
        box.addView(opacity);
        box.addView(thin);
        box.addView(steady);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        hs.addView(chips);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = dp(10);
        box.addView(hs, hp);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        box.addView(brushList, p);
        return box;
    }

    private static float sizeOf(float v) { return 1 + 399 * v * v; }
    private static float sliderOf(float s) { return (float) Math.sqrt((s - 1) / 399); }

    private Brush current() {
        switch (canvas.tool) {
            case ERASER: return canvas.eraser;
            case SMUDGE: return canvas.smudge;
            case BLUR: return canvas.blur;
            default: return canvas.brush;
        }
    }

    private void refreshQuick() {
        quickSize.set(sliderOf(current().size));
        quickOpacity.set(current().opacity);
    }

    private void refreshBrushes() {
        size.set(sliderOf(current().size));
        opacity.set(current().opacity);
        thin.set(current().minSize);
        refreshQuick();
        brushList.removeAllViews();
        chips.removeAllViews();
        if (current() != canvas.brush) return;
        for (int g = 0; g < Brush.GROUPS.length; g++) {
            final int n = g;
            TextView t = Ui.button(this, Brush.GROUPS[g], g == group, v -> { group = n; refreshBrushes(); });
            t.setTextSize(14);
            t.setPadding(dp(12), 0, dp(12), 0);
            t.setMinHeight(dp(44));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.rightMargin = dp(6);
            chips.addView(t, p);
        }
        for (int i = 0; i < brushes.length; i++) {
            final int n = i;
            if (brushes[i].group != group) continue;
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
        if (p == filterPanel) { if (doc == null) return; beforeChange(); filters.showList(); }
        p.setVisibility(View.VISIBLE);
    }

    private boolean closePanels() {
        boolean any = false;
        for (View p : new View[]{brushPanel, colorPanel, layersPanel, filterPanel}) {
            any |= p.getVisibility() == View.VISIBLE;
            p.setVisibility(View.GONE);
        }
        layersBtn.setSelected(false);
        if (filters.isOpen()) filters.close();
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
            boolean paints = t != CanvasView.Tool.FILL && t != CanvasView.Tool.PICK && t != CanvasView.Tool.MOVE && t != CanvasView.Tool.SELECT;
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
        selectBar.setVisibility(t == CanvasView.Tool.SELECT ? View.VISIBLE : View.GONE);
        swapBtn.setSelected(t == CanvasView.Tool.ERASER);
        refreshQuick();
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

    @Override public void onFilterApplied() { closePanels(); onDocChanged(); }

    @Override public void onFilterClosed() { canvas.invalidate(); }

    /** Un cuadro del video, solo cuando la mano ya descansó, para no estorbar al trazo. */
    private void recordFrame() {
        if (doc == null || isDestroyed() || !prefs.getBoolean("grabar", true)) return;
        lastFrame = android.os.SystemClock.uptimeMillis();
        doc.captureFrame();
    }

    @Override public void onDocChanged() {
        dirty();
        long since = android.os.SystemClock.uptimeMillis() - lastFrame;
        ui.removeCallbacks(record);
        ui.postDelayed(record, since > 6000 ? 60 : 700);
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

    @Override public void afterChange() {
        dirty();
        refreshHistory();
        canvas.invalidate();
        ui.removeCallbacks(record);
        ui.postDelayed(record, 900);
    }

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

    private void pickRuler(View anchor) {
        choose(anchor, new String[]{"Sin regla", "Regla recta", "Círculos concéntricos", "Líneas hacia un punto"}, k -> {
            canvas.setRuler(k);
            rulerBtn.setSelected(k != CanvasView.RULER_OFF);
        });
    }

    private void pickTolerance() {
        final int[] vals = {20, 56, 100, 150};
        final String[] names = {"Baja: solo colores casi iguales", "Normal", "Alta", "Muy alta"};
        int now = 1;
        for (int i = 0; i < vals.length; i++) if (vals[i] == canvas.fillTolerance) now = i;
        new AlertDialog.Builder(this).setTitle("Tolerancia del relleno y la varita").setSingleChoiceItems(names, now, (d, k) -> {
            canvas.fillTolerance = vals[k];
            prefs.edit().putInt("tolerancia", vals[k]).apply();
            d.dismiss();
        }).setNegativeButton("Cancelar", null).show();
    }

    private void videoMenu() {
        if (doc == null) return;
        int n = Doc.frameFiles(doc.dir).length;
        if (n < 5) { message("Dibuja un poco más: el video necesita al menos cinco pasos"); return; }
        final int[] secs = {15, 30, 60};
        new AlertDialog.Builder(this).setTitle("Duración máxima del video").setItems(new String[]{"15 segundos", "30 segundos", "1 minuto"}, (d, k) -> makeVideo(secs[k]))
                .setNegativeButton("Cancelar", null).show();
    }

    private void makeVideo(int seconds) {
        final TextView t = Ui.text(this, "Preparando…", 16, Ui.TEXT);
        t.setPadding(dp(24), dp(20), dp(24), dp(24));
        final AlertDialog wait = new AlertDialog.Builder(this).setTitle("Creando el video").setView(t).setCancelable(false).show();
        final File[] frames = Doc.frameFiles(doc.dir);
        final String name = "Proceso de " + doc.title.replaceAll("[\\\\/:*?\"<>|]", "-");
        new Thread(() -> {
            String end;
            try {
                VideoExport.run(getApplicationContext(), frames, seconds, name, pc -> ui.post(() -> t.setText(pc + " %")));
                end = "Video guardado en la Galería, álbum Pintaleria";
            } catch (Exception | OutOfMemoryError e) {
                android.util.Log.e("Pintaleria", "video", e);
                end = "No se pudo crear el video";
            }
            final String msg = end;
            ui.post(() -> { if (!isDestroyed()) wait.dismiss(); message(msg); });
        }, "video").start();
    }

    private void moreMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Ver todo el lienzo");
        m.getMenu().add(0, 2, 1, "Dibujar con el dedo").setCheckable(true).setChecked(canvas.fingerDraws);
        m.getMenu().add(0, 3, 2, "Cambiar nombre");
        m.getMenu().add(0, 5, 3, "Tolerancia del relleno");
        m.getMenu().add(0, 6, 4, "Tomar color al dejar quieta la punta").setCheckable(true).setChecked(canvas.longPressPicks);
        m.getMenu().add(0, 7, 5, "Grabar el proceso").setCheckable(true).setChecked(prefs.getBoolean("grabar", true));
        m.getMenu().add(0, 4, 6, "Ayuda");
        m.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1: canvas.fit(); break;
                case 2:
                    canvas.fingerDraws = !canvas.fingerDraws;
                    prefs.edit().putBoolean("dedo", canvas.fingerDraws).apply();
                    break;
                case 3: renameDoc(); break;
                case 5: pickTolerance(); break;
                case 6:
                    canvas.longPressPicks = !canvas.longPressPicks;
                    prefs.edit().putBoolean("cuentagotas", canvas.longPressPicks).apply();
                    break;
                case 7: prefs.edit().putBoolean("grabar", !prefs.getBoolean("grabar", true)).apply(); break;
                default:
                    new AlertDialog.Builder(this).setTitle("Gestos").setMessage(
                            "Dos dedos: mover, acercar y girar el lienzo\n"
                                    + "Dejar quieta la punta: tomar el color de ese lugar\n"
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
        m.getMenu().add(0, 3, 2, "Crear video del proceso");
        m.setOnMenuItemClickListener(it -> { if (it.getItemId() == 3) videoMenu(); else export(it.getItemId() == 2); return true; });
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
                    if (doc.addLayer(l)) { if (doc.selection != null) doc.select(null); afterChange(); selectTool(CanvasView.Tool.MOVE); }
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
        ui.removeCallbacks(record);
        super.onDestroy();
    }
}
