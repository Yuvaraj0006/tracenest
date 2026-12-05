import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { AlertOctagon, AlertTriangle, BrainCircuit, Info, RefreshCw, Search, ShieldAlert } from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import MetricCard from '../components/common/MetricCard';
import DataTable from '../components/common/DataTable';
import StatusBadge from '../components/common/StatusBadge';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import { anomaliesApi } from '../api/anomaliesApi';
import { rcaApi } from '../api/rcaApi';
import { isCanceledError } from '../api/client';
import { formatTimestamp } from '../utils/formatters';

const SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'];
const ANOMALY_TYPES = [
  'LATENCY_SPIKE',
  'HIGH_ERROR_RATE',
  'TRAFFIC_SPIKE',
  'TRAFFIC_DROP',
  'SPAN_DURATION_ANOMALY',
];

export default function AnomaliesPage() {
  const navigate = useNavigate();

  const [page, setPage] = useState(0);
  const [pageData, setPageData] = useState(null);
  const [summary, setSummary] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [analyzingId, setAnalyzingId] = useState(null);

  const [serviceFilter, setServiceFilter] = useState('');
  const [severityFilter, setSeverityFilter] = useState('');
  const [typeFilter, setTypeFilter] = useState('');

  const loadAnomalies = useCallback(async (signal) => {
    setLoading(true);
    setError(null);
    try {
      const [listRes, summaryRes] = await Promise.all([
        anomaliesApi.list(
          {
            page,
            size: 15,
            serviceName: serviceFilter.trim() || undefined,
            severity: severityFilter || undefined,
            type: typeFilter || undefined,
          },
          signal
        ),
        anomaliesApi.getSummary(signal),
      ]);
      setPageData(listRes);
      setSummary(summaryRes);
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Failed to load anomalies.');
      }
    } finally {
      setLoading(false);
    }
  }, [page, serviceFilter, severityFilter, typeFilter]);

  useEffect(() => {
    const controller = new AbortController();
    loadAnomalies(controller.signal);
    return () => controller.abort();
  }, [loadAnomalies]);

  const handleRunRca = async (anomalyId, event) => {
    event.stopPropagation();
    setAnalyzingId(anomalyId);
    try {
      const incident = await rcaApi.analyzeAnomaly(anomalyId);
      navigate(`/rca?incidentId=${encodeURIComponent(incident.incidentId)}`);
    } catch (err) {
      setError(err.message || 'Failed to run Root Cause Analysis.');
    } finally {
      setAnalyzingId(null);
    }
  };

  const sevCounts = summary?.countsBySeverity || {};
  const columns = [
    {
      key: 'anomalyType',
      header: 'Anomaly Type',
      render: (row) => (
        <div>
          <div style={{ fontWeight: 600 }}>{row.anomalyType}</div>
          {row.operationName && (
            <div className="mono" style={{ fontSize: 11.5, color: 'var(--text-muted)' }}>
              op: {row.operationName}
            </div>
          )}
        </div>
      ),
    },
    {
      key: 'serviceName',
      header: 'Service',
      render: (row) => <span style={{ fontWeight: 600 }}>{row.serviceName}</span>,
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
        <div className="mono">
          <span style={{ fontWeight: 600 }}>
            {row.observedValue} {row.metricUnit}
          </span>
          <span style={{ color: 'var(--text-muted)', marginLeft: 6 }}>
            (base {row.expectedBaseline} {row.metricUnit})
          </span>
        </div>
      ),
    },
    {
      key: 'occurrenceCount',
      header: 'Occurrences',
      render: (row) => <span className="badge badge-neutral">{row.occurrenceCount ?? 1}x</span>,
    },
    {
      key: 'detectionTimestamp',
      header: 'Detected',
      render: (row) => (
        <span style={{ color: 'var(--text-secondary)' }}>{formatTimestamp(row.detectionTimestamp)}</span>
      ),
    },
    {
      key: 'actions',
      header: 'Root Cause',
      render: (row) => (
        <button
          type="button"
          className="btn btn-primary btn-sm"
          disabled={analyzingId === row.anomalyId}
          onClick={(e) => handleRunRca(row.anomalyId, e)}
        >
          <BrainCircuit size={13} />
          {analyzingId === row.anomalyId ? 'Analyzing…' : 'Investigate RCA'}
        </button>
      ),
    },
  ];

  return (
    <div>
      <PageHeader
        title="Anomaly Detection Alerts"
        subtitle="Statistical latency, error-rate, traffic volume, and operation-duration deviations detected across services."
        actions={
          <button type="button" className="btn btn-primary" onClick={() => loadAnomalies()}>
            <RefreshCw size={14} /> Refresh
          </button>
        }
      />

      <section className="metrics-grid" style={{ gridTemplateColumns: 'repeat(4, minmax(0, 1fr))' }}>
        <MetricCard
          label="Total Alerts"
          value={summary?.totalAnomalies ?? 0}
          hint={summary?.latestDetectedAt ? `Latest ${formatTimestamp(summary.latestDetectedAt)}` : 'No alerts recorded'}
          icon={AlertTriangle}
        />
        <MetricCard
          label="Critical Severity"
          value={sevCounts.CRITICAL ?? 0}
          hint="Immediate triage recommended"
          icon={AlertOctagon}
          tone={(sevCounts.CRITICAL ?? 0) > 0 ? 'danger' : 'success'}
        />
        <MetricCard
          label="High Severity"
          value={sevCounts.HIGH ?? 0}
          hint="Significant baseline deviation"
          icon={ShieldAlert}
          tone={(sevCounts.HIGH ?? 0) > 0 ? 'warning' : 'success'}
        />
        <MetricCard
          label="Medium / Low"
          value={(sevCounts.MEDIUM ?? 0) + (sevCounts.LOW ?? 0)}
          hint="Minor or localized shifts"
          icon={Info}
        />
      </section>

      <div className="filter-bar">
        <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
          <Search size={14} style={{ position: 'absolute', left: 10, color: 'var(--text-muted)' }} />
          <input
            type="search"
            className="input"
            style={{ paddingLeft: 32, minWidth: 220 }}
            placeholder="Exact service name…"
            value={serviceFilter}
            onChange={(e) => {
              setServiceFilter(e.target.value);
              setPage(0);
            }}
          />
        </div>

        <select
          className="select"
          value={severityFilter}
          onChange={(e) => {
            setSeverityFilter(e.target.value);
            setPage(0);
          }}
          aria-label="Filter by severity"
        >
          <option value="">All Severities</option>
          {SEVERITIES.map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>

        <select
          className="select"
          value={typeFilter}
          onChange={(e) => {
            setTypeFilter(e.target.value);
            setPage(0);
          }}
          aria-label="Filter by anomaly type"
        >
          <option value="">All Anomaly Types</option>
          {ANOMALY_TYPES.map((t) => (
            <option key={t} value={t}>
              {t}
            </option>
          ))}
        </select>
      </div>

      <div className="card">
        {loading ? (
          <LoadingState message="Loading anomaly alerts…" />
        ) : error ? (
          <ErrorState title="Could not load anomalies" message={error} onRetry={() => loadAnomalies()} />
        ) : (
          <DataTable
            columns={columns}
            rows={pageData?.content || []}
            rowKey="anomalyId"
            emptyTitle="No anomalies detected"
            emptyMessage="Detected anomalies appear once services accumulate sufficient baseline telemetry and exhibit statistical deviations."
            pagination={
              pageData
                ? {
                    page: pageData.number ?? page,
                    totalPages: pageData.totalPages ?? 1,
                    totalElements: pageData.totalElements ?? 0,
                    onPageChange: setPage,
                  }
                : null
            }
          />
        )}
      </div>
    </div>
  );
}
