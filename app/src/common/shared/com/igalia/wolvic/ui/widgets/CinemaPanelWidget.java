package com.igalia.wolvic.ui.widgets;

import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.igalia.wolvic.R;
import com.igalia.wolvic.VRBrowserActivity;
import com.igalia.wolvic.browser.SettingsStore;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

final class CinemaPanelWidget extends UIWidget {
    private final VRBrowserActivity activity;
    private final SettingsStore settings;
    private final SeekBar scale, arc, depth;
    private CinemaQuality quality;
    private enum Page { HOME, QUALITY, DOWNLOAD, VIDEOS }
    private Page page = Page.HOME;
    private CinemaLibrary library;
    private CinemaDownloads downloads;
    private final Map<Integer, Button> scalePresets = new HashMap<>();
    private final Map<Integer, Button> arcPresets = new HashMap<>();
    private final Map<Integer, Button> depthPresets = new HashMap<>();
    private WindowWidget window;
    private AutoDepthWidget stereo;
    private final Runnable reportError;
    private int revision;
    private int loopRequest;
    private final Button repeat;
    private boolean dragging, movingPanel;

    CinemaPanelWidget(VRBrowserActivity context, Runnable manualResize, Runnable onError) {
        super(context);
        activity = context;
        reportError = onError;
        settings = SettingsStore.getInstance(context);
        inflate(context, R.layout.cinema_panel, this);
        findViewById(R.id.cinema_grip).setOnTouchListener((grip, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    movingPanel = true;
                    grip.setPressed(true);
                    mWidgetManager.startWidgetMove(this, WidgetManagerDelegate.WIDGET_MOVE_BEHAVIOUR_PANEL);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    finishPanelMove();
                    break;
            }
            return true;
        });
        findViewById(R.id.cinema_center).setOnClickListener(v -> {
            centerPanel();
            mWidgetManager.updateWidget(this);
        });
        repeat = findViewById(R.id.cinema_repeat);
        repeat.setOnClickListener(v -> updateLoop(true));
        scale = findViewById(R.id.cinema_scale_slider);
        arc = findViewById(R.id.cinema_arc_slider);
        configure(scale, 55, i -> setScale((i + 5) / 10f));
        configure(arc, 36, i -> setArc(i * 5));
        for (int factor : new int[]{1, 2, 3, 4, 5, 6}) {
            scalePresets.put(factor * 10, preset(R.id.cinema_scale_buttons, "×" + factor, () -> setScale(factor)));
        }
        for (int angle : new int[]{0, 60, 90, 120, 150, 180}) {
            arcPresets.put(angle, preset(R.id.cinema_arc_buttons, angle == 0 ? context.getString(R.string.cinema_flat)
                    : angle + "°", () -> setArc(angle)));
        }
        depth = findViewById(R.id.depth_slider);
        configure(depth, DepthStrength.MAX_PROGRESS, progress -> setDepth(DepthStrength.percent(progress)));
        depth.setProgress(DepthStrength.progress(settings.getDepthPercent(DepthStrength.STANDARD)));
        findViewById(R.id.depth_toggle).setOnClickListener(v -> {
            if (stereo == null) enableStereo();
            else stopStereo();
        });
        depthPreset(R.id.depth_soft, DepthStrength.SUBTLE);
        depthPreset(R.id.depth_normal, DepthStrength.STANDARD);
        depthPreset(R.id.depth_strong, DepthStrength.STRONG);
        library = new CinemaLibrary(findViewById(R.id.video_library));
        downloads = new CinemaDownloads(findViewById(R.id.download_controls), library::playStream);
        findViewById(R.id.cinema_home).setOnClickListener(v -> navigate(Page.HOME));
        findViewById(R.id.cinema_quality).setOnClickListener(v -> navigate(Page.QUALITY));
        findViewById(R.id.cinema_videos).setOnClickListener(v -> navigate(Page.VIDEOS));
        findViewById(R.id.cinema_download).setOnClickListener(v -> navigate(Page.DOWNLOAD));
        findViewById(R.id.cinema_help).setOnClickListener(v ->
                showGuide(findViewById(R.id.cinema_guide).getVisibility() != VISIBLE));
        findViewById(R.id.cinema_done).setOnClickListener(v -> onDismiss());
        findViewById(R.id.cinema_frame).setOnClickListener(v -> {
            onDismiss();
            stopStereo();
            manualResize.run();
        });
        findViewById(R.id.cinema_reset).setOnClickListener(v -> {
            if (page == Page.VIDEOS) {
                library.display(true);
                return;
            }
            if (page == Page.DOWNLOAD) {
                downloads.reset();
                return;
            }
            stopStereo();
            quality.reset();
            setDepth(DepthStrength.STANDARD);
            setScale(1);
            setArc(0);
        });
    }

    private void centerPanel() {
        mWidgetPlacement.translationX = 0;
        mWidgetPlacement.translationY = 0;
    }

    private void finishPanelMove() {
        if (!movingPanel) return;
        movingPanel = false;
        findViewById(R.id.cinema_grip).setPressed(false);
        mWidgetManager.finishWidgetMove();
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

    private Button preset(int row, String label, Runnable apply) {
        LinearLayout parent = findViewById(row);
        Button button = (Button) activity.getLayoutInflater().inflate(R.layout.cinema_preset, parent, false);
        button.setText(label);
        button.setOnClickListener(v -> apply.run());
        parent.addView(button);
        return button;
    }

    private void depthPreset(int id, int percent) {
        Button button = findViewById(id);
        button.setOnClickListener(v -> chooseDepth(percent));
        depthPresets.put(percent, button);
    }

    private static void highlight(Map<Integer, Button> presets, int value) {
        presets.forEach((key, button) -> button.setSelected(key == value));
    }

    private void navigate(Page next) {
        page = next;
        showGuide(false);
    }

    private void showGuide(boolean guide) {
        boolean advanced = page == Page.QUALITY;
        boolean downloading = page == Page.DOWNLOAD;
        boolean videos = page == Page.VIDEOS;
        findViewById(R.id.cinema_home).setSelected(page == Page.HOME);
        findViewById(R.id.cinema_videos).setSelected(videos);
        findViewById(R.id.cinema_frame).setVisibility(videos ? GONE : VISIBLE);
        ((Button) findViewById(R.id.cinema_reset)).setText(videos ? R.string.library_refresh : R.string.cinema_reset);
        library.display(videos && !guide);
        TextView instructions = findViewById(R.id.cinema_guide);
        instructions.setText(videos ? R.string.library_help : downloading ? R.string.offline_help : advanced ? R.string.quality_guide : R.string.cinema_guide);
        instructions.setVisibility(guide ? VISIBLE : GONE);
        Button options = findViewById(R.id.cinema_quality);
        options.setSelected(advanced);
        Button download = findViewById(R.id.cinema_download);
        download.setVisibility(window.canStreamDepth() ? VISIBLE : GONE);
        download.setSelected(downloading);
        downloads.display(downloading && !guide ? window : null);
        findViewById(R.id.quality_controls).setVisibility(advanced && !guide ? VISIBLE : GONE);
        findViewById(R.id.depth_options).setVisibility(!guide && page == Page.HOME && window.canStreamDepth() ? VISIBLE : GONE);
        findViewById(R.id.cinema_controls).setVisibility(guide || page != Page.HOME ? GONE : VISIBLE);
        ((Button) findViewById(R.id.cinema_help)).setText(guide ? R.string.cinema_back : R.string.cinema_help);
    }

    @Override
    protected void initializeWidgetPlacement(WidgetPlacement p) {
        p.width = 640;
        p.height = 646;
        p.followParentCurvature = false;
        p.visible = false;
        p.cylinder = false;
        p.layerPriority = 1;
    }

    void open(WindowWidget target) {
        if (isVisible()) return;
        window = target;
        updateLoop(false);
        centerPanel();
        page = Page.HOME;
        if (quality == null) {
            quality = new CinemaQuality(findViewById(R.id.quality_controls),
                    Math.round(settings.getWindowWidth() * target.getPlacement().textureScale),
                    this::restartStereo, () -> {
                        if (stereo != null) {
                            stereo.convergence = quality.plane();
                            stereo.foregroundGain = quality.foregroundGain();
                        }
                    }, mode -> {
                        if (stereo != null) stereo.quality = mode;
                    }, this::setDepth);
        }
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

    private void updateLoop(boolean toggle) {
        int request = ++loopRequest;
        if (!window.isFullScreen() || window.getSession().isPrivateMode()
                || window.getSession().getWSession() == null) {
            repeat.setVisibility(INVISIBLE);
            return;
        }
        repeat.setVisibility(VISIBLE);
        repeat.setEnabled(false);
        repeat.setSelected(false);
        repeat.setText(R.string.cinema_repeat);
        window.getSession().getWSession().fullscreenLoop(toggle, enabled -> {
            if (request != loopRequest) return;
            repeat.setEnabled(true);
            repeat.setSelected(Boolean.TRUE.equals(enabled));
            repeat.setText(enabled == null ? R.string.cinema_repeat_unavailable
                    : enabled ? R.string.cinema_repeat_on : R.string.cinema_repeat_off);
        });
    }

    @Override
    public void hide(int flags) {
        loopRequest++;
        finishPanelMove();
        revision++;
        dragging = false;
        downloads.display(null);
        library.display(false);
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
        int tenths = Math.round(value * 10);
        scale.setProgress(tenths - 5);
        highlight(scalePresets, tenths);
        ((TextView) findViewById(R.id.cinema_scale_label)).setText(activity.getString(R.string.cinema_scale, value));
    }

    private void setScale(float value) {
        revision++;
        activity.setCinemaScale(value);
        displayScale(value);
    }

    private void displayArc(boolean enabled, int degrees) {
        // Automatic curvature has no fixed angle preset.
        highlight(arcPresets, enabled && degrees == 0 ? -1 : enabled ? degrees : 0);
        arc.setProgress(enabled ? degrees / 5 : 0);
        TextView label = findViewById(R.id.cinema_arc_label);
        if (!enabled) label.setText(R.string.cinema_flat_label);
        else if (degrees == 0) label.setText(R.string.cinema_auto);
        else label.setText(activity.getString(R.string.cinema_arc, degrees));
    }

    private void updateDepthLabel() {
        int percent = DepthStrength.percent(depth.getProgress());
        ((TextView) findViewById(R.id.depth_status)).setText(activity.getString(
                R.string.depth_status, percent, activity.getString(stereo == null ? R.string.depth_off : R.string.depth_on)));
        if (quality != null) quality.displayStrength(percent);
        Button toggle = findViewById(R.id.depth_toggle);
        toggle.setText(stereo == null ? R.string.depth_enable : R.string.depth_disable);
        toggle.setSelected(stereo != null);
        highlight(depthPresets, stereo == null ? -1 : percent);
    }

    private void setDepth(int percent) {
        depth.setProgress(DepthStrength.progress(percent));
        if (stereo != null) stereo.strength = DepthStrength.shift(percent);
        settings.setDepthPercent(percent);
        updateDepthLabel();
    }

    private void chooseDepth(int percent) {
        setDepth(percent);
        if (stereo == null) enableStereo();
    }

    private void restartStereo() {
        if (stereo == null) return;
        stopStereo();
        enableStereo();
    }

    private void enableStereo() {
        float shift = DepthStrength.shift(DepthStrength.percent(depth.getProgress()));
        stereo = new AutoDepthWidget(window, shift, quality.plane(), quality.profile(), () -> {
            stopStereo();
            reportError.run();
        });
        stereo.foregroundGain = quality.foregroundGain();
        stereo.start();
        updateDepthLabel();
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
