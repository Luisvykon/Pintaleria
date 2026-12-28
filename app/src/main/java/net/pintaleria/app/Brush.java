package net.pintaleria.app;

import android.graphics.Bitmap;

import java.util.Random;

/** Definición de cada pincel y sus texturas, todas generadas por la propia app. */
final class Brush {
    final String key, name;
    final float spacing, minSize, flow, flowPressure, tiltWiden;
    final int shape;   // 0 círculo nítido, 1 borde suave, 2 difuso, 3 acuarela, 4 cerdas
    final int grain;   // 0 ninguno, 1 papel fino, 2 crayón
    float size, opacity;

    private Brush(String key, String name, int shape, int grain, float spacing, float minSize, float flow,
                  float flowPressure, float tiltWiden, float size, float opacity) {
        this.key = key; this.name = name; this.shape = shape; this.grain = grain; this.spacing = spacing;
        this.minSize = minSize; this.flow = flow; this.flowPressure = flowPressure; this.tiltWiden = tiltWiden;
        this.size = size; this.opacity = opacity;
    }

    static Brush[] all() {
        return new Brush[]{
                new Brush("lapiz", "Lápiz", 1, 1, 0.14f, 0.55f, 0.55f, 0.9f, 5f, 7, 1f),
                new Brush("tinta", "Tinta", 0, 0, 0.05f, 0.12f, 1f, 0f, 0f, 14, 1f),
                new Brush("pincel", "Pincel", 4, 0, 0.05f, 0.3f, 0.75f, 0.4f, 0f, 48, 1f),
                new Brush("acuarela", "Acuarela", 3, 1, 0.07f, 0.55f, 0.10f, 0.7f, 0f, 110, 0.75f),
                new Brush("marcador", "Marcador", 0, 0, 0.05f, 1f, 1f, 0f, 0f, 44, 0.45f),
                new Brush("crayon", "Crayón", 1, 2, 0.10f, 0.75f, 0.6f, 0.7f, 1.2f, 30, 1f),
                new Brush("aerografo", "Aerógrafo", 2, 0, 0.08f, 1f, 0.09f, 0.9f, 0f, 160, 1f),
        };
    }

    static Brush eraser() { return new Brush("borrador", "Borrador", 1, 0, 0.07f, 0.5f, 1f, 0f, 0f, 60, 1f); }

    float diameter(float p, float tilt) {
        float d = size * (minSize + (1 - minSize) * p);
        // al acostar el S Pen más de 30 grados el lápiz sombrea con el costado
        if (tiltWiden > 0 && tilt > 0.52f) d *= 1 + tiltWiden * Math.min(1, (tilt - 0.52f) / 0.6f);
        return Math.max(0.8f, d);
    }

    float dabAlpha(float p, float tilt) {
        float a = flow * (1 - flowPressure + flowPressure * p);
        if (tiltWiden > 0 && tilt > 0.52f) a *= 1 - 0.6f * Math.min(1, (tilt - 0.52f) / 0.6f);
        return a;
    }

    private static final int[] SIZES = {256, 64, 16};
    private static final Bitmap[][] MASKS = new Bitmap[5][3];

    static Bitmap mask(int shape, float diameter) {
        int i = diameter <= 24 ? 2 : diameter <= 96 ? 1 : 0;
        if (MASKS[shape][i] == null) MASKS[shape][i] = makeMask(shape, SIZES[i]);
        return MASKS[shape][i];
    }

    private static Bitmap makeMask(int shape, int n) {
        int[] px = new int[n * n];
        float[] noise = noise(64, 8, 77);
        float c = (n - 1) / 2f, feather = 1.6f / (n / 2f);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            float r = (float) Math.hypot(x - c, y - c) / (n / 2f), a;
            if (r >= 1) a = 0;
            else switch (shape) {
                case 1: a = Math.min(1, (1 - r) / Math.max(0.18f, feather)); break;
                case 2: a = (float) Math.pow(Math.cos(r * Math.PI / 2), 2); break;
                case 3: a = (0.55f + 0.45f * r * r) * Math.min(1, (1 - r) / Math.max(0.12f, feather)); break;
                case 4: {
                    // cerdas: puntos firmes repartidos con huecos hacia la orilla
                    float g = noise[((y * 64 / n) & 63) * 64 + ((x * 64 / n) & 63)];
                    a = Math.min(1, (1 - r) / 0.12f) * clamp((g - 0.25f - 0.25f * r) * 5f);
                    break;
                }
                default: a = Math.min(1, (1 - r) / feather);
            }
            px[y * n + x] = ((int) (255 * clamp(a))) << 24;
        }
        Bitmap argb = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        return argb.extractAlpha();
    }

    /** Textura repetible de 256 px teñida con el color. */
    static Bitmap grainTile(int grain, int color) {
        int n = 256;
        float[] fine = GRAIN[grain];
        if (fine == null) {
            fine = new float[n * n];
            float[] a = noise(n, grain == 1 ? 128 : 85, 5), b = noise(n, grain == 1 ? 64 : 32, 9);
            for (int i = 0; i < fine.length; i++) {
                float g = 0.65f * a[i] + 0.35f * b[i];
                fine[i] = grain == 1 ? clamp((g - 0.30f) * 3.2f) : clamp((g - 0.42f) * 7f);
            }
            GRAIN[grain] = fine;
        }
        int[] px = new int[n * n];
        int rgb = color & 0xffffff;
        for (int i = 0; i < px.length; i++) px[i] = (((int) (255 * fine[i])) << 24) | rgb;
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
    }

    private static final float[][] GRAIN = new float[3][];

    /** Ruido suave que se repite sin costuras; cells es el número de celdas por lado. */
    private static float[] noise(int n, int cells, long seed) {
        Random r = new Random(seed);
        float[] g = new float[cells * cells];
        for (int i = 0; i < g.length; i++) g[i] = r.nextFloat();
        float[] out = new float[n * n];
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            float fx = (float) x * cells / n, fy = (float) y * cells / n;
            int ix = (int) fx, iy = (int) fy;
            float u = fx - ix, v = fy - iy;
            u = u * u * (3 - 2 * u); v = v * v * (3 - 2 * v);
            int jx = (ix + 1) % cells, jy = (iy + 1) % cells;
            float a = g[iy * cells + ix], b = g[iy * cells + jx], c = g[jy * cells + ix], d = g[jy * cells + jx];
            out[y * n + x] = (a + (b - a) * u) * (1 - v) + (c + (d - c) * u) * v;
        }
        return out;
    }

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
}
