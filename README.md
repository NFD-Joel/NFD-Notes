# NFD Notes

Notizen für Android 11+ und GrapheneOS. Läuft ganz ohne Server, ohne Google-Dienste und in 0.1 ohne eine einzige Berechtigung.

**Stand:** 0.1, frühe Testversion. Richte gleich die Sicherung ein.

- Text mit Formatierung beim Schreiben, Checklisten, Links
- Ordner mit Unterordnern, Anpinnen, Suche, Papierkorb
- Mehrere Notizen auswählen: halten und ziehen
- Automatische Sicherung als lesbare Markdown-Dateien in einen Ordner deiner Wahl
- Import von Markdown- und Textdateien, auch ganze Ordner
- Text aus anderen Apps über "Teilen" als neue Notiz

## Installieren und aktualisieren

In [Obtainium](https://github.com/ImranR98/Obtainium) "Add App" wählen und diese Adresse eintragen:

```
https://github.com/NFD-Joel/NFD-Notes
```

## Sicherung und Umzug

Jede Notiz wird eine `.md`-Datei mit einem kurzen Kopf (ID, Titel, Datum). Gesichert wird beim Verlassen der App.
Auf einem neuen Handy unter Settings > Import a folder den Sicherungsordner wählen. Fremde Dateien im Ordner werden nie verändert.

## Geplant

0.2 Fotos, Dateien, Sprachnotizen, Zeichnungen. 0.3 Erinnerungen und gesperrte Notizen. 0.4 Abgleich mit eigenem Server (Docker).

## Wo was steht

- `core/`: Bearbeiten, Format, Sicherung. Ohne Android, mit Tests
- `data/`: Datenbank und gewählter Ordner
- `ui/`: Bildschirme
- `app.properties`: Name, ID, Version, erlaubte Berechtigungen
