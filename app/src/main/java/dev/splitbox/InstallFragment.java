package dev.splitbox;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

public class InstallFragment extends Fragment implements CompatSheet.OnInstallListener {

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Static so an in-flight install survives fragment recreation (rotation). */
    private static final List<ApkToolbox.ApkGroup> installedGroups = new ArrayList<>();
    /** Shared, process-wide: copying big bundles off the main thread. */
    private static final java.util.concurrent.Executor installExecutor =
            Executors.newSingleThreadExecutor();

    private View permissionCard;
    private android.widget.CheckBox showAllFiles;

    private final ActivityResultLauncher<Intent> picker =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
                Intent d = result.getData();
                List<Uri> uris = new ArrayList<>();
                if (d.getClipData() != null) {
                    for (int i = 0; i < d.getClipData().getItemCount(); i++) {
                        uris.add(d.getClipData().getItemAt(i).getUri());
                    }
                } else if (d.getData() != null) {
                    uris.add(d.getData());
                }
                if (!uris.isEmpty()) analyzeAsync(uris);
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_install, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        permissionCard = v.findViewById(R.id.permission_card);
        v.findViewById(R.id.grant_button).setOnClickListener(x -> openInstallSettings());
        v.findViewById(R.id.select_button).setOnClickListener(x -> pickFiles());
        showAllFiles = v.findViewById(R.id.show_all_files);
        InstallReceiver.setListener(this::onInstallResult);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (permissionCard != null && isAdded()) refreshPermission();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // don't let the static receiver hold a destroyed fragment
        InstallReceiver.setListener(null);
        permissionCard = null;
    }

    private boolean canRequestInstallPermission() {
        // canRequestPackageInstalls() exists since API 26, which is our minSdk —
        // no reflection needed.
        return requireContext().getPackageManager().canRequestPackageInstalls();
    }

    private void refreshPermission() {
        boolean can = canRequestInstallPermission();
        permissionCard.setVisibility(can ? View.GONE : View.VISIBLE);
    }

    private void openInstallSettings() {
        Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + requireContext().getPackageName()));
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }

    private void pickFiles() {
        boolean all = showAllFiles.isChecked();
        Intent i = new Intent(all
                        ? Intent.ACTION_OPEN_DOCUMENT
                        : Intent.ACTION_GET_CONTENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        if (!all) {
            // Only files the system tags as packages/zips (apk, apkm, xapk,
            // apks, splits, zips) - no photos/videos. "Show all files" opt-in
            // below the button lifts this. Note: GET_CONTENT honours
            // EXTRA_MIME_TYPES on all versions; OPEN_DOCUMENT ignores it on
            // several, which is why the filtered mode uses GET_CONTENT.
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
                    "application/vnd.android.package-archive",
                    "application/zip",
                    "application/x-zip-compressed",
                    "application/x-apk",
                    "application/x-apkm",
                    "application/x-xapk",
                    "application/octet-stream"
            });
        }
        try {
            picker.launch(i);
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.no_valid_files));
        }
    }

    private void analyzeAsync(List<Uri> uris) {
        Context ctx = requireContext().getApplicationContext();
        View root = requireView();
        final Snackbar loading = Snackbar.make(root, getString(R.string.reading_files),
                Snackbar.LENGTH_INDEFINITE);
        loading.show();

        Executors.newSingleThreadExecutor().execute(() -> {
            List<File> files = new ArrayList<>();
            for (Uri u : uris) {
                try {
                    files.add(ApkToolbox.copyToCache(ctx, u));
                } catch (Throwable ignored) {
                }
            }
            List<ApkToolbox.ApkGroup> groups = ApkToolbox.analyze(ctx, files);
            main.post(() -> {
                loading.dismiss();
                if (groups.isEmpty()) {
                    toast(getString(R.string.no_valid_files));
                    return;
                }
                CompatSheet sheet = CompatSheet.newInstance(groups);
                sheet.show(getChildFragmentManager(), "compat");
            });
        });
    }

    @Override
    public void onInstallSelected(List<ApkToolbox.ApkGroup> groups) {
        startInstall(groups);
    }

    private void startInstall(List<ApkToolbox.ApkGroup> groups) {
        Context ctx = requireContext().getApplicationContext();
        // Register the groups up-front (on the main thread) so the receiver can
        // match a result even if the copy below is still running; drop any that
        // fail to copy so stale entries can't confuse later result matching.
        List<ApkToolbox.ApkGroup> toInstall = new ArrayList<>();
        for (ApkToolbox.ApkGroup g : groups) {
            if (g.hasError() || g.files.isEmpty()) continue;
            toInstall.add(g);
            installedGroups.add(g);
        }
        installExecutor.execute(() -> {
            for (ApkToolbox.ApkGroup g : toInstall) {
                try {
                    SplitInstaller.install(ctx, g);
                } catch (Throwable t) {
                    main.post(() -> {
                        installedGroups.remove(g);
                        toast(getString(R.string.install_failed_generic) + ": "
                                + (g.appLabel != null ? g.appLabel : ""));
                    });
                }
            }
        });
    }

    private void onInstallResult(String pkg, int status, String message) {
        if (!isAdded()) return;
        main.post(() -> {
            ApkToolbox.ApkGroup g = null;
            for (ApkToolbox.ApkGroup cand : installedGroups) {
                if (cand.packageName == null ? pkg == null : cand.packageName.equals(pkg)) {
                    g = cand;
                    break;
                }
            }
            boolean ok = status == 0;
            String label = g != null && g.appLabel != null ? g.appLabel
                    : (pkg != null ? pkg : getString(R.string.install_failed_generic));
            if (ok) {
                Snackbar.make(requireView(), getString(R.string.install_success, label),
                        Snackbar.LENGTH_LONG).show();
                if (g != null) {
                    for (File f : g.files) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                    installedGroups.remove(g);
                }
            } else {
                String reason = message != null && !message.isEmpty() ? message
                        : getString(R.string.install_failed_generic);
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.install_failed_generic)
                        .setMessage(getString(R.string.install_failed, label, reason))
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            }
        });
    }

    private void toast(String msg) {
        if (isAdded() && getView() != null) {
            Snackbar.make(requireView(), msg, Snackbar.LENGTH_LONG).show();
        }
    }
}
