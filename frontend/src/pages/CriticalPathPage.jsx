import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { AlertTriangle, Clock, Cpu, Layers, Route as RouteIcon, Search } from 'lucide-react';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import PageHeader from '../components/common/PageHeader';
import MetricCard from '../components/common/MetricCard';
import ChartCard from '../components/common/ChartCard';
import StatusBadge from '../components/common/StatusBadge';
import DataTable from '../components/common/DataTable';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import EmptyState from '../components/common/EmptyState';
import { tracesApi } from '../api/tracesApi';
import { criticalPathApi } from '../api/criticalPathApi';
import { isCanceledError } from '../api/client';
import { formatDurationMs, formatPercent, truncateId } from '../utils/formatters';

export default function CriticalPathPage() {
  const { traceId: routeTraceId } = useParams();
  const navigate = useNavigate();

  const [recentTraces, setRecentTraces] = useState([]);
  const [selectedTraceId, setSelectedTraceId] = useState(routeTraceId || '');
  const [manualInput, setManualInput] = useState(routeTraceId || '');

  const [criticalPath, setCriticalPath] = useState(null);
  const [bottlenecks, setBottlenecks] = useState(null);
  const [loading, setLoading] = useState(false);
  const [listLoading, setListLoading] = useState(true);
  const [error, setError] = useState(null);

  useEffect(() => {
    const controller = new AbortController();
    tracesApi
      .list({ page: 0, size: 15 }, controller.signal)
      .then((res) => {
        const list = res?.content || [];
        setRecentTraces(list);
        if (!routeTraceId && list.length > 0) {
          setSelectedTraceId(list[0].traceId);
          setManualInput(list[0].traceId);
        }
      })
      .catch(() => {})
      .finally(() => setListLoading(false));
    return () => controller.abort();
  }, [routeTraceId]);

  useEffect(() => {
    if (routeTraceId) {
      setSelectedTraceId(routeTraceId);
      setManualInput(routeTraceId);
    }
  }, [routeTraceId]);

  const loadCriticalPath = useCallback(async (targetId, signal) => {
    if (!targetId) {
      setCriticalPath(null);
      setBottlenecks(null);
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const [cp, bn] = await Promise.all([
        criticalPathApi.getCriticalPath(targetId, signal),
        criticalPathApi.getBottlenecks(targetId, signal),
      ]);
      setCriticalPath(cp);
      setBottlenecks(bn);
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Unable to compute critical path for trace.');
      }
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!selectedTraceId) return;
    const controller = new AbortController();
    loadCriticalPath(selectedTraceId, controller.signal);
    return () => controller.abort();
  }, [selectedTraceId, loadCriticalPath]);

  const handleSelectTrace = (id) => {
    setSelectedTraceId(id);
    setManualInput(id);
    if (id) {
      navigate(`/critical-path/${encodeURIComponent(id)}`, { replace: true });
    }
  };

  const handleLookupSubmit = (event) => {
    event.preventDefault();
    const trimmed = manualInput.trim();
    if (trimmed) {
      handleSelectTrace(trimmed);
    }
  };

  const spanColumns = [
    {
      key: 'operationName',
      header: 'Critical Operation',
      render: (row) => (
        <div style={{ paddingLeft: (row.depth || 0) * 14 }}>
          <div style={{ fontWeight: 600 }}>{row.operationName}</div>
          <div className="mono" style={{ fontSize: 11.5, color: 'var(--text-muted)' }}>
            {row.serviceName} • {truncateId(row.spanId, 14)}
          </div>
        </div>
      ),
    },
    {
      key: 'executionMode',
      header: 'Mode',
      render: (row) => <StatusBadge status={row.executionMode} />,
    },
    {
      key: 'criticalContributionMs',
      header: 'Critical Self-Time',
      render: (row) => <span className="mono" style={{ fontWeight: 600 }}>{formatDurationMs(row.criticalContributionMs)}</span>,
    },
    {
      key: 'totalSpanDurationMs',
      header: 'Inclusive Duration',
      render: (row) => <span className="mono">{formatDurationMs(row.totalSpanDurationMs)}</span>,
    },
    {
      key: 'contributionPercentage',
      header: 'Latency Share',
      render: (row) => (
        <div style={{ minWidth: 120 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 11.5, marginBottom: 4 }}>
            <span className="mono">{formatPercent(row.contributionPercentage)}</span>
          </div>
          <div className="progress-track">
            <div
              className="progress-fill"
              style={{
                width: `${Math.min(100, row.contributionPercentage || 0)}%`,
                backgroundColor:
                  row.contributionPercentage >= 50 ? 'var(--status-danger)' : 'var(--accent-cyan)',
              }}
            />
          </div>
        </div>
      ),
    },
  ];

  const selectedTraceMeta = recentTraces.find((t) => t.traceId === selectedTraceId);

  return (
    <div>
      <PageHeader
        title="Critical Path & Bottleneck Analysis"
        subtitle="Identify the sequential and parallel-adjusted execution chain that determines end-to-end trace latency."
        actions={
          selectedTraceMeta?.demo ? <StatusBadge status="WARNING" label="DEMO DATA" /> : null
        }
      />

      <form className="filter-bar" onSubmit={handleLookupSubmit}>
        <select
          className="select"
          style={{ minWidth: 280 }}
          value={selectedTraceId}
          onChange={(e) => handleSelectTrace(e.target.value)}
          disabled={listLoading}
          aria-label="Select recent trace"
        >
          <option value="">
            {listLoading ? 'Loading recent traces…' : 'Select a recent trace…'}
          </option>
          {recentTraces.map((t) => (
            <option key={t.traceId} value={t.traceId}>
              {t.serviceName} • {t.httpMethod} {t.endpoint} ({t.durationMs}ms) — {truncateId(t.traceId, 10)}
            </option>
          ))}
        </select>

        <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
          <Search size={14} style={{ position: 'absolute', left: 10, color: 'var(--text-muted)' }} />
          <input
            type="text"
            className="input mono"
            style={{ paddingLeft: 32, minWidth: 260 }}
            placeholder="Or enter exact Trace ID…"
            value={manualInput}
            onChange={(e) => setManualInput(e.target.value)}
          />
        </div>
        <button type="submit" className="btn btn-primary">
          Analyze Path
        </button>
      </form>

      {!selectedTraceId ? (
        <div className="card">
          <EmptyState
            icon={RouteIcon}
            title="Select a trace to analyze"
            message="Choose a trace from the dropdown or enter a Trace ID to visualize critical-path latency contributions and bottlenecks."
          />
        </div>
      ) : loading ? (
        <LoadingState message="Building execution DAG and calculating critical path…" />
      ) : error ? (
        <ErrorState
          title="Critical Path Analysis Failed"
          message={error}
          onRetry={() => loadCriticalPath(selectedTraceId)}
        />
      ) : criticalPath ? (
        <div>
          <section className="metrics-grid" style={{ gridTemplateColumns: 'repeat(4, minmax(0, 1fr))' }}>
            <MetricCard
              label="Total Trace Duration"
              value={formatDurationMs(criticalPath.totalTraceDurationMs)}
              hint={`Trace ${truncateId(criticalPath.traceId, 14)}`}
              icon={Clock}
            />
            <MetricCard
              label="Critical Path Duration"
              value={formatDurationMs(criticalPath.criticalPathDurationMs)}
              hint={`${criticalPath.criticalPathSpans?.length ?? 0} critical span(s)`}
              icon={RouteIcon}
              tone="info"
            />
            <MetricCard
              label="Slowest Service"
              value={criticalPath.slowestService || 'N/A'}
              hint={`Parallel shadowed: ${formatDurationMs(bottlenecks?.parallelWorkShadowedMs ?? 0)}`}
              icon={Layers}
              tone="warning"
            />
            <MetricCard
              label="Primary Bottleneck"
              value={formatDurationMs(criticalPath.bottleneckDurationMs)}
              hint={`${criticalPath.slowestOperation || '—'} (${formatPercent(criticalPath.latencyContributionPercentage)})`}
              icon={Cpu}
              tone={criticalPath.latencyContributionPercentage >= 50 ? 'danger' : 'warning'}
            />
          </section>

          {criticalPath.analysisWarnings?.length > 0 && (
            <div
              className="card card-padded"
              style={{
                marginBottom: 18,
                borderColor: 'rgba(245, 158, 11, 0.35)',
                backgroundColor: 'rgba(245, 158, 11, 0.08)',
              }}
            >
              <div style={{ display: 'flex', alignItems: 'center', gap: 8, fontWeight: 600, color: '#fbbf24' }}>
                <AlertTriangle size={16} /> Graph Validation Warnings
              </div>
              <ul style={{ margin: '8px 0 0', paddingLeft: 20, color: 'var(--text-secondary)' }}>
                {criticalPath.analysisWarnings.map((w, i) => (
                  <li key={i}>{w}</li>
                ))}
              </ul>
            </div>
          )}

          <div className="two-col-grid" style={{ marginBottom: 18 }}>
            <ChartCard
              title="Critical Latency by Service"
              subtitle="Cumulative self-latency (ms) contributed on the critical path"
            >
              {bottlenecks?.serviceBottlenecks?.length ? (
                <ResponsiveContainer width="100%" height={220}>
                  <BarChart data={bottlenecks.serviceBottlenecks}>
                    <CartesianGrid strokeDasharray="3 3" stroke="var(--border-subtle)" />
                    <XAxis dataKey="serviceName" stroke="var(--text-muted)" tick={{ fontSize: 11 }} />
                    <YAxis stroke="var(--text-muted)" tick={{ fontSize: 11 }} unit=" ms" />
                    <Tooltip
                      contentStyle={{
                        backgroundColor: 'var(--bg-surface-elevated)',
                        border: '1px solid var(--border-default)',
                        borderRadius: 8,
                        color: 'var(--text-primary)',
                      }}
                    />
                    <Bar dataKey="criticalLatencyMs" name="Critical Latency (ms)" fill="#06b6d4" radius={[4, 4, 0, 0]} />
                  </BarChart>
                </ResponsiveContainer>
              ) : (
                <EmptyState title="No service breakdown" message="No critical-path spans available for this trace." />
              )}
            </ChartCard>

            <div className="card">
              <div className="card-header">
                <div>
                  <h3 className="card-title">Sequential vs. Parallel Execution</h3>
                  <p className="card-subtitle">
                    Concurrent siblings excluded from summation to prevent double-counting
                  </p>
                </div>
              </div>
              <div className="card-padded">
                <div style={{ display: 'flex', gap: 16, marginBottom: 14, flexWrap: 'wrap' }}>
                  <div>
                    <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>Sequential Spans</div>
                    <div style={{ fontSize: 20, fontWeight: 700 }}>
                      {criticalPath.sequentialSpanIds?.length ?? 0}
                    </div>
                  </div>
                  <div>
                    <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>Parallel Spans</div>
                    <div style={{ fontSize: 20, fontWeight: 700, color: 'var(--accent-cyan)' }}>
                      {criticalPath.parallelSpanIds?.length ?? 0}
                    </div>
                  </div>
                  <div>
                    <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>Shadowed Work Saved</div>
                    <div style={{ fontSize: 20, fontWeight: 700, color: 'var(--status-success)' }}>
                      {formatDurationMs(bottlenecks?.parallelWorkShadowedMs ?? 0)}
                    </div>
                  </div>
                </div>

                {bottlenecks?.parallelSpans?.length > 0 ? (
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                    {bottlenecks.parallelSpans.map((p) => (
                      <div
                        key={p.spanId}
                        style={{
                          display: 'flex',
                          justifyContent: 'space-between',
                          alignItems: 'center',
                          padding: '8px 10px',
                          borderRadius: 'var(--radius-sm)',
                          backgroundColor: 'var(--bg-surface-elevated)',
                          border: '1px solid var(--border-subtle)',
                        }}
                      >
                        <div>
                          <div style={{ fontWeight: 600, fontSize: 12.5 }}>{p.operationName}</div>
                          <div className="mono" style={{ fontSize: 11, color: 'var(--text-muted)' }}>
                            {p.serviceName} • {formatDurationMs(p.durationMs)}
                          </div>
                        </div>
                        <StatusBadge
                          status={p.onCriticalPath ? 'WARNING' : 'INFO'}
                          label={p.onCriticalPath ? 'Critical Winner' : 'Parallel Shadowed'}
                        />
                      </div>
                    ))}
                  </div>
                ) : (
                  <p style={{ color: 'var(--text-muted)', fontSize: 13, margin: 0 }}>
                    No overlapping parallel sibling spans detected in this trace.
                  </p>
                )}
              </div>
            </div>
          </div>

          <div className="card">
            <div className="card-header">
              <h3 className="card-title">Critical Execution Path Spans</h3>
            </div>
            <DataTable
              columns={spanColumns}
              rows={criticalPath.criticalPathSpans || []}
              rowKey="spanId"
              emptyTitle="Empty critical path"
              emptyMessage="No spans were recorded on this trace."
            />
          </div>
        </div>
      ) : null}
    </div>
  );
}
