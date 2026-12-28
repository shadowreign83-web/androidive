# Room Schema Export Directory

`exportSchema = true` is enabled on `AndroidiveDatabase` and `ksp { arg("room.schemaLocation", "$projectDir/schemas") }` is configured in `app/build.gradle.kts`.

## Why `1.json` Is Not Pre-Committed Yet

Room calculates a deterministic MD5 `identityHash` over the compiled SQL schema at KSP annotation-processing time. Because this repository was audited in a container without JDK/Gradle/KSP, committing a hand-written `1.json` with a guessed hash would break `MigrationTestHelper` at runtime.

## First-Build Step (JDK 17 + Android Studio)

Run once locally and commit the generated schema file:

```bash
cd androidive-android
./gradlew :app:compileDebugKotlin
git add app/schemas/com.androidive.core.database.AndroidiveDatabase/1.json
```
