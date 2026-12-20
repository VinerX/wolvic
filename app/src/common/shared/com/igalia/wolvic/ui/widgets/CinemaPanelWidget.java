package com.igalia.wolvic.ui.widgets;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.igalia.wolvic.R;
import com.igalia.wolvic.VRBrowserActivity;
import com.igalia.wolvic.browser.SettingsStore;

import java.util.function.IntConsumer;

final class CinemaPanelWidget extends UIWidget {
    private final VRBrowserActivity activity;
    private final SettingsStore settings;
    private final SeekBar scale, arc;
    private WindowWidget window;
    private AutoDepthWidget stereo;
    private final Runnable reportError;
    private int revision;
    private boolean dragging;

    CinemaPanelWidget(VRBrowserActivity context, Runnable manualResize, Runnable onError) {
        super(context);
        activity = context;
        reportError = onError;
        settings = SettingsStore.getInstance(context);
        inflate(context, R.layout.cinema_panel, this);
        scale = findViewById(R.id.cinema_scale_slider);
        arc = findViewById(R.id.cinema_arc_slider);
        configure(scale, 55, i -> setScale((i + 5) / 10f));
        configure(arc, 36, i -> setArc(i * 5));
        for (int factor : new int[]{1, 2, 3, 4, 5, 6}) {
            preset(R.id.cinema_scale_buttons, "×" + factor, () -> setScale(factor));
        }
        for (int angle : new int[]{0, 60, 90, 120, 150, 180}) {
            preset(R.id.cinema_arc_buttons, angle == 0 ? context.getString(R.string.cinema_flat)
                    : angle + "°", () -> setArc(angle));
        }
        findViewById(R.id.depth_off).setOnClickListener(v -> chooseDepth(0));
        findViewById(R.id.depth_soft).setOnClickListener(v -> chooseDepth(.006f));
        findViewById(R.id.depth_normal).setOnClickListener(v -> chooseDepth(.012f));
        findViewById(R.id.cinema_help).setOnClickListener(v ->
                showGuide(findViewById(R.id.cinema_guide).getVisibility() != VISIBLE));
        findViewById(R.id.cinema_done).setOnClickListener(v -> onDismiss());
        findViewById(R.id.cinema_frame).setOnClickListener(v -> {
            onDismiss();
            stopStereo();
            manualResize.run();
        });
        findViewById(R.id.cinema_reset).setOnClickListener(v -> {
            stopStereo();
            setScale(1);
            setArc(0);
        });
    }

    private void configure(SeekBar bar, int max, IntConsumer change) {
        bar.setMax(max);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int value, boolean user) {
                if (user) change.accept(value);
            }
            public void onStartTrackingTouch(SeekBar b) { dragging = true; }
            public void onStopTrackingTouch(SeekBar b) { dragging = false; }
        });
    }

    private void preset(int row, String label, Runnable apply) {
        LinearLayout parent = findViewById(row);
        Button button = (Button) activity.getLayoutInflater().inflate(R.layout.cinema_preset, parent, false);
        button.setText(label);
        button.setOnClickListener(v -> apply.run());
        parent.addView(button);
    }

    private void showGuide(boolean guide) {
        findViewById(R.id.cinema_guide).setVisibility(guide ? VISIBLE : GONE);
        findViewById(R.id.depth_options).setVisibility(!guide && window.canStreamDepth() ? VISIBLE : GONE);
        findViewById(R.id.cinema_controls).setVisibility(guide ? GONE : VISIBLE);
        ((Button) findViewById(R.id.cinema_help)).setText(guide ? R.string.cinema_back : R.string.cinema_help);
    }

    @Override
    protected void initializeWidgetPlacement(WidgetPlacement p) {
        p.width = 640;
        p.height = 534;
        p.visible = false;
        p.cylinder = false;
        p.layerPriority = 1;
    }

    void open(WindowWidget target) {
        if (isVisible()) return;
        window = target;
        updateDepthLabel();
        mWidgetPlacement.parentHandle = target.getHandle();
        float distance = -WidgetPlacement.getWindowWorldZ(activity);
        mWidgetPlacement.worldWidth = distance * .64f;
        mWidgetPlacement.translationZ = WidgetPlacement.unitFromMeters(distance * .25f);
        showGuide(false);
        displayArc(settings.isCurvedModeEnabled(), settings.getCinemaArc());
        show(REQUEST_FOCUS);
        refreshScale();
    }

    @Override
    public void hide(int flags) {
        revision++;
        dragging = false;
        removeCallbacks(poll);
        super.hide(flags);
    }

    private final Runnable poll = this::refreshScale;

    private void refreshScale() {
        int request = revision;
        activity.readCinemaScale(value -> {
            if (!isVisible()) return;
            if (request == revision && !dragging) displayScale(value);
            removeCallbacks(poll);
            postDelayed(poll, 250);
        });
    }

    private void displayScale(float value) {
        scale.setProgress(Math.round(value * 10) - 5);
        ((TextView) findViewById(R.id.cinema_scale_label)).setText(activity.getString(R.string.cinema_scale, value));
    }

    private void setScale(float value) {
        revision++;
        activity.setCinemaScale(value);
        displayScale(value);
    }

    private void displayArc(boolean enabled, int degrees) {
        arc.setProgress(enabled ? degrees / 5 : 0);
        TextView label = findViewById(R.id.cinema_arc_label);
        if (!enabled) label.setText(R.string.cinema_flat_label);
        else if (degrees == 0) label.setText(R.string.cinema_auto);
        else label.setText(activity.getString(R.string.cinema_arc, degrees));
    }

    private void updateDepthLabel() {
        int state = stereo == null ? R.string.depth_off :
                stereo.strength < .01f ? R.string.depth_soft : R.string.depth_normal;
        ((TextView) findViewById(R.id.depth_status)).setText(
                activity.getString(R.string.depth_status, activity.getString(state)));
    }

    private void chooseDepth(float amount) {
        if (amount == 0) stopStereo();
        else if (stereo != null) stereo.strength = amount;
        else {
            stereo = new AutoDepthWidget(window, amount, () -> {
                stopStereo();
                reportError.run();
            });
            stereo.start();
        }
        updateDepthLabel();
        onDismiss();
    }

    void stopStereo() {
        if (stereo == null) return;
        stereo.stop();
        stereo = null;
        updateDepthLabel();
    }

    private void setArc(int degrees) {
        if ((degrees > 0) != settings.isCurvedModeEnabled()) stopStereo();
        boolean enabled = degrees > 0;
        if (enabled) settings.setCinemaArc(degrees);
        if (enabled != settings.isCurvedModeEnabled()) {
            settings.setCylinderDensity(enabled ? SettingsStore.CYLINDER_DENSITY_ENABLED_DEFAULT : 0);
        }
        window.getPlacement().cylinder = enabled || !window.isFullScreen();
        window.setIsCurved(enabled);
        mWidgetManager.updateWidget(window);
        mWidgetManager.setCylinderDensity(settings.getCylinderDensity());
        displayArc(enabled, degrees);
    }
}
