package net.pintaleria.app.core;

/** Dedo y desenfoque: mezclan los colores que ya están en la capa. Píxeles ARGB sin premultiplicar. */
public final class Smudge {
    private final int n;
    private final float[] carry;      // premultiplicado: a, r, g, b
    private boolean loaded;

    public Smudge(int size) { n = size; carry = new float[n * n * 4]; }

    public int size() { return n; }

    private float mask(int x, int y) {
        float c = (n - 1) / 2f, r = (float) Math.hypot(x - c, y - c) / (n / 2f);
        return r >= 1 ? 0 : Math.min(1, (1 - r) / 0.45f);
    }

    /** px es la zona de n×n bajo la punta; se modifica. strength de 0 a 1. */
    public void drag(int[] px, float strength, boolean keepAlpha) {
        for (int y = 0, i = 0; y < n; y++) for (int x = 0; x < n; x++, i++) {
            int p = px[i], k = i * 4;
            float a = p >>> 24, f = a / 255f, r = ((p >> 16) & 255) * f, g = ((p >> 8) & 255) * f, b = (p & 255) * f;
            if (!loaded) { carry[k] = a; carry[k + 1] = r; carry[k + 2] = g; carry[k + 3] = b; continue; }
            float m = mask(x, y) * strength;
            float na = a + (carry[k] - a) * m, nr = r + (carry[k + 1] - r) * m;
            float ng = g + (carry[k + 2] - g) * m, nb = b + (carry[k + 3] - b) * m;
            // la punta recoge parte de lo nuevo y conserva el resto
            float t = 1 - strength * 0.92f;
            carry[k] += (a - carry[k]) * t; carry[k + 1] += (r - carry[k + 1]) * t;
            carry[k + 2] += (g - carry[k + 2]) * t; carry[k + 3] += (b - carry[k + 3]) * t;
            if (m > 0) px[i] = pack(na, nr, ng, nb, keepAlpha ? p >>> 24 : -1);
        }
        loaded = true;
    }

    /** Suaviza la zona bajo la punta. */
    public void blur(int[] px, float strength, boolean keepAlpha) {
        int[] src = px.clone();
        int rad = Math.max(1, Math.min(6, n / 12));
        Filters.boxBlur(src, n, n, rad);
        for (int y = 0, i = 0; y < n; y++) for (int x = 0; x < n; x++, i++) {
            float m = mask(x, y) * strength;
            if (m <= 0) continue;
            int p = px[i], q = src[i];
            float a = p >>> 24, f = a / 255f, a2 = q >>> 24, f2 = a2 / 255f;
            float r = ((p >> 16) & 255) * f, g = ((p >> 8) & 255) * f, b = (p & 255) * f;
            px[i] = pack(a + (a2 - a) * m, r + (((q >> 16) & 255) * f2 - r) * m, g + (((q >> 8) & 255) * f2 - g) * m,
                    b + ((q & 255) * f2 - b) * m, keepAlpha ? p >>> 24 : -1);
        }
    }

    private static int pack(float a, float r, float g, float b, int forced) {
        int ia = forced >= 0 ? forced : Math.max(0, Math.min(255, Math.round(a)));
        if (ia == 0 || a < 0.5f) return forced > 0 ? forced << 24 : 0;
        float k = 255f / a;
        return ia << 24 | c(r * k) << 16 | c(g * k) << 8 | c(b * k);
    }

    private static int c(float v) { return v <= 0 ? 0 : v >= 255 ? 255 : Math.round(v); }
}
