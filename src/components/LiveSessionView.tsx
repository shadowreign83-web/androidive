import { FormEvent, MouseEvent, useEffect, useRef, useState } from 'react';
import {
  Mic,
  MicOff,
  MonitorUp,
  MonitorOff,
  Pause,
  Play,
  Square,
  Hand,
  Send,
  ShieldAlert,
  MousePointer2,
  MoveRight,
  SquareDashed,
  Circle,
  Eraser,
} from 'lucide-react';
import {
  AgentStage,
  InteractionMode,
  PROVIDER_REGISTRY,
  SessionState,
  TranscriptEntry,
} from '../lib/androidiveCore';
import { Translations } from '../lib/i18n';

export interface TimelineItem {
  id: string;
  stage: AgentStage;
  summary: string;
  timestampMs: number;
}

interface OverlayTap {
  id: number;
  x: number;
  y: number;
  label?: string;
}

interface OverlayDrag {
  id: number;
  sx: number;
  sy: number;
  ex: number;
  ey: number;
  label: string;
}

interface OverlayHighlight {
  id: string;
  left: number;
  top: number;
  right: number;
  bottom: number;
  label: string;
}

interface OverlayCircle {
  id: string;
  cx: number;
  cy: number;
  r: number;
  label: string;
}

interface LiveSessionViewProps {
  t: Translations;
  sessionState: SessionState;
  isPaused: boolean;
  providerId: string;
  modelId: string;
  isScreenSharing: boolean;
  setIsScreenSharing: (active: boolean) => void;
  transcript: TranscriptEntry[];
  timeline: TimelineItem[];
  currentTask: string;
  onConnect: () => void;
  onTogglePause: () => void;
  onInterrupt: () => void;
  onStop: () => void;
  onSendPrompt: (text: string) => void;
  onRequestSensitiveAction: () => void;
  pendingConfirm: { summary: string; rationale: string } | null;
  onConfirmAction: (approved: boolean) => void;
  autoStartMic?: boolean;
  onConsumeAutoStartMic?: () => void;
}

const ALL_STATES: SessionState[] = [
  'DISCONNECTED',
  'CONNECTING',
  'CONNECTED',
  'LISTENING',
  'PROCESSING',
  'RESPONDING',
  'EXECUTING',
  'INTERRUPTED',
  'ERROR',
];

