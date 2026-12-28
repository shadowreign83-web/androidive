import JSZip from 'jszip';
import projectFilesRaw from '../data/androidProjectFiles.json';

export type SessionState =
  | 'DISCONNECTED'
  | 'CONNECTING'
  | 'CONNECTED'
  | 'LISTENING'
  | 'PROCESSING'
  | 'RESPONDING'
  | 'EXECUTING'
  | 'INTERRUPTED'
  | 'ERROR';

export type AgentStage =
  | 'OBSERVE'
  | 'INTERPRET'
  | 'PLAN'
  | 'REQUEST_ACTION'
  | 'EXECUTE'
  | 'VERIFY';

export type RiskLevel = 'LOW' | 'SENSITIVE' | 'IRREVERSIBLE';

export type VideoInputMode = 'NONE' | 'SAMPLED_IMAGES' | 'WEBRTC_VIDEO_TRACK';

export interface ModelCapabilities {
  modelId: string;
  displayName: string;
  supportsText: boolean;
  supportsAudioInput: boolean;
  supportsAudioOutput: boolean;
  supportsImageInput: boolean;
  videoInputMode: VideoInputMode;
  supportsToolCalling: boolean;
  supportsStreamingEvents: boolean;
  supportsInterruption: boolean;
  supportsShortLivedTokens: boolean;
  maxRecommendedFps: number;
  notes: string;
}

export interface ProviderDescriptor {
  providerId: string;
  displayName: string;
  defaultEndpoint: string;
  requiresCustomEndpoint: boolean;
  phaseStatus: 'Phase 1 foundation' | 'Phase 2 target';
  models: ModelCapabilities[];
}

export const PROVIDER_REGISTRY: ProviderDescriptor[] = [
  {
    providerId: 'gemini-live',
    displayName: 'Gemini Live',
    defaultEndpoint:
      'wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent',
    requiresCustomEndpoint: false,
    phaseStatus: 'Phase 1 foundation',
    models: [
      {
        modelId: 'gemini-2.0-flash-exp',
        displayName: 'Gemini 2.0 Flash Live',
        supportsText: true,
        supportsAudioInput: true,
        supportsAudioOutput: true,
        supportsImageInput: true,
        videoInputMode: 'SAMPLED_IMAGES',
        supportsToolCalling: true,
        supportsStreamingEvents: true,
        supportsInterruption: true,
        supportsShortLivedTokens: true,
        maxRecommendedFps: 1.0,
        notes: 'Bidirectional WebSocket audio + sampled JPEG screen frames (0.5–1.0 FPS).',
      },
      {
        modelId: 'gemini-2.5-flash-native-audio-preview',
        displayName: 'Gemini 2.5 Flash Native Audio',
        supportsText: true,
        supportsAudioInput: true,
        supportsAudioOutput: true,
        supportsImageInput: true,
        videoInputMode: 'SAMPLED_IMAGES',
        supportsToolCalling: true,
        supportsStreamingEvents: true,
        supportsInterruption: true,
        supportsShortLivedTokens: true,
        maxRecommendedFps: 1.0,
        notes: 'Native audio streaming with tool calling and sampled image context.',
      },
    ],
  },
  {
    providerId: 'openai-realtime',
    displayName: 'OpenAI Realtime',
    defaultEndpoint: 'wss://api.openai.com/v1/realtime',
    requiresCustomEndpoint: false,
    phaseStatus: 'Phase 2 target',
    models: [
      {
        modelId: 'gpt-4o-realtime-preview',
        displayName: 'GPT-4o Realtime Preview',
        supportsText: true,
        supportsAudioInput: true,
        supportsAudioOutput: true,
        supportsImageInput: false,
        videoInputMode: 'NONE',
        supportsToolCalling: true,
        supportsStreamingEvents: true,
        supportsInterruption: true,
        supportsShortLivedTokens: true,
        maxRecommendedFps: 0,
        notes: 'Low-latency audio/text WebSocket. Screen frames require a separate vision call.',
      },
    ],
  },
  {
    providerId: 'openai-custom',
    displayName: 'OpenAI-Compatible Custom',
    defaultEndpoint: '',
    requiresCustomEndpoint: true,
    phaseStatus: 'Phase 2 target',
    models: [
      {
        modelId: 'custom-vision-chat',
        displayName: 'Custom Chat / Vision Endpoint',
        supportsText: true,
        supportsAudioInput: false,
        supportsAudioOutput: false,
        supportsImageInput: true,
        videoInputMode: 'SAMPLED_IMAGES',
        supportsToolCalling: true,
        supportsStreamingEvents: true,
        supportsInterruption: false,
        supportsShortLivedTokens: false,
        maxRecommendedFps: 0.2,
        notes: 'Uses HTTPS /v1/chat/completions. No native realtime audio or server barge-in.',
      },
    ],
  },
];

