package net.codex.pixel.edgedual.core;

import android.graphics.Color;
import android.graphics.Rect;
import android.os.Handler;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.Choreographer;
import android.view.SurfaceControl;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.codex.pixel.edgedual.Host;
import net.codex.pixel.edgedual.Keys;

/**
 * Mode 2. Adds one solid colour layer inside the app's or keyboard's own window surface, covering only its
 * navigation strip. Being a child, it follows window animations; the Launcher's handle stays above it.
 *
 * A new window gets its layer when its first frame is drawn, before it is revealed, using the colour remembered
 * for that activity. Sampling then corrects it. The shown colour chases the latest sample every frame; it never
 * restarts an animation, so it keeps up while the app itself is cross-fading between pages of one window.
 *
 * Runs on the tool's handler thread except {@link #onDrawn}. Lock order: WM lock, then {@code layers}.
 */
final class Fill implements Runnable {
    private static final long FRESH = 2500, TOUCH = 1500, SETTLE = 3500, BURST = 300;
    private static final class Layer {
        SurfaceControl sc; Rect at; boolean shown; int z;
        int color, to; float r, g, b; boolean fading, nudge;
    }
    private final Wm wm; private final Host host; private final Handler h; private final Sampler sampler;
    private final Map<Object, Layer> layers = new IdentityHashMap<>();
    /** Newly drawn windows and the time until which they are sampled closely. Guarded by {@code layers}. */
    private final Map<Object, Long> fresh = new IdentityHashMap<>();
    /** Activity to last result; {@link Sampler#NONE} means "draws there itself". */
    private final LruCache<String, Integer> memory = new LruCache<>(300);
    private static final File STORE = new File("/data/system/pixel_edge_colors");
    private boolean dirty; private final Runnable saver = this::save;
    private final Constructor<SurfaceControl> copy;
    private final Method colorLayer, setColor, setWindowCrop, show, hide, remove;
    private volatile Config cfg; private volatile boolean running; private boolean screenOn = true, animating;
    private volatile long touchedAt = -SETTLE; private volatile boolean idle;
    private long changedAt = -BURST, frameAt;
    private Object last, pointer; private int stable; private long errAt;

    Fill(Wm wm, Host host, Handler h) throws Exception {
        this.wm = wm; this.host = host; this.h = h; sampler = new Sampler();
        Class<SurfaceControl.Transaction> t = SurfaceControl.Transaction.class;
        copy = SurfaceControl.class.getConstructor(SurfaceControl.class, String.class);
        colorLayer = Ref.m(SurfaceControl.Builder.class, "setColorLayer");
        setColor = Ref.m(t, "setColor", SurfaceControl.class, float[].class);
        setWindowCrop = Ref.m(t, "setWindowCrop", SurfaceControl.class, int.class, int.class);
        show = Ref.m(t, "show", SurfaceControl.class); hide = Ref.m(t, "hide", SurfaceControl.class);
        remove = Ref.m(t, "remove", SurfaceControl.class);
        load();
    }
    void configure(Config c) { cfg = c; clear(); update(); }
    void screen(boolean on) { screenOn = on; update(); }
    private void update() {
        running = cfg != null && screenOn && (cfg.mode == Keys.FILL || cfg.mode == Keys.EXTEND);
        h.removeCallbacks(this); last = null; stable = 0;
        listen(running);
        if (running) h.post(this);
    }
    void clear() {
        synchronized (layers) {
            for (Layer l : layers.values()) drop(l);
            layers.clear(); fresh.clear();
        }
    }

    /** Page changes inside one window follow a touch, so sample quickly for a moment after one. Content is not read. */
    private void listen(boolean on) {
        try {
            synchronized (wm.lock) {
                Object dc = wm.defaultDisplay.invoke(wm.wms);
                if (on && pointer == null) {
                    pointer = Proxy.newProxyInstance(Fill.class.getClassLoader(), new Class<?>[]{wm.pointerListener}, (p, m, a) -> {
                        switch (m.getName()) {
                            case "onPointerEvent":
                                touchedAt = SystemClock.uptimeMillis();
                                if (idle) { idle = false; h.removeCallbacks(this); h.post(this); }
                                return null;
                            case "hashCode": return System.identityHashCode(p);
                            case "equals": return p == a[0];
                            case "toString": return "PixelEdgePointer";
                            default: return null;
                        }
                    });
                    wm.addPointer.invoke(dc, pointer);
                } else if (!on && pointer != null) { wm.removePointer.invoke(dc, pointer); pointer = null; }
            }
        } catch (Throwable t) { report(t); }
    }

