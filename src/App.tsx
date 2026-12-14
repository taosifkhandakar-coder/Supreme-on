import React, { useCallback, useEffect, useState } from 'react';
import {
  BatteryCharging,
  Clock,
  Home,
  RefreshCw,
  Settings,
  Usb,
  Wifi,
} from 'lucide-react';
import { HomeView, type OverviewData } from './components/HomeView';
import { UsageView } from './components/UsageView';
import { BatteryView } from './components/BatteryView';
import { NetworkView } from './components/NetworkView';
import { DevicesView } from './components/DevicesView';
import { SettingsView } from './components/SettingsView';
import { FloatingOverlays } from './components/FloatingOverlays';
import { PermissionWizardModal } from './components/PermissionWizardModal';
import { triggerBrowserDownload } from './utils/formatters';
import type { AppSettings } from './core/types';

type Destination = 'home' | 'usage' | 'battery' | 'network' | 'devices' | 'settings';

const NAV_ITEMS: Array<{ id: Destination; label: string; icon: React.ReactNode }> = [
  { id: 'home', label: 'Home', icon: <Home className="w-4 h-4" /> },
  { id: 'usage', label: 'Usage', icon: <Clock className="w-4 h-4" /> },
  { id: 'battery', label: 'Battery', icon: <BatteryCharging className="w-4 h-4" /> },
  { id: 'network', label: 'Network', icon: <Wifi className="w-4 h-4" /> },
  { id: 'devices', label: 'Devices', icon: <Usb className="w-4 h-4" /> },
  { id: 'settings', label: 'Settings', icon: <Settings className="w-4 h-4" /> },
];

