package dev.splitbox;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;

public class AppsFragment extends Fragment {

    public static class AppItem {
        public final String pkg;
        public final String label;
        public final String version;
        public final Drawable icon;
        public final List<String> apks = new ArrayList<>();

        AppItem(String pkg, String label, String version, Drawable icon) {
            this.pkg = pkg;
            this.label = label;
            this.version = version;
            this.icon = icon;
        }
    }

    private final List<AppItem> all = new ArrayList<>();
    private AppAdapter adapter;
    private View emptyView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_apps, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        RecyclerView list = v.findViewById(R.id.list);
        emptyView = v.findViewById(R.id.empty);
        adapter = new AppAdapter();
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);

        v.<android.widget.EditText>findViewById(R.id.search).addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                adapter.getFilter().filter(s.toString());
            }
            @Override public void afterTextChanged(Editable s) { }
        });

        if (all.isEmpty()) loadApps();
        else adapter.notifyDataSetChanged();
    }

    private void loadApps() {
        PackageManager pm = requireContext().getPackageManager();
        Executors.newSingleThreadExecutor().execute(() -> {
            List<AppItem> items = new ArrayList<>();
            try {
                Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> ris = pm.queryIntentActivities(q, 0);
                Set<String> seen = new LinkedHashSet<>();
                for (ResolveInfo ri : ris) {
                    String pkg = ri.activityInfo.packageName;
                    if (pkg == null || !seen.add(pkg)) continue;
                    if (pkg.equals(requireContext().getPackageName())) continue;
                    try {
                        PackageInfo pi = pm.getPackageInfo(pkg, 0);
                        ApplicationInfo ai = pi.applicationInfo;
                        String label = ai.loadLabel(pm).toString();
                        Drawable icon = ai.loadIcon(pm);
                        AppItem item = new AppItem(pkg, label, pi.versionName, icon);
                        item.apks.add(ai.sourceDir);
                        if (ai.splitSourceDirs != null) {
                            for (String s : ai.splitSourceDirs) item.apks.add(s);
                        }
                        items.add(item);
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            }
            final List<AppItem> sorted = items;
            sorted.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
            if (!isAdded()) return;
            ((android.view.View) getView()).post(() -> {
                all.clear();
                all.addAll(sorted);
                adapter.notifyDataSetChanged();
            });
        });
    }

    private class AppAdapter extends RecyclerView.Adapter<AppAdapter.Holder>
            implements Filterable {

        private final List<AppItem> shown = new ArrayList<>();
        private final Filter filter = new Filter() {
            @Override protected FilterResults performFiltering(CharSequence constraint) {
                FilterResults res = new FilterResults();
                String q = constraint == null ? "" : constraint.toString().toLowerCase(Locale.ROOT);
                List<AppItem> out = new ArrayList<>();
                for (AppItem it : all) {
                    if (q.isEmpty()
                            || it.label.toLowerCase(Locale.ROOT).contains(q)
                            || it.pkg.toLowerCase(Locale.ROOT).contains(q)) {
                        out.add(it);
                    }
                }
                res.values = out;
                res.count = out.size();
                return res;
            }

            @Override @SuppressWarnings("unchecked")
            protected void publishResults(CharSequence constraint, FilterResults results) {
                shown.clear();
                shown.addAll((List<AppItem>) results.values);
                notifyDataSetChanged();
                if (emptyView != null) {
                    emptyView.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
                }
            }
        };

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_app, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            AppItem item = shown.get(position);
            h.name.setText(item.label);
            h.meta.setText(item.version != null
                    ? item.pkg + "  ·  v" + item.version
                    : item.pkg);
            if (item.icon != null) h.icon.setImageDrawable(item.icon);
            h.itemView.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                AppSheet sheet = AppSheet.forApp(item.pkg, item.label,
                        item.version != null ? "Version " + item.version : item.pkg,
                        item.icon, item.apks);
                sheet.show(getChildFragmentManager(), "app");
            });
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }

        @Nullable
        @Override
        public Filter getFilter() {
            return filter;
        }

        class Holder extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView name;
            final TextView meta;

            Holder(@NonNull View itemView) {
                super(itemView);
                icon = itemView.findViewById(R.id.icon);
                name = itemView.findViewById(R.id.name);
                meta = itemView.findViewById(R.id.meta);
            }
        }
    }
}
