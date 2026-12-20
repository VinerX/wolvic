package com.igalia.wolvic.ui.widgets;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

final class DepthStream implements AutoCloseable {
    private static final int HELLO = 0x57334432; // W3D2
    private final LocalSocket socket = new LocalSocket();
    private final DepthProfile profile;
    private final Bitmap small;
    private final Canvas canvas;
    private final Paint filter = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect rect;
    private final ByteBuffer request;
    private final byte[] response;
    private final ByteBuffer depth;

    private DataInputStream input;
    private DataOutputStream output;

    DepthStream(DepthProfile profile) {
        this.profile = profile;
        int width = profile.width;
        int height = profile.height;
        small = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(small);
        rect = new Rect(0, 0, width, height);
        request = ByteBuffer.allocate(small.getByteCount());
        response = new byte[width * height];
        depth = ByteBuffer.allocateDirect(response.length);
    }

    void connect() throws IOException {
        socket.connect(new LocalSocketAddress("wolvic_auto3d", LocalSocketAddress.Namespace.ABSTRACT));
        int uid = socket.getPeerCredentials().getUid();
        if (uid != 2000 && uid != 0) throw new IOException("ADB bridge required");
        socket.setSoTimeout(15000);
        input = new DataInputStream(socket.getInputStream());
        output = new DataOutputStream(socket.getOutputStream());
        output.writeInt(HELLO);
        if (input.readInt() != HELLO) throw new IOException("Wrong depth server");
        output.writeByte(profile.index);
        output.writeByte(profile.flags);
        if (input.readUnsignedShort() != 0x4f4b) throw new IOException("Unavailable profile");
        socket.setSoTimeout(1200);
    }

    ByteBuffer predict(Bitmap frame) throws IOException {
        canvas.drawBitmap(frame, null, rect, filter);
        request.clear();
        small.copyPixelsToBuffer(request);
        output.write(request.array());
        input.readFully(response);
        depth.clear();
        depth.put(response).flip();
        return depth;
    }

    @Override public void close() {
        try { socket.close(); } catch (IOException ignored) { }
        small.recycle();
    }
}
