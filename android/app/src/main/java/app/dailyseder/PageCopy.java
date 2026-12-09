package app.dailyseder;

import android.content.Context;
import android.net.Uri;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The app's own copy of the Daily Seder page and its scripts (never your seder itself).
 * The screen opens from this copy at once, instead of waiting for the website each time;
 * a fresh copy is fetched in the background and used the next time the app opens.
 * Your seder (ticks, items) still always comes from the server.
 */
final class PageCopy {
    private PageCopy() { }

    private static final Set<String> used = Collections.synchronizedSet(new LinkedHashSet<>());
    private static volatile boolean skip;     // load from the website this time (copy looked broken)
    private static volatile boolean saving;

    private static File dir(Context c) { return new File(c.getFilesDir(), "page"); }

    /** Only the page itself and the website's own scripts; never the server, sign-in or anything with a query. */
    private static String name(Uri u) {
        if (!"https".equals(u.getScheme()) || !MainActivity.HOST.equals(u.getHost())) return null;
        if (u.getQuery() != null || u.getFragment() != null) return null;
        String p = u.getPath() == null ? "/" : u.getPath();
        if (p.equals("/") || p.isEmpty()) return "index.html";
        if (p.matches("/[a-z0-9-]+\\.js") && !p.equals("/sw.js")) return p.substring(1);
        return null;
    }

    /** The saved copy for this address, or null to load it from the website. */
    static WebResourceResponse open(Context c, Uri u, String method) {
        if (!"GET".equals(method)) return null;
        String n = name(u);
        if (n == null) return null;
        used.add(u.getPath() == null || u.getPath().isEmpty() ? "/" : u.getPath());
        if (skip) return null;
        File f = new File(dir(c), n);
        if (!f.isFile() || f.length() == 0) return null;
        try {
            Map<String, String> h = new HashMap<>();
            h.put("Cache-Control", "no-store");
            h.put("Access-Control-Allow-Origin", "*");
            String mime = n.endsWith(".html") ? "text/html" : "application/javascript";
            return new WebResourceResponse(mime, "utf-8", 200, "OK", h, new FileInputStream(f));
        } catch (Exception e) {
            return null;
        }
    }

    /** The copy didn't show: drop it and load from the website. */
    static void drop(Context c) {
        skip = true;
        deleteAll(dir(c));
    }

    /** After a new app version: start without a saved copy. */
    static void clear(Context c) { deleteAll(dir(c)); }

    /** Fetch a fresh copy of everything the page used, for next time. Saved only if all of it came through. */
    static void refresh(Context c, String userAgent) {
        if (saving) return;
        final Context app = c.getApplicationContext();
        final String[] paths;
        synchronized (used) {
            Set<String> all = new LinkedHashSet<>(used);
            all.add("/");
            paths = all.toArray(new String[0]);
        }
        saving = true;
        new Thread(() -> {
            File tmp = new File(app.getFilesDir(), "page.new"), cur = dir(app), old = new File(app.getFilesDir(), "page.old");
            try {
                deleteAll(tmp);
                if (!tmp.mkdirs()) return;
                for (String p : paths) {
                    String n = name(Uri.parse("https://" + MainActivity.HOST + p));
                    if (n == null) continue;
                    byte[] b = get("https://" + MainActivity.HOST + p, n.endsWith(".html") ? "text/html" : "javascript", userAgent);
                    if (b == null) { deleteAll(tmp); return; }
                    try (FileOutputStream o = new FileOutputStream(new File(tmp, n))) { o.write(b); }
                }
                deleteAll(old);
                if (cur.exists() && !cur.renameTo(old)) { deleteAll(cur); }
                if (!tmp.renameTo(cur)) deleteAll(tmp);
                deleteAll(old);
                skip = false;
            } catch (Throwable t) {
                deleteAll(tmp);
            } finally {
                saving = false;
            }
        }).start();
    }

    private static byte[] get(String url, String type, String ua) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            if (ua != null) c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Cache-Control", "no-cache");
            if (c.getResponseCode() != 200) return null;
            String ct = String.valueOf(c.getContentType());
            if (!ct.contains(type)) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                byte[] b = bo.toByteArray();
                // The page must be complete: a cut-off copy would open blank.
                if (type.equals("text/html") && !new String(b, "UTF-8").contains("</html>")) return null;
                return b.length == 0 ? null : b;
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void deleteAll(File f) {
        if (f == null || !f.exists()) return;
        File[] k = f.listFiles();
        if (k != null) for (File x : k) deleteAll(x);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
