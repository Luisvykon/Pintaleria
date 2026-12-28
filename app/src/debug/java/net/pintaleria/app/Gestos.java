package net.pintaleria.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

/** Solo para pruebas: inyecta S Pen con presión, inclinación y botón, y gestos de varios dedos. No va en el APK final. */
public final class Gestos extends Instrumentation {
    private final StringBuilder out = new StringBuilder();
    private EditorActivity act;
    private CanvasView cv;
    private final int[] at = new int[2];

    @Override public void onCreate(Bundle b) { super.onCreate(b); start(); }

    @Override public void onStart() {
        super.onStart();
        Bundle r = new Bundle();
        int code = Activity.RESULT_OK;
        try { run(); } catch (Throwable t) { say("FALLA excepción " + android.util.Log.getStackTraceString(t)); }
        r.putString("stream", out.toString());
        finish(code, r);
    }

    private void say(String s) { out.append(s).append('\n'); }
    private void check(String n, boolean ok) { say((ok ? "BIEN  " : "FALLA ") + n); }

    private Object get(Object o, String f) throws Exception {
        Field x = o.getClass().getDeclaredField(f);
        x.setAccessible(true);
        return x.get(o);
    }

    private void event(int action, int tool, int source, int buttons, float[][] p, long down) {
        MotionEvent.PointerProperties[] pp = new MotionEvent.PointerProperties[p.length];
        MotionEvent.PointerCoords[] pc = new MotionEvent.PointerCoords[p.length];
        for (int i = 0; i < p.length; i++) {
            pp[i] = new MotionEvent.PointerProperties();
            pp[i].id = i; pp[i].toolType = tool;
            pc[i] = new MotionEvent.PointerCoords();
            pc[i].x = p[i][0] + at[0]; pc[i].y = p[i][1] + at[1];
            pc[i].pressure = p[i].length > 2 ? p[i][2] : 1; pc[i].size = 1;
            if (p[i].length > 3) pc[i].setAxisValue(MotionEvent.AXIS_TILT, p[i][3]);
        }
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, p.length, pp, pc, 0, buttons, 1, 1, 0, 0, source, 0);
        getUiAutomation().injectInputEvent(e, true);
        e.recycle();
    }

    /** Trazo con presión de p0 a p1 y la inclinación dada. */
    private void pen(float x0, float y0, float x1, float y1, float p0, float p1, float tilt, int buttons) {
        long d = SystemClock.uptimeMillis();
        int s = InputDevice.SOURCE_STYLUS, t = MotionEvent.TOOL_TYPE_STYLUS;
        for (int i = 0; i <= 40; i++) {
            float u = i / 40f;
            event(i == 0 ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_MOVE, t, s, buttons,
                    new float[][]{{x0 + (x1 - x0) * u, y0 + (y1 - y0) * u, p0 + (p1 - p0) * u, tilt}}, d);
            SystemClock.sleep(6);
        }
        event(MotionEvent.ACTION_UP, t, s, buttons, new float[][]{{x1, y1, 0, tilt}}, d);
        SystemClock.sleep(250);
    }

    private void fingers(float[][] a, float[][] b, int steps) {
        long d = SystemClock.uptimeMillis();
        int s = InputDevice.SOURCE_TOUCHSCREEN, t = MotionEvent.TOOL_TYPE_FINGER;
        event(MotionEvent.ACTION_DOWN, t, s, 0, new float[][]{a[0]}, d);
        for (int i = 1; i < a.length; i++) {
            float[][] q = java.util.Arrays.copyOf(a, i + 1);
            event(MotionEvent.ACTION_POINTER_DOWN | i << MotionEvent.ACTION_POINTER_INDEX_SHIFT, t, s, 0, q, d);
        }
        for (int k = 1; k <= steps; k++) {
            float[][] q = new float[a.length][2];
            for (int i = 0; i < a.length; i++) for (int j = 0; j < 2; j++) q[i][j] = a[i][j] + (b[i][j] - a[i][j]) * k / steps;
            event(MotionEvent.ACTION_MOVE, t, s, 0, q, d);
            SystemClock.sleep(12);
        }
        for (int i = a.length - 1; i > 0; i--)
            event(MotionEvent.ACTION_POINTER_UP | i << MotionEvent.ACTION_POINTER_INDEX_SHIFT, t, s, 0, java.util.Arrays.copyOf(b, i + 1), d);
        event(MotionEvent.ACTION_UP, t, s, 0, new float[][]{b[0]}, d);
        SystemClock.sleep(300);
    }

    private int ink(Doc doc, int x, int y0, int y1) {
        int n = 0;
        for (int y = Math.max(0, y0); y < Math.min(doc.h, y1); y++) if (doc.activeLayer().bmp.getPixel(x, y) >>> 24 > 60) n++;
        return n;
    }

    private float[] doc(float x, float y) throws Exception {
        float[] p = {x, y};
        ((Matrix) get(cv, "inverse")).mapPoints(p);
        return p;
    }

    private void shot(String n) throws Exception {
        SystemClock.sleep(400);
        Bitmap b = getUiAutomation().takeScreenshot();
        try (FileOutputStream o = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null), n + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    private void run() throws Exception {
        final Doc[] made = {Doc.create(getTargetContext(), 2560, 1600, "Gestos")};
        final Object lock = new Object();
        runOnMainSync(() -> made[0].save(e -> { synchronized (lock) { lock.notifyAll(); } }));
        synchronized (lock) { lock.wait(8000); }
        Intent i = new Intent(getTargetContext(), EditorActivity.class).putExtra(EditorActivity.EXTRA_DIR, made[0].dir.getPath()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        act = (EditorActivity) startActivitySync(i);
        cv = (CanvasView) get(act, "canvas");
        for (int k = 0; k < 40 && get(cv, "doc") == null; k++) SystemClock.sleep(250);
        SystemClock.sleep(1500);
        final Doc doc = (Doc) get(cv, "doc");
        cv.getLocationOnScreen(at);
        final float w = cv.getWidth(), h = cv.getHeight();
        final Brush[] all = Brush.all();
        runOnMainSync(() -> { cv.stabilizer = 0; cv.brush = all[1]; all[1].size = 60; });

        pen(w * .2f, h * .2f, w * .8f, h * .2f, .02f, 1f, 0, 0);
        int thin = ink(doc, (int) doc(w * .28f, 0)[0], 0, 700), thick = ink(doc, (int) doc(w * .75f, 0)[0], 0, 700);
        check("la presión cambia el grosor: " + thin + " a " + thick + " px", thin > 0 && thick > thin * 1.8);

        runOnMainSync(() -> { cv.brush = all[0]; all[0].size = 14; });
        pen(w * .2f, h * .4f, w * .45f, h * .4f, .6f, .6f, 0, 0);
        pen(w * .55f, h * .4f, w * .8f, h * .4f, .6f, .6f, 1.1f, 0);
        int y = (int) doc(0, h * .4f)[1];
        int up = ink(doc, (int) doc(w * .3f, 0)[0], y - 150, y + 150), lying = ink(doc, (int) doc(w * .7f, 0)[0], y - 150, y + 150);
        check("la inclinación sombrea: " + up + " a " + lying + " px", lying > up * 2);

        runOnMainSync(() -> { cv.brush = all[1]; });
        int x = (int) doc(w * .75f, 0)[0], before = ink(doc, x, 0, 480);
        pen(w * .75f, h * .1f, w * .75f, h * .3f, 1, 1, 0, MotionEvent.BUTTON_STYLUS_PRIMARY);
        check("el botón del S Pen borra: " + before + " a " + ink(doc, x, 0, 480), ink(doc, x, 0, 480) < before / 2);
        shot("gestos_pluma");

        fingers(new float[][]{{w * .5f, h * .5f}, {w * .6f, h * .5f}}, new float[][]{{w * .5f, h * .5f}, {w * .6f, h * .5f}}, 2);
        check("toque de dos dedos deshace", ink(doc, x, 0, 480) == before);
        fingers(new float[][]{{w * .5f, h * .5f}, {w * .6f, h * .5f}, {w * .7f, h * .5f}}, new float[][]{{w * .5f, h * .5f}, {w * .6f, h * .5f}, {w * .7f, h * .5f}}, 2);
        check("toque de tres dedos rehace", ink(doc, x, 0, 480) < before / 2);

        Matrix m = (Matrix) get(cv, "view");
        float s0 = m.mapRadius(1);
        fingers(new float[][]{{w * .45f, h * .5f}, {w * .55f, h * .5f}}, new float[][]{{w * .4f, h * .5f}, {w * .6f, h * .5f}}, 14);
        check("dos dedos acercan: ×" + m.mapRadius(1) / s0, m.mapRadius(1) > s0 * 1.4f);
        fingers(new float[][]{{w * .4f, h * .5f}, {w * .6f, h * .5f}}, new float[][]{{w * .5f - h * .2f, h * .3f}, {w * .5f + h * .2f, h * .7f}}, 20);
        float[] v = {1, 0};
        m.mapVectors(v);
        double deg = Math.toDegrees(Math.atan2(v[1], v[0]));
        check("dos dedos giran el lienzo: " + Math.round(deg) + "°", deg > 20 && deg < 60);
        pen(w * .35f, h * .5f, w * .65f, h * .5f, .8f, .8f, 0, 0);
        float[] c = doc(w * .5f, h * .5f);
        check("con el lienzo girado el trazo cae bajo la punta", doc.activeLayer().bmp.getPixel((int) c[0], (int) c[1]) >>> 24 > 200);
        shot("gestos_girado");
        runOnMainSync(() -> cv.fit());

        final int[] was = {cv.color};
        runOnMainSync(() -> cv.color = 0xffff0000);
        long d = SystemClock.uptimeMillis();
        float[] q = {(w * .5f), (h * .2f), .5f, 0};
        int steps = doc.layers.size();
        event(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_STYLUS, InputDevice.SOURCE_STYLUS, 0, new float[][]{q}, d);
        SystemClock.sleep(900);
        shot("gestos_color");
        event(MotionEvent.ACTION_UP, MotionEvent.TOOL_TYPE_STYLUS, InputDevice.SOURCE_STYLUS, 0, new float[][]{q}, d);
        check("dejar quieta la punta toma el color: " + Integer.toHexString(cv.color), cv.color != 0xffff0000 && steps == 1);

        runOnMainSync(() -> { cv.setRuler(CanvasView.RULER_CIRCLE); cv.color = was[0]; });
        pen(w * .5f, h * .8f, w * .62f, h * .5f, .8f, .8f, 0, 0);
        runOnMainSync(() -> cv.setRuler(CanvasView.RULER_OFF));
        shot("gestos_regla");
    }
}