export default function App() {
  const [activeTab, setActiveTab] = useState<Destination>('home');
  const [selectedAppPkg, setSelectedAppPkg] = useState<string | null>(null);
  const [overview, setOverview] = useState<OverviewData | null>(null);
  const [storage, setStorage] = useState<Record<string, unknown> | null>(null);
  const [refreshToken, setRefreshToken] = useState(0);
  const [refreshing, setRefreshing] = useState(false);
  const [wizardOpen, setWizardOpen] = useState(false);

  const loadOverview = useCallback(async () => {
    setRefreshing(true);
    try {
      const res = await fetch('/api/overview');
      if (res.ok) {
        const json = await res.json();
        setOverview(json);
        setStorage(json.storage);
        // Sync theme class on <html>
        const theme = json.settings?.theme === 'light' ? 'light' : 'dark';
        if (theme === 'dark') {
          document.documentElement.classList.add('dark');
        } else {
          document.documentElement.classList.remove('dark');
        }
        try {
          localStorage.setItem('supremeon_theme', theme);
        } catch {
          // ignore storage restrictions
        }
      }
    } finally {
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    loadOverview();
  }, [loadOverview, refreshToken]);

  // Automatic UI refresh when enabled (never creates samples or alters stored history)
  useEffect(() => {
    if (!overview?.settings.autoUiRefresh) return;
    const intervalMs = Math.max(5, overview.settings.uiRefreshIntervalSec) * 1000;
    const id = window.setInterval(() => {
      setRefreshToken((t) => t + 1);
    }, intervalMs);
    return () => window.clearInterval(id);
  }, [overview?.settings.autoUiRefresh, overview?.settings.uiRefreshIntervalSec]);

  const handleManualRefresh = () => {
    setRefreshToken((t) => t + 1);
  };

  const handleUpdateSettings = async (patch: Partial<AppSettings>) => {
    const res = await fetch('/api/settings', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(patch),
    });
    if (res.ok) {
      const json = await res.json();
      setOverview((prev) =>
        prev
          ? {
              ...prev,
              settings: json.settings ?? prev.settings,
              health: json.health ?? prev.health,
            }
          : prev,
      );
      const theme = json.settings?.theme === 'light' ? 'light' : 'dark';
      if (theme === 'dark') {
        document.documentElement.classList.add('dark');
      } else {
        document.documentElement.classList.remove('dark');
      }
      setRefreshToken((t) => t + 1);
    }
  };

  const handleOpenAppDetail = (pkg: string) => {
    setSelectedAppPkg(pkg);
    setActiveTab('usage');
  };

  const activeNavLabel = NAV_ITEMS.find((n) => n.id === activeTab)?.label ?? 'Home';

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900 dark:bg-[#070A0F] dark:text-slate-100 pb-24">
      {/* 3-Zone Top Header */}
      <header className="sticky top-0 z-30 border-b border-slate-200 dark:border-[#1B2433] bg-slate-50/90 dark:bg-[#070A0F]/90 backdrop-blur-md">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 h-14 flex items-center justify-between gap-8">
          <a
            href="#home"
            onClick={(e) => {
              e.preventDefault();
              setActiveTab('home');
            }}
            className="font-display text-lg font-bold tracking-tight text-slate-900 dark:text-slate-50 whitespace-nowrap shrink-0"
          >
            Supreme ON
          </a>

          <div className="hidden sm:flex items-center gap-2 text-xs text-slate-500 dark:text-slate-400 whitespace-nowrap truncate">
            <span>{activeNavLabel}</span>
            <span aria-hidden="true">·</span>
            <span className="font-mono tabular-nums">{overview?.todayDate ?? 'Local Sync'}</span>
            {overview && (
              <>
                <span aria-hidden="true">·</span>
                <span className="font-mono tabular-nums">
                  {overview.liveBattery.pct.toFixed(0)}% ({overview.liveBattery.isCharging ? 'Charging' : 'On Battery'})
                </span>
              </>
            )}
          </div>

          <button
            type="button"
            onClick={() =>
              triggerBrowserDownload('/api/export/csv?type=daily_summary', 'supremeon-daily-summary.csv')
            }
            className="px-4 py-2 text-xs font-medium rounded-lg bg-cyan-600 text-white hover:bg-cyan-500 transition-colors whitespace-nowrap shrink-0"
          >
            Export CSV
          </button>
        </div>
      </header>

      {/* Main Content */}
      <main className="max-w-7xl mx-auto px-4 sm:px-6 py-6">
        {!overview ? (
          <div className="py-20 text-center text-sm text-slate-500 dark:text-slate-400">
            Initializing local SQLite telemetry engine...
          </div>
        ) : (
          <>
            {activeTab === 'home' && (
              <HomeView
                data={overview}
                onNavigateUsage={() => setActiveTab('usage')}
                onSelectApp={handleOpenAppDetail}
                onRefresh={handleManualRefresh}
              />
            )}
            {activeTab === 'usage' && (
              <UsageView
                selectedAppPkg={selectedAppPkg}
                onSelectApp={setSelectedAppPkg}
                includeSystemDefault={overview.settings.includeSystemApps}
                refreshToken={refreshToken}
              />
            )}
            {activeTab === 'battery' && (
              <BatteryView
                settings={overview.settings}
                onUpdateSettings={handleUpdateSettings}
                refreshToken={refreshToken}
              />
            )}
            {activeTab === 'network' && (
              <NetworkView
                settings={overview.settings}
                onUpdateSettings={handleUpdateSettings}
                refreshToken={refreshToken}
              />
            )}
            {activeTab === 'devices' && <DevicesView refreshToken={refreshToken} />}
            {activeTab === 'settings' && storage && (
              <SettingsView
                settings={overview.settings}
                storage={storage as never}
                onUpdateSettings={handleUpdateSettings}
                onOpenWizard={() => setWizardOpen(true)}
                onRefresh={handleManualRefresh}
              />
            )}
          </>
        )}
      </main>

      {/* Floating Overlays (Timer Modes A/B/C/D + Info Window) */}
      {overview && (
        <FloatingOverlays
          settings={overview.settings}
          liveBattery={overview.liveBattery}
          todayActivity={overview.todayActivity}
          topApp={overview.topApps[0] ?? null}
          currentSession={overview.currentSession}
          allAppAvgPowerW={overview.predictions.allAppAvgPowerW}
          onUpdateSettings={handleUpdateSettings}
        />
      )}

      {/* Permission Setup Wizard Modal */}
      <PermissionWizardModal
        open={wizardOpen}
        onComplete={async () => {
          await handleUpdateSettings({ wizardCompleted: true });
          setWizardOpen(false);
        }}
        onClose={() => setWizardOpen(false)}
      />

      {/* Global Floating Bottom Navigation Bar (6 Destinations) */}
      <nav
        aria-label="Primary Navigation"
        className="fixed bottom-3 left-1/2 -translate-x-1/2 z-30 flex items-center gap-0.5 sm:gap-1 px-2 py-1.5 rounded-2xl border border-slate-200 dark:border-[#243044] bg-white/95 dark:bg-[#0E141E]/95 backdrop-blur-md shadow-xl max-w-[calc(100vw-5.5rem)] overflow-x-auto"
      >
        {NAV_ITEMS.map((item) => {
          const active = activeTab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => {
                setActiveTab(item.id);
                if (item.id !== 'usage') setSelectedAppPkg(null);
              }}
              aria-current={active ? 'page' : undefined}
              className={`flex items-center gap-1.5 px-2.5 sm:px-3.5 py-2 rounded-xl text-xs font-medium transition-colors whitespace-nowrap shrink-0 ${
                active
                  ? 'bg-cyan-600 text-white'
                  : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800/70'
              }`}
            >
              {item.icon}
              <span className="hidden sm:inline">{item.label}</span>
            </button>
          );
        })}
      </nav>

      {/* Compact Global Floating Refresh Button at Right Corner (Part 13 §53) */}
      <button
        type="button"
        aria-label="Manual refresh telemetry"
        title="Refresh visible metrics"
        onClick={handleManualRefresh}
        className="fixed bottom-3 right-3 sm:right-5 z-30 w-11 h-11 rounded-full border border-slate-200 dark:border-[#243044] bg-white/95 dark:bg-[#0E141E]/95 backdrop-blur-md shadow-xl flex items-center justify-center text-slate-700 dark:text-cyan-400 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
      >
        <RefreshCw className={`w-4 h-4 ${refreshing ? 'animate-spin' : ''}`} />
      </button>
    </div>
  );
}
