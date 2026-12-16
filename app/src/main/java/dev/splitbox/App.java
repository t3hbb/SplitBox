package dev.splitbox;

import android.app.Application;
import android.content.Context;

import androidx.appcompat.app.AppCompatDelegate;

import com.google.android.material.color.DynamicColors;

public class App extends Application {

    public static final String PREFS = "splitbox";
    public static final String KEY_THEME = "theme";

    @Override
    public void onCreate() {
        super.onCreate();
        DynamicColors.applyToActivitiesIfAvailable(this);
        applyTheme(getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_THEME, "system"));
    }

    public static void applyTheme(String mode) {
        int m;
        switch (mode == null ? "system" : mode) {
            case "light": m = AppCompatDelegate.MODE_NIGHT_NO; break;
            case "dark":  m = AppCompatDelegate.MODE_NIGHT_YES; break;
            default:      m = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
        AppCompatDelegate.setDefaultNightMode(m);
    }
}
