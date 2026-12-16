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
        l.onInstallResult(pkg, status, message == null ? "" : message);
    }
}
