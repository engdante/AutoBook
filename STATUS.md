# Статус на проекта Auto Book

*Обновено: 9 декември 2026*

## Къде сме
Приложението е готово за първо качване в Google Play. **Чакаме Google да потвърди профила на разработчика** (Play Console developer verification). Докато това не стане, нищо не може да се качи.

Кодът е в `main` и е качен в GitHub (https://github.com/engdante/AutoBook). Последните commit-и:
- `f1ccaf1` – лиценз GPL-3.0
- `aed85a6` – подготовка за Google Play (API 36, бакшиши през Play Billing, екран About/лицензи)
- `464366b` – M4B експорт, нормализиране на звука, проверка с разпознаване на реч, пропускане на служебните страници

## Какво е направено
- **M4B експорт** (по подразбиране): един AAC файл с маркери за главите (Nero `chpl` и QuickTime), тагове и корица (от EPUB или генерирана). MP3 за всяка глава остава като опция. Вграденият плейър пуска M4B глава по глава.
- **Паузи според контекста**: запетая ~0.2 s, изречение ~0.4 s, абзац ~0.75 s, заглавие 1.3 s, разделител на сцени 1.6 s, край на глава 2 s (`tts/Pauses.kt`).
- **Нормализиране на звука** до −20 LUFS с лимитер на −3 dBFS (`tts/Loudness.kt`). Преди: Kokoro около −25 LUFS.
- **Проверка на всяко изречение** за Pocket TTS с Moonshine Tiny ASR, до 3 опита (`tts/SpeechCheck.kt`). Около 25% по-бавно.
- **Пропускане на служебните страници** (copyright, съдържание, About the author…) при експорт; нова книга започва от първата глава (`book/BookMatter.kt`).
- **Google Play**: пакет `com.engdante.autobook`, target/compile SDK 36, версия 1.1 (versionCode 2), AGP 8.13.2, Gradle 8.14.3, Kotlin 2.2.10.
- **Бакшиши през Google Play Billing** (`support/Tips.kt`, `ui/SupportUi.kt`): жълт бутон „Buy me a coffee“ в библиотеката. Външният линк към buymeacoffee.com е махнат от приложението (правилата на Play) и остава само в README.
- **Екран About (ⓘ)**: версия, лиценз, линк към кода и към политиката, списък с лицензите на компонентите.
- **adb автоматизацията** (EXPORT, DELETE_MP3, PLAY_MP3, DOWNLOAD_ASR…) работи **само в debug версията**.
- **Документи**: `PRIVACY.md` (URL за Play: https://github.com/engdante/AutoBook/blob/main/PRIVACY.md), `play/PLAY_CONSOLE.md` (всичко за Play Console), `LICENSE` (GPL-3.0).

## Подписване (важно)
- **Upload ключ**: `D:\AI\android-keys\autobook-upload.jks`, alias `upload`.
- **Паролите**: `D:\AI\android-keys\autobook-keystore.properties`; копие в `keystore.properties` в корена на проекта (игнорира се от git).
- **Резервно копие**: папката `D:\AI\android-keys\` трябва да се архивира извън компютъра. Никога не се commit-ва.

## Следващи стъпки (след потвърждаване на профила)
Подробно: `play/PLAY_CONSOLE.md`.
1. `gradlew bundleRelease` → `app\build\outputs\bundle\release\app-release.aab`.
2. Play Console → Create app → Internal testing → качи AAB-а.
3. Monetize → In-app products: създай консумируеми `tip_coffee`, `tip_coffee_cake`, `tip_lunch` и ги активирай. Преди това е нужен payments profile.
4. Setup → License testing: добави своя акаунт, за да тестваш бакшишите без плащане.
5. App content: privacy policy URL, Data safety („не събира данни“), content rating, обяснение и видео за foreground service (mediaPlayback и specialUse). Текстовете са в `PLAY_CONSOLE.md`.
6. Графики: иконка 512×512, банер 1024×500, 2–8 скрийншота.
7. Затворен тест: поне 12 тестери за 14 дни (изискване за нови лични акаунти), после production.
8. При всяко следващо качване вдигни `versionCode` в `app/build.gradle.kts`.

## Състояние на телефона (Xiaomi 2412DPC0AG, HyperOS)
- Инсталирана е **debug** версията на `com.engdante.autobook`. Старото `com.audiobook.reader` е деинсталирано.
- Моделите Kokoro HQ и Moonshine са копирани. Pocket TTS **не е** свален в новото приложение.
- В библиотеката е останала тестовата книга „The Lighthouse Keeper“; трябва да се изтрие ръчно.
- **Преди инсталиране от Play** debug версията трябва да се деинсталира (различен подпис).

## Особености при тестване (за следващия агент)
- **adb**: `D:\AI\android-tools\sdk\platform-tools\adb.exe`; JDK: `D:\AI\android-tools\jdk-17.0.21.1+2`; SDK: `D:\AI\android-tools\sdk` (с cmdline-tools/sdkmanager).
- **Xiaomi блокира `input tap/keyevent`** (INJECT_EVENTS). UI-то не може да се натиска през adb, освен ако не се включи „USB debugging (Security settings)“.
- **Нов пакет през USB** изисква потвърждение на екрана: телефонът трябва да е отключен. Обновяване на вече инсталиран пакет минава без потвърждение.
- **Git Bash** преобразува пътища като `/sdcard/...`: ползвай `MSYS_NO_PATHCONV=1`. Скриптове за телефона пиши с LF (не CRLF).
- **Скрийншот**: `adb shell screencap -p /sdcard/Download/x.png`, после `adb pull`. `exec-out` през PowerShell поврежда PNG-то.
- **Импорт на книга без UI**: качи файла в `/sdcard/Download`, вземи `_id` с `content query --uri content://media/external/file`, после `am start -a android.intent.action.VIEW -d content://media/external/file/<id> --grant-read-uri-permission -n com.engdante.autobook/com.audiobook.reader.ui.MainActivity`. При импорт приложението отваря книгата и започва да чете; експортът чака, докато тече четене (спри с `action.PAUSE`).
- **Проверка на M4B на PC**: ffmpeg (imageio-ffmpeg), mutagen и pyloudnorm в Python venv.

## Идеи за после
- Предварителен преглед: една страница с избрания глас и паузи преди дълъг експорт.
- Речник за произношение, който потребителят може да редактира (имена, измислени думи).
- Отметки и бележки в четеца и в M4B плейъра.
- Разделяне на много дълги експорти на части (~10 часа на файл).
- По-добро разпознаване на главите в PDF без отметки.
- Unit тестове (`Segmenter`, `Pauses`, `BookMatter`, `M4bWriter`) и CI в GitHub Actions.
- Проверката с разпознаване на реч може да се разшири и за Kokoro (там повторен опит не помага, но може да се маркират проблемни места).
