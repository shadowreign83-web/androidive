import { useCallback, useEffect, useRef, useState } from 'react';
import { Download } from 'lucide-react';
import { OverviewView } from './components/OverviewView';
import { LiveSessionView, TimelineItem } from './components/LiveSessionView';
import { SettingsView } from './components/SettingsView';
import { HistoryView } from './components/HistoryView';
import { ProjectExplorerView } from './components/ProjectExplorerView';
import {
  AgentStage,
  AuditEvent,
  LifecycleMetrics,
  LogEntry,
  PROVIDER_REGISTRY,
  SessionState,
  TaskRecord,
  TranscriptEntry,
  downloadAndroidProjectZip,
  redactSecrets,
  validateAction,
} from './lib/androidiveCore';
import { Lang, STRINGS } from './lib/i18n';

type RouteId = 'overview' | 'live' | 'history' | 'settings' | 'project';

const STORAGE_KEY = 'androidive_phase1_state_v1';

interface PersistedState {
  lang: Lang;
  providerId: string;
  modelId: string;
  apiKeys: Record<string, string>;
  customEndpoints: Record<string, string>;
  tasks: TaskRecord[];
  auditEvents: AuditEvent[];
}

function loadInitialState(): PersistedState {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw) as Partial<PersistedState>;
      return {
        lang: parsed.lang === 'ar' ? 'ar' : 'en',
        providerId: parsed.providerId || 'gemini-live',
        modelId: parsed.modelId || 'gemini-2.0-flash-exp',
        apiKeys: parsed.apiKeys || {},
        customEndpoints: parsed.customEndpoints || {},
        tasks: Array.isArray(parsed.tasks) ? parsed.tasks : [],
        auditEvents: Array.isArray(parsed.auditEvents) ? parsed.auditEvents : [],
      };
    }
  } catch {
    // Ignore storage read errors
  }
  return {
    lang: 'en',
    providerId: 'gemini-live',
    modelId: 'gemini-2.0-flash-exp',
    apiKeys: {},
    customEndpoints: {},
    tasks: [],
    auditEvents: [],
  };
}

