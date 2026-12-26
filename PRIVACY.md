# SafeBoard privacy policy

_Last updated: 26 December 2026_

SafeBoard is a keyboard for Android. It does not collect, share or sell any data. There is no server, no account, no advertising and no analytics.

## No internet access

SafeBoard does not request Android's `INTERNET` permission. Without it, Android blocks every network connection the app could try to make. You can check this on your phone under **App info › Permissions**, or in [the app's manifest](app/src/main/AndroidManifest.xml).

## What is stored on your phone

| What | Why | How to remove it |
|---|---|---|
| Words and word pairs you type | To improve your suggestions | **Privacy › Erase learned words**, or turn off **Learn from my typing** |
| Words and shortcuts you add yourself | Your personal dictionary | **Dictionary** |
| Copied text, only if you turn on clipboard history | To paste it again. Unpinned clips are deleted after one hour | **Clipboard**, or turn the history off |
| The newest screenshot or a picture you just copied, only if suggested | To send it with one tap. A copy stays in the app's cache until the next one replaces it | Turn it off under **Clipboard and screenshots** |
| Settings, recently used emoji, a background picture you choose | To remember your choices | Clear the app's storage |

All of it is kept in the app's private storage, which other apps cannot read, and is excluded from cloud backups and device transfers. Uninstalling SafeBoard deletes everything.

SafeBoard does not learn from password fields, from fields that ask keyboards not to learn (such as private browser tabs), or while incognito mode is on. Copied content that an app marks as sensitive is never kept.

## Permissions

- **Vibrate**: for key press feedback.
- **Photos** (optional; not in the Google Play edition): only to notice a screenshot you have just taken. SafeBoard looks for screenshots from the last two minutes while the keyboard is open, and opens no other pictures.
- **Microphone** (optional): requested only when you tap the microphone key. SafeBoard uses only the on-device speech recogniser of your phone, through Android's `createOnDeviceSpeechRecognizer`. SafeBoard does not record or store audio. The recogniser is part of your phone's software and is covered by its maker's terms. If your phone has none, voice typing is unavailable.

## Children

SafeBoard collects no data from anyone, including children.

## Changes and contact

Changes to this policy are published in this file; its history is public. Questions: open an issue at <https://github.com/CS-Fasih/SafeBoard/issues>.
