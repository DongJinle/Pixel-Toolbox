package net.codex.nativeclone;

/** Experimental: removes what a temporary root leaves behind. Whether that changes the Play certification is not known. */
final class PlayFix {
    private PlayFix() {}
    static final String TMP = "/data/local/tmp", ROOT = "/data/adb";

    /**
     * True only when the kernel itself was started with a locked, untouched boot chain. The property of the same name
     * is not used: modules on permanently rooted phones change it. Unreadable counts as not locked.
     */
    static final String LOCKED = "/system/bin/cat /proc/bootconfig /proc/cmdline 2>/dev/null | "
            + "/system/bin/grep -qE '(^|[[:space:]])androidboot[.]verifiedbootstate[[:space:]]*=[[:space:]]*\"?green\"?([[:space:]]|$)'";

    /**
     * One script for one root shell: with {@code root} the root manager loses its own files, so that step comes last.
     * Only the named folders are emptied; links are not followed and other mounted file systems are left alone. A folder
     * with something of the same file system mounted into it is refused, because find cannot tell that apart.
     */
    static String script(String tmp, String adb, boolean cleanTmp, boolean clearPlay, boolean root) {
        StringBuilder s = new StringBuilder("wipe() { [ -L \"$1\" ] && return 1; [ -d \"$1\" ] || return 0; "
                + "while read -r a b c d m e; do case \"$m\" in \"$1\"/*) [ \"$(/system/bin/stat -c %d \"$m\")\" = \"$(/system/bin/stat -c %d \"$1\")\" ] && return 1;; esac; done < /proc/self/mountinfo; "
                + "/system/bin/find \"$1\" -xdev -mindepth 1 -delete >/dev/null 2>&1; [ -z \"$(/system/bin/ls -A \"$1\")\" ]; }\n");
        if (cleanTmp) s.append("if wipe ").append(tmp).append("; then echo tmp=ok; else echo tmp=failed; fi\n");
        if (clearPlay) s.append("if /system/bin/pm clear --user 0 com.android.vending | /system/bin/grep -q Success; then echo play=ok; else echo play=failed; fi\n");
        if (root) s.append("if ! ").append(LOCKED).append("; then echo root=refused; ")
                .append("elif wipe ").append(adb).append("; then echo root=ok; else echo root=failed; fi\n");
        return s.append("exit 0").toString();
    }

    static String report(String out) {
        StringBuilder s = new StringBuilder();
        for (String line : out.split("\\s+")) {
            String[] p = line.split("=", 2);
            if (p.length < 2) continue;
            String name = switch (p[0]) { case "tmp" -> "临时文件"; case "play" -> "Play 商店数据"; case "root" -> "Root 环境"; default -> null; };
            if (name == null) continue;
            if (s.length() > 0) s.append('\n');
            s.append(name).append(switch (p[1]) { case "ok" -> "：已清理"; case "refused" -> "：Bootloader 没有锁定，未清理"; default -> "：没有清理干净"; });
        }
        return s.toString();
    }
}
