package dev.splitbox;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

public final class SplitInstaller {

    private SplitInstaller() {
    }

    /**
     * Installs a group (base + splits) in a single PackageInstaller session.
     * The result is delivered to InstallReceiver.
     */
    public static void install(Context ctx, ApkToolbox.ApkGroup group) {
        PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        if (group.packageName != null && group.packageName.contains(".")) {
            params.setAppPackageName(group.packageName);
        }

        PackageInstaller.Session session;
        int sessionId;
        try {
            sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        try {
            for (File f : group.files) {
                long len = f.length();
                android.util.Log.i("SplitboxInstall",
                        "session=" + sessionId + " file=" + f.getName() + " len=" + len);
                // openWrite's second arg is NOT "how many bytes I will write":
                // the system pre-fills a file of that length and positions the
                // stream AFTER it, so passing the real size yielded
                // [len zeros][our data] and the installer saw a broken zip
                // ("missed a central dir sig"). The official pattern passes 0.
                try (OutputStream os = session.openWrite(f.getName(), 0, 0);
                     InputStream is = new FileInputStream(f)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    long written = 0;
                    while ((n = is.read(buf)) > 0) { os.write(buf, 0, n); written += n; }
                    os.flush();
                    android.util.Log.i("SplitboxInstall",
                            "written=" + written + " expected=" + len);
                }
            }

            Intent result = new Intent(ctx, InstallReceiver.class);
            result.setPackage(ctx.getPackageName());
            result.putExtra("pkg", group.packageName);
            PendingIntent pending = PendingIntent.getBroadcast(
                    ctx, sessionId, result,
                    PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

            session.commit(pending.getIntentSender());
        } catch (Exception e) {
            try {
                session.abandon();
            } catch (Throwable ignored) {
            }
            throw new RuntimeException(e);
        } finally {
            // No session.close() here: commit() finalises the write and the
            // session closes itself when the install finishes. Closing right
            // after commit() is at best redundant (see the openWrite note
            // above — this class of bug is why the staged bytes are asserted
            // in logcat during development).
        }
    }
}