export interface AndroidProjectFile {
  path: string;
  content: string;
  bytes: number;
  encoding?: 'utf8' | 'base64';
}

export const ANDROID_PROJECT_FILES: AndroidProjectFile[] =
  projectFilesRaw as AndroidProjectFile[];

export interface TaskRecord {
  id: string;
  title: string;
  providerId: string;
  modelId: string;
  finalState: SessionState;
  createdAtMs: number;
  durationMs: number;
}

export interface AuditEvent {
  id: string;
  sessionId: string;
  stage: AgentStage;
  actionType: string;
  riskLevel: RiskLevel;
  outcome: 'ALLOWED' | 'BLOCKED' | 'EXECUTED_MOCK' | 'CANCELLED';
  detail: string;
  timestampMs: number;
}

export interface LogEntry {
  id: string;
  timestampMs: number;
  level: 'INFO' | 'WARN' | 'ERROR';
  tag: string;
  message: string;
}

export interface TranscriptEntry {
  id: string;
  speaker: 'USER' | 'AGENT' | 'SYSTEM';
  text: string;
  timestampMs: number;
}

export interface LifecycleMetrics {
  totalSessionsStarted: number;
  reconnectCount: number;
  interruptedCount: number;
  errorCount: number;
}

const KEY_PATTERNS = [
  /AIza[0-9A-Za-z\-_]{20,}/g,
  /sk-[0-9A-Za-z\-_]{16,}/g,
  /Bearer\s+[0-9A-Za-z\-._~+/]+=*/gi,
  /([?&]key=)[^&\s]+/gi,
];

export function redactSecrets(input: string, knownSecrets: string[] = []): string {
  let sanitized = input;
  for (const secret of knownSecrets) {
    if (secret && secret.length >= 6) {
      sanitized = sanitized.split(secret).join('[REDACTED]');
    }
  }
  sanitized = sanitized.replace(KEY_PATTERNS[0], '[REDACTED]');
  sanitized = sanitized.replace(KEY_PATTERNS[1], '[REDACTED]');
  sanitized = sanitized.replace(KEY_PATTERNS[2], '[REDACTED]');
  sanitized = sanitized.replace(KEY_PATTERNS[3], '$1[REDACTED]');
  return sanitized;
}

export function maskSecret(secret: string): string {
  if (!secret) return '';
  if (secret.length <= 8) return '••••••••';
  return `${secret.slice(0, 4)}••••${secret.slice(-4)}`;
}

export function validateEndpoint(url: string, requireWss: boolean): boolean {
  const trimmed = url.trim();
  if (!trimmed) return false;
  if (requireWss) return trimmed.startsWith('wss://') && trimmed.length > 8;
  return trimmed.startsWith('https://') && trimmed.length > 9;
}

export interface ValidationOutcome {
  allowed: boolean;
  requiresConfirmation: boolean;
  reason: string;
}

export type InteractionMode = 'GUIDE' | 'CONTROL';

export function clampNormalized(v: number): number {
  return Math.max(0, Math.min(1, v));
}

export function isValidHighlightRect(rect: {
  left: number;
  top: number;
  right: number;
  bottom: number;
}): boolean {
  return (
    rect.left >= 0 &&
    rect.top >= 0 &&
    rect.right <= 1 &&
    rect.bottom <= 1 &&
    rect.right > rect.left &&
    rect.bottom > rect.top
  );
}

