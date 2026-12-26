# Releasing

## Signing key

Release builds are signed with an upload key that is **not** in this repository. Create `keystore.properties` in the project folder:

```
storeFile=signing/safeboard-upload.jks
storePassword=…
keyAlias=upload
keyPassword=…
```

Keep the `.jks` file and the password in a safe place, with a backup. Git ignores both.

## Build

```
./gradlew :app:testFullDebugUnitTest :engine:test   # tests
./gradlew :app:bundlePlayRelease                 # app/build/outputs/bundle/playRelease/app-play-release.aab, for Google Play
./gradlew :app:assembleFullRelease               # app/build/outputs/apk/full/release/app-full-release.apk, for direct installs
```

## Two editions

- **full** can suggest the screenshot you just took. That needs permission to read photos.
- **play** is the same app without that permission. Google Play [restricts it](https://support.google.com/googleplay/android-developer/answer/14115180) to apps that need broad photo access for their core purpose, and a keyboard is unlikely to qualify. Pictures and screenshots you copy are still suggested, because the clipboard needs no permission.

To try for approval anyway, move the permissions from `app/src/full/AndroidManifest.xml` to `app/src/main/AndroidManifest.xml` and fill in the declaration in the Play Console.

Raise `versionCode` in `app/build.gradle.kts` for every upload to Google Play.

## Google Play

1. Create the app in the [Play Console](https://play.google.com/console) and accept Play App Signing.
2. Upload the `.aab` under **Test and release**.
3. Fill in the store listing from [`play-store/`](../play-store).
4. Use the public URL of [`PRIVACY.md`](../PRIVACY.md) as privacy policy. The repository has to be public for that.
5. Answer the forms as described in [`play-store/console-answers.md`](../play-store/console-answers.md).
