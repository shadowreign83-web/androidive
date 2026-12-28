import { useMemo, useState } from 'react';
import { Check, Copy, Search, Play } from 'lucide-react';
import {
  ANDROID_PROJECT_FILES,
  LifecycleMetrics,
  LogEntry,
  ParityTestResult,
  runParityChecks,
} from '../lib/androidiveCore';
import { Translations } from '../lib/i18n';

interface ProjectExplorerViewProps {
  t: Translations;
  logs: LogEntry[];
  metrics: LifecycleMetrics;
  onClearLogs: () => void;
}

const ANDROID_TEST_REPORT = [
  { name: 'SecretRedactorTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'ProviderCapabilityRegistryTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'ActionValidatorTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'LiveSessionManagerTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'OverlayControllerTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'AudioLifecycleTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'FramePipelineTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'ModeAndTakeoverTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'SessionRecoveryTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'ReliabilityAndPermissionsTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'DatabaseAndDiagnosticsTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'MultiProviderAndTokenTest.kt', status: 'NOT RUN', reason: 'No JDK or Gradle in browser container' },
  { name: 'AndroidiveUiTest.kt', status: 'NOT RUN', reason: 'Requires Android SDK + emulator/device' },
  { name: 'AndroidiveDatabaseMigrationTest.kt', status: 'NOT RUN', reason: 'Requires Android SDK + KSP-exported 1.json schema' },
  { name: 'MediaProjection revocation instrumented test', status: 'UNIMPLEMENTED', reason: 'Requires physical device/emulator' },
  { name: 'WindowManager overlay permission test', status: 'UNIMPLEMENTED', reason: 'Requires device with SYSTEM_ALERT_WINDOW grant' },
];

export function ProjectExplorerView({
  t,
  logs,
  metrics,
  onClearLogs,
}: ProjectExplorerViewProps) {
  const [tab, setTab] = useState<'files' | 'diagnostics'>('files');
  const [query, setQuery] = useState('');
  const [selectedPath, setSelectedPath] = useState<string>(
    ANDROID_PROJECT_FILES.find((f) => f.path.endsWith('LiveSessionManager.kt'))?.path ??
      ANDROID_PROJECT_FILES[0].path
  );
  const [copied, setCopied] = useState(false);
  const [parityResults, setParityResults] = useState<ParityTestResult[] | null>(null);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return ANDROID_PROJECT_FILES;
    return ANDROID_PROJECT_FILES.filter((f) => f.path.toLowerCase().includes(q));
  }, [query]);

  const activeFile =
    ANDROID_PROJECT_FILES.find((f) => f.path === selectedPath) ?? ANDROID_PROJECT_FILES[0];

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(activeFile.content);
      setCopied(true);
      setTimeout(() => setCopied(false), 1500);
    } catch {
      setCopied(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="space-y-1">
        <h1 className="text-2xl font-semibold text-slate-900">{t.project.title}</h1>
        <p className="text-sm text-slate-600">{t.project.subtitle}</p>
      </div>

      <div className="inline-flex items-center gap-1 p-1 bg-slate-100 rounded-lg">
        <button
          type="button"
          onClick={() => setTab('files')}
          className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors cursor-pointer ${
            tab === 'files' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          {t.project.filesTab} ({ANDROID_PROJECT_FILES.length})
        </button>
        <button
          type="button"
          onClick={() => setTab('diagnostics')}
          className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors cursor-pointer ${
            tab === 'diagnostics' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          {t.project.diagnosticsTab}
        </button>
      </div>

      {tab === 'files' ? (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
          {/* File list */}
          <div className="lg:col-span-4 bg-white border border-slate-200 rounded-xl overflow-hidden flex flex-col max-h-[620px]">
            <div className="p-3 border-b border-slate-100 relative">
              <Search className="w-3.5 h-3.5 text-slate-400 absolute top-1/2 -translate-y-1/2 start-6" />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder={t.project.searchPlaceholder}
                className="w-full ps-8 pe-3 py-1.5 text-xs rounded-md border border-slate-200 focus:border-[#0F766E] focus:outline-none"
              />
            </div>
            <div className="flex-1 overflow-y-auto divide-y divide-slate-100">
              {filtered.map((file) => {
                const isSelected = file.path === activeFile.path;
                const displayName = file.path.split('/').pop() ?? file.path;
                const dirName = file.path.includes('/')
                  ? file.path.slice(0, file.path.lastIndexOf('/'))
                  : 'root';
                return (
                  <button
                    key={file.path}
                    type="button"
                    onClick={() => setSelectedPath(file.path)}
                    className={`w-full text-start px-3.5 py-2.5 transition-colors cursor-pointer ${
                      isSelected ? 'bg-[#F0FDFA] text-[#0F766E]' : 'hover:bg-slate-50 text-slate-800'
                    }`}
                  >
                    <p className="text-xs font-mono font-medium truncate">{displayName}</p>
                    <p className="text-[11px] font-mono text-slate-500 truncate mt-0.5">{dirName}</p>
                  </button>
                );
              })}
            </div>
          </div>

          {/* Code viewer */}
          <div className="lg:col-span-8 bg-white border border-slate-200 rounded-xl overflow-hidden flex flex-col max-h-[620px]">
            <div className="px-4 py-3 border-b border-slate-100 flex items-center justify-between gap-4">
              <div className="min-w-0">
                <p className="font-mono text-xs font-medium text-slate-900 truncate">
                  androidive-android/{activeFile.path}
                </p>
                <p className="text-[11px] text-slate-500 font-mono tabular-nums mt-0.5">
                  {activeFile.bytes} bytes
                </p>
              </div>
              <button
                type="button"
                onClick={handleCopy}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md border border-slate-200 hover:bg-slate-50 text-xs font-medium text-slate-800 whitespace-nowrap shrink-0 cursor-pointer"
              >
                {copied ? <Check className="w-3.5 h-3.5 text-[#0F766E]" /> : <Copy className="w-3.5 h-3.5" />}
                <span>{copied ? t.project.copied : t.project.copyFile}</span>
              </button>
            </div>
            <pre
              dir="ltr"
              className="flex-1 overflow-auto p-4 text-xs font-mono leading-relaxed text-slate-800 bg-slate-50/70"
            >
              <code>
                {activeFile.encoding === 'base64'
                  ? `Binary asset (${activeFile.bytes} bytes). SHA-256 verified official archive included intact inside the downloaded ZIP.`
                  : activeFile.content}
              </code>
            </pre>
          </div>
        </div>
      ) : (
        <div className="space-y-8">
          {/* Lifecycle metrics */}
          <section className="space-y-3">
            <h2 className="text-lg font-semibold text-slate-900">{t.project.metricsHeading}</h2>
            <div className="grid grid-cols-2 lg:grid-cols-4 bg-white border border-slate-200 rounded-xl divide-y lg:divide-y-0 lg:divide-x rtl:lg:divide-x-reverse divide-slate-200">
              <div className="p-4">
                <p className="text-xs text-slate-500">Sessions started</p>
                <p className="text-2xl font-semibold text-slate-900 tabular-nums mt-1">
                  {metrics.totalSessionsStarted}
                </p>
              </div>
              <div className="p-4">
                <p className="text-xs text-slate-500">Reconnects</p>
                <p className="text-2xl font-semibold text-slate-900 tabular-nums mt-1">
                  {metrics.reconnectCount}
                </p>
              </div>
              <div className="p-4">
                <p className="text-xs text-slate-500">Interrupts</p>
                <p className="text-2xl font-semibold text-slate-900 tabular-nums mt-1">
                  {metrics.interruptedCount}
                </p>
              </div>
              <div className="p-4">
                <p className="text-xs text-slate-500">Errors</p>
                <p className="text-2xl font-semibold text-slate-900 tabular-nums mt-1">
                  {metrics.errorCount}
                </p>
              </div>
            </div>
          </section>

          {/* Browser-runnable logic parity checks */}
          <section className="space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-4">
              <h2 className="text-lg font-semibold text-slate-900">
                {t.project.parityTestsHeading}
              </h2>
              <button
                type="button"
                onClick={() => setParityResults(runParityChecks())}
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-[#0F766E] hover:bg-[#115E59] text-white text-xs font-semibold cursor-pointer"
              >
                <Play className="w-3.5 h-3.5" />
                <span>{t.project.runParityTests}</span>
              </button>
            </div>
            {parityResults && (
              <div className="bg-white border border-slate-200 rounded-xl divide-y divide-slate-100">
                {parityResults.map((res) => (
                  <div
                    key={res.name}
                    className="px-4 py-3 flex flex-wrap items-baseline justify-between gap-3"
                  >
                    <div>
                      <p className="text-sm font-medium text-slate-900">{res.name}</p>
                      <p className="font-mono text-xs text-slate-500 mt-0.5">{res.detail}</p>
                    </div>
                    <span
                      className={`font-mono text-xs font-semibold ${
                        res.passed ? 'text-[#0F766E]' : 'text-[#B91C1C]'
                      }`}
                    >
                      {res.passed ? 'PASSED' : 'FAILED'}
                    </span>
                  </div>
                ))}
              </div>
            )}
          </section>

          {/* Honest Android test report */}
          <section className="space-y-3">
            <h2 className="text-lg font-semibold text-slate-900">
              {t.project.androidTestsHeading}
            </h2>
            <div className="bg-white border border-slate-200 rounded-xl overflow-x-auto">
              <table className="w-full text-sm border-collapse">
                <thead>
                  <tr className="border-b border-slate-200 text-xs text-slate-500">
                    <th className="py-3 px-4 text-start font-medium">Suite</th>
                    <th className="py-3 px-4 text-start font-medium">Status</th>
                    <th className="py-3 px-4 text-start font-medium">Reason</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {ANDROID_TEST_REPORT.map((row) => (
                    <tr key={row.name}>
                      <td className="py-3 px-4 font-mono text-xs text-slate-900">{row.name}</td>
                      <td className="py-3 px-4 font-mono text-xs font-medium text-amber-800 whitespace-nowrap">
                        {row.status}
                      </td>
                      <td className="py-3 px-4 text-xs text-slate-600">{row.reason}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>

          {/* Structured log stream */}
          <section className="space-y-3">
            <div className="flex items-center justify-between gap-4">
              <h2 className="text-lg font-semibold text-slate-900">{t.project.logsHeading}</h2>
              {logs.length > 0 && (
                <button
                  type="button"
                  onClick={onClearLogs}
                  className="text-xs font-medium text-slate-500 hover:text-slate-900 cursor-pointer"
                >
                  {t.project.clearLogs}
                </button>
              )}
            </div>
            <div
              dir="ltr"
              className="bg-white border border-slate-200 rounded-xl max-h-72 overflow-y-auto divide-y divide-slate-100 font-mono text-xs"
            >
              {logs.length === 0 ? (
                <p className="p-4 text-slate-500">No log entries yet.</p>
              ) : (
                logs.map((entry) => (
                  <div key={entry.id} className="px-4 py-2 flex items-baseline gap-3">
                    <span className="text-slate-400 tabular-nums shrink-0">
                      {new Date(entry.timestampMs).toLocaleTimeString([], {
                        hour: '2-digit',
                        minute: '2-digit',
                        second: '2-digit',
                      })}
                    </span>
                    <span
                      className={`shrink-0 font-medium ${
                        entry.level === 'ERROR'
                          ? 'text-[#B91C1C]'
                          : entry.level === 'WARN'
                          ? 'text-amber-700'
                          : 'text-[#0F766E]'
                      }`}
                    >
                      {entry.level}
                    </span>
                    <span className="text-slate-500 shrink-0">{entry.tag}</span>
                    <span className="text-slate-800 break-all">{entry.message}</span>
                  </div>
                ))
              )}
            </div>
          </section>
        </div>
      )}
    </div>
  );
}
