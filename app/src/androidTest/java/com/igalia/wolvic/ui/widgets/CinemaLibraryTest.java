package com.igalia.wolvic.ui.widgets;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;

import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.UUID;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class CinemaLibraryTest {
    @Test public void seekAndVerifyPairedFixture() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue(args.containsKey("fixture") && args.containsKey("sha256"));
        String id = UUID.fromString(args.getString("fixture")).toString();
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        CinemaFiles files = new CinemaFiles(app);
        JSONObject remote = new CinemaQueue(app).sync("info", id);
        assertEquals(id, remote.getString("id"));
        assertTrue(remote.getLong("size") > 1048576);
        String expected = args.getString("sha256");
        verify(app, CinemaStreamProvider.uri(app, remote), expected);
        for (JSONObject entry : files.local()) {
            if (!id.equals(entry.getString("id"))) continue;
            verify(app, Uri.parse(entry.getString("uri")), expected);
            if ("true".equals(args.getString("removeFixture"))) files.delete(id);
            return;
        }
        fail("Missing Quest copy");
    }

    private static void verify(Context app, Uri uri, String expected) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (ParcelFileDescriptor file = app.getContentResolver().openFileDescriptor(uri, "r");
             FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(file)) {
            long length = file.getStatSize();
            in.getChannel().position(length - 1);
            int last = in.read();
            assertTrue(last >= 0);
            in.getChannel().position(0);
            byte[] data = new byte[65536];
            int n;
            while ((n = in.read(data)) > 0) sha.update(data, 0, n);
        }
        StringBuilder actual = new StringBuilder();
        for (byte b : sha.digest()) actual.append(String.format("%02x", b & 255));
        assertEquals(expected, actual.toString());
    }
}
