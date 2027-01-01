# Strichliste

Android-App zum Zählen selbst definierter Ereignisse übers Jahr. Kotlin, Jetpack Compose, SQLite, keine Internetberechtigung.

## Installieren mit Obtainium

1. In Obtainium „App hinzufügen“ öffnen
2. Als Quell-URL `https://github.com/Ticotronic/strichliste` eintragen
3. Hinzufügen und installieren

Die APK hängt an jedem [Release](https://github.com/Ticotronic/strichliste/releases). SHA-256 des Signaturzertifikats:

    a54907358ac7225d8382e5226157b45e0896376c40f81965890afa5a80a547c9

## Bauen

    ./gradlew :app:testDebugUnitTest   # Tests, Screenshots in app/build/shots
    ./gradlew :app:assembleRelease     # signierte APK

- `Stats.kt`: Auswertung (reine Logik)
- `Store.kt`: Datenbank, Sicherung (JSON)
- `HomeScreen.kt`, `DetailScreen.kt`: Oberfläche

## Neue Version veröffentlichen

1. In `app/build.gradle.kts` `versionCode` erhöhen und `versionName` setzen, z. B. `1.1`
2. `./gradlew :app:assembleRelease`
3. GitHub-Release mit dem Tag `v1.1` anlegen und die APK aus `app/build/outputs/apk/release` anhängen

Zum Signieren müssen `strichliste.jks` und `keystore.properties` im Projektordner liegen. Sie gehören nicht ins
Repository. Android nimmt Updates nur mit demselben Schlüssel an.
