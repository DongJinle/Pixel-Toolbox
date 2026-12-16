package net.codex.nativeclone;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutManager;
import android.os.Bundle;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** ACTION_CREATE_SHORTCUT picker: lets launchers and automation apps create a shortcut to any cloned app. */
public class CreateShortcutActivity extends ListPage {
    private int cloneId = -1; private boolean loaded;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        build("选择克隆应用", "点一下即可创建快捷方式", null);
        addSearch();
        status(0, "正在读取", "正在读取克隆空间");
        worker.execute(() -> {
            try {
                CloneBackend.verifyRoot();
                int id = CloneBackend.findCloneUserId(getApplicationContext());
                if (id < 0) throw new Exception("未找到原生克隆空间");
                Set<String> cloned = CloneBackend.listClonePackages(id);
                Map<String, String> launchable = CloneBackend.queryLaunchableComponents(id);
                PackageManager pm = getPackageManager();
                List<Item> items = new ArrayList<>();
                for (ApplicationInfo a : pm.getInstalledApplications(0)) {
                    if (a.packageName.equals(getPackageName()) || !cloned.contains(a.packageName)) continue;
                    boolean system = CloneBackend.isSystemApp(a), entry = launchable.containsKey(a.packageName) || pm.getLaunchIntentForPackage(a.packageName) != null;
                    if (!system || entry) items.add(new Item(a, a.loadLabel(pm).toString(), system, true, entry));
                }
                items.sort((x, y) -> x.system != y.system ? (x.system ? 1 : -1) : x.label.compareToIgnoreCase(y.label));
                runOnUiThread(() -> {
                    cloneId = id; loaded = true; all.addAll(items);
                    status(1, "克隆空间 " + id, "共 " + items.size() + " 个可创建快捷方式的应用"); filter(); enter();
                });
            } catch (Exception e) { runOnUiThread(() -> status(2, "加载失败", String.valueOf(e.getMessage()))); }
        });
    }
    @Override boolean accepts(Item i) { return true; }
    @Override String emptyText() { return loaded ? "没有匹配的克隆应用" : ""; }
    @Override void bind(Row r, Item i) { r.pkg.setText((i.system ? "系统副本 · " : "用户副本 · ") + i.info.packageName); r.open(false, false); }
    @Override void click(Row r, Item i) {
        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (sm == null) { Toast.makeText(this, "当前系统不支持创建快捷方式", Toast.LENGTH_SHORT).show(); finish(); return; }
        String pkg = i.info.packageName;
        setResult(RESULT_OK, sm.createShortcutResultIntent(CloneBackend.buildShortcutInfo(this, pkg, cloneId)));
        CloneBackend.recordRecentShortcut(this, pkg);
        CloneBackend.refreshDynamicShortcuts(this, cloneId, null);
        finish();
    }
}
