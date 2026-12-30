# Release signing

Source AI Reader release builds are signed with a private keystore only. Debug keys are used for local debug builds and are never a fallback for a release build.

## Create or use a keystore

Keep the keystore and its passwords outside this repository. To make a new one:

```sh
keytool -genkeypair -v -keystore source-reader-release.jks -alias source-reader \
  -keyalg RSA -keysize 4096 -validity 10000
```

## GitHub Actions secrets

Add these repository secrets under **Settings → Secrets and variables → Actions**:

| Secret | Value |
|---|---|
| `SOURCE_READER_KEYSTORE_BASE64` | Base64 of the `.jks` file: `base64 -w0 source-reader-release.jks` on Linux, or `base64 -i source-reader-release.jks` on macOS |
| `SOURCE_READER_KEYSTORE_PASSWORD` | Keystore password |
| `SOURCE_READER_KEY_ALIAS` | Key alias, for example `source-reader` |
| `SOURCE_READER_KEY_PASSWORD` | Key password |

The tag job (`v*`) and manual `workflow_dispatch` run `./gradlew assembleRelease` with these values. If any value is missing, the encrypted keystore step or Gradle fails with a clear error. No APK is published.

## Local release build

```sh
export SOURCE_READER_KEYSTORE=/absolute/path/to/source-reader-release.jks
export SOURCE_READER_KEYSTORE_PASSWORD='...'
export SOURCE_READER_KEY_ALIAS=source-reader
export SOURCE_READER_KEY_PASSWORD='...'
./gradlew assembleRelease
```

The Gradle build fails when `assembleRelease`, `bundleRelease`, `packageRelease` or another release task runs without all four environment variables. Debug builds (`./gradlew assembleDebug`) still use the local debug key and need no secrets.

## Version consistency

Gradle `versionName` and `versionCode`, `AppInfo`, the About screen and release tags must agree. `VersionConsistencyTest` reads `app/build.gradle` and fails if they drift. Bump both values before pushing a release tag.
