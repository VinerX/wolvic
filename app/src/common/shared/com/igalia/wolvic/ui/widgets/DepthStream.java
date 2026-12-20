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
    static final int WIDTH = 392, HEIGHT = 224;
    private static final int HELLO = 0x57334431; // W3D1
    private final LocalSocket socket = new LocalSocket();
    private final Bitmap small = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
    private final Canvas canvas = new Canvas(small);
    private final Paint filter = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect rect = new Rect(0, 0, WIDTH, HEIGHT);
    private final ByteBuffer request = ByteBuffer.allocate(WIDTH * HEIGHT * 4);
    private final byte[] response = new byte[WIDTH * HEIGHT];
    private final ByteBuffer depth = ByteBuffer.allocateDirect(response.length);
    private DataInputStream input;
    private DataOutputStream output;

    void connect() throws IOException {
        socket.connect(new LocalSocketAddress("wolvic_auto3d", LocalSocketAddress.Namespace.ABSTRACT));
        int uid = socket.getPeerCredentials().getUid();
        if (uid != 2000 && uid != 0) throw new IOException("ADB bridge required");
        socket.setSoTimeout(1200);
        input = new DataInputStream(socket.getInputStream());
        output = new DataOutputStream(socket.getOutputStream());
        output.writeInt(HELLO);
        if (input.readInt() != HELLO) throw new IOException("Wrong depth server");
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
