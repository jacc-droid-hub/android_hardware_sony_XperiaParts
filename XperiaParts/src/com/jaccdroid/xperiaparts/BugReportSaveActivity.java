/*
 * Copyright (c) 2026, The LineageOS Project
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 */

package com.jaccdroid.xperiaparts;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Log;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * "Save to Downloads" in the share sheet of a finished bug report (Shell shares it as
 * application/vnd.android.bugreport, which nothing else on these builds accepts). Copies the
 * report (and its screenshot, if any) to Download/Bugreports.
 */
public class BugReportSaveActivity extends Activity {

    private static final String TAG = "XperiaPartsBugReport";
    private static final String DIR = Environment.DIRECTORY_DOWNLOADS + "/Bugreports";

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        final List<Uri> uris = streams(getIntent());
        final ContentResolver resolver = getContentResolver();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            final List<String> saved = new ArrayList<>();
            for (Uri uri : uris) {
                final String name = save(resolver, uri);
                if (name != null)
                    saved.add(name);
            }
            main.post(() -> {
                Toast.makeText(this, saved.isEmpty() ? getString(R.string.bugreport_save_failed)
                        : getString(R.string.bugreport_saved, String.join(", ", saved)),
                        Toast.LENGTH_LONG).show();
                finish();
            });
        }, TAG).start();
    }

    private static List<Uri> streams(Intent intent) {
        final List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
            final ArrayList<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null)
                uris.addAll(list);
        } else {
            final Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null)
                uris.add(uri);
        }
        return uris;
    }

    /** Copies one file to Download/Bugreports; returns its name, or null on failure. */
    private static String save(ContentResolver resolver, Uri source) {
        String name = null;
        try (Cursor c = resolver.query(source, new String[] { OpenableColumns.DISPLAY_NAME },
                null, null, null)) {
            if (c != null && c.moveToFirst())
                name = c.getString(0);
        } catch (RuntimeException e) {
            Log.w(TAG, "No name for " + source, e);
        }
        if (name == null)
            name = source.getLastPathSegment();
        final String type = resolver.getType(source);

        final ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, type != null ? type : "application/zip");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, DIR);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        final Uri target = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (target == null)
            return null;
        try (InputStream in = resolver.openInputStream(source);
             OutputStream out = resolver.openOutputStream(target)) {
            final byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0)
                out.write(buffer, 0, n);
        } catch (Exception e) {
            Log.e(TAG, "Couldn't save " + source, e);
            resolver.delete(target, null, null);
            return null;
        }
        values.clear();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(target, values, null, null);
        Log.i(TAG, "Saved " + name + " to " + DIR);
        return name;
    }
}
