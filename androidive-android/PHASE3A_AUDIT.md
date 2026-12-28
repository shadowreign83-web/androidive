# Androidive — Phase 3A Build Verification & Reliability Audit

Date: 2026-12-28
Environment: Linux x86_64 gVisor container (Node.js / npm / Python 3 present)
Android Toolchain Status: **MISSING** (`java`, `javac`, `gradle`, `kotlinc`, `adb`, and `sdkmanager` are not installed; `/usr/lib/jvm` does not exist).

> All Android/Kotlin findings below clearly separate **code-inspection findings**, **verified sandbox results**, and **unverified runtime/compilation assumptions**. No Gradle build, APK assembly, lint run, or Kotlin unit test execution was simulated or fabricated.

## 1. Files Inspected

- `gradle/libs.versions.toml`
- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/androidive/app/AndroidiveApp.kt`
- `app/src/main/java/com/androidive/app/MainActivity.kt`
- `app/src/main/java/com/androidive/ai/providergemini/GeminiLiveProvider.kt`
- `app/src/main/java/com/androidive/overlay/AgentOverlayService.kt`
- `app/src/main/java/com/androidive/overlay/OverlayController.kt`
- `app/src/main/java/com/androidive/realtime/session/LiveSessionManager.kt`
- `app/src/main/java/com/androidive/realtime/audio/AudioSupport.kt`
- `app/src/main/java/com/androidive/realtime/video/FrameEncoder.kt`
- `app/src/main/java/com/androidive/screen/capture/ScreenCaptureService.kt`
- `app/src/main/java/com/androidive/agent/actions/AgentActions.kt`
- `app/src/main/java/com/androidive/agent/runtime/ModeEnforcementEngine.kt`
- `app/src/main/java/com/androidive/core/security/CredentialStore.kt`
- `app/src/main/java/com/androidive/core/database/AndroidiveDatabase.kt`
- `app/src/main/java/com/androidive/diagnostics/PerformanceMonitor.kt`
- `app/src/main/java/com/androidive/feature/home/LiveSessionScreen.kt`
- `app/src/test/java/com/androidive/LiveSessionManagerTest.kt`
- `app/src/test/java/com/androidive/ModeAndTakeoverTest.kt`
- `app/src/test/java/com/androidive/SessionRecoveryTest.kt`

## 2. Issues Found (By Severity)

### CRITICAL
- **Floating HUD Takeover bypassed `ModePolicyGate` and `isAgentExecuting`** (`AgentOverlayService.kt`): Tapping Takeover on the floating overlay only updated visual state in `OverlayController`, leaving autonomous control unlocked. **FIXED**.
- **Floating HUD Stop did not lock control, cancel pending actions, or offer explicit Resume** (`AgentOverlayService.kt`): `ACTION_STOP` did not invoke `triggerInstantTakeover(...)` or reset `AndroidiveAccessibilityService.isAgentExecuting = false`. **FIXED**.

### HIGH
- **`VirtualDisplay` / `HandlerThread` / `ImageReader` leak and unnecessary `Bitmap` allocation** (`ScreenCaptureService.kt`): Restarting capture did not release prior display resources, and static frames allocated full `Bitmap` objects before hash deduplication. **FIXED**.
- **`WebSocket` leak, spurious user-disconnect error, and ignored `ws.send()` return** (`GeminiLiveProvider.kt`): Reconnecting did not close prior sockets, user disconnects triggered error callbacks, and failed `send()` calls were silently ignored. **FIXED**.
- **Reconnect loop race on `interrupt()`, backgrounding, and `stopSession()`** (`LiveSessionManager.kt`): `interrupt()` did not cancel `reconnectJob`; delayed reconnect callbacks were unguarded against concurrent `stopSession()`; no `onAppBackgrounded()` or `recoverSession()` lifecycle hooks existed. **FIXED**.
- **Missing Gradle wrapper properties** (`gradle/wrapper/gradle-wrapper.properties`): No Gradle distribution pin existed in the repo. **FIXED** (pinned Gradle 8.10.2 for AGP 8.7.3; `gradlew` and `gradle-wrapper.jar` still require local Gradle/Android Studio generation).

### MEDIUM
- **Unused `okhttp-logging` dependency** (`app/build.gradle.kts`): Removed to avoid accidental credential header logging. **FIXED** (entry remains unused in `libs.versions.toml` for cleanup in Phase 3B).
- **Unguarded `rootInActiveWindow` traversal** (`AgentActions.kt`): Transient window transitions could throw `IllegalStateException`. **FIXED** with `runCatching`.
- **Missing CPU, memory-pressure, low-battery, session-state, and reconnect diagnostics** (`PerformanceMonitor.kt`): Expanded `PerformanceSnapshot` and `sampleDeviceResources(...)` without capturing secrets or screen contents. **FIXED**.
- **HUD action button could go stale when only `ModePolicyGate` changed** (`AgentOverlayService.kt`): `observeOverlayState()` only collected `overlayController.snapshot`. **FIXED** using `combine(overlayController.snapshot, modePolicyGate.state)`.
- **Permission-denied recovery UX** (`LiveSessionScreen.kt`): Overlay check was computed once at composition time with no `ON_RESUME` refresh and no explicit microphone/overlay recovery card. **FIXED** with `LifecycleEventObserver` and non-bypassing recovery actions.
- **Room destructive fallback & disabled schema export** (`AndroidiveDatabase.kt`, `AndroidiveApp.kt`): `exportSchema = false` with `.fallbackToDestructiveMigration()` risks silent task/audit history loss on future schema bumps. **OPEN — Phase 3B**.

### LOW
- **Hardcoded bottom navigation label** (`MainActivity.kt`): `"Live"` is hardcoded instead of referencing `stringResource(...)` despite localized strings existing. **OPEN — Phase 3B**.

## 3. Gradle / Dependency Compatibility (Code Inspection Only)

- AGP `8.7.3` + Gradle `8.10.2` (compatible)
- Kotlin `2.0.21` + KSP `2.0.21-1.0.28` (compatible)
- Compose BOM `2024.12.01`, Hilt `2.52`, Room `2.6.1`, Coroutines `1.9.0`, OkHttp `4.12.0`, Retrofit `2.11.0`, DataStore `1.1.1`
- `compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`, JDK 17 target
- **Unverified**: Actual dependency resolution, KSP annotation processing, Compose compiler output, R8/ProGuard behavior, and `lintDebug` require JDK + Android SDK.

## 4. Exact Verification Commands for Android Studio / Local Dev Machine

```bash
cd androidive-android
# If gradlew is not yet generated on your machine:
gradle wrapper --gradle-version 8.10.2

