# Androidive — Phase 2 Implementation Roadmap

Phase 1 delivers the modular architecture, security foundation, capability registry, Gemini Live WebSocket foundation, MediaProjection foreground service, typed mock action loop, Room persistence, English/Arabic RTL resources, and tests.

## Phase 2 Milestones

1. **Real-Time Audio Pipeline (`realtime/audio`)**
   - Implement `AudioRecord` PCM16 16kHz capture with acoustic echo cancellation (`AcousticEchoCanceler`).
   - Implement low-latency `AudioTrack` PCM16 24kHz playback with instant barge-in buffer flush on `ProviderEvent.Interrupted`.
   - Add runtime `RECORD_AUDIO` permission launcher and rationale UI.

2. **Live MediaProjection VirtualDisplay Loop (`screen/capture` + `realtime/video`)**
   - Attach `VirtualDisplay` + `ImageReader` to the active `MediaProjection` inside `ScreenCaptureService`.
   - Sample frames adaptively (0.2–1.0 FPS) based on network quality and user screen changes, respecting `FLAG_SECURE`.
   - Bind live thumbnail preview bitmap to `LiveSessionScreen`.

3. **Full Provider Parity (`ai/provider-*`)**
   - Complete `OpenAIRealtimeProvider` WebSocket/WebRTC transport with ephemeral token minting.
   - Complete `OpenAICompatibleCustomProvider` HTTPS SSE `/v1/chat/completions` streaming adapter.
   - Add optional backend relay reference implementing `SessionTokenProvider` so production builds never store long-lived API keys on device.

4. **Controlled Accessibility Interaction (`agent/actions`)**
   - Add semantic view-tree extraction (stripping password fields and sensitive apps via allow/block lists).
   - Implement guarded `dispatchGesture` execution strictly behind user confirmation and per-app safety policies.
   - Persist every `ActionAuditRecord` into Room `AuditEventEntity` automatically.

5. **Verification & Release Hardening**
   - Add GitHub Actions CI running `./gradlew testDebugUnitTest lintDebug assembleDebug`.
   - Add Robolectric tests for `ScreenCaptureService` lifecycle & revocation.
   - Complete RTL layout screenshot tests on API 26, 30, 34, and 35 emulators.
