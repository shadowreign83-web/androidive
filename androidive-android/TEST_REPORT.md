# Androidive Phase 1 — Honest Test Report

Generated in: Linux x86_64 gVisor container (Node.js / npm / Python 3 available).
Missing toolchains: **JDK (`java`/`javac`), Gradle, Android SDK (`sdkmanager`), `adb`**.

## Android / Kotlin Tests (NOT EXECUTED in this environment)

| Test Suite | File | Status | Reason |
| --- | --- | --- | --- |
| Secret redaction | `app/src/test/java/com/androidive/SecretRedactorTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Provider capability registry | `app/src/test/java/com/androidive/ProviderCapabilityRegistryTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Action validation & confirmation gate | `app/src/test/java/com/androidive/ActionValidatorTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| LiveSessionManager & FakeAIProvider | `app/src/test/java/com/androidive/LiveSessionManagerTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Overlay cursor, ripple & takeover | `app/src/test/java/com/androidive/OverlayControllerTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Audio lifecycle & barge-in flush | `app/src/test/java/com/androidive/AudioLifecycleTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Frame ordering, dedup & backpressure | `app/src/test/java/com/androidive/FramePipelineTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Guide/Control gate & takeover lock | `app/src/test/java/com/androidive/ModeAndTakeoverTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Session reconnect exhaustion & cleanup | `app/src/test/java/com/androidive/SessionRecoveryTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Phase 3A reliability, stop race, recovery, permissions & metrics | `app/src/test/java/com/androidive/ReliabilityAndPermissionsTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Phase 3B Room schema export, diagnostics, null metrics & EN/AR key parity | `app/src/test/java/com/androidive/DatabaseAndDiagnosticsTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Phase 3C multi-provider router, OpenAI Realtime GA adapter & expired tokens | `app/src/test/java/com/androidive/MultiProviderAndTokenTest.kt` | NOT RUN | No JDK/Gradle installed in sandbox |
| Compose Home UI test | `app/src/androidTest/java/com/androidive/AndroidiveUiTest.kt` | NOT RUN | Requires Android emulator/device + SDK |
| Room creation, data preservation & `MigrationTestHelper` | `app/src/androidTest/java/com/androidive/AndroidiveDatabaseMigrationTest.kt` | NOT RUN | Requires Android device/emulator + KSP-exported `1.json` |
| MediaProjection permission/revocation test | Unimplemented (device QA) | UNIMPLEMENTED | Requires instrumented Android device flow |
| WindowManager overlay permission test | Unimplemented (device QA) | UNIMPLEMENTED | Requires emulator/device with `SYSTEM_ALERT_WINDOW` grant |

## How to Execute Locally

Official Gradle 8.10.2 wrapper files (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar` SHA-256 verified, `gradle-wrapper.properties`) are included.

```bash
cd androidive-android
./gradlew :app:compileDebugKotlin
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
./gradlew connectedDebugAndroidTest
```

See `PHASE3A_AUDIT.md` and `DATABASE_MIGRATIONS.md` for full code-inspection findings, migration policy, and remaining blockers.
No Android APK build, Gradle compilation, lint run, or Kotlin unit test execution was fabricated.
