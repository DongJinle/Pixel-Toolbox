package net.codex.pixel.edgedual;

public final class Keys {
    public static final String PKG = "net.codex.nativeclone";
    public static final String VERSION = "2.0.2";
    /** Settings.Global: 0 off, 1 extend, 2 fill. Writable from adb as a recovery switch. */
    public static final String MODE = "pixel_edge_mode";
    public static final String EX_EXTEND = "pixel_edge_exclude_extend";
    public static final String EX_FILL = "pixel_edge_exclude_fill";
    public static final String ACTION = "net.codex.nativeclone.EDGE";
    public static final int OFF = 0, EXTEND = 1, FILL = 2;
    public static final String DEFAULT_EX = "com.google.android.GoogleCamera";
    private Keys() {}
}
