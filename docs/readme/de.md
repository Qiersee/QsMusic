# QsMusic

<details>
<summary>🌐 Deutsch · Sprache wählen / Languages</summary>

[简体中文](../../README.md) · [繁體中文](zh-Hant.md) · [English](en.md) · [日本語](ja.md) · [한국어](ko.md) · [Français](fr.md) · **Deutsch** · [Español](es.md) · [Русский](ru.md) · [Português](pt.md)

</details>

Deine Lieblingsmusik ist auf mehrere Dienste verteilt? Mit QsMusic kannst du in einer Android-App Musik suchen und abspielen, Playlists verwalten und Favoriten speichern.

**[APK herunterladen](https://qsmusic.qiersee.com/)** · [GitHub Releases](https://github.com/Qiersee/QsMusic/releases/latest) · [Versionshinweise](https://github.com/Qiersee/QsMusic/releases) · Ab Android 10

Für die meisten Geräte genügt die kleinere ARM64-APK.

Das Projekt ist noch jung. Wir arbeiten weiter daran, denn einige Funktionen brauchen noch Feinschliff.

<img src="1000-downloads.png" width="280" alt="QsMusic erreichte am 31. Dezember 2026 insgesamt 1.000 Downloads auf GitHub und der offiziellen Website">

## Einblicke

| Startseite | Wiedergabe | Zweisprachige Liedtexte | Favoriten nach Dienst |
| :---: | :---: | :---: | :---: |
| ![Startseite](../../screenshots/home.png) | ![Wiedergabe](../../screenshots/player.png) | ![Zweisprachige Liedtexte](../../screenshots/lyrics.png) | ![Favoriten nach Dienst](../../screenshots/favorites.png) |
| **Künstlerseite** | **Albumtitel** | **Hörstatistik** | **Einstellungen** |
| ![Künstlerseite](../../screenshots/artist.png) | ![Albumtitel](../../screenshots/album.png) | ![Hörstatistik](../../screenshots/listening-stats.png) | ![Einstellungen](../../screenshots/settings.png) |

## Musik hören

- **Dienstübergreifende Suche** — Suche nach Titeln, Alben oder Künstlern und grenze die Ergebnisse auf einen Dienst ein.
- **Dienste erkunden** — Im Tab „Plattformen“ findest du je nach Dienst Empfehlungen, Charts und eigene Playlists. Der Tab ist als Vorschau verfügbar.
- **Mediathek** — Öffne Playlists, Favoriten und zuletzt gehörte Titel. Bestimme Inhalt und Reihenfolge der Startseite.
- **Warteschlange** — Ändere die Reihenfolge der Titel oder stelle den Sleep-Timer ein.
- **Wiedergabe und Klang** — Füge lokale Titel zur Warteschlange hinzu, passe Equalizer und Lautstärkeanpassung an und wähle den Glaseffekt für den Miniplayer separat aus.
- **Liedtexte mitlesen** — Halte die Liedtexttaste unten im Player gedrückt, um die Quelle zu wechseln. Passe den Zeitversatz an oder blende den Text über anderen Apps ein. Bei Zeitangaben pro Wort lassen sich lateinische Buchstaben einzeln hervorheben.
- **Offline hören** — Lege ein Limit für den automatischen Cache fest. Bei unterstützten Diensten kannst du mehrere Titel auf einmal in einen Ordner deiner Wahl herunterladen.
- **Musik entdecken** — Erkenne gerade laufende Musik und erhalte Empfehlungen anhand deines lokalen Hörverlaufs.

Standardmäßig verfügbar sind NetEase Cloud Music, QQ Music, KuGou Music, Bilibili, Soda Music, Apple Music und YouTube Music. Die Bilder zeigen auch die optionale Spotify-Anbindung. Anmeldung, Suche, Wiedergabe und Mediathek hängen vom Dienst, den Kontorechten, dem Abo, der Region und dem Gerät ab.

Mit einer ZIP-Datei überträgst du Einstellungen, Hör- und Suchverlauf, Hörstatistiken und Liedtextoptionen. Das unverschlüsselte Archiv enthält keine Zugangsdaten, Musikdateien oder Cloud-Playlists. Der Import überschreibt die entsprechenden lokalen Daten.

## Einen Player mit QsmCore entwickeln

Die aus QsMusic hervorgegangene Kotlin/JVM-Bibliothek [QsmCore](https://github.com/Qiersee/QsmCore) durchsucht mehrere Kataloge, verwaltet die Warteschlange, behält beim Quellenwechsel die Wiedergabeposition bei und synchronisiert Liedtexte. Sie bietet Android-Adapter und zwei Offline-Demoquellen. Clients, Anmeldung und Autorisierung für kommerzielle Dienste implementierst du selbst.

[Einstieg](https://github.com/Qiersee/QsmCore) · [API](https://github.com/Qiersee/QsmCore/blob/main/docs/api.md) · [Android](https://github.com/Qiersee/QsmCore/blob/main/docs/android.md) · [Quelle hinzufügen](https://github.com/Qiersee/QsmCore/blob/main/docs/provider.md)

## Sprache

Die App bietet zehn Sprachen und folgt standardmäßig der Systemsprache. Unter **Ich → Einstellungen → App-Sprache** kannst du sie ändern. Titel, Künstlernamen, eigene Playlists und Liedtexte bleiben unverändert.

## Voraussetzungen

Android 10 oder neuer. Einige Dienste nutzen für Anmeldung und Wiedergabe die WebView des Systems.

Android 10 und 11 nutzen einen leichten Milchglaseffekt für die Navigation, den Miniplayer und Menüs. Android 12 nutzt die Unschärfefunktion des Systems. Ab Android 13 kommt die Lichtbrechung im Glas hinzu.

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

Unter „Über QsMusic“ kannst du anonym Feedback geben. Deine Nachricht und ausgewählte Anhänge (Screenshot, Geräteinformationen oder Diagnose) werden an feedback.qiersee.com gesendet. Unter „Meine Anfragen“ kannst du sie löschen. Durch Deinstallation oder Löschen der App-Daten verlierst du den Zugriff, die Einträge bleiben auf dem Server.

## Haftungshinweise

QsMusic ist ein unabhängiger, inoffizieller Client ohne Verbindung, Vertretungsauftrag oder Empfehlung der Plattformen. Das Projekt gewährt keine Musikrechte, Abos oder Zugänge zu kostenpflichtigen Inhalten. Musik, Texte, Cover, Marken und weitere Inhalte Dritter gehören den jeweiligen Rechteinhabern.

Nutze nur Konten und Inhalte, für die du berechtigt bist. Beachte Gesetze und Nutzungsbedingungen. Das Speichern eines Covers erlaubt keine Weiterveröffentlichung, kommerzielle Nutzung oder Unterlizenzierung.

Änderungen an externen Schnittstellen und Websites können Anmeldung, Wiedergabe, Kontozugriff und Synchronisierung beeinträchtigen. Änderungen an Favoriten und Playlists können direkt das Dienstkonto betreffen. Sichere wichtige Daten.

Die Software wird im vorliegenden Zustand bereitgestellt. Soweit gesetzlich zulässig, garantieren die Mitwirkenden weder Verfügbarkeit noch Richtigkeit oder Eignung für bestimmte Zwecke und haften nicht für Schäden durch Nutzung oder Nichtverfügbarkeit. Zwingende Rechte und Haftung bleiben unberührt.

## Lizenz

Der eigene Code von QsMusic steht unter der [MIT-Lizenz](../../LICENSE). Abgebildete Cover, Liedtexte, Künstlerfotos und Logos sind davon ausgenommen. Für fremde Komponenten und Materialien gelten deren Lizenzen. Siehe [Hinweise zu Drittanbietern](../../THIRD_PARTY_NOTICES.md).

KI hat an großen Teilen dieses Projekts mitgewirkt.
