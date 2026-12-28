package net.pintaleria.app;

import android.graphics.Bitmap;
import android.graphics.BlendMode;

final class Layer {
    static final BlendMode[] MODES = {BlendMode.SRC_OVER, BlendMode.MULTIPLY, BlendMode.SCREEN, BlendMode.OVERLAY};
    static final String[] MODE_NAMES = {"Normal", "Multiplicar", "Aclarar", "Superponer"};

    final int id;
    String name;
    Bitmap bmp;
    boolean visible = true, locked = false;
    int alpha = 255;
    int mode = 0;
    /** Archivo ya guardado con el contenido actual; null si hay cambios por guardar. */
    String savedFile;

    Layer(int id, String name, Bitmap bmp) { this.id = id; this.name = name; this.bmp = bmp; }
}