export default function App() {
  const initial = loadInitialState();

  const [route, setRoute] = useState<RouteId>('overview');
  const [lang, setLang] = useState<Lang>(initial.lang);
  const [providerId, setProviderId] = useState(initial.providerId);
  const [modelId, setModelId] = useState(initial.modelId);
  const [apiKeys, setApiKeys] = useState<Record<string, string>>(initial.apiKeys);
  const [customEndpoints, setCustomEndpoints] = useState<Record<string, string>>(
    initial.customEndpoints
  );
  const [tasks, setTasks] = useState<TaskRecord[]>(initial.tasks);
  const [auditEvents, setAuditEvents] = useState<AuditEvent[]>(initial.auditEvents);

  const [sessionState, setSessionState] = useState<SessionState>('DISCONNECTED');
  const [isPaused, setIsPaused] = useState(false);
  const [isScreenSharing, setIsScreenSharing] = useState(false);
  const [transcript, setTranscript] = useState<TranscriptEntry[]>([]);
  const [timeline, setTimeline] = useState<TimelineItem[]>([]);
  const [currentTask, setCurrentTask] = useState('');
  const [pendingConfirm, setPendingConfirm] = useState<{
    summary: string;
    rationale: string;
  } | null>(null);
  const [autoStartMic, setAutoStartMic] = useState(false);
  const [downloading, setDownloading] = useState(false);

  const [logs, setLogs] = useState<LogEntry[]>([]);
  const [metrics, setMetrics] = useState<LifecycleMetrics>({
    totalSessionsStarted: 0,
    reconnectCount: 0,
    interruptedCount: 0,
    errorCount: 0,
  });

  const sessionStartedAtRef = useRef<number | null>(null);
  const sessionIdRef = useRef<string | null>(null);
  const timersRef = useRef<number[]>([]);

  const clearTimers = () => {
    timersRef.current.forEach((id) => window.clearTimeout(id));
    timersRef.current = [];
  };

  useEffect(() => {
    document.documentElement.lang = lang;
    document.documentElement.dir = lang === 'ar' ? 'rtl' : 'ltr';
  }, [lang]);

  useEffect(() => {
    try {
      const payload: PersistedState = {
        lang,
        providerId,
        modelId,
        apiKeys,
        customEndpoints,
        tasks: tasks.slice(0, 50),
        auditEvents: auditEvents.slice(0, 120),
      };
      localStorage.setItem(STORAGE_KEY, JSON.stringify(payload));
    } catch {
      // Ignore storage quota errors
    }
  }, [lang, providerId, modelId, apiKeys, customEndpoints, tasks, auditEvents]);

  useEffect(() => {
    return () => clearTimers();
  }, []);

  const appendLog = useCallback(
    (level: 'INFO' | 'WARN' | 'ERROR', tag: string, rawMessage: string) => {
      const known = Object.values(apiKeys).filter(Boolean);
      const safeMessage = redactSecrets(rawMessage, known);
      setLogs((prev) => [
        {
          id: `${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
          timestampMs: Date.now(),
          level,
          tag,
          message: safeMessage,
        },
        ...prev,
      ].slice(0, 120));
      if (level === 'ERROR') {
        setMetrics((m) => ({ ...m, errorCount: m.errorCount + 1 }));
      }
    },
    [apiKeys]
  );

  const appendTimeline = (stage: AgentStage, summary: string) => {
    setTimeline((prev) => [
      {
        id: `${stage}_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        stage,
        summary,
        timestampMs: Date.now(),
      },
      ...prev,
    ].slice(0, 40));
  };

  const appendAudit = (
    stage: AgentStage,
    actionType: string,
    riskLevel: AuditEvent['riskLevel'],
    outcome: AuditEvent['outcome'],
    detail: string
  ) => {
    setAuditEvents((prev) => [
      {
        id: `audit_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        sessionId: sessionIdRef.current ?? 'preview',
        stage,
        actionType,
        riskLevel,
        outcome,
        detail,
        timestampMs: Date.now(),
      },
      ...prev,
    ].slice(0, 120));
  };

  const appendTranscript = (speaker: TranscriptEntry['speaker'], text: string) => {
    setTranscript((prev) => [
      ...prev,
      {
        id: `${speaker}_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        speaker,
        text,
        timestampMs: Date.now(),
      },
    ]);
  };

  const connectSession = () => {
    if (sessionState !== 'DISCONNECTED' && sessionState !== 'ERROR') {
      appendLog('WARN', 'LiveSessionManager', `Duplicate session prevented (state=${sessionState}).`);
      return;
    }
    clearTimers();
    const id = `session_${Date.now()}`;
    sessionIdRef.current = id;
    sessionStartedAtRef.current = Date.now();
    setIsPaused(false);
    setSessionState('CONNECTING');
    setMetrics((m) => ({ ...m, totalSessionsStarted: m.totalSessionsStarted + 1 }));
    appendLog('INFO', 'LiveSessionManager', `Starting ${id} with ${providerId}/${modelId}`);
    appendTimeline('OBSERVE', 'Initializing provider configuration and session guard.');

    const t1 = window.setTimeout(() => {
      setSessionState('CONNECTED');
      appendLog('INFO', 'LiveSessionManager', `Connected state reached for ${providerId}.`);
      const t2 = window.setTimeout(() => {
        setSessionState('LISTENING');
        appendTranscript(
          'SYSTEM',
          `Phase 1 local simulation ready (${providerId} · ${modelId}). Send a prompt or test the confirmation gate.`
        );
      }, 350);
      timersRef.current.push(t2);
    }, 450);
    timersRef.current.push(t1);
  };

  const togglePause = () => {
    setIsPaused((prev) => {
      const next = !prev;
      setSessionState((curr) => {
        if (next && curr === 'LISTENING') return 'CONNECTED';
        if (!next && curr === 'CONNECTED') return 'LISTENING';
        return curr;
      });
      appendLog('INFO', 'LiveSessionManager', next ? 'Session paused.' : 'Session resumed.');
      return next;
    });
  };

  const interruptSession = () => {
    clearTimers();
    setSessionState('INTERRUPTED');
    setMetrics((m) => ({ ...m, interruptedCount: m.interruptedCount + 1 }));
    appendLog('INFO', 'LiveSessionManager', 'Session interrupted by user.');
    appendTranscript('SYSTEM', 'Agent turn interrupted. Waiting for redirect.');
    const t = window.setTimeout(() => {
      setSessionState((curr) => (curr === 'INTERRUPTED' ? 'LISTENING' : curr));
    }, 900);
    timersRef.current.push(t);
  };

  const stopSession = () => {
    clearTimers();
    const durationMs = sessionStartedAtRef.current
      ? Date.now() - sessionStartedAtRef.current
      : 1000;
    if (sessionIdRef.current) {
      setTasks((prev) => [
        {
          id: sessionIdRef.current!,
          title: currentTask || 'Phase 1 live session check',
          providerId,
          modelId,
          finalState: 'DISCONNECTED' as SessionState,
          createdAtMs: Date.now(),
          durationMs,
        },
        ...prev,
      ].slice(0, 50));
    }
    sessionIdRef.current = null;
    sessionStartedAtRef.current = null;
    setIsPaused(false);
    setSessionState('DISCONNECTED');
    appendLog('INFO', 'LiveSessionManager', 'Session stopped and resources released.');
  };

  const handleSendPrompt = (text: string) => {
    if (sessionState === 'DISCONNECTED' || sessionState === 'ERROR') {
      connectSession();
    }
    setCurrentTask(text);
    appendTranscript('USER', text);
    setSessionState('PROCESSING');
    appendTimeline('OBSERVE', `Received user request: "${text}"`);
    appendTimeline('INTERPRET', isScreenSharing ? 'Sampled screen frame context attached.' : 'No screen share active; text-only context.');

    const t1 = window.setTimeout(() => {
      setSessionState('RESPONDING');
      const provider = PROVIDER_REGISTRY.find((p) => p.providerId === providerId);
      const reply = `Plan drafted using ${provider?.displayName ?? providerId} (Phase 1 mock loop). No autonomous UI action was executed.`;
      appendTranscript('AGENT', reply);
      appendTimeline('PLAN', 'Drafted read-only guidance step; no sensitive action executed automatically.');
      appendAudit('PLAN', 'DescribeScreen', 'LOW', 'ALLOWED', 'Read-only observation permitted without confirmation.');

      const t2 = window.setTimeout(() => {
        setSessionState((curr) => (curr === 'RESPONDING' ? (isPaused ? 'CONNECTED' : 'LISTENING') : curr));
      }, 600);
      timersRef.current.push(t2);
    }, 550);
    timersRef.current.push(t1);
  };

  const handleRequestSensitiveAction = () => {
    const check = validateAction('SensitiveOperation');
    appendTimeline('REQUEST_ACTION', check.reason);
    setSessionState('EXECUTING');
    setPendingConfirm({
      summary: 'Simulated sensitive UI operation (mock tap on Submit)',
      rationale: 'Phase 1 blocks irreversible or sensitive actions until you confirm explicitly.',
    });
  };

  const handleConfirmAction = (approved: boolean) => {
    setPendingConfirm(null);
    if (approved) {
      appendTimeline('EXECUTE', 'Mock action executed after explicit user confirmation.');
      appendTimeline('VERIFY', 'Audit record saved locally.');
      appendAudit(
        'EXECUTE',
        'SensitiveOperation',
        'IRREVERSIBLE',
        'EXECUTED_MOCK',
        'Approved by user in confirmation dialog (mock execution).'
      );
      appendLog('INFO', 'MockActionExecutor', 'User-confirmed mock action completed.');
    } else {
      appendTimeline('VERIFY', 'Sensitive action cancelled by user.');
      appendAudit(
        'VERIFY',
        'SensitiveOperation',
        'IRREVERSIBLE',
        'CANCELLED',
        'Denied by user in confirmation dialog.'
      );
      appendLog('INFO', 'MockActionExecutor', 'Sensitive action cancelled by user.');
    }
    setSessionState(isPaused ? 'CONNECTED' : 'LISTENING');
  };

  const handleDownloadZip = async () => {
    setDownloading(true);
    try {
      const count = await downloadAndroidProjectZip();
      appendLog('INFO', 'ProjectExport', `Exported ${count} files to androidive-phase1.zip`);
    } catch {
      appendLog('ERROR', 'ProjectExport', 'Failed to generate ZIP archive.');
    } finally {
      setDownloading(false);
    }
  };

  const t = STRINGS[lang];

  const navItems: { id: RouteId; label: string }[] = [
    { id: 'overview', label: t.nav.overview },
    { id: 'live', label: t.nav.live },
    { id: 'history', label: t.nav.history },
    { id: 'settings', label: t.nav.settings },
    { id: 'project', label: t.nav.project },
  ];

  return (
    <div className="min-h-screen flex flex-col bg-[#F7F8FA] text-slate-900">
      {/* 3-zone Top Bar Contract */}
      <header className="sticky top-0 z-40 bg-white border-b border-slate-200">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 h-16 flex items-center justify-between gap-8">
          {/* Zone 1: Single-line brand mark */}
          <button
            type="button"
            onClick={() => setRoute('overview')}
            className="text-lg font-bold tracking-tight text-slate-900 whitespace-nowrap shrink-0 cursor-pointer"
          >
            {t.brand}
          </button>

          {/* Zone 2: 5 concise single-line nav links */}
          <nav className="hidden md:flex items-center gap-6 text-sm font-medium">
            {navItems.map((item) => {
              const active = route === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => setRoute(item.id)}
                  className={`py-1 whitespace-nowrap shrink-0 transition-colors cursor-pointer border-b-2 ${
                    active
                      ? 'text-slate-900 border-[#0F766E]'
                      : 'text-slate-600 border-transparent hover:text-slate-900'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </nav>

          {/* Zone 3: 1 primary action */}
          <div className="flex items-center shrink-0">
            <button
              type="button"
              onClick={handleDownloadZip}
              disabled={downloading}
              className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-slate-900 hover:bg-slate-800 disabled:opacity-60 text-white text-xs font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Download className="w-3.5 h-3.5" />
              <span>{downloading ? t.downloading : t.downloadZip}</span>
            </button>
          </div>
        </div>

        {/* Mobile navigation row */}
        <nav className="md:hidden flex items-center gap-4 px-4 pb-2.5 overflow-x-auto text-xs font-medium border-t border-slate-100 pt-2">
          {navItems.map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={() => setRoute(item.id)}
              className={`whitespace-nowrap shrink-0 pb-1 border-b-2 cursor-pointer ${
                route === item.id
                  ? 'text-slate-900 border-[#0F766E]'
                  : 'text-slate-600 border-transparent'
              }`}
            >
              {item.label}
            </button>
          ))}
        </nav>
      </header>

      {/* Main viewport */}
      <main className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 py-8 sm:py-10">
        {route === 'overview' && (
          <OverviewView
            t={t}
            sessionState={sessionState}
            isScreenSharing={isScreenSharing}
            providerId={providerId}
            modelId={modelId}
            tasks={tasks}
            onStartLive={() => {
              setRoute('live');
              if (sessionState === 'DISCONNECTED') connectSession();
            }}
            onStartVoice={() => {
              setAutoStartMic(true);
              setRoute('live');
              if (sessionState === 'DISCONNECTED') connectSession();
            }}
            onOpenSettings={() => setRoute('settings')}
            onOpenProject={() => setRoute('project')}
            onClearHistory={() => setTasks([])}
          />
        )}

        {route === 'live' && (
          <LiveSessionView
            t={t}
            sessionState={sessionState}
            isPaused={isPaused}
            providerId={providerId}
            modelId={modelId}
            isScreenSharing={isScreenSharing}
            setIsScreenSharing={setIsScreenSharing}
            transcript={transcript}
            timeline={timeline}
            currentTask={currentTask}
            onConnect={connectSession}
            onTogglePause={togglePause}
            onInterrupt={interruptSession}
            onStop={stopSession}
            onSendPrompt={handleSendPrompt}
            onRequestSensitiveAction={handleRequestSensitiveAction}
            pendingConfirm={pendingConfirm}
            onConfirmAction={handleConfirmAction}
            autoStartMic={autoStartMic}
            onConsumeAutoStartMic={() => setAutoStartMic(false)}
          />
        )}

        {route === 'history' && (
          <HistoryView
            t={t}
            tasks={tasks}
            auditEvents={auditEvents}
            onClearAll={() => {
              setTasks([]);
              setAuditEvents([]);
            }}
          />
        )}

        {route === 'settings' && (
          <SettingsView
            t={t}
            lang={lang}
            onChangeLang={setLang}
            providerId={providerId}
            modelId={modelId}
            onSelectProvider={(pId, mId) => {
              setProviderId(pId);
              setModelId(mId);
              appendLog('INFO', 'Settings', `Selected provider ${pId} / ${mId}`);
            }}
            apiKeys={apiKeys}
            customEndpoints={customEndpoints}
            onSaveKey={(pId, rawKey) => {
              setApiKeys((prev) => ({ ...prev, [pId]: rawKey }));
              appendLog('INFO', 'CredentialStore', `Updated local key for ${pId}: ${rawKey}`);
            }}
            onDeleteKey={(pId) => {
              setApiKeys((prev) => {
                const copy = { ...prev };
                delete copy[pId];
                return copy;
              });
              appendLog('INFO', 'CredentialStore', `Deleted local key for ${pId}`);
            }}
            onSaveEndpoint={(pId, ep) => {
              setCustomEndpoints((prev) => ({ ...prev, [pId]: ep }));
              appendLog('INFO', 'Settings', `Updated custom endpoint for ${pId}`);
            }}
            onLogInfo={(tag, msg) => appendLog('INFO', tag, msg)}
            onLogError={(tag, msg) => appendLog('ERROR', tag, msg)}
          />
        )}

        {route === 'project' && (
          <ProjectExplorerView
            t={t}
            logs={logs}
            metrics={metrics}
            onClearLogs={() => setLogs([])}
          />
        )}
      </main>

      {/* Quiet minimal footer */}
      <footer className="border-t border-slate-200 bg-white">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 py-4 flex flex-wrap items-center justify-between gap-4 text-xs text-slate-500">
          <span>Androidive · Open-source MIT license</span>
          <span>Phase 1 foundation · Direct keys encrypted via Android Keystore on device</span>
        </div>
      </footer>
    </div>
  );
}
