package net.pintaleria.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.Random;

/** Definición de cada pincel y sus texturas, todas generadas por la propia app. */
final class Brush {
    static final String[] GROUPS = {"Básicos", "Plumas", "Lápices", "Pinceles", "Aerógrafos", "Efectos", "Tramas"};
    static final int RANDOM = 1, FOLLOW = 2, FIXED = 3;

    final String key, name;
    final float spacing, flow, flowPressure, tiltWiden;
    final int shape;   // 0 círculo nítido, 1 borde suave, 2 difuso, 3 acuarela, 4 cerdas, 5 en adelante: figuras
    final int grain;   // 0 ninguno, 1 papel fino, 2 crayón, 3 puntos, 4 líneas, 5 cuadrícula
    float size, opacity, minSize;
    int group;
    float scatter, sizeJitter, hueJitter, dabScale = 1, angle;
    int angleMode;

    private Brush(String key, String name, int shape, int grain, float spacing, float minSize, float flow,
                  float flowPressure, float tiltWiden, float size, float opacity) {
        this.key = key; this.name = name; this.shape = shape; this.grain = grain; this.spacing = spacing;
        this.minSize = minSize; this.flow = flow; this.flowPressure = flowPressure; this.tiltWiden = tiltWiden;
        this.size = size; this.opacity = opacity;
    }

    private Brush in(int g) { group = g; return this; }
    private Brush turn(int mode, float a) { angleMode = mode; angle = a; return this; }
    private Brush spread(float sc, float sj, float hj, float ds) { scatter = sc; sizeJitter = sj; hueJitter = hj; dabScale = ds; return this; }

    /** Los primeros siete conservan su lugar: su posición está guardada en los ajustes. */
    static Brush[] all() {
        return new Brush[]{
                new Brush("lapiz", "Lápiz", 1, 1, 0.14f, 0.55f, 0.55f, 0.9f, 5f, 7, 1f),
                new Brush("tinta", "Tinta", 0, 0, 0.05f, 0.12f, 1f, 0f, 0f, 14, 1f),
                new Brush("pincel", "Pincel", 4, 0, 0.05f, 0.3f, 0.75f, 0.4f, 0f, 48, 1f),
                new Brush("acuarela", "Acuarela", 3, 1, 0.07f, 0.55f, 0.10f, 0.7f, 0f, 110, 0.75f),
                new Brush("marcador", "Marcador", 0, 0, 0.05f, 1f, 1f, 0f, 0f, 44, 0.45f),
                new Brush("crayon", "Crayón", 1, 2, 0.10f, 0.75f, 0.6f, 0.7f, 1.2f, 30, 1f),
                new Brush("aerografo", "Aerógrafo", 2, 0, 0.08f, 1f, 0.09f, 0.9f, 0f, 160, 1f),

                new Brush("plumilla", "Plumilla", 0, 0, 0.04f, 0.03f, 1f, 0f, 0f, 20, 1f).in(1),
                new Brush("fino", "Punta fina", 0, 0, 0.05f, 0.85f, 1f, 0f, 0f, 5, 1f).in(1),
                new Brush("caligrafia", "Caligrafía", 10, 0, 0.03f, 0.75f, 1f, 0f, 0f, 38, 1f).in(1).turn(FIXED, -0.785f),
                new Brush("tintaseca", "Tinta seca", 4, 2, 0.05f, 0.15f, 1f, 0.2f, 0f, 40, 1f).in(1).turn(FOLLOW, 0),
                new Brush("rotulador", "Rotulador", 1, 0, 0.05f, 0.6f, 1f, 0f, 0f, 24, 1f).in(1),

                new Brush("blando", "Lápiz blando", 2, 1, 0.10f, 0.5f, 0.45f, 0.9f, 4f, 20, 1f).in(2),
                new Brush("color", "Lápiz de color", 1, 1, 0.12f, 0.6f, 0.3f, 0.9f, 4f, 12, 0.9f).in(2),
                new Brush("carbon", "Carboncillo", 4, 2, 0.07f, 0.6f, 0.5f, 0.8f, 1.5f, 52, 1f).in(2).turn(RANDOM, 0),
                new Brush("pastel", "Pastel", 1, 2, 0.08f, 0.85f, 0.28f, 0.8f, 0.8f, 80, 1f).in(2),

                new Brush("oleo", "Óleo", 4, 0, 0.03f, 0.55f, 0.55f, 0.4f, 0f, 80, 1f).in(3).turn(FOLLOW, 0),
                new Brush("plano", "Pincel plano", 10, 0, 0.03f, 0.9f, 0.85f, 0.3f, 0f, 70, 1f).in(3).turn(FOLLOW, 1.571f),
                new Brush("gouache", "Gouache", 1, 1, 0.05f, 0.5f, 0.9f, 0.3f, 0f, 60, 1f).in(3),
                new Brush("humeda", "Acuarela húmeda", 2, 1, 0.06f, 0.7f, 0.06f, 0.6f, 0f, 190, 0.8f).in(3),
                new Brush("abanico", "Abanico", 14, 0, 0.02f, 0.8f, 0.5f, 0.5f, 0f, 100, 1f).in(3).turn(FOLLOW, 1.571f),

                new Brush("aerofino", "Aerógrafo fino", 2, 0, 0.08f, 0.7f, 0.2f, 0.9f, 0f, 48, 1f).in(4),
                new Brush("niebla", "Niebla", 2, 0, 0.06f, 1f, 0.03f, 0.9f, 0f, 390, 1f).in(4),
                new Brush("salpicado", "Salpicado", 0, 0, 0.012f, 1f, 0.9f, 0f, 0f, 140, 1f).in(4).spread(0.5f, 0.8f, 0, 0.05f),
                new Brush("polvo", "Polvo", 2, 0, 0.02f, 1f, 0.35f, 0.6f, 0f, 200, 1f).in(4).spread(0.5f, 0.8f, 0, 0.12f),

                new Brush("estrellas", "Estrellas", 5, 0, 0.55f, 0.8f, 1f, 0f, 0f, 90, 1f).in(5).turn(RANDOM, 0).spread(0.55f, 0.7f, 0, 0.6f),
                new Brush("corazones", "Corazones", 6, 0, 0.6f, 0.8f, 1f, 0f, 0f, 90, 1f).in(5).spread(0.45f, 0.6f, 0.03f, 0.6f),
                new Brush("hojas", "Hojas", 7, 0, 0.3f, 0.8f, 1f, 0f, 0f, 90, 1f).in(5).turn(RANDOM, 0).spread(0.45f, 0.5f, 0.05f, 0.6f),
                new Brush("flores", "Flores", 8, 0, 0.6f, 0.8f, 1f, 0f, 0f, 100, 1f).in(5).turn(RANDOM, 0).spread(0.45f, 0.5f, 0.04f, 0.6f),
                new Brush("burbujas", "Burbujas", 9, 0, 0.45f, 0.8f, 0.9f, 0f, 0f, 110, 1f).in(5).spread(0.55f, 0.85f, 0, 0.6f),
                new Brush("pasto", "Pasto", 11, 0, 0.09f, 0.8f, 1f, 0f, 0f, 110, 1f).in(5).spread(0.1f, 0.5f, 0.03f, 1f),
                new Brush("nieve", "Copos", 12, 0, 0.6f, 0.8f, 1f, 0f, 0f, 100, 1f).in(5).turn(RANDOM, 0).spread(0.55f, 0.7f, 0, 0.6f),
                new Brush("confeti", "Confeti", 13, 0, 0.22f, 1f, 1f, 0f, 0f, 130, 1f).in(5).turn(RANDOM, 0).spread(0.55f, 0.5f, 0.5f, 0.22f),

                new Brush("puntos", "Trama de puntos", 0, 3, 0.05f, 1f, 1f, 0f, 0f, 120, 1f).in(6),
                new Brush("lineas", "Trama de líneas", 0, 4, 0.05f, 1f, 1f, 0f, 0f, 120, 1f).in(6),
                new Brush("cuadricula", "Trama cruzada", 0, 5, 0.05f, 1f, 1f, 0f, 0f, 120, 1f).in(6),
        };
    }

