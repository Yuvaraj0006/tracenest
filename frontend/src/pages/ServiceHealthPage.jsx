import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  HeartPulse,
  HelpCircle,
  Play,
  RefreshCw,
  Search,
  Server,
  XCircle,
} from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import MetricCard from '../components/common/MetricCard';
import DataTable from '../components/common/DataTable';
import StatusBadge from '../components/common/StatusBadge';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import HealthHistoryPanel from '../components/health/HealthHistoryPanel';
import { healthApi } from '../api/healthApi';
import { isCanceledError } from '../api/client';
import { formatDurationMs, formatTimestamp } from '../utils/formatters';

const HEALTH_STATUSES = ['UP', 'DOWN', 'DEGRADED', 'UNKNOWN'];

export default function ServiceHealthPage() {
  const navigate = useNavigate();

  const [services, setServices] = useState([]);
  const [summary, setSummary] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [checkingAll, setCheckingAll] = useState(false);
  const [checkingIds, setCheckingIds] = useState(() => new Set());
  const [searchTerm, setSearchTerm] = useState('');
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [historyServiceId, setHistoryServiceId] = useState('');
  const [historyRefreshToken, setHistoryRefreshToken] = useState(0);

  const loadHealthData = useCallback(async (signal) => {
    setLoading(true);
    setError(null);
    try {
      const [list, sum] = await Promise.all([
        healthApi.getServicesHealth(signal),
        healthApi.getHealthSummary(signal),
      ]);
      setServices(list);
      setSummary(sum);
      setHistoryServiceId((prev) => prev || list[0]?.serviceId || '');
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Failed to load service health telemetry.');
      }
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    loadHealthData(controller.signal);
    return () => controller.abort();
  }, [loadHealthData]);

  const handleCheckAll = async () => {
    setCheckingAll(true);
    setError(null);
    try {
      const updated = await healthApi.checkAllServicesHealth();
      setServices(updated);
      const sum = await healthApi.getHealthSummary();
      setSummary(sum);
      setHistoryRefreshToken((n) => n + 1);
    } catch (err) {
      setError(err.message || 'Failed to check service health.');
    } finally {
      setCheckingAll(false);
    }
  };

  const handleCheckSingle = async (serviceId, event) => {
    event.stopPropagation();
    setCheckingIds((prev) => {
      const next = new Set(prev);
      next.add(serviceId);
      return next;
    });

    try {
      const updated = await healthApi.checkServiceHealth(serviceId);
      setServices((prev) =>
        prev.map((svc) => (svc.serviceId === serviceId ? updated : svc)),
      );
      const sum = await healthApi.getHealthSummary();
      setSummary(sum);
      setHistoryServiceId(serviceId);
      setHistoryRefreshToken((n) => n + 1);
    } catch (err) {
      setError(err.message || 'Manual health check failed.');
    } finally {
      setCheckingIds((prev) => {
        const next = new Set(prev);
        next.delete(serviceId);
        return next;
      });
    }
  };

  const filtered = services.filter((svc) => {
    const matchesStatus =
      statusFilter === 'ALL' || String(svc.healthStatus).toUpperCase() === statusFilter;
    const term = searchTerm.trim().toLowerCase();
    const matchesQuery =
      !term ||
      svc.serviceName?.toLowerCase().includes(term) ||
      svc.targetHealthUrl?.toLowerCase().includes(term) ||
      svc.lastErrorMessage?.toLowerCase().includes(term);
    return matchesStatus && matchesQuery;
  });

  const columns = [
    {
      key: 'serviceName',
      header: 'Service',
      render: (row) => (
        <div style={{ display: 'flex', alignItems: 'center', gap: 9 }}>
          <HeartPulse size={15} color="var(--accent-cyan)" />
          <div>
            <div style={{ fontWeight: 600 }}>{row.serviceName}</div>
            <div className="text-xs text-muted">{row.serviceStatus}</div>
          </div>
        </div>
      ),
    },
    {
      key: 'targetHealthUrl',
      header: 'Health Endpoint',
      render: (row) => (
        <span className="mono text-xs" style={{ color: row.targetHealthUrl ? 'var(--text-secondary)' : 'var(--text-muted)' }}>
          {row.targetHealthUrl || 'Not configured'}
        </span>
      ),
    },
    {
      key: 'healthStatus',
      header: 'Health',
      render: (row) => <StatusBadge status={row.healthStatus || 'UNKNOWN'} />,
    },
    {
      key: 'responseTimeMs',
      header: 'Latency',
      render: (row) => (
        <span className="mono">
          {row.responseTimeMs != null ? formatDurationMs(row.responseTimeMs) : '—'}
        </span>
      ),
    },
    {
      key: 'lastHealthCheckAt',
      header: 'Last Checked',
      render: (row) => (
        <span style={{ color: 'var(--text-secondary)' }}>
          {row.lastHealthCheckAt ? formatTimestamp(row.lastHealthCheckAt) : 'Never'}
        </span>
      ),
    },
    {
      key: 'lastSuccessfulCheckAt',
      header: 'Last Healthy',
      render: (row) => (
        <span style={{ color: 'var(--text-secondary)' }}>
          {row.lastSuccessfulCheckAt ? formatTimestamp(row.lastSuccessfulCheckAt) : '—'}
        </span>
      ),
    },
    {
      key: 'lastErrorMessage',
      header: 'Diagnostics / Error',
      render: (row) => (
        <span
          className="text-xs"
          style={{ color: row.lastErrorMessage ? 'var(--status-danger)' : 'var(--text-muted)' }}
          title={row.lastErrorMessage || undefined}
        >
          {row.lastErrorMessage || '—'}
        </span>
      ),
    },
    {
      key: 'actions',
      header: 'Check',
      render: (row) => {
        const isBusy = checkingIds.has(row.serviceId);
        return (
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={(e) => handleCheckSingle(row.serviceId, e)}
            disabled={isBusy || checkingAll}
            aria-label={`Check health for ${row.serviceName}`}
          >
            <Play size={12} />
            {isBusy ? 'Checking…' : 'Check Now'}
          </button>
        );
      },
    },
  ];

  const total = summary?.totalServices ?? services.length;
  const upCount = summary?.upCount ?? 0;
  const downCount = summary?.downCount ?? 0;
  const degradedCount = summary?.degradedCount ?? 0;
  const unknownCount = summary?.unknownCount ?? 0;

  return (
    <div>
      <PageHeader
        title="Service Health Monitoring"
        subtitle="Live active health probing, latency measurement, and availability status across registered microservices."
        actions={
          <>
            <Link to="/services" className="btn btn-secondary">
              <Server size={14} /> Service Registry
            </Link>
            <button type="button" className="btn btn-secondary" onClick={() => loadHealthData()}>
              <RefreshCw size={14} /> Refresh
            </button>
            <button
              type="button"
              className="btn btn-primary"
              onClick={handleCheckAll}
              disabled={checkingAll || loading || services.length === 0}
            >
              <Activity size={14} /> {checkingAll ? 'Checking All…' : 'Check All Services'}
            </button>
          </>
        }
      />

      <section className="metrics-grid cols-5">
        <MetricCard
          label="Registered Services"
          value={total}
          hint={summary?.evaluatedAt ? `Updated ${formatTimestamp(summary.evaluatedAt)}` : 'Monitored registry'}
          icon={Server}
        />
        <MetricCard
          label="Healthy (UP)"
          value={upCount}
          hint="Verified passing probes"
          icon={CheckCircle2}
          tone="success"
        />
        <MetricCard
          label="Unavailable (DOWN)"
          value={downCount}
          hint="Unreachable or failed checks"
          icon={XCircle}
          tone={downCount > 0 ? 'danger' : 'neutral'}
        />
        <MetricCard
          label="Degraded"
          value={degradedCount}
          hint="Responding with warning/degraded state"
          icon={AlertTriangle}
          tone={degradedCount > 0 ? 'warning' : 'neutral'}
        />
        <MetricCard
          label="Unknown"
          value={unknownCount}
          hint="Unchecked or missing URL"
          icon={HelpCircle}
        />
      </section>

      <div className="filter-bar">
        <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
          <Search size={14} style={{ position: 'absolute', left: 10, color: 'var(--text-muted)' }} />
          <input
            type="search"
            className="input"
            style={{ paddingLeft: 32, minWidth: 260 }}
            placeholder="Filter by service name, endpoint, or error…"
            value={searchTerm}
            onChange={(e) => setSearchTerm(e.target.value)}
          />
        </div>

        <select
          className="select"
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          aria-label="Filter by health status"
        >
          <option value="ALL">All Health States</option>
          {HEALTH_STATUSES.map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>
      </div>

      <div className="card">
        {loading ? (
          <LoadingState message="Loading service health statuses…" />
        ) : error ? (
          <ErrorState
            title="Could not load service health"
            message={error}
            onRetry={() => loadHealthData()}
          />
        ) : (
          <DataTable
            columns={columns}
            rows={filtered}
            rowKey="serviceId"
            onRowClick={(row) => navigate(`/services/${encodeURIComponent(row.serviceId)}`)}
            emptyTitle="No services registered for health monitoring"
            emptyMessage="Register a microservice with an explicit health-check URL to monitor live availability and latency."
            emptyAction={
              <Link to="/services" className="btn btn-primary btn-sm">
                <Server size={14} /> Go to Service Registry
              </Link>
            }
          />
        )}
      </div>

      {services.length > 0 ? (
        <div style={{ marginTop: 18 }}>
          <div className="filter-bar" style={{ marginBottom: 10 }}>
            <select
              className="select"
              value={historyServiceId}
              onChange={(e) => setHistoryServiceId(e.target.value)}
              aria-label="Select service health history"
            >
              {services.map((svc) => (
                <option key={svc.serviceId} value={svc.serviceId}>
                  History: {svc.serviceName} ({svc.healthStatus})
                </option>
              ))}
            </select>
          </div>
          <HealthHistoryPanel
            serviceId={historyServiceId}
            serviceName={services.find((s) => s.serviceId === historyServiceId)?.serviceName}
            refreshToken={historyRefreshToken}
          />
        </div>
      ) : null}
    </div>
  );
}
