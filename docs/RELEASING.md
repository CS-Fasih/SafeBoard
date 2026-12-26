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
./gradlew :app:testDebugUnitTest :engine:test   # tests
./gradlew :app:bundleRelease                     # app/build/outputs/bundle/release/app-release.aab, for Google Play
./gradlew :app:assembleRelease                   # app/build/outputs/apk/release/app-release.apk, for direct installs
```

Raise `versionCode` in `app/build.gradle.kts` for every upload to Google Play.

## Google Play

1. Create the app in the [Play Console](https://play.google.com/console) and accept Play App Signing.
2. Upload the `.aab` under **Test and release**.
3. Fill in the store listing from [`play-store/`](../play-store).
4. Use the public URL of [`PRIVACY.md`](../PRIVACY.md) as privacy policy. The repository has to be public for that.
5. Answer the forms as described in [`play-store/console-answers.md`](../play-store/console-answers.md).
