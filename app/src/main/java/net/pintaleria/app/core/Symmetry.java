package net.pintaleria.app.core;

/** Transformaciones de simetría. Cada una es {a,b,c,d,e,f}: x'=ax+by+c, y'=dx+ey+f. */
public final class Symmetry {
    public static final int NONE = 0, VERTICAL = 1, HORIZONTAL = 2, QUAD = 3, RADIAL6 = 4, MANDALA8 = 5;
    public static final String[] NAMES = {"Sin simetría", "Espejo vertical", "Espejo horizontal",
            "Cuatro partes", "Radial de 6", "Mandala de 8 con espejo"};

    private Symmetry() {}

    public static float[][] transforms(int mode, float cx, float cy) {
        float[] id = {1, 0, 0, 0, 1, 0};
        float[] mx = {-1, 0, 2 * cx, 0, 1, 0};
        float[] my = {1, 0, 0, 0, -1, 2 * cy};
        switch (mode) {
            case VERTICAL: return new float[][]{id, mx};
            case HORIZONTAL: return new float[][]{id, my};
            case QUAD: return new float[][]{id, mx, my, {-1, 0, 2 * cx, 0, -1, 2 * cy}};
            case RADIAL6: return radial(6, false, cx, cy);
            case MANDALA8: return radial(8, true, cx, cy);
            default: return new float[][]{id};
        }
    }

    private static float[][] radial(int n, boolean mirror, float cx, float cy) {
        float[][] out = new float[mirror ? n * 2 : n][];
        for (int i = 0; i < n; i++) {
            double t = 2 * Math.PI * i / n;
            float c = (float) Math.cos(t), s = (float) Math.sin(t);
            out[i] = new float[]{c, -s, cx - c * cx + s * cy, s, c, cy - s * cx - c * cy};
            if (mirror) {
                // primero espejo en x alrededor del centro, después giro
                out[n + i] = new float[]{-c, -s, cx + c * cx + s * cy, -s, c, cy + s * cx - c * cy};
            }
        }
        return out;
    }

    public static float mapX(float[] m, float x, float y) { return m[0] * x + m[1] * y + m[2]; }
    public static float mapY(float[] m, float x, float y) { return m[3] * x + m[4] * y + m[5]; }
}
