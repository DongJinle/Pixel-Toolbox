package net.codex.pixel.edgedual.core;

import android.content.ContentResolver;
import android.provider.Settings;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import net.codex.pixel.edgedual.Keys;

final class Config {
    final int mode; final Set<String> exExtend, exFill;
    Config(int mode, Set<String> a, Set<String> b) { this.mode = mode; exExtend = a; exFill = b; }
    static Config read(ContentResolver r) {
        int m = Settings.Global.getInt(r, Keys.MODE, Keys.OFF);
        return new Config(m == Keys.EXTEND || m == Keys.FILL ? m : Keys.OFF, set(r, Keys.EX_EXTEND), set(r, Keys.EX_FILL));
    }
    private static Set<String> set(ContentResolver r, String key) {
        String v = Settings.Global.getString(r, key);
        return new HashSet<>(Arrays.asList((v == null ? Keys.DEFAULT_EX : v).split("[,\\s]+")));
    }
}
