package net.codex.nativeclone;

public final class ToolboxTest {
    public static void main(String[] args) {
        assert Updates.newer("2.0.10", "2.0.9") && Updates.newer("2.1", "2.0.9") && Updates.newer("3", "2.9.9");
        assert !Updates.newer("2.0.5", "2.0.5") && !Updates.newer("2.0", "2.0.0") && !Updates.newer("2.0.4", "2.0.5") && !Updates.newer(null, "2.0.5");
        assert "2.0.4".equals(Updates.parse("{\"html_url\":\"x\",\"tag_name\": \"v2.0.4\",\"name\":\"y\"}"));
        assert Updates.parse("{\"message\":\"rate limit\"}") == null && Updates.parse("{\"tag_name\":\"v2;rm\"}") == null;

        String light = PlayFix.script("/t", "/a", true, true, false);
        assert light.contains("wipe /t;") && light.contains("com.android.vending") && !light.contains("/a");
        String full = PlayFix.script("/t", "/a", true, true, true);
        assert full.indexOf("wipe /a") > full.indexOf("pm clear") && full.indexOf("pm clear") > full.indexOf("wipe /t");
        assert !PlayFix.script("/t", "/a", false, false, false).contains("wipe /");
        assert "临时文件：已清理\nPlay 商店数据：没有清理干净".equals(PlayFix.report("tmp=ok\nplay=failed\n"));
        assert PlayFix.report("").isEmpty();
        assert full.contains("/proc/bootconfig") && !full.contains("getprop");
        try { assert Updates.read(new java.io.ByteArrayInputStream("abc".getBytes())).equals("abc"); } catch (java.io.IOException e) { throw new AssertionError(e); }
        if (args.length == 1) { System.out.print(PlayFix.LOCKED); return; }
        if (args.length > 0) System.out.print(PlayFix.script(args[0], args[1], true, false, true));
    }
}
