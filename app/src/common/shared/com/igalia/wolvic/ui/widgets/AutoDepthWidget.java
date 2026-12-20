package com.igalia.wolvic.ui.widgets;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;

import com.igalia.wolvic.browser.api.WResult;
import com.igalia.wolvic.browser.engine.Session;

import java.nio.ByteBuffer;
import java.util.Arrays;

final class AutoDepthWidget extends UIWidget {
    private static final String TAG = "AutoDepth";
    private static final int EYE_WIDTH = 1920;
    private static final int FRAME_MS = 33;
    private final WindowWidget window;
    private final Session session;
    private final String uri;
    private final Runnable error;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread(TAG);
    private final Handler worker;
    private final DepthStream stream;
    private final DepthProfile profile;
    private final StereoRenderer renderer = new StereoRenderer();
    private final Timings timings = new Timings();
    private final Runnable timeout = () -> fail(new IllegalStateException("Frame timeout"));
    private volatile boolean stopped;
    private boolean bound, added;
    private int pending;
    volatile float strength, convergence, foregroundGain;
    volatile int quality;

    AutoDepthWidget(WindowWidget target, float amount, float plane, DepthProfile profile, Runnable onError) {
        super(target.getContext());
        window = target;
        error = onError;
        strength = amount;
        convergence = plane;
        this.profile = profile;
        quality = profile.quality;
        stream = new DepthStream(profile);
        session = target.getSession();
        uri = session.getCurrentUri();
        WidgetPlacement p = mWidgetPlacement;
        WidgetPlacement parent = target.getPlacement();
        p.parentHandle = target.getHandle();
        p.worldWidth = parent.worldWidth;
        p.cylinder = parent.cylinder;
        p.translationZ = WidgetPlacement.unitFromMeters(.005f);
        p.width = EYE_WIDTH * 2;
        p.height = Math.round((float) EYE_WIDTH * parent.textureHeight() / parent.textureWidth());
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    @Override protected void initializeWidgetPlacement(WidgetPlacement p) {
        p.density = p.textureScale = 1;
        p.cinemaScreen = p.stereoOverlay = p.layer = true;
        p.showPointer = false;
    }

    private boolean allowed() {
        return !stopped && !window.isReleased() && window.isVisible() && window.canStreamDepth()
                && window.getSession() == session && session.isActive()
                && uri.equals(session.getCurrentUri()) && mWidgetManager.getFocusedWindow() == window;
    }

    void start() {
        if (!allowed()) {
            error.run();
            return;
        }
        ui.postDelayed(timeout, 18000);
        worker.post(() -> {
            try {
                stream.connect();
                ui.post(() -> {
                    if (allowed()) {
                        added = true;
                        mWidgetManager.addWidget(this);
                    } else if (!stopped) {
                        error.run();
                    }
                });
            } catch (Exception ex) { fail(ex); }
        });
    }

    @Override public void setSurface(Surface surface, int width, int height, Runnable firstDraw) {
        if (stopped) return;
        if (surface == null || bound) {
            fail(new IllegalStateException("Surface changed"));
            return;
        }
        bound = true;
        worker.post(() -> {
            if (stopped) return;
            try {
                renderer.open(getResources(), surface, width, height);
                ui.post(() -> capture(firstDraw));
            } catch (Exception ex) { fail(ex); }
        });
    }

    private void capture(Runnable firstDraw) {
        if (stopped) return;
        if (!allowed()) {
            error.run();
            return;
        }
        if (pending >= 2) {
            ui.postDelayed(() -> capture(firstDraw), 5);
            return;
        }
        long begin = SystemClock.elapsedRealtime();
        try {
            WResult<Bitmap> result = session.captureVideoFrame(EYE_WIDTH);
            if (result == null) throw new IllegalStateException("No display");
            pending++;
            result.then(bitmap -> {
                if (bitmap == null) throw new IllegalStateException("Empty frame");
                if (!allowed()) {
                    bitmap.recycle();
                    if (!stopped) error.run();
                    return null;
                }
                long captured = SystemClock.elapsedRealtime();
                worker.post(() -> process(bitmap, begin, captured, firstDraw));
                ui.postDelayed(() -> capture(null), Math.max(1, FRAME_MS - (captured - begin)));
                return null;
            }).exceptionally(ex -> { fail(ex); return null; });
        } catch (Exception ex) { fail(ex); }
    }

    private void process(Bitmap frame, long begin, long captured, Runnable firstDraw) {
        try {
            if (stopped) return;
            long sent = SystemClock.elapsedRealtime();
            ByteBuffer depth = stream.predict(frame);
            long received = SystemClock.elapsedRealtime();
            if (stopped) return;
            renderer.draw(frame, depth, profile, strength, convergence, foregroundGain, quality);
            long end = SystemClock.elapsedRealtime();
            timings.add(end, captured - begin, received - sent, end - begin);
            ui.post(() -> {
                pending--;
                if (stopped) return;
                if (firstDraw != null) firstDraw.run();
                ui.removeCallbacks(timeout);
                ui.postDelayed(timeout, 1500);
            });
        } catch (Exception ex) {
            fail(ex);
        } finally {
            frame.recycle();
        }
    }

    private void fail(Throwable ex) {
        ui.post(() -> {
            if (!stopped) {
                Log.w(TAG, "Stereo stopped", ex);
                error.run();
            }
        });
    }

    void stop() {
        if (stopped) return;
        stopped = true;
        ui.removeCallbacksAndMessages(null);
        if (added) mWidgetManager.removeWidget(this);
        worker.post(() -> {
            if (bound) renderer.close();
            stream.close();
            thread.quitSafely();
        });
        releaseWidget();
    }

    private static final class Timings {
        final long[] capture = new long[90], bridge = new long[90], total = new long[90];
        long start;
        int n;
        void add(long now, long read, long predict, long elapsed) {
            if (start == 0) { start = now; return; }
            capture[n] = read;
            bridge[n] = predict;
            total[n++] = elapsed;
            if (n == total.length) {
                Arrays.sort(capture);
                Arrays.sort(bridge);
                Arrays.sort(total);
                Log.i(TAG, "fps=" + 1000f*n/(now-start) + " capture=" + capture[n/2]
                        + " bridge=" + bridge[n/2] + " total=" + total[n/2] + " p95=" + total[85]);
                n = 0;
                start = now;
            }
        }
    }
}
