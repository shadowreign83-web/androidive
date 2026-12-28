# Androidive — Phase 1 README

Androidive is an open-source, production-oriented Android foundation inspired by real-time computer-use agents.

## Project Structure

- `app/` — Hilt application, DI bindings, Material 3 theme, Compose navigation
- `core/common/` — `AppResult`, `DispatcherProvider`, `AppLocaleManager` (EN LTR / AR RTL)
- `core/network/` — OkHttp factory (no secret logging), connectivity checker, TLS validator
- `core/security/` — Android Keystore AES-256-GCM cipher, `CredentialStore`, `SecretRedactor`, `SessionTokenProvider`
- `core/database/` — Room `AndroidiveDatabase`, `TaskRecordEntity`, `AuditEventEntity`
- `ai/provider-api/` — Unified `AIProvider` interface & honest `ProviderCapabilityRegistry`
- `ai/provider-gemini/` — Gemini Live bidirectional WebSocket foundation
- `ai/provider-openai/` — OpenAI Realtime foundation (Phase 2 transport)
- `ai/provider-custom/` — OpenAI-compatible custom endpoint foundation
- `realtime/session/` — 9-state `LiveSessionManager` with bounded reconnect & duplicate prevention
- `realtime/audio/` — RMS `VoiceActivityDetector` and audio controller contracts
- `realtime/video/` — `AdaptiveFrameEncoder` & `FrameSamplingConfig`
- `screen/capture/` — `ScreenCaptureService` (`FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` + `VirtualDisplay`/`ImageReader` sampler)
- `overlay/` — `OverlayController`, `AgentOverlayView` (click-through cursor, ripples, drag arrows, element highlights, annotations), and `AgentOverlayService` (floating HUD + Takeover)
- `agent/runtime/` — `OBSERVE -> INTERPRET -> PLAN -> REQUEST ACTION -> EXECUTE -> VERIFY` loop
- `agent/actions/` — Typed `AgentAction` (incl. `DragGesture`, `HighlightElement`, `DrawAnnotation`), `ActionValidator`, `MockActionExecutor`, and upgraded `AndroidiveAccessibilityService` (`dispatchGesture`, password-safe node bounds, takeover detection)
- `feature/home/` — `HomeScreen`, `LiveSessionScreen`, `HomeViewModel`
- `feature/settings/` — Provider selection, Keystore API key management, connectivity test, EN/AR switch
- `feature/history/` — Room-backed audit event list
- `diagnostics/` — Secret-redacted `StructuredLogger` and session lifecycle metrics

See `SKYDIVE_PARITY.md` for the faithful desktop-to-Android parity matrix and platform security limits.

## Setup in Android Studio

1. Open the `androidive-android/` folder in **Android Studio Ladybug (2024.2+)** with **JDK 17** and **Android SDK 35**.
2. Let Gradle sync dependencies defined in `gradle/libs.versions.toml`.
3. Run unit tests:
   ```bash
   ./gradlew testDebugUnitTest
   ```
4. Build debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
5. On device/emulator, open **Settings**, pick **Gemini Live**, and enter your own API key (encrypted locally via Android Keystore).

## Security Disclosure

- **Never commit or hardcode API keys.**
- Direct client-side API keys encrypted with Android Keystore are protected from casual disk inspection, **but can still be extracted from a rooted or compromised device at runtime**.
- For multi-user or production distribution, implement `SessionTokenProvider` backed by a server that issues short-lived session credentials.
- No HTTP request bodies, headers, or credentials are written to Logcat or `StructuredLogger`.

## Environment Note

This Phase 1 project was generated inside a Node.js/Linux sandbox without JDK, Gradle, or Android SDK installed. Kotlin compilation and APK assembly must be run locally in Android Studio or CI (see `TEST_REPORT.md`).
