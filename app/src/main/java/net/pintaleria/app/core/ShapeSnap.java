package net.pintaleria.app.core;

/** Ajustes suaves: rectas a cada 15 grados y figuras casi cuadradas a proporción exacta. */
public final class ShapeSnap {
    private ShapeSnap() {}

    public static float[] line(float x0, float y0, float x1, float y1) {
        double len = Math.hypot(x1 - x0, y1 - y0), a = Math.atan2(y1 - y0, x1 - x0);
        double unit = Math.PI / 12, near = Math.round(a / unit) * unit;
        if (Math.abs(a - near) < Math.toRadians(2.5))
            return new float[]{(float) (x0 + len * Math.cos(near)), (float) (y0 + len * Math.sin(near))};
        return new float[]{x1, y1};
    }

    public static float[] box(float x0, float y0, float x1, float y1) {
        float w = Math.abs(x1 - x0), h = Math.abs(y1 - y0), m = Math.max(w, h);
        if (m > 0 && Math.abs(w - h) / m < 0.07f)
            return new float[]{x0 + Math.signum(x1 - x0) * m, y0 + Math.signum(y1 - y0) * m};
        return new float[]{x1, y1};
    }

    /** Proyecta un punto sobre la recta que pasa por (cx,cy) con el ángulo dado en radianes. */
    public static float[] project(float x, float y, float cx, float cy, float angle) {
        double c = Math.cos(angle), s = Math.sin(angle), k = (x - cx) * c + (y - cy) * s;
        return new float[]{(float) (cx + k * c), (float) (cy + k * s)};
    }
}
