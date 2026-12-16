package dev.splitbox;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

public class InstallReceiver extends BroadcastReceiver {

    public interface Listener {
        void onInstallResult(String packageName, int status, String message);
    }

    private static volatile Listener listener;

    public static void setListener(Listener l) {
        listener = l;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        Listener l = listener;
        if (l == null) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Integer.MIN_VALUE);
        String pkg = intent.getStringExtra("pkg");
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        android.util.Log.i("Splitbox", "install result: pkg=" + pkg
                + " status=" + status + " message=" + message
                + " extras=" + intent.getExtras());

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Android 14+ asks for an explicit user confirmation before a
            // sideloaded update installs (unless the installer is pre-approved).
            // The system hands us an intent that shows that confirmation UI;
            // launch it and wait — the final status arrives in a second
            // broadcast.
            // The system has shipped this under two different keys on
            // different releases; accept either.
            Intent confirm = intent.getParcelableExtra("android.content.pm.extra.INTENT");
            if (confirm == null) {
                confirm = intent.getParcelableExtra("android.intent.extra.INTENT");
            }
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(confirm);
                return;
            }
            // nothing to show the user: surface it as a failure instead of
            // hanging with an empty dialog
            status = PackageInstaller.STATUS_FAILURE;
            message = "Android required confirmation but provided no dialog";
        }
        l.onInstallResult(pkg, status, message == null ? "" : message);
    }
}
