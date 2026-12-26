# SafeBoard

A smart, open source keyboard for Android that keeps everything you type on your phone.

SafeBoard has **no internet permission**. Android itself blocks every connection, so the app cannot send your words anywhere. There is no server, no account, no ads and no tracking.

<p>
  <img src="docs/images/light.png" width="32%" alt="Light keyboard with suggestions">
  <img src="docs/images/dark.png" width="32%" alt="Dark keyboard">
  <img src="docs/images/urdu.png" width="32%" alt="Urdu keyboard">
</p>

## Features

- **Suggestions**: word completion, next-word prediction, emoji suggestions, and learning of your own words and phrases, all computed on the phone
- **Autocorrect** that weighs where your finger landed against what makes sense in the sentence; backspace undoes it
- **Glide typing** with live preview, plus slide-to-delete and cursor control on the space bar
- **29 languages** and 21 layouts, including Urdu (phonetic and standard) and Roman Urdu; mix languages that share an alphabet without switching
- **Emoji** (Unicode 17) with search, skin tones and recents, and emoticons
- **Clipboard history** with pins, a **text editing** panel, and suggestions from your password manager in the strip
- **New screenshots and copied pictures** above the keys, ready to send with a tap
- **Themes**: colours from your wallpaper, 24 presets, or your own photo; key borders, number row and adjustable height
- **One-handed, floating and split** modes
- **Personal dictionary** with shortcuts, import and export; a **spell checker** for other apps
- **Voice typing** with the phone's on-device recogniser only
- **Incognito mode**; password fields and private tabs are never learned

Features that need a server or a large AI model, such as GIF search, translation and handwriting, are left out on purpose.

## How good are the suggestions?

Measured on English text held out from the language data, and on recorded swipes not used for tuning:

| Test | Result |
|---|---|
| Next word is among the three suggestions | 26 % |
| Key presses saved by using suggestions | 49 % |
| Words correct when typing sloppily (28 % of words mistyped) | 72 % → 97 % after autocorrect |
| Correctly typed words changed by mistake | 0.5 % |
| Glide typing, real swipes from many people: right word first / among four | 90 % / 95 % |

The engine is written in plain Kotlin and takes well under a millisecond per key press on a desktop computer. How it works: [`TypingDecoder.kt`](engine/src/main/kotlin/io/github/csfasih/safeboard/engine/TypingDecoder.kt) searches the dictionary with a model of your aim and common slips, guided by a trigram language model; [`GlideDecoder.kt`](engine/src/main/kotlin/io/github/csfasih/safeboard/engine/GlideDecoder.kt) does the same for swipes; [`UserHistory.kt`](engine/src/main/kotlin/io/github/csfasih/safeboard/engine/UserHistory.kt) mixes in what you type often. The numbers can be reproduced with the [evaluation tool](docs/LANGUAGE_DATA.md#measuring-quality).

## Project layout

| Folder | Content |
|---|---|
| `app` | The Android app: keyboard service, views, themes, settings |
| `engine` | Suggestion engine, a plain Kotlin library without Android dependencies |
| `tools` | Builds the language packs and measures quality |
| `play-store` | Store listing texts and graphics |

## Building

You need JDK 17 or newer and the Android SDK.

```
./gradlew :app:assembleFullDebug                            # debug APK
./gradlew :engine:test :app:testFullDebugUnitTest           # tests
```

See [docs/RELEASING.md](docs/RELEASING.md) for signed builds and Google Play, and [docs/LANGUAGE_DATA.md](docs/LANGUAGE_DATA.md) for the language data and its sources.

## Contributing

Bug reports and pull requests are welcome. Ideas that help a lot: missing words (`tools/data`), new layouts (`Layouts.kt`) and translations of the app itself.

Two rules keep the promise to users: no internet permission, and no library that would need one.

## Privacy and licence

[Privacy policy](PRIVACY.md) · Code: [GPL v3](LICENSE) · Language packs: CC BY-SA 4.0, see [sources](docs/LANGUAGE_DATA.md#sources)
