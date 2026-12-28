package net.pintaleria.app.core;

import java.util.Arrays;

/** Bote de pintura: mira el dibujo completo para encontrar los bordes y pinta en la capa activa. */
public final class FloodFill {
    private FloodFill() {}

    /**
     * ref: imagen visible completa (opaca). layer: capa activa, se modifica. Ambas ARGB sin premultiplicar.
     * grow: píxeles que el color se mete por debajo de la línea para no dejar un halo.
     * Devuelve {izq, arriba, der, abajo} de lo modificado, o null si no hubo nada que pintar.
     */
    public static int[] fill(int[] ref, int[] layer, int w, int h, int x, int y,
                             int color, int tolerance, int grow) {
        if (x < 0 || y < 0 || x >= w || y >= h) return null;
        final int startLayer = layer[y * w + x];
        final int[] z = new int[4];
        byte[] mask = region(ref, w, h, x, y, tolerance, z);
        int l = z[0], t = z[1], r = z[2], b = z[3];
        for (int g = 0; g < grow; g++) {
            byte from = (byte) (g + 1), to = (byte) (g + 2);
            int l2 = Math.max(0, l - 1), r2 = Math.min(w - 1, r + 1);
            int t2 = Math.max(0, t - 1), b2 = Math.min(h - 1, b + 1);
            for (int yy = t2; yy <= b2; yy++) {
                for (int xx = l2; xx <= r2; xx++) {
                    int i = yy * w + xx;
                    if (mask[i] != 0) continue;
                    if ((xx > 0 && mask[i - 1] == from) || (xx < w - 1 && mask[i + 1] == from)
                            || (yy > 0 && mask[i - w] == from) || (yy < h - 1 && mask[i + w] == from)) mask[i] = to;
                }
            }
            l = l2; r = r2; t = t2; b = b2;
        }
        for (int yy = t; yy <= b; yy++) {
            for (int xx = l; xx <= r; xx++) {
                int i = yy * w + xx, m = mask[i];
                if (m == 0) continue;
                if (m == 1 || near(layer[i], startLayer, tolerance)) layer[i] = color;
                else layer[i] = under(layer[i], color);
            }
        }
        return new int[]{l, t, r + 1, b + 1};
    }

    /** Zona conectada de color parecido (1 = dentro). box recibe {izq, arriba, der, abajo}, inclusive. */
    public static byte[] region(int[] ref, int w, int h, int x, int y, int tolerance, int[] box) {
        final int start = ref[y * w + x];
        byte[] mask = new byte[w * h];
        int[] stack = new int[4096];
        int top = 0;
        stack[top++] = y * w + x;
        int l = x, r = x, t = y, b = y;
        while (top > 0) {
            int i = stack[--top];
            if (mask[i] != 0) continue;
            int row = i / w, rs = row * w, re = rs + w - 1;
            int a = i, z = i;
            while (a > rs && mask[a - 1] == 0 && near(ref[a - 1], start, tolerance)) a--;
            while (z < re && mask[z + 1] == 0 && near(ref[z + 1], start, tolerance)) z++;
            Arrays.fill(mask, a, z + 1, (byte) 1);
            l = Math.min(l, a - rs); r = Math.max(r, z - rs);
            t = Math.min(t, row); b = Math.max(b, row);
            for (int d = -1; d <= 1; d += 2) {
                int nr = row + d;
                if (nr < 0 || nr >= h) continue;
                boolean in = false;
                for (int j = a + d * w; j <= z + d * w; j++) {
                    boolean ok = mask[j] == 0 && near(ref[j], start, tolerance);
                    if (ok && !in) {
                        if (top == stack.length) stack = Arrays.copyOf(stack, top * 2);
                        stack[top++] = j;
                    }
                    in = ok;
                }
            }
        }
        box[0] = l; box[1] = t; box[2] = r; box[3] = b;
        return mask;
    }

    private static boolean near(int a, int b, int tol) {
        if (a == b) return true;
        return Math.abs((a >>> 24) - (b >>> 24)) <= tol
                && Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) <= tol
                && Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) <= tol
                && Math.abs((a & 255) - (b & 255)) <= tol;
    }

    /** Coloca el color opaco por debajo de lo que ya había. */
    static int under(int top, int color) {
        int a = top >>> 24;
        if (a == 255) return top;
        int ia = 255 - a;
        int r = (((top >> 16) & 255) * a + ((color >> 16) & 255) * ia + 127) / 255;
        int g = (((top >> 8) & 255) * a + ((color >> 8) & 255) * ia + 127) / 255;
        int b = ((top & 255) * a + (color & 255) * ia + 127) / 255;
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }
}
