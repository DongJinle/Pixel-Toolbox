package net.codex.pixel.edgedual.core;

import android.graphics.Rect;

/**
 * Mode 1. The target window is told the bottom navigation inset has zero height, so its own layout
 * reaches the screen edge. Window frame, status-bar inset, gesture insets, the Launcher's bar window
 * and its handle are untouched. The (possibly shared) InsetsState is always copied first.
 */
final class Extend {
    static Object adjust(Wm wm, Config cfg, Object win, Object state) throws Exception {
        if (state == null || !wm.isPlainActivityWindow(win) || wm.drawsBehindNav(win)
                || cfg.exExtend.contains((String) wm.pkg.invoke(win))) return state;
        // With the keyboard up the bottom is covered anyway; apps that place floating views by
        // "keyboard height minus navigation height" need the original value.
        Object ime = wm.peekSource.invoke(state, wm.imeId);
        if (ime != null && (boolean) wm.srcVisible.invoke(ime)) return state;
        Object out = null;
        for (int i = (int) wm.sourceSize.invoke(state) - 1; i >= 0; i--) {
            Object s = wm.sourceAt.invoke(state, i);
            if ((int) wm.srcType.invoke(s) != Wm.NAV) continue;
            Rect r = (Rect) wm.srcFrame.invoke(s);
            if (r.width() <= r.height() || r.top <= 0 || r.isEmpty()) continue;
            if (out == null) out = wm.stateCopy.newInstance(state);
            Object c = wm.sourceCopy.newInstance(s);
            wm.setFrame.invoke(c, r.left, r.bottom, r.right, r.bottom);
            wm.addSource.invoke(out, c);
        }
        return out != null ? out : state;
    }
}
