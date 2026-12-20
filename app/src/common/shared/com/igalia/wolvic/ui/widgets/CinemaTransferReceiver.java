package com.igalia.wolvic.ui.widgets;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.PersistableBundle;
import java.util.UUID;

// Only ADB shell may notify this receiver. The paired server must also confirm the copy.
public final class CinemaTransferReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String id = intent.getStringExtra("id");
        if (id == null) return;
        try {
            UUID key = UUID.fromString(id);
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            int jobId = key.hashCode() & Integer.MAX_VALUE;
            if (scheduler.getPendingJob(jobId) != null) return;
            PersistableBundle args = new PersistableBundle();
            args.putString("id", key.toString());
            scheduler.schedule(new JobInfo.Builder(jobId,
                    new ComponentName(context, CinemaTransferService.class))
                    .setOverrideDeadline(0).setExtras(args).build());
        } catch (IllegalArgumentException ignored) {}
    }
}
