# Sleep Silencer

An Android sleep timer that fades the media volume out to silence. Built with Kotlin and Jetpack Compose.

## Build

```
./gradlew :app:assembleDebug
```

Needs JDK 17 and the Android SDK (set `sdk.dir` in `local.properties`).

Release: `./gradlew :app:assembleRelease`. Signing reads `keystore.properties` (git-ignored: `storeFile`, `storePassword`,
`keyAlias`, `keyPassword`); without it the APK is unsigned. Keep a backup of the keystore: updates must be signed with the same key.

The ⓘ button at the bottom left explains all settings.

## Licence and credits

Licensed under the [MIT licence](LICENSE).

- **Libraries** (Apache-2.0): AndroidX Core, Activity Compose, Lifecycle, DataStore and Jetpack Compose (Material 3).
