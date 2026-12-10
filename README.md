# Auto Book

Reads your e-books aloud on your phone with natural voices that run offline. Android, package `app.ownapps.autobook`.
Google Play: https://play.google.com/store/apps/details?id=app.ownapps.autobook

Auto Book is free software under the GNU General Public License v3.0 (`LICENSE`), because it includes espeak-ng.
This repository holds its complete source: the app (`android_audiobook/`) and the OwnApps modules it is built with (`core/`).

## Build
- JDK 17, Android SDK 36, NDK 27.2.
- sherpa-onnx 2.0.3 Android AAR (Apache-2.0, https://github.com/k2-fsa/sherpa-onnx/releases): put it at
  `core/maven/com/k2fsa/sherpa-onnx/2.0.3/sherpa-onnx-2.0.3.aar` (with its `.pom`).
- `cd android_audiobook` and `gradlew assembleDebug`.

More in `android_audiobook/README.md`. Privacy policy: https://engdante.github.io/ownapps/autobook/privacy/
