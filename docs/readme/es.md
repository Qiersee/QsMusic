# QsMusic

<details>
<summary>🌐 Español · Elegir idioma / Languages</summary>

[简体中文](../../README.md) · [繁體中文](zh-Hant.md) · [English](en.md) · [日本語](ja.md) · [한국어](ko.md) · [Français](fr.md) · [Deutsch](de.md) · **Español** · [Русский](ru.md) · [Português](pt.md)

</details>

El proyecto es reciente. Seguimos mejorándolo y todavía hay funciones que necesitan ajustes.

¿Tienes tus canciones favoritas repartidas entre varios servicios? QsMusic reúne la búsqueda, las listas, los favoritos y la reproducción en una sola aplicación para Android.

## Capturas

| Inicio | En reproducción | Letras bilingües | Favoritos por servicio |
| :---: | :---: | :---: | :---: |
| ![Inicio](../../screenshots/home.png) | ![En reproducción](../../screenshots/player.png) | ![Letras bilingües](../../screenshots/lyrics.png) | ![Favoritos por servicio](../../screenshots/favorites.png) |
| **Artista** | **Canciones del álbum** | **Estadísticas** | **Ajustes** |
| ![Artista](../../screenshots/artist.png) | ![Canciones del álbum](../../screenshots/album.png) | ![Estadísticas](../../screenshots/listening-stats.png) | ![Ajustes](../../screenshots/settings.png) |

## Escuchar música

- **Búsqueda unificada** — Busca canciones, álbumes o artistas y filtra los resultados por servicio.
- **Biblioteca** — Consulta listas, favoritos y escuchas recientes. Decide qué aparece en Inicio y en qué orden.
- **Reproducción y letras** — Sigue las letras sincronizadas, ajusta el desfase, organiza la cola o programa un temporizador de apagado.
- **Descubrir música** — Identifica la canción que está sonando y recibe recomendaciones basadas en tu historial local.

Los servicios disponibles por defecto son NetEase Cloud Music, QQ Music, KuGou Music, Apple Music y YouTube Music. Las capturas también muestran Spotify, que es opcional. El inicio de sesión, la búsqueda, la reproducción y la biblioteca varían según el servicio, los permisos de la cuenta, la suscripción, la región y el dispositivo.

## Idioma de la interfaz

La aplicación admite diez idiomas y usa el del sistema por defecto. Puedes cambiarlo en **Yo → Ajustes → Idioma de la app**. No se traducen los títulos, nombres de artistas, listas personales ni letras originales.

## Requisitos

Android 13 o posterior. Algunos servicios utilizan el WebView del sistema para iniciar sesión y reproducir música.

### Compilar desde el código fuente

Instala JDK 21 y Android SDK Platform 37.2. Abre la raíz del proyecto en Android Studio o configura `ANDROID_HOME` con la ruta del SDK y ejecuta este comando desde la raíz.

```sh
./gradlew :app:assembleDebug
```

En Windows, ejecuta `.\gradlew.bat :app:assembleDebug`. El APK se genera en `app/build/outputs/apk/debug/app-debug.apk`.

### Spotify (desactivado por defecto)

1. En **Yo → Ajustes → Cuentas**, toca Spotify y lee el aviso. La [política de Spotify](https://developer.spotify.com/policy) restringe la integración con otros servicios de música y letras. Un Client ID propio no concede permiso para integrar o distribuir.
2. Registra `http://127.0.0.1:8989/login` como URI de redirección de tu aplicación en el [panel de desarrolladores de Spotify](https://developer.spotify.com/dashboard).
3. Solo si cuentas con los permisos necesarios, introduce tu Client ID de 32 caracteres, marca la casilla, activa Spotify e inicia sesión en la página de autorización. Nunca introduzcas un Client Secret, un token o una contraseña en el campo del ID.
4. Toca la casilla a la izquierda de Spotify y confirma la desactivación para borrar el ID y los tokens del dispositivo. Desactiva Spotify antes de cambiar de ID. Cerrar sesión conserva el ID.

## Datos y permisos

La sesión, las preferencias, el historial y parte de la biblioteca se guardan en el dispositivo. Tras iniciar sesión, las listas y los favoritos pueden sincronizarse en segundo plano. Las búsquedas, la reproducción, las letras y las portadas usan servicios externos. Algunas consultas envían títulos y nombres de artistas a otras plataformas.

El reconocimiento solicita acceso al micrófono o al audio del sistema según el modo elegido. La huella acústica se calcula en el dispositivo y se envía a Shazam. Captura solo audio autorizado. Antes de compartir capturas o registros, elimina datos de cuenta, códigos QR de acceso, cookies y tokens.

## Aviso legal

QsMusic es un cliente independiente y no oficial. No representa a las plataformas ni cuenta con su afiliación o respaldo. No concede derechos musicales, suscripciones ni acceso a contenido de pago. La música, las letras, las portadas, las marcas y demás contenidos de terceros pertenecen a sus titulares.

Usa solo cuentas y contenidos autorizados. Respeta las leyes y las condiciones de cada servicio. Guardar una portada no otorga derechos de republicación, uso comercial ni sublicencia.

Los cambios en las API o páginas externas pueden afectar al inicio de sesión, la reproducción, el acceso a la cuenta y la sincronización. Editar favoritos y listas puede modificar directamente la cuenta del servicio. Haz copias de seguridad de los datos importantes.

El programa se ofrece tal cual. En la medida permitida por la ley, los autores y colaboradores no garantizan la disponibilidad, la exactitud ni la idoneidad para un fin concreto y no responden por pérdidas derivadas del uso o la imposibilidad de uso. Se mantienen los derechos y responsabilidades irrenunciables.

## Licencia

El código propio de QsMusic se publica bajo la [licencia MIT](../../LICENSE). Las capturas ilustran la interfaz. Las portadas, letras, fotos de artistas y logotipos quedan fuera de la licencia. Los componentes y materiales de terceros conservan sus licencias. Consulta los [avisos de terceros](../../THIRD_PARTY_NOTICES.md).

La IA ha participado en la creación de gran parte de este proyecto.
