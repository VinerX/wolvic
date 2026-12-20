package com.igalia.wolvic.ui.widgets;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.igalia.wolvic.R;
import com.igalia.wolvic.browser.CinemaSettings;
import com.igalia.wolvic.browser.SettingsStore;
import com.igalia.wolvic.browser.engine.Session;

import org.json.JSONObject;

import java.util.UUID;

final class CinemaDownloads extends CinemaControls {
    private static final int[] HEIGHTS = {0, 1080, 1440, 2160};
    private static final int[][] TEMPLATES = {{0,0,0}, {2,2,0}, {0,0,1}, {2,2,2}};
    private final SharedPreferences prefs;
    private final CinemaQueue queue;
    private final LinearLayout templates, heights, models, stereo;
    private final Button submit, cancel;
    private final java.util.function.Consumer<JSONObject> playStream;
    private final TextView status;
    private WindowWidget window;
    private int height, model, depth, mode;
    private String job;
    private boolean sending;
    private int generation;

    CinemaDownloads(LinearLayout panel, java.util.function.Consumer<JSONObject> playStream) {
        super(panel);
        this.playStream = playStream;
        prefs = context.getSharedPreferences("offline_video", Context.MODE_PRIVATE);
        queue = new CinemaQueue(context);
        job = prefs.getString("job", "");
        label(text(R.string.offline_template));
        templates = choices(new String[]{text(R.string.offline_original), "2D 1440p", "3D SBS",
                "3D 1440p"}, -1, this::template);
        label(text(R.string.offline_resolution));
        heights = choices(new String[]{text(R.string.offline_source), "1080p", "1440p", "2160p"}, -1,
                i -> { height = i; save(); });
        label(text(R.string.offline_up));
        models = choices(new String[]{text(R.string.depth_off), "AnimeVideo v3", "RealESRGAN ×2"}, -1,
                i -> { model = i; save(); });
        label(text(R.string.offline_depth));
        stereo = choices(new String[]{"2D", "3D · Small", "3D · Base"}, -1,
                i -> { depth = i; save(); });
        mode = prefs.getInt("mode", 1);
        choices(new String[]{text(R.string.library_pc), text(R.string.library_both),
                text(R.string.library_stream)}, mode, i -> {
            mode = i;
            prefs.edit().putInt("mode", i).apply();
        });
        status = label(text(R.string.offline_notice));
        status.setTextSize(15);
        status.getLayoutParams().height = dp(54);
        LinearLayout actions = row();
        submit = button(actions, text(R.string.offline_add));
        cancel = button(actions, text(R.string.offline_cancel));
        submit.setOnClickListener(v -> enqueue());
        configureAction(null);
        height = prefs.getInt("height", 0);
        model = prefs.getInt("model", 0);
        depth = prefs.getInt("depth", 0);
        save();
        for (int i = 0; i < panel.getChildCount(); i++) {
            View child = panel.getChildAt(i);
            child.getLayoutParams().height = dp(child == status ? 46 : child instanceof TextView ? 26 : 46);
        }
    }

    private void configureAction(JSONObject stream) {
        cancel.setText(stream == null ? R.string.offline_cancel : R.string.library_stream);
        cancel.setOnClickListener(v -> {
            if (stream == null) query("cancel");
            else playStream.accept(stream);
        });
    }

    private void save() {
        prefs.edit().putInt("height", height).putInt("model", model).putInt("depth", depth).apply();
        select(heights, height);
        select(models, model);
        select(stereo, depth);
        int preset = -1;
        for (int i = 0; i < TEMPLATES.length; ++i) {
            int[] row = TEMPLATES[i];
            if (row[0] == height && row[1] == model && row[2] == depth) preset = i;
        }
        select(templates, preset);
    }

    private void template(int i) {
        height = TEMPLATES[i][0];
        model = TEMPLATES[i][1];
        depth = TEMPLATES[i][2];
        save();
    }

    void reset() { template(0); }

    void display(WindowWidget target) {
        generation++;
        window = target;
        panel.removeCallbacks(poll);
        panel.setVisibility(target == null ? View.GONE : View.VISIBLE);
        cancel.setEnabled(false);
        configureAction(null);
        if (target != null && !sending && job.isEmpty()) status.setText(R.string.offline_notice);
        if (target != null && !sending && !job.isEmpty()) query("status");
    }

    private boolean samePlayer(Session session, String page) {
        return window != null && window.canStreamDepth() && window.getSession() == session
                && session.isActive() && page.equals(session.getCurrentUri());
    }