export function LiveSessionView({
  t,
  sessionState,
  isPaused,
  providerId,
  modelId,
  isScreenSharing,
  setIsScreenSharing,
  transcript,
  timeline,
  currentTask,
  onConnect,
  onTogglePause,
  onInterrupt,
  onStop,
  onSendPrompt,
  onRequestSensitiveAction,
  pendingConfirm,
  onConfirmAction,
  autoStartMic,
  onConsumeAutoStartMic,
}: LiveSessionViewProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const screenStreamRef = useRef<MediaStream | null>(null);
  const micStreamRef = useRef<MediaStream | null>(null);
  const audioCtxRef = useRef<AudioContext | null>(null);
  const rafRef = useRef<number | null>(null);
  const stageRef = useRef<HTMLDivElement | null>(null);

  const [micActive, setMicActive] = useState(false);
  const [micLevel, setMicLevel] = useState(0);
  const [mediaError, setMediaError] = useState<string | null>(null);
  const [promptInput, setPromptInput] = useState('');

  // Skydive-aligned visual overlay state (mirrors Android OverlayController)
  const [mode, setMode] = useState<InteractionMode>('GUIDE');
  const [cursor, setCursor] = useState({ x: 0.5, y: 0.5, visible: true, label: 'Ready' });
  const [tap, setTap] = useState<OverlayTap | null>(null);
  const [drag, setDrag] = useState<OverlayDrag | null>(null);
  const [highlights, setHighlights] = useState<OverlayHighlight[]>([]);
  const [circles, setCircles] = useState<OverlayCircle[]>([]);
  const [hudAction, setHudAction] = useState('Click preview or trigger an overlay preview action');
  const [takeoverActive, setTakeoverActive] = useState(false);
  const [controlLocked, setControlLocked] = useState(false);

  const provider =
    PROVIDER_REGISTRY.find((p) => p.providerId === providerId) ?? PROVIDER_REGISTRY[0];
  const model = provider.models.find((m) => m.modelId === modelId) ?? provider.models[0];

  const stopScreenShare = () => {
    screenStreamRef.current?.getTracks().forEach((track) => track.stop());
    screenStreamRef.current = null;
    if (videoRef.current) {
      videoRef.current.srcObject = null;
    }
    setIsScreenSharing(false);
  };

  const toggleScreenShare = async () => {
    setMediaError(null);
    if (isScreenSharing) {
      stopScreenShare();
      return;
    }
    if (!navigator.mediaDevices || !navigator.mediaDevices.getDisplayMedia) {
      setMediaError('Browser screen sharing (getDisplayMedia) is unavailable in this environment.');
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getDisplayMedia({
        video: { frameRate: { ideal: 1, max: 2 } },
        audio: false,
      });
      screenStreamRef.current = stream;
      if (videoRef.current) {
        videoRef.current.srcObject = stream;
      }
      setIsScreenSharing(true);
      stream.getVideoTracks()[0]?.addEventListener('ended', () => {
        stopScreenShare();
      });
    } catch {
      setMediaError('Screen sharing permission was cancelled or denied.');
    }
  };

  const stopMic = () => {
    if (rafRef.current) cancelAnimationFrame(rafRef.current);
    micStreamRef.current?.getTracks().forEach((track) => track.stop());
    micStreamRef.current = null;
    audioCtxRef.current?.close().catch(() => {});
    audioCtxRef.current = null;
    setMicActive(false);
    setMicLevel(0);
  };

  const toggleMic = async () => {
    setMediaError(null);
    if (micActive) {
      stopMic();
      return;
    }
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
      setMediaError('Microphone access (getUserMedia) is unavailable in this environment.');
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      micStreamRef.current = stream;
      const ctx = new AudioContext();
      audioCtxRef.current = ctx;
      const source = ctx.createMediaStreamSource(stream);
      const analyser = ctx.createAnalyser();
      analyser.fftSize = 256;
      source.connect(analyser);
      const buffer = new Uint8Array(analyser.frequencyBinCount);
      setMicActive(true);
      const sample = () => {
        analyser.getByteTimeDomainData(buffer);
        let sum = 0;
        for (let i = 0; i < buffer.length; i++) {
          const v = (buffer[i] - 128) / 128;
          sum += v * v;
        }
        setMicLevel(Math.min(1, Math.sqrt(sum / buffer.length) * 3));
        rafRef.current = requestAnimationFrame(sample);
      };
      sample();
    } catch {
      setMediaError('Microphone permission was cancelled or denied.');
    }
  };

  useEffect(() => {
    if (autoStartMic) {
      onConsumeAutoStartMic?.();
      void toggleMic();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [autoStartMic]);

  useEffect(() => {
    return () => {
      stopScreenShare();
      stopMic();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (!tap) return;
    const id = window.setTimeout(() => setTap(null), 700);
    return () => window.clearTimeout(id);
  }, [tap]);

  const triggerTakeover = (reason: string) => {
    setTakeoverActive(true);
    setControlLocked(true);
    setTap(null);
    setDrag(null);
    setCursor((c) => ({ ...c, label: 'Locked' }));
    setHudAction(`Takeover locked (${reason}) — explicit authorization required to resume`);
    onInterrupt();
  };

  const authorizeResume = () => {
    setTakeoverActive(false);
    setControlLocked(false);
    setCursor((c) => ({ ...c, label: mode === 'CONTROL' ? 'Ready' : 'Guide' }));
    setHudAction('Control explicitly re-authorized by user');
  };

  const handleStageClick = (e: MouseEvent<HTMLDivElement>) => {
    if (!stageRef.current) return;
    const rect = stageRef.current.getBoundingClientRect();
    const x = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
    const y = Math.max(0, Math.min(1, (e.clientY - rect.top) / rect.height));

    if (mode === 'GUIDE') {
      setCircles((prev) => [
        ...prev.slice(-4),
        { id: `c_${Date.now()}`, cx: x, cy: y, r: 0.08, label: 'Annotated target' },
      ]);
      setCursor({ x, y, visible: true, label: 'Guide' });
      setHudAction(`Guide annotation at (${x.toFixed(2)}, ${y.toFixed(2)}) — no UI action executed`);
    } else if (controlLocked) {
      setHudAction('CONTROL locked after takeover. Click Resume Control to re-authorize.');
    } else {
      setCursor({ x, y, visible: true, label: 'Tap preview' });
      setTap({ id: Date.now(), x, y, label: 'Tap preview' });
      setHudAction(`Control tap preview at (${x.toFixed(2)}, ${y.toFixed(2)})`);
    }
  };

  const demoCursorMove = () => {
    if (mode === 'GUIDE') {
      setCursor({ x: 0.72, y: 0.34, visible: true, label: 'Suggestion' });
      setHudAction('GUIDE mode: cursor suggestion only (no UI mutation executed)');
      return;
    }
    if (controlLocked) {
      setHudAction('Blocked: takeover lock active. Authorize resume first.');
      return;
    }
    setCursor({ x: 0.72, y: 0.34, visible: true, label: 'Wi-Fi toggle' });
    setTap({ id: Date.now(), x: 0.72, y: 0.34 });
    setHudAction('Moving cursor -> preview tap on Wi-Fi toggle');
  };

  const demoDragTrail = () => {
    if (mode === 'GUIDE') {
      setHudAction('GUIDE mode blocks drag gestures. Switch to CONTROL mode first.');
      return;
    }
    if (controlLocked) {
      setHudAction('Blocked: takeover lock active. Authorize resume first.');
      return;
    }
    setDrag({
      id: Date.now(),
      sx: 0.28,
      sy: 0.78,
      ex: 0.28,
      ey: 0.24,
      label: 'Scroll list up',
    });
    setCursor({ x: 0.28, y: 0.24, visible: true, label: 'Drag end' });
    setHudAction('Visualizing drag gesture (requires Accessibility + confirmation on Android)');
  };

  const demoHighlight = () => {
    setTakeoverActive(false);
    setHighlights([
      {
        id: 'hl_settings_row',
        left: 0.12,
        top: 0.26,
        right: 0.88,
        bottom: 0.42,
        label: 'Element bounds: Network & Internet',
      },
    ]);
    setHudAction('Highlighting element bounds (password fields excluded)');
  };

  const demoCircle = () => {
    setTakeoverActive(false);
    setCircles((prev) => [
      ...prev.slice(-4),
      { id: `c_${Date.now()}`, cx: 0.74, cy: 0.62, r: 0.09, label: 'Check here' },
    ]);
    setHudAction('Guide annotation: circled target without modifying app');
  };

  const clearOverlays = () => {
    setHighlights([]);
    setCircles([]);
    setDrag(null);
    setTap(null);
    setTakeoverActive(false);
    setHudAction('Overlays cleared');
  };

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    const trimmed = promptInput.trim();
    if (!trimmed) return;
    onSendPrompt(trimmed);
    setPromptInput('');
  };

  const isActive = sessionState !== 'DISCONNECTED' && sessionState !== 'ERROR';

  return (
    <div className="space-y-6">
      {/* Header row */}
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-semibold text-slate-900">{t.live.title}</h1>
          <p className="text-sm text-slate-600 mt-1">
            {provider.displayName} · <span className="font-mono text-xs">{model.modelId}</span> ·{' '}
            {model.videoInputMode === 'SAMPLED_IMAGES'
              ? `Sampled frames (max ${model.maxRecommendedFps} FPS)`
              : 'No native screen frame streaming'}
          </p>
        </div>

        {/* Session controls */}
        <div className="flex flex-wrap items-center gap-2">
          <div className="inline-flex items-center gap-1 p-1 bg-slate-100 rounded-lg me-1">
            <button
              type="button"
              onClick={() => {
                setMode('GUIDE');
                setHudAction('Guide mode: visual annotations only');
              }}
              className={`px-3 py-1.5 text-xs font-medium rounded-md transition-colors cursor-pointer ${
                mode === 'GUIDE' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              Guide
            </button>
            <button
              type="button"
              onClick={() => {
                setMode('CONTROL');
                setHudAction('Control mode: cursor & approved actions');
              }}
              className={`px-3 py-1.5 text-xs font-medium rounded-md transition-colors cursor-pointer ${
                mode === 'CONTROL' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              Control
            </button>
          </div>

          {!isActive ? (
            <button
              type="button"
              onClick={onConnect}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-[#0F766E] hover:bg-[#115E59] text-white text-sm font-semibold transition-colors whitespace-nowrap cursor-pointer"
            >
              <Play className="w-4 h-4" />
              <span>{t.live.start}</span>
            </button>
          ) : (
            <>
              <button
                type="button"
                onClick={onTogglePause}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-white hover:bg-slate-50 border border-slate-200 text-slate-800 text-sm font-medium whitespace-nowrap cursor-pointer"
              >
                {isPaused ? <Play className="w-4 h-4" /> : <Pause className="w-4 h-4" />}
                <span>{isPaused ? t.live.resume : t.live.pause}</span>
              </button>
              <button
                type="button"
                onClick={() => triggerTakeover('Manual button')}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-white hover:bg-slate-50 border border-slate-200 text-amber-800 text-sm font-medium whitespace-nowrap cursor-pointer"
              >
                <Hand className="w-4 h-4" />
                <span>Takeover</span>
              </button>
              <button
                type="button"
                onClick={onStop}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-slate-900 hover:bg-slate-800 text-white text-sm font-medium whitespace-nowrap cursor-pointer"
              >
                <Square className="w-3.5 h-3.5" />
                <span>{t.live.stop}</span>
              </button>
            </>
          )}
        </div>
      </div>

      {/* State machine strip */}
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2 py-3 px-4 bg-white border border-slate-200 rounded-xl text-xs font-mono">
        {ALL_STATES.map((state) => {
          const active = sessionState === state;
          return (
            <span
              key={state}
              className={
                active
                  ? state === 'ERROR'
                    ? 'text-[#B91C1C] font-semibold underline underline-offset-4'
                    : 'text-[#0F766E] font-semibold underline underline-offset-4'
                  : 'text-slate-400'
              }
            >
              {state}
            </span>
          );
        })}
      </div>

      {mediaError && (
        <div className="px-4 py-3 bg-white border border-amber-300 rounded-lg text-sm text-amber-900">
          {mediaError}
        </div>
      )}

      {/* Main split workspace */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        {/* Left: Screen preview + Skydive overlay stage */}
        <div className="lg:col-span-7 space-y-5">
          <div className="bg-white border border-slate-200 rounded-xl overflow-hidden">
            <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-3 border-b border-slate-100">
              <div className="flex items-center gap-2 text-sm text-slate-700 font-medium">
                <span>Overlay stage</span>
                <span className="text-slate-300" aria-hidden="true">·</span>
                <span className="text-xs font-normal text-slate-500">
                  {isScreenSharing ? 'Live browser screen share' : 'Interactive preview surface'}
                </span>
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={toggleScreenShare}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md border border-slate-200 hover:bg-slate-50 text-xs font-medium text-slate-800 whitespace-nowrap cursor-pointer"
                >
                  {isScreenSharing ? (
                    <MonitorOff className="w-3.5 h-3.5" />
                  ) : (
                    <MonitorUp className="w-3.5 h-3.5" />
                  )}
                  <span>{isScreenSharing ? t.live.stopShare : t.live.shareScreen}</span>
                </button>
                <button
                  type="button"
                  onClick={toggleMic}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md border border-slate-200 hover:bg-slate-50 text-xs font-medium text-slate-800 whitespace-nowrap cursor-pointer"
                >
                  {micActive ? <MicOff className="w-3.5 h-3.5" /> : <Mic className="w-3.5 h-3.5" />}
                  <span>{micActive ? t.live.stopMic : t.live.enableMic}</span>
                </button>
              </div>
            </div>

            {/* Interactive Skydive overlay stage */}
            <div
              ref={stageRef}
              onClick={handleStageClick}
              className="relative aspect-video bg-slate-100 overflow-hidden select-none cursor-crosshair"
            >
              <video
                ref={videoRef}
                autoPlay
                playsInline
                muted
                className={`w-full h-full object-contain ${isScreenSharing ? 'block' : 'hidden'}`}
              />

              {/* Honest fallback preview wireframe (not fake OS video) */}
              {!isScreenSharing && (
                <div className="w-full h-full p-6 flex flex-col justify-center bg-slate-50">
                  <div className="max-w-md mx-auto w-full bg-white border border-slate-200 rounded-lg divide-y divide-slate-100 text-xs">
                    <div className="px-4 py-2.5 flex items-center justify-between text-slate-500">
                      <span className="font-medium text-slate-800">Preview Target Surface</span>
                      <span>Click anywhere to test {mode.toLowerCase()}</span>
                    </div>
                    <div className="px-4 py-3 flex items-center justify-between">
                      <div>
                        <p className="font-medium text-slate-900">Network & Internet</p>
                        <p className="text-slate-500">Wi-Fi, mobile data, hotspot</p>
                      </div>
                      <span className="font-mono text-slate-500">Target A</span>
                    </div>
                    <div className="px-4 py-3 flex items-center justify-between">
                      <div>
                        <p className="font-medium text-slate-900">Accessibility permissions</p>
                        <p className="text-slate-500">Guarded gesture dispatch & takeover</p>
                      </div>
                      <span className="font-mono text-slate-500">Target B</span>
                    </div>
                  </div>
                </div>
              )}

              {/* SVG Overlay Layer (mirrors AgentOverlayView.kt) */}
              <svg
                className="absolute inset-0 w-full h-full pointer-events-none"
                viewBox="0 0 1000 562.5"
                preserveAspectRatio="none"
              >
                <defs>
                  <marker
                    id="androidive-arrow"
                    markerWidth="10"
                    markerHeight="10"
                    refX="8"
                    refY="3"
                    orient="auto"
                  >
                    <path d="M0,0 L0,6 L9,3 z" fill="#0F766E" />
                  </marker>
                </defs>

                {highlights.map((h) => (
                  <g key={h.id}>
                    <rect
                      x={h.left * 1000}
                      y={h.top * 562.5}
                      width={(h.right - h.left) * 1000}
                      height={(h.bottom - h.top) * 562.5}
                      rx="10"
                      fill="rgba(15, 118, 110, 0.12)"
                      stroke="#0F766E"
                      strokeWidth="3"
                    />
                  </g>
                ))}

                {circles.map((c) => (
                  <ellipse
                    key={c.id}
                    cx={c.cx * 1000}
                    cy={c.cy * 562.5}
                    rx={c.r * 562.5}
                    ry={c.r * 562.5}
                    fill="none"
                    stroke="#D97706"
                    strokeWidth="4"
                  />
                ))}

                {drag && (
                  <g>
                    <circle cx={drag.sx * 1000} cy={drag.sy * 562.5} r="8" fill="#0F766E" />
                    <line
                      x1={drag.sx * 1000}
                      y1={drag.sy * 562.5}
                      x2={drag.ex * 1000}
                      y2={drag.ey * 562.5}
                      stroke="#0F766E"
                      strokeWidth="4"
                      strokeDasharray="10 8"
                      markerEnd="url(#androidive-arrow)"
                    />
                  </g>
                )}

                {tap && (
                  <circle
                    cx={tap.x * 1000}
                    cy={tap.y * 562.5}
                    r="28"
                    fill="rgba(15, 118, 110, 0.18)"
                    stroke="#0F766E"
                    strokeWidth="4"
                  />
                )}
              </svg>

              {/* Floating AI Cursor (mirrors AgentOverlayView pointer) */}
              {cursor.visible && (
                <div
                  className="pointer-events-none absolute top-0 left-0 transition-transform duration-300 ease-out"
                  style={{
                    transform: `translate(${cursor.x * 100}%, ${cursor.y * 100}%)`,
                    width: '100%',
                    height: '100%',
                  }}
                >
                  <div className="-translate-x-1 -translate-y-1 inline-flex flex-col items-start">
                    <svg width="22" height="22" viewBox="0 0 24 24" aria-hidden="true">
                      <path
                        d="M3 2L3 20L8 15L15 15L3 2Z"
                        fill={takeoverActive ? '#B45309' : '#0F766E'}
                        stroke="#FFFFFF"
                        strokeWidth="2"
                        strokeLinejoin="round"
                      />
                    </svg>
                    <span className="mt-0.5 px-2 py-0.5 rounded bg-slate-900 text-white text-[10px] font-medium whitespace-nowrap">
                      {cursor.label}
                    </span>
                  </div>
                </div>
              )}

              {/* Compact floating action HUD (mirrors AgentOverlayService bottom bar) */}
              <div
                onClick={(e) => e.stopPropagation()}
                className="absolute bottom-3 inset-x-3 flex items-center justify-between gap-3 px-3 py-2 rounded-lg bg-slate-900/92 text-white text-xs"
              >
                <div className="flex items-center gap-2 min-w-0">
                  <span className="font-mono text-teal-300 shrink-0">{mode}</span>
                  <span className="text-slate-500" aria-hidden="true">·</span>
                  <span className="truncate">{hudAction}</span>
                </div>
                {controlLocked ? (
                  <button
                    type="button"
                    onClick={authorizeResume}
                    className="px-2.5 py-1 rounded bg-teal-600 hover:bg-teal-500 text-white font-medium whitespace-nowrap shrink-0 cursor-pointer"
                  >
                    Resume Control
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={() => triggerTakeover('Floating HUD button')}
                    className="px-2.5 py-1 rounded bg-white/15 hover:bg-white/25 text-white font-medium whitespace-nowrap shrink-0 cursor-pointer"
                  >
                    Takeover
                  </button>
                )}
              </div>
            </div>

            {/* Interactive Overlay Action Toolbar */}
            <div className="px-4 py-2.5 border-t border-slate-100 flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={demoCursorMove}
                className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-slate-200 hover:bg-slate-50 text-xs text-slate-700 cursor-pointer"
              >
                <MousePointer2 className="w-3.5 h-3.5" />
                <span>Move & Tap</span>
              </button>
              <button
                type="button"
                onClick={demoDragTrail}
                className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-slate-200 hover:bg-slate-50 text-xs text-slate-700 cursor-pointer"
              >
                <MoveRight className="w-3.5 h-3.5" />
                <span>Drag Trail</span>
              </button>
              <button
                type="button"
                onClick={demoHighlight}
                className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-slate-200 hover:bg-slate-50 text-xs text-slate-700 cursor-pointer"
              >
                <SquareDashed className="w-3.5 h-3.5" />
                <span>Highlight Box</span>
              </button>
              <button
                type="button"
                onClick={demoCircle}
                className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-slate-200 hover:bg-slate-50 text-xs text-slate-700 cursor-pointer"
              >
                <Circle className="w-3.5 h-3.5" />
                <span>Circle Note</span>
              </button>
              <button
                type="button"
                onClick={clearOverlays}
                className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-slate-200 hover:bg-slate-50 text-xs text-slate-500 ms-auto cursor-pointer"
              >
                <Eraser className="w-3.5 h-3.5" />
                <span>Clear</span>
              </button>
            </div>

            {/* Voice activity meter */}
            <div className="px-4 py-3 border-t border-slate-100 flex items-center gap-4">
              <span className="text-xs font-medium text-slate-600 whitespace-nowrap">
                {t.live.voiceActivity}
              </span>
              <div className="flex-1 h-2 bg-slate-100 rounded-sm overflow-hidden">
                <div
                  className="h-full bg-[#0F766E] transition-transform duration-75 origin-left rtl:origin-right"
                  style={{ transform: `scaleX(${micActive ? Math.max(0.03, micLevel) : 0})` }}
                />
              </div>
              <span className="font-mono text-xs text-slate-500 tabular-nums w-12 text-end">
                {micActive ? `${Math.round(micLevel * 100)}%` : 'OFF'}
              </span>
            </div>
          </div>

          {/* Current task + confirmation gate test */}
          <div className="bg-white border border-slate-200 rounded-xl p-5 flex flex-wrap items-center justify-between gap-4">
            <div className="space-y-1 min-w-0 flex-1">
              <p className="text-xs font-medium text-slate-500">{t.live.currentTask}</p>
              <p className="text-sm text-slate-900">{currentTask || t.live.defaultTask}</p>
            </div>
            <button
              type="button"
              onClick={onRequestSensitiveAction}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg border border-slate-200 hover:bg-slate-50 text-xs font-medium text-slate-800 whitespace-nowrap shrink-0 cursor-pointer"
            >
              <ShieldAlert className="w-3.5 h-3.5 text-amber-700" />
              <span>{t.live.simulateSensitive}</span>
            </button>
          </div>
        </div>

        {/* Right: Transcript + Agent activity timeline */}
        <div className="lg:col-span-5 space-y-5">
          {/* Transcript */}
          <div className="bg-white border border-slate-200 rounded-xl flex flex-col h-[340px]">
            <div className="px-4 py-3 border-b border-slate-100 text-sm font-medium text-slate-900">
              {t.live.transcript}
            </div>
            <div className="flex-1 overflow-y-auto p-4 space-y-3">
              {transcript.length === 0 ? (
                <p className="text-xs text-slate-500">
                  Connect and send a prompt to observe the conversation stream and agent loop alongside the visual overlay stage.
                </p>
              ) : (
                transcript.map((entry) => (
                  <div key={entry.id} className="space-y-0.5">
                    <div className="flex items-center gap-2 text-xs text-slate-500">
                      <span className="font-semibold text-slate-700">{entry.speaker}</span>
                      <span aria-hidden="true">·</span>
                      <span className="font-mono tabular-nums">
                        {new Date(entry.timestampMs).toLocaleTimeString([], {
                          hour: '2-digit',
                          minute: '2-digit',
                          second: '2-digit',
                        })}
                      </span>
                    </div>
                    <p className="text-sm text-slate-800 leading-relaxed">{entry.text}</p>
                  </div>
                ))
              )}
            </div>
            <form onSubmit={handleSubmit} className="p-3 border-t border-slate-100 flex gap-2">
              <input
                type="text"
                value={promptInput}
                onChange={(e) => setPromptInput(e.target.value)}
                placeholder={t.live.sendPlaceholder}
                className="flex-1 min-w-0 px-3 py-2 text-sm rounded-lg border border-slate-200 focus:border-[#0F766E] focus:outline-none"
              />
              <button
                type="submit"
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-[#0F766E] hover:bg-[#115E59] text-white text-sm font-medium whitespace-nowrap cursor-pointer"
              >
                <Send className="w-3.5 h-3.5" />
                <span>{t.live.send}</span>
              </button>
            </form>
          </div>

          {/* Agent timeline */}
          <div className="bg-white border border-slate-200 rounded-xl flex flex-col max-h-[260px]">
            <div className="px-4 py-3 border-b border-slate-100 text-sm font-medium text-slate-900">
              {t.live.timeline}
            </div>
            <div className="flex-1 overflow-y-auto divide-y divide-slate-100">
              {timeline.length === 0 ? (
                <p className="p-4 text-xs text-slate-500">
                  OBSERVE → INTERPRET → PLAN → REQUEST ACTION → EXECUTE → VERIFY
                </p>
              ) : (
                timeline.map((item) => (
                  <div key={item.id} className="px-4 py-2.5 space-y-0.5">
                    <div className="flex items-center justify-between gap-2 text-xs">
                      <span className="font-mono font-medium text-[#0F766E]">{item.stage}</span>
                      <span className="font-mono text-slate-400 tabular-nums">
                        {new Date(item.timestampMs).toLocaleTimeString([], {
                          hour: '2-digit',
                          minute: '2-digit',
                          second: '2-digit',
                        })}
                      </span>
                    </div>
                    <p className="text-xs text-slate-700">{item.summary}</p>
                  </div>
                ))
              )}
            </div>
          </div>
        </div>
      </div>

      {/* Explicit confirmation dialog for sensitive/irreversible actions */}
      {pendingConfirm && (
        <div
          className="fixed inset-0 z-50 bg-slate-900/40 flex items-center justify-center p-4"
          role="dialog"
          aria-modal="true"
          aria-labelledby="confirm-action-title"
        >
          <div className="bg-white border border-slate-200 rounded-xl max-w-md w-full p-6 space-y-4">
            <h2 id="confirm-action-title" className="text-lg font-semibold text-slate-900">
              {t.live.confirmTitle}
            </h2>
            <p className="text-sm text-slate-600">{t.live.confirmBody}</p>
            <div className="p-3 bg-slate-50 border border-slate-200 rounded-lg space-y-1 text-sm">
              <p className="font-medium text-slate-900">{pendingConfirm.summary}</p>
              <p className="text-xs text-slate-600">{pendingConfirm.rationale}</p>
            </div>
            <div className="flex items-center justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => onConfirmAction(false)}
                className="px-4 py-2 rounded-lg border border-slate-200 bg-white hover:bg-slate-50 text-sm font-medium text-slate-700 cursor-pointer"
              >
                {t.live.confirmCancel}
              </button>
              <button
                type="button"
                onClick={() => onConfirmAction(true)}
                className="px-4 py-2 rounded-lg bg-[#0F766E] hover:bg-[#115E59] text-white text-sm font-semibold cursor-pointer"
              >
                {t.live.confirmApprove}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
