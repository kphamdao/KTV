package com.familybrowser.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

/**
 * Android's installer answering about a KTV update (Updater.install): it wants the viewer to confirm (its own
 * "Do you want to update this app?" screen is opened), or it failed (said in a few words). On success Android
 * replaces the app, which closes it; the viewer opens it again.
 */
public final class UpdateReceiver extends BroadcastReceiver {
    @Override
    @SuppressWarnings("deprecation")
    public void onReceive(Context c, Intent intent) {
        if (!Updater.ACTION_STATUS.equals(intent.getAction())) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm == null) return;
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                c.startActivity(confirm);
            } catch (RuntimeException e) {
                Log.w("KBrowser", "update: can't show the installer", e);
            }
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            String why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            Log.w("KBrowser", "update didn't install: " + status + " " + why);
            if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {         // (not when the viewer said no)
                Toast.makeText(c, "The KTV update didn't install. Try again later in Settings > Check for updates.", Toast.LENGTH_LONG).show();
            }
        }
    }
}
