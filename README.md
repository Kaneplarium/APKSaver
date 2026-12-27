# APK Sicherung

Android-App in Kotlin mit Jetpack Compose (Material 3, modern und schlicht,
Deutsch, Dark Mode folgt dem System) zum Sichern und Wiederherstellen von
APK-Dateien.

## Funktionen

- **Apps:** Liste aller installierten Apps mit Icon, Name, Paketname,
  Version und Größe. Suche, Filter „System-Apps anzeigen“ und
  Mehrfachauswahl per Häkchen.
- **Sichern:** Ausgewählte Apps in einen frei gewählten Ordner exportieren
  (Storage Access Framework, keine Speicher-Berechtigung nötig).
  Apps ohne Splits werden als einzelne `.apk` gespeichert, Apps mit
  Split-APKs als `.apks`-Zip-Bündel (Basis-APK + alle Splits).
  Während der Sicherung wird der Fortschritt angezeigt.
- **Sicherungen:** `.apk`- und `.apks`-Dateien im gewählten Ordner mit
  Größe und Sicherungsdatum auflisten, per Tipp installieren
  (einzelne APK über den Android-Installer, `.apks`-Bündel über eine
  PackageInstaller-Sitzung) oder über den Teilen-Dialog weitergeben.
- **Info:** Kurzanleitung und Hinweise direkt in der App.

## Bauen mit Android Studio

1. Android Studio (aktuelle Version) installieren:
   https://developer.android.com/studio
2. „Open“ wählen und diesen Projektordner öffnen.
3. Warten, bis Gradle synchronisiert ist (lädt Abhängigkeiten herunter).
   Falls Android Studio nach dem Gradle Wrapper fragt: den angebotenen
   Wrapper übernehmen bzw. Gradle 8.9 verwenden.
4. Handy per USB anschließen (USB-Debugging aktivieren) oder Emulator
   starten und oben auf **Run ▶** klicken.
5. Für eine installierbare APK: **Build → Build App Bundle(s) / APK(s) →
   Build APK(s)**. Die Datei liegt danach unter
   `app/build/outputs/apk/debug/`.

Technik: Kotlin, Jetpack Compose, Material 3, Gradle (Kotlin DSL),
minSdk 26, targetSdk 35, compileSdk 35. Paketname:
`com.example.apksicherung` (bei Bedarf in `app/build.gradle.kts` und im
Manifest anpassen).

## Berechtigungen

- `QUERY_ALL_PACKAGES` – nötig, um alle installierten Apps aufzulisten.
  Hinweis: Google Play verlangt für diese Berechtigung eine Begründung;
  für die private Nutzung ist das kein Problem.
- `REQUEST_INSTALL_PACKAGES` – nötig zum Installieren von Sicherungen.
  Zusätzlich muss der Nutzer der App einmalig in den Android-
  Einstellungen erlauben, „unbekannte Apps“ zu installieren; die App
  führt bei Bedarf direkt dorthin.
- Keine Speicher-Berechtigung: Ordner werden über das Storage Access
  Framework gewählt, der Zugriff wird dauerhaft gemerkt.

## Einschränkungen

- **Ohne Root werden nur die APK-Dateien gesichert** – keine App-Daten,
  Einstellungen oder Spielstände. Das verbietet Android aus
  Sicherheitsgründen.
- Android fragt bei **jeder Installation nach einer Bestätigung**;
  eine stille Installation ist ohne Root/Systemrechte nicht möglich.
- System-Apps lassen sich sichern, aber oft nicht auf anderen Geräten
  oder Android-Versionen installieren.
- Gesicherte Apps erhalten keine automatischen Updates über den
  Play Store, solange sie nicht von dort installiert wurden.
- `.apks` ist ein einfaches Zip-Bündel dieser App (Basis- + Split-APKs)
  und wird von dieser App wieder installiert; andere Tools nutzen teils
  eigene Formate.
