package dev.servergear.wiki;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Keeps a copy of the latest wiki in the app's files. Reads manifest.json from GitHub Pages; when its version
 * differs from the saved one, downloads every file (reusing unchanged ones, checking each SHA-256) into a new
 * folder and switches to it only once everything arrived. Any failure leaves the current copy as it was.
 */
final class WikiUpdater extends Thread {

    static final String BASE = "https://lakandula12.github.io/servergear/";
    private static final String PREFS = "wiki", KEY_DIR = "dir", KEY_VERSION = "version";

    interface Listener {
        void wikiUpdated();
        void newApp(String url);
    }

    private final Context ctx;
    private final long versionCode;
    private final Listener listener;

    WikiUpdater(Context ctx, long versionCode, Listener listener) {
        super("wiki-updater");
        this.ctx = ctx.getApplicationContext();
        this.versionCode = versionCode;
        this.listener = listener;
        setDaemon(true);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** index.html of the downloaded wiki, or null to use the one inside the app */
    static File current(Context c) {
        String dir = prefs(c).getString(KEY_DIR, null);
        if (dir == null) return null;
        File f = new File(new File(c.getFilesDir(), dir), "index.html");
        return f.isFile() ? f : null;
    }

    @Override
    public void run() {
        cleanup();
        try {
            JSONObject m = new JSONObject(new String(get(BASE + "manifest.json?t=" + System.currentTimeMillis()), "UTF-8"));
            JSONObject app = m.optJSONObject("app");
            if (app != null && app.optLong("versionCode", 0) > versionCode) listener.newApp(app.optString("url", BASE));

            String version = m.getString("version");
            SharedPreferences p = prefs(ctx);
            if (version.equals(p.getString(KEY_VERSION, null)) && current(ctx) != null) return;

            String oldName = p.getString(KEY_DIR, null);
            File old = oldName == null ? null : new File(ctx.getFilesDir(), oldName);
            String newName = "wiki-" + version;
            File dir = new File(ctx.getFilesDir(), newName);
            deleteTree(dir);
            JSONArray files = m.getJSONArray("files");
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.getJSONObject(i);
                String path = f.getString("path");
                if (path.contains("..") || path.startsWith("/")) throw new IOException("bad path " + path);
                String sha = f.getString("sha256");
                byte[] data = null;
                if (old != null) {   // unchanged since the last download: copy it over
                    File prev = new File(old, path);
                    if (prev.isFile()) { byte[] b = read(prev); if (sha.equals(sha256(b))) data = b; }
                }
                if (data == null) {
                    data = get(BASE + path + "?v=" + sha.substring(0, 12));
                    if (!sha.equals(sha256(data))) throw new IOException("checksum mismatch " + path);
                }
                File out = new File(dir, path);
                File parent = out.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("mkdir " + parent);
                try (FileOutputStream o = new FileOutputStream(out)) { o.write(data); }
            }
            p.edit().putString(KEY_DIR, newName).putString(KEY_VERSION, version).commit();
            listener.wikiUpdated();
        } catch (Exception ignored) {
            // offline or GitHub unreachable: keep showing what we have
        }
    }

    /** copies left over from earlier updates (kept until now in case the page still showed them) */
    private void cleanup() {
        String keep = prefs(ctx).getString(KEY_DIR, null);
        File[] all = ctx.getFilesDir().listFiles();
        if (all == null) return;
        for (File f : all) if (f.getName().startsWith("wiki-") && !f.getName().equals(keep)) deleteTree(f);
    }

    private static byte[] get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode() + " " + url);
            try (InputStream in = c.getInputStream()) { return readAll(in); }
        } finally { c.disconnect(); }
    }

    private static byte[] read(File f) throws IOException { try (InputStream in = new FileInputStream(f)) { return readAll(in); } }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        return b.toByteArray();
    }

    private static String sha256(byte[] b) throws Exception {
        StringBuilder s = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format("%02x", x));
        return s.toString();
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
