# Mnemosyne

Finds any screenshot or photo by what's in it, who's in it or what's written in it, entirely on your phone. For Android 8 and newer. No ads, no accounts, no internet access.

Mnemosyne is named after the Greek goddess of memory. The icon is a looking glass over a picture, whose two mountain peaks make an M.

> **This is an early test version, and there's no release of the app yet.** Searching by what a picture shows and by the words on it both work. Searching by person comes later.

## What it does now

- **Finds pictures by what they show,** such as "dog on a beach", "passport" or a brand's logo, once you've added a model
- **Finds them by the words on them,** even with a wrong letter or a missing accent
- **One search box** does both. A picture that matches both ways comes first
- **Filters** by screenshots or photos, date, album, and the app a screenshot came from
- **Keeps itself up to date.** New pictures are added, and deleted ones are forgotten
- **Can be stopped at any time.** A long scan waits for your charger, shows how far it's got, pauses, and carries on where it left off, even after a restart
- **Shows long screenshots** as the scrolling page they came from
- **Leaves albums out** if you'd rather not search them
- **16 themes,** four fonts and adjustable text size, shared with [Ogma](https://github.com/ItzAeksia/Ogma) and [Plutus](https://github.com/ItzAeksia/Plutus)

## Choosing a model

Searching by what a picture shows needs a model, which your browser downloads once from the [models page](https://github.com/ItzAeksia/Mnemosyne/releases/tag/models-1). Words can be searched without one.

| | Small (recommended) | Standard |
| --- | --- | --- |
| Download | About 102 MB | About 382 MB |
| Languages | English | Many |
| Right logo first, 20 brands | 19 | 12 |
| Finding everyday things, out of 1 | 0.70 | 0.58 |

The last two rows were measured on 640 test pictures. You can change model at any time, and search keeps working while the new one gets ready.

## Privacy

- It has no permission to use the internet, so nothing it reads can leave your phone
- Everything it reads is encrypted, with a key kept by your phone's own secure storage
- That data is left out of backups
- It can lock with your fingerprint, face or screen lock, and hides itself in the recent apps view
- It never changes, moves or deletes your pictures

## What's planned

- Marking the words you searched for, and buttons for links, codes, dates and phone numbers
- Grouping photos by person, if you turn it on. Face data will stay encrypted on your phone and can be deleted at any time
- Notes, tags, collections, reminders and backup
- Finding duplicates and old screenshots you probably don't need

The [`stage-1`](https://github.com/ItzAeksia/Mnemosyne/tree/stage-1) branch holds a throwaway app that tested all this on a real phone first.

## Good to know

- It reads Latin letters, as used by English and most European languages
- The word reader often misses handwriting and logos. A model finds most logos by their look
- A search by looks always has a best guess, so in a large gallery it may show something close when there's no real match
- Small needs an ARM processor, which nearly all phones have
- A large gallery takes hours to read the first time
- Android 8 can't open HEIC photos, so those are skipped there

## Build it yourself

You need JDK 17 and the Android SDK (platform 36).

```
./gradlew assembleDebug           # the app
./gradlew test                    # tests that need no phone, with an image of every screen
./gradlew connectedAndroidTest    # tests on a phone or emulator
bash tools/pack-models.sh models  # downloads, checks and packs the models
```

The model tests only run if `MODELS` points to the folder that script fills.

On GitHub, the **Build** workflow only runs when it's started by hand. It needs four secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Results and images of every screen go to the `build-report` branch.

## Credits and licence

Made by [ItzAeksia](https://github.com/ItzAeksia). Free software under the [GNU GPL, version 3 or later](LICENSE).

Text is read by [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) (Apache 2.0), run with [ONNX Runtime](https://github.com/microsoft/onnxruntime) (MIT). The index is encrypted with [SQLCipher](https://www.zetetic.net/sqlcipher/) (BSD). The models are [PE-Core](https://huggingface.co/facebook/PE-Core-S16-384) by Meta, shrunk by the [Aves](https://huggingface.co/sliderforthewin/aves-smart-search) project, and [SigLIP 2](https://huggingface.co/google/siglip2-base-patch16-224) by Google, shrunk by the [ONNX Community](https://huggingface.co/onnx-community/siglip2-base-patch16-224-ONNX) (both Apache 2.0). CLIP's word list comes from [OpenCLIP](https://github.com/mlfoundations/open_clip) (MIT). The reading code, themes and encryption come from [Plutus](https://github.com/ItzAeksia/Plutus). The fonts are Bricolage Grotesque, Literata, Atkinson Hyperlegible and JetBrains Mono. Their licences are in the [`licences`](licences) folder.
