# QsMusic

<details>
<summary>🌐 Deutsch · Sprache wählen / Languages</summary>

[简体中文](../../README.md) · [繁體中文](zh-Hant.md) · [English](en.md) · [日本語](ja.md) · [한국어](ko.md) · [Français](fr.md) · **Deutsch** · [Español](es.md) · [Русский](ru.md) · [Português](pt.md)

</details>

Das Projekt ist noch jung. Wir arbeiten weiter daran, denn einige Funktionen brauchen noch Feinschliff.

Deine Lieblingsmusik ist auf mehrere Dienste verteilt? Mit QsMusic kannst du in einer Android-App Musik suchen und abspielen, Playlists verwalten und Favoriten speichern.

## Einblicke

| Startseite | Wiedergabe | Zweisprachige Liedtexte | Favoriten nach Dienst |
| :---: | :---: | :---: | :---: |
| ![Startseite](../../screenshots/home.png) | ![Wiedergabe](../../screenshots/player.png) | ![Zweisprachige Liedtexte](../../screenshots/lyrics.png) | ![Favoriten nach Dienst](../../screenshots/favorites.png) |
| **Künstlerseite** | **Albumtitel** | **Hörstatistik** | **Einstellungen** |
| ![Künstlerseite](../../screenshots/artist.png) | ![Albumtitel](../../screenshots/album.png) | ![Hörstatistik](../../screenshots/listening-stats.png) | ![Einstellungen](../../screenshots/settings.png) |

## Musik hören

- **Dienstübergreifende Suche** — Suche nach Titeln, Alben oder Künstlern und grenze die Ergebnisse auf einen Dienst ein.
- **Mediathek** — Öffne Playlists, Favoriten und zuletzt gehörte Titel. Bestimme Inhalt und Reihenfolge der Startseite.
- **Wiedergabe und Liedtexte** — Lies synchronisierte Texte, passe den Zeitversatz an, bearbeite die Warteschlange oder stelle den Einschlaftimer.
- **Musik entdecken** — Erkenne gerade laufende Musik und erhalte Empfehlungen anhand deines lokalen Hörverlaufs.

Standardmäßig verfügbar sind NetEase Cloud Music, QQ Music, KuGou Music, Apple Music und YouTube Music. Die Bilder zeigen auch die optionale Spotify-Anbindung. Anmeldung, Suche, Wiedergabe und Mediathek hängen vom Dienst, den Kontorechten, dem Abo, der Region und dem Gerät ab.

## Sprache

Die App bietet zehn Sprachen und folgt standardmäßig der Systemsprache. Unter **Ich → Einstellungen → App-Sprache** kannst du sie ändern. Titel, Künstlernamen, eigene Playlists und Liedtexte bleiben unverändert.

## Voraussetzungen

Android 13 oder neuer. Einige Dienste nutzen für Anmeldung und Wiedergabe die WebView des Systems.

### Aus dem Quellcode bauen

Installiere JDK 21 und Android SDK Platform 37.2. Öffne das Projektverzeichnis in Android Studio oder setze `ANDROID_HOME` auf den SDK-Pfad und führe im Projektverzeichnis diesen Befehl aus.

```sh
./gradlew :app:assembleDebug
```

Unter Windows verwendest du `.\gradlew.bat :app:assembleDebug`. Die APK liegt unter `app/build/outputs/apk/debug/app-debug.apk`.

### Spotify (standardmäßig deaktiviert)

1. Tippe unter **Ich → Einstellungen → Konten** auf Spotify und lies den Hinweis. Die [Spotify-Entwicklerrichtlinien](https://developer.spotify.com/policy) beschränken die Einbindung anderer Musikdienste und Liedtexte. Eine eigene Client ID erlaubt nicht automatisch die Integration oder Verbreitung.
2. Hinterlege `http://127.0.0.1:8989/login` im [Spotify-Entwicklerportal](https://developer.spotify.com/dashboard) als Weiterleitungs-URI deiner App.
3. Gib nur mit den nötigen Genehmigungen deine 32-stellige Client ID ein, bestätige den Hinweis, aktiviere Spotify und melde dich auf der Autorisierungsseite an. Gib im ID-Feld niemals ein Client Secret, Token oder Passwort ein.
4. Tippe auf das Kästchen links neben Spotify und bestätige die Deaktivierung, um ID und Anmeldetoken vom Gerät zu entfernen. Deaktiviere Spotify vor einem ID-Wechsel. Beim Abmelden bleibt die ID erhalten.

## Daten und Berechtigungen

Sitzung, Einstellungen, Hörverlauf und Teile der Mediathek werden lokal gespeichert. Nach der Anmeldung können Playlists und Favoriten im Hintergrund synchronisiert werden. Suche, Wiedergabe, Liedtexte und Cover nutzen externe Dienste. Manche Anfragen senden Titel und Künstlernamen an weitere Plattformen.

Je nach Modus benötigt die Musikerkennung Zugriff auf das Mikrofon oder den Systemton. Die App erstellt lokal einen akustischen Fingerabdruck und sendet ihn an Shazam. Erfasse nur erlaubte Audioinhalte. Entferne vor dem Teilen von Bildern oder Protokollen Kontodaten, Anmelde-QR-Codes, Cookies und Token.

## Haftungshinweise

QsMusic ist ein unabhängiger, inoffizieller Client ohne Verbindung, Vertretungsauftrag oder Empfehlung der Plattformen. Das Projekt gewährt keine Musikrechte, Abos oder Zugänge zu kostenpflichtigen Inhalten. Musik, Texte, Cover, Marken und weitere Inhalte Dritter gehören den jeweiligen Rechteinhabern.

Nutze nur Konten und Inhalte, für die du berechtigt bist. Beachte Gesetze und Nutzungsbedingungen. Das Speichern eines Covers erlaubt keine Weiterveröffentlichung, kommerzielle Nutzung oder Unterlizenzierung.

Änderungen an externen Schnittstellen und Websites können Anmeldung, Wiedergabe, Kontozugriff und Synchronisierung beeinträchtigen. Änderungen an Favoriten und Playlists können direkt das Dienstkonto betreffen. Sichere wichtige Daten.

Die Software wird im vorliegenden Zustand bereitgestellt. Soweit gesetzlich zulässig, garantieren die Mitwirkenden weder Verfügbarkeit noch Richtigkeit oder Eignung für bestimmte Zwecke und haften nicht für Schäden durch Nutzung oder Nichtverfügbarkeit. Zwingende Rechte und Haftung bleiben unberührt.

## Lizenz

Der eigene Code von QsMusic steht unter der [MIT-Lizenz](../../LICENSE). Abgebildete Cover, Liedtexte, Künstlerfotos und Logos sind davon ausgenommen. Für fremde Komponenten und Materialien gelten deren Lizenzen. Siehe [Hinweise zu Drittanbietern](../../THIRD_PARTY_NOTICES.md).

KI hat an großen Teilen dieses Projekts mitgewirkt.
