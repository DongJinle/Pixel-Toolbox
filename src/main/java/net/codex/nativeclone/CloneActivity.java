package net.codex.nativeclone;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

public class CloneActivity extends ListPage {
    private static final int CLONED = 0, SYSTEM = 1, AVAILABLE = 2;
    private static final String[] TABS = {"已有副本", "系统副本", "可克隆"};
    private final Ui.Segment[] tabs = new Ui.Segment[3];
    private ImageView refresh; private LinearLayout option; private android.widget.TextView optionText; private Ui.Toggle toggle;
    private int cloneId = -1, tab = CLONED;
    private boolean allSystem, systemInAvailable, ready, busy;
    private String open;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        refresh = round(R.drawable.ic_reset, "刷新", this::refresh);
        build("应用双开", "账号和数据独立，桌面图标直达启动", refresh);
        LinearLayout group = new LinearLayout(this);
        for (int i = 0; i < 3; i++) {
            int n = i;
            tabs[i] = new Ui.Segment(this, TABS[i], i == 0, i == 2);
            tabs[i].setOnClickListener(v -> select(n));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            if (i > 0) p.leftMargin = dp(2);
            group.addView(tabs[i], p);
            tabs[i].set(i == tab, false);
        }
        header.addView(group, lp(0, 0, 0, 12));
        addSearch();
        option = new LinearLayout(this) {
            @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(i);
                i.setClassName("android.widget.Switch"); i.setCheckable(true); i.setChecked(optionOn());
            }
        };
        option.setGravity(android.view.Gravity.CENTER_VERTICAL); option.setPadding(dp(20), dp(12), dp(16), dp(12));
        option.setBackground(Ui.segment(this, true, true));
        optionText = Ui.text(this, "", "title-medium", 16, "on_surface");
        option.addView(optionText, new LinearLayout.LayoutParams(0, -2, 1)); option.addView(toggle = new Ui.Toggle(this));
        option.setOnClickListener(v -> {
            if (tab == SYSTEM) allSystem = !allSystem; else systemInAvailable = !systemInAvailable;
            v.performHapticFeedback(optionOn() ? HapticFeedbackConstants.TOGGLE_ON : HapticFeedbackConstants.TOGGLE_OFF);
            toggle.set(optionOn(), true); filter(); enter();
        });
        option.setVisibility(View.GONE); header.addView(option, lp(0, 0, 0, 12));
        if (b == null && getIntent().getBooleanExtra("add", false)) select(AVAILABLE);
        refresh();
    }
    private boolean optionOn() { return tab == SYSTEM ? allSystem : systemInAvailable; }
    private void select(int n) {
        if (n == tab) return;
        tab = n; open = null;
        tabs[n].performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK);
        for (int i = 0; i < 3; i++) if (tabs[i].isSelected() != (i == n)) tabs[i].set(i == n, true);
        option.setVisibility(n == CLONED ? View.GONE : View.VISIBLE);
        optionText.setText(n == SYSTEM ? "显示无桌面入口的系统组件" : "显示系统应用");
        toggle.set(optionOn(), false);
        filter(); enter();
    }
    @Override boolean accepts(Item i) {
        if (tab == CLONED) return i.cloned && (!i.system || i.launchable);
        if (tab == SYSTEM) return i.cloned && i.system && (allSystem || i.launchable);
        return !i.system || systemInAvailable;
    }
    @Override String emptyText() {
        if (!ready) return busy ? "" : "请先连接 Root，再点右上角刷新";
        return tab == CLONED && cloneId < 0 ? "还没有克隆空间，到“可克隆”里选一个应用" : "没有匹配的应用";
    }
    @Override void bind(Row r, Item i) {
        String p = i.info.packageName;
        r.pkg.setText((!i.cloned ? i.system ? "系统应用 · " : "" : !i.launchable ? "无桌面入口 · " : i.system ? "系统自带 · " : tab == AVAILABLE ? "已克隆 · " : "") + p);
        if (!i.cloned) r.button("克隆", "primary", "on_primary", () -> { if (!busy) cloneApp(p); });
        else if (i.launchable) {
            r.button("打开", "primary", "on_primary", () -> { if (!busy) launch(p); });
            r.action("桌面图标", false, () -> { if (!busy) pin(p); });
        }
        if (i.cloned && !i.system) r.action("删除副本", true, () -> { if (!busy) remove(p); });
        boolean more = r.panel.getChildCount() > 0;
        r.chevron.setVisibility(more ? View.VISIBLE : View.GONE); r.setClickable(more);
        r.open(more && p.equals(open), false);
    }
    @Override void click(Row r, Item i) {
        boolean on = !i.info.packageName.equals(open);
        android.view.ViewGroup l = (android.view.ViewGroup) r.getParent().getParent();
        if (open != null) for (int k = 0; k < l.getChildCount(); k++) {
            View v = l.getChildAt(k) instanceof android.widget.FrameLayout ? ((android.widget.FrameLayout) l.getChildAt(k)).getChildAt(0) : null;
            if (v instanceof Row && v != r && ((Row) v).item.info.packageName.equals(open)) ((Row) v).open(false, true);
        }
        open = on ? i.info.packageName : null;
        r.open(on, true);
    }

    private void refresh() {
        if (busy) return;
        busy = true; ready = false;
        status(0, "正在检查", "正在读取 Root 和克隆空间");
        boolean first = all.isEmpty();
        worker.execute(() -> {
            try {
                CloneBackend.verifyRoot();
                int id = CloneBackend.findCloneUserId(getApplicationContext());
                Set<String> cloned = CloneBackend.listClonePackages(id);
                Map<String, String> launchables = CloneBackend.queryLaunchableComponents(id);
                PackageManager pm = getPackageManager();
                List<Item> loaded = new ArrayList<>();
                for (ApplicationInfo a : pm.getInstalledApplications(0)) {
                    if (a.packageName.equals(getPackageName())) continue;
                    loaded.add(new Item(a, a.loadLabel(pm).toString(), CloneBackend.isSystemApp(a), cloned.contains(a.packageName),
                            launchables.containsKey(a.packageName) || pm.getLaunchIntentForPackage(a.packageName) != null));
                }
                loaded.sort((a, b) -> a.system != b.system ? (a.system ? 1 : -1) : a.label.compareToIgnoreCase(b.label));
                // Dynamic shortcuts: user clones first, then launchable system clones.
                ArrayList<String> quick = new ArrayList<>();
                for (Item i : loaded) if (i.cloned && i.launchable) quick.add(i.info.packageName);
                CloneBackend.refreshDynamicShortcuts(getApplicationContext(), id, quick);
                runOnUiThread(() -> {
                    cloneId = id; all.clear(); all.addAll(loaded); busy = false; ready = true;
                    summary(); filter(); if (first) enter();
                });
            } catch (Exception e) {
                runOnUiThread(() -> { busy = false; status(2, "连接失败", String.valueOf(e.getMessage())); filter(); });
            }
        });
    }
    private void summary() {
        int user = 0, system = 0;
        for (Item i : all) if (i.cloned) { if (!i.system) user++; else if (i.launchable) system++; }
        status(1, "Root 已连接", cloneId < 0 ? "还没有克隆空间" : "克隆空间 " + cloneId + " · " + user + " 个用户副本 · " + system + " 个系统副本");
    }
    private void task(String head, String name, boolean reload, Callable<String> job) {
        if (!ready || busy) return;
        busy = true; status(0, head, name);
        worker.execute(() -> {
            try {
                String result = job.call();
                runOnUiThread(() -> { busy = false; toast(result); if (reload) refresh(); else summary(); });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    busy = false; summary();
                    Ui.ask(this, R.drawable.ic_alert, true, "操作失败", String.valueOf(e.getMessage()), null, "知道了", null);
                    if (reload) refresh();
                });
            }
        });
    }
    private void toast(String s) { Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show(); }

    private void cloneApp(String pkg) {
        if (!CloneBackend.validPackage(pkg)) return;
        String name = CloneBackend.appLabel(this, pkg);
        Ui.ask(this, R.drawable.ic_apps, false, "克隆 " + name + "？", "创建独立的账号和应用数据，共享系统支持的主空间媒体。原应用数据不会复制。"
                + (cloneId < 0 ? "\n\n将创建原生 CLONE 空间。" : ""), "取消", "克隆", () -> task("正在克隆", name, true, () -> {
            int id = CloneBackend.createCloneUserIfNeeded(getApplicationContext(), cloneId);
            cloneId = id;
            String started = CloneBackend.su("am start-user -w " + id);
            if (!started.contains("Success")) throw new IOException(started);
            String installed = CloneBackend.su("cmd package install-existing --user " + id + " " + pkg);
            if (!installed.contains("installed for user")) throw new IOException(installed);
            return name + " 副本已创建";
        }));
    }
    private void launch(String pkg) {
        if (!CloneBackend.validPackage(pkg) || cloneId < 0) return;
        String name = CloneBackend.appLabel(this, pkg);
        task("正在打开", name, false, () -> { CloneBackend.launchClonedApp(getApplicationContext(), pkg, cloneId); return "已打开 " + name + " 副本"; });
    }
    private void pin(String pkg) {
        if (!ready || !CloneBackend.validPackage(pkg)) return;
        if (CloneBackend.requestPinShortcut(this, pkg, cloneId)) toast("已请求添加桌面快捷方式");
        else Ui.ask(this, R.drawable.ic_alert, false, "桌面不支持直接固定", "可以用下面两种方式添加：\n\n1. 长按桌面上的“Pixel 工具箱”图标，将常用副本拖到桌面。\n2. 在桌面小部件或快捷方式中选择“克隆应用快捷方式”。", null, "知道了", null);
    }
    private void remove(String pkg) {
        if (!CloneBackend.validPackage(pkg) || cloneId <= 0) return;
        String name = CloneBackend.appLabel(this, pkg);
        Ui.ask(this, R.drawable.ic_alert, true, "删除 " + name + " 副本？", "副本的账号、聊天记录和私有数据会被删除。原应用保留。此操作无法撤销。", "取消", "删除副本", () -> task("正在删除副本", name, true, () -> {
            if (cloneId <= 0) throw new IOException("无有效克隆空间，已停止");
            String out = CloneBackend.su("pm uninstall --user " + cloneId + " " + pkg);
            if (!out.contains("Success")) throw new IOException(out);
            CloneBackend.disableShortcut(getApplicationContext(), pkg);
            return "已删除 " + name + " 副本，原应用保留";
        }));
    }
}
