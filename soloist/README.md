# QsMusic Soloist

Optional ARM64 playback runtime module for Android 10+ that integrates Spotify Soloist playback into Spotify account settings.

The official Spotify Soloist archive is downloaded on demand by the user, validated against pinned archive and executable SHA-256 digests, and installed atomically. Access keys are encrypted with Android Keystore. Removing the runtime clears its private files and access key. The local control socket is loopback-only without protocol authentication; use on a trusted device.

Building without this module is supported via `-PqsSoloist=false`.

## Independent manifest updates

Published official Spotify Soloist builds expire 90 days after their build date. See the [official Spotify Soloist download reference](https://developer.spotify.com/personal/documentation/soloist/reference/downloads-and-updates).

The app accepts a signed `.qsm` manifest either from the QsMusic download site (`releases/soloist/arm64.qsm`) or via local file import in Spotify settings. Only the signed manifest metadata is distributed; official Spotify binaries are never bundled or redistributed by QsMusic.

## Credits & Licensing

- Compatibility runtime adapted from [Lelonio/Square](https://github.com/Lelonio/Square/tree/3a759d325f6b27d9c0ab1e38500118f58faee13b), licensed under **GPL-3.0**. `SoloistRuntime.kt` and `ZeroConf.kt` were adapted to use Android Keystore, remove external staging, and customize the advertised device name. The native libraries in `src/main/jniLibs/arm64-v8a` are unmodified from that revision. See [corresponding native sources and build notes](https://github.com/Lelonio/Square/tree/3a759d325f6b27d9c0ab1e38500118f58faee13b/soloist).
- `libsqld.so`, `libsqc.so`, `libsqm.so`, `libsqpthread.so`, `libsqdl.so`, `libsqrt.so`: GNU C Library from Debian `glibc 2.41-12+deb13u5` (arm64), licensed under **LGPL-2.1-or-later** (corresponding source available via Debian `glibc=2.41-12+deb13u5` / snapshot.debian.org, with the byte patches documented in upstream Square).
- `libsqgcc.so`, `libsqatomic.so`: `libgcc_s` and `libatomic` from the same Debian release, licensed under **GPL-3.0 with the GCC Runtime Library Exception**.
- `libsqpulse.so`, `libsqaudit.so`, `libsqguard.so`, `libsqlaunch.so`: built from `pulse.c`, `audit.c`, `guard.c`, `launch.c` in [Lelonio/Square](https://github.com/Lelonio/Square/tree/3a759d325f6b27d9c0ab1e38500118f58faee13b/soloist) under **GPL-3.0**.
- Spotify Soloist itself is provided by Spotify and is not included in this repository; it is downloaded directly from Spotify's CDN on the user's device and used with the user's own account and key under Spotify's terms.
