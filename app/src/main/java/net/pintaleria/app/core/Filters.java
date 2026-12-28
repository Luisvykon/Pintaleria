package net.pintaleria.app.core;

import java.util.Random;

/** Filtros sobre píxeles ARGB sin premultiplicar. Cada parámetro va de 0 a 1. */
public final class Filters {
    private Filters() {}

    public static final class Def {
        public final String name;
        public final String[] params;
        public final float[] initial;
        Def(String name, String[] params, float... initial) { this.name = name; this.params = params; this.initial = initial; }
    }

    public static final Def[] ALL = {
            new Def("Brillo y contraste", new String[]{"Brillo", "Contraste"}, .5f, .5f),
            new Def("Tono, saturación y luz", new String[]{"Tono", "Saturación", "Luz"}, .5f, .5f, .5f),
            new Def("Balance de color", new String[]{"Cian a rojo", "Magenta a verde", "Amarillo a azul"}, .5f, .5f, .5f),
            new Def("Desenfoque", new String[]{"Fuerza"}, .15f),
            new Def("Enfocar", new String[]{"Fuerza"}, .4f),
            new Def("Resplandor", new String[]{"Radio", "Intensidad"}, .3f, .5f),
            new Def("Escala de grises", new String[]{}),
            new Def("Invertir colores", new String[]{}),
            new Def("Posterizar", new String[]{"Niveles"}, .3f),
            new Def("Blanco y negro puro", new String[]{"Umbral"}, .5f),
            new Def("Extraer líneas", new String[]{"Negros", "Blancos"}, .15f, .85f),
            new Def("Pixelar", new String[]{"Tamaño"}, .2f),
            new Def("Aberración cromática", new String[]{"Separación"}, .2f),
            new Def("Ruido", new String[]{"Cantidad"}, .25f),
    };

