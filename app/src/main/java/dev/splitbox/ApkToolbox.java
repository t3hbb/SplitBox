package dev.splitbox;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.text.TextUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ApkToolbox {

    public static final int LEVEL_ERROR = 0;
    public static final int LEVEL_WARNING = 1;

    public static class Issue {
        public final int level;
        public final String text;

        public Issue(int level, String text) {
            this.level = level;
            this.text = text;
        }

        public boolean isError() {
            return level == LEVEL_ERROR;
        }
    }

    public static class ApkGroup {
        public String packageName;
        public String appLabel;
        public String versionName;
        public final List<File> files = new ArrayList<>();
        public File base;
        public final List<File> splits = new ArrayList<>();
        public final List<Issue> issues = new ArrayList<>();
        public android.graphics.drawable.Drawable icon;

        public boolean hasError() {
            for (Issue i : issues) if (i.isError()) return true;
            return false;
        }

        public int warningCount() {
            int n = 0;
            for (Issue i : issues) if (!i.isError()) n++;
            return n;
        }

        public long totalSize() {
            long s = 0;
            for (File f : files) s += f.length();
            return s;
        }
    }

    private ApkToolbox() {
    }

    public static File copyToCache(Context ctx, Uri uri) throws IOException {
        String name = null;
        try (Cursor c = ctx.getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
        } catch (Throwable ignored) {
        }
        if (name == null || !name.matches("[^/\\:*?\"<>|]+")) {
            String seg = uri.getLastPathSegment();
            name = (seg == null ? "file" : seg) + ".apk";
        }
        File dir = new File(ctx.getCacheDir(), "apks");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, Long.toHexString(uri.hashCode()) + "_" + name);
        if (out.exists() && !out.delete()) out = new File(dir, System.nanoTime() + "_" + name);
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             OutputStream os = new FileOutputStream(out)) {
            if (in == null) throw new IOException("Cannot open " + uri);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        return out;
    }

    public static List<ApkGroup> analyze(Context ctx, List<File> files) {
        PackageManager pm = ctx.getPackageManager();
        Map<String, ApkGroup> map = new LinkedHashMap<>();
        int unreadable = 0;

        for (File f : files) {
            PackageInfo pi = null;
            try {
                pi = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
            } catch (Throwable ignored) {
            }
            if (pi == null || pi.applicationInfo == null || pi.packageName == null) {
                unreadable++;
                continue;
            }
            pi.applicationInfo.sourceDir = f.getAbsolutePath();
            pi.applicationInfo.publicSourceDir = f.getAbsolutePath();

            String pkg = pi.packageName;
            ApkGroup g = map.get(pkg);
            if (g == null) {
                g = new ApkGroup();
                g.packageName = pkg;
                try {
                    g.appLabel = pm.getApplicationLabel(pi.applicationInfo).toString();
                    g.icon = pi.applicationInfo.loadIcon(pm);
                } catch (Throwable t) {
                    g.appLabel = pkg;
                }
                if (g.appLabel == null) g.appLabel = pkg;
                g.versionName = pi.versionName;
                map.put(pkg, g);
            } else if (g.versionName == null) {
                g.versionName = pi.versionName;
            }

            g.files.add(f);
            if (pi.applicationInfo.splitNames != null && pi.applicationInfo.splitNames.length > 0) {
                g.splits.add(f);
            } else if (g.base == null) {
                g.base = f;
            }

            checkAgainstDevice(g, pi);
        }

        for (ApkGroup g : map.values()) {
            if (g.base == null && !g.splits.isEmpty()) {
                g.issues.add(new Issue(LEVEL_ERROR,
                        "Split part(s) only — include the base APK of this app as well."));
            }
            if (g.files.size() > 1 && g.base == null) {
                // already covered above
            }
        }

        if (unreadable > 0 && map.isEmpty()) {
            ApkGroup g = new ApkGroup();
            g.packageName = null;
            g.appLabel = "Unreadable files";
            g.issues.add(new Issue(LEVEL_ERROR,
                    unreadable + " selected file(s) could not be read as APKs."));
            for (File f : files) g.files.add(f);
            map.put("__unreadable__", g);
        } else if (unreadable > 0) {
            ApkGroup first = map.values().iterator().next();
            first.issues.add(new Issue(LEVEL_WARNING,
                    unreadable + " selected file(s) were skipped (not readable APKs)."));
        }
        return new ArrayList<>(map.values());
    }

    private static void checkAgainstDevice(ApkGroup g, PackageInfo pi) {
        ApplicationInfo ai = pi.applicationInfo;
        boolean hasMinIssue = false, hasAbiIssue = false;
        for (Issue i : g.issues) {
            if (i.text.contains("requires Android")) hasMinIssue = true;
            if (i.text.contains("Built for")) hasAbiIssue = true;
        }
        if (ai.minSdkVersion > Build.VERSION.SDK_INT && !hasMinIssue) {
            g.issues.add(new Issue(LEVEL_ERROR,
                    "Requires Android API " + ai.minSdkVersion
                            + " — this device is API " + Build.VERSION.SDK_INT + "."));
        }
        if (ai.targetSdkVersion > 0 && ai.targetSdkVersion < 35) {
            boolean hasTarget = false;
            for (Issue i : g.issues) if (i.text.contains("Targets Android")) hasTarget = true;
            if (!hasTarget) {
                g.issues.add(new Issue(LEVEL_WARNING,
                        "Targets Android API " + ai.targetSdkVersion
                                + " — an older target; fine to install, but dated."));
            }
        }
        List<String> abis = detectAbis(g.files);
        if (!abis.isEmpty() && !hasAbiIssue) {
            boolean ok = false;
            for (String a : abis) {
                for (String s : Build.SUPPORTED_ABIS) {
                    if (a.replace('-', '_').equals(s.replace('-', '_'))) ok = true;
                }
            }
            if (!ok) {
                g.issues.add(new Issue(LEVEL_ERROR,
                        "Built for " + TextUtils.join(", ", abis)
                                + " — this device supports "
                                + TextUtils.join(", ", Build.SUPPORTED_ABIS) + "."));
            }
        }
    }

    /**
     * Returns EVERY ABI present in the group, not just the first one: a
     * universal APK carries lib/arm64-v8a and lib/armeabi-v7a side by side and
     * zip order is arbitrary, so checking only the first entry used to reject
     * perfectly installable APKs on arm64-only devices.
     */
    private static List<String> detectAbis(List<File> files) {
        List<String> abis = new ArrayList<>();
        // 1) look inside the zips for lib/<abi>/ entries
        for (File f : files) {
            try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(f)) {
                java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    String n = en.nextElement().getName();
                    if (n.startsWith("lib/") && n.endsWith(".so")) {
                        String[] parts = n.split("/");
                        if (parts.length >= 2 && !parts[1].isEmpty()
                                && !abis.contains(parts[1])) {
                            abis.add(parts[1]);
                        }
                    }
                }
            } catch (Throwable ignored) { }
        }
        if (!abis.isEmpty()) return abis;
        // 2) fall back to split filename hints (config.arm64_v8a.apk etc.)
        String[] known = { "arm64_v8a", "armeabi_v7a", "x86_64", "x86" };
        for (File f : files) {
            String lower = f.getName().toLowerCase(java.util.Locale.ROOT);
            for (String a : known) if (lower.contains(a) && !abis.contains(a)) abis.add(a);
        }
        return abis;
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(java.util.Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(java.util.Locale.US, "%.1f MB", mb);
        return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0);
    }
}
