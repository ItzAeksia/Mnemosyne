# Mnemosyne

Finds any screenshot or photo by what's written in it or what's in the picture, entirely on your phone. For Android. No ads, no accounts, no internet access.

Mnemosyne is named after the Greek goddess of memory.

> **There's no app to use yet.** It's being planned and tested in stages. The current one checks that everything it depends on is quick and accurate enough on a real phone.

## Where it's up to

**Stage 1: test before building.** The code is on the [`stage-1`](https://github.com/ItzAeksia/Mnemosyne/tree/stage-1) branch. It's a throwaway app that takes about 200 of your own pictures and measures:

- Reading text in screenshots and photos, including long scrolling screenshots
- Finding pictures by what they show, with four different models
- Searching an encrypted index of 20,000 made-up pictures, typos included
- Speed, heat, battery and memory

It has no internet permission. Its results page holds only numbers, never pictures, names or text.

## What it will do

- Search words in pictures and what pictures show, from one search box
- Pick up new screenshots and photos by itself
- Turn links, codes, dates and phone numbers into buttons
- Notes, tags, collections and reminders
- Find duplicates and old screenshots you probably don't need, and never delete anything without asking

## Build it yourself

You need JDK 17 and the Android SDK (platform 36). On the `stage-1` branch:

```
./gradlew assembleDebug    # the test app
./gradlew :core:test       # tests
```

The model tests only run if `MODELS` points to a folder holding the files listed in `core/src/main/resources/models.txt`.

On GitHub, the **Build** workflow only runs when it's started by hand. It needs four secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

## Credits and licence

Made by [ItzAeksia](https://github.com/ItzAeksia). Free software under the [GNU GPL, version 3 or later](LICENSE).

Text is read by [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) (Apache 2.0), run with [ONNX Runtime](https://github.com/microsoft/onnxruntime) (MIT). The reading code comes from [Plutus](https://github.com/ItzAeksia/Plutus). The index is encrypted with [SQLCipher](https://www.zetetic.net/sqlcipher/) (BSD).

The meaning models aren't included and are downloaded separately: [PE-Core](https://huggingface.co/facebook/PE-Core-S16-384) and [SigLIP 2](https://huggingface.co/google/siglip2-base-patch16-224) (Apache 2.0), [TinyCLIP](https://github.com/wkcn/TinyCLIP) and [OpenCLIP](https://github.com/mlfoundations/open_clip) (MIT). CLIP's word list comes from OpenCLIP.
