package net.codex.pixel.edgedual;

import java.lang.reflect.Method;

/** Keeps Xposed types out of the core, so the core depends on plain framework reflection only. */
public interface Host {
    interface After { Object after(Object self, Object[] args, Object result) throws Throwable; }
    /** Returns a Runnable that removes the hook. Throwables from {@code cb} leave the original result intact. */
    Runnable hookAfter(Method m, After cb);
    void log(String s);
}
