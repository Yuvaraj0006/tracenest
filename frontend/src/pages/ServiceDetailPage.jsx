import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, BrainCircuit, Clock, Gauge, HeartPulse, Percent, Play, RefreshCw } from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import MetricCard from '../components/common/MetricCard';
import StatusBadge from '../components/common/StatusBadge';
import DataTable from '../components/common/DataTable';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import HealthHistoryPanel from '../components/health/HealthHistoryPanel';
import { servicesApi } from '../api/servicesApi';
import { tracesApi } from '../api/tracesApi';
import { anomaliesApi } from '../api/anomaliesApi';
import { healthApi } from '../api/healthApi';
import { isCanceledError } from '../api/client';
import { formatDurationMs, formatPercent, formatTimestamp } from '../utils/formatters';

export default function ServiceDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();

  const [service, setService] = useState(null);
  const [healthInfo, setHealthInfo] = useState(null);
  const [perf, setPerf] = useState(null);
  const [anomalies, setAnomalies] = useState([]);
  const [loading, setLoading] = useState(true);
  const [checkingHealth, setCheckingHealth] = useState(false);
  const [historyRefreshToken, setHistoryRefreshToken] = useState(0);
  const [error, setError] = useState(null);

  const loadDetail = useCallback(async (signal) => {
    setLoading(true);
    setError(null);
    try {
      const [svc, svcHealth] = await Promise.all([
        servicesApi.getById(id, signal),
        healthApi.getServiceHealth(id, signal).catch(() => null),
      ]);
      setService(svc);
      setHealthInfo(svcHealth);

      const [perfList, anomPage] = await Promise.all([
        tracesApi.getServicesPerformance(signal).catch(() => []),
        anomaliesApi.listByService(svc.serviceName, { page: 0, size: 10 }, signal).catch(() => null),
      ]);

      setPerf(perfList.find((p) => p.serviceName === svc.serviceName) || null);
      setAnomalies(anomPage?.content || []);
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Unable to load service details.');
      }
    } finally {
      setLoading(false);
    }
  }, [id]);

  const handleManualHealthCheck = async () => {
    setCheckingHealth(true);
    try {
      const updated = await healthApi.checkServiceHealth(id);
      setHealthInfo(updated);
      setHistoryRefreshToken((n) => n + 1);
    } catch (err) {
      setError(err.message || 'Manual health check failed.');
    } finally {
      setCheckingHealth(false);
    }
  };

  useEffect(() => {
    const controller = new AbortController();
    loadDetail(controller.signal);
    return () => controller.abort();
  }, [loadDetail]);

  if (loading) {
    return <LoadingState message="Loading service telemetry…" />;
  }

  if (error || !service) {
    return (
      <ErrorState
        title="Service Not Available"
        message={error || 'Service could not be loaded.'}
        onRetry={() => loadDetail()}
      />
    );
  }

  const columns = [
    {
      key: 'anomalyType',
      header: 'Anomaly Type',
      render: (row) => <span style={{ fontWeight: 600 }}>{row.anomalyType}</span>,
    },
    {
      key: 'severity',
      header: 'Severity',
      render: (row) => <StatusBadge status={row.severity} />,
    },
    {
      key: 'observedValue',
      header: 'Observed vs Baseline',
      render: (row) => (
        <span className="mono">
          {row.observedValue} {row.metricUnit} (baseline {row.expectedBaseline} {row.metricUnit})
        </span>
      ),
    },
    {
      key: 'detectionTimestamp',
      header: 'Detected',
      render: (row) => formatTimestamp(row.detectionTimestamp),
    },
    {
      key: 'rca',
      header: 'Investigation',
      render: (row) => (
        <button
          type="button"
          className="btn btn-secondary btn-sm"
          onClick={() => navigate(`/rca?analyze=${encodeURIComponent(row.anomalyId)}`)}
        >
          <BrainCircuit size={13} /> Open RCA
        </button>
      ),
    },
  ];

  return (
    <div>
      <div style={{ marginBottom: 12 }}>
        <Link to="/services" style={{ display: 'inline-flex', alignItems: 'center', gap: 6, fontSize: 13 }}>
          <ArrowLeft size={14} /> Back to Services
        </Link>
      </div>

      <PageHeader
        title={service.serviceName}
        subtitle={service.serviceDescription || 'No service description configured.'}
        actions={
          <>
            <StatusBadge status={service.serviceStatus} />
            <button type="button" className="btn btn-secondary" onClick={() => loadDetail()}>
              <RefreshCw size={14} /> Refresh
            </button>
          </>
        }
      />

      <section className="metrics-grid cols-4">
        <MetricCard
          label="Observed Requests"
          value={perf?.totalRequests ?? 0}
          hint={`Registered ${formatTimestamp(service.createdAt)}`}
          icon={Gauge}
        />
        <MetricCard
          label="Average Latency"
          value={perf && perf.totalRequests > 0 ? formatDurationMs(perf.averageResponseTimeMs) : 'N/A'}
          hint={
            perf && perf.totalRequests > 0
              ? `Min ${formatDurationMs(perf.minResponseTimeMs)} • Max ${formatDurationMs(perf.maxResponseTimeMs)}`
              : 'No trace samples recorded'
          }
          icon={Clock}
        />
        <MetricCard
          label="HTTP Error Rate"
          value={perf && perf.totalRequests > 0 ? formatPercent(perf.errorPercentage) : 'N/A'}
          hint={`${perf?.errorCount ?? 0} failed request(s)`}
          icon={Percent}
          tone={(perf?.errorPercentage ?? 0) >= 10 ? 'danger' : 'success'}
        />
        <MetricCard
          label="Service Anomalies"
          value={anomalies.length}
          hint="Recent anomaly alerts"
          icon={BrainCircuit}
          tone={anomalies.length > 0 ? 'warning' : 'success'}
        />
      </section>

      <div className="card card-padded" style={{ marginBottom: 18 }}>
        <div className="flex-between" style={{ marginBottom: 12, flexWrap: 'wrap', gap: 10 }}>
          <div className="flex-row" style={{ gap: 8 }}>
            <HeartPulse size={16} color="var(--accent-cyan)" />
            <h3 className="card-title">Live Health Monitoring</h3>
            <StatusBadge status={healthInfo?.healthStatus || service.healthStatus || 'UNKNOWN'} />
          </div>
          <button
            type="button"
            className="btn btn-primary btn-sm"
            onClick={handleManualHealthCheck}
            disabled={checkingHealth}
          >
            <Play size={12} /> {checkingHealth ? 'Checking…' : 'Check Health Now'}
          </button>
        </div>

        <div className="two-col-grid">
          <div className="detail-kv-row">
            <span className="detail-kv-label">Configured Health Endpoint</span>
            <span className="detail-kv-value font-mono text-xs">
              {healthInfo?.targetHealthUrl || service.healthCheckUrl || service.serviceUrl || 'Not configured'}
            </span>
          </div>
          <div className="detail-kv-row">
            <span className="detail-kv-label">Last Check &amp; Latency</span>
            <span className="detail-kv-value font-mono text-xs">
              {healthInfo?.lastHealthCheckAt
                ? `${formatTimestamp(healthInfo.lastHealthCheckAt)} • ${
                    healthInfo.responseTimeMs != null ? formatDurationMs(healthInfo.responseTimeMs) : '—'
                  }`
                : 'Not checked yet'}
            </span>
          </div>
          <div className="detail-kv-row" style={{ borderBottom: 'none', paddingBottom: 0 }}>
            <span className="detail-kv-label">Last Successful Check</span>
            <span className="detail-kv-value text-xs">
              {healthInfo?.lastSuccessfulCheckAt
                ? formatTimestamp(healthInfo.lastSuccessfulCheckAt)
                : '—'}
            </span>
          </div>
          <div className="detail-kv-row" style={{ borderBottom: 'none', paddingBottom: 0 }}>
            <span className="detail-kv-label">Last Error Message</span>
            <span
              className="detail-kv-value text-xs"
              style={{ color: healthInfo?.lastErrorMessage ? 'var(--status-danger)' : 'var(--text-muted)' }}
            >
              {healthInfo?.lastErrorMessage || 'None'}
            </span>
          </div>
        </div>
      </div>

      <HealthHistoryPanel
        serviceId={service.id}
        serviceName={service.serviceName}
        refreshToken={historyRefreshToken}
      />

      <div className="card">
        <div className="card-header">
          <h3 className="card-title">Anomalies for {service.serviceName}</h3>
        </div>
        <DataTable
          columns={columns}
          rows={anomalies}
          rowKey="anomalyId"
          emptyTitle="No anomalies for this service"
          emptyMessage="No latency, traffic, span, or error-rate anomalies have been flagged for this service."
        />
      </div>
    </div>
  );
}
