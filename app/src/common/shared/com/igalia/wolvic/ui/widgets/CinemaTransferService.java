package com.igalia.wolvic.ui.widgets;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.util.Log;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class CinemaTransferService extends JobService {
    private static final ExecutorService COPIES = Executors.newSingleThreadExecutor();
    private final Set<JobParameters> active = ConcurrentHashMap.newKeySet();

    @Override public boolean onStartJob(JobParameters params) {
        active.add(params);
        COPIES.execute(() -> {
            String id = params.getExtras().getString("id");
            try {
                if (active.contains(params)) new CinemaFiles(this).copy(id, () -> !active.contains(params));
            } catch (Exception ex) {
                Log.w("CinemaTransfer", "Copy interrupted " + ex.getClass().getSimpleName());
                try { new CinemaQueue(this).sync("retry", id); } catch (Exception ignored) {}
            } finally {
                if (active.remove(params)) jobFinished(params, false);
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        active.remove(params);
        return false;
    }
}
