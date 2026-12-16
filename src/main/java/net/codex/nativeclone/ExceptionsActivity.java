package net.codex.nativeclone;

import net.codex.pixel.edgedual.Keys;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Per-app exceptions for the current mode. Changes are saved at once. */
public final class ExceptionsActivity extends Activity {
    private static final class App { String pkg, name; ApplicationInfo info; Drawable icon; }
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<App> all = new ArrayList<>(), list = new ArrayList<>();
    private Set<String> chosen; private int mode; private Adapter adapter; private Ui.Cookie busy; private TextView empty;
    private String query = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); Ui.bars(this);
        mode = Client.mode(this);
        if (mode == Keys.OFF) { finish(); return; }
        chosen = Client.exceptions(this, mode);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageDrawable(Ui.icon(this, R.drawable.ic_back, "on_surface_variant"));
        back.setScaleType(ImageView.ScaleType.CENTER); back.setContentDescription("返回");
        back.setBackground(Ui.shape(this, Ui.color(this, "surface_container_highest"), 24, 24, 24, 24));
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams bp = lp(16, 8, 0, 16); bp.width = bp.height = dp(48); root.addView(back, bp);
        TextView h = Ui.text(this, "应用例外", "display-small-emphasized", 32, "on_surface");
        h.setAccessibilityHeading(true); root.addView(h, lp(24, 0, 24, 4));
        root.addView(Ui.text(this, mode == Keys.EXTEND ? "打开开关的应用不做底部延伸，改用取色填充。" : "打开开关的应用不填色，保持系统原样。",
                "body-medium", 14, "on_surface_variant"), lp(24, 0, 24, 16));

        EditText s = new EditText(this);
        s.setHint("搜索应用"); s.setSingleLine(true); s.setTextSize(16);
        s.setTextColor(Ui.color(this, "on_surface")); s.setHintTextColor(Ui.color(this, "on_surface_variant"));
        s.setBackground(Ui.card(this)); s.setPadding(dp(20), 0, dp(20), 0); s.setCompoundDrawablePadding(dp(12));
        s.setCompoundDrawablesRelativeWithIntrinsicBounds(Ui.icon(this, R.drawable.ic_search, "on_surface_variant"), null, null, null);
        s.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        s.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int i, int j, int k) { }
            @Override public void onTextChanged(CharSequence c, int i, int j, int k) { }
            @Override public void afterTextChanged(Editable e) { query = e.toString().trim().toLowerCase(); filter(); }
        });
        LinearLayout.LayoutParams sp = lp(16, 0, 16, 12); sp.height = dp(56); root.addView(s, sp);

        FrameLayout f = new FrameLayout(this);
        ListView lv = new ListView(this);
        lv.setDivider(null); lv.setSelector(android.R.color.transparent); lv.setClipToPadding(false);
        lv.setVerticalScrollBarEnabled(false); lv.setItemsCanFocus(true);
        lv.setAdapter(adapter = new Adapter()); f.addView(lv);
        busy = new Ui.Cookie(this);
        f.addView(busy, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        busy.set(0, "primary", "on_primary");
        empty = Ui.text(this, "没有找到应用", "body-large", 16, "on_surface_variant");
        empty.setVisibility(View.GONE); empty.setPadding(0, dp(32), 0, 0);
        f.addView(empty, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL));
        root.addView(f, new LinearLayout.LayoutParams(-1, 0, 1));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(i.left, i.top, i.right, 0); lv.setPadding(dp(16), 0, dp(16), i.bottom + dp(16));
            return WindowInsets.CONSUMED;
        });
        setContentView(root);
        root.setFocusableInTouchMode(true); root.requestFocus();
        io.execute(this::load);
    }
    @Override protected void onDestroy() { super.onDestroy(); io.shutdownNow(); }

    private void load() {
        PackageManager pm = getPackageManager(); Map<String, App> m = new HashMap<>();
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) add(m, pm, r.activityInfo.applicationInfo);
        for (ResolveInfo r : pm.queryIntentServices(new Intent("android.view.InputMethod"), 0)) add(m, pm, r.serviceInfo.applicationInfo);
        for (String p : chosen) if (!m.containsKey(p)) { App a = new App(); a.pkg = a.name = p; m.put(p, a); }
        List<App> out = new ArrayList<>(m.values()); Collator c = Collator.getInstance();
        Set<String> first = new java.util.HashSet<>(chosen);
        out.sort((x, y) -> {
            boolean i = first.contains(x.pkg), j = first.contains(y.pkg);
            return i != j ? (i ? -1 : 1) : c.compare(x.name, y.name);
        });
        runOnUiThread(() -> { all.addAll(out); busy.setVisibility(View.GONE); filter(); });
    }
    private static void add(Map<String, App> m, PackageManager pm, ApplicationInfo i) {
        if (m.containsKey(i.packageName)) return;
        App a = new App(); a.pkg = i.packageName; a.info = i; a.name = String.valueOf(i.loadLabel(pm)); m.put(a.pkg, a);
    }
    private void filter() {
        list.clear();
        for (App a : all) if (a.name.toLowerCase().contains(query) || a.pkg.contains(query)) list.add(a);
        empty.setVisibility(!all.isEmpty() && list.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }
    private void toggle(App a, Row r) {
        boolean on = !chosen.contains(a.pkg);
        if (on) chosen.add(a.pkg); else chosen.remove(a.pkg);
        r.sw.set(on, true);
        r.performHapticFeedback(on ? HapticFeedbackConstants.TOGGLE_ON : HapticFeedbackConstants.TOGGLE_OFF);
        Client.send(this, new Intent().putExtra(Client.key(mode), String.join(",", chosen)), null);
    }

    private final class Row extends LinearLayout {
        final ImageView icon; final TextView name, pkg; final Ui.Toggle sw; App app;
        Row() {
            super(ExceptionsActivity.this);
            setGravity(Gravity.CENTER_VERTICAL); setMinimumHeight(dp(72)); setPadding(dp(16), dp(10), dp(16), dp(10));
            icon = new ImageView(getContext()); addView(icon, new LayoutParams(dp(40), dp(40)));
            LinearLayout t = new LinearLayout(getContext()); t.setOrientation(VERTICAL);
            name = Ui.text(getContext(), "", "title-medium", 16, "on_surface");
            pkg = Ui.text(getContext(), "", "body-small", 12, "on_surface_variant");
            for (TextView v : new TextView[]{name, pkg}) { v.setSingleLine(true); v.setEllipsize(TextUtils.TruncateAt.END); t.addView(v); }
            LayoutParams w = new LayoutParams(0, -2, 1); w.setMargins(dp(16), 0, dp(12), 0);
            addView(t, w); addView(sw = new Ui.Toggle(getContext()));
            setOnClickListener(v -> toggle(app, this));
        }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(i);
            i.setClassName("android.widget.Switch"); i.setCheckable(true); i.setChecked(app != null && chosen.contains(app.pkg));
        }
    }
    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return list.size(); }
        @Override public Object getItem(int i) { return list.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup g) {
            FrameLayout box; Row r;
            if (v == null) { box = new FrameLayout(ExceptionsActivity.this); r = new Row(); box.addView(r); box.setPadding(0, 0, 0, dp(2)); }
            else { box = (FrameLayout) v; r = (Row) box.getChildAt(0); }
            App a = list.get(i); r.app = a;
            r.name.setText(a.name); r.pkg.setText(a.pkg); r.pkg.setVisibility(a.name.equals(a.pkg) ? View.GONE : View.VISIBLE);
            r.sw.set(chosen.contains(a.pkg), false);
            r.setBackground(Ui.segment(ExceptionsActivity.this, i == 0, i == list.size() - 1));
            r.icon.setImageDrawable(a.icon);
            if (a.icon == null && a.info != null && !io.isShutdown()) io.execute(() -> {
                Drawable d = a.info.loadIcon(getPackageManager());
                runOnUiThread(() -> { a.icon = d; if (r.app == a) r.icon.setImageDrawable(d); });
            });
            return box;
        }
    }
    private LinearLayout.LayoutParams lp(int l, int t, int r, int b) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(dp(l), dp(t), dp(r), dp(b)); return p; }
    private int dp(float v) { return Ui.dp(this, v); }
}