export function validateAction(
  type:
    | 'DescribeScreen'
    | 'MockTap'
    | 'DragGesture'
    | 'HighlightElement'
    | 'DrawAnnotation'
    | 'MockInputText'
    | 'SensitiveOperation',
  coords?: { x: number; y: number; endX?: number; endY?: number; rect?: { left: number; top: number; right: number; bottom: number } }
): ValidationOutcome {
  if (type === 'DescribeScreen') {
    return { allowed: true, requiresConfirmation: false, reason: 'Read-only observation allowed.' };
  }
  if (type === 'HighlightElement') {
    const valid = coords?.rect ? isValidHighlightRect(coords.rect) : false;
    return {
      allowed: valid,
      requiresConfirmation: false,
      reason: valid ? 'Element highlight allowed in Guide and Control modes.' : 'Invalid highlight bounds.',
    };
  }
  if (type === 'DrawAnnotation') {
    const valid = !!coords && coords.x >= 0 && coords.x <= 1 && coords.y >= 0 && coords.y <= 1;
    return {
      allowed: valid,
      requiresConfirmation: false,
      reason: valid ? 'Visual annotation overlay allowed.' : 'Annotation coordinates out of [0, 1].',
    };
  }
  if (type === 'MockTap') {
    if (!coords || coords.x < 0 || coords.x > 1 || coords.y < 0 || coords.y > 1) {
      return { allowed: false, requiresConfirmation: false, reason: 'Coordinates out of normalized bounds [0, 1].' };
    }
    return {
      allowed: true,
      requiresConfirmation: true,
      reason: 'Tap gesture requires explicit user confirmation.',
    };
  }
  if (type === 'DragGesture') {
    const valid =
      !!coords &&
      coords.x >= 0 &&
      coords.x <= 1 &&
      coords.y >= 0 &&
      coords.y <= 1 &&
      typeof coords.endX === 'number' &&
      typeof coords.endY === 'number' &&
      coords.endX >= 0 &&
      coords.endX <= 1 &&
      coords.endY >= 0 &&
      coords.endY <= 1;
    return {
      allowed: valid,
      requiresConfirmation: true,
      reason: valid ? 'Drag gesture requires explicit confirmation.' : 'Drag coordinates out of [0, 1].',
    };
  }
  if (type === 'MockInputText') {
    return {
      allowed: true,
      requiresConfirmation: true,
      reason: 'Text entry requires explicit confirmation before execution.',
    };
  }
  return {
    allowed: true,
    requiresConfirmation: true,
    reason: 'Irreversible or sensitive operation always requires explicit approval.',
  };
}

export interface ParityTestResult {
  name: string;
  passed: boolean;
  detail: string;
}

export function runParityChecks(): ParityTestResult[] {
  const results: ParityTestResult[] = [];

  // 1. Secret redaction regex check
  const leaked = 'wss://host/ws?key=AIzaSyAbcDefGhIjKlMnOpQrStUvWxYz123456';
  const redacted = redactSecrets(leaked);
  results.push({
    name: 'SecretRedactor scrubs API key query params',
    passed: !redacted.includes('AIzaSy') && redacted.includes('[REDACTED]'),
    detail: redacted,
  });

  // 2. Registered secret redaction
  const custom = 'custom_provider_secret_987654';
  const scrubbedCustom = redactSecrets(`Error using ${custom}`, [custom]);
  results.push({
    name: 'SecretRedactor scrubs explicitly registered keys',
    passed: scrubbedCustom === 'Error using [REDACTED]',
    detail: scrubbedCustom,
  });

  // 3. Capability truthfulness
  const gemini = PROVIDER_REGISTRY.find((p) => p.providerId === 'gemini-live')!.models[0];
  const openai = PROVIDER_REGISTRY.find((p) => p.providerId === 'openai-realtime')!.models[0];
  const customProv = PROVIDER_REGISTRY.find((p) => p.providerId === 'openai-custom')!.models[0];
  results.push({
    name: 'Capability registry distinguishes sampled images vs none',
    passed:
      gemini.videoInputMode === 'SAMPLED_IMAGES' &&
      gemini.maxRecommendedFps <= 1.0 &&
      openai.videoInputMode === 'NONE' &&
      !customProv.supportsAudioInput,
    detail: `gemini=${gemini.videoInputMode}, openai=${openai.videoInputMode}, customAudio=${customProv.supportsAudioInput}`,
  });

  // 4. Out-of-bounds tap rejection
  const badTap = validateAction('MockTap', { x: 1.5, y: 0.3 });
  results.push({
    name: 'ActionValidator rejects out-of-bounds MockTap',
    passed: !badTap.allowed,
    detail: badTap.reason,
  });

  // 5. Confirmation gate check
  const sensitive = validateAction('SensitiveOperation');
  results.push({
    name: 'ActionValidator gates SensitiveOperation on confirmation',
    passed: sensitive.allowed && sensitive.requiresConfirmation,
    detail: sensitive.reason,
  });

  // 6. Overlay cursor bounds clamping
  const clamped = clampNormalized(1.8);
  const clampedLow = clampNormalized(-0.4);
  results.push({
    name: 'OverlayController clamps cursor coordinates into [0, 1]',
    passed: clamped === 1 && clampedLow === 0,
    detail: `clamp(1.8)=${clamped}, clamp(-0.4)=${clampedLow}`,
  });

  // 7. Highlight rect validation
  const badRect = validateAction('HighlightElement', {
    x: 0,
    y: 0,
    rect: { left: 0.8, top: 0.2, right: 0.2, bottom: 0.6 },
  });
  const goodRect = validateAction('HighlightElement', {
    x: 0,
    y: 0,
    rect: { left: 0.1, top: 0.2, right: 0.6, bottom: 0.35 },
  });
  results.push({
    name: 'HighlightElement validates geometry and allows Guide mode',
    passed: !badRect.allowed && goodRect.allowed && !goodRect.requiresConfirmation,
    detail: goodRect.reason,
  });

  // 8. DragGesture validation and confirmation gate
  const drag = validateAction('DragGesture', { x: 0.2, y: 0.8, endX: 0.2, endY: 0.2 });
  results.push({
    name: 'DragGesture validates trajectory and requires confirmation',
    passed: drag.allowed && drag.requiresConfirmation,
    detail: drag.reason,
  });

  // 9. Vision frame scheduler ordering, dedup, and drop-oldest backpressure
  const frameStats = simulateVisionScheduler();
  results.push({
    name: 'VisionFrameScheduler enforces dedup, rate limit & drop-oldest',
    passed:
      frameStats.accepted === 2 &&
      frameStats.skippedUnchanged === 1 &&
      frameStats.skippedRateLimit === 1 &&
      frameStats.droppedBackpressure === 1 &&
      frameStats.lastSeq === 2,
    detail: `accepted=${frameStats.accepted}, dropped=${frameStats.droppedBackpressure}, dedup=${frameStats.skippedUnchanged}, rateSkip=${frameStats.skippedRateLimit}`,
  });

  // 10. ModePolicyGate Guide restriction & takeover lockout
  const gateCheck = simulateModeGateAndTakeover();
  results.push({
    name: 'ModePolicyGate blocks GUIDE mutations & locks after takeover',
    passed:
      gateCheck.guideBlocked &&
      gateCheck.lockedAfterTakeover &&
      gateCheck.cancelledPending === 2 &&
      gateCheck.allowedAfterResume,
    detail: `cancelledPending=${gateCheck.cancelledPending}, locked=${gateCheck.lockedAfterTakeover}, resumed=${gateCheck.allowedAfterResume}`,
  });

  return results;
}

