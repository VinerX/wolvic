package com.igalia.wolvic.ui.widgets;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.ProxyFileDescriptorCallback;
import android.os.storage.StorageManager;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.OsConstants;

import org.json.JSONObject;

import java.io.FileNotFoundException;
import java.util.UUID;

// Only the selected external player is granted read access to a single opaque item.
public final class CinemaStreamProvider extends ContentProvider {
    static Uri uri(Context context, JSONObject item) {
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".cinema")
                .appendPath(item.optString("id")).appendPath(CinemaFiles.name(item))
                .appendQueryParameter("bytes", String.valueOf(item.optLong("size"))).build();
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        return name == null ? "video/*" : CinemaFiles.mime(name.substring(name.lastIndexOf('.') + 1));
    }

    @Override public Cursor query(Uri uri, String[] projection, String where, String[] args, String order) {
        if (projection == null) projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(projection);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : projection) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(uri.getLastPathSegment());
            else if (OpenableColumns.SIZE.equals(column)) row.add(Long.valueOf(uri.getQueryParameter("bytes")));
            else row.add(null);
        }
        return cursor;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode) || uri.getPathSegments().size() != 2) throw new FileNotFoundException();
        HandlerThread thread = new HandlerThread("WolvicStream");
        try {
            String id = UUID.fromString(uri.getPathSegments().get(0)).toString();
            long size = Long.parseLong(uri.getQueryParameter("bytes"));
            CinemaQueue pc = new CinemaQueue(getContext());
            thread.start();
            return getContext().getSystemService(StorageManager.class).openProxyFileDescriptor(
                    ParcelFileDescriptor.MODE_READ_ONLY, new ProxyFileDescriptorCallback() {
                private final byte[] cache = new byte[1024 * 1024];
                private long start = -1;
                private int length;

                @Override public long onGetSize() { return size; }
                @Override public void onRelease() { thread.quitSafely(); }

                @Override public int onRead(long offset, int count, byte[] result) throws ErrnoException {
                    if (offset >= size) return 0;
                    if (offset < start || offset >= start + length) {
                        int n = (int) Math.min(cache.length, size - offset);
                        try {
                            pc.read(id, offset, cache, n);
                            start = offset;
                            length = n;
                        } catch (Exception ex) {
                            length = 0;
                            throw new ErrnoException("read", OsConstants.EIO);
                        }
                    }
                    int pos = (int) (offset - start);
                    int n = Math.min(count, length - pos);
                    System.arraycopy(cache, pos, result, 0, n);
                    return n;
                }
            }, new Handler(thread.getLooper()));
        } catch (Exception ex) {
            thread.quitSafely();
            throw new FileNotFoundException();
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
        throw new UnsupportedOperationException();
    }
}
