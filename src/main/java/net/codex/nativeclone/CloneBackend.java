package net.codex.nativeclone;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CloneBackend {
    public static final String CLONE_USER_TYPE = "android.os.usertype.profile.CLONE";
    public static final String EXTRA_OPEN_CLONE = "open_clone";
    public static final String EXTRA_CLONE_USER_ID = "clone_user_id";

    private static final String PREFS = "nativeclone_prefs";
    private static final String KEY_CLONE_ID = "clone_id";
    private static final String KEY_RECENT_SHORTCUTS = "recent_shortcuts";
    private static final Pattern USER_INFO_PATTERN = Pattern.compile("^UserInfo\\{(\\d+):");
    private static final Pattern COMPONENT_PATTERN = Pattern.compile("^[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+$");

    private CloneBackend() {
    }

    public static boolean validPackage(String pkg) {
        return pkg != null && pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
    }

    public static boolean isSystemApp(ApplicationInfo info) {
        return (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    public static String appLabel(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            return pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    public static int getCachedCloneId(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_CLONE_ID, -1);
    }

    public static void saveCachedCloneId(Context ctx, int cloneId) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_CLONE_ID, cloneId).apply();
    }

    public static String su(String command) throws Exception {
        final Process process = Su.start(new ProcessBuilder("su", "-c", command).redirectErrorStream(true));
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                try (InputStream is = process.getInputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                } catch (IOException ignored) {
                }
            }
        });
        reader.start();
        if (!process.waitFor(50L, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("Root 请求超时，请在 Root 管理器中授权后重试");
        }
        reader.join(2000L);
        String text = out.toString("UTF-8").trim();
        if (process.exitValue() == 0) {
            return text;
        }
        if (text.isEmpty()) {
            text = "命令失败（" + process.exitValue() + "）";
        }
        throw new IOException(text);
    }

    public static void verifyRoot() throws Exception {
        if (!su("id").contains("uid=0(")) {
            throw new IOException("未获得 Root，请在 Root 管理器中允许本应用");
        }
    }

    public static int findCloneUserId(Context ctx) throws Exception {
        String dump = su("dumpsys user");
        String[] blocks = dump.split("(?=UserInfo\\{)");
        int found = -1;
        for (String block : blocks) {
            Matcher m = USER_INFO_PATTERN.matcher(block);
            if (m.find() && block.contains("parentId=0") && block.contains("Type: " + CLONE_USER_TYPE)) {
                found = Integer.parseInt(m.group(1));
                break;
            }
        }
        saveCachedCloneId(ctx, found);
        return found;
    }

    public static Set<String> listClonePackages(int cloneId) throws Exception {
        HashSet<String> pkgs = new HashSet<>();
        if (cloneId < 0) {
            return pkgs;
        }
        String out = su("pm list packages --user " + cloneId);
        for (String line : out.split("\\r?\\n")) {
            if (line.startsWith("package:")) {
                String pkg = line.substring(8).trim();
                if (!pkg.isEmpty()) {
                    pkgs.add(pkg);
                }
            }
        }
        return pkgs;
    }

    /**
     * Queries all launchable (MAIN/LAUNCHER) activities installed in the clone profile
     * in a single root command. Returns a map of packageName -> componentName (pkg/activity).
     */
    public static Map<String, String> queryLaunchableComponents(int cloneId) {
        HashMap<String, String> map = new HashMap<>();
        if (cloneId < 0) {
            return map;
        }
        try {
            String out = su("cmd package query-activities --user " + cloneId
                    + " --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER");
            for (String raw : out.split("\\r?\\n")) {
                String line = raw.trim();
                if (COMPONENT_PATTERN.matcher(line).matches()) {
                    int slash = line.indexOf('/');
                    if (slash > 0) {
                        String pkg = line.substring(0, slash);
                        if (!map.containsKey(pkg)) {
                            map.put(pkg, line);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    public static int createCloneUserIfNeeded(Context ctx, int currentCloneId) throws Exception {
        if (currentCloneId >= 0) {
            return currentCloneId;
        }
        String out = su("pm create-user --profileOf 0 --user-type " + CLONE_USER_TYPE + " NativeClones");
        Matcher m = Pattern.compile("created user id (\\d+)").matcher(out);
        if (!m.find()) {
            throw new IOException(out);
        }
        int id = Integer.parseInt(m.group(1));
        saveCachedCloneId(ctx, id);
        return id;
    }

    /**
     * Fast single-shell launch of a cloned app (both third-party and auto-cloned system apps).
     * Automatically recovers if the cached clone user ID is stale.
     */
    public static void launchClonedApp(Context ctx, String pkg, int preferredCloneId) throws Exception {
        if (!validPackage(pkg)) {
            throw new IOException("无效的应用包名");
        }
        int cloneId = preferredCloneId >= 0 ? preferredCloneId : getCachedCloneId(ctx);
        boolean usedCache = cloneId >= 0;
        if (cloneId < 0) {
            cloneId = findCloneUserId(ctx);
        }
        if (cloneId < 0) {
            throw new IOException("未找到原生克隆空间，请先在管理器中克隆任意应用");
        }

        try {
            launchInCloneUser(cloneId, pkg);
        } catch (Exception firstError) {
            if (usedCache) {
                int freshId = findCloneUserId(ctx);
                if (freshId >= 0 && freshId != cloneId) {
                    launchInCloneUser(freshId, pkg);
                    cloneId = freshId;
                } else {
                    throw firstError;
                }
            } else {
                throw firstError;
            }
        }

        recordRecentShortcut(ctx, pkg);
        refreshDynamicShortcuts(ctx, cloneId, null);
    }

    private static void launchInCloneUser(int cloneId, String pkg) throws Exception {
        String script = ""
                + "am start-user -w " + cloneId + " >/dev/null 2>&1; "
                + "COMP=$(cmd package resolve-activity --user " + cloneId
                + " --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p " + pkg
                + " 2>/dev/null | tr -d '\\r' | grep -E '^[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+$' | tail -n 1); "
                + "if [ -z \"$COMP\" ]; then "
                + "  COMP=$(cmd package resolve-activity --user " + cloneId
                + " --brief -a android.intent.action.MAIN -c android.intent.category.INFO -p " + pkg
                + " 2>/dev/null | tr -d '\\r' | grep -E '^[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+$' | tail -n 1); "
                + "fi; "
                + "if [ -z \"$COMP\" ]; then "
                + "  COMP=$(cmd package resolve-activity --user " + cloneId
                + " --brief -a android.intent.action.MAIN -p " + pkg
                + " 2>/dev/null | tr -d '\\r' | grep -E '^[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+$' | tail -n 1); "
                + "fi; "
                + "if [ -z \"$COMP\" ]; then "
                + "  echo 'ERR_NO_LAUNCHER'; exit 2; "
                + "fi; "
                + "am start --user " + cloneId + " -W -n \"$COMP\"";

        String out = su(script);
        if (out.contains("ERR_NO_LAUNCHER")) {
            throw new IOException("该应用在克隆空间中没有可打开的桌面入口");
        }
        if (!out.contains("Status: ok") && !out.contains("Starting:")) {
            throw new IOException(out);
        }
    }

    public static Intent buildLaunchIntent(Context ctx, String pkg, int cloneId) {
        Intent intent = new Intent(ctx, ShortcutLaunchActivity.class);
        intent.setAction("net.codex.nativeclone.LAUNCH." + pkg);
        intent.putExtra(EXTRA_OPEN_CLONE, pkg);
        if (cloneId >= 0) {
            intent.putExtra(EXTRA_CLONE_USER_ID, cloneId);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TASK
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        return intent;
    }

    public static ShortcutInfo buildShortcutInfo(Context ctx, String pkg, int cloneId) {
        String name = appLabel(ctx, pkg);
        return new ShortcutInfo.Builder(ctx, "clone_" + pkg)
                .setShortLabel(name + " · 分身")
                .setLongLabel("打开 " + name + "（克隆空间）")
                .setIcon(buildShortcutIcon(ctx, pkg))
                .setIntent(buildLaunchIntent(ctx, pkg, cloneId))
                .build();
    }

    public static Icon buildShortcutIcon(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Drawable drawable = pm.getApplicationInfo(pkg, 0).loadIcon(pm);
            int size = 192;
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);

            // Draw the original app icon with slight margin
            int pad = 10;
            drawable.setBounds(pad, pad, size - pad, size - pad);
            drawable.draw(canvas);

            // Draw a crisp clone badge in the bottom-right corner
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            float cx = size * 0.78f;
            float cy = size * 0.78f;
            float r = size * 0.19f;

            paint.setColor(Color.WHITE);
            canvas.drawCircle(cx, cy, r + 4f, paint);

            paint.setColor(Color.rgb(34, 87, 185));
            canvas.drawCircle(cx, cy, r, paint);

            // Two small overlapping squares inside the badge representing "clone"
            paint.setColor(Color.rgb(165, 200, 255));
            canvas.drawRoundRect(new RectF(cx - r * 0.50f, cy - r * 0.50f, cx + r * 0.12f, cy + r * 0.16f), 4f, 4f, paint);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(new RectF(cx - r * 0.12f, cy - r * 0.16f, cx + r * 0.50f, cy + r * 0.50f), 4f, 4f, paint);

            return Icon.createWithBitmap(bitmap);
        } catch (Exception e) {
            return Icon.createWithResource(ctx,
                    R.drawable.icon);
        }
    }

    public static boolean requestPinShortcut(Activity activity, String pkg, int cloneId) {
        if (!validPackage(pkg)) {
            return false;
        }
        ShortcutManager sm = activity.getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            return false;
        }
        ShortcutInfo info = buildShortcutInfo(activity, pkg, cloneId);
        recordRecentShortcut(activity, pkg);
        refreshDynamicShortcuts(activity, cloneId, null);
        return sm.requestPinShortcut(info, null);
    }

    public static void disableShortcut(Context ctx, String pkg) {
        try {
            ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
            if (sm != null) {
                sm.disableShortcuts(Collections.singletonList("clone_" + pkg), "副本已删除");
            }
        } catch (Exception ignored) {
        }
        removeRecentShortcut(ctx, pkg);
    }

    public static void recordRecentShortcut(Context ctx, String pkg) {
        if (!validPackage(pkg)) {
            return;
        }
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        LinkedHashSet<String> set = new LinkedHashSet<>();
        set.add(pkg);
        String existing = sp.getString(KEY_RECENT_SHORTCUTS, "");
        if (!existing.isEmpty()) {
            for (String s : existing.split(",")) {
                if (validPackage(s)) {
                    set.add(s);
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String s : set) {
            if (count++ >= 8) {
                break;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(s);
        }
        sp.edit().putString(KEY_RECENT_SHORTCUTS, sb.toString()).apply();
    }

    private static void removeRecentShortcut(Context ctx, String pkg) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String existing = sp.getString(KEY_RECENT_SHORTCUTS, "");
        if (existing.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String s : existing.split(",")) {
            if (validPackage(s) && !s.equals(pkg)) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(s);
            }
        }
        sp.edit().putString(KEY_RECENT_SHORTCUTS, sb.toString()).apply();
    }

    /**
     * Publishes up to 4 dynamic app shortcuts on the manager icon (long-press menu),
     * so users can launch or drag cloned apps directly to the home screen even if
     * pinned shortcuts are restricted by the launcher.
     */
    public static void refreshDynamicShortcuts(Context ctx, int cloneId, List<String> fallbackPkgs) {
        try {
            ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
            if (sm == null || cloneId < 0) {
                return;
            }
            int max = Math.min(4, sm.getMaxShortcutCountPerActivity());
            if (max <= 0) {
                return;
            }
            LinkedHashSet<String> ordered = new LinkedHashSet<>();
            String existing = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_RECENT_SHORTCUTS, "");
            if (!existing.isEmpty()) {
                ordered.addAll(Arrays.asList(existing.split(",")));
            }
            if (fallbackPkgs != null) {
                ordered.addAll(fallbackPkgs);
            }

            ArrayList<ShortcutInfo> shortcuts = new ArrayList<>();
            PackageManager pm = ctx.getPackageManager();
            for (String pkg : ordered) {
                if (shortcuts.size() >= max) {
                    break;
                }
                if (!validPackage(pkg)) {
                    continue;
                }
                try {
                    pm.getApplicationInfo(pkg, 0);
                    shortcuts.add(buildShortcutInfo(ctx, pkg, cloneId));
                } catch (Exception ignored) {
                }
            }
            sm.setDynamicShortcuts(shortcuts);
        } catch (Exception ignored) {
        }
    }
}
