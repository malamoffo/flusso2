# Flusso2 Android Versioning & Release Continuity Policy

## Identifiers & Compatibility Invariants
- **`applicationId`**: `com.flusso.app` (immutable across all releases).
- **Signing Key**: Public releases MUST be signed with the production release keystore (`KEYSTORE_BASE64`, alias `flusso2`). Certificate SHA-256 continuity is automatically checked against the previous published release APK.
- **SDK Levels**: `minSdk = 26`, `targetSdk = 35`.
- **Database Continuity**: Room schema changes in `FlussoDatabase` MUST preserve user data via explicit non-destructive `Migration`s rather than changing destructive fallbacks.

## Monotonic `versionCode` & `versionName` Strategy
- **`versionCode`**: Strictly monotonically increasing positive integer (`1`, `2`, `3`, ...). Every new release tag MUST have a `versionCode` strictly greater than the highest `versionCode` among previously published GitHub releases.
- **`versionName`**: Semantic Versioning string (`MAJOR.MINOR.PATCH`, e.g. `1.1.0`) matching the release Git tag without the leading `v` (tag `v1.1.0` -> `versionName = "1.1.0"`).

## Release Checklist
1. Increment `versionCode` in `android-native/app/build.gradle.kts` (`previous + 1`) and update `versionName` to match the target release tag (`X.Y.Z` for tag `vX.Y.Z`).
2. Ensure all CI checks (`lintDebug`, functional unit tests, benchmarks, and minified release smoke tests) pass on the target commit.
3. Push tag `vX.Y.Z` (or dispatch `Android Release Build` with `tag_name=vX.Y.Z`). The release workflow validates signature, certificate SHA-256, ZIP integrity, `zipalign`, manifest metadata, monotonic `versionCode`, publishes `flusso2.apk` + `flusso2.apk.sha256`, and verifies the uploaded assets after publication.
