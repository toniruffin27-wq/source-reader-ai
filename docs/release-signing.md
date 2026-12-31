# Release signing

Source AI Reader release builds are signed with the shared Source ecosystem release key. The same key signs
Source-Hub, SourceBots, Great Source AI and Source Music. The release certificate SHA-256 is
`74e8ddb446ff9d8b98a80f271e848c950239ab4e4ff109f4c514355d0ea60683`. Debug keys are used for local debug
builds and are never a fallback for a release build.

The keystore and its passwords stay outside the repository. They are the same values used by the other four apps.

## GitHub Actions secrets

Add these repository secrets under **Settings → Secrets and variables → Actions**:

| Secret | Value |
|---|---|
| `SIGNING_KEYSTORE_B64` | Base64 of the shared `.jks` file: `base64 -w0 shared-release.jks` on Linux, or `base64 -i shared-release.jks` on macOS |
| `SIGNING_STORE_PASSWORD` | Keystore password |
| `SIGNING_KEY_ALIAS` | Key alias |
| `SIGNING_KEY_PASSWORD` | Key password |

The tag job (`v*`) and manual `workflow_dispatch` run `./gradlew assembleRelease` with these values. If any
value is missing, the encrypted keystore step or Gradle fails with a clear error. No APK is published. The
workflow also checks that every release APK carries the shared certificate SHA-256 shown above.

## Local release build

```sh
export SIGNING_KEYSTORE=/absolute/path/to/shared-release.jks
export SIGNING_STORE_PASSWORD='...'
export SIGNING_KEY_ALIAS='...'
export SIGNING_KEY_PASSWORD='...'
./gradlew assembleRelease
```

The Gradle build fails when `assembleRelease`, `bundleRelease`, `packageRelease` or another release task runs
without all four environment variables. Debug builds (`./gradlew assembleDebug`) still use the local debug key
and need no secrets.

## Version consistency

Gradle `versionName` and `versionCode`, `AppInfo`, the About screen and release tags must agree.
`VersionConsistencyTest` reads `app/build.gradle` and fails if they drift. Bump both values before pushing a
release tag.
