package com.igalia.wolvic.ui.widgets;

import android.content.Context;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.DataInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class CinemaQueue {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final File key;
    private final Handler ui = new Handler(Looper.getMainLooper());

    CinemaQueue(Context context) {
        key = new File(context.getFilesDir(), "cinema.key");
    }

    private LocalSocket connect(JSONObject message) throws Exception {
        try (BufferedReader file = new BufferedReader(new InputStreamReader(
                new FileInputStream(key), StandardCharsets.US_ASCII))) {
            message.put("key", file.readLine());
        }
        LocalSocket socket = new LocalSocket();
        try {
            socket.connect(new LocalSocketAddress("wolvic_offline", LocalSocketAddress.Namespace.ABSTRACT));
            int uid = socket.getPeerCredentials().getUid();
            if (uid != 2000 && uid != 0) throw new IOException("ADB required");
            socket.setSoTimeout(8000);
            socket.getOutputStream().write((message + "\n").getBytes(StandardCharsets.UTF_8));
            return socket;
        } catch (Exception ex) {
            socket.close();
            throw ex;
        }
    }

    void read(String id, long offset, byte[] buffer, int count) throws Exception {
        JSONObject message = new JSONObject().put("action", "read").put("id", id)
                .put("offset", offset).put("length", count);
        try (LocalSocket socket = connect(message)) {
            new DataInputStream(socket.getInputStream()).readFully(buffer, 0, count);
        }
    }

    private JSONObject exchange(JSONObject message) throws Exception {
        try (LocalSocket socket = connect(message);
             BufferedReader reader = new BufferedReader(new InputStreamReader(
                     socket.getInputStream(), StandardCharsets.UTF_8))) {
            return new JSONObject(reader.readLine());
        }
    }

    JSONObject sync(String action, String id) throws Exception {
        return exchange(new JSONObject().put("action", action).put("id", id));
    }

    void request(String action, String id, String source, int[] options, Consumer<JSONObject> done) {
        IO.execute(() -> {
            JSONObject result;
            try {
                JSONObject message = new JSONObject().put("action", action).put("id", id).put("url", source);
                if (options != null) {
                    message.put("height", options[0]).put("up", options[1]).put("depth", options[2])
                            .put("strength", options[3]).put("pop", options[4]).put("mode", options[5])
                            .put("foreground", options[6]);
                }
                result = exchange(message);
            } catch (Exception unavailable) {
                result = new JSONObject();
            }
            JSONObject reply = result;
            ui.post(() -> done.accept(reply));
        });
    }
}
