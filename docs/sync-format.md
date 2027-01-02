# Sync-Datei `Strichliste.json`

Liegt im Hauptordner der Nextcloud-Dateien: `<server>/remote.php/dav/files/<userId>/Strichliste.json`.
Jedes Programm, das die Regeln unten einhält, darf mitschreiben.

```json
{
  "format": "strichliste-sync",
  "version": 1,
  "categories": [
    {"uid": "0b9f…", "name": "Sauna", "color": 3, "mod": 1767340800000,
     "goal": {"count": 2, "unit": "WEEK", "atMost": false}}
  ],
  "entries": [
    {"uid": "77aa…", "category": "0b9f…", "day": "2027-01-02", "note": "mit Aufguss", "mod": 1767340800000},
    {"uid": "91cd…", "category": "0b9f…", "mod": 1767340900000, "deleted": true}
  ]
}
```

| Feld | Bedeutung |
|---|---|
| `uid` | Eindeutig und unveränderlich, für Neues eine UUID erzeugen |
| `mod` | Zeit der letzten Änderung in ms seit 1970. Immer `max(jetzt, bisheriges mod + 1)` |
| `day` | Datum des Ereignisses, `JJJJ-MM-TT`. Mehrere Einträge pro Tag sind erlaubt |
| `note`, `goal` | Optional. `unit` ist `WEEK`, `MONTH` oder `YEAR`, `atMost` macht aus dem Ziel eine Obergrenze |
| `color` | 0 bis 7: Blau, Orange, Türkis, Gelb, Pink, Grün, Violett, Rot |
| `deleted` | Löschmarke. Gelöschtes nie aus der Datei entfernen, sonst bringt es ein anderes Gerät zurück. `day` und `note` weglassen |
| `into` | Nur bei gelöschten Kategorien: `uid` der gleichnamigen Kategorie, in der sie aufging |

## Regeln beim Schreiben

1. Datei lesen und `ETag` merken, dabei `Accept-Encoding: identity` senden.
2. Nur die eigenen Objekte ändern oder anhängen und `mod` setzen. Unbekannte Felder unverändert lassen.
3. Mit `If-Match: <ETag>` schreiben, beim ersten Anlegen mit `If-None-Match: *`.
4. Bei Status 412 hat jemand anderes geschrieben: wieder bei 1 anfangen.
5. Ist die Datei unlesbar oder `version` größer als bekannt, nichts schreiben.

Beim Löschen einer Kategorie auch alle ihre Einträge mit Löschmarken versehen.

## Zusammenführen

Je `uid` gewinnt das höhere `mod`. Details stehen in `merge()` in `SyncData.kt`. Ein Programm, das nie offline
arbeitet, braucht das nicht: Die Regeln oben genügen.

## Test gegen eine echte Nextcloud

`NC_URL=… NC_USER=… NC_PASS=… ./gradlew :app:testDebugUnitTest --tests '*SyncTest*'`.
Nur mit einem Testkonto: Der Test überschreibt `Strichliste.json`.
