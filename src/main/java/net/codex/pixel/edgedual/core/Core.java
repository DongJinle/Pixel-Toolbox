package net.codex.pixel.edgedual.core;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.provider.Settings;
import net.codex.pixel.edgedual.Entry;
import net.codex.pixel.edgedual.Host;
import net.codex.pixel.edgedual.Keys;

public final class Core {
    private Host host; private Context ctx; private Wm wm; private Fill fill; private Runnable unhook, unhookDraw;
    private HandlerThread thread; private Handler h; private volatile Config cfg = new Config(0, new java.util.HashSet<>(), new java.util.HashSet<>());
    private volatile boolean stopped, tripped; private volatile String error;
    private ContentObserver observer; private BroadcastReceiver screen, command;

    public void start(Host host, ClassLoader cl, boolean tripped) {
        this.host = host; this.tripped = tripped;
        thread = new HandlerThread("PixelEdge"); thread.start(); h = new Handler(thread.getLooper());
        h.post(new Runnable() { @Override public void run() {
            if (stopped) return;
            if (!"1".equals(prop("sys.boot_completed"))) { h.postDelayed(this, 1000); return; }
            try { init(cl); } catch (Throwable t) { error = t.toString(); host.log("init " + android.util.Log.getStackTraceString(t)); h.postDelayed(() -> Entry.GUARD.delete(), 45000); }
        } });
    }
    private static String prop(String k) {
        try { return (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, k); } catch (Throwable t) { return ""; }
    }
    private void init(ClassLoader cl) throws Exception {
        Object at = Class.forName("android.app.ActivityThread").getMethod("currentActivityThread").invoke(null);
        ctx = (Context) at.getClass().getMethod("getSystemContext").invoke(at);
        ContentResolver r = ctx.getContentResolver();
        if (tripped) { Settings.Global.putInt(r, Keys.MODE, Keys.OFF); host.log("crash guard tripped: mode forced off"); }
        registerCommands();
        observer = new ContentObserver(h) { @Override public void onChange(boolean self) { apply(); } };
        for (String k : new String[]{Keys.MODE, Keys.EX_EXTEND, Keys.EX_FILL})
            r.registerContentObserver(Settings.Global.getUriFor(k), false, observer);
        wm = new Wm(cl);
        // Without a way to sample colours, "extend" must still work.
        try { fill = new Fill(wm, host, h); } catch (Throwable t) { host.log("fill unavailable " + android.util.Log.getStackTraceString(t)); }
        unhook = host.hookAfter(wm.adjust, (self, a, res) -> {
            Config c = cfg;
            return c.mode == Keys.EXTEND ? Extend.adjust(wm, c, a[0], res) : res;
        });
        if (fill != null) unhookDraw = host.hookAfter(wm.finishDrawing, (self, a, res) -> { fill.onDrawn(self); return res; });
        screen = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { if (fill != null) fill.screen(Intent.ACTION_SCREEN_ON.equals(i.getAction())); } };
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON); f.addAction(Intent.ACTION_SCREEN_OFF);
        ctx.registerReceiver(screen, f, null, h);
        if (fill != null) fill.screen(ctx.getSystemService(PowerManager.class).isInteractive());
        apply();
        h.postDelayed(() -> Entry.GUARD.delete(), 45000);
        host.log("ready");
    }
    private void apply() {
        if (wm == null || stopped) return;
        Config c = Config.read(ctx.getContentResolver()), old = cfg;
        cfg = c;
        try {
            if (fill != null) fill.configure(c);
            if (c.mode == Keys.EXTEND || old.mode == Keys.EXTEND) redispatch();
            host.log("mode=" + c.mode + " exExtend=" + c.exExtend + " exFill=" + c.exFill);
        } catch (Throwable t) { host.log("apply " + t); }
    }
    /** Pushes freshly computed insets to every window, so switching needs no app restart. */
    private void redispatch() throws Exception {
        synchronized (wm.lock) {
            wm.notifyInsets.invoke(wm.controllerOf.invoke(wm.defaultDisplay.invoke(wm.wms)));
            wm.requestTraversal.invoke(wm.placer.get(wm.wms));
        }
    }
    /** Settings UI channel. Only the module's own app is accepted; replies with live status. */
    private void registerCommands() {
        command = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
            if (!Keys.PKG.equals(getSentFromPackage())) return;
            ContentResolver r = c.getContentResolver();
            if (i.hasExtra(Keys.MODE)) Settings.Global.putInt(r, Keys.MODE, i.getIntExtra(Keys.MODE, 0));
            for (String k : new String[]{Keys.EX_EXTEND, Keys.EX_FILL})
                if (i.hasExtra(k)) Settings.Global.putString(r, k, i.getStringExtra(k));
            if (isOrderedBroadcast()) { setResultCode(error == null ? 1 : 2); setResultData(error != null ? error : Keys.VERSION + (tripped ? " · 熔断保护已触发" : "") + (wm != null && fill == null ? Keys.NO_FILL : "")); }
        } };
        ctx.registerReceiver(command, new IntentFilter(Keys.ACTION), null, h, Context.RECEIVER_EXPORTED);
    }
    public void stop() throws Exception {
        stopped = true;
        if (unhook != null) unhook.run();
        if (unhookDraw != null) unhookDraw.run();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        h.post(() -> {
            try {
                if (fill != null) { fill.screen(false); fill.clear(); }
                if (observer != null) ctx.getContentResolver().unregisterContentObserver(observer);
                if (screen != null) ctx.unregisterReceiver(screen);
                if (command != null) ctx.unregisterReceiver(command);
                if (wm != null && cfg.mode == Keys.EXTEND) redispatch();
            } catch (Throwable t) { host.log("stop " + t); }
            done.countDown(); thread.quitSafely();
        });
        done.await(3, java.util.concurrent.TimeUnit.SECONDS);
    }
}
