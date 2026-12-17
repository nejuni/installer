package com.nejuni.installer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

/** Receives the PackageInstaller session result and shows the system install prompt when asked. */
public final class ResultReceiver extends BroadcastReceiver {

    @Override
    @SuppressWarnings("deprecation")
    public void onReceive(Context ctx, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : (Intent) intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    ctx.startActivity(confirm);
                } catch (Throwable t) {
                    toast(ctx, ctx.getString(R.string.failed, String.valueOf(t.getMessage())));
                }
            }
            MainActivity.finishIfOpen();
            return;
        }

        if (status == PackageInstaller.STATUS_SUCCESS) {
            toast(ctx, ctx.getString(R.string.installed));
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            toast(ctx, ctx.getString(R.string.cancelled));
        } else {
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            toast(ctx, ctx.getString(R.string.failed, msg != null ? msg : String.valueOf(status)));
        }
        MainActivity.finishIfOpen();
    }

    private static void toast(Context ctx, String s) {
        Toast.makeText(ctx.getApplicationContext(), s, Toast.LENGTH_LONG).show();
    }
}