    static Brush eraser() { return new Brush("borrador", "Borrador", 1, 0, 0.07f, 0.5f, 1f, 0f, 0f, 60, 1f); }
    static Brush smudge() { return new Brush("dedo", "Dedo", 1, 0, 0.1f, 1f, 1f, 0f, 0f, 70, 0.75f); }
    static Brush blur() { return new Brush("difuminar", "Desenfocar", 1, 0, 0.2f, 1f, 1f, 0f, 0f, 90, 0.6f); }

    float diameter(float p, float tilt) {
        float d = size * (minSize + (1 - minSize) * p);
        // al acostar el S Pen más de 30 grados el lápiz sombrea con el costado
        if (tiltWiden > 0 && tilt > 0.52f) d *= 1 + tiltWiden * Math.min(1, (tilt - 0.52f) / 0.6f);
        return Math.max(0.8f, d * dabScale);
    }

    float dabAlpha(float p, float tilt) {
        float a = flow * (1 - flowPressure + flowPressure * p);
        if (tiltWiden > 0 && tilt > 0.52f) a *= 1 - 0.6f * Math.min(1, (tilt - 0.52f) / 0.6f);
        return a;
    }

    private static final int[] SIZES = {256, 64, 16};
    private static final Bitmap[][] MASKS = new Bitmap[15][3];

    static Bitmap mask(int shape, float diameter) {
        int i = diameter <= 24 ? 2 : diameter <= 96 ? 1 : 0;
        if (MASKS[shape][i] == null) MASKS[shape][i] = makeMask(shape, SIZES[i]);
        return MASKS[shape][i];
    }

