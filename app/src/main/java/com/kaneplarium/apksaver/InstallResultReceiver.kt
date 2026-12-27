package com.kaneplarium.apksaver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast

/**
 * Empfängt das Ergebnis einer Split-APK-Installation.
 * Android verlangt bei STATUS_PENDING_USER_ACTION eine Bestätigung
 * durch den Nutzer – dafür wird die mitgelieferte Activity geöffnet.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (confirm != null) context.startActivity(confirm)
            }
            PackageInstaller.STATUS_SUCCESS ->
                Toast.makeText(context, "Installation erfolgreich.", Toast.LENGTH_LONG).show()
            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                Toast.makeText(
                    context,
                    "Installation fehlgeschlagen (Status $status): ${message ?: "unbekannt"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
