package dev.splitbox;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.util.HashMap;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    private final Map<String, Fragment> fragments = new HashMap<>();
    private String currentTag;

    private MaterialToolbar toolbar;
    private BottomNavigationView bottomNav;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        toolbar = findViewById(R.id.toolbar);
        bottomNav = findViewById(R.id.bottomNav);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root), (v, insets) -> {
            androidx.core.graphics.Insets bars =
                    insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_install) show("install");
            else if (id == R.id.nav_apps) show("apps");
            else show("about");
            return true;
        });

        if (savedInstanceState == null) {
            bottomNav.setSelectedItemId(R.id.nav_install);
        } else {
            for (Fragment f : getSupportFragmentManager().getFragments()) {
                if (f != null && f.getTag() != null) {
                    fragments.put(f.getTag(), f);
                    getSupportFragmentManager().beginTransaction().remove(f).commitNow();
                }
            }
            fragments.clear();
            currentTag = null;
            int id = bottomNav.getSelectedItemId();
            bottomNav.setOnItemSelectedListener(null);
            bottomNav.setSelectedItemId(id == 0 ? R.id.nav_install : id);
            bottomNav.setOnItemSelectedListener(item -> {
                int itemId = item.getItemId();
                if (itemId == R.id.nav_install) show("install");
                else if (itemId == R.id.nav_apps) show("apps");
                else show("about");
                return true;
            });
            // Re-selecting an already-selected item does not fire the
            // listener, so after a rotation the tab would stay blank until
            // the user taps a DIFFERENT item. Render it explicitly.
            if (currentTag == null) {
                show(id == R.id.nav_apps ? "apps"
                        : id == R.id.nav_install ? "install" : "about");
            }
        }
    }

    private void show(String tag) {
        if (tag.equals(currentTag)) return;
        Fragment f = fragments.get(tag);
        FragmentTransaction t = getSupportFragmentManager().beginTransaction()
                .setReorderingAllowed(true);
        if (f == null) {
            f = create(tag);
            fragments.put(tag, f);
            t.add(R.id.container, f, tag);
        }
        if (currentTag != null) {
            Fragment old = fragments.get(currentTag);
            if (old != null) t.hide(old);
        }
        t.show(f).commit();
        currentTag = tag;
        toolbar.setTitle(titleFor(tag));
    }

    private Fragment create(String tag) {
        switch (tag) {
            case "apps":  return new AppsFragment();
            case "about": return new AboutFragment();
            default:      return new InstallFragment();
        }
    }

    private String titleFor(String tag) {
        switch (tag) {
            case "apps":  return getString(R.string.tab_apps);
            case "about": return getString(R.string.tab_about);
            default:      return getString(R.string.tab_install);
        }
    }
}
