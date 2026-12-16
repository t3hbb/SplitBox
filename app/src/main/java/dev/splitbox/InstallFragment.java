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
    private final List<ApkToolbox.ApkGroup> installedGroups = new ArrayList<>();

    private View permissionCard;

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
        InstallReceiver.setListener(this::onInstallResult);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (permissionCard != null && isAdded()) refreshPermission();
    }

    private boolean canRequestInstallPermission() {
        android.content.pm.PackageManager pm = requireContext().getPackageManager();
        try {
            Object r = pm.getClass().getMethod("canRequestPackageInstages").invoke(pm);
            return Boolean.TRUE.equals(r);
        } catch (Throwable e) {
            try {
                Object r = pm.getClass().getMethod("canRequestPackageInstalls").invoke(pm);
                return Boolean.TRUE.equals(r);
            } catch (Throwable t) {
                return true; // unknown framework naming — let the system decide
            }
        }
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
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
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
        int started = 0;
        for (ApkToolbox.ApkGroup g : groups) {
            if (g.hasError() || g.files.isEmpty()) continue;
            try {
                SplitInstaller.install(ctx, g);
                installedGroups.add(g);
                started++;
            } catch (Throwable t) {
                toast(getString(R.string.install_failed_generic) + ": "
                        + (g.appLabel != null ? g.appLabel : ""));
            }
        }
        if (started > 0 && installedGroups.size() == 1) {
            // single install — snackbar when result arrives
        }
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
