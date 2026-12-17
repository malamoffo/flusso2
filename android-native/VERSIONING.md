# Flusso2 Android Versioning & Release Continuity Policy

## Identifiers & Compatibility Invariants
- **`applicationId`**: `com.flusso.app` (immutable across all releases).
- **Signing Key**: Public releases MUST be signed with the production release keystore (`KEYSTORE_BASE64`, alias `flusso2`). Certificate SHA-256 continuity is automatically checked against the previous published release APK.
- **SDK Levels**: `minSdk = 26`, `targetSdk = 35`.
- **Database Continuity**: Room schema changes in `FlussoDatabase` MUST preserve user data via explicit non-destructive `Migration`s rather than changing destructive fallbacks.

## `versionCode` & `versionName` Strategy
- **`versionCode`**: Positive integer (`1`, `2`, `3`, ...). Always increment `versionCode` before releasing an upgrade so Android allows in-place updates over prior builds.
- **`versionName`**: Semantic Versioning string (`MAJOR.MINOR.PATCH`, e.g. `1.1.0`). The release workflow automatically syncs `versionName` from the release Git tag without the leading `v` (tag `v1.1.0` -> `versionName = "1.1.0"`).

## Release Checklist
1. Increment `versionCode` in `android-native/app/build.gradle.kts` (`previous + 1`) and keep `versionName` aligned with the target release tag (`X.Y.Z` for tag `vX.Y.Z`).
2. Ensure all CI checks (`lintDebug`, functional unit tests, and performance benchmarks) pass on the target commit.
3. Push tag `vX.Y.Z` (or dispatch `Android Release Build` with `tag_name=vX.Y.Z`). The release workflow syncs `versionName`, validates the signing certificate SHA-256, ZIP integrity, `zipalign`, and APK manifest metadata, and publishes `flusso2.apk` + `flusso2.apk.sha256`.
