# QsMusic

<details>
<summary>🌐 Español · Elegir idioma / Languages</summary>

[简体中文](../../README.md) · [繁體中文](zh-Hant.md) · [English](en.md) · [日本語](ja.md) · [한국어](ko.md) · [Français](fr.md) · [Deutsch](de.md) · **Español** · [Русский](ru.md) · [Português](pt.md)

</details>

¿Tienes tus canciones favoritas repartidas entre varios servicios? QsMusic reúne la búsqueda, las listas, los favoritos y la reproducción en una sola aplicación para Android.

**[Descargar APK](https://qsmusic.qiersee.com/)** · [GitHub Releases](https://github.com/Qiersee/QsMusic/releases/latest) · [Notas de versión](https://github.com/Qiersee/QsMusic/releases) · Android 10 o posterior

Para la mayoría de los dispositivos, descarga la versión ARM64, que ocupa menos espacio.

El proyecto es reciente. Seguimos mejorándolo y todavía hay funciones que necesitan ajustes.

<img src="1000-downloads.png" width="280" alt="QsMusic alcanzó las 1.000 descargas entre GitHub y la web oficial el 31 de diciembre de 2026">

## Capturas

| Inicio | En reproducción | Letras bilingües | Favoritos por servicio |
| :---: | :---: | :---: | :---: |
| ![Inicio](../../screenshots/home.png) | ![En reproducción](../../screenshots/player.png) | ![Letras bilingües](../../screenshots/lyrics.png) | ![Favoritos por servicio](../../screenshots/favorites.png) |
| **Artista** | **Canciones del álbum** | **Estadísticas** | **Ajustes** |
| ![Artista](../../screenshots/artist.png) | ![Canciones del álbum](../../screenshots/album.png) | ![Estadísticas](../../screenshots/listening-stats.png) | ![Ajustes](../../screenshots/settings.png) |

## Escuchar música

- **Búsqueda unificada** — Busca canciones, álbumes o artistas y filtra los resultados por servicio.
- **Explora cada servicio** — La pestaña Plataformas, en versión preliminar, reúne recomendaciones, clasificaciones y listas personales de cada servicio.
- **Biblioteca** — Consulta listas, favoritos y escuchas recientes. Decide qué aparece en Inicio y en qué orden.
- **Cola de reproducción** — Cambia el orden de las canciones o ajusta el temporizador de apagado.
- **Reproducción y sonido** — Añade música local a la cola, ajusta el ecualizador y la normalización del volumen, y elige un efecto de cristal para el minirreproductor.
- **Sigue la letra** — Mantén pulsado el botón de letras en la parte inferior del reproductor para cambiar de fuente. Ajusta la sincronización o muestra letras flotantes. Si hay marcas de tiempo por palabra, puedes iluminar el texto en alfabeto latino letra a letra.
- **Escucha sin conexión** — Configura la caché automática y su límite. Si el servicio lo permite, descarga varias canciones a la vez en la carpeta que elijas.
- **Descubrir música** — Identifica la canción que está sonando y recibe recomendaciones basadas en tu historial local.

Los servicios disponibles por defecto son NetEase Cloud Music, QQ Music, KuGou Music, Bilibili, Soda Music, Apple Music y YouTube Music. Las capturas también muestran Spotify, que es opcional. El inicio de sesión, la búsqueda, la reproducción y la biblioteca varían según el servicio, los permisos de la cuenta, la suscripción, la región y el dispositivo.

Una copia ZIP permite transferir ajustes, historiales de reproducción y búsqueda, estadísticas y preferencias de letras. El archivo no está cifrado y excluye credenciales, archivos de música y listas en la nube. La importación sobrescribe los datos locales correspondientes.

## Crea tu reproductor con QsmCore

[QsmCore](https://github.com/Qiersee/QsmCore) es una biblioteca Kotlin/JVM extraída de QsMusic. Permite buscar en varios catálogos, gestionar la cola, conservar la posición al cambiar de fuente y sincronizar letras. Incluye adaptadores para Android y dos fuentes de demostración sin conexión. Para servicios comerciales debes aportar los clientes, el inicio de sesión y la autorización.

[Primeros pasos](https://github.com/Qiersee/QsmCore) · [API](https://github.com/Qiersee/QsmCore/blob/main/docs/api.md) · [Android](https://github.com/Qiersee/QsmCore/blob/main/docs/android.md) · [Añadir una fuente](https://github.com/Qiersee/QsmCore/blob/main/docs/provider.md)

## Idioma de la interfaz

La aplicación admite diez idiomas y usa el del sistema por defecto. Puedes cambiarlo en **Yo → Ajustes → Idioma de la app**. No se traducen los títulos, nombres de artistas, listas personales ni letras originales.

## Requisitos

Android 10 o posterior. Algunos servicios utilizan el WebView del sistema para iniciar sesión y reproducir música.

Android 10 y 11 usan un efecto ligero de cristal esmerilado en la navegación, el minirreproductor y los menús. Android 12 usa el desenfoque del sistema. Android 13 y versiones posteriores también admiten la refracción del cristal.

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

Desde Acerca de QsMusic puedes enviar comentarios anónimos. Tu mensaje y los datos opcionales (captura, dispositivo o diagnóstico) se envían a feedback.qiersee.com. Elimina tus mensajes en Mis consultas. Al desinstalar o borrar los datos pierdes el acceso y los mensajes permanecen en el servidor.

## Aviso legal

QsMusic es un cliente independiente y no oficial. No representa a las plataformas ni cuenta con su afiliación o respaldo. No concede derechos musicales, suscripciones ni acceso a contenido de pago. La música, las letras, las portadas, las marcas y demás contenidos de terceros pertenecen a sus titulares.

Usa solo cuentas y contenidos autorizados. Respeta las leyes y las condiciones de cada servicio. Guardar una portada no otorga derechos de republicación, uso comercial ni sublicencia.

Los cambios en las API o páginas externas pueden afectar al inicio de sesión, la reproducción, el acceso a la cuenta y la sincronización. Editar favoritos y listas puede modificar directamente la cuenta del servicio. Haz copias de seguridad de los datos importantes.

El programa se ofrece tal cual. En la medida permitida por la ley, los autores y colaboradores no garantizan la disponibilidad, la exactitud ni la idoneidad para un fin concreto y no responden por pérdidas derivadas del uso o la imposibilidad de uso. Se mantienen los derechos y responsabilidades irrenunciables.

## Licencia

El código propio de QsMusic se publica bajo la [licencia MIT](../../LICENSE). Las capturas ilustran la interfaz. Las portadas, letras, fotos de artistas y logotipos quedan fuera de la licencia. Los componentes y materiales de terceros conservan sus licencias. Consulta los [avisos de terceros](../../THIRD_PARTY_NOTICES.md).

La IA ha participado en la creación de gran parte de este proyecto.
