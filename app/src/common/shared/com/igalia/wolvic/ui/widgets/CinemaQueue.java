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
import java.io.InputStreamReader;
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

    void request(String action, String id, String source, int[] options, Consumer<JSONObject> done) {
        IO.execute(() -> {
            JSONObject result;
            try (LocalSocket socket = new LocalSocket();
                 BufferedReader file = new BufferedReader(new InputStreamReader(
                         new FileInputStream(key), StandardCharsets.US_ASCII))) {
                socket.connect(new LocalSocketAddress("wolvic_offline", LocalSocketAddress.Namespace.ABSTRACT));
                int uid = socket.getPeerCredentials().getUid();
                if (uid != 2000 && uid != 0) throw new java.io.IOException();
                socket.setSoTimeout(3500);
                JSONObject message = new JSONObject().put("key", file.readLine()).put("action", action)
                        .put("id", id).put("url", source);
                if (options != null) {
                    message.put("height", options[0]).put("up", options[1]).put("depth", options[2])
                            .put("strength", options[3]).put("pop", options[4]);
                }
                socket.getOutputStream().write((message + "\n").getBytes(StandardCharsets.UTF_8));
                byte[] data = new byte[1024];
                int n = 0;
                while (n < data.length) {
                    int value = socket.getInputStream().read();
                    if (value == -1 || value == 10) break;
                    data[n++] = (byte) value;
                }
                result = new JSONObject(new String(data, 0, n, StandardCharsets.UTF_8));
            } catch (Exception unavailable) {
                result = new JSONObject();
            }
            JSONObject reply = result;
            ui.post(() -> done.accept(reply));
        });
    }
}
