import React, { useState } from 'react';
import { Check, ChevronRight, ShieldCheck, X } from 'lucide-react';

interface PermissionItem {
  id: string;
  title: string;
  why: string;
  dependsOn: string;
  howToGrant: string;
  status: 'granted' | 'browser_limited' | 'pending';
}

export const PermissionWizardModal: React.FC<{
  open: boolean;
  onComplete: () => void;
  onClose: () => void;
}> = ({ open, onComplete, onClose }) => {
  const [step, setStep] = useState(0);
  const [items, setItems] = useState<PermissionItem[]>([
    {
      id: 'usage_access',
      title: 'Usage Access (PACKAGE_USAGE_STATS)',
      why: 'Enables historical reconciliation and verification of foreground app sessions via UsageStats & UsageEvents APIs.',
      dependsOn: 'Screen-Time History, App Launch Counts, Reconciliation',
      howToGrant: 'Settings → Apps → Special App Access → Usage Access → Supreme ON → Allow',
      status: 'granted',
    },
    {
      id: 'accessibility',
      title: 'Accessibility Service (Window Focus Only)',
      why: 'Detects real-time foreground window transitions without polling. Collects only package focus changes—never passwords, typed text, or screen content.',
      dependsOn: 'Single-App Foreground Attribution & Screen-Off Pause',
      howToGrant: 'Settings → Accessibility → Downloaded Apps → Supreme ON → Enable Service',
      status: 'granted',
    },
    {
      id: 'overlay',
      title: 'Display Over Other Applications',
      why: 'Permits the Floating Timer (Modes A/B/C/D) and Floating Information Window to stay visible above active apps.',
      dependsOn: 'Floating Timer & Floating Information Window',
      howToGrant: 'Settings → Apps → Special App Access → Display Over Other Apps → Allow',
      status: 'granted',
    },
    {
      id: 'notifications',
      title: 'Post Notifications & Persistent Service',
      why: 'Allows optional threshold alerts (mobile data, high temperature, unusual discharge) and foreground monitoring status.',
      dependsOn: 'Threshold Alerts & Persistent Background Monitoring',
      howToGrant: 'App Info → Notifications → Allow Notifications',
      status: 'granted',
    },
    {
      id: 'background_oem',
      title: 'Background Execution & HyperOS Autostart',
      why: 'Prevents Android Doze or OEM task killers (such as Xiaomi HyperOS) from terminating battery sampling and hourly SQLite aggregation.',
      dependsOn: '1s–60s Battery Sampling, Screen-Off Boundaries, Automatic Recovery',
      howToGrant: 'App Info → Battery Saver → No Restrictions + Enable Autostart',
      status: 'granted',
    },
  ]);

  if (!open) return null;

  const current = items[step];

  const markGranted = (id: string) => {
    setItems((prev) => prev.map((p) => (p.id === id ? { ...p, status: 'granted' } : p)));
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Permission Setup Wizard"
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4"
    >
      <div className="w-full max-w-xl rounded-xl border border-slate-200 dark:border-[#1E293B] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex items-start justify-between gap-4 pb-4 border-b border-slate-200 dark:border-slate-800">
          <div>
            <p className="text-xs font-medium text-cyan-600 dark:text-cyan-400">
              Step {step + 1} of {items.length} · First-Launch Configuration
            </p>
            <h2 className="mt-1 text-lg font-semibold text-slate-900 dark:text-slate-50">
              Permission &amp; Monitoring Setup Wizard
            </h2>
          </div>
          <button
            type="button"
            aria-label="Close setup wizard"
            onClick={onClose}
            className="p-2 rounded-lg text-slate-500 hover:text-slate-900 dark:hover:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="mt-4 flex items-center gap-1.5">
          {items.map((item, idx) => (
            <button
              key={item.id}
              type="button"
              onClick={() => setStep(idx)}
              aria-label={`Select step ${idx + 1}: ${item.title}`}
              className={`h-1.5 flex-1 rounded-full transition-colors ${
                idx === step
                  ? 'bg-cyan-500'
                  : item.status === 'granted'
                  ? 'bg-emerald-500/70'
                  : 'bg-slate-200 dark:bg-slate-800'
              }`}
            />
          ))}
        </div>

        <div className="mt-5 space-y-4">
          <div className="flex items-start justify-between gap-3">
            <div className="flex items-center gap-2.5">
              <ShieldCheck className="w-5 h-5 text-cyan-500 shrink-0" />
              <h3 className="text-base font-semibold text-slate-900 dark:text-slate-100">
                {current.title}
              </h3>
            </div>
            <span className="text-xs font-mono font-medium text-emerald-600 dark:text-emerald-400 whitespace-nowrap">
              {current.status === 'granted' ? 'Ready' : 'Action Required'}
            </span>
          </div>

          <div className="space-y-3 text-sm text-slate-600 dark:text-slate-300 leading-relaxed">
            <div>
              <p className="text-xs font-medium text-slate-400 dark:text-slate-500">Why it is required</p>
              <p className="mt-0.5">{current.why}</p>
            </div>
            <div>
              <p className="text-xs font-medium text-slate-400 dark:text-slate-500">Dependent modules</p>
              <p className="mt-0.5 text-slate-800 dark:text-slate-200">{current.dependsOn}</p>
            </div>
            <div>
              <p className="text-xs font-medium text-slate-400 dark:text-slate-500">How to grant on Android</p>
              <p className="mt-0.5 font-mono text-xs text-slate-700 dark:text-slate-300 bg-slate-100 dark:bg-[#070A0F] rounded-lg px-3 py-2 border border-slate-200 dark:border-slate-800">
                {current.howToGrant}
              </p>
            </div>
          </div>

          <p className="text-xs text-slate-500 dark:text-slate-400">
            Privacy Guarantee: Supreme ON operates 100% offline in local SQLite and never captures typed text, passwords, messages, or screen contents.
          </p>
        </div>

        <div className="mt-6 pt-4 border-t border-slate-200 dark:border-slate-800 flex items-center justify-between gap-3">
          <button
            type="button"
            onClick={() => setStep((s) => Math.max(0, s - 1))}
            disabled={step === 0}
            className="px-4 py-2 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-800 text-slate-700 dark:text-slate-300 disabled:opacity-40 whitespace-nowrap"
          >
            Previous
          </button>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => markGranted(current.id)}
              className="inline-flex items-center gap-1.5 px-3 py-2 text-xs font-medium rounded-lg border border-emerald-500/40 text-emerald-600 dark:text-emerald-400 hover:bg-emerald-500/10 whitespace-nowrap"
            >
              <Check className="w-3.5 h-3.5" />
              Confirm Status
            </button>
            {step < items.length - 1 ? (
              <button
                type="button"
                onClick={() => setStep((s) => s + 1)}
                className="inline-flex items-center gap-1.5 px-4 py-2 text-xs font-medium rounded-lg bg-cyan-600 text-white hover:bg-cyan-500 whitespace-nowrap"
              >
                Next
                <ChevronRight className="w-3.5 h-3.5" />
              </button>
            ) : (
              <button
                type="button"
                onClick={onComplete}
                className="px-4 py-2 text-xs font-medium rounded-lg bg-cyan-600 text-white hover:bg-cyan-500 whitespace-nowrap"
              >
                Finish Setup
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};
