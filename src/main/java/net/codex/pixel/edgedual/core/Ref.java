package net.codex.pixel.edgedual.core;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Minimal reflection lookup, resolved once at start so a firmware mismatch fails before hooking. */
final class Ref {
    static Field f(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass())
            try { Field f = k.getDeclaredField(name); f.setAccessible(true); return f; } catch (NoSuchFieldException ignored) {}
        throw new NoSuchFieldException(c.getName() + "." + name);
    }
    static Method m(Class<?> c, String name, Class<?>... a) throws NoSuchMethodException {
        for (Class<?> k = c; k != null; k = k.getSuperclass())
            try { Method m = k.getDeclaredMethod(name, a); m.setAccessible(true); return m; } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(c.getName() + "." + name);
    }
}
