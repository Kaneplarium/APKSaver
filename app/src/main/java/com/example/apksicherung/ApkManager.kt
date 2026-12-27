package com.example.apksicherung

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Eine installierte App mit allen Angaben für die Liste. */
data class InstalledApp(
    val name: String,
    val packageName: String,
    val versionName: String,
    val sizeBytes: Long,
    val isSystemApp: Boolean,
    val icon: Bitmap?,
    val baseApk: File,
    val splitApks: List<File>
)

/** Eine gesicherte APK/APKS-Datei im gewählten Ordner. */
data class BackupFile(
    val name: String,
    val uri: Uri,
    val sizeBytes: Long,
    val lastModified: Long,
    val isSplitBundle: Boolean
)

/**
 * Kernlogik: Apps auflisten, APKs sichern und wieder installieren.
 * Alle Dateioperationen laufen über das Storage Access Framework,
 * es werden keine Speicher-Berechtigungen benötigt.
 */
object ApkManager {

    /** Liest alle installierten Apps inkl. Icon, Version und Größe. */
    fun loadInstalledApps(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        return pm.getInstalledPackages(0).mapNotNull { pkg ->
            val info = pkg.applicationInfo ?: return@mapNotNull null
            val base = File(info.sourceDir)
            val splits = info.splitSourceDirs?.map { File(it) } ?: emptyList()
            val size = (listOf(base) + splits).sumOf { if (it.exists()) it.length() else 0L }
            InstalledApp(
                name = pm.getApplicationLabel(info).toString(),
                packageName = pkg.packageName,
                versionName = pkg.versionName ?: "?",
                sizeBytes = size,
                isSystemApp = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                icon = runCatching { drawableToBitmap(pm.getApplicationIcon(info)) }.getOrNull(),
                baseApk = base,
                splitApks = splits
            )
        }.sortedBy { it.name.lowercase() }
    }

    private fun drawableToBitmap(drawable: android.graphics.drawable.Drawable): Bitmap {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap
    }

    /**
     * Sichert eine App in den gewählten Ordner.
     * Ohne Splits als einzelne .apk, mit Splits als .apks-Zip-Bündel.
     * Gibt den Dateinamen der Sicherung zurück.
     */
    fun backupApp(context: Context, app: InstalledApp, folder: DocumentFile): String {
        val safeVersion = app.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (app.splitApks.isEmpty()) {
            val fileName = "${app.packageName}_$safeVersion.apk"
            val target = folder.createFile("application/vnd.android.package-archive", fileName)
                ?: error("Datei konnte nicht erstellt werden: $fileName")
            context.contentResolver.openOutputStream(target.uri)?.use { out ->
                app.baseApk.inputStream().use { it.copyTo(out) }
            } ?: error("Ordner ist nicht beschreibbar.")
            fileName
        } else {
            val fileName = "${app.packageName}_$safeVersion.apks"
            val target = folder.createFile("application/zip", fileName)
                ?: error("Datei konnte nicht erstellt werden: $fileName")
            context.contentResolver.openOutputStream(target.uri)?.use { raw ->
                ZipOutputStream(raw).use { zip ->
                    (listOf(app.baseApk) + app.splitApks).forEach { apk ->
                        zip.putNextEntry(ZipEntry(apk.name))
                        apk.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            } ?: error("Ordner ist nicht beschreibbar.")
            fileName
        }
    }

    /** Listet .apk- und .apks-Dateien im gewählten Ordner. */
    fun listBackups(folder: DocumentFile): List<BackupFile> =
        folder.listFiles()
            .filter { it.isFile }
            .mapNotNull { doc ->
                val name = doc.name ?: return@mapNotNull null
                val lower = name.lowercase()
                if (!lower.endsWith(".apk") && !lower.endsWith(".apks")) return@mapNotNull null
                BackupFile(
                    name = name,
                    uri = doc.uri,
                    sizeBytes = doc.length(),
                    lastModified = doc.lastModified(),
                    isSplitBundle = lower.endsWith(".apks")
                )
            }
            .sortedByDescending { it.lastModified }

    /** Darf die App Pakete installieren? Sonst Einstellungen öffnen. */
    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /**
     * Installiert eine einzelne APK: erst in den Cache kopieren,
     * dann per FileProvider an den Android-Installer übergeben.
     * Android zeigt dabei immer eine Bestätigung an.
     */
    fun installApk(context: Context, backup: BackupFile) {
        val dir = File(context.cacheDir, "install").apply { mkdirs() }
        val target = File(dir, backup.name)
        context.contentResolver.openInputStream(backup.uri)?.use { input ->
            target.outputStream().use { input.copyTo(it) }
        } ?: error("Datei konnte nicht gelesen werden.")
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", target
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /**
     * Installiert ein .apks-Bündel über eine PackageInstaller-Sitzung,
     * damit Basis- und Split-APKs gemeinsam installiert werden.
     * Das Ergebnis meldet der InstallResultReceiver per Toast.
     */
    fun installSplitBundle(context: Context, backup: BackupFile) {
        val dir = File(context.cacheDir, "install/${backup.name}").apply {
            deleteRecursively(); mkdirs()
        }
        val apks = mutableListOf<File>()
        context.contentResolver.openInputStream(backup.uri)?.use { raw ->
            ZipInputStream(raw).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.lowercase().endsWith(".apk")) {
                        // Nur den Dateinamen verwenden (kein Pfad aus dem Zip).
                        val outFile = File(dir, File(entry.name).name)
                        outFile.outputStream().use { zip.copyTo(it) }
                        apks.add(outFile)
                    }
                    entry = zip.nextEntry
                }
            }
        } ?: error("Datei konnte nicht gelesen werden.")
        require(apks.isNotEmpty()) { "Im Bündel wurden keine APKs gefunden." }

        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        )
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apks.forEach { apk ->
                session.openWrite(apk.name, 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
            }
            val resultIntent = Intent(context, InstallResultReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                context, sessionId, resultIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            session.commit(pending.intentSender)
        }
    }

    /** Teilt eine Sicherungsdatei über den Android-Teilen-Dialog. */
    fun shareBackup(context: Context, backup: BackupFile) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (backup.isSplitBundle) "application/zip"
            else "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, backup.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "Sicherung teilen")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** Bytes lesbar formatieren, z. B. "12,4 MB". */
fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes / 1024.0
    var unit = units[0]
    for (u in units) {
        unit = u
        if (value < 1024) break
        value /= 1024
    }
    return String.format(java.util.Locale.GERMANY, "%.1f %s", value, unit)
}
