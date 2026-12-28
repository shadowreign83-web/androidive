import { ArrowRight, Mic, Settings, FolderCode } from 'lucide-react';
import {
  ANDROID_PROJECT_FILES,
  PROVIDER_REGISTRY,
  SessionState,
  TaskRecord,
} from '../lib/androidiveCore';
import { Translations } from '../lib/i18n';

interface OverviewViewProps {
  t: Translations;
  sessionState: SessionState;
  isScreenSharing: boolean;
  providerId: string;
  modelId: string;
  tasks: TaskRecord[];
  onStartLive: () => void;
  onStartVoice: () => void;
  onOpenSettings: () => void;
  onOpenProject: () => void;
  onClearHistory: () => void;
}

export function OverviewView({
  t,
  sessionState,
  isScreenSharing,
  providerId,
  modelId,
  tasks,
  onStartLive,
  onStartVoice,
  onOpenSettings,
  onOpenProject,
  onClearHistory,
}: OverviewViewProps) {
  const provider =
    PROVIDER_REGISTRY.find((p) => p.providerId === providerId) ?? PROVIDER_REGISTRY[0];
  const model = provider.models.find((m) => m.modelId === modelId) ?? provider.models[0];

  return (
    <div className="space-y-10">
      {/* Hero section */}
      <section className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-stretch">
        <div className="lg:col-span-7 flex flex-col justify-between gap-8">
          <div className="space-y-4">
            <p className="text-sm font-medium text-[#0F766E]">{t.overview.kicker}</p>
            <h1 className="text-4xl sm:text-5xl font-semibold tracking-tight text-slate-900 leading-[1.12] [text-wrap:balance]">
              {t.overview.headline}
            </h1>
            <p className="text-base text-slate-600 leading-relaxed max-w-[62ch]">
              {t.overview.subtitle}
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <button
              type="button"
              onClick={onStartLive}
              className="inline-flex items-center gap-2 px-5 py-2.5 rounded-lg bg-[#0F766E] hover:bg-[#115E59] text-white text-sm font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              <span>{t.overview.startLive}</span>
              <ArrowRight className="w-4 h-4 rtl:rotate-180" />
            </button>
            <button
              type="button"
              onClick={onStartVoice}
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-white hover:bg-slate-50 border border-slate-200 text-slate-800 text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Mic className="w-4 h-4 text-slate-600" />
              <span>{t.overview.voiceInput}</span>
            </button>
            <button
              type="button"
              onClick={onOpenSettings}
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-white hover:bg-slate-50 border border-slate-200 text-slate-800 text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Settings className="w-4 h-4 text-slate-600" />
              <span>{t.overview.openSettings}</span>
            </button>
          </div>
        </div>

        {/* Clean architectural summary panel */}
        <div className="lg:col-span-5 bg-white border border-slate-200 rounded-xl p-6 flex flex-col justify-between gap-6">
          <div className="space-y-4">
            <div className="flex items-baseline justify-between gap-4 pb-3 border-b border-slate-100">
              <span className="text-sm text-slate-500">{t.overview.connectionStatus}</span>
              <span className="font-mono text-sm font-medium text-slate-900 tabular-nums">
                {sessionState}
              </span>
            </div>
            <div className="flex items-baseline justify-between gap-4 pb-3 border-b border-slate-100">
              <span className="text-sm text-slate-500">{t.overview.screenSharing}</span>
              <span className="text-sm font-medium text-slate-900">
                {isScreenSharing ? t.overview.screenOn : t.overview.screenOff}
              </span>
            </div>
            <div className="flex items-baseline justify-between gap-4 pb-3 border-b border-slate-100">
              <span className="text-sm text-slate-500">{t.overview.currentProvider}</span>
              <span className="text-sm font-medium text-slate-900">{provider.displayName}</span>
            </div>
            <div className="flex items-baseline justify-between gap-4">
              <span className="text-sm text-slate-500">{t.overview.activeModel}</span>
              <span className="font-mono text-xs text-slate-700 truncate max-w-[220px]">
                {model.modelId}
              </span>
            </div>
          </div>

          <div className="pt-4 border-t border-slate-200 space-y-2">
            <p className="text-sm font-semibold text-slate-900">{t.overview.envNoticeTitle}</p>
            <p className="text-xs text-slate-600 leading-relaxed">{t.overview.envNoticeBody}</p>
            <button
              type="button"
              onClick={onOpenProject}
              className="inline-flex items-center gap-1.5 text-xs font-semibold text-[#0F766E] hover:underline pt-1 cursor-pointer"
            >
              <FolderCode className="w-3.5 h-3.5" />
              <span>
                {t.overview.inspectFiles} ({ANDROID_PROJECT_FILES.length})
              </span>
            </button>
          </div>
        </div>
      </section>

      {/* Full-width 4-column architecture summary strip */}
      <section className="grid grid-cols-2 lg:grid-cols-4 border-y border-slate-200 divide-y lg:divide-y-0 lg:divide-x rtl:lg:divide-x-reverse divide-slate-200 bg-white">
        <div className="p-5">
          <p className="text-xs text-slate-500">Generated files</p>
          <p className="text-2xl font-semibold text-slate-900 tabular-nums mt-1">
            {ANDROID_PROJECT_FILES.length}
          </p>
          <p className="text-xs text-slate-500 mt-1">Kotlin · Gradle · XML · Tests</p>
        </div>
        <div className="p-5">
          <p className="text-xs text-slate-500">Session states</p>
          <p className="text-2xl font-semibold text-slate-900 tabular-nums mt-1">9</p>
          <p className="text-xs text-slate-500 mt-1">Strict state machine</p>
        </div>
        <div className="p-5">
          <p className="text-xs text-slate-500">Agent loop stages</p>
          <p className="text-2xl font-semibold text-slate-900 tabular-nums mt-1">6</p>
          <p className="text-xs text-slate-500 mt-1">Observe through verify</p>
        </div>
        <div className="p-5">
          <p className="text-xs text-slate-500">AI providers</p>
          <p className="text-2xl font-semibold text-slate-900 tabular-nums mt-1">
            {PROVIDER_REGISTRY.length}
          </p>
          <p className="text-xs text-slate-500 mt-1">Gemini Live · OpenAI · Custom</p>
        </div>
      </section>

      {/* Recent tasks */}
      <section className="space-y-4">
        <div className="flex items-center justify-between gap-4">
          <h2 className="text-xl font-semibold text-slate-900">{t.overview.recentTasks}</h2>
          {tasks.length > 0 && (
            <button
              type="button"
              onClick={onClearHistory}
              className="text-xs font-medium text-slate-500 hover:text-slate-900 cursor-pointer"
            >
              {t.overview.clearHistory}
            </button>
          )}
        </div>

        {tasks.length === 0 ? (
          <div className="bg-white border border-slate-200 rounded-xl p-8 text-sm text-slate-600">
            {t.overview.noTasks}
          </div>
        ) : (
          <div className="bg-white border border-slate-200 rounded-xl divide-y divide-slate-100">
            {tasks.slice(0, 6).map((task) => (
              <div
                key={task.id}
                className="flex flex-wrap items-center justify-between gap-4 px-5 py-3.5"
              >
                <div className="min-w-0">
                  <p className="text-sm font-medium text-slate-900 truncate">{task.title}</p>
                  <p className="text-xs text-slate-500 mt-0.5 flex items-center gap-2">
                    <span>{task.providerId}</span>
                    <span aria-hidden="true">·</span>
                    <span className="font-mono">{task.modelId}</span>
                    <span aria-hidden="true">·</span>
                    <span className="tabular-nums">{Math.max(1, Math.round(task.durationMs / 1000))}s</span>
                  </p>
                </div>
                <span className="font-mono text-xs text-slate-700 whitespace-nowrap">
                  {task.finalState}
                </span>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  );
}
