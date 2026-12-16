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

        /** PackageInfo of the group's base APK, if one was parseable — used to
         *  fill label/icon/version when a split was the first file seen. */
        PackageInfo basePi;
    }

    /** Minimal manifest facts read straight from a binary AndroidManifest.xml,
     *  for files getPackageArchiveInfo() refuses (split APKs parsed alone). */
    public static final class ManifestInfo {
        public String packageName;
        public String split;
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

        // .apkm/.xapk/.apks are ZIP *containers*: their AndroidManifest.xml
        // sits inside base.apk, not at the zip root, so getPackageArchiveInfo()
        // returns null for them. Unpack any such container into its inner APKs
        // first and analyse those instead. Runs on the caller's (background)
        // thread.
        List<File> expanded = new ArrayList<>();
        for (File f : files) {
            PackageInfo quick = null;
            try {
                quick = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
            } catch (Throwable ignored) {
            }
            if (quick != null) {
                expanded.add(f);
            } else {
                expanded.addAll(expandContainerIfNeeded(ctx, f));
            }
        }
        files = expanded;

        for (File f : files) {
            PackageInfo pi = null;
            try {
                pi = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
            } catch (Throwable ignored) {
            }

            String pkg;
            boolean isSplit;
            if (pi != null && pi.applicationInfo != null && pi.packageName != null) {
                pi.applicationInfo.sourceDir = f.getAbsolutePath();
                pi.applicationInfo.publicSourceDir = f.getAbsolutePath();
                pkg = pi.packageName;
                isSplit = pi.applicationInfo.splitNames != null
                        && pi.applicationInfo.splitNames.length > 0;
            } else {
                // Recent Android refuses to parse a split APK on its own
                // ("Expected base APK, but found split config.x"), so read the
                // package/split attributes straight out of the binary manifest.
                ManifestInfo mi = readManifestInfo(f);
                if (mi == null || mi.packageName == null) {
                    unreadable++;
                    continue;
                }
                pkg = mi.packageName;
                isSplit = mi.split != null;
            }

            ApkGroup g = map.get(pkg);
            if (g == null) {
                g = new ApkGroup();
                g.packageName = pkg;
                if (pi != null) {
                    try {
                        g.appLabel = pm.getApplicationLabel(pi.applicationInfo).toString();
                    } catch (Throwable t) {
                        g.appLabel = pkg;
                    }
                    try {
                        g.icon = pi.applicationInfo.loadIcon(pm);
                    } catch (Throwable ignored) {
                    }
                    g.versionName = pi.versionName;
                }
                map.put(pkg, g);
            } else if (g.versionName == null && pi != null && !isSplit) {
                g.versionName = pi.versionName;
            }
            if (g.appLabel == null) g.appLabel = pkg;

            g.files.add(f);
            if (isSplit) {
                g.splits.add(f);
            } else if (g.base == null) {
                g.base = f;
                if (pi != null) g.basePi = pi;
            }

            if (pi != null) checkAgainstDevice(g, pi);
        }

        for (ApkGroup g : map.values()) {
            if (g.base == null && !g.splits.isEmpty()) {
                g.issues.add(new Issue(LEVEL_ERROR,
                        "Split part(s) only — include the base APK of this app as well."));
            }
            // label/icon/version may be missing when a split was the first
            // file of the group seen — take them from the base instead
            if (g.basePi != null) {
                if (g.appLabel == null || g.appLabel.equals(g.packageName)) {
                    try {
                        g.appLabel = pm.getApplicationLabel(g.basePi.applicationInfo).toString();
                    } catch (Throwable t) {
                        g.appLabel = g.packageName;
                    }
                }
                if (g.icon == null) {
                    try {
                        g.icon = g.basePi.applicationInfo.loadIcon(pm);
                    } catch (Throwable ignored) {
                    }
                }
                if (g.versionName == null) g.versionName = g.basePi.versionName;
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

    /**
     * If {@code f} is a ZIP holding inner *.apk entries (an .apkm/.xapk/.apks
     * container), extract them under cache/bundles/ and return those files.
     * Otherwise return {@code f} itself, untouched.
     */
    private static List<File> expandContainerIfNeeded(Context ctx, File f) {
        List<String> apkNames = new ArrayList<>();
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(f)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                String base = n.substring(n.lastIndexOf('/') + 1);
                if (base.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")
                        && !base.isEmpty()
                        && !apkNames.contains(base)) {
                    apkNames.add(base);
                }
            }
        } catch (Throwable t) {
            return single(f);
        }
        if (apkNames.isEmpty()) return single(f);

        File dir = new File(ctx.getCacheDir(),
                "bundles/" + Long.toHexString(f.getAbsolutePath().hashCode()));
        deleteRecursively(dir);
        if (!dir.mkdirs()) return single(f);

        List<File> out = new ArrayList<>();
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(f)) {
            for (String name : apkNames) {
                File dst = new File(dir, name);
                try (InputStream in = zf.getInputStream(zf.getEntry(name));
                     OutputStream os = new FileOutputStream(dst)) {
                    byte[] buf = new byte[1 << 20];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    out.add(dst);
                }
            }
        } catch (Throwable t) {
            // partial extraction is still useful — the per-file analyse loop
            // will report anything that failed to parse as unreadable
        }
        return out.isEmpty() ? single(f) : out;
    }

    private static List<File> single(File f) {
        List<File> one = new ArrayList<>();
        one.add(f);
        return one;
    }

    private static void deleteRecursively(File dir) {
        File[] kids = dir.listFiles();
        if (kids != null) for (File k : kids) {
            if (k.isDirectory()) deleteRecursively(k);
            k.delete();
        }
        dir.delete();
    }

    // ---------------------------------------------------------------------
    // Minimal binary-XML (AXML) reader: extracts just the `package` and
    // `split` attributes of the <manifest> root. Needed because
    // getPackageArchiveInfo() rejects split APKs when parsed alone.
    // ---------------------------------------------------------------------

    private static ManifestInfo readManifestInfo(File f) {
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(f)) {
            java.util.zip.ZipEntry e = zf.getEntry("AndroidManifest.xml");
            if (e == null) return null;
            byte[] xml;
            try (InputStream in = zf.getInputStream(e);
                 java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                xml = bos.toByteArray();
            }
            return parseAxmlManifest(xml);
        } catch (Throwable t) {
            return null;
        }
    }

    private static ManifestInfo parseAxmlManifest(byte[] xml) {
        if (xml.length < 12) return null;
        // AXML file header (8 bytes) is followed by the string-pool chunk.
        final int pool = 8;
        if (u16(xml, pool) != 0x0001) return null;          // RES_STRING_POOL_TYPE
        int poolSize = u32(xml, pool + 4);
        int stringCount = u32(xml, pool + 8);
        int flags = u32(xml, pool + 16);
        int stringsStart = pool + u32(xml, pool + 20);
        boolean utf8 = (flags & (1 << 8)) != 0;            // SORTED/UTF8_FLAG bit
        if (stringCount < 0 || stringsStart >= xml.length) return null;
        String[] strings = new String[stringCount];
        for (int i = 0; i < stringCount; i++) {
            int off = stringsStart + u32(xml, pool + 28 + i * 4);
            strings[i] = readAxmlString(xml, off, utf8);
        }

        // Walk the XML chunks looking for the first START_TAG (= <manifest>).
        int pos = pool + poolSize;
        while (pos + 8 <= xml.length) {
            int type = u16(xml, pos);
            int size = u32(xml, pos + 4);
            if (size <= 0) break;
            if (type == 0x0102) {                          // RES_XML_START_TAG_TYPE
                int attrStart = u16(xml, pos + 24);       // offset of attrs, rel. to tag body
                int attrSize = u16(xml, pos + 26);        // 20
                int attrCount = u16(xml, pos + 28);
                if (attrSize < 20 || pos + 36 + attrCount * attrSize > xml.length) return null;
                ManifestInfo mi = new ManifestInfo();
                for (int a = 0; a < attrCount; a++) {
                    int at = pos + 16 + attrStart + a * attrSize;
                    int nameIdx = u32(xml, at + 4);
                    int rawIdx = u32(xml, at + 8);
                    int dataType = xml[at + 17] & 0xFF;
                    int data = u16(xml, at + 18);
                    String name = inRange(nameIdx, strings) ? strings[nameIdx] : null;
                    String value = null;
                    if (dataType == 0x03 && inRange(data, strings)) {
                        value = strings[data];
                    } else if (inRange(rawIdx, strings)) {
                        value = strings[rawIdx];
                    }
                    if ("package".equals(name)) mi.packageName = value;
                    else if ("split".equals(name)) mi.split = value;
                }
                return mi;
            }
            if (type == 0x0103) break;                     // RES_XML_END_TAG_TYPE
            pos += size;
        }
        return null;
    }

    private static boolean inRange(int i, String[] arr) {
        return i >= 0 && i < arr.length;
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }

    private static int u32(byte[] b, int o) {
        return u16(b, o) | (u16(b, o + 2) << 16);
    }

    private static String readAxmlString(byte[] xml, int p, boolean utf8) {
        try {
            if (utf8) {
                int len;
                int b0 = xml[p] & 0xFF;
                if ((b0 & 0x80) == 0) {
                    len = b0;
                    p += 1;
                } else {
                    len = ((b0 & 0x7F) << 8) | (xml[p + 1] & 0xFF);
                    p += 2;
                }
                byte[] out = new byte[len];
                System.arraycopy(xml, p, out, 0, len);
                return new String(out, "UTF-8");
            }
            int len = u16(xml, p);
            if ((len & 0x8000) != 0) {
                len = ((len & 0x7FFF) << 16) | u16(xml, p + 2);
                p += 4;
            } else {
                p += 2;
            }
            char[] chars = new char[len];
            for (int i = 0; i < len; i++) chars[i] = (char) u16(xml, p + i * 2);
            return new String(chars);
        } catch (Throwable t) {
            return "";
        }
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
