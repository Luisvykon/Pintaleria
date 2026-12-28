package net.pintaleria.app.core;

/** Convierte los puntos del lápiz en marcas separadas de forma regular sobre una curva suave. */
public final class StrokeSmoother {
    public interface Sink { void dab(float x, float y, float pressure, float tilt); }
    public interface Spacing { float at(float pressure, float tilt); }

    private final Sink sink;
    private final Spacing spacing;
    private final float follow;
    private float sx, sy, sp, st;          // punto filtrado
    private float px, py, pp, pt;          // punto anterior
    private float mx, my, mp, mt;          // último punto medio
    private float rawX, rawY, rawP, rawT;
    private float untilNext;
    private int count;

    /** stabilizer: 0 (sin estabilizar) a 1 (máximo). */
    public StrokeSmoother(float stabilizer, Spacing spacing, Sink sink) {
        this.follow = 1f - 0.88f * Math.max(0, Math.min(1, stabilizer));
        this.spacing = spacing;
        this.sink = sink;
    }

    public void add(float x, float y, float p, float t) {
        rawX = x; rawY = y; rawP = p; rawT = t;
        if (count == 0) {
            sx = px = mx = x; sy = py = my = y; sp = pp = mp = p; st = pt = mt = t;
            sink.dab(x, y, p, t);
            untilNext = step(p, t);
            count = 1;
            return;
        }
        sx += (x - sx) * follow; sy += (y - sy) * follow;
        sp += (p - sp) * 0.6f; st += (t - st) * 0.4f;
        advance(sx, sy, sp, st);
    }

    private void advance(float x, float y, float p, float t) {
        float dx = x - px, dy = y - py;
        if (dx * dx + dy * dy < 0.04f) { pp = p; pt = t; return; }
        float nx = (px + x) / 2, ny = (py + y) / 2, np = (pp + p) / 2, nt = (pt + t) / 2;
        curve(mx, my, mp, mt, px, py, nx, ny, np, nt);
        mx = nx; my = ny; mp = np; mt = nt;
        px = x; py = y; pp = p; pt = t;
        count++;
    }

    /** Cierra el trazo llegando hasta el último punto real. */
    public void finish() {
        if (count == 0) return;
        if (follow < 1f) {
            for (int i = 0; i < 60; i++) {
                float dx = rawX - sx, dy = rawY - sy;
                if (dx * dx + dy * dy < 1f) break;
                sx += dx * follow; sy += dy * follow;
                advance(sx, sy, sp, st);
            }
        }
        curve(mx, my, mp, mt, (mx + rawX) / 2, (my + rawY) / 2, rawX, rawY, sp, rawT);
    }

    private float step(float p, float t) { return Math.max(0.5f, spacing.at(p, t)); }

    private void curve(float x0, float y0, float p0, float t0, float cx, float cy,
                       float x1, float y1, float p1, float t1) {
        float est = dist(x0, y0, cx, cy) + dist(cx, cy, x1, y1);
        if (est < 0.01f) return;
        int n = Math.max(2, Math.min(2000, (int) Math.ceil(est / 1.5f)));
        float lx = x0, ly = y0;
        for (int i = 1; i <= n; i++) {
            float u = (float) i / n, v = 1 - u;
            float x = v * v * x0 + 2 * v * u * cx + u * u * x1;
            float y = v * v * y0 + 2 * v * u * cy + u * u * y1;
            float seg = dist(lx, ly, x, y), done = 0;
            while (seg - done >= untilNext) {
                done += untilNext;
                float k = done / seg;
                float w = (i - 1 + k) / n;
                float p = p0 + (p1 - p0) * w, t = t0 + (t1 - t0) * w;
                sink.dab(lx + (x - lx) * k, ly + (y - ly) * k, p, t);
                untilNext = step(p, t);
            }
            untilNext -= seg - done;
            lx = x; ly = y;
        }
    }

    private static float dist(float a, float b, float c, float d) {
        return (float) Math.hypot(c - a, d - b);
    }
}
