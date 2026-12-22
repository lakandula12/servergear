package dev.servergear.wiki;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Installs a newer build of this app from the latest GitHub release. Android shows its own install screen, where the
 * player taps Install; Android only accepts the file if it is signed with the same key as this app.
 */
final class AppUpdater {

    static final String APK = "https://github.com/lakandula12/servergear/releases/latest/download/ServerGear-wiki.apk";

    private AppUpdater() { }

    static void start(Activity a, long installedCode, String releasePage) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            toast(a, "Allow \"Install unknown apps\" for the wiki, then tap Update again.");
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
            } catch (Exception e) { openPage(a, releasePage); }
            return;
        }
        toast(a, "Downloading the new app…");
        new Thread(() -> {
            try {
                File f = new File(a.getCacheDir(), "update.apk");
                download(APK, f);
                PackageInfo pi = a.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
                if (pi == null || !a.getPackageName().equals(pi.packageName)) throw new IOException("not the wiki app");
                @SuppressWarnings("deprecation")
                long code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                if (code <= installedCode) { toast(a, "You already have the newest app."); return; }
                install(a, f);
            } catch (Exception e) {
                toast(a, "Couldn't download the update. Opening the download page instead.");
                a.runOnUiThread(() -> openPage(a, releasePage));
            }
        }, "app-updater").start();
    }

    private static void install(Activity a, File apk) throws IOException {
        PackageInstaller pkg = a.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(a.getPackageName());
        // Android 12+: once this app installed itself, later updates may go through without the confirm screen
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pkg.createSession(p);
        try (PackageInstaller.Session s = pkg.openSession(id)) {
            try (OutputStream out = s.openWrite("base.apk", 0, apk.length()); InputStream in = new FileInputStream(apk)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent done = new Intent(a, InstallReceiver.class).setAction(InstallReceiver.ACTION);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(a, id, done, flags).getIntentSender());
        }
    }

    private static void download(String url, File to) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();   // GitHub redirects to its file host
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
        } finally { c.disconnect(); }
    }

    private static void openPage(Activity a, String url) {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
    }

    private static void toast(Activity a, String msg) {
        a.runOnUiThread(() -> { if (!a.isFinishing()) Toast.makeText(a, msg, Toast.LENGTH_LONG).show(); });
    }
}
