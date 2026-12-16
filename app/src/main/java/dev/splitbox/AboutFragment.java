package dev.splitbox;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

public class AboutFragment extends Fragment {

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_about, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        TextView version = v.findViewById(R.id.version);
        version.setText(getString(R.string.version_label,
                BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));

        RadioGroup group = v.findViewById(R.id.theme_group);
        String current = requireContext()
                .getSharedPreferences(App.PREFS, Context.MODE_PRIVATE)
                .getString(App.KEY_THEME, "system");
        if ("light".equals(current)) group.check(R.id.theme_light);
        else if ("dark".equals(current)) group.check(R.id.theme_dark);
        else group.check(R.id.theme_system);

        group.setOnCheckedChangeListener((g, checkedId) -> {
            String mode;
            if (checkedId == R.id.theme_light) mode = "light";
            else if (checkedId == R.id.theme_dark) mode = "dark";
            else mode = "system";
            requireContext()
                    .getSharedPreferences(App.PREFS, Context.MODE_PRIVATE)
                    .edit().putString(App.KEY_THEME, mode).apply();
            App.applyTheme(mode);
        });
    }
}
