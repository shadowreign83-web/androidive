# Skydive Parity & Android Platform Feasibility

This matrix compares the documented desktop **Skydive** experience against what Androidive implements within actual Android security and OS constraints.

| Skydive Capability | Androidive Android Implementation | Status | Honest Platform Constraint |
| --- | --- | --- | --- |
| Live screen observation | `MediaProjection` + `VirtualDisplay` + `ImageReader` JPEG frame sampler in `ScreenCaptureService.kt` | Implemented (foundation) | Sampled frames (0.5–1.0 FPS) for Gemini Live WebSocket; respects `FLAG_SECURE`. Not continuous 60fps video unless a provider supports WebRTC video tracks. |
| Voice-first natural conversation | `VoiceActivityDetector` + `GeminiLiveProvider` bidirectional PCM16 WebSocket | Foundation | Live `AudioRecord`/`AudioTrack` AEC binding still pending Phase 2 device verification. |
| Floating AI cursor & movement | `AgentOverlayService` click-through `TYPE_APPLICATION_OVERLAY` + `AgentOverlayView` | Implemented | Requires explicit `SYSTEM_ALERT_WINDOW` ("Display over other apps") grant. |
| Tap & click indicators | Expanding ripple rendered in `AgentOverlayView` driven by `OverlayController.showTapIndicator` | Implemented | Visual overlay is click-through; real taps require `AccessibilityService` + confirmation. |
| Touch & drag visualization | Dashed drag trajectory + directional arrowhead in `AgentOverlayView` | Implemented | Dispatched via `AccessibilityService.dispatchGesture` only after user confirmation. |
| Element highlighting & annotations | `ElementHighlight` bounding boxes + `ScreenAnnotation` (circle, arrow, text note, freehand path) | Implemented | Guide Mode draws annotations without operating controls; Control Mode gates gestures. |
| Live action status HUD | Separate touchable floating bar inside `AgentOverlayService` | Implemented | Kept compact at bottom so touches pass freely everywhere else on screen. |
| Instant human takeover | Floating Takeover/Stop button + notification Stop + `AccessibilityEvent` external-interaction detector + voice barge-in | Implemented | Android does **not** permit arbitrary apps to globally intercept raw third-party touch events (tapjacking protection), so `AccessibilityEvent` + explicit buttons serve as the native takeover signal. |
| Password field protection | `AndroidiveAccessibilityService.inspectVisibleNodes` explicitly skips `node.isPassword` | Implemented | Password values and bounds are never sent to AI providers. |
| BYOK & encrypted storage | `KeystoreCipher` (AES-256-GCM) + `DirectKeyCredentialStore` + `SecretRedactor` | Implemented | Direct client-side keys can still be extracted from a rooted/compromised device; `SessionTokenProvider` enables short-lived backend tokens. |

## Sources Researched
- OpenAI Skydive product behavior (live screen feed, dedicated cursor, visual annotations/guide mode, voice+text integration, instant override).
- Open-source community implementations (`openSkydive`, `DeskDive`, `divemakeup`, `StarDive`) confirming separation between capture, reasoning, visual overlay, and guarded Accessibility actions.
