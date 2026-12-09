# Auto Book – Privacy Policy

*Last updated: 9 December 2026*

Auto Book reads books aloud on your phone. It is built so that your books and your listening stay on your device.

## What the app does not do
- No account, no sign-in.
- No ads, no analytics, no crash reporting, no tracking of any kind.
- Your books, their text, your reading positions, voice recordings you add and the audiobooks you create are **never uploaded**. They are stored only on your phone (in the app's storage, and exported audiobooks in the `Audiobooks/Auto Book` folder you can see in any file manager).

## Network access
The app uses the internet only to **download voice and speech-recognition models** the first time you choose them:
- Kokoro voice model and pronunciation dictionaries – from Hugging Face (`huggingface.co`)
- Pocket TTS voice model – from GitHub (`github.com`)
- Moonshine speech recognition (optional sentence check) – from Hugging Face

These are plain file downloads. Like any web server, those sites see your IP address and the file requested; the app sends no personal data with them. See the privacy policies of [Hugging Face](https://huggingface.co/privacy) and [GitHub](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement).

## Tips
Tips ("Buy me a coffee") are optional in-app purchases handled entirely by **Google Play**. The app never sees your payment details; Google processes the payment under the [Google Privacy Policy](https://policies.google.com/privacy). The app only learns that a tip was completed, to say thank you.

## Permissions
- **Notifications** – to show playback controls and audiobook-creation progress.
- **Foreground service** – to keep reading and audiobook creation running while the screen is off.
- **Internet** – only for the model downloads above.

## Children
The app does not collect personal data from anyone, including children.

## Deleting your data
Uninstalling the app removes everything it stored, except audiobooks you exported to the `Audiobooks` folder, which you can delete in the app (Delete on the audiobook) or with any file manager.

## Contact
Questions: open an issue at <https://github.com/engdante/AutoBook/issues>.
