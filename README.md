# NFD Notes

Notizen für Android 11+ und GrapheneOS. Läuft ganz ohne Server, ohne Internet und ohne Google-Dienste. Das Mikrofon wird nur für Aufnahmen gebraucht.

**Stand:** 0.5, frühe Testversion. Richte gleich die Sicherung ein.

- App-Icon in 16 Farben, wählbar in den Einstellungen
- Text mit Formatierung beim Schreiben, Checklisten, Links
- Sprachrekorder: Aufnahmen liegen als eigene Einträge in denselben Ordnern, auch bei ausgeschaltetem Bildschirm. Oder direkt in einer Notiz. Schneiden ohne Qualitätsverlust
- Fotos, Videos, Dateien und Zeichnungen als Anhang
- Checklisten mit Fortschritt, Textmarker in sechs Farben, Farbakzente zum Abschalten
- Erinnerungen, auch wiederholt
- Einzelne Notizen und Aufnahmen sperren: Fingerabdruck oder PIN des Handys, in der Sicherung nur verschlüsselt mit eigenem Passwort
- Ordner mit Unterordnern, Anpinnen, Suche, Papierkorb
- Mehrere Notizen auswählen: halten und ziehen
- Automatische Sicherung als lesbare Markdown-Dateien in einen Ordner deiner Wahl
- Import von Markdown- und Textdateien, auch ganze Ordner
- Text, Bilder und Dateien aus anderen Apps über "Teilen" als neue Notiz

## Installieren und aktualisieren

In [Obtainium](https://github.com/ImranR98/Obtainium) "Add App" wählen und diese Adresse eintragen:

```
https://github.com/NFD-Joel/NFD-Notes
```

## Sicherung und Umzug

Jede Notiz wird eine `.md`-Datei mit einem kurzen Kopf (ID, Titel, Datum). Aufnahmen sind normale
Tondateien in ihrem Ordner. Anhänge liegen im Ordner `attachments`,
Zeichnungen als normale SVG-Dateien. Gesichert wird beim Verlassen der App.
Auf einem neuen Handy unter Settings > Import a folder den Sicherungsordner wählen. Fremde Dateien im Ordner werden nie verändert.

## Geplant

0.6 Abgleich mit eigenem Server (Docker).

## Wo was steht

- `core/`: Bearbeiten, Format, Sicherung. Ohne Android, mit Tests
- `data/`: Datenbank und gewählter Ordner
- `ui/`: Bildschirme
- `app.properties`: Name, ID, Version, erlaubte Berechtigungen
