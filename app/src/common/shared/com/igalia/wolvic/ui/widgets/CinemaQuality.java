package com.igalia.wolvic.ui.widgets;

import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.igalia.wolvic.R;
import com.igalia.wolvic.browser.CinemaSettings;

import java.util.function.IntConsumer;

final class CinemaQuality extends CinemaControls {
    private static final int[] SURFACES = {0, 1280, 1920, 2560, 3840};
    private final CinemaSettings settings;
    private final Runnable reconnect, movePlane;
    private final IntConsumer setQuality;
    private final int activeWidth;
    private int index, flags, quality, pop;
    private TextView popLabel;
    private SeekBar slider;
    private LinearLayout planes;

    CinemaQuality(LinearLayout panel, int activeWidth, Runnable reconnect, Runnable movePlane, IntConsumer setQuality) {
        super(panel);
        settings = new CinemaSettings(context);
        this.activeWidth = activeWidth;
        this.reconnect = reconnect;
        this.movePlane = movePlane;
        this.setQuality = setQuality;
        load();
    }

    private void load() {
        index = settings.option("map", 1, 0, DepthProfile.WIDTHS.length - 1);
        flags = settings.option("filters", DepthProfile.EDGES | DepthProfile.STABILIZE, 0, 7);
        quality = settings.option("quality", 1, 0, 2);
        pop = settings.option("pop", 0, -100, 100);
        panel.removeAllViews();
        label(context.getString(R.string.surface_active, activeWidth));
        String[] widths = new String[SURFACES.length];
        int selected = 0;
        for (int i = 0; i < widths.length; i++) {
            widths[i] = i == 0 ? text(R.string.surface_default) : String.valueOf(SURFACES[i]);
            if (settings.surfaceWidth() == SURFACES[i]) selected = i;
        }
        choices(widths, selected, i -> settings.surfaceWidth(SURFACES[i]));
        label(text(R.string.surface_map));
        String[] sizes = new String[DepthProfile.WIDTHS.length];
        for (int i = 0; i < sizes.length; i++) sizes[i] = String.valueOf(DepthProfile.WIDTHS[i]);
        choices(sizes, index, i -> {
            if (index == i) return;
            settings.save("map", index = i);
            reconnect.run();
        });
        choices(new String[]{text(R.string.stereo_fast), text(R.string.stereo_balanced),
                text(R.string.stereo_cinema)}, quality, i -> {
            if (quality == i) return;
            settings.save("quality", quality = i);
            setQuality.accept(i);
        });
        LinearLayout filters = row();
        toggle(filters, DepthProfile.EDGES, text(R.string.stereo_edges), null);
        toggle(filters, DepthProfile.STABILIZE, text(R.string.stereo_stable), null);
        toggle(filters, DepthProfile.BASE, "Base", "Small");
        popLabel = label("");
        slider = new SeekBar(context);
        panel.addView(slider, -1, dp(40));
        slider.setMax(40);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user) setPop(value * 5 - 100);
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        planes = choices(new String[]{text(R.string.stereo_behind), text(R.string.stereo_center),
                text(R.string.stereo_front)}, -1, i -> setPop((i - 1) * 60));
        displayPop();
        TextView warning = label(text(R.string.stereo_warning));
        warning.getLayoutParams().height = dp(50);
        warning.setTextSize(15);
    }

    private void toggle(LinearLayout row, int mask, String on, String off) {
        boolean enabled = (flags & mask) != 0;
        Button button = button(row, enabled || off == null ? on : off);
        button.setSelected(enabled);
        button.setOnClickListener(v -> {
            flags ^= mask;
            settings.save("filters", flags);
            button.setSelected((flags & mask) != 0);
            if (off != null) button.setText(button.isSelected() ? on : off);
            reconnect.run();
        });
    }

    private void setPop(int value) {
        settings.save("pop", pop = value);
        displayPop();
        movePlane.run();
    }

    private void displayPop() {
        slider.setProgress((pop + 100) / 5);
        popLabel.setText(context.getString(R.string.stereo_pop, pop));
        select(planes, pop % 60 == 0 ? pop / 60 + 1 : -1);
    }

    float plane() { return DepthProfile.convergence(pop); }
    DepthProfile profile() { return new DepthProfile(index, flags, quality); }
    void reset() {
        settings.reset();
        load();
    }
}
