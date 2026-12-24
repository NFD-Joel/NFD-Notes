# App-Vorlage

Grundgerüst für eigene Android-Apps: läuft auf GrapheneOS, wird von GitHub gebaut und über Obtainium aktualisiert.
Kotlin und Jetpack Compose, ab Android 10, keine Google-Dienste.

## Neue App anlegen

1. Oben auf **Use this template > Create a new repository**, Sichtbarkeit **Public**.
2. In `app.properties` Name und ID eintragen.
3. Signaturschlüssel erzeugen (Linux, einmal pro App):
   ```bash
   git clone https://github.com/NFD-Joel/MeineApp && cd MeineApp
   scripts/new-key.sh NFD-Joel/MeineApp
   ```
   Ist `gh` angemeldet, setzt das Skript die Secrets selbst, sonst zeigt es sie an.
   Danach den Ordner `~/app-keys` sichern. Ohne Schlüssel sind keine Updates mehr möglich.
4. Auf `main` pushen, oder unter Actions den Lauf neu starten. Jeder Push auf `main` ergibt ein neues Release,
   andere Branches werden nur gebaut und getestet.

Diese README danach durch eine eigene ersetzen.

## Installieren (Text für die README der App)

In [Obtainium](https://github.com/ImranR98/Obtainium) "Add App" wählen und die Adresse des Repos eintragen:

```
https://github.com/NFD-Joel/MeineApp
```

## Regeln

- Die `id` und der Schlüssel bleiben nach dem ersten Release für immer gleich.
- `.github/workflows/build.yml` nicht umbenennen, sonst beginnt die Versionsnummer wieder bei 1.
- Neue Berechtigung: in `AndroidManifest.xml` eintragen und in `app.properties` erlauben. Sonst bricht der Build ab.
- Kein Firebase, keine Play Services, möglichst keine Bibliotheken mit nativem Code.
- Auf GrapheneOS lassen sich Netzwerk und Sensoren pro App sperren. Das muss die App ohne Absturz verkraften.

## Wo was steht

- `app.properties`: Name, ID, Version, erlaubte Berechtigungen
- `app/src/main/java/com/xaytag/app/`: Code
- `app/src/main/res/drawable/ic_fg.xml`, `ic_bg.xml`: Icon
