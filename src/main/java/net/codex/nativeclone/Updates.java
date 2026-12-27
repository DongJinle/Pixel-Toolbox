package net.codex.nativeclone;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Asks GitHub for the latest release. Sends nothing about the user or the phone. */
final class Updates {
    private static final Pattern TAG = Pattern.compile("\"tag_name\"\\s*:\\s*\"v?([0-9]+(?:\\.[0-9]+){0,3})\"");
    private Updates() {}

    static String latest(String repo) throws IOException {
        if (!repo.startsWith("https://github.com/")) throw new IOException("no repo");
        HttpURLConnection c = (HttpURLConnection) new URL(repo.replace("https://github.com/", "https://api.github.com/repos/") + "/releases/latest").openConnection();
        try {
            c.setConnectTimeout(8000); c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", "Pixel-Toolbox"); // the default names the phone model
            c.setRequestProperty("Accept", "application/vnd.github+json");
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            String v = parse(read(c.getInputStream()));
            if (v == null) throw new IOException("no version");
            return v;
        } finally { c.disconnect(); }
    }
    /** InputStream.readNBytes(int) only exists from Android 13. */
    static String read(java.io.InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; out.size() < 1 << 20 && (n = in.read(b)) > 0; ) out.write(b, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
    static String parse(String json) { Matcher m = TAG.matcher(json); return m.find() ? m.group(1) : null; }
    static boolean newer(String offered, String mine) {
        if (offered == null) return false;
        String[] a = offered.split("\\."), b = mine.split("\\.");
        try {
            for (int i = 0; i < Math.max(a.length, b.length); i++) {
                int d = (i < a.length ? Integer.parseInt(a[i]) : 0) - (i < b.length ? Integer.parseInt(b[i].replaceAll("[^0-9].*", "")) : 0);
                if (d != 0) return d > 0;
            }
        } catch (NumberFormatException e) { return false; }
        return false;
    }
}
