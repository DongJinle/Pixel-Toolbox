package net.codex.pixel.edgedual;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;

/** Runs in system_server only ("system framework" scope). */
public final class Entry implements IXposedHookLoadPackage, Host {
    private static final String TAG = "PixelEdge ";
    /** Consecutive starts that did not survive; see Core for the matching reset. */
    public static final File GUARD = new File("/data/system/pixel_edge_guard");
    public static final File KILL = new File("/data/system/pixel_edge_disable");
    private static boolean started;

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!"android".equals(lp.packageName) || started || android.os.Build.VERSION.SDK_INT < 35) return;
        if (android.os.Process.myUid() != 1000) return;
        started = true;
        try {
            if (KILL.exists()) { log("kill file present, not loading"); return; }
            int n = 0;
            try { n = Integer.parseInt(new String(Files.readAllBytes(GUARD.toPath())).trim()); } catch (Throwable ignored) {}
            boolean tripped = n >= 2;
            try { Files.write(GUARD.toPath(), String.valueOf(n + 1).getBytes()); } catch (Throwable t) { log("guard " + t); }
            log("loading " + Keys.VERSION + " in " + lp.processName + " guard=" + n + (tripped ? " TRIPPED" : ""));
            Boot.start(this, lp.classLoader, tripped);
        } catch (Throwable t) { log("start failed " + t); }
    }
    @Override public Runnable hookAfter(Method m, After cb) {
        XC_MethodHook.Unhook u = XposedBridge.hookMethod(m, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable()) return;
                try {
                    Object r = cb.after(p.thisObject, p.args, p.getResult());
                    if (r != p.getResult()) p.setResult(r);
                } catch (Throwable ignored) { }
            }
        });
        return u::unhook;
    }
    @Override public void log(String s) { XposedBridge.log(TAG + s); }
}
