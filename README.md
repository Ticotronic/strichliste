# Strichliste

Android-App zum Zählen selbst definierter Ereignisse, mit Zielen, Statistik und Widget. Kotlin, Jetpack Compose, SQLite. Optionaler Abgleich über die eigene Nextcloud; ohne eingerichteten Sync baut die App keine Verbindung auf.

## Installieren mit Obtainium

1. In Obtainium „App hinzufügen“ öffnen
2. Als Quell-URL `https://github.com/Ticotronic/strichliste` eintragen
3. Hinzufügen und installieren

Die APK hängt an jedem [Release](https://github.com/Ticotronic/strichliste/releases). SHA-256 des Signaturzertifikats:

    a54907358ac7225d8382e5226157b45e0896376c40f81965890afa5a80a547c9

## Bauen

    ./gradlew :app:testDebugUnitTest   # Tests, Screenshots in app/build/shots
    ./gradlew :app:assembleRelease     # signierte APK

- `Stats.kt`: Zeiträume und Auswertung (reine Logik)
- `Store.kt`: Datenbank, Sicherung (JSON)
- `Reminder.kt`, `Prefs.kt`: Erinnerung und Einstellungen
- `SyncData.kt`, `Nextcloud.kt`, `Sync.kt`: Abgleich über WebDAV, Dateiformat in [docs/sync-format.md](docs/sync-format.md)
- `Widget.kt`: Startbildschirm-Widget
- `HomeScreen.kt`, `DetailScreen.kt`: Oberfläche

## Neue Version veröffentlichen

1. In `app/build.gradle.kts` `versionCode` erhöhen und `versionName` setzen, z. B. `1.2`
2. Nach `main` pushen
3. Auf GitHub unter Actions > Release auf „Run workflow“ tippen. Alternativ einen Tag `v1.2` pushen.

Der Workflow testet, baut, signiert und legt das Release mit der APK an. Obtainium findet es dann von selbst.

### Einmalig: Signaturschlüssel hinterlegen

`strichliste.jks` und `keystore.properties` gehören nicht ins Repository (stehen in `.gitignore`). Im Ordner mit
beiden Dateien ausführen:

    base64 -w0 strichliste.jks | gh secret set KEYSTORE_BASE64 -R Ticotronic/strichliste
    sed -n 's/^password=//p' keystore.properties | tr -d '\n' | gh secret set KEYSTORE_PASSWORD -R Ticotronic/strichliste

Android nimmt Updates nur mit demselben Schlüssel an, deshalb zusätzlich sicher aufbewahren.
