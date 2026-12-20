package com.igalia.wolvic.browser.api.impl;

import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.WebExtension;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

final class VideoSourceController {
    private static final String APP = "cinemaDownload";
    private final Map<SessionImpl, Frames> sessions = new HashMap<>();
    private WebExtension extension;

    VideoSourceController(GeckoRuntime runtime) {
        runtime.getWebExtensionController().ensureBuiltIn(
                "resource://android/assets/extensions/cinema_download/", "cinema-download@wolvic.local")
                .accept(ext -> {
                    extension = ext;
                    sessions.forEach(this::register);
                }, error -> android.util.Log.w(APP, "Video source extension unavailable"));
    }

    void attach(SessionImpl session) {
        if (session.getGeckoSession().getSettings().getUsePrivateMode()) return;
        Frames frames = new Frames();
        sessions.put(session, frames);
        if (extension != null) register(session, frames);
    }

    private void register(SessionImpl session, Frames frames) {
        session.getGeckoSession().getWebExtensionController().setMessageDelegate(extension, frames, APP);
    }

    void detach(SessionImpl session) {
        Frames frames = sessions.remove(session);
        if (frames == null) return;
        if (extension != null) register(session, null);
        frames.cancelAll();
    }

    void resolve(SessionImpl session, Consumer<String> callback) {
        request(session, "source", reply -> {
            String source = reply == null ? "" : reply.optString("source");
            callback.accept(source.startsWith("https://") && source.length() <= 8192 ? source : null);
        });
    }

    void fullscreenLoop(SessionImpl session, boolean toggle, Consumer<Boolean> callback) {
        request(session, toggle ? "toggleLoop" : "loopState", reply -> {
            Object value = reply == null ? null : reply.opt("loop");
            callback.accept(value instanceof Boolean ? (Boolean) value : null);
        });
    }

    private void request(SessionImpl session, String action, Consumer<JSONObject> callback) {
        Frames frames = sessions.get(session);
        if (frames == null || frames.ports.isEmpty()) {
            android.util.Log.w(APP, action + ": no connected document");
            callback.accept(null);
            return;
        }
        int request = ++frames.serial;
        frames.pending.put(request, callback);
        JSONObject message = new JSONObject();
        try {
            message.put("request", request).put("action", action);
        } catch (JSONException e) {
            frames.finish(request, null);
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (frames.pending.containsKey(request)) {
                android.util.Log.w(APP, action + ": no eligible fullscreen response");
            }
            frames.finish(request, null);
        }, 1800);
        for (WebExtension.Port port : new ArrayList<>(frames.ports)) {
            try {
                port.postMessage(message);
            } catch (IllegalStateException e) {
                frames.ports.remove(port);
            }
        }
    }

    private static final class Frames implements WebExtension.MessageDelegate, WebExtension.PortDelegate {
        final Set<WebExtension.Port> ports = new HashSet<>();
        final Map<Integer, Consumer<JSONObject>> pending = new HashMap<>();
        int serial;

        @Override public void onConnect(@NonNull WebExtension.Port port) {
            ports.add(port);
            port.setDelegate(this);
        }

        @Override public void onDisconnect(@NonNull WebExtension.Port port) {
            ports.remove(port);
        }

        @Override public void onPortMessage(@NonNull Object data, @NonNull WebExtension.Port port) {
            if (!ports.contains(port) || !(data instanceof JSONObject)) return;
            JSONObject reply = (JSONObject) data;
            finish(reply.optInt("request", -1), reply);
        }

        void finish(int request, JSONObject reply) {
            Consumer<JSONObject> callback = pending.remove(request);
            if (callback != null) callback.accept(reply);
        }

        void cancelAll() {
            for (int request : new ArrayList<>(pending.keySet())) finish(request, null);
        }
    }
}
