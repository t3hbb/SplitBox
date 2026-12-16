package dev.splitbox;

import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;

import java.util.List;

public class CompatSheet extends BottomSheetDialogFragment {

    public interface OnInstallListener {
        void onInstallSelected(List<ApkToolbox.ApkGroup> groups);
    }

    private static List<ApkToolbox.ApkGroup> pending;

    public static CompatSheet newInstance(List<ApkToolbox.ApkGroup> groups) {
        pending = groups;
        return new CompatSheet();
    }

    private View rootView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        rootView = inflater.inflate(R.layout.sheet_compat, container, false);
        return rootView;
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        List<ApkToolbox.ApkGroup> groups = pending;
        if (groups == null) {
            dismiss();
            return;
        }

        TextView summary = v.findViewById(R.id.summary);
        LinearLayout container = v.findViewById(R.id.groups);
        MaterialButton installButton = v.findViewById(R.id.install_button);
        v.findViewById(R.id.cancel_button).setOnClickListener(x -> dismiss());

        int ready = 0;
        int withIssues = 0;
        int installable = 0;
        for (ApkToolbox.ApkGroup g : groups) {
            if (g.hasError()) withIssues++;
            else ready++;
            if (!g.hasError() && !g.files.isEmpty()) installable++;
            container.addView(buildGroupRow(g));
        }
        summary.setText(getString(R.string.review_summary_ready, ready, withIssues));

        if (installable == 0) {
            installButton.setText(R.string.install_none);
            installButton.setEnabled(false);
        } else {
            installButton.setText(getString(R.string.install_count, installable));
            installButton.setOnClickListener(x -> {
                if (getParentFragment() instanceof OnInstallListener) {
                    ((OnInstallListener) getParentFragment()).onInstallSelected(groups);
                }
                dismiss();
            });
        }
    }

    private View buildGroupRow(ApkToolbox.ApkGroup g) {
        View row = LayoutInflater.from(requireContext())
                .inflate(R.layout.item_group, rootView.findViewById(R.id.groups), false);

        ImageView icon = row.findViewById(R.id.icon);
        TextView name = row.findViewById(R.id.name);
        TextView meta = row.findViewById(R.id.meta);
        TextView status = row.findViewById(R.id.status);
        LinearLayout issues = row.findViewById(R.id.issues);

        if (g.icon != null) {
            icon.setImageDrawable(g.icon);
        } else {
            icon.setImageResource(R.drawable.ic_install);
        }
        name.setText(g.appLabel != null ? g.appLabel : g.packageName);

        StringBuilder metaText = new StringBuilder();
        if (g.versionName != null) metaText.append("v").append(g.versionName).append(" · ");
        metaText.append(g.files.size()).append(" file(s) · ")
                .append(ApkToolbox.formatSize(g.totalSize()));
        if (g.packageName != null) metaText.append(" · ").append(g.packageName);
        meta.setText(metaText.toString());

        int colorError = color(com.google.android.material.R.attr.colorError);
        int colorWarn = color(com.google.android.material.R.attr.colorTertiary);
        int colorOk = color(com.google.android.material.R.attr.colorPrimary);

        if (g.hasError()) {
            status.setText(getString(R.string.status_issues, countIssues(g)));
            status.getBackground().mutate().setTint(colorError);
            status.setTextColor(colorOn(colorError, com.google.android.material.R.attr.colorOnError));
        } else if (g.warningCount() > 0) {
            status.setText(getString(R.string.status_ready_warnings, g.warningCount()));
            status.getBackground().mutate().setTint(colorWarn);
            status.setTextColor(colorOn(colorWarn, com.google.android.material.R.attr.colorOnTertiary));
        } else {
            status.setText(R.string.status_ready);
            status.getBackground().mutate().setTint(colorOk);
            status.setTextColor(colorOn(colorOk, com.google.android.material.R.attr.colorOnPrimary));
        }

        for (ApkToolbox.Issue issue : g.issues) {
            View issueRow = LayoutInflater.from(requireContext())
                    .inflate(R.layout.item_issue, issues, false);
            ImageView issueIcon = issueRow.findViewById(R.id.icon);
            TextView issueText = issueRow.findViewById(R.id.text);
            issueIcon.setImageResource(issue.isError() ? R.drawable.ic_error : R.drawable.ic_warning);
            issueIcon.setColorFilter(issue.isError() ? colorError : colorWarn);
            issueText.setText(issue.text);
            issues.addView(issueRow);
        }
        return row;
    }

    private int countIssues(ApkToolbox.ApkGroup g) {
        return g.issues.size();
    }

    private int color(int attr) {
        return com.google.android.material.color.MaterialColors.getColor(
                requireContext(), attr, 0);
    }

    private int colorOn(int bg, int onAttr) {
        return com.google.android.material.color.MaterialColors.getColor(requireContext(), onAttr, 0);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        pending = null;
    }
}
