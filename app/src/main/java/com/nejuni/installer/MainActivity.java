package com.nejuni.installer;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Invisible trampoline: takes an .apk (VIEW intent with file:// or content://) and opens the system
 * package installer on it, so you get the normal Install prompt and its "Installing..." window.
 */
public final class MainActivity extends Activity {

    private static final int REQ_INSTALL = 1;

    private Uri apk;
    private boolean askedUnknown;
    private boolean askedFiles;
    private boolean started;
    private File tmp;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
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
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_INSTALL) {
            deleteTmp();
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) deleteTmp();
        super.onDestroy();
    }

    private void proceed() {
        if (started) return;
        // Opened from the home screen (no APK): stay silent, just sort out permissions / show App info.
        final boolean launcher = apk == null;

        if (!getPackageManager().canRequestPackageInstalls()) {
            if (askedUnknown) {
                fail(getString(R.string.need_unknown));
                return;
            }
            askedUnknown = true;
            if (!launcher) toast(getString(R.string.need_unknown));
            openSettings(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
            return;
        }

        boolean needFiles = launcher || "file".equals(apk.getScheme());
        if (needFiles && !Environment.isExternalStorageManager()) {
            if (askedFiles) {
                fail(getString(R.string.need_files));
                return;
            }
            askedFiles = true;
            if (!launcher) toast(getString(R.string.need_files));
            openSettings(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
            return;
        }

        if (launcher) {
            // Both permissions are granted: open the app's own App info page, no toast.
            started = true;
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {
            }
            finish();
            return;
        }

        started = true;
        if ("file".equals(apk.getScheme())) {
            File f = new File(String.valueOf(apk.getPath()));
            if (!f.isFile() || !f.canRead()) {
                fail(getString(R.string.failed, f.getName()));
                return;
            }
            view(ApkProvider.uriFor(f), false);
        } else {
            view(apk, true);
        }
    }

    /** Opens the system installer on [uri]. If a foreign content:// grant can't be forwarded, copy it first. */
    private void view(Uri uri, boolean canCopy) {
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, ApkProvider.MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_INSTALL);
        } catch (SecurityException e) {
            if (canCopy) copyThenView();
            else fail(getString(R.string.failed, String.valueOf(e.getMessage())));
        } catch (Throwable e) {
            fail(getString(R.string.failed, String.valueOf(e.getMessage())));
        }
    }

    private void copyThenView() {
        final Uri src = apk;
        toast(getString(R.string.preparing));
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "apk");
                deleteTree(dir);
                dir.mkdirs();
                File out = new File(dir, "install.apk");
                try (InputStream in = getContentResolver().openInputStream(src);
                     FileOutputStream os = new FileOutputStream(out)) {
                    if (in == null) throw new java.io.IOException("Cannot open file");
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                tmp = out;
                runOnUiThread(() -> view(ApkProvider.uriFor(out), false));
            } catch (Throwable e) {
                final String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                runOnUiThread(() -> fail(getString(R.string.failed, msg)));
            }
        }, "copy").start();
    }

    private void openSettings(String action) {
        try {
            startActivity(new Intent(action, Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Throwable ignored) {
                finish();
            }
        }
    }

    private void deleteTmp() {
        deleteTree(new File(getCacheDir(), "apk"));
        tmp = null;
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    private void fail(String msg) {
        if (apk != null) toast(msg);
        finish();
    }

    private void toast(String s) {
        Toast.makeText(getApplicationContext(), s, Toast.LENGTH_LONG).show();
    }
}