    /** Devuelve una imagen nueva; src no se modifica. */
    public static int[] apply(int kind, int[] src, int w, int h, float[] v) {
        int[] o = src.clone();
        switch (kind) {
            case 0: {
                float add = (v[0] - .5f) * 255, c = v[1] < .5f ? v[1] * 2 : 1 + (v[1] - .5f) * 6;
                int[] t = new int[256];
                for (int i = 0; i < 256; i++) t[i] = clamp((i - 127.5f) * c + 127.5f + add);
                curve(o, t, t, t);
                break;
            }
            case 1: hsl(o, (v[0] - .5f), v[1] * 2, (v[2] - .5f) * 2); break;
            case 2: {
                int[][] t = new int[3][256];
                for (int k = 0; k < 3; k++) for (int i = 0; i < 256; i++) {
                    float mid = 1 - Math.abs(i - 127.5f) / 255f;
                    t[k][i] = clamp(i + (v[k] - .5f) * 200 * mid);
                }
                curve(o, t[0], t[1], t[2]);
                break;
            }
            case 3: gauss(o, w, h, 1 + v[0] * 79); break;
            case 4: {
                int[] b = src.clone();
                gauss(b, w, h, 3);
                float k = v[0] * 3;
                for (int i = 0; i < o.length; i++) {
                    int p = src[i], q = b[i];
                    o[i] = p & 0xff000000 | clamp(r(p) + (r(p) - r(q)) * k) << 16 | clamp(g(p) + (g(p) - g(q)) * k) << 8 | clamp(b(p) + (b(p) - b(q)) * k);
                }
                break;
            }
            case 5: {
                int[] b = src.clone();
                gauss(b, w, h, 4 + v[0] * 90);
                float k = v[1] * 1.6f;
                for (int i = 0; i < o.length; i++) {
                    int p = src[i], q = b[i];
                    float a = p >>> 24, ga = Math.min(255, (q >>> 24) * k), na = a + ga * (1 - a / 255f);
                    if (na < 1) { o[i] = 0; continue; }
                    float t = ga / 255f, s = a / 255f;
                    // luz propia: trama sobre el dibujo y color del halo alrededor
                    o[i] = Math.round(na) << 24 | mix(r(p), r(q), t, s) << 16 | mix(g(p), g(q), t, s) << 8 | mix(b(p), b(q), t, s);
                }
                break;
            }
            case 6: for (int i = 0; i < o.length; i++) { int l = luma(o[i]); o[i] = o[i] & 0xff000000 | l << 16 | l << 8 | l; } break;
            case 7: for (int i = 0; i < o.length; i++) if (o[i] >>> 24 != 0) o[i] ^= 0xffffff; break;
            case 8: {
                int n = 2 + Math.round(v[0] * 14);
                int[] t = new int[256];
                for (int i = 0; i < 256; i++) t[i] = Math.round(Math.round(i / 255f * (n - 1)) * 255f / (n - 1));
                curve(o, t, t, t);
                break;
            }
            case 9: for (int i = 0; i < o.length; i++) o[i] = o[i] & 0xff000000 | (luma(o[i]) >= v[0] * 255 ? 0xffffff : 0); break;
            case 10: {
                float lo = v[0] * 255, hi = Math.max(lo + 1, v[1] * 255);
                for (int i = 0; i < o.length; i++) {
                    float a = 1 - Math.max(0, Math.min(1, (luma(o[i]) - lo) / (hi - lo)));
                    o[i] = Math.round(a * (o[i] >>> 24)) << 24;
                }
                break;
            }
            case 11: pixelate(src, o, w, h, 2 + Math.round(v[0] * 78)); break;
            case 12: {
                int d = 1 + Math.round(v[0] * 40);
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    int i = y * w + x, l = src[y * w + Math.max(0, x - d)], m = src[i], q = src[y * w + Math.min(w - 1, x + d)];
                    int a = Math.max(m >>> 24, Math.max(l >>> 24, q >>> 24));
                    o[i] = a << 24 | r(over(l)) << 16 | g(over(m)) << 8 | b(over(q));
                }
                break;
            }
            case 13: {
                Random q = new Random(7);
                float k = v[0] * 160;
                for (int i = 0; i < o.length; i++) {
                    if (o[i] >>> 24 == 0) continue;
                    float e = (q.nextFloat() - .5f) * k;
                    o[i] = o[i] & 0xff000000 | clamp(r(o[i]) + e) << 16 | clamp(g(o[i]) + e) << 8 | clamp(b(o[i]) + e);
                }
                break;
            }
            default: break;
        }
        return o;
    }

    private static int r(int p) { return (p >> 16) & 255; }
    private static int g(int p) { return (p >> 8) & 255; }
    private static int b(int p) { return p & 255; }
    static int luma(int p) { return (r(p) * 77 + g(p) * 150 + b(p) * 29) >> 8; }
    private static int clamp(float v) { return v <= 0 ? 0 : v >= 255 ? 255 : Math.round(v); }

    private static int mix(int p, int q, float t, float s) {
        float screen = 255 - (255 - p) * (255 - q * t) / 255f;
        return clamp(screen * s + q * (1 - s));
    }

    /** Sobre blanco, para que lo transparente no meta negro en los canales. */
    private static int over(int p) {
        int a = p >>> 24;
        if (a == 255) return p;
        return 0xff000000 | (r(p) * a + 255 * (255 - a)) / 255 << 16 | (g(p) * a + 255 * (255 - a)) / 255 << 8 | (b(p) * a + 255 * (255 - a)) / 255;
    }

    private static void curve(int[] o, int[] tr, int[] tg, int[] tb) {
        for (int i = 0; i < o.length; i++) o[i] = o[i] & 0xff000000 | tr[r(o[i])] << 16 | tg[g(o[i])] << 8 | tb[b(o[i])];
    }

    private static void hsl(int[] o, float dh, float ks, float dl) {
        int last = 0, res = 0;
        boolean has = false;
        for (int i = 0; i < o.length; i++) {
            int p = o[i];
            if (p >>> 24 == 0) continue;
            int rgb = p & 0xffffff;
            if (!has || rgb != last) { res = hslOne(rgb, dh, ks, dl); last = rgb; has = true; }
            o[i] = p & 0xff000000 | res;
        }
    }

    private static int hslOne(int p, float dh, float ks, float dl) {
        float r = r(p) / 255f, g = g(p) / 255f, b = b(p) / 255f;
        float mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b)), l = (mx + mn) / 2, d = mx - mn, h = 0, s = 0;
        if (d > 0) {
            s = d / (1 - Math.abs(2 * l - 1));
            h = mx == r ? ((g - b) / d + 6) % 6 : mx == g ? (b - r) / d + 2 : (r - g) / d + 4;
        }
        h = (h / 6 + dh + 1) % 1 * 6;
        s = Math.min(1, s * ks);
        l = dl < 0 ? l * (1 + dl) : l + (1 - l) * dl;
        float c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs(h % 2 - 1)), m = l - c / 2;
        float q = 0, w = 0, e = 0;
        switch ((int) h) {
            case 0: q = c; w = x; break;
            case 1: q = x; w = c; break;
            case 2: w = c; e = x; break;
            case 3: w = x; e = c; break;
            case 4: q = x; e = c; break;
            default: q = c; e = x;
        }
        return clamp((q + m) * 255) << 16 | clamp((w + m) * 255) << 8 | clamp((e + m) * 255);
    }

    private static void pixelate(int[] s, int[] o, int w, int h, int n) {
        for (int y = 0; y < h; y += n) for (int x = 0; x < w; x += n) {
            long a = 0, r = 0, g = 0, b = 0;
            int x1 = Math.min(w, x + n), y1 = Math.min(h, y + n), c = (x1 - x) * (y1 - y);
            for (int j = y; j < y1; j++) for (int i = x; i < x1; i++) {
                int p = s[j * w + i], q = p >>> 24;
                a += q; r += r(p) * q; g += g(p) * q; b += b(p) * q;
            }
            int v = a == 0 ? 0 : (int) (a / c) << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
            for (int j = y; j < y1; j++) for (int i = x; i < x1; i++) o[j * w + i] = v;
        }
    }

    /** Tres pasadas de caja se parecen mucho a un desenfoque gaussiano. */
    public static void gauss(int[] p, int w, int h, float radius) {
        int r = Math.max(1, Math.round(radius / 2));
        for (int i = 0; i < 3; i++) boxBlur(p, w, h, r);
    }

    /** Desenfoque de caja con alfa correcto y bordes extendidos. */
    static void boxBlur(int[] p, int w, int h, int rad) {
        int n = p.length;
        int[] t = new int[n];
        for (int i = 0; i < n; i++) p[i] = premul(p[i]);
        pass(p, t, w, h, rad);     // horizontal, deja la imagen traspuesta
        pass(t, p, h, w, rad);
        for (int i = 0; i < n; i++) p[i] = unmul(p[i]);
    }

    private static void pass(int[] s, int[] d, int w, int h, int rad) {
        int k = 2 * rad + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w, a = 0, r = 0, g = 0, b = 0;
            for (int i = -rad; i <= rad; i++) {
                int p = s[row + Math.max(0, Math.min(w - 1, i))];
                a += p >>> 24; r += r(p); g += g(p); b += b(p);
            }
            for (int x = 0; x < w; x++) {
                d[x * h + y] = (a + rad) / k << 24 | (r + rad) / k << 16 | (g + rad) / k << 8 | (b + rad) / k;
                int in = s[row + Math.min(w - 1, x + rad + 1)], out = s[row + Math.max(0, x - rad)];
                a += (in >>> 24) - (out >>> 24); r += r(in) - r(out); g += g(in) - g(out); b += b(in) - b(out);
            }
        }
    }

    private static int premul(int p) {
        int a = p >>> 24;
        if (a == 255) return p;
        return a << 24 | (r(p) * a + 127) / 255 << 16 | (g(p) * a + 127) / 255 << 8 | (b(p) * a + 127) / 255;
    }

    private static int unmul(int p) {
        int a = p >>> 24;
        if (a == 255) return p;
        if (a == 0) return 0;
        return a << 24 | Math.min(255, r(p) * 255 / a) << 16 | Math.min(255, g(p) * 255 / a) << 8 | Math.min(255, b(p) * 255 / a);
    }
}
