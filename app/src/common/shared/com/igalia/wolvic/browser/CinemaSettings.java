package com.igalia.wolvic.browser;

import android.content.Context;
import android.content.SharedPreferences;

public final class CinemaSettings {
    private final SharedPreferences preferences;

    public CinemaSettings(Context context) {
        preferences = context.getSharedPreferences("cinema", Context.MODE_PRIVATE);
    }

    public int surfaceWidth() {
        int width = preferences.getInt("surface", 0);
        switch (width) {
            case 1280: case 1920: case 2560: case 3840: return width;
            default: return 0;
        }
    }

    public void surfaceWidth(int width) {
        preferences.edit().putInt("surface", width).apply();
    }

    public int option(String key, int fallback, int min, int max) {
        int value = preferences.getInt(key, fallback);
        return value < min || value > max ? fallback : value;
    }

    public void save(String key, int value) {
        preferences.edit().putInt(key, value).apply();
    }

    public void reset() {
        preferences.edit().clear().apply();
    }
}