    private static Bitmap makeMask(int shape, int n) {
        if (shape >= 5) return figure(shape, n);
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

    /** Figuras propias para los pinceles de efectos, dibujadas en un cuadro de lado 2 centrado en el origen. */
    private static Bitmap figure(int shape, int n) {
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.translate(n / 2f, n / 2f);
        c.scale(n / 2f, n / 2f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path q = new Path();
        switch (shape) {
            case 5:
                for (int i = 0; i < 10; i++) {
                    double a = Math.PI * i / 5 - Math.PI / 2, r = i % 2 == 0 ? 0.97 : 0.42;
                    if (i == 0) q.moveTo((float) (r * Math.cos(a)), (float) (r * Math.sin(a)));
                    else q.lineTo((float) (r * Math.cos(a)), (float) (r * Math.sin(a)));
                }
                q.close();
                break;
            case 6:
                q.moveTo(0, 0.9f);
                q.cubicTo(-1.5f, -0.1f, -0.85f, -1.25f, 0, -0.45f);
                q.cubicTo(0.85f, -1.25f, 1.5f, -0.1f, 0, 0.9f);
                break;
            case 7:
                q.moveTo(-0.95f, 0);
                q.cubicTo(-0.3f, -0.75f, 0.45f, -0.55f, 0.95f, 0);
                q.cubicTo(0.45f, 0.55f, -0.3f, 0.75f, -0.95f, 0);
                break;
            case 8:
                for (int i = 0; i < 5; i++) {
                    double a = 2 * Math.PI * i / 5;
                    q.addCircle((float) (0.56 * Math.cos(a)), (float) (0.56 * Math.sin(a)), 0.37f, Path.Direction.CW);
                }
                break;
            case 9:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.09f);
                q.addCircle(0, 0, 0.9f, Path.Direction.CW);
                q.addArc(-0.62f, -0.62f, 0.62f, 0.62f, 195, 55);
                break;
            case 10: q.addOval(-0.98f, -0.16f, 0.98f, 0.16f, Path.Direction.CW); break;
            case 11:
                for (int i = -1; i <= 1; i++) {
                    q.moveTo(i * 0.3f - 0.07f, 0.95f);
                    q.quadTo(i * 0.3f - 0.1f, 0, i * 0.75f, -0.9f + Math.abs(i) * 0.4f);
                    q.quadTo(i * 0.3f + 0.12f, 0.1f, i * 0.3f + 0.08f, 0.95f);
                    q.close();
                }
                break;
            case 12:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(0.1f);
                for (int i = 0; i < 6; i++) {
                    c.save();
                    c.rotate(60 * i);
                    c.drawLine(0, 0, 0, -0.9f, p);
                    c.drawLine(0, -0.52f, -0.24f, -0.76f, p);
                    c.drawLine(0, -0.52f, 0.24f, -0.76f, p);
                    c.restore();
                }
                break;
            case 13: q.addRect(-0.9f, -0.42f, 0.9f, 0.42f, Path.Direction.CW); break;
            default: {
                // abanico: cerdas sueltas en una fila
                Random r = new Random(4);
                for (int i = 0; i < 26; i++)
                    q.addCircle(-0.93f + 1.86f * i / 25f, (r.nextFloat() - 0.5f) * 0.16f, 0.012f + 0.028f * r.nextFloat(), Path.Direction.CW);
            }
        }
        if (shape == 8) {
            c.drawPath(q, p);
            p.setBlendMode(android.graphics.BlendMode.CLEAR);
            c.drawCircle(0, 0, 0.2f, p);
        } else c.drawPath(q, p);
        return b.extractAlpha();
    }

    /** Textura repetible de 256 px: su transparencia es la rugosidad del papel. */
    static Bitmap grainTile(int grain) {
        if (GRAIN[grain] != null) return GRAIN[grain];
        int n = 256;
        float[] a = noise(n, grain == 1 ? 128 : 85, 5), b = noise(n, grain == 1 ? 64 : 32, 9);
        int[] px = new int[n * n];
        for (int i = 0; i < px.length; i++) {
            float g = 0.65f * a[i] + 0.35f * b[i], v;
            int x = i % n, y = i / n;
            switch (grain) {
                case 1: v = 0.45f + 0.55f * clamp((g - 0.25f) * 2.6f); break;
                case 3: {
                    // dos rejillas intercaladas dan la trama a 45 grados
                    double p = Math.hypot((x + 8) % 16 - 8, (y + 8) % 16 - 8), q = Math.hypot(x % 16 - 8, y % 16 - 8);
                    v = clamp((float) (4.2 - Math.min(p, q)));
                    break;
                }
                case 4: v = clamp(2.6f - Math.abs((x + y) % 16 - 8) * 0.707f); break;
                case 5: v = Math.max(clamp(1.7f - Math.abs((x + y) % 16 - 8) * 0.707f), clamp(1.7f - Math.abs((x - y + 256) % 16 - 8) * 0.707f)); break;
                default: v = clamp((g - 0.33f) * 5.5f);
            }
            px[i] = ((int) (255 * v)) << 24;
        }
        Bitmap t = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        t.setDensity(Bitmap.DENSITY_NONE);
        return GRAIN[grain] = t;
    }

    private static final Bitmap[] GRAIN = new Bitmap[6];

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
