import { useState } from 'react';
import {
  PROVIDER_REGISTRY,
  maskSecret,
  validateEndpoint,
} from '../lib/androidiveCore';
import { Lang, Translations } from '../lib/i18n';

interface SettingsViewProps {
  t: Translations;
  lang: Lang;
  onChangeLang: (lang: Lang) => void;
  providerId: string;
  modelId: string;
  onSelectProvider: (providerId: string, modelId: string) => void;
  apiKeys: Record<string, string>;
  customEndpoints: Record<string, string>;
  onSaveKey: (providerId: string, rawKey: string) => void;
  onDeleteKey: (providerId: string) => void;
  onSaveEndpoint: (providerId: string, endpoint: string) => void;
  onLogInfo: (tag: string, message: string) => void;
  onLogError: (tag: string, message: string) => void;
}

export function SettingsView({
  t,
  lang,
  onChangeLang,
  providerId,
  modelId,
  onSelectProvider,
  apiKeys,
  customEndpoints,
  onSaveKey,
  onDeleteKey,
  onSaveEndpoint,
  onLogInfo,
  onLogError,
}: SettingsViewProps) {
  const [keyDraft, setKeyDraft] = useState('');
  const [endpointDraft, setEndpointDraft] = useState(customEndpoints[providerId] ?? '');
  const [testResult, setTestResult] = useState<{ ok: boolean; text: string } | null>(null);

  const selectedProvider =
    PROVIDER_REGISTRY.find((p) => p.providerId === providerId) ?? PROVIDER_REGISTRY[0];
  const storedKey = apiKeys[providerId] ?? '';

  const handleSave = () => {
    if (keyDraft.trim()) {
      onSaveKey(providerId, keyDraft.trim());
      setKeyDraft('');
      setTestResult({ ok: true, text: `Saved local credential for ${selectedProvider.displayName} (masked).` });
    }
    if (endpointDraft.trim() !== (customEndpoints[providerId] ?? '')) {
      onSaveEndpoint(providerId, endpointDraft.trim());
    }
  };

  const handleDelete = () => {
    onDeleteKey(providerId);
    setTestResult({ ok: true, text: `Deleted local key for ${selectedProvider.displayName}.` });
  };

  const handleTest = () => {
    const activeKey = keyDraft.trim() || storedKey;
    const ep = endpointDraft.trim() || customEndpoints[providerId] || selectedProvider.defaultEndpoint;

    if (!activeKey && selectedProvider.providerId !== 'openai-custom') {
      const msg = `${selectedProvider.displayName} requires an API key or short-lived session token.`;
      setTestResult({ ok: false, text: msg });
      onLogError('ConnectivityCheck', msg);
      return;
    }

    if (selectedProvider.requiresCustomEndpoint || endpointDraft.trim()) {
      const requireWss = selectedProvider.providerId !== 'openai-custom';
      if (!validateEndpoint(ep, requireWss)) {
        const msg = requireWss
          ? 'Custom realtime endpoint must start with wss://'
          : 'Custom OpenAI-compatible endpoint must start with https://';
        setTestResult({ ok: false, text: msg });
        onLogError('ConnectivityCheck', msg);
        return;
      }
    }

    const msg =
      selectedProvider.providerId === 'gemini-live'
        ? `Configuration validated for ${modelId}. Live WebSocket handshake runs on Android via GeminiLiveProvider.`
        : `Configuration validated for ${selectedProvider.displayName}. Full transport implementation is scheduled for Phase 2.`;
    setTestResult({ ok: true, text: msg });
    onLogInfo('ConnectivityCheck', msg);
  };

  const handleProviderPick = (nextId: string) => {
    const next = PROVIDER_REGISTRY.find((p) => p.providerId === nextId);
    if (!next) return;
    onSelectProvider(next.providerId, next.models[0].modelId);
    setEndpointDraft(customEndpoints[next.providerId] ?? '');
    setTestResult(null);
  };

  return (
    <div className="space-y-10 max-w-4xl">
      <div className="space-y-1">
        <h1 className="text-2xl font-semibold text-slate-900">{t.settings.title}</h1>
        <p className="text-sm text-slate-600">{t.settings.subtitle}</p>
      </div>

      {/* Providers */}
      <section className="space-y-4">
        <h2 className="text-lg font-semibold text-slate-900">{t.settings.providersHeading}</h2>
        <div className="bg-white border border-slate-200 rounded-xl divide-y divide-slate-100">
          {PROVIDER_REGISTRY.map((p) => {
            const active = p.providerId === providerId;
            return (
              <div
                key={p.providerId}
                className="p-5 flex flex-wrap items-center justify-between gap-4"
              >
                <div className="space-y-1 min-w-0 flex-1">
                  <div className="flex items-center gap-2 text-sm">
                    <span className="font-semibold text-slate-900">{p.displayName}</span>
                    <span className="text-slate-300" aria-hidden="true">·</span>
                    <span className="text-xs text-slate-500">{p.phaseStatus}</span>
                  </div>
                  <p className="text-xs text-slate-600">{p.models[0].notes}</p>
                </div>
                <button
                  type="button"
                  onClick={() => handleProviderPick(p.providerId)}
                  className={
                    active
                      ? 'px-4 py-2 rounded-lg bg-[#0F766E] text-white text-xs font-semibold whitespace-nowrap cursor-pointer'
                      : 'px-4 py-2 rounded-lg bg-white hover:bg-slate-50 border border-slate-200 text-slate-800 text-xs font-medium whitespace-nowrap cursor-pointer'
                  }
                >
                  {active ? t.settings.selected : t.settings.useProvider}
                </button>
              </div>
            );
          })}
        </div>
      </section>

      {/* Capability matrix */}
      <section className="space-y-3">
        <h2 className="text-lg font-semibold text-slate-900">{t.settings.capabilitiesHeading}</h2>
        <div className="bg-white border border-slate-200 rounded-xl overflow-x-auto">
          <table className="w-full text-sm text-start border-collapse">
            <thead>
              <tr className="border-b border-slate-200 text-xs text-slate-500">
                <th className="py-3 px-4 text-start font-medium">Model</th>
                <th className="py-3 px-3 text-start font-medium">Audio I/O</th>
                <th className="py-3 px-3 text-start font-medium">Screen input</th>
                <th className="py-3 px-3 text-start font-medium">Interrupt</th>
                <th className="py-3 px-3 text-start font-medium">Short tokens</th>
                <th className="py-3 px-4 text-end font-medium">Max FPS</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {PROVIDER_REGISTRY.flatMap((p) =>
                p.models.map((m) => (
                  <tr key={m.modelId} className="hover:bg-slate-50">
                    <td className="py-3 px-4">
                      <p className="font-medium text-slate-900">{m.displayName}</p>
                      <p className="font-mono text-xs text-slate-500">{m.modelId}</p>
                    </td>
                    <td className="py-3 px-3 text-slate-700">
                      {m.supportsAudioInput && m.supportsAudioOutput ? 'Yes' : 'No'}
                    </td>
                    <td className="py-3 px-3 font-mono text-xs text-slate-700">
                      {m.videoInputMode}
                    </td>
                    <td className="py-3 px-3 text-slate-700">
                      {m.supportsInterruption ? 'Yes' : 'No'}
                    </td>
                    <td className="py-3 px-3 text-slate-700">
                      {m.supportsShortLivedTokens ? 'Yes' : 'No'}
                    </td>
                    <td className="py-3 px-4 text-end font-mono tabular-nums text-slate-700">
                      {m.maxRecommendedFps.toFixed(1)}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </section>

      {/* API Key management */}
      <section className="space-y-4 bg-white border border-slate-200 rounded-xl p-6">
        <div className="space-y-1">
          <h2 className="text-lg font-semibold text-slate-900">{t.settings.apiKeyHeading}</h2>
          <p className="text-xs text-slate-600 leading-relaxed">{t.settings.apiKeyDisclosure}</p>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <label className="space-y-1.5 block">
            <span className="text-xs font-medium text-slate-700">{t.settings.modelLabel}</span>
            <select
              value={modelId}
              onChange={(e) => onSelectProvider(providerId, e.target.value)}
              className="w-full px-3 py-2 text-sm rounded-lg border border-slate-200 bg-white"
            >
              {selectedProvider.models.map((m) => (
                <option key={m.modelId} value={m.modelId}>
                  {m.displayName} ({m.modelId})
                </option>
              ))}
            </select>
          </label>

          <div className="space-y-1.5">
            <span className="text-xs font-medium text-slate-700">{t.settings.savedKeyLabel}</span>
            <div className="px-3 py-2 text-sm font-mono rounded-lg border border-slate-200 bg-slate-50 text-slate-700">
              {storedKey ? maskSecret(storedKey) : t.settings.noKeySaved}
            </div>
          </div>
        </div>

        <label className="space-y-1.5 block">
          <span className="text-xs font-medium text-slate-700">
            {t.settings.apiKeyLabel} ({selectedProvider.displayName})
          </span>
          <input
            type="password"
            value={keyDraft}
            onChange={(e) => setKeyDraft(e.target.value)}
            placeholder="Paste API key (stored locally, never logged)"
            className="w-full px-3 py-2 text-sm font-mono rounded-lg border border-slate-200"
          />
        </label>

        <label className="space-y-1.5 block">
          <span className="text-xs font-medium text-slate-700">{t.settings.endpointLabel}</span>
          <input
            type="url"
            value={endpointDraft}
            onChange={(e) => setEndpointDraft(e.target.value)}
            placeholder={selectedProvider.defaultEndpoint || 'https://your-gateway.example/v1/chat/completions'}
            className="w-full px-3 py-2 text-sm font-mono rounded-lg border border-slate-200"
          />
        </label>

        <div className="flex flex-wrap items-center gap-2 pt-1">
          <button
            type="button"
            onClick={handleSave}
            className="px-4 py-2 rounded-lg bg-[#0F766E] hover:bg-[#115E59] text-white text-sm font-semibold cursor-pointer"
          >
            {t.settings.save}
          </button>
          <button
            type="button"
            onClick={handleTest}
            className="px-4 py-2 rounded-lg border border-slate-200 bg-white hover:bg-slate-50 text-sm font-medium text-slate-800 cursor-pointer"
          >
            {t.settings.testConnection}
          </button>
          {storedKey && (
            <button
              type="button"
              onClick={handleDelete}
              className="px-4 py-2 rounded-lg border border-slate-200 bg-white hover:bg-slate-50 text-sm font-medium text-[#B91C1C] cursor-pointer"
            >
              {t.settings.deleteKey}
            </button>
          )}
        </div>

        {testResult && (
          <p
            className={`text-xs font-medium ${
              testResult.ok ? 'text-[#0F766E]' : 'text-[#B91C1C]'
            }`}
          >
            {testResult.text}
          </p>
        )}
      </section>

      {/* Language & Direction */}
      <section className="grid grid-cols-1 md:grid-cols-2 gap-6">
        <div className="bg-white border border-slate-200 rounded-xl p-5 space-y-3">
          <h2 className="text-base font-semibold text-slate-900">{t.settings.languageHeading}</h2>
          <div className="inline-flex items-center gap-1 p-1 bg-slate-100 rounded-lg">
            <button
              type="button"
              onClick={() => onChangeLang('en')}
              className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors cursor-pointer ${
                lang === 'en' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              English (LTR)
            </button>
            <button
              type="button"
              onClick={() => onChangeLang('ar')}
              className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors cursor-pointer ${
                lang === 'ar' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              العربية (RTL)
            </button>
          </div>
        </div>

        <div className="bg-white border border-slate-200 rounded-xl p-5 space-y-2">
          <h2 className="text-base font-semibold text-slate-900">{t.settings.privacyHeading}</h2>
          <ul className="text-xs text-slate-600 space-y-1.5">
            <li>android:allowBackup=&quot;false&quot; prevents cloud extraction of local preferences.</li>
            <li>android:usesCleartextTraffic=&quot;false&quot; enforces TLS (https:// and wss://).</li>
            <li>AccessibilityService is optional and disabled by default in Phase 1.</li>
            <li>No HTTP bodies, headers, or API keys are written to StructuredLogger.</li>
          </ul>
        </div>
      </section>

      <section className="bg-white border border-slate-200 rounded-xl p-5 space-y-2">
        <h2 className="text-base font-semibold text-slate-900">{t.settings.permissionsHeading}</h2>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs text-slate-700 pt-1">
          <div>
            <span className="font-mono font-medium">FOREGROUND_SERVICE_MEDIA_PROJECTION</span> — Explicit system prompt per capture session.
          </div>
          <div>
            <span className="font-mono font-medium">RECORD_AUDIO</span> — Required only when user enables voice interaction.
          </div>
          <div>
            <span className="font-mono font-medium">POST_NOTIFICATIONS</span> — Ongoing notification with instant Stop action.
          </div>
          <div>
            <span className="font-mono font-medium">SYSTEM_ALERT_WINDOW</span> — Click-through floating cursor, annotations, and Takeover HUD.
          </div>
          <div>
            <span className="font-mono font-medium">BIND_ACCESSIBILITY_SERVICE</span> — Opt-in gesture dispatch, password-safe node bounds, and takeover detection.
          </div>
        </div>
      </section>
    </div>
  );
}
