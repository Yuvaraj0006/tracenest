import { useCallback, useEffect, useState } from 'react';
import { RefreshCw, RotateCcw, Server, Sliders } from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import StatusBadge from '../components/common/StatusBadge';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import EmptyState from '../components/common/EmptyState';
import { isCanceledError } from '../api/client';
import { healthApi } from '../api/healthApi';
import {
  PREFS_CHANGED_EVENT,
  getDefaultPreferences,
  loadPreferences,
  savePreferences,
} from '../utils/preferences';

export default function SettingsPage() {
  const [actuator, setActuator] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  const [form, setForm] = useState(() => loadPreferences());
  const [fieldErrors, setFieldErrors] = useState({});
  const [savedBanner, setSavedBanner] = useState(false);

  useEffect(() => {
    const onPrefsChanged = (event) => {
      if (event?.detail) {
        setForm(event.detail);
      }
    };
    window.addEventListener(PREFS_CHANGED_EVENT, onPrefsChanged);
    return () => window.removeEventListener(PREFS_CHANGED_EVENT, onPrefsChanged);
  }, []);

  const loadDiagnostics = useCallback(async (signal) => {
    setLoading(true);
    setError(null);
    try {
      const data = await healthApi.getActuatorHealth(signal);
      setActuator(data);
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Unable to retrieve backend Actuator diagnostics.');
      }
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    loadDiagnostics(controller.signal);
    return () => controller.abort();
  }, [loadDiagnostics]);

  const handleSavePrefs = (event) => {
    event.preventDefault();
    const result = savePreferences(form);
    if (!result.valid) {
      setFieldErrors(result.errors);
      setSavedBanner(false);
      return;
    }
    setFieldErrors({});
    setForm(result.normalized);
    setSavedBanner(true);
    setTimeout(() => setSavedBanner(false), 3000);
    loadDiagnostics();
  };

  const handleResetDefaults = () => {
    const defaults = getDefaultPreferences();
    const result = savePreferences(defaults);
    setFieldErrors({});
    setForm(result.normalized);
    setSavedBanner(true);
    setTimeout(() => setSavedBanner(false), 3000);
    loadDiagnostics();
  };

  const componentEntries = Object.entries(actuator?.components || {});

  return (
    <div>
      <PageHeader
        title="Platform Settings & Diagnostics"
        subtitle="Manage non-sensitive dashboard preferences (API endpoint, polling intervals, theme, auto-refresh) and inspect Spring Boot Actuator health."
        actions={
          <button type="button" className="btn btn-secondary" onClick={() => loadDiagnostics()}>
            <RefreshCw size={14} /> Check Connectivity
          </button>
        }
      />

      <div className="two-col-grid">
        <section className="card">
          <div className="card-header">
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <Sliders size={16} color="var(--accent-cyan)" />
              <h3 className="card-title">Dashboard Preferences</h3>
            </div>
          </div>
          <form
            className="card-padded"
            onSubmit={handleSavePrefs}
            noValidate
            style={{ display: 'flex', flexDirection: 'column', gap: 14 }}
          >
            <div className="form-field">
              <label className="form-label" htmlFor="api-base-url-input">
                Backend API Base URL
              </label>
              <input
                id="api-base-url-input"
                type="text"
                className="input mono"
                value={form.apiBaseUrl}
                onChange={(e) => setForm((prev) => ({ ...prev, apiBaseUrl: e.target.value }))}
                placeholder="/api or http://localhost:8080/api"
              />
              {fieldErrors.apiBaseUrl && (
                <span role="alert" style={{ color: 'var(--status-danger)', fontSize: 12 }}>
                  {fieldErrors.apiBaseUrl}
                </span>
              )}
            </div>

            <div className="two-col-grid">
              <div className="form-field">
                <label className="form-label" htmlFor="health-poll-input">
                  Health Polling Interval (seconds, min 5)
                </label>
                <input
                  id="health-poll-input"
                  type="number"
                  min={5}
                  max={3600}
                  className="input mono"
                  value={form.healthPollingSec}
                  onChange={(e) => setForm((prev) => ({ ...prev, healthPollingSec: e.target.value }))}
                />
                {fieldErrors.healthPollingSec && (
                  <span role="alert" style={{ color: 'var(--status-danger)', fontSize: 12 }}>
                    {fieldErrors.healthPollingSec}
                  </span>
                )}
              </div>

              <div className="form-field">
                <label className="form-label" htmlFor="alert-poll-input">
                  Alert Polling Interval (seconds, min 5)
                </label>
                <input
                  id="alert-poll-input"
                  type="number"
                  min={5}
                  max={3600}
                  className="input mono"
                  value={form.alertPollingSec}
                  onChange={(e) => setForm((prev) => ({ ...prev, alertPollingSec: e.target.value }))}
                />
                {fieldErrors.alertPollingSec && (
                  <span role="alert" style={{ color: 'var(--status-danger)', fontSize: 12 }}>
                    {fieldErrors.alertPollingSec}
                  </span>
                )}
              </div>
            </div>

            <div className="two-col-grid">
              <div className="form-field">
                <label className="form-label" htmlFor="theme-select">
                  Appearance Theme
                </label>
                <select
                  id="theme-select"
                  className="select"
                  value={form.theme}
                  onChange={(e) => setForm((prev) => ({ ...prev, theme: e.target.value }))}
                >
                  <option value="dark">Dark Mode (Enterprise Navy)</option>
                  <option value="light">Light Mode</option>
                </select>
              </div>

              <div className="form-field" style={{ justifyContent: 'flex-end' }}>
                <label
                  htmlFor="auto-refresh-toggle"
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: 10,
                    cursor: 'pointer',
                    padding: '9px 12px',
                    borderRadius: 'var(--radius-sm)',
                    border: '1px solid var(--border-default)',
                    backgroundColor: 'var(--bg-input)',
                  }}
                >
                  <input
                    id="auto-refresh-toggle"
                    type="checkbox"
                    checked={Boolean(form.autoRefresh)}
                    onChange={(e) => setForm((prev) => ({ ...prev, autoRefresh: e.target.checked }))}
                    style={{ accentColor: 'var(--accent-cyan)' }}
                  />
                  <span style={{ fontSize: 13, fontWeight: 500 }}>Enable Auto-Refresh Polling</span>
                </label>
              </div>
            </div>

            <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
              Only non-sensitive UI settings are saved locally in browser storage; API keys and DB credentials are never stored in the browser.
            </div>

            <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
              <button type="submit" className="btn btn-primary">
                Save Preferences
              </button>
              <button type="button" className="btn btn-secondary" onClick={handleResetDefaults}>
                <RotateCcw size={13} /> Reset Defaults
              </button>
              {savedBanner && (
                <span style={{ color: 'var(--status-success)', fontSize: 12.5 }}>
                  Preferences saved and applied.
                </span>
              )}
            </div>
          </form>
        </section>

        <section className="card">
          <div className="card-header">
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <Server size={16} color="var(--accent-cyan)" />
              <h3 className="card-title">Backend Actuator Diagnostics</h3>
            </div>
            {actuator?.status && <StatusBadge status={actuator.status} />}
          </div>

          {loading ? (
            <LoadingState message="Checking Actuator components…" />
          ) : error ? (
            <ErrorState title="Actuator Unavailable" message={error} onRetry={() => loadDiagnostics()} />
          ) : componentEntries.length === 0 ? (
            <EmptyState
              title="No Actuator Components Reported"
              message="The backend health endpoint responded without detailed component breakdowns."
            />
          ) : (
            <div className="card-padded" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
              {componentEntries.map(([name, info]) => (
                <div
                  key={name}
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    padding: '10px 12px',
                    borderRadius: 'var(--radius-sm)',
                    backgroundColor: 'var(--bg-surface-elevated)',
                    border: '1px solid var(--border-subtle)',
                  }}
                >
                  <div>
                    <div style={{ fontWeight: 600 }}>{name}</div>
                    {info.details && (
                      <div className="mono" style={{ fontSize: 11.5, color: 'var(--text-muted)', marginTop: 2 }}>
                        {Object.entries(info.details)
                          .slice(0, 3)
                          .map(([k, v]) => `${k}: ${v}`)
                          .join(' • ')}
                      </div>
                    )}
                  </div>
                  <StatusBadge status={info.status} />
                </div>
              ))}
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