    private void offerPage(Session session, String page, int ticket) {
        android.net.Uri uri = android.net.Uri.parse(page);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443) || page.length() > 8192) {
            status.setText(R.string.offline_no_source);
            return;
        }
        status.setText(R.string.offline_offer_page);
        cancel.setText(R.string.offline_confirm_page);
        cancel.setEnabled(true);
        cancel.setOnClickListener(v -> {
            if (sending || ticket != generation) return;
            if (!samePlayer(session, page)) {
                cancel.setEnabled(false);
                status.setText(R.string.offline_changed);
                return;
            }
            beginRequest();
            send(uri.buildUpon().fragment(null).build().toString(), options());
        });
    }

    private int downloadError(String reason) {
        switch (reason) {
            case "access": return R.string.offline_denied;
            case "expired": return R.string.offline_expired;
            case "network": return R.string.offline_network;
            case "unsupported": return R.string.offline_unsupported;
            default: return R.string.offline_fetch_failed;
        }
    }

    private int[] options() {
        return new int[]{HEIGHTS[height], model, depth,
                SettingsStore.getInstance(context).getDepthPercent(DepthStrength.STANDARD),
                new CinemaSettings(context).option("pop", 0, -100, 100), mode,
                new CinemaSettings(context).option("foreground", 0, 0, DepthStrength.MAX_FOREGROUND)};
    }

    private int beginRequest() {
        panel.removeCallbacks(poll);
        sending = true;
        submit.setEnabled(false);
        cancel.setEnabled(false);
        configureAction(null);
        status.setText(R.string.offline_resolving);
        return ++generation;
    }

    private void enqueue() {
        if (window == null || !window.canStreamDepth() || sending) return;
        Session session = window.getSession();
        String page = session.getCurrentUri();
        if (session.getWSession() == null || page == null) return;
        int ticket = beginRequest();
        int[] options = options();
        session.getWSession().resolveFullscreenVideo(source -> {
            boolean current = ticket == generation && samePlayer(session, page);
            if (!current || source == null) {
                sending = false;
                submit.setEnabled(true);
                if (!current) {
                    status.setText(R.string.offline_changed);
                } else {
                    offerPage(session, page, ticket);
                }
                return;
            }
            send(source, options);
        });
    }

    private void send(String source, int[] options) {
        String id = UUID.randomUUID().toString();
        queue.request("add", id, source, options, reply -> {
            sending = false;
            submit.setEnabled(true);
            if (reply.optString("state").equals("queued")) {
                job = id;
                prefs.edit().putString("job", job).apply();
            }
            update(reply);
        });
    }

    private final Runnable poll = () -> query("status");

    private void query(String action) {
        if (window == null || job.isEmpty() || sending) return;
        panel.removeCallbacks(poll);
        int ticket = ++generation;
        queue.request(action, job, null, null, reply -> {
            if (ticket == generation) update(reply);
        });
    }

    private void update(JSONObject reply) {
        String state = reply.optString("state");
        int label;
        boolean active = false;
        switch (state) {
            case "queued": label = R.string.offline_queued; active = true; break;
            case "download": label = R.string.offline_fetch; active = true; break;
            case "render": label = R.string.offline_render; active = true; break;
            case "done":
                label = CinemaLibrary.transferLabel(reply);
                active = reply.has("transfer") && !"full".equals(reply.optString("transfer"));
                break;
            case "cancelled": label = R.string.offline_cancelled; break;
            case "space": label = R.string.offline_space; break;
            case "failed": label = R.string.offline_failed; break;
            case "busy": label = R.string.offline_busy; break;
            case "missing": label = R.string.offline_notice; break;
            default: label = R.string.offline_disconnected;
        }
        int percent = reply.optInt("progress", -1);
        String progress = percent >= 0 ? " · " + percent + "%" : "";
        status.setText(text(label) + progress);
        boolean stream = "done".equals(state) && reply.optInt("mode", -1) == 2 && reply.has("size");
        configureAction(stream ? reply : null);
        cancel.setEnabled(stream || (active && !"done".equals(state)));
        if ("failed".equals(state) && reply.has("reason") && window != null && window.canStreamDepth()) {
            Session session = window.getSession();
            String page = session.getCurrentUri();
            int ticket = generation;
            status.setText(downloadError(reply.optString("reason")));
            cancel.setText(R.string.offline_by_page);
            cancel.setEnabled(true);
            cancel.setOnClickListener(v -> {
                if (ticket == generation && samePlayer(session, page)) {
                    offerPage(session, page, ticket);
                } else {
                    cancel.setEnabled(false);
                    status.setText(R.string.offline_changed);
                }
            });
        }
        if (active && window != null) panel.postDelayed(poll, 1800);
    }
}
