package dev.servergear.wiki;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;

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
 * differs from the wiki being shown, downloads every changed file (checking each SHA-256) into a new folder and
 * switches to it only once everything arrived. Any failure leaves the current copy as it was.
 * Unchanged files are taken from the wiki inside the app, the last download, or an earlier unfinished try at the
 * same version, so a slow connection still gets there over a few launches.
 * A download only counts while it is newer than the app: after installing a new APK, its own wiki is shown until
 * the site has something newer still.
 */
final class WikiUpdater extends Thread {

    static final String BASE = "https://lakandula12.github.io/servergear/";
    private static final String PREFS = "wiki", KEY_DIR = "dir", KEY_VERSION = "version", KEY_BASE = "base";

    interface Listener {
        /** a newer wiki is out: the download starts (total files in it) */
        void downloading(int total);
        /** files ready so far (downloaded, or kept because they didn't change) */
        void progress(int done, int total);
        void wikiUpdated();
        /** the download stopped (offline, GitHub unreachable): what arrived is kept for the next try */
        void failed();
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

    /** version of the wiki inside the app (assets/wiki/manifest.json), or "" */
    static String bundledVersion(Context c) {
        try (InputStream in = c.getAssets().open("wiki/manifest.json")) {
            return new JSONObject(new String(readAll(in), "UTF-8")).optString("version", "");
        } catch (Exception e) { return ""; }
    }

    /** index.html of the downloaded wiki, or null to use the one inside the app */
    static File current(Context c) {
        SharedPreferences p = prefs(c);
        String dir = p.getString(KEY_DIR, null);
        if (dir == null) return null;
        // downloaded under an older app: the app's own wiki is at least as new
        if (!bundledVersion(c).equals(p.getString(KEY_BASE, ""))) return null;
        File f = new File(new File(c.getFilesDir(), dir), "index.html");
        return f.isFile() ? f : null;
    }

    /** version of the wiki being shown */
    private String shownVersion() {
        return current(ctx) != null ? prefs(ctx).getString(KEY_VERSION, "") : bundledVersion(ctx);
    }

    private boolean started;

    @Override
    public void run() {
        cleanup();
        try {
            JSONObject m = new JSONObject(new String(get(BASE + "manifest.json?t=" + System.currentTimeMillis()), "UTF-8"));
            JSONObject app = m.optJSONObject("app");
            if (app != null && app.optLong("versionCode", 0) > versionCode) listener.newApp(app.optString("url", BASE));

            String version = m.getString("version");
            SharedPreferences p = prefs(ctx);
            if (version.equals(shownVersion())) return;
            started = true;

            String oldName = current(ctx) != null ? p.getString(KEY_DIR, null) : null;
            File old = oldName == null ? null : new File(ctx.getFilesDir(), oldName);
            String newName = "wiki-" + version;
            File dir = new File(ctx.getFilesDir(), newName);   // kept from an unfinished try, if any
            AssetManager assets = ctx.getAssets();
            JSONArray files = m.getJSONArray("files");
            int total = files.length();
            listener.downloading(total);
            long lastReport = 0;
            for (int i = 0; i < total; i++) {
                long now = System.currentTimeMillis();
                if (now - lastReport > 150) { listener.progress(i, total); lastReport = now; }   // a few times a second at most
                JSONObject f = files.getJSONObject(i);
                String path = f.getString("path");
                if (path.contains("..") || path.startsWith("/")) throw new IOException("bad path " + path);
                String sha = f.getString("sha256");
                File out = new File(dir, path);
                if (out.isFile() && sha.equals(sha256(read(out)))) continue;   // arrived on an earlier try
                byte[] data = null;
                if (old != null) {   // unchanged since the last download: copy it over
                    File prev = new File(old, path);
                    if (prev.isFile()) { byte[] b = read(prev); if (sha.equals(sha256(b))) data = b; }
                }
                if (data == null) {   // unchanged since this app was built
                    try (InputStream in = assets.open("wiki/" + path)) { byte[] b = readAll(in); if (sha.equals(sha256(b))) data = b; }
                    catch (IOException notInApp) { }
                }
                if (data == null) {
                    data = get(BASE + path + "?v=" + sha.substring(0, 12));
                    if (!sha.equals(sha256(data))) throw new IOException("checksum mismatch " + path);
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("mkdir " + parent);
                try (FileOutputStream o = new FileOutputStream(out)) { o.write(data); }
            }
            listener.progress(total, total);
            p.edit().putString(KEY_DIR, newName).putString(KEY_VERSION, version).putString(KEY_BASE, bundledVersion(ctx)).commit();
            listener.wikiUpdated();
        } catch (Exception e) {
            // offline or GitHub unreachable: keep showing what we have
            if (started) listener.failed();
        }
    }

    /** copies left over from earlier updates (kept until now in case the page still showed them) */
    private void cleanup() {
        String keep = prefs(ctx).getString(KEY_DIR, null);
        File[] all = ctx.getFilesDir().listFiles();
        if (all == null) return;
        // old copies go; an unfinished try at a newer version stays so the next launch can carry on
        for (File f : all) {
            String n = f.getName();
            if (!n.startsWith("wiki-") || n.equals(keep)) continue;
            if (f.lastModified() < System.currentTimeMillis() - 3L * 24 * 3600 * 1000) deleteTree(f);
        }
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
