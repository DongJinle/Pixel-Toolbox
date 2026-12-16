package net.codex.nativeclone;

import net.codex.pixel.edgedual.Keys;

import android.app.BroadcastOptions;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

/** Talks to the hook in system_server. Needs neither root nor a special permission. */
final class Client {
    interface Reply { void on(int code, String data); }
    static void send(Context c, Intent i, Reply r) {
        if (android.os.Build.VERSION.SDK_INT < 35) { if (r != null) r.on(0, null); return; }
        i.setAction(Keys.ACTION).setPackage("android");
        c.sendOrderedBroadcast(i, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle(), new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent y) { if (r != null) r.on(getResultCode(), getResultData()); }
        }, null, 0, null, null);
    }
    static int mode(Context c) { return Settings.Global.getInt(c.getContentResolver(), Keys.MODE, Keys.OFF); }
    static String key(int mode) { return mode == Keys.EXTEND ? Keys.EX_EXTEND : Keys.EX_FILL; }
    static Set<String> exceptions(Context c, int mode) {
        String v = Settings.Global.getString(c.getContentResolver(), key(mode));
        Set<String> s = new TreeSet<>(Arrays.asList((v == null ? Keys.DEFAULT_EX : v).split("[,\\s]+")));
        s.remove(""); return s;
    }
}
