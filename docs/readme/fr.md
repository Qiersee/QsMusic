# QsMusic

<details>
<summary>🌐 Français · Choisir la langue / Languages</summary>

[简体中文](../../README.md) · [繁體中文](zh-Hant.md) · [English](en.md) · [日本語](ja.md) · [한국어](ko.md) · **Français** · [Deutsch](de.md) · [Español](es.md) · [Русский](ru.md) · [Português](pt.md)

</details>

Le projet est encore jeune. Nous continuons à l’améliorer et certaines fonctions restent à affiner.

Vos morceaux préférés sont éparpillés entre plusieurs services ? QsMusic réunit la recherche, les playlists, les favoris et la lecture dans une seule application Android.

## Aperçu

| Accueil | En lecture | Paroles bilingues | Favoris par service |
| :---: | :---: | :---: | :---: |
| ![Accueil](../../screenshots/home.png) | ![En lecture](../../screenshots/player.png) | ![Paroles bilingues](../../screenshots/lyrics.png) | ![Favoris par service](../../screenshots/favorites.png) |
| **Artiste** | **Titres de l’album** | **Statistiques d’écoute** | **Réglages** |
| ![Artiste](../../screenshots/artist.png) | ![Titres de l’album](../../screenshots/album.png) | ![Statistiques d’écoute](../../screenshots/listening-stats.png) | ![Réglages](../../screenshots/settings.png) |

## Écouter de la musique

- **Recherche multiservice** — Recherchez un titre, un album ou un artiste et filtrez les résultats par service.
- **Bibliothèque** — Retrouvez playlists, favoris et écoutes récentes. Choisissez les éléments de l’accueil et leur ordre.
- **Lecture et paroles** — Suivez les paroles synchronisées, ajustez leur décalage, gérez la file d’attente ou programmez l’arrêt de la lecture.
- **Découverte** — Identifiez un morceau en cours de lecture et recevez des suggestions selon votre historique local.

Les services proposés par défaut sont NetEase Cloud Music, QQ Music, KuGou Music, Apple Music et YouTube Music. Les captures montrent aussi Spotify, en option. Les possibilités de connexion, recherche, lecture et gestion de la bibliothèque varient selon le service, les droits du compte, l’abonnement, la région et l’appareil.

## Langue de l’interface

Dix langues sont disponibles. L’application utilise la langue du système par défaut. Pour en choisir une autre, ouvrez **Moi → Réglages → Langue de l’appli**. Les titres, noms d’artistes, playlists personnelles et paroles originales ne sont pas traduits.

## Configuration requise

Android 13 ou version ultérieure. Certains services utilisent le composant WebView du système pour la connexion et la lecture.

### Compiler les sources

Installez JDK 21 et Android SDK Platform 37.2. Ouvrez la racine du projet dans Android Studio ou faites pointer `ANDROID_HOME` vers le SDK et exécutez cette commande à la racine.

```sh
./gradlew :app:assembleDebug
```

Sous Windows, utilisez `.\gradlew.bat :app:assembleDebug`. L’APK se trouve dans `app/build/outputs/apk/debug/app-debug.apk`.

### Spotify (désactivé par défaut)

1. Dans **Moi → Réglages → Comptes**, sélectionnez Spotify et lisez l’avertissement. La [politique de Spotify](https://developer.spotify.com/policy) limite l’intégration d’autres services musicaux et de paroles. Un Client ID personnel ne vaut pas autorisation d’intégration ou de distribution.
2. Enregistrez `http://127.0.0.1:8989/login` comme URI de redirection de votre application dans le [tableau de bord Spotify](https://developer.spotify.com/dashboard).
3. Si vous disposez des autorisations requises, saisissez votre Client ID de 32 caractères, cochez la case de confirmation, activez Spotify et connectez-vous sur la page d’autorisation. Ne saisissez jamais de Client Secret, jeton ou mot de passe dans ce champ.
4. Touchez la case à gauche de Spotify et confirmez la désactivation pour effacer l’identifiant et les jetons de l’appareil. Désactivez Spotify avant de changer d’identifiant. Une simple déconnexion conserve le Client ID.

## Données et autorisations

L’appareil conserve la session, les préférences, l’historique et une partie de la bibliothèque en cache. Après la connexion, les playlists et les favoris peuvent se synchroniser en arrière-plan. La recherche, la lecture, les paroles et les pochettes font appel à des services externes. Certaines requêtes transmettent les titres et noms d’artistes à d’autres plateformes.

La reconnaissance demande l’accès au micro ou au son du système selon le mode choisi. L’empreinte audio calculée sur l’appareil est envoyée à Shazam. Ne capturez que des sons que vous avez le droit d’utiliser. Avant de partager captures ou journaux, retirez les données de compte, QR codes de connexion, cookies et jetons.

## Avertissement

QsMusic est un client indépendant et non officiel, sans affiliation, mandat ni approbation des plateformes. Il ne fournit aucun droit musical, abonnement ou accès à des contenus payants. Musique, paroles, pochettes, marques et autres contenus tiers appartiennent à leurs titulaires respectifs.

Utilisez uniquement des comptes et contenus autorisés. Respectez les lois et les conditions des services. Enregistrer une pochette ne confère aucun droit de republication, d’exploitation commerciale ou de sous-licence.

Les changements des API ou sites tiers peuvent perturber la connexion, la lecture et la synchronisation ou limiter l’accès au compte. Les modifications de favoris et playlists peuvent se répercuter sur le compte d’origine. Sauvegardez les données importantes.

Ce logiciel est fourni en l’état. Dans les limites légales, les auteurs et contributeurs ne garantissent ni disponibilité, ni exactitude, ni adéquation à un usage particulier et déclinent toute responsabilité pour les pertes liées à son utilisation ou à l’impossibilité de l’utiliser. Les droits et responsabilités impératifs restent applicables.

## Licence

Le code propre à QsMusic relève de la [licence MIT](../../LICENSE). Les captures illustrent l’interface. Pochettes, paroles, photos d’artistes et logos en sont exclus. Les composants et contenus tiers conservent leurs licences. Voir les [mentions relatives aux tiers](../../THIRD_PARTY_NOTICES.md).

L’IA a contribué à une grande partie de ce projet.
