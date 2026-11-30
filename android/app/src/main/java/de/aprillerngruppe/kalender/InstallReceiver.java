package de.aprillerngruppe.kalender;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

/** Ergebnis der Update-Installation. Zeigt bei Bedarf Androids Bestätigungsdialog. */
public class InstallReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context ctx, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        switch (status) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION:
                Intent confirm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                        : intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        ctx.startActivity(confirm);
                    } catch (RuntimeException e) {
                        Updater.setMessage(ctx, "update ist bereit, öffne die app, um es zu installieren.");
                    }
                }
                break;
            case PackageInstaller.STATUS_SUCCESS:
                Updater.setMessage(ctx, "update installiert.");
                break;
            default:
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Updater.setMessage(ctx, "update hat nicht geklappt" + (msg == null ? "." : ": " + msg));
        }
    }
}