    /** Called with the WM lock held, when a window finishes its first (or a synchronised) draw. */
    void onDrawn(Object win) throws Exception {
        if (!running || !wm.isPlainActivityWindow(win) || !fills((String) wm.pkg.invoke(win))) return;
        synchronized (layers) {
            fresh.put(win, SystemClock.uptimeMillis() + FRESH);
            if (!layers.containsKey(win)) {
                Integer c = memory.get(key(win));
                Rect strip = c == null || c == Sampler.NONE ? null : strip(win, nav());
                SurfaceControl s = (SurfaceControl) wm.surface.get(win);
                if (strip != null && s != null && s.isValid()) {
                    Layer l = create(win, s);
                    l.color = l.to = c; place(l, strip);
                }
            } else restack(win);
        }
        h.removeCallbacks(this); h.post(this);
    }
    private String key(Object win) throws Exception {
        Object ar = wm.record.get(win);
        return ar == null ? "" : String.valueOf(wm.component.get(ar));
    }
    /** Remembered colours survive a restart. Only activity names and colours are stored, readable by the system only. */
    private void load() {
        try {
            for (String line : Files.readAllLines(STORE.toPath())) {
                int i = line.lastIndexOf('=');
                if (i > 0) memory.put(line.substring(0, i), (int) Long.parseLong(line.substring(i + 1), 16));
            }
        } catch (java.io.IOException | NumberFormatException ignored) { }
    }
    private void save() {
        if (!dirty) return;
        dirty = false;
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : memory.snapshot().entrySet()) b.append(e.getKey()).append('=').append(Integer.toHexString(e.getValue())).append('\n');
        File tmp = new File(STORE.getPath() + ".tmp");
        try { Files.write(tmp.toPath(), b.toString().getBytes()); if (!tmp.renameTo(STORE)) tmp.delete(); } catch (Throwable t) { report(t); }
    }
    private void remember(String key, int c) {
        if (key.isEmpty()) return;
        Integer old = memory.put(key, c);
        if (old == null || old != c) { dirty = true; h.removeCallbacks(saver); h.postDelayed(saver, 20000); }
    }

    @Override public void run() {
        if (!running) return;
        boolean hot = false;
        try { hot = tick(); } catch (Throwable t) { report(t); }
        h.removeCallbacks(this);
        idle = false;
        // Closely while the colour is moving, briefly after a touch, then slower for pages that load late.
        long now = SystemClock.uptimeMillis(), since = now - touchedAt;
        long d = now - changedAt < BURST ? 8 : hot || since < TOUCH ? 24 : since < SETTLE ? 64 : stable < 6 ? 120 : 600;
        idle = d == 600;
        h.postDelayed(this, d);
    }
    private void report(Throwable t) {
        if (SystemClock.uptimeMillis() - errAt < 60000) return;
        errAt = SystemClock.uptimeMillis(); host.log("fill " + android.util.Log.getStackTraceString(t));
    }
    private boolean tick() throws Exception {
        List<Object> todo = new ArrayList<>(); Object win;
        long now = SystemClock.uptimeMillis();
        synchronized (wm.lock) {
            synchronized (layers) {
                for (Iterator<Map.Entry<Object, Layer>> it = layers.entrySet().iterator(); it.hasNext(); ) {
                    Map.Entry<Object, Layer> e = it.next();
                    if (gone(e.getKey())) { drop(e.getValue()); it.remove(); }
                }
                for (Iterator<Map.Entry<Object, Long>> it = fresh.entrySet().iterator(); it.hasNext(); ) {
                    Map.Entry<Object, Long> e = it.next();
                    if (now > e.getValue() || gone(e.getKey())) it.remove(); else todo.add(e.getKey());
                }
            }
            Object dc = wm.defaultDisplay.invoke(wm.wms);
            win = target(dc, wm.rawState.invoke(wm.controllerOf.invoke(dc)));
        }
        boolean hot = !todo.isEmpty();
        if (win != last) { last = win; stable = 0; } else stable++;
        if (win != null && !todo.contains(win)) todo.add(win);
        // With the keyboard up the app's strip is covered; only the keyboard itself matters.
        if (win != null && wm.record.get(win) == null) { todo.clear(); todo.add(win); }
        for (Object w : todo) if (sample(w)) { stable = 0; changedAt = SystemClock.uptimeMillis(); }
        return hot;
    }
    private boolean gone(Object win) throws Exception {
        SurfaceControl p = (SurfaceControl) wm.surface.get(win);
        return wm.removed.getBoolean(win) || p == null || !p.isValid();
    }
    private Rect nav() throws Exception {
        return wm.visibleBottomNav(wm.rawState.invoke(wm.controllerOf.invoke(wm.defaultDisplay.invoke(wm.wms))));
    }
    /** Navigation strip in window coordinates, or null when this window must not be touched. WM lock held. */
    private Rect strip(Object win, Rect nav) throws Exception {
        Rect f = (Rect) wm.frame.invoke(win);
        if (nav == null || (boolean) wm.isSecure.invoke(win) || f.bottom != nav.bottom || f.left != nav.left
                || f.right != nav.right || nav.top - f.top <= Sampler.ABOVE) return null;
        Rect s = new Rect(nav); s.offset(-f.left, -f.top); return s;
    }
    /** Returns true when the visible result changed. */
    private boolean sample(Object win) throws Exception {
        SurfaceControl parent = null, ime = null; Rect strip; String key; Layer l;
        synchronized (wm.lock) {
            if (gone(win)) return false;
            strip = strip(win, nav()); key = key(win);
            if (strip != null) {
                parent = copy.newInstance(wm.surface.get(win), "PixelEdge");
                // The keyboard is layered relative to the app window, so a capture of the app would include it.
                Object i = wm.imeWindow.get(wm.defaultDisplay.invoke(wm.wms));
                if (i != null && i != win && !gone(i)) ime = copy.newInstance(wm.surface.get(i), "PixelEdge");
            }
        }
        synchronized (layers) { l = layers.get(win); }
        if (parent == null) return conceal(l);
        try {
            Integer c = sampler.sample(parent, l == null ? null : l.sc, ime, strip);
            if (c == null) return false;
            if (sampler.same) {
                // Often an app's own splash covering the strip for a moment. Same colour on same colour is invisible,
                // so keep the layer where a fill is expected; otherwise stay out of the app's way.
                Integer m = memory.get(key); boolean young;
                synchronized (layers) { young = fresh.containsKey(win); }
                if (m == null && !young) remember(key, Sampler.NONE);
                if (l == null || !l.shown || (m == null ? !young : m == Sampler.NONE)) return conceal(l);
            } else remember(key, c);
            if (c == Sampler.NONE) return conceal(l);
            synchronized (layers) {
                if (!running) return false;
                if (l == null) { l = layers.get(win); if (l == null) l = create(win, parent); }
                if (!l.shown) { l.color = Color.alpha(sampler.below) == 255 ? sampler.below : Color.BLACK; l.to = c; place(l, strip); if (l.color != c) fade(l, c); return true; }
                if (!strip.equals(l.at)) place(l, strip);
                if (l.to == c) return false;
                fade(l, c); return true;
            }
        } finally { parent.release(); if (ime != null) ime.release(); }
    }
    private Object target(Object dc, Object raw) throws Exception {
        Object ime = wm.imeWindow.get(dc), src = wm.peekSource.invoke(raw, wm.imeId);
        if (ime != null && src != null && (boolean) wm.srcVisible.invoke(src) && (boolean) wm.isVisible.invoke(ime))
            return fills((String) wm.pkg.invoke(ime)) ? ime : null;
        Object w = wm.focus.get(dc);
        if (w == null) return null;
        if (!wm.isPlainActivityWindow(w)) {
            Object ar = wm.record.get(w);
            w = ar == null ? null : wm.mainWindow.invoke(ar);
            if (w == null || !wm.isPlainActivityWindow(w)) return null;
        }
        return fills((String) wm.pkg.invoke(w)) ? w : null;
    }
    /** In extend mode, only apps excluded from extending fall back to the colour fill. */
    private boolean fills(String p) {
        return !cfg.exFill.contains(p) && (cfg.mode == Keys.FILL || cfg.exExtend.contains(p));
    }

    // ---- layer operations; callers hold the layers lock ----
    private Layer create(Object win, SurfaceControl parent) throws Exception {
        SurfaceControl.Builder b = new SurfaceControl.Builder().setName("PixelEdgeFill").setParent(parent);
        colorLayer.invoke(b);
        Layer l = new Layer(); l.sc = b.build();
        // The system puts the keyboard at layer 1 of the app window. Stay below it: share layer 0 with the app's own
        // surface, where the one created later is on top. Nothing is stacked on the keyboard window itself.
        l.z = wm.record.get(win) == null ? 1 : 0;
        layers.put(win, l); return l;
    }
    /** The app may have got a new surface, which would now cover the old layer: put a fresh one on top of it. */
    private void restack(Object win) throws Exception {
        Layer o = layers.get(win); SurfaceControl s = (SurfaceControl) wm.surface.get(win);
        if (o == null || !o.shown || s == null || !s.isValid()) return;
        Layer l = create(win, s);
        l.color = o.color; l.to = o.to; l.r = o.r; l.g = o.g; l.b = o.b; l.fading = o.fading;
        place(l, o.at); drop(o);
    }
    private void paint(SurfaceControl.Transaction t, Layer l) throws Exception {
        int c = l.color;
        setColor.invoke(t, l.sc, new float[]{Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f});
        // The display HAL skips validation when only a solid colour changed and keeps scanning out the old one, until
        // something else forces a validation. An alpha change is always validated; 0.998 is not visible. Screen
        // recordings are composed separately and never show the stale colour.
        l.nudge = !l.nudge; t.setAlpha(l.sc, l.nudge ? 0.998f : 1f);
    }
    private void place(Layer l, Rect strip) throws Exception {
        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
            paint(t, l); t.setPosition(l.sc, strip.left, strip.top);
            setWindowCrop.invoke(t, l.sc, strip.width(), strip.height());
            t.setLayer(l.sc, l.z); show.invoke(t, l.sc); t.apply();
        }
        l.at = strip; l.shown = true;
    }
    private void fade(Layer l, int to) {
        l.to = to;
        if (!l.fading) { l.fading = true; l.r = Color.red(l.color); l.g = Color.green(l.color); l.b = Color.blue(l.color); }
        if (!animating) { animating = true; frameAt = 0; Choreographer.getInstance().postFrameCallback(this::frame); }
    }
    private void frame(long ns) {
        boolean more = false;
        float dt = frameAt == 0 ? 8 : Math.max(0, Math.min(50, (ns - frameAt) / 1e6f)); frameAt = ns;
        synchronized (layers) {
            try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
                for (Layer l : layers.values()) if (l.fading) {
                    float dr = Color.red(l.to) - l.r, dg = Color.green(l.to) - l.g, db = Color.blue(l.to) - l.b;
                    float far = Math.max(Math.abs(dr), Math.max(Math.abs(dg), Math.abs(db)));
                    // Large gaps (white to black) close fast, small ones stay gentle.
                    float k = 1 - (float) Math.exp(-dt / (far > 48 ? 18f : 36f));
                    if (far < 1.5f) { l.color = l.to; l.fading = false; }
                    else {
                        l.r += dr * k; l.g += dg * k; l.b += db * k; more = true;
                        l.color = Color.rgb(Math.round(l.r), Math.round(l.g), Math.round(l.b));
                    }
                    paint(t, l);
                }
                t.apply();
            } catch (Throwable e) { report(e); }
        }
        animating = more;
        if (more) Choreographer.getInstance().postFrameCallback(this::frame);
    }
    private boolean conceal(Layer l) throws Exception {
        synchronized (layers) {
            if (l == null || !l.shown) return false;
            try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) { hide.invoke(t, l.sc); t.apply(); }
            l.shown = l.fading = false; return true;
        }
    }
    private void drop(Layer l) {
        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) { remove.invoke(t, l.sc); t.apply(); }
        catch (Throwable ignored) { }
        l.shown = l.fading = false;
    }
}
