package net.pintaleria.app;

import java.util.ArrayDeque;

final class History {
    interface Step { void undo(); void redo(); long bytes(); }
    private static final long MAX_BYTES = 400L * 1024 * 1024;
    private static final int MAX_STEPS = 100;

    private final ArrayDeque<Step> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private long bytes;
    Runnable onChange;

    void push(Step s) {
        for (Step r : redo) bytes -= r.bytes();
        redo.clear();
        undo.push(s);
        bytes += s.bytes();
        while (undo.size() > 1 && (undo.size() > MAX_STEPS || bytes > MAX_BYTES)) bytes -= undo.removeLast().bytes();
        changed();
    }

    /** Paso sencillo para cambios de estructura (orden, opacidad, etc.). */
    void push(Runnable undoIt, Runnable redoIt, long cost) {
        push(new Step() {
            public void undo() { undoIt.run(); }
            public void redo() { redoIt.run(); }
            public long bytes() { return cost; }
        });
    }

    boolean undo() {
        if (undo.isEmpty()) return false;
        Step s = undo.pop(); s.undo(); redo.push(s); changed(); return true;
    }

    boolean redo() {
        if (redo.isEmpty()) return false;
        Step s = redo.pop(); s.redo(); undo.push(s); changed(); return true;
    }

    boolean canUndo() { return !undo.isEmpty(); }
    boolean canRedo() { return !redo.isEmpty(); }
    private void changed() { if (onChange != null) onChange.run(); }
}
