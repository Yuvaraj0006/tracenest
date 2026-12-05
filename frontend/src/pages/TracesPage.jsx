import { useCallback, useEffect, useMemo, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import {
  GitCompare,
  Play,
  RefreshCw,
  RotateCcw,
  Route as RouteIcon,
  Search,
  Trash2,
} from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import DataTable from '../components/common/DataTable';
import StatusBadge from '../components/common/StatusBadge';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import { tracesApi } from '../api/tracesApi';
import { servicesApi } from '../api/servicesApi';
import { isCanceledError } from '../api/client';
import {
  clearOnlyDemoData,
  generateDemoScenarioViaOtlp,
} from '../utils/demoOtlpGenerator';
import { formatDurationMs, formatTimestamp, truncateId } from '../utils/formatters';

const TIME_RANGE_MINUTES = {
  ALL: null,
  '15M': 15,
  '1H': 60,
  '6H': 360,
  '24H': 1440,
  '7D': 10080,
};

const KNOWN_ENVIRONMENTS = ['production', 'staging', 'development', 'qa'];

export default function TracesPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();

  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(20);
  const [pageData, setPageData] = useState(null);
  const [registeredServices, setRegisteredServices] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [demoBusy, setDemoBusy] = useState(false);

  const [query, setQuery] = useState(searchParams.get('q') || '');
  const [traceIdFilter, setTraceIdFilter] = useState(searchParams.get('traceId') || '');
  const [serviceFilter, setServiceFilter] = useState(searchParams.get('service') || 'ALL');
  const [statusFilter, setStatusFilter] = useState(searchParams.get('status') || 'ALL');
  const [envFilter, setEnvFilter] = useState(searchParams.get('environment') || 'ALL');
  const [timeRange, setTimeRange] = useState(searchParams.get('range') || 'ALL');
  const [methodFilter, setMethodFilter] = useState('ALL');
  const [minDurationMs, setMinDurationMs] = useState('');
  const [selectedForCompare, setSelectedForCompare] = useState([]);

  useEffect(() => {
    const controller = new AbortController();
    servicesApi
      .getAll(controller.signal)
      .then((list) => setRegisteredServices(list))
      .catch(() => {});
    return () => controller.abort();
  }, []);

  const loadTraces = useCallback(
    async (signal) => {
      setLoading(true);
      setError(null);
      try {
        const rangeMinutes = TIME_RANGE_MINUTES[timeRange] ?? null;
        const from =
          rangeMinutes != null
            ? new Date(Date.now() - rangeMinutes * 60_000).toISOString()
            : undefined;

        const res = await tracesApi.list(
          {
            page,
            size: pageSize,
            service: serviceFilter,
            traceId: traceIdFilter,
            status: statusFilter,
            environment: envFilter,
            from,
            q: query,
          },
          signal,
        );
        setPageData(res);
      } catch (err) {
        if (!isCanceledError(err)) {
          setError(err.message || 'Failed to load distributed traces.');
        }
      } finally {
        setLoading(false);
      }
    },
    [page, pageSize, serviceFilter, traceIdFilter, statusFilter, envFilter, timeRange, query],
  );

  useEffect(() => {
    const controller = new AbortController();
    const timer = setTimeout(() => {
      loadTraces(controller.signal);
    }, 150);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [loadTraces]);

  useEffect(() => {
    const urlQuery = searchParams.get('q');
    const urlService = searchParams.get('service');
    if (urlQuery !== null && urlQuery !== query) {
      setQuery(urlQuery);
      setPage(0);
    }
    if (urlService && urlService !== serviceFilter) {
      setServiceFilter(urlService);
      setPage(0);
    }
  }, [searchParams]); // eslint-disable-line react-hooks/exhaustive-deps

  const handleQueryChange = (value) => {
    setQuery(value);
    setPage(0);
    if (value.trim()) {
      setSearchParams({ q: value.trim() }, { replace: true });
    } else {
      setSearchParams({}, { replace: true });
    }
  };

  const handleGenerateDemoTrace = async () => {
    setDemoBusy(true);
    try {
      await generateDemoScenarioViaOtlp();
      setPage(0);
      await loadTraces();
    } catch (err) {
      setError(err.message || 'Failed to generate demo traces via OTLP.');
    } finally {
      setDemoBusy(false);
    }
  };

  const handleClearDemoData = async () => {
    setDemoBusy(true);
    try {
      await clearOnlyDemoData();
      setPage(0);
      await loadTraces();
    } catch (err) {
      setError(err.message || 'Failed to clear demo data.');
    } finally {
      setDemoBusy(false);
    }
  };

  const availableServices = useMemo(() => {
    const set = new Set();
    registeredServices.forEach((s) => {
      if (s.serviceName) set.add(s.serviceName);
    });
    (pageData?.content || []).forEach((t) => {
      if (t.serviceName) set.add(t.serviceName);
    });
    if (serviceFilter !== 'ALL') {
      set.add(serviceFilter);
    }
    return Array.from(set).sort();
  }, [registeredServices, pageData, serviceFilter]);

  const availableEnvironments = useMemo(() => {
    const set = new Set(KNOWN_ENVIRONMENTS);
    (pageData?.content || []).forEach((t) => {
      if (t.environment) set.add(t.environment);
    });
    if (envFilter !== 'ALL') {
      set.add(envFilter);
    }
    return Array.from(set).sort();
  }, [pageData, envFilter]);

  const rows = (pageData?.content || []).filter((trace) => {
    const matchesMethod =
      methodFilter === 'ALL' || String(trace.httpMethod).toUpperCase() === methodFilter;
    const minDur = Number(minDurationMs);
    const matchesDuration =
      minDurationMs === '' ||
      !Number.isFinite(minDur) ||
      (Number(trace.durationMs) || 0) >= minDur;
    return matchesMethod && matchesDuration;
  });

  const hasActiveFilters =
    Boolean(query.trim()) ||
    Boolean(traceIdFilter.trim()) ||
    serviceFilter !== 'ALL' ||
    statusFilter !== 'ALL' ||
    envFilter !== 'ALL' ||
    timeRange !== 'ALL' ||
    methodFilter !== 'ALL' ||
    minDurationMs !== '';

  const resetFilters = () => {
    handleQueryChange('');
    setTraceIdFilter('');
    setServiceFilter('ALL');
    setStatusFilter('ALL');
    setEnvFilter('ALL');
    setTimeRange('ALL');
    setMethodFilter('ALL');
    setMinDurationMs('');
    setPage(0);
  };

  const toggleCompareSelection = (traceId) => {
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
      return;
    }
    if (selectedForCompare.length === 1) {
      navigate(`/traces/compare?a=${encodeURIComponent(selectedForCompare[0])}`);
      return;
    }
    navigate('/traces/compare');
  };

  const columns = [
    {
      key: 'select',
      header: 'Cmp',
      render: (row) => {
        const checked = selectedForCompare.includes(row.traceId);
        return (
          <input
            type="checkbox"
            checked={checked}
            aria-label={`Select trace ${row.traceId} for comparison`}
            onClick={(e) => e.stopPropagation()}
            onChange={() => toggleCompareSelection(row.traceId)}
            style={{ cursor: 'pointer', accentColor: 'var(--accent-cyan)' }}
          />
        );
      },
    },
    {
      key: 'traceId',
      header: 'Trace ID',
      render: (row) => (
        <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexWrap: 'wrap' }}>
          <span className="mono" style={{ color: 'var(--accent-cyan)', fontWeight: 500 }} title={row.traceId}>
            {truncateId(row.traceId, 16)}
          </span>
          {row.demo ? <StatusBadge status="WARNING" label="DEMO DATA" /> : null}
        </div>
      ),
    },
    {
      key: 'serviceName',
      header: 'Service',
      render: (row) => <span style={{ fontWeight: 600 }}>{row.serviceName}</span>,
    },
    {
      key: 'environment',
      header: 'Env',
      render: (row) =>
        row.environment ? (
          <span className="badge badge-neutral">{row.environment}</span>
        ) : (
          <span style={{ color: 'var(--text-muted)' }}>—</span>
        ),
    },
    {
      key: 'endpoint',
      header: 'Endpoint',
      render: (row) => (
        <span className="mono">
          <span style={{ color: 'var(--text-secondary)', marginRight: 6 }}>{row.httpMethod}</span>
          {row.endpoint}
        </span>
      ),
    },
    {
      key: 'statusCode',
      header: 'HTTP Status',
      render: (row) => <StatusBadge status={String(row.statusCode)} />,
    },
    {
      key: 'durationMs',
      header: 'Duration',
      render: (row) => <span className="mono">{formatDurationMs(row.durationMs)}</span>,
    },
    {
      key: 'spanCount',
      header: 'Spans',
      render: (row) => <span className="badge badge-neutral">{row.spanCount ?? 0}</span>,
    },
    {
      key: 'timestamp',
      header: 'Timestamp',
      render: (row) => <span style={{ color: 'var(--text-secondary)' }}>{formatTimestamp(row.timestamp)}</span>,
    },
    {
      key: 'actions',
      header: 'Actions',
      render: (row) => (
        <div className="flex-row" style={{ gap: 6 }}>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={(e) => {
              e.stopPropagation();
              navigate(`/traces/${encodeURIComponent(row.traceId)}`);
            }}
          >
            Explore
          </button>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={(e) => {
              e.stopPropagation();
              navigate(`/critical-path/${encodeURIComponent(row.traceId)}`);
            }}
          >
            <RouteIcon size={13} /> Critical Path
          </button>
        </div>
      ),
    },
  ];

  return (
    <div>
      <PageHeader
        title="Distributed Traces"
        subtitle="Filter captured traces by service, trace ID, status, environment, and time window; compare traces and drill into span waterfalls."
        actions={
          <>
            <button
              type="button"
              className="btn btn-secondary"
              onClick={handleOpenCompare}
            >
              <GitCompare size={14} />
              {selectedForCompare.length === 2
                ? 'Compare Selected (2)'
                : selectedForCompare.length === 1
                  ? 'Compare (1 selected)'
                  : 'Compare Traces'}
            </button>
            <button
              type="button"
              className="btn btn-secondary"
              onClick={handleGenerateDemoTrace}
              disabled={demoBusy}
            >
              <Play size={14} /> {demoBusy ? 'Sending OTLP…' : 'Generate Demo Data'}
            </button>
            {(pageData?.content || []).some((t) => t.demo) ? (
              <button
                type="button"
                className="btn btn-secondary"
                onClick={handleClearDemoData}
                disabled={demoBusy}
              >
                <Trash2 size={14} /> Clear Demo Data
              </button>
            ) : null}
            <button type="button" className="btn btn-primary" onClick={() => loadTraces()}>
              <RefreshCw size={14} /> Refresh
            </button>
          </>
        }
      />

      <div className="filter-bar">
        <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
          <Search size={14} style={{ position: 'absolute', left: 10, color: 'var(--text-muted)' }} />
          <input
            type="search"
            className="input"
            style={{ paddingLeft: 32, minWidth: 210 }}
            placeholder="Search service or endpoint…"
            aria-label="Search traces"
            value={query}
            onChange={(e) => handleQueryChange(e.target.value)}
          />
        </div>

        <input
          type="text"
          className="input mono"
          style={{ width: 190 }}
          placeholder="Filter Trace ID…"
          aria-label="Filter by trace ID"
          value={traceIdFilter}
          onChange={(e) => {
            setTraceIdFilter(e.target.value);
            setPage(0);
          }}
        />

        <select
          className="select"
          value={serviceFilter}
          onChange={(e) => {
            setServiceFilter(e.target.value);
            setPage(0);
          }}
          aria-label="Filter by service"
        >
          <option value="ALL">All Services</option>
          {availableServices.map((svc) => (
            <option key={svc} value={svc}>
              {svc}
            </option>
          ))}
        </select>

        <select
          className="select"
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value);
            setPage(0);
          }}
          aria-label="Filter by HTTP status"
        >
          <option value="ALL">All Statuses</option>
          <option value="SUCCESS">Success (&lt; 400)</option>
          <option value="ERROR">Failed (&gt;= 400)</option>
          <option value="2XX">2xx Success</option>
          <option value="4XX">4xx Client Error</option>
          <option value="5XX">5xx Server Error</option>
        </select>

        <select
          className="select"
          value={timeRange}
          onChange={(e) => {
            setTimeRange(e.target.value);
            setPage(0);
          }}
          aria-label="Filter by time range"
        >
          <option value="ALL">All Time</option>
          <option value="15M">Last 15 minutes</option>
          <option value="1H">Last 1 hour</option>
          <option value="6H">Last 6 hours</option>
          <option value="24H">Last 24 hours</option>
          <option value="7D">Last 7 days</option>
        </select>

        <select
          className="select"
          value={envFilter}
          onChange={(e) => {
            setEnvFilter(e.target.value);
            setPage(0);
          }}
          aria-label="Filter by environment"
        >
          <option value="ALL">All Environments</option>
          {availableEnvironments.map((env) => (
            <option key={env} value={env}>
              {env}
            </option>
          ))}
        </select>

        <select
          className="select"
          value={methodFilter}
          onChange={(e) => setMethodFilter(e.target.value)}
          aria-label="Filter by HTTP method"
        >
          <option value="ALL">All Methods</option>
          <option value="GET">GET</option>
          <option value="POST">POST</option>
          <option value="PUT">PUT</option>
          <option value="DELETE">DELETE</option>
        </select>

        <input
          type="number"
          min="0"
          className="input"
          style={{ width: 130 }}
          placeholder="Min dur (ms)"
          aria-label="Minimum duration in ms"
          value={minDurationMs}
          onChange={(e) => setMinDurationMs(e.target.value)}
        />

        <select
          className="select"
          value={pageSize}
          onChange={(e) => {
            setPageSize(Number(e.target.value));
            setPage(0);
          }}
          aria-label="Page size"
        >
          <option value={10}>10 / page</option>
          <option value={20}>20 / page</option>
          <option value={50}>50 / page</option>
        </select>

        {hasActiveFilters ? (
          <button type="button" className="btn btn-secondary btn-sm" onClick={resetFilters}>
            <RotateCcw size={13} /> Clear Filters
          </button>
        ) : null}
      </div>

      <div className="card">
        {loading ? (
          <LoadingState message="Loading trace records…" />
        ) : error ? (
          <ErrorState title="Could not load traces" message={error} onRetry={() => loadTraces()} />
        ) : (
          <DataTable
            columns={columns}
            rows={rows}
            rowKey="traceId"
            onRowClick={(row) => navigate(`/traces/${encodeURIComponent(row.traceId)}`)}
            emptyTitle="No traces match your criteria"
            emptyMessage="Adjust filters, send traffic to instrumented endpoints, or trigger a demo trace to observe spans."
            emptyAction={
              hasActiveFilters ? (
                <button type="button" className="btn btn-secondary btn-sm" onClick={resetFilters}>
                  <RotateCcw size={13} /> Clear Filters
                </button>
              ) : (
                <button type="button" className="btn btn-primary btn-sm" onClick={handleGenerateDemoTrace}>
                  <Play size={13} /> Generate Demo Data
                </button>
              )
            }
            pagination={
              pageData
                ? {
                    page: pageData.number ?? page,
                    totalPages: pageData.totalPages ?? 1,
                    totalElements: pageData.totalElements ?? rows.length,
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
