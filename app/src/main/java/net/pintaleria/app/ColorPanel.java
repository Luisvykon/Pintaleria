package net.pintaleria.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

final class ColorPanel extends LinearLayout {
    private static final int[] PALETTE = {
            0xff1d2a44, 0xff000000, 0xff5b5f66, 0xffa8a59d, 0xffffffff, 0xff7a4a2b, 0xffc98f5a, 0xfff1cfa8,
            0xffc62839, 0xffff6b4a, 0xffffa62b, 0xffffd84d, 0xffa7c957, 0xff3a8f5c, 0xff14695f, 0xff4cc3c7,
            0xff2f7fd6, 0xff2b3fa0, 0xff6b3fa0, 0xffa65bc9, 0xffe26fb0, 0xffffb7c8, 0xff8e1f4f, 0xff4b1d3f};

    private final IntConsumer picked;
    private final Square square;
    private final Hue hue;
    private final EditText hex;
    private final GridLayout recents;
    private final SharedPreferences prefs;
    private final float[] hsv = {0, 0, 0};
    private final List<Integer> recent = new ArrayList<>();

    ColorPanel(Context c, SharedPreferences prefs, IntConsumer picked) {
        super(c);
        this.picked = picked;
        this.prefs = prefs;
        setOrientation(VERTICAL);
        int g = Ui.dp(c, 12);
        hex = new EditText(c);
        hex.setSingleLine();
        // si no, Android toma los trazos del S Pen como escritura a mano para este campo
        if (android.os.Build.VERSION.SDK_INT >= 33) hex.setAutoHandwritingEnabled(false);
        hex.setTextColor(Ui.TEXT);
        hex.setTextSize(15);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hex.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        hex.setContentDescription("Código del color");
        hex.setBackground(Ui.box(c, Ui.RAISED, 10));
        hex.setPadding(g, g, g, g);
        hex.setOnEditorActionListener((v, id, e) -> {
            String t = hex.getText().toString().trim();
            try {
                choose(Color.parseColor(t.startsWith("#") ? t : "#" + t) | 0xff000000);
                hex.clearFocus();
            } catch (IllegalArgumentException x) { hex.setError("Usa seis cifras, por ejemplo #FF6B4A"); }
            return false;
        });
        LayoutParams hp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        hp.bottomMargin = g;
        addView(hex, hp);
        square = new Square(c);
        addView(square, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(c, 190)));
        hue = new Hue(c);
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(c, 36));
        lp.topMargin = g;
        addView(hue, lp);


        addLabel("Paleta");
        GridLayout pal = new GridLayout(c);
        pal.setColumnCount(8);
        for (int k : PALETTE) pal.addView(swatch(k));
        addView(pal);
        addLabel("Usados");
        recents = new GridLayout(c);
        recents.setColumnCount(8);
        addView(recents);
        for (String s : prefs.getString("usados", "").split(","))
            if (!s.isEmpty()) recent.add(Integer.parseInt(s));
        showRecents();
    }

    private void addLabel(String t) {
        View v = Ui.text(getContext(), t, 13, Ui.MUTED);
        v.setPadding(0, Ui.dp(getContext(), 14), 0, Ui.dp(getContext(), 6));
        addView(v);
    }

    private View swatch(int color) {
        View v = new View(getContext());
        GradientDrawable d = Ui.box(getContext(), color, 8);
        d.setStroke(Ui.dp(getContext(), 1), 0x55ffffff);
        v.setBackground(d);
        v.setContentDescription("Color " + code(color));
        v.setFocusable(true);
        v.setOnClickListener(x -> choose(color));
        GridLayout.LayoutParams p = new GridLayout.LayoutParams();
        p.width = Ui.dp(getContext(), 30);
        p.height = Ui.dp(getContext(), 34);
        p.setMargins(0, 0, Ui.dp(getContext(), 5), Ui.dp(getContext(), 6));
        v.setLayoutParams(p);
        return v;
    }

    private static String code(int c) { return String.format("#%06X", c & 0xffffff); }

    private void choose(int c) { show(c); picked.accept(c); }

    void show(int c) {
        float h = hsv[0], s = hsv[1];
        Color.colorToHSV(c, hsv);
        if (hsv[1] == 0) hsv[0] = h;
        if (hsv[2] == 0) hsv[1] = s;
        refresh();
    }

    private void refresh() {
        if (!hex.hasFocus()) hex.setText(code(Color.HSVToColor(hsv)));
        square.invalidate();
        hue.invalidate();
    }

    private void fromHsv() { refresh(); picked.accept(Color.HSVToColor(hsv)); }

    /** Registra un color cuando de verdad se usa para pintar. */
    void used(int c) {
        if (!recent.isEmpty() && recent.get(0) == c) return;
        recent.remove(Integer.valueOf(c));
        recent.add(0, c);
        while (recent.size() > 8) recent.remove(recent.size() - 1);
        StringBuilder b = new StringBuilder();
        for (int k : recent) b.append(k).append(',');
        prefs.edit().putString("usados", b.toString()).apply();
        showRecents();
    }

    private void showRecents() {
        recents.removeAllViews();
        for (int k : recent) recents.addView(swatch(k));
    }

    private final class Square extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Square(Context c) { super(c); setContentDescription("Saturación y brillo"); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = Ui.dp(getContext(), 10);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, w, 0, Color.WHITE, Color.HSVToColor(new float[]{hsv[0], 1, 1}), Shader.TileMode.CLAMP));
            c.drawRoundRect(0, 0, w, h, r, r, p);
            p.setShader(new LinearGradient(0, 0, 0, h, 0x00000000, 0xff000000, Shader.TileMode.CLAMP));
            c.drawRoundRect(0, 0, w, h, r, r, p);
            p.setShader(null);
            float x = hsv[1] * w, y = (1 - hsv[2]) * h, q = Ui.dp(getContext(), 10);
            x = Math.max(q, Math.min(w - q, x));
            y = Math.max(q, Math.min(h - q, y));
            p.setColor(Color.HSVToColor(hsv));
            c.drawCircle(x, y, q, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(q * 0.3f);
            p.setColor(hsv[2] > 0.6f ? Ui.INK : Color.WHITE);
            c.drawCircle(x, y, q, p);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            getParent().requestDisallowInterceptTouchEvent(true);
            hsv[1] = Math.max(0, Math.min(1, e.getX() / getWidth()));
            hsv[2] = 1 - Math.max(0, Math.min(1, e.getY() / getHeight()));
            fromHsv();
            return true;
        }
    }

    private final class Hue extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Hue(Context c) { super(c); setContentDescription("Tono"); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), t = h * 0.24f, r = h / 2 - t;
            int[] k = new int[7];
            for (int i = 0; i < 7; i++) k[i] = Color.HSVToColor(new float[]{i * 60 % 360, 1, 1});
            p.setShader(new LinearGradient(0, 0, w, 0, k, null, Shader.TileMode.CLAMP));
            c.drawRoundRect(0, t, w, h - t, r, r, p);
            p.setShader(null);
            float q = h * 0.36f, x = Math.max(q, Math.min(w - q, hsv[0] / 360 * w));
            p.setColor(Color.WHITE);
            c.drawCircle(x, h / 2, q, p);
            p.setColor(Color.HSVToColor(new float[]{hsv[0], 1, 1}));
            c.drawCircle(x, h / 2, q * 0.72f, p);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            getParent().requestDisallowInterceptTouchEvent(true);
            hsv[0] = Math.max(0, Math.min(359.9f, e.getX() / getWidth() * 360));
            fromHsv();
            return true;
        }
    }
}
