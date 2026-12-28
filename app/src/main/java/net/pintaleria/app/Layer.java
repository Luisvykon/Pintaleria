package net.pintaleria.app;

import android.graphics.Bitmap;
import android.graphics.BlendMode;

final class Layer {
    /** El orden se guarda en los dibujos: solo se agrega al final. */
    static final BlendMode[] MODES = {BlendMode.SRC_OVER, BlendMode.MULTIPLY, BlendMode.SCREEN, BlendMode.OVERLAY,
            BlendMode.DARKEN, BlendMode.LIGHTEN, BlendMode.COLOR_BURN, BlendMode.COLOR_DODGE, BlendMode.PLUS,
            BlendMode.SOFT_LIGHT, BlendMode.HARD_LIGHT, BlendMode.DIFFERENCE, BlendMode.EXCLUSION,
            BlendMode.HUE, BlendMode.SATURATION, BlendMode.COLOR, BlendMode.LUMINOSITY};
    static final String[] MODE_NAMES = {"Normal", "Multiplicar", "Aclarar", "Superponer", "Oscurecer", "Iluminar",
            "Quemar color", "Sobreexponer color", "Agregar luz", "Luz suave", "Luz fuerte", "Diferencia", "Exclusión",
            "Tono", "Saturación", "Color", "Luminosidad"};

    final int id;
    String name;
    Bitmap bmp;
    boolean visible = true, locked = false;
    /** Recorte: solo se ve donde hay algo pintado en la capa de abajo. */
    boolean clip = false;
    /** Transparencia protegida: solo se pinta sobre lo ya pintado. */
    boolean alphaLock = false;
    int alpha = 255;
    int mode = 0;
    /** Archivo ya guardado con el contenido actual; null si hay cambios por guardar. */
    String savedFile;

    Layer(int id, String name, Bitmap bmp) { this.id = id; this.name = name; this.bmp = bmp; }
}