./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
./gradlew connectedDebugAndroidTest
```

## 5. Remaining Blockers

1. No JDK, Gradle, Kotlin compiler, `adb`, or Android SDK in the current sandbox prevents compilation, APK generation, lint, and unit/instrumented test execution.
2. `gradlew` shell script and `gradle-wrapper.jar` must be generated locally using Gradle or Android Studio sync.
3. Hardware/device QA is required for `MediaProjection` revocation, `SYSTEM_ALERT_WINDOW` grants, `AccessibilityService` behavior, `AudioRecord`/`AudioTrack` echo cancellation, and background/foreground service survival.

## 6. Prioritized Phase 3B Plan

1. Generate/commit `gradlew`, `gradlew.bat`, and `gradle-wrapper.jar` on a JDK 17 + Android Studio machine and run `testDebugUnitTest`, `lintDebug`, and `assembleDebug`.
2. Enable Room `exportSchema = true`, commit `schemas/`, and replace `.fallbackToDestructiveMigration()` with explicit migrations.
3. Wire `LiveSessionManager`, `ScreenCaptureService`, and `AudioSupport` callbacks directly into `PerformanceMonitor` and surface live diagnostics + low-battery/high-memory warnings in UI.
4. Remove unused `okhttp-logging` catalog entry in `libs.versions.toml` and localize the `"Live"` tab label in `MainActivity.kt`.
5. Run physical-device QA for acoustic echo cancellation, barge-in latency, overlay recovery after process death, and `MediaProjection` permission revocation.
6. Complete OpenAI Realtime WebSocket/WebRTC transport and backend `SessionTokenProvider` for short-lived ephemeral credentials.
