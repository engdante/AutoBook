# Publishing Auto Book on Google Play

Everything Play Console asks for, ready to paste. Package: `app.ownapps.autobook`.

## 1. Build the upload bundle
```
set JAVA_HOME=D:\AI\GPlay\tools\jdk-17.0.21.1+2
gradlew bundleRelease      # app/build/outputs/bundle/release/app-release.aab
```
Signed with the **upload key** `D:\AI\GPlay\keys\autobook-upload.jks` (settings in `keystore.properties`, not in git).
**Back up both files** (the .jks and `autobook-keystore.properties`) somewhere safe. With Play App Signing (default for new apps) Google keeps the real signing key; if the upload key is lost it can be reset through Play support, but that takes days.

Raise `versionCode` in `app/build.gradle.kts` for every upload.

### Test before uploading
`gradlew assembleQa` builds the same code as the release (R8 minify and resource shrinking) but signed with the debug key and with the adb test actions on, so it installs over the debug build and keeps the downloaded models. The checklist and results are in `play/RELEASE_TEST.md`.

## 2. Create the app
- App name: **Auto Book – Offline Audiobooks**
- Default language: English (United States)
- App or game: App · Free
- Category: **Books & Reference**

## 3. Store listing
**Short description (≤ 80 chars)**
> Turn your EPUB, PDF and TXT books into audiobooks with natural offline voices.

**Full description**
> Auto Book reads your English books aloud with natural neural voices that run entirely on your phone – no internet needed after a one-time voice download, no account, no ads, no tracking.
>
> LISTEN
> • Starts with Alice's Adventures in Wonderland, ready to play
> • Find and add over 70,000 free classics from Project Gutenberg with one tap
> • Open your own EPUB, PDF (with a text layer) or TXT files, or share text from any app
> • 7 natural voices (US and UK) for fast phones, and 3 fast voices that read live on any phone
> • Listen to every voice before you download it; the app tests your phone and tells you which voices it can read live
> • Adjustable speed
> • Follow along: the sentence being read is highlighted; tap any sentence to jump there
> • Chapters, sleep timer, lock-screen and headset controls
>
> CREATE AUDIOBOOKS
> • Turn a whole book into an M4B audiobook with chapters and cover, or MP3 files per chapter
> • Works with any audiobook player; runs in the background
> • Natural pauses, even loudness (−20 LUFS), and front/back matter (copyright, contents, about the author…) skipped automatically
> • Optional Pocket TTS voice cloned from a short recording, with every sentence checked by speech recognition and re-read if a word was missed
>
> PRIVATE BY DESIGN
> Your books never leave your phone. Open source: github.com/engdante/AutoBook

**Graphics needed** (make from phone screenshots):
- App icon 512×512 PNG: `D:\AI\GPlay\core\brand\icon-autobook-512.png`
- Feature graphic 1024×500: `D:\AI\GPlay\core\brand\feature-autobook-1024x500.png` (made by `core/brand/make_feature.py`)
- 2–8 phone screenshots: ready in `play/screenshots/` (made on the Redmi Note 9S, 1080×2400)

## 4. App content (Policy → App content)
- **Privacy policy URL**: `https://engdante.github.io/ownapps/autobook/privacy/` (repo `engdante/ownapps`, GitHub Pages must be on)
- **Ads**: No
- **App access**: All functionality available without special access
- **Content rating**: questionnaire → Reference/Books, no violence etc. → Everyone
- **Target audience**: 13+ (or 18+; choosing under-13 adds Families requirements)
- **News app**: No · **Government app**: No · **Financial features**: None · **Health**: No

### Data safety
- Does your app collect or share any of the required user data types? **No**
  (Model downloads send no user data; purchases are handled by Google Play and are not "collected" by the developer.)
- Is all data encrypted in transit? **Yes** (HTTPS)
- Can users request deletion? Not applicable (nothing collected) – answer per form; mention uninstall removes local data.

### Foreground service permissions
Declare both types with a short video (screen recording) of each:
- **Media playback** (`FOREGROUND_SERVICE_MEDIA_PLAYBACK`): "Reads the user's book aloud and plays exported audiobooks with the screen off; media notification with play/pause."
- **Special use** (`FOREGROUND_SERVICE_SPECIAL_USE`): "When the user taps *Create audiobook*, the app converts a whole book to an audio file with on-device text-to-speech. This takes from minutes to several hours and must continue with the screen off; a notification shows progress and a Stop button. No other foreground service type fits: mediaProcessing and dataSync are limited to 6 hours per day, and a long book on a slower phone needs more."

## 5. Tips (Monetize → Products → In-app products)
Needs a payments profile (Play Console → Setup → Payments profile). Create three **one-time, consumable** products, then *Activate*:

| Product ID | Name | Suggested price |
|---|---|---|
| `tip_coffee` | A coffee | €1.99 / $1.99 |
| `tip_coffee_cake` | Coffee and cake | €4.99 / $4.99 |
| `tip_lunch` | Lunch | €9.99 / $9.99 |

Description for each: "A thank-you tip to support Auto Book's development. It does not unlock anything."
Products can only be created after a first AAB has been uploaded (any track). To test purchases, add your Google account under Setup → License testing and install from the internal testing track.

## 6. Release
1. Testing → **Internal testing** → create release → upload `app-release.aab` → add testers → roll out.
2. Install from the opt-in link, test tips (license tester accounts are not charged).
3. New personal developer accounts must run a **closed test with at least 12 testers for 14 days** before production access is granted.
4. Production → create release with the same AAB (or a newer one).

## Licences
Voices and content, all listed in the in-app *About*: Kokoro (Apache-2.0), Kristin and Bryce (public domain), Lily / Kitten TTS (Apache-2.0), Pocket TTS (CC-BY-4.0, credited), Moonshine (MIT), books from Project Gutenberg (public domain in the USA; the bundled Alice keeps its Gutenberg licence header). A British male voice (Piper "aru") was left out on purpose: its export is based on a dataset with an unclear licence.

The app is GPL-3.0 (`LICENSE`), as required by espeak-ng (used for unknown words, through piper-phonemize); its source is public on GitHub. The in-app *About* screen states the licence, lists all components and links to the source. GPL allows selling and in-app purchases; it only requires that the source stays available.
