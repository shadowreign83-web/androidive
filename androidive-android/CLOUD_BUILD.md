# Androidive — Cloud Build & Mobile APK Delivery

Because Androidive is being built from a mobile device without a local JDK, Gradle, or Android SDK, `.github/workflows/android-build.yml` compiles the real Android project on GitHub Actions (`ubuntu-latest`, Temurin JDK 17, Android SDK 35, Gradle 8.10.2).

## Steps to Build & Download Your APK

1. Push/sync this repository to GitHub (from the workspace GitHub panel).
2. Open the **Actions** tab on GitHub and select **Androidive Cloud Build & APK Delivery**.
3. Wait for the `Build Android Debug APK` job to finish (or click **Run workflow** manually via `workflow_dispatch`).
4. Scroll to **Artifacts** and download:
   - `Androidive-debug-apk` → extract `app-debug.apk` and install on your Android phone (enable *Install unknown apps* if prompted).
   - `Androidive-room-schema-v1` → extract `1.json` and commit it to `androidive-android/app/schemas/com.androidive.core.database.AndroidiveDatabase/1.json`.
   - `Androidive-unit-test-reports` & `Androidive-lint-report` → inspect exact test and lint outputs.
5. Check the workflow **Summary** for the exact APK size and SHA-256 checksum.

## Commands Executed in CI

```bash
cd androidive-android
./gradlew --version
./gradlew :app:compileDebugKotlin --stacktrace
./gradlew :app:testDebugUnitTest --stacktrace
./gradlew :app:lintDebug --stacktrace
./gradlew :app:assembleDebug --stacktrace
```

The standalone `androidive-backend` service is validated separately in the `Validate Session Token Backend` job (zero production API keys required).
