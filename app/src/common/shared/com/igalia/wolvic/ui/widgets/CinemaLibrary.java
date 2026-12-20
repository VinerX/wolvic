package com.igalia.wolvic.ui.widgets;

import android.content.Intent;
import android.net.Uri;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.igalia.wolvic.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class CinemaLibrary extends CinemaControls {
    private static final int PAGE_SIZE = 4;
    private static final ExecutorService DISK = Executors.newSingleThreadExecutor();
    private final CinemaFiles files;
    private final CinemaQueue pc;
    private final Runnable poll = this::refresh;
    private final Map<String, JSONObject> remote = new LinkedHashMap<>();
    private final Map<String, JSONObject> local = new LinkedHashMap<>();
    private final List<String> ids = new ArrayList<>();
    private int page, generation;
    private String previous = "";
    private boolean connected;
    private int error;

    CinemaLibrary(LinearLayout panel) {
        super(panel);
        files = new CinemaFiles(context);
        pc = new CinemaQueue(context);
    }

    void display(boolean show) {
        generation++;
        panel.removeCallbacks(poll);
        panel.setVisibility(show ? View.VISIBLE : View.GONE);
        panel.removeAllViews();
        if (!show) return;
        label(text(R.string.library_videos) + "…");
        error = 0;
        previous = "";
        refresh();
    }

    private void refresh() {
        int ticket = ++generation;
        panel.removeCallbacks(poll);
        DISK.execute(() -> {
            List<JSONObject> stored = files.local();
            panel.post(() -> {
                if (ticket != generation) return;
                pc.request("list", "", null, null, reply -> {
                    if (ticket != generation) return;
                    String snapshot = reply.toString() + stored;
                    if (!snapshot.equals(previous)) {
                        previous = snapshot;
                        local.clear();
                        remote.clear();
                        JSONArray items = reply.optJSONArray("items");
                        connected = items != null;
                        if (items != null) {
                            for (int i = 0; i < items.length(); i++) {
                                JSONObject item = items.optJSONObject(i);
                                if (item != null) remote.put(item.optString("id"), item);
                            }
                        }
                        for (JSONObject item : stored) local.put(item.optString("id"), item);
                        ids.clear();
                        ids.addAll(remote.keySet());
                        for (String id : local.keySet()) if (!remote.containsKey(id)) ids.add(id);
                        draw();
                    }
                    panel.postDelayed(poll, 3000);
                });
            });
        });
    }

    static int transferLabel(JSONObject item) {
        switch (item.optString("transfer")) {
            case "pending": return R.string.library_pending;
            case "copying": return R.string.library_copying;
            case "full": return R.string.library_full;
            case "retry": return R.string.library_retry;
            default: return item.optBoolean("copied") ? R.string.library_copied : R.string.library_ready;
        }
    }

    private String state(JSONObject item) {
        int progress = item.optInt("progress", -1);
        String percent = progress < 0 ? "" : " " + progress + "%";
        switch (item.optString("state")) {
            case "queued": return text(R.string.offline_queued);
            case "download": return text(R.string.offline_fetch) + percent;
            case "render": return text(R.string.offline_render) + percent;
            case "done": return text(item.has("transfer") ? transferLabel(item) : R.string.library_ready);
            case "cancelled": return text(R.string.offline_cancelled);
            default: return text(R.string.library_error);
        }
    }

    private void draw() {
        panel.removeAllViews();
        int pages = Math.max(1, (ids.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        page = Math.min(page, pages - 1);
        String title = text(connected ? R.string.library_videos : R.string.library_unavailable);
        label(error != 0 ? text(error) : title + "   " + (page + 1) + " / " + pages);
        if (ids.isEmpty()) label(text(R.string.library_empty));
        for (int i = page * PAGE_SIZE; i < Math.min(ids.size(), (page + 1) * PAGE_SIZE); i++) {
            String id = ids.get(i);
            JSONObject device = local.get(id), computer = remote.get(id);
            JSONObject item = device == null ? computer : device;
            String detail = device == null ? state(item) : text(R.string.library_copied);
            if (item.has("size")) detail += " · " + Formatter.formatShortFileSize(context, item.optLong("size"));
            TextView line = label(item.optString("name") + (item.optBoolean("sbs") ? "  SBS" : "") + " · " + detail);
            line.setTextSize(15);
            line.setSingleLine();
            LinearLayout actions = row();
            boolean ready = computer != null && computer.has("size");
            if (device != null) {
                button(actions, text(R.string.library_play)).setOnClickListener(v ->
                        play(Uri.parse(device.optString("uri")), device));
            }
            if (ready) {
                Button stream = button(actions, text(R.string.library_stream));
                stream.setSelected(computer.optInt("mode") == 2);
                stream.setOnClickListener(v -> playStream(computer));
                if (device == null) {
                    Button transfer = button(actions, text(R.string.library_copy));
                    transfer.setEnabled(!"copying".equals(computer.optString("transfer")));
                    transfer.setOnClickListener(v -> command("copy", id));
                }
            }
            if (computer != null && ("queued".equals(computer.optString("state"))
                    || "download".equals(computer.optString("state")) || "render".equals(computer.optString("state")))) {
                button(actions, text(R.string.offline_cancel)).setOnClickListener(v -> command("cancel", id));
            } else {
                button(actions, text(R.string.library_remove)).setOnClickListener(v -> remove(id, null));
            }
        }
        if (pages > 1) {
            LinearLayout nav = row();
            Button back = button(nav, "◀"), next = button(nav, "▶");
            back.setEnabled(page > 0);
            next.setEnabled(page + 1 < pages);
            back.setOnClickListener(v -> { page--; draw(); });
            next.setOnClickListener(v -> { page++; draw(); });
        }
    }

    void playStream(JSONObject item) {
        play(CinemaStreamProvider.uri(context, item), item);
    }

    private void play(Uri uri, JSONObject item) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, CinemaFiles.mime(item.optString("ext")))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(Intent.createChooser(intent, text(R.string.library_videos)));
        } catch (RuntimeException e) {
            android.widget.Toast.makeText(context, R.string.library_no_player,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void remove(String id, Boolean fromPC) {
        generation++;
        panel.removeCallbacks(poll);
        panel.removeAllViews();
        JSONObject item = remote.containsKey(id) ? remote.get(id) : local.get(id);
        label(item.optString("name"));
        if (fromPC != null) label(text(fromPC ? R.string.library_remove_pc : R.string.library_remove_local));
        LinearLayout row = row();
        button(row, text(R.string.library_cancel)).setOnClickListener(v -> display(true));
        if (fromPC == null) {
            if (local.containsKey(id)) button(row, text(R.string.library_local_remove))
                    .setOnClickListener(v -> remove(id, false));
            if (remote.containsKey(id)) button(row, text(R.string.library_pc_remove))
                    .setOnClickListener(v -> remove(id, true));
        } else {
            button(row, text(R.string.library_confirm)).setOnClickListener(v -> {
                v.setEnabled(false);
                if (fromPC) command("delete", id);
                else {
                    int ticket = generation;
                    DISK.execute(() -> {
                        try {
                            files.delete(id);
                            panel.post(() -> finish(ticket, true));
                        } catch (Exception ex) {
                            panel.post(() -> finish(ticket, false));
                        }
                    });
                }
            });
        }
    }

    private void command(String action, String id) {
        int ticket = ++generation;
        panel.removeCallbacks(poll);
        pc.request(action, id, null, null, reply -> {
            String state = reply.optString("state");
            finish(ticket, !state.isEmpty() && !"busy".equals(state) && !"failed".equals(state));
        });
    }

    private void finish(int ticket, boolean ok) {
        if (generation != ticket) return;
        error = ok ? 0 : R.string.library_error;
        previous = "";
        refresh();
    }
}
