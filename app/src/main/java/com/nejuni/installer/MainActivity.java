package com.nejuni.installer;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Invisible trampoline: takes an .apk (VIEW intent with file:// or content://), streams it into a
 * PackageInstaller session and lets the system show its normal "Install" prompt.
 */
public final class MainActivity extends Activity {

    static final String ACTION_RESULT = "com.nejuni.installer.RESULT";

    private static MainActivity current;

    private Uri apk;
    private boolean askedUnknown;
    private boolean askedFiles;
    private boolean started;

    /** Closes the invisible activity once the installer has taken over (or failed). */
    static void finishIfOpen() {
        MainActivity a = current;
        if (a != null) a.finish();
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        current = this;
        apk = getIntent().getData();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!started && intent.getData() != null) apk = intent.getData();
    }

    @Override
    protected void onResume() {
        super.onResume();
        proceed();
    }

    @Override
    protected void onDestroy() {
        if (current == this) current = null;
        super.onDestroy();
    }

    private void proceed() {
        if (started) return;

        if (!getPackageManager().canRequestPackageInstalls()) {
            if (askedUnknown) {
                toast(getString(R.string.need_unknown));
                finish();
                return;
            }
            askedUnknown = true;
            toast(getString(R.string.need_unknown));
            openSettings(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, null);
            return;
        }

        boolean needFiles = apk == null || "file".equals(apk.getScheme());
        if (needFiles && !Environment.isExternalStorageManager()) {
            if (askedFiles) {
                toast(getString(R.string.need_files));
                finish();
                return;
            }
            askedFiles = true;
            toast(getString(R.string.need_files));
            openSettings(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
            return;
        }

        if (apk == null) {
            // Launched from the home screen: permissions are set up, nothing to install.
            toast(getString(R.string.hint));
            finish();
            return;
        }

        started = true;
        final Uri uri = apk;
        toast(getString(R.string.preparing, nameOf(uri)));
        new Thread(() -> install(uri), "install").start();
    }

    private void openSettings(String action, String fallbackAction) {
        try {
            startActivity(new Intent(action, Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(fallbackAction != null ? fallbackAction
                        : Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Throwable ignored) {
                finish();
            }
        }
    }

    private void install(Uri uri) {
        final Context app = getApplicationContext();
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        int id = -1;
        try {
            long length = lengthOf(uri);
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            if (length > 0) params.setSize(length);
            id = installer.createSession(params);

            try (PackageInstaller.Session session = installer.openSession(id)) {
                try (InputStream in = open(uri);
                     OutputStream out = session.openWrite("base.apk", 0, length > 0 ? length : -1)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    session.fsync(out);
                }
                Intent cb = new Intent(app, ResultReceiver.class).setAction(ACTION_RESULT);
                PendingIntent pending = PendingIntent.getBroadcast(
                        app, id, cb, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                session.commit(pending.getIntentSender());
            }
        } catch (Throwable e) {
            if (id >= 0) {
                try {
                    installer.abandonSession(id);
                } catch (Throwable ignored) {
                }
            }
            final String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            runOnUiThread(() -> {
                toast(getString(R.string.failed, msg));
                finish();
            });
        }
    }

    private InputStream open(Uri uri) throws Exception {
        if ("file".equals(uri.getScheme())) return new FileInputStream(uri.getPath());
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new java.io.IOException("Cannot open file");
        return in;
    }

    private long lengthOf(Uri uri) {
        if ("file".equals(uri.getScheme())) {
            String p = uri.getPath();
            return p == null ? -1 : new File(p).length();
        }
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static String nameOf(Uri uri) {
        String n = uri.getLastPathSegment();
        if (n == null) return "APK";
        int slash = n.lastIndexOf('/');
        return slash >= 0 ? n.substring(slash + 1) : n;
    }

    private void toast(String s) {
        Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show();
    }
}
