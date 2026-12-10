# Auto Book – test before an upload

Run before every upload to Play. The **qa** build is the release code (R8 minify, resource
shrinking) signed with the debug key, with the adb test actions on, installed as a separate app
`app.ownapps.autobook.qa`: a true first install that does not touch the debug app or its models.

```
set JAVA_HOME=D:\AI\GPlay\tools\jdk-17.0.21.1+2
gradlew :app:testDebugUnitTest :speech:testDebugUnitTest :model-manager:testDebugUnitTest
gradlew :app:assembleQa :app:bundleRelease
adb install app\build\outputs\apk\qa\app-qa.apk
```
Actions: `adb shell am start -n app.ownapps.autobook.qa/com.audiobook.reader.ui.MainActivity -a com.audiobook.reader.action.<ACTION> [extras]`,
results in `adb logcat -s MainActivity Player Export`. Afterwards: `adb uninstall app.ownapps.autobook.qa`
(removes its models too) and delete `/sdcard/Audiobooks/Auto Book` if a test export was made.

## Results, version 1.2 (versionCode 3), 10 December 2026, Redmi Note 9S

### Unit tests (JVM)
| Module | Tests | Result |
|---|---|---|
| app (`AssetsTest`, `FreeBooksTest`) | 8 | pass |
| speech | 9 | pass |
| model-manager | 7 + 12 | pass |

`AssetsTest` checks that the built-in files match the code: every voice has its model in
`models.json` and no model is left without a voice, every download is https with sha256 and size,
there is exactly one sample per voice, and the starter Alice EPUB keeps its Gutenberg licence.
`FreeBooksTest` parses a saved page of Gutenberg's catalogue and refuses XML with a DOCTYPE.

### Release bundle
`app-release.aab` 42 MB, `jarsigner -verify`: verified, signed by "CN=Auto Book upload key",
SHA-256 AB:83:3F:…:78:4A (same as `keys/autobook-upload.jks`).

### qa build on the phone (R8 on)
| Check | How | Result |
|---|---|---|
| First start | launch | "Choose a voice" shown; after Back the library has Alice |
| Voice sample from assets | `PLAY_SAMPLE --es key kokoro-bm_george` | played to the end (12.2 s) |
| Gutenberg search + add | `ADD_FREE --es q frankenstein` | added, 3365 sentences |
| Model download (Hugging Face) | `DOWNLOAD --es id piper-kristin` | Installed |
| Model download (archive, GitHub) | `DOWNLOAD --es id kitten-micro` | Installed (unpacked) |
| Speed test of voices | `TEST_VOICE` | Heart 1.46, Kristin 0.19, Lily 0.64 |
| Live reading, fast voice | `PLAY --es lightVoice kristin` | plays, ~0.24 s per sentence, media session PLAYING |
| Shared text → book | `SEND` text | imported and opened |
| Export M4B (Kokoro) | `EXPORT --es book "qa export"` | 7.3 s audio, chapters (`chpl`), cover, title |
| Remove book | `REMOVE_BOOK` | removed |

Not covered by adb (Xiaomi blocks taps): tapping through the voice chooser, the download progress
text while unpacking, tips (need the Play internal track). Check these by hand once.

Store screenshots made in this run: `play/screenshots/`.
