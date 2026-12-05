import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useOutletContext } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  BellRing,
  CheckCircle2,
  Clock,
  GitBranch,
  GitCompare,
  HeartPulse,
  Play,
  RefreshCw,
  Trash2,
  XCircle,
} from 'lucide-react';
import {
  Area,
  AreaChart,
  Bar,
  BarChart,
  CartesianGrid,
  Legend,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import PageHeader from '../components/common/PageHeader';
import MetricCard from '../components/common/MetricCard';
import ChartCard from '../components/common/ChartCard';
import StatusBadge from '../components/common/StatusBadge';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import EmptyState from '../components/common/EmptyState';
import { servicesApi } from '../api/servicesApi';
import { tracesApi } from '../api/tracesApi';
import { anomaliesApi } from '../api/anomaliesApi';
import { rcaApi } from '../api/rcaApi';
import { isCanceledError } from '../api/client';
import {
  clearOnlyDemoData,
  generateDemoScenarioViaOtlp,
  getDemoDataStatus,
} from '../utils/demoOtlpGenerator';
import { formatDurationMs, formatPercent, formatShortTime, formatTimestamp, truncateId } from '../utils/formatters';

const THEME_TOOLTIP_STYLE = {
  backgroundColor: 'var(--bg-surface-elevated)',
  border: '1px solid var(--border-default)',
  borderRadius: '8px',
  color: 'var(--text-primary)',
  fontSize: '12px',
};

export default function OverviewPage() {
  const navigate = useNavigate();
  const outletContext = useOutletContext() || {};
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [demoBusy, setDemoBusy] = useState(false);
  const [demoTraceCount, setDemoTraceCount] = useState(0);
  const [demoServiceCount, setDemoServiceCount] = useState(0);
  const [demoFeedback, setDemoFeedback] = useState(null);
  const [selectedForCompare, setSelectedForCompare] = useState([]);

  const [services, setServices] = useState([]);
  const [servicePerf, setServicePerf] = useState([]);
  const [analyticsSummary, setAnalyticsSummary] = useState(null);
  const [tracesPage, setTracesPage] = useState(null);
  const [errorStats, setErrorStats] = useState(null);
  const [recentAnomalies, setRecentAnomalies] = useState([]);
  const [recentIncidents, setRecentIncidents] = useState([]);

  const loadDashboard = useCallback(async (signal) => {
    setLoading(true);
    setError(null);
    try {
      const [
        summaryRes,
        svcs,
        perf,
        tracesRes,
        errRes,
        anomListRes,
        incidentsRes,
        demoStatusRes,
      ] = await Promise.all([
        tracesApi.getAnalyticsSummary(signal),
        servicesApi.getAll(signal),
        tracesApi.getServicesPerformance(signal),
        tracesApi.list({ page: 0, size: 25 }, signal),
        tracesApi.getErrors(10, signal),
        anomaliesApi.list({ page: 0, size: 5 }, signal),
        rcaApi.listIncidents({ page: 0, size: 5 }, signal),
        getDemoDataStatus().catch(() => ({ demoTraces: 0 })),
      ]);

      setAnalyticsSummary(summaryRes);
      setServices(svcs);
      setServicePerf(perf);
      setTracesPage(tracesRes);
      setErrorStats(errRes);
      setRecentAnomalies(anomListRes?.content || []);
      setRecentIncidents(incidentsRes?.content || []);
      setDemoTraceCount(demoStatusRes?.demoTraces ?? 0);
      setDemoServiceCount(demoStatusRes?.demoServices ?? 0);
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Unable to load dashboard telemetry.');
      }
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    loadDashboard(controller.signal);
    return () => controller.abort();
  }, [loadDashboard]);

  const handleTriggerDemoTrace = async () => {
    setDemoBusy(true);
    setDemoFeedback(null);
    try {
      const result = await generateDemoScenarioViaOtlp();
      await loadDashboard();
      setDemoFeedback(
        `Sent ${result?.tracesSent ?? 0} demo traces (${result?.spansSent ?? 0} spans) via OTLP.`,
      );
      if (outletContext.refreshHealth) {
        outletContext.refreshHealth();
      }
    } catch (err) {
      setError(err.message || 'Failed to generate demo traces via OTLP.');
    } finally {
      setDemoBusy(false);
    }
  };

  const handleClearDemoData = async () => {
    setDemoBusy(true);
    setDemoFeedback(null);
    try {
      const summary = await clearOnlyDemoData();
      await loadDashboard();
      setDemoFeedback(
        `Cleared demo data: ${summary?.deletedTraces ?? 0} traces, ${summary?.deletedSpans ?? 0} spans, ${summary?.deletedServices ?? 0} services, ${summary?.deletedHealthCheckRecords ?? 0} health records, ${summary?.deletedAnomalies ?? 0} anomalies, ${summary?.deletedAlerts ?? 0} alerts.`,
      );
      if (outletContext.refreshHealth) {
        outletContext.refreshHealth();
      }
    } catch (err) {
      setError(err.message || 'Failed to clear demo data.');
    } finally {
      setDemoBusy(false);
    }
  };

  if (loading) {
    return <LoadingState message="Loading TraceNest observability metrics…" />;
  }

  if (error) {
    return (
      <ErrorState
        title="Dashboard Telemetry Unavailable"
        message={error}
        onRetry={() => loadDashboard()}
      />
    );
  }

  const totalRequests = analyticsSummary?.totalRequests ?? errorStats?.totalTraces ?? tracesPage?.totalElements ?? 0;
  const failedRequests = analyticsSummary?.failedRequests ?? errorStats?.failedTraceCount ?? 0;
  const successfulRequests =
    analyticsSummary?.successfulRequests ?? Math.max(0, totalRequests - failedRequests);
  const avgLatencyMs = analyticsSummary?.averageResponseTimeMs ?? 0;
  const globalErrorRate = analyticsSummary?.errorRatePercentage ?? errorStats?.traceErrorPercentage ?? 0;

  const totalServices = analyticsSummary?.serviceHealth?.total ?? services.length;
  const healthyServices =
    analyticsSummary?.serviceHealth?.up ??
    services.filter((s) => String(s.healthStatus).toUpperCase() === 'UP').length;
  const degradedServices = analyticsSummary?.serviceHealth?.degraded ?? 0;
  const downServices = analyticsSummary?.serviceHealth?.down ?? 0;

  const activeAnomalies = analyticsSummary?.activeAnomalies ?? 0;
  const openAlerts = analyticsSummary?.openAlerts ?? 0;
  const activeAlerts = analyticsSummary?.activeAlerts ?? 0;
  const slowestServices = analyticsSummary?.slowestServices || [];
  const recentTraces = tracesPage?.content || [];

  const responseTimeSeries = [...recentTraces]
    .reverse()
    .map((trace) => ({
      time: formatShortTime(trace.timestamp),
      durationMs: trace.durationMs ?? 0,
      serviceName: trace.serviceName,
      endpoint: trace.endpoint,
    }));

  const serviceErrorSeries = (errorStats?.serviceErrors || []).map((svc) => ({
    serviceName: svc.serviceName,
    totalRequests: svc.totalRequests ?? 0,
    failedRequests: svc.failedRequests ?? 0,
    requestErrorPercentage: svc.requestErrorPercentage ?? 0,
    spanErrorPercentage: svc.spanErrorPercentage ?? 0,
  }));

  const servicePerfSeries = servicePerf.map((svc) => ({
    serviceName: svc.serviceName,
    minMs: svc.minResponseTimeMs ?? 0,
    avgMs: svc.averageResponseTimeMs ?? 0,
    maxMs: svc.maxResponseTimeMs ?? 0,
  }));

  const toggleCompareTrace = (traceId) => {
    setSelectedForCompare((prev) => {
      if (prev.includes(traceId)) {
        return prev.filter((id) => id !== traceId);
      }
      if (prev.length >= 2) {
        return [prev[1], traceId];
      }
      return [...prev, traceId];
    });
  };

  const handleOpenCompare = () => {
    if (selectedForCompare.length === 2) {
      navigate(
        `/traces/compare?a=${encodeURIComponent(selectedForCompare[0])}&b=${encodeURIComponent(selectedForCompare[1])}`,
      );
    } else if (recentTraces.length >= 2) {
      navigate(
        `/traces/compare?a=${encodeURIComponent(recentTraces[0].traceId)}&b=${encodeURIComponent(recentTraces[1].traceId)}`,
      );
    } else {
      navigate('/traces/compare');
    }
  };

  return (
    <div>
      <PageHeader
        title="Platform Overview"
        subtitle="Real-time microservices health, request outcomes, distributed trace latency, anomaly alerts, and open incidents."
        actions={
          <>
            <button
              type="button"
              className="btn btn-secondary"
              onClick={handleOpenCompare}
            >
              <GitCompare size={14} />{' '}
              {selectedForCompare.length === 2
                ? 'Compare Selected (2)'
                : selectedForCompare.length === 1
                  ? 'Compare (1 selected)'
                  : 'Compare Traces'}
            </button>
            <button
              type="button"
              className="btn btn-secondary"
              onClick={handleTriggerDemoTrace}
              disabled={demoBusy}
            >
              <Play size={14} /> {demoBusy ? 'Sending OTLP…' : 'Generate Demo Data'}
            </button>
            {demoTraceCount > 0 || demoServiceCount > 0 ? (
              <button
                type="button"
                className="btn btn-secondary"
                onClick={handleClearDemoData}
                disabled={demoBusy}
              >
                <Trash2 size={14} /> Clear Demo Data
              </button>
            ) : null}
            <button type="button" className="btn btn-primary" onClick={() => loadDashboard()}>
              <RefreshCw size={14} /> Refresh
            </button>
          </>
        }
      />

      {demoFeedback ? (
        <div
          className="card card-padded"
          role="status"
          data-testid="demo-cleanup-feedback"
          style={{
            marginBottom: 18,
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            gap: 12,
            borderColor: 'var(--status-success)',
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: 10, fontSize: 13 }}>
            <CheckCircle2 size={16} style={{ color: 'var(--status-success)', flexShrink: 0 }} />
            <span>{demoFeedback}</span>
          </div>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={() => setDemoFeedback(null)}
          >
            Dismiss
          </button>
        </div>
      ) : null}

      {demoTraceCount > 0 || demoServiceCount > 0 ? (
        <div
          className="card card-padded"
          style={{
            marginBottom: 18,
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            gap: 12,
            flexWrap: 'wrap',
            borderColor: 'var(--status-warning)',
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            <StatusBadge status="WARNING" label="DEMO DATA" />
            <span style={{ fontSize: 13 }}>
              Showing <strong>{demoTraceCount}</strong> synthetic demo trace(s) and{' '}
              <strong>{demoServiceCount}</strong> demo service(s) tagged{' '}
              <span className="mono">demo=true</span>.
            </span>
          </div>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={handleClearDemoData}
            disabled={demoBusy}
          >
            <Trash2 size={13} /> Delete Demo Data Only
          </button>
        </div>
      ) : null}

      {/* Key Telemetry KPI Cards */}
      <section className="metrics-grid" aria-label="Key Metrics">
        <MetricCard
          label="Total Requests"
          value={totalRequests}
          hint={totalRequests === 0 ? 'No requests recorded yet' : `${successfulRequests} OK • ${failedRequests} failed`}
          icon={GitBranch}
          tone="info"
        />
        <MetricCard
          label="Successful Requests"
          value={successfulRequests}
          hint={totalRequests > 0 ? `${formatPercent((successfulRequests * 100) / totalRequests)} success rate` : 'Awaiting traffic'}
          icon={CheckCircle2}
          tone="success"
        />
        <MetricCard
          label="Failed Requests"
          value={failedRequests}
          hint={totalRequests > 0 ? `${formatPercent(globalErrorRate)} error rate` : 'No HTTP failures'}
          icon={XCircle}
          tone={failedRequests > 0 ? (globalErrorRate >= 10 ? 'danger' : 'warning') : 'success'}
        />
        <MetricCard
          label="Avg Response Time"
          value={totalRequests > 0 ? formatDurationMs(avgLatencyMs) : 'N/A'}
          hint={totalRequests > 0 ? `Across ${totalRequests} trace(s)` : 'No latency samples'}
          icon={Clock}
          tone="info"
        />
        <MetricCard
          label="Service Health"
          value={totalServices > 0 ? `${healthyServices} / ${totalServices} UP` : '0'}
          hint={
            totalServices === 0
              ? 'No services registered'
              : `${downServices} DOWN • ${degradedServices} DEGRADED`
          }
          icon={HeartPulse}
          tone={downServices > 0 ? 'danger' : degradedServices > 0 ? 'warning' : 'success'}
        />
        <MetricCard
          label="Active Anomalies"
          value={activeAnomalies}
          hint={activeAnomalies > 0 ? 'Statistical deviations detected' : 'Baselines look healthy'}
          icon={AlertTriangle}
          tone={activeAnomalies > 0 ? 'warning' : 'success'}
        />
        <div
          role="button"
          tabIndex={0}
          onClick={() => navigate('/alerts')}
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') navigate('/alerts');
          }}
          style={{ cursor: 'pointer' }}
        >
          <MetricCard
            label="Open Alerts"
            value={openAlerts}
            hint={openAlerts > 0 ? `${activeAlerts} active • Click to manage` : 'No open alerts'}
            icon={BellRing}
            tone={activeAlerts > 0 ? 'danger' : openAlerts > 0 ? 'warning' : 'success'}
          />
        </div>
      </section>

      {/* Performance Charts (Recharts) */}
      <section className="charts-grid">
        <ChartCard
          title="Response-Time Trend"
          subtitle="Observed request duration (ms) across recent traces"
        >
          {responseTimeSeries.length === 0 ? (
            <EmptyState
              title="No response-time telemetry"
              message="No trace records are stored yet. Trigger a demo trace or send traffic to instrumented services."
            />
          ) : (
            <ResponsiveContainer width="100%" height={230}>
              <AreaChart data={responseTimeSeries}>
                <CartesianGrid strokeDasharray="3 3" stroke="var(--border-subtle)" />
                <XAxis dataKey="time" stroke="var(--text-muted)" tick={{ fontSize: 11 }} />
                <YAxis stroke="var(--text-muted)" tick={{ fontSize: 11 }} unit=" ms" />
                <Tooltip contentStyle={THEME_TOOLTIP_STYLE} />
                <Area
                  type="monotone"
                  dataKey="durationMs"
                  name="Duration (ms)"
                  stroke="#06b6d4"
                  fill="rgba(6, 182, 212, 0.2)"
                  strokeWidth={2}
                />
              </AreaChart>
            </ResponsiveContainer>
          )}
        </ChartCard>

        <ChartCard
          title="Request Volume by Service"
          subtitle="Observed trace counts grouped by microservice"
        >
          {serviceErrorSeries.length === 0 ? (
            <EmptyState
              title="No request-volume data"
              message="Service request counts will appear once traces are collected."
            />
          ) : (
            <ResponsiveContainer width="100%" height={230}>
              <BarChart data={serviceErrorSeries}>
                <CartesianGrid strokeDasharray="3 3" stroke="var(--border-subtle)" />
                <XAxis dataKey="serviceName" stroke="var(--text-muted)" tick={{ fontSize: 11 }} />
                <YAxis stroke="var(--text-muted)" tick={{ fontSize: 11 }} allowDecimals={false} />
                <Tooltip contentStyle={THEME_TOOLTIP_STYLE} />
                <Bar dataKey="totalRequests" name="Total Requests" fill="#3b82f6" radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          )}
        </ChartCard>

        <ChartCard
          title="Error Rate Comparison"
          subtitle="HTTP failure rate (%) and span error rate (%) per service"
        >
          {serviceErrorSeries.length === 0 ? (
            <EmptyState
              title="No error telemetry recorded"
              message="Error percentages will populate when traces and spans are evaluated."
            />
          ) : (
            <ResponsiveContainer width="100%" height={230}>
              <BarChart data={serviceErrorSeries}>
                <CartesianGrid strokeDasharray="3 3" stroke="var(--border-subtle)" />
                <XAxis dataKey="serviceName" stroke="var(--text-muted)" tick={{ fontSize: 11 }} />
                <YAxis stroke="var(--text-muted)" tick={{ fontSize: 11 }} unit="%" />
                <Tooltip contentStyle={THEME_TOOLTIP_STYLE} />
                <Legend wrapperStyle={{ fontSize: 12 }} />
                <Bar dataKey="requestErrorPercentage" name="HTTP Error %" fill="#ef4444" radius={[4, 4, 0, 0]} />
                <Bar dataKey="spanErrorPercentage" name="Span Error %" fill="#f59e0b" radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          )}
        </ChartCard>

        <ChartCard
          title="Service Performance Comparison"
          subtitle="Min, average, and max latency (ms) across registered services"
        >
          {servicePerfSeries.length === 0 ? (
            <EmptyState
              title="No registered service metrics"
              message="Register microservices on the Services page to compare latency bounds across your fleet."
            />
          ) : (
            <ResponsiveContainer width="100%" height={230}>
              <BarChart data={servicePerfSeries}>
                <CartesianGrid strokeDasharray="3 3" stroke="var(--border-subtle)" />
                <XAxis dataKey="serviceName" stroke="var(--text-muted)" tick={{ fontSize: 11 }} />
                <YAxis stroke="var(--text-muted)" tick={{ fontSize: 11 }} unit=" ms" />
                <Tooltip contentStyle={THEME_TOOLTIP_STYLE} />
                <Legend wrapperStyle={{ fontSize: 12 }} />
                <Bar dataKey="minMs" name="Min (ms)" fill="#10b981" radius={[4, 4, 0, 0]} />
                <Bar dataKey="avgMs" name="Avg (ms)" fill="#3b82f6" radius={[4, 4, 0, 0]} />
                <Bar dataKey="maxMs" name="Max (ms)" fill="#f59e0b" radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          )}
        </ChartCard>
      </section>

      {/* Slowest Services & Recent Activity Feeds */}
      <section className="activity-grid">
        <div className="card">
          <div className="card-header">
            <h3 className="card-title">Slowest Services</h3>
            <Link to="/services" style={{ fontSize: 12 }}>
              View services
            </Link>
          </div>
          {slowestServices.length === 0 ? (
            <EmptyState title="No latency rankings yet" message="Service latency rankings appear once traces arrive." />
          ) : (
            <div style={{ padding: '4px 16px 12px' }}>
              {slowestServices.map((svc) => (
                <div
                  key={svc.serviceName}
                  onClick={() => navigate(`/traces?service=${encodeURIComponent(svc.serviceName)}`)}
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    padding: '10px 0',
                    borderBottom: '1px solid var(--border-subtle)',
                    cursor: 'pointer',
                    gap: 10,
                  }}
                >
                  <div style={{ minWidth: 0 }}>
                    <div style={{ fontWeight: 600, fontSize: 13 }}>{svc.serviceName}</div>
                    <div className="mono" style={{ color: 'var(--text-muted)', fontSize: 11.5 }}>
                      {svc.requestCount} req • max {formatDurationMs(svc.maxResponseTimeMs)}
                    </div>
                  </div>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                    <span className="mono" style={{ fontWeight: 600 }}>
                      {formatDurationMs(svc.averageResponseTimeMs)}
                    </span>
                    <StatusBadge status={svc.failedRequests > 0 ? 'DEGRADED' : 'UP'} />
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="card">
          <div className="card-header">
            <h3 className="card-title">Recent Traces</h3>
            <div className="flex-row" style={{ gap: 10 }}>
              <button
                type="button"
                className="btn btn-secondary btn-sm"
                onClick={handleOpenCompare}
                disabled={recentTraces.length < 2 && selectedForCompare.length < 2}
              >
                <GitCompare size={12} />
                {selectedForCompare.length === 2
                  ? 'Compare (2)'
                  : selectedForCompare.length === 1
                    ? 'Pick 1 More'
                    : 'Compare'}
              </button>
              <Link to="/traces" style={{ fontSize: 12 }}>
                View all
              </Link>
            </div>
          </div>
          {recentTraces.length === 0 ? (
            <EmptyState title="No recent traces" message="Waiting for distributed trace spans." />
          ) : (
            <div style={{ padding: '4px 16px 12px' }}>
              {recentTraces.slice(0, 5).map((trace) => {
                const isSelected = selectedForCompare.includes(trace.traceId);
                return (
                <div
                  key={trace.traceId}
                  onClick={() => navigate(`/traces/${encodeURIComponent(trace.traceId)}`)}
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    padding: '10px 0',
                    borderBottom: '1px solid var(--border-subtle)',
                    cursor: 'pointer',
                    gap: 10,
                  }}
                >
                  <div style={{ display: 'flex', alignItems: 'center', gap: 10, minWidth: 0 }}>
                    <input
                      type="checkbox"
                      checked={isSelected}
                      aria-label={`Select trace ${trace.traceId} for comparison`}
                      onClick={(e) => e.stopPropagation()}
                      onChange={() => toggleCompareTrace(trace.traceId)}
                      style={{ cursor: 'pointer', accentColor: 'var(--accent-cyan)' }}
                    />
                    <div style={{ minWidth: 0 }}>
                      <div style={{ fontWeight: 600, fontSize: 13 }}>
                        {trace.httpMethod} {trace.endpoint}
                      </div>
                      <div className="mono" style={{ color: 'var(--text-muted)', fontSize: 11.5 }}>
                        {trace.serviceName} • {truncateId(trace.traceId, 14)}
                      </div>
                    </div>
                  </div>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                    {trace.demo ? <StatusBadge status="WARNING" label="DEMO DATA" /> : null}
                    <span className="mono">{formatDurationMs(trace.durationMs)}</span>
                    <StatusBadge status={String(trace.statusCode)} />
                  </div>
                </div>
                );
              })}
            </div>
          )}
        </div>

        <div className="card">
          <div className="card-header">
            <h3 className="card-title">Recent Anomalies</h3>
            <Link to="/anomalies" style={{ fontSize: 12 }}>
              View all
            </Link>
          </div>
          {recentAnomalies.length === 0 ? (
            <EmptyState title="No active anomalies" message="All monitored baselines look healthy." />
          ) : (
            <div style={{ padding: '4px 16px 12px' }}>
              {recentAnomalies.map((anomaly) => (
                <div
                  key={anomaly.anomalyId}
                  onClick={() => navigate('/anomalies')}
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    padding: '10px 0',
                    borderBottom: '1px solid var(--border-subtle)',
                    cursor: 'pointer',
                    gap: 10,
                  }}
                >
                  <div style={{ minWidth: 0 }}>
                    <div style={{ fontWeight: 600, fontSize: 13 }}>{anomaly.anomalyType}</div>
                    <div style={{ color: 'var(--text-muted)', fontSize: 11.5 }}>
                      {anomaly.serviceName} • {formatTimestamp(anomaly.detectionTimestamp)}
                    </div>
                  </div>
                  <StatusBadge status={anomaly.severity} />
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="card">
          <div className="card-header">
            <h3 className="card-title">Recent Incidents</h3>
            <Link to="/rca" style={{ fontSize: 12 }}>
              Investigate
            </Link>
          </div>
          {recentIncidents.length === 0 ? (
            <EmptyState
              icon={Activity}
              title="No RCA incidents"
              message="Run Root Cause Analysis on a detected anomaly to create an incident report."
            />
          ) : (
            <div style={{ padding: '4px 16px 12px' }}>
              {recentIncidents.map((incident) => (
                <div
                  key={incident.incidentId}
                  onClick={() => navigate(`/rca?incidentId=${encodeURIComponent(incident.incidentId)}`)}
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    padding: '10px 0',
                    borderBottom: '1px solid var(--border-subtle)',
                    cursor: 'pointer',
                    gap: 10,
                  }}
                >
                  <div style={{ minWidth: 0 }}>
                    <div
                      style={{
                        fontWeight: 600,
                        fontSize: 13,
                        overflow: 'hidden',
                        textOverflow: 'ellipsis',
                        whiteSpace: 'nowrap',
                      }}
                    >
                      {incident.affectedServices?.join(', ') || 'Incident'}
                    </div>
                    <div style={{ color: 'var(--text-muted)', fontSize: 11.5 }}>
                      Confidence: {Math.round((incident.confidenceScore || 0) * 100)}% •{' '}
                      {formatTimestamp(incident.analysisTimestamp)}
                    </div>
                  </div>
                  <StatusBadge status={incident.status} />
                </div>
              ))}
            </div>
          )}
        </div>
      </section>
    </div>
  );
}
