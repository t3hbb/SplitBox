package dev.splitbox;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class AppSheet extends BottomSheetDialogFragment {

    private static final String ARG_PKG = "pkg";
    private static final String ARG_LABEL = "label";
    private static final String ARG_META = "meta";
    private static final String ARG_APKS = "apks";

    private String pkg;
    private String label;
    private String metaLine;
    private List<String> apkPaths = new ArrayList<>();

    /**
     * State travels in the fragment's arguments bundle so it survives
     * rotation and process recreation; the icon is re-loaded from the
     * PackageManager instead of being stashed on the fragment.
     */
    public static AppSheet forApp(String pkg, String label, String metaLine,
                                  List<String> apkPaths) {
        AppSheet s = new AppSheet();
        Bundle b = new Bundle();
        b.putString(ARG_PKG, pkg);
        b.putString(ARG_LABEL, label);
        b.putString(ARG_META, metaLine);
        b.putStringArrayList(ARG_APKS, new ArrayList<>(apkPaths));
        s.setArguments(b);
        return s;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.sheet_app, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        Bundle b = requireArguments();
        pkg = b.getString(ARG_PKG);
        label = b.getString(ARG_LABEL);
        metaLine = b.getString(ARG_META);
        List<String> apks = b.getStringArrayList(ARG_APKS);
        apkPaths = apks != null ? apks : new ArrayList<>();

        ImageView iconView = v.findViewById(R.id.icon);
        TextView name = v.findViewById(R.id.name);
        TextView meta = v.findViewById(R.id.meta);

        if (pkg != null) {
            try {
                PackageManager pm = requireContext().getPackageManager();
                iconView.setImageDrawable(
                        pm.getPackageInfo(pkg, 0).applicationInfo.loadIcon(pm));
            } catch (Throwable ignored) {
            }
        }
        name.setText(label);
        meta.setText(metaLine);

        v.findViewById(R.id.btn_open).setOnClickListener(x -> {
            Intent i = requireContext().getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            }
        });

        v.findViewById(R.id.btn_share).setOnClickListener(x -> shareApks());

        v.findViewById(R.id.btn_uninstall).setOnClickListener(x -> {
            Intent i = new Intent(Intent.ACTION_UNINSTALL_PACKAGE,
                    Uri.fromParts("package", pkg, null));
            startActivity(i);
        });

        v.findViewById(R.id.btn_info).setOnClickListener(x -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", pkg, null));
            startActivity(i);
        });

        v.findViewById(R.id.btn_copy).setOnClickListener(x -> {
            ClipboardManager cm = (ClipboardManager)
                    requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("package", pkg));
            Toast.makeText(requireContext(), R.string.package_copied, Toast.LENGTH_SHORT).show();
        });
    }

    private void shareApks() {
        Context ctx = requireContext();
        List<Uri> uris = new ArrayList<>();
        for (String p : apkPaths) {
            File f = new File(p);
            if (f.exists()) {
                uris.add(FileProvider.getUriForFile(ctx,
                        ctx.getPackageName() + ".fileprovider", f));
            }
        }
        if (uris.isEmpty()) return;
        ClipData clip = new ClipData("apk",
                new String[] { "application/vnd.android.package-archive" },
                new ClipData.Item(uris.get(0)));
        for (int i = 1; i < uris.size(); i++) {
            clip.addItem(new ClipData.Item(uris.get(i)));
        }
        Intent send = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, clip);
        send.setType("application/vnd.android.package-archive");
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, getString(R.string.share_apks)));
    }
}
