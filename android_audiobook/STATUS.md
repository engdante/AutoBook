# Статус на проекта Auto Book

*Обновено: 10 декември 2026*

## Промени на 10.12.2026 (общата основа на OwnApps, `D:\AI\GPlay\core`)
- **Стил на студиото:** `core/studio-ui`: About с обещанията на OwnApps и „More apps“, стандартен диалог за бакшиши, `ModelCard`.
- **Нова икона:** символът в цвета на хартията върху синьото `#1F3A5F` и етикет „own“ в ъгъла. Генерира се от `core/brand/make_icons.py` (не се редактира на ръка). Има и монохромен слой и кръгла икона. Иконата за Play е `core/brand/icon-autobook-512.png`.
- **Свалянето на Kokoro минава през `core/model-manager`:** каталогът с размери и sha256 е в `app/src/main/assets/models.json`, `tts/ModelManager.kt` е тънък адаптер. Сваляне с продължаване, проверка на sha256 и на свободното място. Проверено на телефона: вече сваленият HQ остава, Kokoro Fast се сваля, проверява се и се изтрива. Pocket TTS и Moonshine още се свалят по стария начин.
- **Говорът е в `core/speech`:** Kokoro, Pocket, Moonshine, G2P, нормализиране на звука и WAV. В `tts/` остават само частите на приложението: `ModelManager`, `PocketModel` (сваляне и гласове), `AsrModel`, `Pauses`, `TtsEngine`. sherpa-onnx AAR вече не е в `app/libs`, а в `core/maven`. **Moonshine се сваля през каталога.**
- Тестовият телефон вече е Redmi Note 9S (`192.168.110.29`, безжичен adb). На него са Kokoro HQ и Moonshine. Проверено на 10.12.2026: четене, MP3 експорт, сваляне на Moonshine.
- **Бързи гласове (10.12.2026):** Kristin, Lily, Bryce, Oliver (Piper/Kitten) в раздел „Fast voices“, свалят се през каталога. Четат на Redmi 2 до 5 пъти по-бързо от реално време. Експортът още е само с Kokoro/Pocket. adb: `am start -a com.audiobook.reader.action.PLAY --es lightVoice kristin|bryce|aru-02|kitten-5|none`.
- **По-кратък списък (10.12.2026, по желание на собственика):** от Kokoro остават само 7-те гласа, които имаха звезда (`KOKORO_VOICES` в `core/speech`): Heart, Bella, Nicole, Michael, Fenrir, Emma, George. Звездата и филтърът по акцент са махнати. Запазен глас извън списъка става Heart. Същият списък е и в менюто на експорта.
- **Готово за качване, версия 1.2 (versionCode 3), 10.12.2026:**
  - **Oliver (Piper aru) е махнат** по решение на собственика: възможно най-малко лицензни зависимости, а един глас не си струва риска. Махнати са гласът, записът `piper-aru` в каталога и пробата. Ако някой е бил избрал Oliver, настройката пада обратно на Kokoro. Бързите гласове вече са три: Kristin, Bryce, Lily.
  - **About** изброява и гласовете (Kristin и Bryce са public domain, Kitten е Apache-2.0), и Project Gutenberg.
  - **PRIVACY.md** е обновен: бързите гласове от Hugging Face и GitHub, търсенето в gutenberg.org.
  - **`play/PLAY_CONSOLE.md`**: новото описание (Alice, безплатни книги, 7+3 гласа, тест на телефона), раздел за лицензите, пътища до иконата, графиката 1024×500 (`core/brand/make_feature.py`) и 4 скрийншота в `play/screenshots/`.
  - **Тип компилация `qa`**: release код с R8, debug подпис, adb действията са включени, отделен пакет `.qa`. Проверката преди качване и резултатите са в `play/RELEASE_TEST.md`. Под R8 на Redmi минават: първото пускане (изборът на глас и Alice), проба на глас, търсене и добавяне от Gutenberg, сваляне от HF и от архив, тест за скорост, четене на живо, споделен текст, M4B експорт (с глави, корица и заглавие), премахване на книга. AAB е подписан с upload ключа.
  - **Нови unit тестове в app (8):** `AssetsTest` проверява, че каталогът, пробите и Alice отговарят на кода; `FreeBooksTest` проверява парсера на Gutenberg (вече е javax.xml и отказва DOCTYPE).
  - Нови debug действия: `PLAY_SAMPLE`, `OPEN_BOOK`.
