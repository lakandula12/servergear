package dev.servergear.wiki;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

/** Hears back from Android's package installer after {@link AppUpdater} hands it the new APK. */
public class InstallReceiver extends BroadcastReceiver {

    static final String ACTION = "dev.servergear.wiki.INSTALL_STATUS";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : legacyIntent(intent);
            if (confirm == null) return;
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { ctx.startActivity(confirm); } catch (Exception e) { toast(ctx, "Open the wiki app again and tap Update."); }
        } else if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
            String why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            toast(ctx, "The update didn't install" + (why != null ? ": " + why : "."));
        }
    }

    @SuppressWarnings("deprecation")
    private static Intent legacyIntent(Intent i) { return i.getParcelableExtra(Intent.EXTRA_INTENT); }

    private static void toast(Context c, String m) { Toast.makeText(c, m, Toast.LENGTH_LONG).show(); }
}
