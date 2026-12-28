package net.pintaleria.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

/** Pantalla inicial: los dibujos guardados y las formas de empezar uno. */
public final class GalleryActivity extends Activity {
    private static final int PICK_PHOTO = 3;
    private static final java.util.Locale ES = new java.util.Locale("es", "MX");
    static final String[][] SHEETS = {{"mandala", "Mandala"}, {"mariposa", "Mariposa"}, {"flores", "Flores"},
            {"montanas", "Montañas"}, {"mar", "Fondo del mar"}, {"globos", "Globos"}};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout content;
    private boolean busy;
    private int generation;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(Ui.PANEL);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(36), dp(28), dp(36), dp(36));
        s.addView(content);
        s.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, b.bottom);
            }
            return in;
        });
        setContentView(s);
        content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) content.post(this::reload); });
    }

    @Override protected void onResume() { super.onResume(); busy = false; reload(); }

    private int dp(float v) { return Ui.dp(this, v); }

    private static final class Item { File dir; String title; Bitmap thumb; long when; }

    private void reload() {
        if (content.getWidth() == 0) return;
        final int g = ++generation;
        // pasa por la misma fila que el guardado, así siempre muestra lo último
        Doc.IO.execute(() -> {
            List<Item> items = new ArrayList<>();
            File[] fs = Doc.root(this).listFiles();
            if (fs != null) for (File f : fs) {
                try {
                    Item i = new Item();
                    i.dir = f;
                    i.title = Doc.readMeta(f).getString("titulo");
                    i.when = new File(f, "dibujo.json").lastModified();
                    i.thumb = BitmapFactory.decodeFile(new File(f, "mini.png").getPath());
                    items.add(i);
                } catch (Exception ignored) { /* carpeta incompleta: no se muestra ni se borra */ }
            }
            items.sort((a, b) -> Long.compare(b.when, a.when));
            ui.post(() -> { if (g == generation && !isDestroyed()) show(items); });
        });
    }

    private void show(List<Item> items) {
        content.removeAllViews();
        LinearLayout logo = new LinearLayout(this);
        logo.setGravity(Gravity.CENTER_VERTICAL);
        logo.setContentDescription("Pintaleria");
        ImageView cat = new ImageView(this), name = new ImageView(this);
        cat.setImageResource(R.drawable.logo_gato);
        name.setImageResource(R.drawable.logo_letras);
        logo.addView(cat, new LinearLayout.LayoutParams(dp(168), dp(155)));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(dp(271), dp(88));
        np.leftMargin = dp(18);
        logo.addView(name, np);
        content.addView(logo);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(20), 0, dp(26));
        addButton(row, "Nuevo dibujo", true, this::newMenu);
        addButton(row, "Lámina para colorear", false, v -> pickSheet());
        addButton(row, "Empezar con una foto", false, v -> startActivityForResult(EditorActivity.photoIntent(), PICK_PHOTO));
        content.addView(row);
        if (items.isEmpty()) {
            content.addView(Ui.text(this, "Aquí aparecerán tus dibujos. Se guardan solos mientras trabajas.", 16, Ui.MUTED));
            return;
        }
        int w = content.getWidth() - content.getPaddingLeft() - content.getPaddingRight(), gap = dp(18);
        int cols = Math.max(2, w / dp(270)), cell = (w - gap * (cols - 1)) / cols;
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(cols);
        for (int k = 0; k < items.size(); k++) {
            Item i = items.get(k);
            LinearLayout card = card(i.thumb, i.title,
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, ES).format(new Date(i.when)), cell);
            card.setOnClickListener(v -> open(i.dir));
            card.setOnLongClickListener(v -> { itemMenu(v, i); return true; });
            GridLayout.LayoutParams p = new GridLayout.LayoutParams();
            p.width = cell;
            p.setMargins(0, 0, k % cols == cols - 1 ? 0 : gap, dp(24));
            grid.addView(card, p);
        }
        content.addView(grid);
        content.addView(Ui.text(this, "Mantén oprimido un dibujo para cambiar su nombre, duplicarlo o eliminarlo.", 13, Ui.MUTED));
    }

    private void addButton(LinearLayout row, String t, boolean primary, View.OnClickListener l) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin = dp(10);
        row.addView(Ui.button(this, t, primary, l), p);
    }

    private LinearLayout card(Bitmap img, String name, String sub, int cell) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setFocusable(true);
        ImageView v = new ImageView(this);
        v.setImageBitmap(img);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setBackground(Ui.box(this, Ui.WORK, 10));
        v.setClipToOutline(true);
        c.addView(v, new LinearLayout.LayoutParams(-1, cell * 5 / 8));
        TextView t = Ui.text(this, name, 16, Ui.TEXT);
        t.setSingleLine();
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(0, dp(8), 0, 0);
        c.addView(t);
        if (sub != null) c.addView(Ui.text(this, sub, 13, Ui.MUTED));
        c.setContentDescription(name);
        return c;
    }

    // ---------------------------------------------------------------- empezar un dibujo

    private String freshTitle(String base) {
        return base + " " + DateFormat.getDateInstance(DateFormat.MEDIUM, ES).format(new Date());
    }

    private void newMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 0, 0, "Horizontal, 2560 × 1600");
        m.getMenu().add(0, 1, 1, "Vertical, 1600 × 2560");
        m.getMenu().add(0, 2, 2, "Cuadrado, 2048 × 2048");
        m.setOnMenuItemClickListener(it -> {
            int k = it.getItemId();
            start(() -> Doc.create(this, k == 0 ? 2560 : k == 1 ? 1600 : 2048, k == 0 ? 1600 : k == 1 ? 2560 : 2048, freshTitle("Dibujo")));
            return true;
        });
        m.show();
    }

    private interface Maker { Doc make() throws Exception; }

    private void start(Maker maker) {
        if (busy) return;
        busy = true;
        Doc.IO.execute(() -> {
            try {
                Doc d = maker.make();
                ui.post(() -> d.save(err -> {
                    busy = false;
                    if (err != null) fail(); else open(d.dir);
                }));
            } catch (Exception | OutOfMemoryError e) { ui.post(() -> { busy = false; fail(); }); }
        });
    }

    private void fail() { Toast.makeText(this, "No se pudo crear el dibujo", Toast.LENGTH_LONG).show(); }

    private void open(File dir) {
        startActivity(new Intent(this, EditorActivity.class).putExtra(EditorActivity.EXTRA_DIR, dir.getPath()));
    }

    private Bitmap asset(String key, int sample) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        try (InputStream in = getAssets().open("laminas/" + key + ".png")) { return BitmapFactory.decodeStream(in, null, o); }
    }

    private void pickSheet() {
        GridLayout g = new GridLayout(this);
        g.setColumnCount(3);
        g.setPadding(dp(20), dp(16), dp(8), dp(4));
        int cell = Math.min(dp(230), (getResources().getDisplayMetrics().widthPixels - dp(150)) / 3);
        ScrollView sv = new ScrollView(this);
        sv.addView(g);
        final AlertDialog d = new AlertDialog.Builder(this).setTitle("Elige una lámina").setView(sv).setNegativeButton("Cancelar", null).create();
        for (String[] s : SHEETS) {
            Bitmap b = null;
            try {
                Bitmap line = asset(s[0], 4);
                b = Bitmap.createBitmap(line.getWidth(), line.getHeight(), Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);
                Doc.drawFitted(line, b);
            } catch (IOException ignored) { /* se muestra solo el nombre */ }
            LinearLayout c = card(b, s[1], null, cell);
            ((TextView) c.getChildAt(1)).setTextColor(new TextView(d.getContext()).getCurrentTextColor());
            c.setOnClickListener(v -> { d.dismiss(); fromSheet(s); });
            GridLayout.LayoutParams p = new GridLayout.LayoutParams();
            p.width = cell;
            p.setMargins(0, 0, dp(12), dp(14));
            g.addView(c, p);
        }
        d.show();
        if (d.getWindow() != null) d.getWindow().setLayout(cell * 3 + dp(110), -2);
    }

    private void fromSheet(String[] s) {
        start(() -> {
            Doc d = Doc.create(this, 2560, 1600, freshTitle(s[1]));
            d.layers.get(0).name = "Color";
            Layer l = d.newLayer("Líneas");
            Doc.drawFitted(asset(s[0], 1), l.bmp);
            l.locked = true;
            d.layers.add(l);
            d.active = 0;
            return d;
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK_PHOTO || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        start(() -> {
            Bitmap b = EditorActivity.decode(this, u, 2560);
            Doc d = Doc.create(this, b.getWidth(), b.getHeight(), freshTitle("Foto"));
            Layer photo = d.layers.get(0);
            photo.name = "Foto";
            Doc.drawFitted(b, photo.bmp);
            photo.locked = true;
            d.layers.add(d.newLayer("Dibujo"));
            d.active = 1;
            return d;
        });
    }

    // ---------------------------------------------------------------- opciones de cada dibujo

    private void itemMenu(View anchor, Item i) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Cambiar nombre");
        m.getMenu().add(0, 2, 1, "Duplicar");
        m.getMenu().add(0, 3, 2, "Eliminar");
        m.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 1) rename(i);
            else if (it.getItemId() == 2) files(() -> {
                File to = new File(Doc.root(this), String.valueOf(System.currentTimeMillis()));
                Files.createDirectory(to.toPath());
                File[] all = i.dir.listFiles();
                if (all == null) throw new IOException("Vacío");
                // el índice se copia al final: una copia a medias nunca aparece en la lista
                Arrays.sort(all, (a, b) -> Boolean.compare(a.getName().equals("dibujo.json"), b.getName().equals("dibujo.json")));
                for (File f : all) Files.copy(f.toPath(), new File(to, f.getName()).toPath());
                Doc.writeTitle(to, i.title + " copia");
            });
            else new AlertDialog.Builder(this).setTitle("¿Eliminar «" + i.title + "»?")
                        .setMessage("Esta acción no se puede deshacer.")
                        .setPositiveButton("Eliminar", (d, w) -> files(() -> {
                            File[] all = i.dir.listFiles();
                            if (all != null) for (File f : all) Files.delete(f.toPath());
                            Files.delete(i.dir.toPath());
                        })).setNegativeButton("Cancelar", null).show();
            return true;
        });
        m.show();
    }

    private void rename(Item i) {
        EditText e = new EditText(this);
        e.setSingleLine();
        e.setText(i.title);
        e.selectAll();
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(22), dp(6), dp(22), 0);
        f.addView(e);
        new AlertDialog.Builder(this).setTitle("Nombre del dibujo").setView(f)
                .setPositiveButton("Guardar", (d, w) -> {
                    String t = e.getText().toString().trim();
                    if (!t.isEmpty()) files(() -> Doc.writeTitle(i.dir, t));
                }).setNegativeButton("Cancelar", null).show();
    }

    private interface Work { void run() throws Exception; }

    private void files(Work w) {
        Doc.IO.execute(() -> {
            try { w.run(); } catch (Exception e) {
                ui.post(() -> Toast.makeText(this, "No se pudo completar la acción", Toast.LENGTH_LONG).show());
            }
            ui.post(this::reload);
        });
    }
}
