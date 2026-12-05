import { useCallback, useEffect, useState } from 'react';
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { Clock, RefreshCw } from 'lucide-react';
import StatusBadge from '../common/StatusBadge';
import LoadingState from '../common/LoadingState';
import ErrorState from '../common/ErrorState';
import EmptyState from '../common/EmptyState';
import { healthApi } from '../../api/healthApi';
import { isCanceledError } from '../../api/client';
import { formatDurationMs, formatShortTime, formatTimestamp } from '../../utils/formatters';

const THEME_TOOLTIP_STYLE = {
  backgroundColor: 'var(--bg-surface-elevated)',
  border: '1px solid var(--border-default)',
  borderRadius: '8px',
  color: 'var(--text-primary)',
  fontSize: '12px',
};

function statusChipColor(status) {
  switch (String(status || '').toUpperCase()) {
    case 'UP':
      return 'var(--status-success)';
    case 'DEGRADED':
      return 'var(--status-warning)';
    case 'DOWN':
      return 'var(--status-danger)';
    default:
      return 'var(--status-neutral)';
  }
}

export default function HealthHistoryPanel({ serviceId, serviceName, refreshToken = 0 }) {
  const [records, setRecords] = useState([]);
  const [loading, setLoading] = useState(Boolean(serviceId));
  const [error, setError] = useState(null);

  const loadHistory = useCallback(
    async (signal) => {
      if (!serviceId) {
        setRecords([]);
        setLoading(false);
        return;
      }
      setLoading(true);
      setError(null);
      try {
        const list = await healthApi.getServiceHistory(serviceId, { limit: 30 }, signal);
        setRecords(list);
      } catch (err) {
        if (!isCanceledError(err)) {
          setError(err.message || 'Unable to load health-check history.');
        }
      } finally {
        setLoading(false);
      }
    },
    [serviceId],
  );

  useEffect(() => {
    const controller = new AbortController();
    loadHistory(controller.signal);
    return () => controller.abort();
  }, [loadHistory, refreshToken]);

  const chronological = [...records].reverse();
  const chartData = chronological.map((rec) => ({
    time: formatShortTime(rec.checkedAt),
    responseTimeMs: rec.responseTimeMs ?? 0,
    status: rec.status,
  }));

  return (
    <div className="card card-padded" style={{ marginBottom: 18 }}>
      <div className="flex-between" style={{ marginBottom: 12, flexWrap: 'wrap', gap: 10 }}>
        <div className="flex-row" style={{ gap: 8 }}>
          <Clock size={16} color="var(--accent-cyan)" />
          <div>
            <h3 className="card-title">
              Health Check History{serviceName ? ` — ${serviceName}` : ''}
            </h3>
            <p className="card-subtitle">
              Persisted probe timeline and response-time trend (newest checks on the right).
            </p>
          </div>
        </div>
        {serviceId ? (
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={() => loadHistory()}
            disabled={loading}
          >
            <RefreshCw size={13} /> Refresh History
          </button>
        ) : null}
      </div>

      {!serviceId ? (
        <EmptyState
          title="No service selected"
          message="Select a registered service to view its historical health timeline."
        />
      ) : loading ? (
        <LoadingState message="Loading health probe history…" />
      ) : error ? (
        <ErrorState
          title="Health History Unavailable"
          message={error}
          onRetry={() => loadHistory()}
        />
      ) : records.length === 0 ? (
        <EmptyState
          title="No health check history recorded yet"
          message="Run a manual health check or wait for the health scheduler to record probe points."
        />
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          {/* Status Timeline Strip */}
          <div>
            <div className="text-xs text-muted" style={{ marginBottom: 6 }}>
              Status Timeline (last {chronological.length} probe{chronological.length === 1 ? '' : 's'})
            </div>
            <div style={{ display: 'flex', gap: 4, flexWrap: 'wrap', alignItems: 'center' }}>
              {chronological.map((rec) => (
                <div
                  key={rec.id}
                  title={`${rec.status} • ${formatTimestamp(rec.checkedAt)}${
                    rec.responseTimeMs != null ? ` • ${rec.responseTimeMs} ms` : ''
                  }${rec.errorMessage ? ` • ${rec.errorMessage}` : ''}`}
                  style={{
                    width: 14,
                    height: 24,
                    borderRadius: 4,
                    backgroundColor: statusChipColor(rec.status),
                    opacity: 0.9,
                  }}
                />
              ))}
            </div>
          </div>

          {/* Response-Time Line Chart */}
          <div style={{ width: '100%', height: 210 }}>
            <ResponsiveContainer width="100%" height={210}>
              <LineChart data={chartData}>
                <CartesianGrid strokeDasharray="3 3" stroke="var(--border-subtle)" />
                <XAxis dataKey="time" stroke="var(--text-muted)" tick={{ fontSize: 11 }} />
                <YAxis stroke="var(--text-muted)" tick={{ fontSize: 11 }} unit=" ms" />
                <Tooltip contentStyle={THEME_TOOLTIP_STYLE} />
                <Line
                  type="monotone"
                  dataKey="responseTimeMs"
                  name="Response Time (ms)"
                  stroke="#06b6d4"
                  strokeWidth={2}
                  dot={{ r: 3 }}
                  activeDot={{ r: 5 }}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>

          {/* Recent Probe Records */}
          <div style={{ overflowX: 'auto' }}>
            <table className="data-table">
              <thead>
                <tr>
                  <th>Checked At</th>
                  <th>Status</th>
                  <th>HTTP</th>
                  <th>Response Time</th>
                  <th>Error</th>
                </tr>
              </thead>
              <tbody>
                {records.slice(0, 10).map((rec) => (
                  <tr key={rec.id}>
                    <td className="text-xs" style={{ color: 'var(--text-secondary)' }}>
                      {formatTimestamp(rec.checkedAt)}
                    </td>
                    <td>
                      <StatusBadge status={rec.status} />
                    </td>
                    <td className="mono text-xs">{rec.httpStatusCode ?? '—'}</td>
                    <td className="mono text-xs">
                      {rec.responseTimeMs != null ? formatDurationMs(rec.responseTimeMs) : '—'}
                    </td>
                    <td className="text-xs" style={{ color: rec.errorMessage ? 'var(--status-danger)' : 'var(--text-muted)' }}>
                      {rec.errorMessage || '—'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}
