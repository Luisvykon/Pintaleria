package net.pintaleria.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

/** Colores y piezas comunes de la interfaz. */
final class Ui {
    static final int WORK = 0xff46484d, PANEL = 0xff1c1d20, RAISED = 0xff2a2c31, LINE = 0xff3a3d43;
    static final int TEXT = 0xfff3efe6, MUTED = 0xffa9abb1, ACCENT = 0xffff6b4a, INK = 0xff1c1d20;

    private Ui() {}

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable box(Context c, int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    static ImageButton icon(Context c, int res, String label, View.OnClickListener click) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(res);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setContentDescription(label);
        b.setTooltipText(label);
        b.setImageTintList(new ColorStateList(new int[][]{{android.R.attr.state_selected}, {-android.R.attr.state_enabled}, {}},
                new int[]{INK, 0xff63666c, TEXT}));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_selected}, box(c, ACCENT, 12));
        s.addState(new int[]{}, box(c, Color.TRANSPARENT, 12));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), s, box(c, Color.WHITE, 12)));
        b.setOnClickListener(click);
        return b;
    }

    static TextView text(Context c, String t, float sp, int color) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    static TextView title(Context c, String t, float sp) {
        TextView v = text(c, t, sp, TEXT);
        v.setTypeface(Typeface.create(Typeface.SERIF, Typeface.ITALIC));
        return v;
    }

    static TextView button(Context c, String t, boolean primary, View.OnClickListener click) {
        TextView v = text(c, t, 15, primary ? INK : TEXT);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(c, 48));
        v.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 8));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),
                box(c, primary ? ACCENT : RAISED, 12), null));
        v.setFocusable(true);
        v.setOnClickListener(click);
        return v;
    }
}
