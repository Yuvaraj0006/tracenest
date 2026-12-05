import { useCallback, useEffect, useState } from 'react';
import { Outlet } from 'react-router-dom';
import Sidebar from './Sidebar';
import Navbar from './Navbar';
import { useBackendHealth } from '../../hooks/useBackendHealth';
import {
  PREFS_CHANGED_EVENT,
  loadPreferences,
  savePreferences,
} from '../../utils/preferences';

export default function AppLayout() {
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [preferences, setPreferences] = useState(() => loadPreferences());

  useEffect(() => {
    const syncPrefs = (event) => {
      if (event?.detail) {
        setPreferences(event.detail);
      } else {
        setPreferences(loadPreferences());
      }
    };
    window.addEventListener(PREFS_CHANGED_EVENT, syncPrefs);
    window.addEventListener('storage', syncPrefs);
    return () => {
      window.removeEventListener(PREFS_CHANGED_EVENT, syncPrefs);
      window.removeEventListener('storage', syncPrefs);
    };
  }, []);

  const healthPollMs = preferences.autoRefresh ? preferences.healthPollingSec * 1000 : 0;
  const alertPollMs = preferences.autoRefresh ? preferences.alertPollingSec * 1000 : 0;
  const { status, anomalyCount, unreadNotifications, refresh } = useBackendHealth(
    healthPollMs,
    alertPollMs,
  );

  const handleToggleTheme = useCallback(() => {
    const nextTheme = preferences.theme === 'light' ? 'dark' : 'light';
    savePreferences({ ...preferences, theme: nextTheme });
  }, [preferences]);

  return (
    <div className="app-shell">
      <Sidebar isOpen={sidebarOpen} onClose={() => setSidebarOpen(false)} />
      <div className="app-main">
        <Navbar
          onMenuToggle={() => setSidebarOpen((prev) => !prev)}
          backendStatus={status}
          anomalyCount={anomalyCount}
          unreadNotifications={unreadNotifications}
          theme={preferences.theme}
          onToggleTheme={handleToggleTheme}
        />
        <main className="app-content">
          <Outlet context={{ backendStatus: status, refreshHealth: refresh, preferences }} />
        </main>
      </div>
    </div>
  );
}
