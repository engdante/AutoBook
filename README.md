# Auto Book (Android)

Reads English books (PDF, EPUB, TXT) aloud with an on-device neural voice — no internet needed after the one-time model download.

## Install
`AutoBook.apk` (build it, or take it from the GitHub releases) (arm64 phones, Android 8+). On Xiaomi/HyperOS enable *Developer options → Install via USB* first.

```
D:\AI\android-tools\sdk\platform-tools\adb.exe install -r AIAudiobook.apk
```

## How it works
- **TTS**: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.3 (ONNX Runtime) running **Kokoro-82M v1.0**, 28 English voices (US/UK). Text → phonemes with Kokoro's own pronunciation dictionaries (misaki lexicons, ~180k US / 190k UK words, downloaded with the model), with espeak-ng (piper-phonemize) only for unknown words; years, numbers, Mr./Dr. and Roman chapter numbers are read as words. Word error rate measured with Whisper: 1.9% vs 2.7% with espeak alone.
- **Model**: downloaded in-app from HuggingFace on first use into `Android/data/com.engdante.autobook/files/models/`:
  - *Kokoro HQ* (fp32, 354 MB) — default. ~1.5× real time with 6 threads on a Dimensity 8400.
  - *Kokoro Fast* (int8, 142 MB) — smaller, but on that phone actually slower (~0.7×).
  - For development you can `adb push` `model.onnx`, `voices.bin`, `tokens.txt` into `models/kokoro-fp32/`.
- **Books**: TXT (Gutenberg header/licence stripped, chapter headings detected), EPUB (spine + TOC titles, jsoup), PDF (pdfbox-android; chapters from bookmarks, hard-wrapped lines re-joined into paragraphs). Scanned PDFs without a text layer are not supported.
- **Player**: synthesises up to 8 sentences ahead on a TTS thread and streams them to `AudioTrack`; the sentence being heard is highlighted and the position is saved. Foreground service with media notification, lock-screen / headset controls, audio focus, pause on headphone unplug, sleep timer (minutes or end of chapter).

- **Audiobook export** to `Audiobooks/Auto Book/<book>/` on the phone's storage, so any audiobook/music player finds it. Runs in a foreground service (survives screen off), resumes after a restart, pauses while the in-app player is speaking.
  - *M4B* (default): one AAC file (Android's built-in encoder, 32–64 kbps) with chapter marks in both common forms (Nero `chpl` and a QuickTime chapter track), iTunes tags (media kind Audiobook) and a cover: the EPUB's own (kept at import) or one drawn from the title. Chapters are encoded to separate pieces and joined at the end, so a stopped export resumes per chapter.
  - *MP3*: one file per chapter (ID3 tags, genre Audiobook). LAME 3.100 compiled into the app (`app/src/main/cpp`).
- **Loudness** (export and live reading): every clip is measured as in EBU R128 / ITU BS.1770 and brought to −20 LUFS (ACX range −18…−23), keeping about ±1 dB of natural variation, with a look-ahead limiter at −3 dBFS (`tts/Loudness.kt`). Kokoro alone comes out at about −25 LUFS.
- **Sentence check** (Pocket TTS export, optional): each clip is transcribed with Moonshine Tiny (int8, 124 MB one-time download from HuggingFace) and compared word by word with the text; when two or more words are wrong/missing (>15 %) or the pace is implausible, it is re-read with more flow steps (5 → 8 → 12) and the best take is kept (`tts/SpeechCheck.kt`). About 25 % slower; in a test it caught 2 of 16 sentences with added or dropped words.
- **Front and back matter**: cover, title page, copyright, contents, "Also by", praise, about the author, newsletter sign-ups, previews and (in the last third) index, notes, bibliography, acknowledgements are left out of exports, and a new book starts reading after them (`book/BookMatter.kt`, rules only; never more than 30 % of a book). The export dialog lists what is skipped and can turn it off.
- **Pauses** (export and live reading): the models' own leading/trailing silence is trimmed and replaced by a pause chosen from context: ~0.2 s after a comma, ~0.4 s after a sentence, ~0.75 s after a paragraph, 1.3 s after a chapter heading, 1.6 s at a scene break (`* * *`, `<hr>`), 2 s at the end of a chapter (`tts/Pauses.kt`).
  - *Kokoro*: any of the 28 voices, ~1.5× real time.
  - *Pocket TTS* (Kyutai, 160 MB one-time download from the sherpa-onnx GitHub releases): heavier and more natural (Whisper word error rate ~0.9%), ~1.1× real time on a Dimensity 8400. Voice is cloned from a recording: built-in *Bria* or your own 5–25 s clip. If `*.int8.onnx` components are put into `models/pocket-tts/`, they are used instead (≈1.8× real time but less accurate).

## Use
- **Add book** → pick a file (or *Share / Open with* → Auto Book; shared web text also works).
- Tap any sentence to jump there. ☰ chapters, ☾ sleep timer, ⚙ voice / speed / text size / model.
- Book card ⋮ → **Create audiobook** → choose format (M4B / MP3), model, voice, speed, bitrate. Progress, ETA and Stop/Resume appear at the top of the library; **Listen** opens the built-in MP3 player (chapter list, ±30 s, speed 0.8–2×, remembers the position per book, notification / lock-screen / headset controls via Media3). Starting it pauses live reading and vice versa.
- Automation (**debug builds only**; release builds ignore these intents): `am start -a com.audiobook.reader.action.PLAY` (or `.PAUSE`) `-n com.engdante.autobook/com.audiobook.reader.ui.MainActivity`; export: `-a com.audiobook.reader.action.EXPORT --es book <word from title> --es engine kokoro|pocket [--es format mp3] [--ez verify true] [--ez skipMatter false] [--ei voice N] [--ei kbps 48]`.

## Build
```
set JAVA_HOME=D:\AI\android-tools\jdk-17.0.21.1+2
gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk (adb automation enabled)
gradlew bundleRelease       # app/build/outputs/bundle/release/app-release.aab for Google Play
```
Package `com.engdante.autobook`, target SDK 36. Release builds are signed with the upload key named in `keystore.properties` (not in git; without it they fall back to the debug key). Publishing steps, store texts and Data safety answers: [play/PLAY_CONSOLE.md](play/PLAY_CONSOLE.md). Privacy policy: [PRIVACY.md](PRIVACY.md).

## License
Auto Book is free software under the [GNU General Public License v3.0](LICENSE) (it includes espeak-ng, which is GPL-3.0).
Bundled and downloaded components keep their own licences: sherpa-onnx, Kokoro-82M, misaki, pdfbox-android, Media3/AndroidX (Apache-2.0), ONNX Runtime, jsoup, piper-phonemize, Moonshine (MIT), LAME (LGPL), Pocket TTS model (CC-BY-4.0).

## Support
If Auto Book is useful to you, you can support its development at **[buymeacoffee.com/engdante](https://buymeacoffee.com/engdante)**, or with a tip in the app (☕ *Buy me a coffee* in the library; paid through Google Play).
