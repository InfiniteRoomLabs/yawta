package com.infiniteroomlabs.yawta.e2e;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Serves the synthetic plan files in this test APK's {@code assets/e2e} as content URIs, so an
 * end-to-end test can share them to the app. It is exported with no permission and the share
 * carries no grant, which is not what a file manager does (it grants read access to the one file,
 * and that grant is what makes its provider visible to the app); the grant path is checked
 * by hand with the Files app. It lives in the test APK only; the app has no provider and needs
 * no permission to read a shared URI.
 *
 * <p>It is Java on purpose: the provider runs in the test APK's own process, which has no Kotlin
 * runtime (the instrumented tests use the app's, since they run inside the app's process), so any
 * Kotlin class here fails to load.
 */
public class TestPlanProvider extends ContentProvider {
    private static final String SAMPLE = "sample.plan.json";
    private static final String SMALL = "small.plan.json";
    private static final String INVALID = "invalid.plan.json";
    private static final String TIMERS = "timers.plan.json";
    private static final String REMINDERS = "reminders.plan.json";
    private static final String START_PLACEHOLDER = "@START@";
    private static final java.util.regex.Pattern START = java.util.regex.Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return "application/json";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        boolean known =
                SAMPLE.equals(name)
                        || SMALL.equals(name)
                        || INVALID.equals(name)
                        || TIMERS.equals(name)
                        || REMINDERS.equals(name);
        if (!"r".equals(mode) || !known) {
            throw new FileNotFoundException("no such plan file: " + uri);
        }
        // The reminder plan's session starts at the time the test asks for (HH:mm), so its
        // reminder is a minute or two away whenever the test runs.
        String start = uri.getQueryParameter("start");
        if (REMINDERS.equals(name) && (start == null || !START.matcher(start).matches())) {
            throw new FileNotFoundException("the reminder plan needs ?start=HH:mm: " + uri);
        }
        File copy = new File(getContext().getCacheDir(), name);
        try (InputStream in = getContext().getAssets().open("e2e/" + name);
                OutputStream out = new FileOutputStream(copy)) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                bytes.write(buffer, 0, read);
            }
            byte[] content = bytes.toByteArray();
            if (REMINDERS.equals(name)) {
                String text = new String(content, java.nio.charset.StandardCharsets.UTF_8);
                content = text.replace(START_PLACEHOLDER, start).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }
            out.write(content);
        } catch (IOException failure) {
            throw new FileNotFoundException("cannot read " + name + ": " + failure.getMessage());
        }
        return ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(
            Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }
}
