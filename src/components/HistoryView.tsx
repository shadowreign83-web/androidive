import { useState } from 'react';
import { AuditEvent, TaskRecord } from '../lib/androidiveCore';
import { Translations } from '../lib/i18n';

interface HistoryViewProps {
  t: Translations;
  tasks: TaskRecord[];
  auditEvents: AuditEvent[];
  onClearAll: () => void;
}

export function HistoryView({ t, tasks, auditEvents, onClearAll }: HistoryViewProps) {
  const [tab, setTab] = useState<'tasks' | 'audit'>('tasks');

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="space-y-1">
          <h1 className="text-2xl font-semibold text-slate-900">{t.history.title}</h1>
          <p className="text-sm text-slate-600">{t.history.subtitle}</p>
        </div>

        {(tasks.length > 0 || auditEvents.length > 0) && (
          <button
            type="button"
            onClick={onClearAll}
            className="px-3.5 py-2 rounded-lg border border-slate-200 bg-white hover:bg-slate-50 text-xs font-medium text-slate-700 cursor-pointer"
          >
            {t.history.clearAll}
          </button>
        )}
      </div>

      <div className="inline-flex items-center gap-1 p-1 bg-slate-100 rounded-lg">
        <button
          type="button"
          onClick={() => setTab('tasks')}
          className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors cursor-pointer ${
            tab === 'tasks' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          {t.history.tasksTab} ({tasks.length})
        </button>
        <button
          type="button"
          onClick={() => setTab('audit')}
          className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors cursor-pointer ${
            tab === 'audit' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          {t.history.auditTab} ({auditEvents.length})
        </button>
      </div>

      {tab === 'tasks' ? (
        tasks.length === 0 ? (
          <div className="bg-white border border-slate-200 rounded-xl p-8 text-sm text-slate-600">
            {t.history.emptyTasks}
          </div>
        ) : (
          <div className="bg-white border border-slate-200 rounded-xl overflow-x-auto">
            <table className="w-full text-sm border-collapse">
              <thead>
                <tr className="border-b border-slate-200 text-xs text-slate-500">
                  <th className="py-3 px-4 text-start font-medium">Task</th>
                  <th className="py-3 px-4 text-start font-medium">Provider / Model</th>
                  <th className="py-3 px-4 text-start font-medium">Final state</th>
                  <th className="py-3 px-4 text-end font-medium">Duration</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {tasks.map((task) => (
                  <tr key={task.id}>
                    <td className="py-3 px-4 font-medium text-slate-900">{task.title}</td>
                    <td className="py-3 px-4 font-mono text-xs text-slate-600">
                      {task.providerId} / {task.modelId}
                    </td>
                    <td className="py-3 px-4 font-mono text-xs text-slate-800">
                      {task.finalState}
                    </td>
                    <td className="py-3 px-4 text-end font-mono text-xs tabular-nums text-slate-600">
                      {Math.max(1, Math.round(task.durationMs / 1000))}s
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )
      ) : auditEvents.length === 0 ? (
        <div className="bg-white border border-slate-200 rounded-xl p-8 text-sm text-slate-600">
          {t.history.emptyAudit}
        </div>
      ) : (
        <div className="bg-white border border-slate-200 rounded-xl overflow-x-auto">
          <table className="w-full text-sm border-collapse">
            <thead>
              <tr className="border-b border-slate-200 text-xs text-slate-500">
                <th className="py-3 px-4 text-start font-medium">Stage</th>
                <th className="py-3 px-4 text-start font-medium">Action</th>
                <th className="py-3 px-4 text-start font-medium">Outcome</th>
                <th className="py-3 px-4 text-start font-medium">Detail</th>
                <th className="py-3 px-4 text-end font-medium">Time</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {auditEvents.map((ev) => (
                <tr key={ev.id}>
                  <td className="py-3 px-4 font-mono text-xs text-[#0F766E]">{ev.stage}</td>
                  <td className="py-3 px-4 text-xs font-medium text-slate-900">
                    {ev.actionType}
                  </td>
                  <td className="py-3 px-4 font-mono text-xs text-slate-700">{ev.outcome}</td>
                  <td className="py-3 px-4 text-xs text-slate-600">{ev.detail}</td>
                  <td className="py-3 px-4 text-end font-mono text-xs tabular-nums text-slate-500 whitespace-nowrap">
                    {new Date(ev.timestampMs).toLocaleTimeString([], {
                      hour: '2-digit',
                      minute: '2-digit',
                      second: '2-digit',
                    })}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