- **Безплатни книги (10.12.2026):** екран „Free books“ (`ui/FreeBooksScreen.kt`, `book/FreeBooks.kt`). Отваря се с „Find free books“ над списъка и от празната библиотека. Лупата в горната лента беше махната: имаше две. Търси в OPDS каталога на Project Gutenberg (`gutenberg.org/ebooks/search.opds/?query=… l.en`, около 1 s; празно търсене = най-четените) с корици `cache/epub/N/pgN.cover.medium.jpg`. „Add“ сваля `N.epub3.images`, импортира и отваря книгата. Книга, която вече е в библиотеката, показва „Open“. Gutendex беше отхвърлен: търсенето падаше след 15 s, а списъкът идваше за 76 s. Проверено на Redmi: Pride and Prejudice се намери за 0.8 s и се добави за 3.5 s (6427 изречения); екранът е видян на скрийншот. Debug: `FREE_BOOKS`, `ADD_FREE --es q …`, `REMOVE_BOOK --es q …`.
- **Начална книга:** `assets/books/alice.epub` (Gutenberg #11, 185 KB) се добавя при първо пускане, само ако библиотеката е празна, и само веднъж (`library/starterAdded`). Ако потребителят я изтрие, не се връща. На чисто инсталиране не е проверено: Redmi вече има книги, а не триех данните заради моделите.
- **„Заседнало“ сваляне на 159/160 MB (10.12.2026):** свалянето не беше заседнало. След като архивът се свали, телефонът разархивира около 450 MB (bz2, около 2 минути на Redmi), а екранът стоеше на последния MB. Сега model-manager има фаза `UNPACKING` с напредък (`Archives` брои прочетените байтове), а UI показва „Download complete. Now unpacking …: N%“ и „This may take a few minutes. Please don't close the app.“ (`ModelStatus.Downloading.describe`). Ако приложението се затвори по време на разархивиране, свален и проверен архив се разархивира отново, без ново сваляне. Покрито е с тестовете `archiveIsCheckedExtractedAndDeleted` и `downloadedArchiveIsUnpackedWithoutDownloadingAgain`. На телефона не е гледано, защото изисква ново сваляне.
- **Кошче вместо ⋮** на всяка книга; винаги пита преди изтриване (червен „Remove“).
- **Начален екран „Choose a voice“ (10.12.2026, по желание на собственика):** показва се при първо пускане (`Settings.voiceChosen`) и от настройките („Listen to all voices and test this phone“). Отгоре са естествените гласове (Kokoro), отдолу бързите. Всеки глас има ▶ с готова проба: 11 MP3 в `assets/voice_samples`, 640 KB, направени на телефона с debug действието `MAKE_SAMPLES`. Пробата се чува без сваляне. След „Use …“ екранът сваля модела (с прогрес) и мери скоростта (`VoiceTest`, записва се в `Settings.measuredRtf`). Казва „чете на живо“, „едва смогва“ или „твърде бавен“; в последния случай съветва Create audiobook или бърз глас. Redmi: Heart 1.58, Kristin 0.18, Bryce 0.16, Oliver 0.19, Lily 0.64. Debug: `TEST_VOICE --es key …`, `DOWNLOAD --es id …`. Самият екран не е натиснат с пръст (Xiaomi блокира input), видян е само на скрийншот.
- **„Create audiobook“ е видим:** бутон с надпис на всяка книга в библиотеката и икона в горната лента на четеца (преди беше в менюто ⋮).
- **Pocket TTS минава през каталога** (`pocket-tts`, архив с sha256, продължава прекъснато сваляне). Старото сваляне беше прекъснато от преинсталиране и оставяше половин папка с `.partial`; при старт тя се изтрива. В диалога за експорт естествените гласове също показват сваляне/прогрес, а „Start“ е неактивен без модел. Проверено на Redmi: Pocket се свали (167 s) и експортира. Работи обаче **6 пъти по-бавно от реално време** (6.9 s звук за 41 s).
- **Бързите гласове и препинателните знаци (10.12.2026):** собственикът каза, че Bryce и особено Oliver „препускат“ и не спират на запетаите. Фонемите съдържат препинанията (проверено в лога), просто малките модели почти не правят пауза. Затова `LightEngine` реже изречението при `, ; : — …` (`Clauses` в `core/speech`, не реже числа като 1,000 и 10:30, къси части се слепват със следващата) и слага паузи: запетая 200 ms, `;` 300, `:` 320, тире 260, многоточие 380. Oliver е и по-бавен (×0.85). Чака оценка на ухо.
- **Поправен бъг:** надписът с гласа в плейъра показваше Kokoro гласа (Bella) и при избран бърз глас.
- **Поправен бъг:** долната лента на четеца „шаваше“, защото кръгчето за изчакване (70 dp) беше по-голямо от бутона (64 dp), а текстът за състояние добавяше ред. Сега мястото на бутона е фиксирано, а състоянието се показва на мястото на реда с главата.
- На телефона в библиотеката е „Alice's Adventures in Wonderland“ (тестова книга, Gutenberg). Остана и тестовият „Shared text“ от експорта. И двете се трият само ръчно.
- ⚠️ **Измерено с `core/perf`:** на Redmi Note 9S Kokoro HQ е **1.5 пъти по-бавен от реално време** (RTF 1.53, без значение колко нишки), а Kokoro Fast int8 е още по-бавен (2.03). Затова четенето на живо на такъв телефон ще спира. Да се провери с ухо, после: предупреждение и съвет „Export first“ на слаби телефони, а описанието „Fast“ на int8 да се промени (на ARM не е по-бърз).

## Къде сме
Приложението е готово за първо качване в Google Play. **Чакаме Google да потвърди профила на разработчика** (Play Console developer verification). Докато това не стане, нищо не може да се качи.

**От 10.12.2026 кодът е в частното монорепо `engdante/ownapps_source`** (старата история: `_old_git/autobook.git`, repo `engdante/AutoBook`). **Публичен код (решено 10.12.2026):** Auto Book е GPL-3.0 заради espeak-ng, затова кодът му остава публичен в `engdante/AutoBook` (About → „Source code“). Работи се тук, в монорепото; `python -I publish_autobook.py` копира последния commit на `android_audiobook/` и нужните модули от `core/` (studio-ui, model-manager, speech) в `_public/AutoBook`, после commit и push там. Същата структура на папките като тук. Политиката: https://engdante.github.io/ownapps/autobook/privacy/.
Последните commit-и в старото repo:
- `f1ccaf1` – лиценз GPL-3.0
- `aed85a6` – подготовка за Google Play (API 36, бакшиши през Play Billing, екран About/лицензи)
- `464366b` – M4B експорт, нормализиране на звука, проверка с разпознаване на реч, пропускане на служебните страници

## Какво е направено
- **M4B експорт** (по подразбиране): един AAC файл с маркери за главите (Nero `chpl` и QuickTime), тагове и корица (от EPUB или генерирана). MP3 за всяка глава остава като опция. Вграденият плейър пуска M4B глава по глава.
- **Паузи според контекста**: запетая ~0.2 s, изречение ~0.4 s, абзац ~0.75 s, заглавие 1.3 s, разделител на сцени 1.6 s, край на глава 2 s (`tts/Pauses.kt`).
- **Нормализиране на звука** до −20 LUFS с лимитер на −3 dBFS (`tts/Loudness.kt`). Преди: Kokoro около −25 LUFS.
- **Проверка на всяко изречение** за Pocket TTS с Moonshine Tiny ASR, до 3 опита (`tts/SpeechCheck.kt`). Около 25% по-бавно.
- **Пропускане на служебните страници** (copyright, съдържание, About the author…) при експорт; нова книга започва от първата глава (`book/BookMatter.kt`).
- **Google Play**: пакет `app.ownapps.autobook`, target/compile SDK 36, версия 1.1 (versionCode 2), AGP 8.13.2, Gradle 8.14.3, Kotlin 2.2.10.
- **Бакшиши през Google Play Billing** (`support/Tips.kt`, `ui/SupportUi.kt`): жълт бутон „Buy me a coffee“ в библиотеката. Външният линк към buymeacoffee.com е махнат от приложението (правилата на Play) и остава само в README.
- **Екран About (ⓘ)**: версия, лиценз, линк към кода и към политиката, списък с лицензите на компонентите.
- **adb автоматизацията** (EXPORT, DELETE_MP3, PLAY_MP3, DOWNLOAD_ASR…) работи **само в debug версията**.
- **Документи**: политика `ownapps_public/autobook/privacy/` (URL за Play: https://engdante.github.io/ownapps/autobook/privacy/), `play/PLAY_CONSOLE.md` (всичко за Play Console), `LICENSE` (GPL-3.0).

## Подписване (важно)
- **Upload ключ**: `D:\AI\GPlay\keys\autobook-upload.jks`, alias `upload`.
- **Паролите**: `D:\AI\GPlay\keys\autobook-keystore.properties`; копие в `keystore.properties` в корена на проекта (игнорира се от git).
- **Резервно копие**: папката `D:\AI\GPlay\keys\` трябва да се архивира извън компютъра. Никога не се commit-ва.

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
- Инсталирана е **debug** версията на стария пакет `com.engdante.autobook` (преди смяната на `app.ownapps.autobook`). Трябва да се деинсталира: новият пакет е отделно приложение и моделите ще се свалят или копират наново. Старото `com.audiobook.reader` е деинсталирано.
- Моделите Kokoro HQ и Moonshine са копирани. Pocket TTS **не е** свален в новото приложение.
- В библиотеката е останала тестовата книга „The Lighthouse Keeper“; трябва да се изтрие ръчно.
- **Преди инсталиране от Play** debug версията трябва да се деинсталира (различен подпис).

## Особености при тестване (за следващия агент)
- **adb**: `D:\AI\GPlay\tools\sdk\platform-tools\adb.exe`; JDK: `D:\AI\GPlay\tools\jdk-17.0.21.1+2`; SDK: `D:\AI\GPlay\tools\sdk` (с cmdline-tools/sdkmanager).
- **Xiaomi блокира `input tap/keyevent`** (INJECT_EVENTS). UI-то не може да се натиска през adb, освен ако не се включи „USB debugging (Security settings)“.
- **Нов пакет през USB** изисква потвърждение на екрана: телефонът трябва да е отключен. Обновяване на вече инсталиран пакет минава без потвърждение.
- **Git Bash** преобразува пътища като `/sdcard/...`: ползвай `MSYS_NO_PATHCONV=1`. Скриптове за телефона пиши с LF (не CRLF).
- **Скрийншот**: `adb shell screencap -p /sdcard/Download/x.png`, после `adb pull`. `exec-out` през PowerShell поврежда PNG-то.
- **Импорт на книга без UI**: качи файла в `/sdcard/Download`, вземи `_id` с `content query --uri content://media/external/file`, после `am start -a android.intent.action.VIEW -d content://media/external/file/<id> --grant-read-uri-permission -n app.ownapps.autobook/com.audiobook.reader.ui.MainActivity`. При импорт приложението отваря книгата и започва да чете; експортът чака, докато тече четене (спри с `action.PAUSE`).
- **Проверка на M4B на PC**: ffmpeg (imageio-ffmpeg), mutagen и pyloudnorm в Python venv.

## Идеи за после
- Предварителен преглед: една страница с избрания глас и паузи преди дълъг експорт.
- Речник за произношение, който потребителят може да редактира (имена, измислени думи).
- Отметки и бележки в четеца и в M4B плейъра.
- Разделяне на много дълги експорти на части (~10 часа на файл).
- По-добро разпознаване на главите в PDF без отметки.
- Unit тестове (`Segmenter`, `Pauses`, `BookMatter`, `M4bWriter`) и CI в GitHub Actions.
- Проверката с разпознаване на реч може да се разшири и за Kokoro (там повторен опит не помага, но може да се маркират проблемни места).
