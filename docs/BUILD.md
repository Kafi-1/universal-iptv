# Building

## Requirements

- JDK 17
- Android SDK (platform 35, build tools) — CI installs platform-tools and lets AGP fetch the rest
- Gradle 8.9 (the wrapper is generated in CI; you can also run `gradle wrapper --gradle-version 8.9`)

## Local build

```bash
./gradlew testDebugUnitTest
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## CI (GitHub Actions)

Workflow: `.github/workflows/android.yml`

1. Every push runs `testDebugUnitTest` and `:app:assembleDebug`.
2. The debug APK is uploaded as the `universal-iptv-debug-apk` artifact.
3. On pushes to `main`, the APK is also published to the rolling `apk-latest` release as
   `universal-iptv-debug.apk`.

## Tests

- `core-model`: `XmltvParserTest`, `UrlUtilsTest`
- `provider-m3u`: `M3uParserTest`

## Notes

- `ksp.useKSP2=true` is required by Room 2.7 KMP.
- Compose Multiplatform 1.7.3, Kotlin 2.1.0, AGP 8.7.2.
- Minimum Android version: API 24 (Android 7.0). Target/compile SDK 35.
- Debug builds use the default Android debug signing key.
