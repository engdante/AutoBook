# Auto Book (Android)

Reads English books (PDF, EPUB, TXT) aloud with an on-device neural voice — no internet needed after the one-time model download.

## Install
`AutoBook.apk` (build it, or take it from the GitHub releases) (arm64 phones, Android 8+). On Xiaomi/HyperOS enable *Developer options → Install via USB* first.

```
D:\AI\android-tools\sdk\platform-tools\adb.exe install -r AIAudiobook.apk
```

## How it works
- **TTS**: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.3 (ONNX Runtime) running **Kokoro-82M v1.0**, 28 English voices (US/UK). Text → phonemes with Kokoro's own pronunciation dictionaries (misaki lexicons, ~180k US / 190k UK words, downloaded with the model), with espeak-ng (piper-phonemize) only for unknown words; years, numbers, Mr./Dr. and Roman chapter numbers are read as words. Word error rate measured with Whisper: 1.9% vs 2.7% with espeak alone.
- **Model**: downloaded in-app from HuggingFace on first use into `Android/data/com.audiobook.reader/files/models/`:
  - *Kokoro HQ* (fp32, 354 MB) — default. ~1.5× real time with 6 threads on a Dimensity 8400.
  - *Kokoro Fast* (int8, 142 MB) — smaller, but on that phone actually slower (~0.7×).
  - For development you can `adb push` `model.onnx`, `voices.bin`, `tokens.txt` into `models/kokoro-fp32/`.
- **Books**: TXT (Gutenberg header/licence stripped, chapter headings detected), EPUB (spine + TOC titles, jsoup), PDF (pdfbox-android; chapters from bookmarks, hard-wrapped lines re-joined into paragraphs). Scanned PDFs without a text layer are not supported.
- **Player**: synthesises up to 8 sentences ahead on a TTS thread and streams them to `AudioTrack`; the sentence being heard is highlighted and the position is saved. Foreground service with media notification, lock-screen / headset controls, audio focus, pause on headphone unplug, sleep timer (minutes or end of chapter).

- **MP3 export**: a whole book → one MP3 per chapter (ID3 tags, genre Audiobook) in `Audiobooks/Auto Book/<book>/` on the phone's storage, so any audiobook/music player finds it. LAME 3.100 compiled into the app (`app/src/main/cpp`). Runs in a foreground service (survives screen off), resumes after a restart, pauses while the in-app player is speaking.
  - *Kokoro*: any of the 28 voices, ~1.5× real time.
  - *Pocket TTS* (Kyutai, 160 MB one-time download from the sherpa-onnx GitHub releases): heavier and more natural (Whisper word error rate ~0.9%), ~1.1× real time on a Dimensity 8400. Voice is cloned from a recording: built-in *Bria* or your own 5–25 s clip. If `*.int8.onnx` components are put into `models/pocket-tts/`, they are used instead (≈1.8× real time but less accurate).

## Use
- **Add book** → pick a file (or *Share / Open with* → Auto Book; shared web text also works).
- Tap any sentence to jump there. ☰ chapters, ☾ sleep timer, ⚙ voice / speed / text size / model.
- Book card ⋮ → **Create MP3 audiobook** → choose model, voice, speed, bitrate. Progress, ETA and Stop/Resume appear at the top of the library; **Listen** opens the built-in MP3 player (chapter list, ±30 s, speed 0.8–2×, remembers the position per book, notification / lock-screen / headset controls via Media3). Starting it pauses live reading and vice versa.
- Automation: `am start -a com.audiobook.reader.action.PLAY` (or `.PAUSE`) `-n com.audiobook.reader/.ui.MainActivity`; export: `-a com.audiobook.reader.action.EXPORT --es book <word from title> --es engine kokoro|pocket [--ei voice N] [--ei kbps 64]`.

## Build
```
set JAVA_HOME=D:\AI\android-tools\jdk-17.0.21.1+2
gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
```
