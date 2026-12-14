# Jimm Messenger

## Repository layout

- `app/` contains the Android UI, account state, Room history, notifications, and OSCAR session coordination.
- `legacy-core/` contains the JVM protocol and transport code, including FLAP, SNAC, and proxy support. Its tests live in `legacy-core/src/test/`.
- [docs/README.md](docs/README.md) indexes the user guide, architecture, protocol references, and build instructions. [ROADMAP.md](ROADMAP.md) tracks open work.

## Working in the project

- Keep changes focused and preserve existing work in the working tree. Reuse existing code and resources where practical.
- Add or update both English and Russian resources for user-facing strings. Keep the product name **Jimm Messenger** in both languages.
- Preserve Android 7.0 (API 24) compatibility. Account for the lifetime of screens, background tasks, and connections when applying asynchronous results.
- Keep cached data, history, and settings scoped to the saved account profile. When changing the Room schema, provide a migration that preserves existing history.
- Preserve the Android package ID, persisted keys, and OSCAR identifiers unless the requested change includes a migration or a compatibility update. Keep credentials, session cookies, and message bodies out of new diagnostic output.

## Build and verification

Use JDK 17, Android SDK Platform 35, and the repository's Gradle Wrapper.

```bash
./gradlew :app:assembleDebug
./gradlew :legacy-core:test
./gradlew :app:assembleRelease
```

Run the checks relevant to the change. The release task produces an unsigned APK. See [docs/BUILD.md](docs/BUILD.md) for SDK setup, APK paths, signing, and Jenkins. State what was verified on an Android device or against an OSCAR server when reporting results.
