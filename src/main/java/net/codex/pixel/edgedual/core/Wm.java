package net.codex.pixel.edgedual.core;

import android.graphics.Rect;
import android.view.WindowManager;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Every private WindowManager member used by this tool, verified against CP4A.261205.008.B3. */
final class Wm {
    static final int NAV = 1 << 1;                 // WindowInsets.Type.navigationBars()
    final Object wms, lock;
    final Method defaultDisplay, controllerOf, rawState, notifyInsets, requestTraversal;
    final Field placer, focus, imeWindow, attrs, removed, record, surface;
    final Method pkg, frame, windowingMode, activityType, isVisible, isSecure, mainWindow;
    final Method adjust, finishDrawing, addPointer, removePointer;
    final Class<?> pointerListener;
    final Field component;
    final Constructor<?> stateCopy, sourceCopy;
    final Method sourceSize, sourceAt, addSource, srcType, srcFrame, srcVisible, setFrame, peekSource;
    final int imeId, pfEdgeEnforced;

    Wm(ClassLoader cl) throws Exception {
        wms = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "window");
        if (wms == null) throw new IllegalStateException("window service not ready");
        Class<?> w = Class.forName("com.android.server.wm.WindowManagerService", false, cl);
        Class<?> dc = Class.forName("com.android.server.wm.DisplayContent", false, cl);
        Class<?> ws = Class.forName("com.android.server.wm.WindowState", false, cl);
        Class<?> isc = Class.forName("com.android.server.wm.InsetsStateController", false, cl);
        Class<?> ip = Class.forName("com.android.server.wm.InsetsPolicy", false, cl);
        Class<?> ar = Class.forName("com.android.server.wm.ActivityRecord", false, cl);
        Class<?> is = Class.forName("android.view.InsetsState"), src = Class.forName("android.view.InsetsSource");
        lock = Ref.f(w, "mGlobalLock").get(wms);
        placer = Ref.f(w, "mWindowPlacerLocked");
        requestTraversal = Ref.m(placer.getType(), "requestTraversal");
        defaultDisplay = Ref.m(w, "getDefaultDisplayContentLocked");
        controllerOf = Ref.m(dc, "getInsetsStateController");
        rawState = Ref.m(isc, "getRawInsetsState");
        notifyInsets = Ref.m(isc, "notifyInsetsChanged");
        focus = Ref.f(dc, "mCurrentFocus"); imeWindow = Ref.any(dc, "mImeWindow", "mInputMethodWindow") /* Android 15 and 16 */;
        attrs = Ref.f(ws, "mAttrs"); removed = Ref.f(ws, "mRemoved"); record = Ref.f(ws, "mActivityRecord");
        surface = Ref.f(ws, "mSurfaceControl");
        pkg = Ref.m(ws, "getOwningPackage"); frame = Ref.m(ws, "getFrame");
        windowingMode = Ref.m(ws, "getWindowingMode"); activityType = Ref.m(ws, "getActivityType");
        isVisible = Ref.m(ws, "isVisible"); isSecure = Ref.m(ws, "isSecureLocked");
        mainWindow = Ref.m(ar, "findMainWindow");
        adjust = Ref.m(ip, "adjustInsetsForWindow", ws, is, boolean.class);
        finishDrawing = Ref.m(ws, "finishDrawing", android.view.SurfaceControl.Transaction.class, int.class);
        pointerListener = Class.forName("android.view.WindowManagerPolicyConstants$PointerEventListener");
        addPointer = Ref.m(dc, "registerPointerEventListener", pointerListener);
        removePointer = Ref.m(dc, "unregisterPointerEventListener", pointerListener);
        component = Ref.f(ar, "mActivityComponent");
        stateCopy = is.getConstructor(is); sourceCopy = src.getConstructor(src);
        sourceSize = Ref.m(is, "sourceSize"); sourceAt = Ref.m(is, "sourceAt", int.class);
        addSource = Ref.m(is, "addSource", src); peekSource = Ref.m(is, "peekSource", int.class);
        srcType = Ref.m(src, "getType"); srcFrame = Ref.m(src, "getFrame"); srcVisible = Ref.m(src, "isVisible");
        setFrame = Ref.m(src, "setFrame", int.class, int.class, int.class, int.class);
        imeId = Ref.f(src, "ID_IME").getInt(null);
        pfEdgeEnforced = Ref.f(WindowManager.LayoutParams.class, "PRIVATE_FLAG_EDGE_TO_EDGE_ENFORCED").getInt(null);
        privateFlags = Ref.f(WindowManager.LayoutParams.class, "privateFlags");
        subtreeUi = Ref.f(WindowManager.LayoutParams.class, "subtreeSystemUiVisibility");
    }
    private final Field privateFlags, subtreeUi;

    WindowManager.LayoutParams lp(Object win) throws Exception { return (WindowManager.LayoutParams) attrs.get(win); }

    /** Full-screen, full-size window of an ordinary activity: not home, recents, split, PiP, freeform or a dialog. */
    boolean isPlainActivityWindow(Object win) throws Exception {
        WindowManager.LayoutParams lp = lp(win);
        return (lp.type == 1 || lp.type == 2) && lp.width == -1 && lp.height == -1
                && (int) windowingMode.invoke(win) == 1 && (int) activityType.invoke(win) == 1;
    }
    /** The app already lays out behind the navigation area by itself. */
    @SuppressWarnings("deprecation")
    boolean drawsBehindNav(Object win) throws Exception {
        WindowManager.LayoutParams lp = lp(win);
        return (privateFlags.getInt(lp) & pfEdgeEnforced) != 0
                || ((lp.systemUiVisibility | subtreeUi.getInt(lp)) & 0x200) != 0; // LAYOUT_HIDE_NAVIGATION
    }
    /** Copy of the visible bottom navigation source frame in display coordinates, or null. */
    Rect visibleBottomNav(Object state) throws Exception {
        for (int i = (int) sourceSize.invoke(state) - 1; i >= 0; i--) {
            Object s = sourceAt.invoke(state, i);
            if ((int) srcType.invoke(s) != NAV || !(boolean) srcVisible.invoke(s)) continue;
            Rect r = (Rect) srcFrame.invoke(s);
            if (r.width() > r.height() && r.top > 0 && !r.isEmpty()) return new Rect(r);
        }
        return null;
    }
}
