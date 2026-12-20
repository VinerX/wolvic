package com.igalia.wolvic.ui.widgets;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

final class CinemaFiles {
    static final String DIRECTORY = Environment.DIRECTORY_MOVIES + "/Wolvic/";
    private final ContentResolver resolver;
    private final SharedPreferences index;
    private final CinemaQueue pc;

    CinemaFiles(Context context) {
        resolver = context.getContentResolver();
        index = context.getSharedPreferences("cinema_files", Context.MODE_PRIVATE);
        pc = new CinemaQueue(context);
    }

    static String mime(String extension) {
        if ("mkv".equals(extension)) return "video/x-matroska";
        if ("ts".equals(extension)) return "video/mp2ts";
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return type != null && type.startsWith("video/") ? type : "video/mp4";
    }

    static String name(JSONObject item) {
        return item.optString("name") + (item.optBoolean("sbs") ? ".SBS." : ".") + item.optString("ext");
    }

    List<JSONObject> local() {
        List<JSONObject> items = new ArrayList<>();
        for (String id : index.getAll().keySet()) {
            try {
                JSONObject info = new JSONObject(index.getString(id, ""));
                try (ParcelFileDescriptor file = resolver.openFileDescriptor(Uri.parse(info.getString("uri")), "r")) {
                    if (file != null && file.getStatSize() == info.getLong("size")) items.add(info);
                }
            } catch (Exception missing) {
                // Storage can be temporarily unavailable.
            }
        }
        return items;
    }

    void delete(String id) throws Exception {
        JSONObject item = new JSONObject(index.getString(id, ""));
        if (resolver.delete(Uri.parse(item.getString("uri")), null, null) != 1) throw new IOException();
        index.edit().remove(id).apply();
        pc.request("local_removed", id, null, null, ignored -> {});
    }

    void copy(String id, BooleanSupplier stopped) throws Exception {
        JSONObject item = pc.sync("info", id);
        if (!item.has("transfer") || !id.equals(item.getString("id"))) return;
        long size = item.getLong("size");
        if (size <= 0 || !name(item).matches("[0-9]{8}-[0-9]{6}-[a-f0-9]{8}(\\.SBS)?\\.[a-zA-Z0-9]{2,5}"))
            throw new IOException();
        for (JSONObject existing : local()) {
            if (id.equals(existing.optString("id"))) {
                pc.sync("copied", id);
                return;
            }
        }
        if (Environment.getExternalStorageDirectory().getUsableSpace() - size < 1024L * 1024 * 1024) {
            pc.sync("full", id);
            return;
        }
        pc.sync("copying", id);
        ContentValues meta = new ContentValues();
        meta.put(MediaStore.Video.Media.DISPLAY_NAME, name(item));
        meta.put(MediaStore.Video.Media.MIME_TYPE, mime(item.getString("ext")));
        meta.put(MediaStore.Video.Media.RELATIVE_PATH, DIRECTORY);
        meta.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, meta);
        if (uri == null) throw new IOException();
        boolean published = false;
        try {
            try (ParcelFileDescriptor file = resolver.openFileDescriptor(uri, "w")) {
                if (file == null) throw new IOException();
                try (ParcelFileDescriptor.AutoCloseOutputStream out =
                             new ParcelFileDescriptor.AutoCloseOutputStream(file)) {
                    byte[] data = new byte[4 * 1024 * 1024];
                    long last = android.os.SystemClock.elapsedRealtime();
                    for (long offset = 0; offset < size;) {
                        if (stopped.getAsBoolean()) throw new IOException("Job interrupted");
                        int count = (int) Math.min(data.length, size - offset);
                        pc.read(id, offset, data, count);
                        out.write(data, 0, count);
                        offset += count;
                        if (android.os.SystemClock.elapsedRealtime() - last > 15000) {
                            pc.sync("copying", id);
                            last = android.os.SystemClock.elapsedRealtime();
                        }
                    }
                    out.flush();
                    if (file.getStatSize() != size) throw new IOException("Incomplete transfer");
                }
            }
            meta.clear();
            meta.put(MediaStore.Video.Media.IS_PENDING, 0);
            if (resolver.update(uri, meta, null, null) != 1) throw new IOException();
            item.remove("transfer");
            item.put("uri", uri.toString());
            if (!index.edit().putString(id, item.toString()).commit()) throw new IOException();
            published = true;
            pc.sync("copied", id);
        } finally {
            if (!published) resolver.delete(uri, null, null);
        }
    }
}
