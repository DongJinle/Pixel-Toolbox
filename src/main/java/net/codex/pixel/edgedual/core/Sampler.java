package net.codex.pixel.edgedual.core;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.SurfaceControl;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Captures one thin strip of a single window (never the display, never secure content) and picks a colour. */
final class Sampler {
    static final int ABOVE = 24;                    // rows above the navigation area
    static final int NONE = 0;                      // fully transparent int: "do not fill"
    private static final float SX = 0.1f;
    private final Constructor<?> argsB;
    private final Method crop, scale, format, exclude, build, capture, secure, asBitmap, close, buffer;

    Sampler() throws Exception {
        // Android 15 and 16 have the same members in ScreenCapture; later that name is a different, public class.
        Class<?> sc;
        try { sc = Class.forName("android.window.ScreenCaptureInternal"); } catch (ClassNotFoundException older) { sc = Class.forName("android.window.ScreenCapture"); }
        String in = sc.getName();
        Class<?> b = Class.forName(in + "$LayerCaptureArgs$Builder");
        Class<?> args = Class.forName(in + "$LayerCaptureArgs");
        Class<?> buf = Class.forName(in + "$ScreenshotHardwareBuffer");
        argsB = b.getConstructor(SurfaceControl.class);
        crop = Ref.m(b, "setSourceCrop", Rect.class); scale = Ref.m(b, "setFrameScale", float.class, float.class);
        format = Ref.m(b, "setPixelFormat", int.class); exclude = Ref.m(b, "setExcludeLayers", SurfaceControl[].class);
        build = Ref.m(b, "build"); capture = Ref.m(sc, "captureLayers", args);
        secure = Ref.m(buf, "containsSecureLayers"); asBitmap = Ref.m(buf, "asBitmap");
        Method c = null, g = null;
        try { c = Ref.m(buf, "close"); } catch (NoSuchMethodException older) { g = Ref.m(buf, "getHardwareBuffer"); } // no close() before Android 17
        close = c; buffer = g;
    }

    /** @param strip navigation strip in window coordinates. Returns an opaque colour, or NONE. Null = capture failed. */
    Integer sample(SurfaceControl win, SurfaceControl fill, SurfaceControl ime, Rect strip) throws Exception {
        Object b = argsB.newInstance(win);
        crop.invoke(b, new Rect(strip.left, strip.top - ABOVE, strip.right, strip.bottom));
        scale.invoke(b, SX, 1f); format.invoke(b, 1);
        if (fill != null || ime != null) exclude.invoke(b, (Object) (fill == null ? new SurfaceControl[]{ime}
                : ime == null ? new SurfaceControl[]{fill} : new SurfaceControl[]{fill, ime}));
        Object buf = capture.invoke(null, build.invoke(b));
        if (buf == null) return null;
        Bitmap hw = null, sw = null;
        try {
            if ((boolean) secure.invoke(buf)) return NONE;
            hw = (Bitmap) asBitmap.invoke(buf);
            if (hw == null) return null;
            sw = hw.copy(Bitmap.Config.ARGB_8888, false);
            int w = sw.getWidth(), h = sw.getHeight();
            if (w < 20 || h < ABOVE + 10) return null;
            int[] px = new int[w * h];
            sw.getPixels(px, 0, w, 0, 0, w, h);
            return decide(px, w, h);
        } finally {
            if (sw != null) sw.recycle();
            if (hw != null) hw.recycle();
            if (close != null) close.invoke(buf);
            else if (buffer.invoke(buf) instanceof android.hardware.HardwareBuffer b2) b2.close();
        }
    }

    /** Colour currently visible in the strip, from the latest successful sample. */
    int below;
    /** The strip already has the returned colour by itself. */
    boolean same;

    Integer decide(int[] px, int w, int h) {
        long below = dominant(px, (ABOVE + 1) * w, h * w);
        this.below = (int) below; same = false;
        // Nothing drawn anywhere yet: the first buffer has not landed.
        if ((int) below == 0 && (int) dominant(px, 0, (ABOVE - 1) * w) == 0) return null;
        // Anything but a flat or empty strip is real content (or IME buttons): never paint over it.
        if ((below >>> 32) < 97) return NONE;
        int from = (ABOVE - 12) * w, to = (ABOVE - 1) * w;
        long above = dominant(px, from, to);
        int c = (int) above;
        if (Color.alpha(c) < 250) return NONE;
        if ((above >>> 32) < 30) c = average(px, from, to);
        int s = (int) below;
        same = Color.alpha(s) >= 250 && near(c, s, 3);
        return c | 0xff000000;
    }
    /** Share in percent (high word) and mean colour of the most frequent 4-bit-per-channel cluster. */
    private static long dominant(int[] px, int from, int to) {
        int[] n = new int[4096]; int clear = 0, best = 0;
        for (int i = from; i < to; i++) {
            int c = px[i];
            if (Color.alpha(c) < 10) { clear++; continue; }
            int k = key(c); if (++n[k] > n[best]) best = k;
        }
        int total = to - from;
        if (clear >= n[best]) return ((long) (clear * 100 / total) << 32);
        int seed = 0; long r = 0, g = 0, b = 0, a = 0, m = 0;
        for (int i = from; i < to; i++) if (Color.alpha(px[i]) >= 10 && key(px[i]) == best) { seed = px[i]; break; }
        for (int i = from; i < to; i++) if (near(px[i], seed, 10) && Color.alpha(px[i]) >= 10) {
            int c = px[i]; a += Color.alpha(c); r += Color.red(c); g += Color.green(c); b += Color.blue(c); m++;
        }
        return (m * 100 / total << 32) | (Color.argb((int) (a / m), (int) (r / m), (int) (g / m), (int) (b / m)) & 0xffffffffL);
    }
    private static int key(int c) { return (Color.red(c) >> 4) << 8 | (Color.green(c) >> 4) << 4 | Color.blue(c) >> 4; }
    private static int average(int[] px, int from, int to) {
        long r = 0, g = 0, b = 0; int n = to - from;
        for (int i = from; i < to; i++) { r += Color.red(px[i]); g += Color.green(px[i]); b += Color.blue(px[i]); }
        return Color.rgb((int) (r / n), (int) (g / n), (int) (b / n));
    }
    static boolean near(int a, int b, int d) {
        return Math.abs(Color.red(a) - Color.red(b)) <= d && Math.abs(Color.green(a) - Color.green(b)) <= d
                && Math.abs(Color.blue(a) - Color.blue(b)) <= d;
    }
}
