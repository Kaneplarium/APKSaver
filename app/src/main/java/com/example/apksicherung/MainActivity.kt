package com.example.apksicherung

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // Modern und schlicht: Material 3, Dark Mode folgt dem System.
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            ) {
                AppScreen()
            }
        }
    }
}

private enum class Tab(val title: String) {
    APPS("Apps"), BACKUPS("Sicherungen"), INFO("Info")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(Tab.APPS) }
    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(true) }
    var search by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }

    var backupFolder by remember { mutableStateOf<DocumentFile?>(null) }
    var backups by remember { mutableStateOf<List<BackupFile>>(emptyList()) }
    var progressText by remember { mutableStateOf<String?>(null) }
    var progressFraction by remember { mutableStateOf(0f) }
    var showInstallHint by remember { mutableStateOf(false) }

    fun toast(text: String) =
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    fun refreshBackups(folder: DocumentFile) {
        scope.launch {
            backups = withContext(Dispatchers.IO) { ApkManager.listBackups(folder) }
        }
    }

    // Ordnerwahl per Storage Access Framework (keine Speicher-Berechtigung nötig).
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            // Zugriff dauerhaft merken, damit der Ordner erhalten bleibt.
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            val folder = DocumentFile.fromTreeUri(context, uri)
            backupFolder = folder
            // Ordner merken, damit er beim nächsten Start wieder da ist.
            context.getSharedPreferences("apk_sicherung", android.content.Context.MODE_PRIVATE)
                .edit().putString("backup_folder_uri", uri.toString()).apply()
            if (folder != null) refreshBackups(folder)
        }
    }

    LaunchedEffect(Unit) {
        // Zuletzt gewählten Sicherungsordner wiederherstellen.
        val savedUri = context
            .getSharedPreferences("apk_sicherung", android.content.Context.MODE_PRIVATE)
            .getString("backup_folder_uri", null)
        if (savedUri != null) {
            val folder = DocumentFile.fromTreeUri(context, Uri.parse(savedUri))
            if (folder != null && folder.exists()) {
                backupFolder = folder
                refreshBackups(folder)
            }
        }
        apps = withContext(Dispatchers.IO) { ApkManager.loadInstalledApps(context) }
        loadingApps = false
    }

    val visibleApps = apps.filter { app ->
        (showSystemApps || !app.isSystemApp) &&
            (search.isBlank() ||
                app.name.contains(search, ignoreCase = true) ||
                app.packageName.contains(search, ignoreCase = true))
    }

    fun startBackup() {
        val folder = backupFolder
        if (folder == null) {
            toast("Bitte zuerst einen Sicherungsordner wählen.")
            folderPicker.launch(null)
            return
        }
        val toBackup = apps.filter { it.packageName in selected }
        if (toBackup.isEmpty()) {
            toast("Bitte mindestens eine App auswählen.")
            return
        }
        scope.launch {
            var done = 0
            var failed = 0
            toBackup.forEachIndexed { index, app ->
                progressText = "Sichere ${app.name} (${index + 1} von ${toBackup.size}) …"
                progressFraction = index.toFloat() / toBackup.size
                runCatching {
                    withContext(Dispatchers.IO) { ApkManager.backupApp(context, app, folder) }
                }.onSuccess { done++ }.onFailure { failed++ }
            }
            progressText = null
            selected.clear()
            refreshBackups(folder)
            toast(
                if (failed == 0) "$done App(s) gesichert."
                else "$done gesichert, $failed fehlgeschlagen."
            )
        }
    }

    fun install(backup: BackupFile) {
        if (!ApkManager.canInstall(context)) {
            showInstallHint = true
            return
        }
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (backup.isSplitBundle) ApkManager.installSplitBundle(context, backup)
                    else ApkManager.installApk(context, backup)
                }
            }.onFailure { toast("Fehler: ${it.message}") }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("APK Sicherung") }) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == Tab.APPS,
                    onClick = { tab = Tab.APPS },
                    icon = { Icon(Icons.Filled.Apps, contentDescription = null) },
                    label = { Text(Tab.APPS.title) }
                )
                NavigationBarItem(
                    selected = tab == Tab.BACKUPS,
                    onClick = { tab = Tab.BACKUPS },
                    icon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                    label = { Text(Tab.BACKUPS.title) }
                )
                NavigationBarItem(
                    selected = tab == Tab.INFO,
                    onClick = { tab = Tab.INFO },
                    icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                    label = { Text(Tab.INFO.title) }
                )
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (tab) {
                Tab.APPS -> Column(Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text("App suchen") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Row(
                        Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = showSystemApps,
                            onClick = { showSystemApps = !showSystemApps },
                            label = { Text("System-Apps anzeigen") }
                        )
                        Text(
                            "${selected.size} ausgewählt",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (loadingApps) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        LazyColumn(
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(visibleApps, key = { it.packageName }) { app ->
                                val isSelected = app.packageName in selected
                                Card(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (isSelected) selected.remove(app.packageName)
                                            else selected.add(app.packageName)
                                        }
                                ) {
                                    Row(
                                        Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (app.icon != null) {
                                            Image(
                                                bitmap = app.icon.asImageBitmap(),
                                                contentDescription = null,
                                                modifier = Modifier.size(44.dp)
                                            )
                                        } else {
                                            Icon(
                                                Icons.Filled.Apps, contentDescription = null,
                                                modifier = Modifier.size(44.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(app.name, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                app.packageName,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Text(
                                                "Version ${app.versionName} · " +
                                                    formatSize(app.sizeBytes) +
                                                    if (app.splitApks.isNotEmpty())
                                                        " · Split-APK (${app.splitApks.size + 1} Teile)"
                                                    else "",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { checked ->
                                                if (checked) selected.add(app.packageName)
                                                else selected.remove(app.packageName)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            backupFolder?.let { "Sicherungsordner: ${it.name ?: it.uri}" }
                                ?: "Noch kein Sicherungsordner gewählt.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { folderPicker.launch(null) }) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Ordner wählen")
                            }
                            Button(
                                onClick = { startBackup() },
                                enabled = selected.isNotEmpty() && progressText == null
                            ) {
                                Icon(Icons.Filled.Save, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Auswahl sichern")
                            }
                        }
                    }
                }

                Tab.BACKUPS -> Column(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            backupFolder?.let { "Ordner: ${it.name ?: it.uri}" }
                                ?: "Bitte einen Ordner mit Sicherungen wählen.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { folderPicker.launch(null) }) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Ordner wählen")
                        }
                    }
                    if (backups.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Keine Sicherungen (.apk/.apks) gefunden.")
                        }
                    } else {
                        LazyColumn(
                            Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(backups, key = { it.uri.toString() }) { backup ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(backup.name, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${formatSize(backup.sizeBytes)} · " +
                                                DateFormat.getDateTimeInstance()
                                                    .format(Date(backup.lastModified)) +
                                                if (backup.isSplitBundle) " · Split-Bündel" else "",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = { install(backup) }) {
                                                Icon(
                                                    Icons.Filled.InstallMobile,
                                                    contentDescription = null
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text("Installieren")
                                            }
                                            IconButton(
                                                onClick = {
                                                    ApkManager.shareBackup(context, backup)
                                                }
                                            ) {
                                                Icon(
                                                    Icons.Filled.Share,
                                                    contentDescription = "Teilen"
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Tab.INFO -> Column(
                    Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("So funktioniert die App", fontWeight = FontWeight.Bold)
                    Text(
                        "1. Im Tab „Apps“ die gewünschten Apps auswählen und in einen " +
                            "Ordner deiner Wahl sichern. Apps mit Split-APKs werden als " +
                            ".apks-Bündel gespeichert.\n" +
                            "2. Im Tab „Sicherungen“ eine Sicherung antippen und " +
                            "installieren oder teilen."
                    )
                    Text("Wichtige Hinweise", fontWeight = FontWeight.Bold)
                    Text(
                        "• Ohne Root werden nur die APK-Dateien gesichert, keine " +
                            "App-Daten oder Einstellungen.\n" +
                            "• Android fragt bei jeder Installation nach deiner " +
                            "Bestätigung und verlangt einmalig die Erlaubnis, " +
                            "unbekannte Apps zu installieren.\n" +
                            "• System-Apps lassen sich oft nicht auf anderen Geräten " +
                            "installieren."
                    )
                }
            }

            // Fortschrittsanzeige beim Sichern
            if (progressText != null) {
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Sicherung läuft") },
                    text = {
                        Column {
                            Text(progressText ?: "")
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    },
                    confirmButton = {}
                )
            }

            // Hinweis, wenn die Installations-Erlaubnis fehlt
            if (showInstallHint) {
                AlertDialog(
                    onDismissRequest = { showInstallHint = false },
                    title = { Text("Erlaubnis nötig") },
                    text = {
                        Text(
                            "Damit Sicherungen installiert werden können, muss Android " +
                                "dieser App einmalig erlauben, unbekannte Apps zu " +
                                "installieren."
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            showInstallHint = false
                            ApkManager.openInstallPermissionSettings(context)
                        }) { Text("Einstellungen öffnen") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showInstallHint = false }) {
                            Text("Abbrechen")
                        }
                    }
                )
            }
        }
    }
}
