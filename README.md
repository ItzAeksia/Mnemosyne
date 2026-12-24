# Mnemosyne

Finds any screenshot or photo by what's in it, who's in it or what's written in it, entirely on your phone. For Android 8 and newer. No ads, no accounts, no internet access.

Mnemosyne is named after the Greek goddess of memory. Her icon is an M made of picture frames.

> **This is an early test version, and there's no release yet.** Searching by the words in a picture works. Searching by what a picture shows comes next.

## What it does now

- **Reads the words** in your screenshots, and photos too if you like, newest first
- **Finds them again** as you type, even with a wrong letter or a missing accent
- **Keeps itself up to date.** New pictures are added, and deleted ones are forgotten
- **Can be stopped at any time.** A long scan waits for your charger, shows how far it's got, pauses, and carries on where it left off, even after a restart
- **Shows long screenshots** as the scrolling page they came from
- **Leaves albums out** if you'd rather not search them
- **16 themes,** four fonts and adjustable text size, shared with [Ogma](https://github.com/ItzAeksia/Ogma) and [Plutus](https://github.com/ItzAeksia/Plutus)

## Privacy

- It has no permission to use the internet, so nothing it reads can leave your phone
- Everything it reads is encrypted, with a key kept by your phone's own secure storage
- That data is left out of backups
- It can lock with your fingerprint, face or screen lock, and hides itself in the recent apps view
- It never changes, moves or deletes your pictures

## What's planned

- Searching by what a picture shows, such as "dog on a beach", with a choice of two models to download
- Marking the words you searched for, and buttons for links, codes, dates and phone numbers
- Grouping photos by person, if you turn it on. Face data will stay encrypted on your phone and can be deleted at any time
- Notes, tags, collections, reminders and backup
- Finding duplicates and old screenshots you probably don't need

The [`stage-1`](https://github.com/ItzAeksia/Mnemosyne/tree/stage-1) branch holds a throwaway app that tested all this on a real phone first.

## Good to know

- It reads Latin letters, as used by English and most European languages
- Logos and handwriting are often missed
- A large gallery takes hours to read the first time
- Android 8 can't open HEIC photos, so those are skipped there

## Build it yourself

You need JDK 17 and the Android SDK (platform 36).

```
./gradlew assembleDebug           # the app
./gradlew test                    # tests that need no phone, with an image of every screen
./gradlew connectedAndroidTest    # tests on a phone or emulator
```

On GitHub, the **Build** workflow only runs when it's started by hand. It needs four secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Results and images of every screen go to the `build-report` branch.

## Credits and licence

Made by [ItzAeksia](https://github.com/ItzAeksia). Free software under the [GNU GPL, version 3 or later](LICENSE).

Text is read by [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) (Apache 2.0), run with [ONNX Runtime](https://github.com/microsoft/onnxruntime) (MIT). The index is encrypted with [SQLCipher](https://www.zetetic.net/sqlcipher/) (BSD). The reading code, themes and lock key come from [Plutus](https://github.com/ItzAeksia/Plutus). The fonts are Bricolage Grotesque, Literata, Atkinson Hyperlegible and JetBrains Mono. Their licences are in the [`licences`](licences) folder.