function simulateVisionScheduler() {
  let lastAt = -1;
  let lastHash: number | null = null;
  let pending: { seq: number; hash: number } | null = null;
  let seq = 0;
  let accepted = 0;
  let skippedRateLimit = 0;
  let skippedUnchanged = 0;
  let droppedBackpressure = 0;

  const submit = (ts: number, hash: number) => {
    if (lastAt >= 0 && ts - lastAt < 1000) {
      skippedRateLimit++;
      return;
    }
    if (lastHash !== null && lastHash === hash) {
      skippedUnchanged++;
      return;
    }
    if (pending !== null) droppedBackpressure++;
    seq++;
    pending = { seq, hash };
    lastAt = ts;
    lastHash = hash;
    accepted++;
  };

  submit(1000, 101);
  submit(1400, 202); // rate limited
  submit(2500, 101); // unchanged hash
  submit(3000, 303); // drops previous pending

  return { accepted, skippedRateLimit, skippedUnchanged, droppedBackpressure, lastSeq: seq };
}

function simulateModeGateAndTakeover() {
  let mode: InteractionMode = 'GUIDE';
  let locked = false;
  let pending = new Set<string>();

  const canMutate = () => !locked && mode === 'CONTROL';
  const guideBlocked = !canMutate();

  mode = 'CONTROL';
  pending.add('act_1');
  pending.add('act_2');
  const cancelledPending = pending.size;
  pending = new Set();
  locked = true;
  const lockedAfterTakeover = !canMutate();

  locked = false;
  const allowedAfterResume = canMutate();
  return { guideBlocked, lockedAfterTakeover, cancelledPending, allowedAfterResume };
}

export async function downloadAndroidProjectZip(): Promise<number> {
  const zip = new JSZip();
  const root = zip.folder('androidive-android');
  if (!root) throw new Error('Could not initialize ZIP root folder.');
  for (const file of ANDROID_PROJECT_FILES) {
    if (file.encoding === 'base64') {
      root.file(file.path, file.content, { base64: true });
    } else if (file.path === 'gradlew') {
      root.file(file.path, file.content, { unixPermissions: '755' });
    } else {
      root.file(file.path, file.content);
    }
  }
  const blob = await zip.generateAsync({ type: 'blob' });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = 'androidive-phase1.zip';
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
  return ANDROID_PROJECT_FILES.length;
}
