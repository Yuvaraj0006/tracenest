import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Edit2, HeartPulse, Plus, RefreshCw, Search, Server, Trash2, X } from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import DataTable from '../components/common/DataTable';
import StatusBadge from '../components/common/StatusBadge';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import { servicesApi } from '../api/servicesApi';
import { tracesApi } from '../api/tracesApi';
import { isCanceledError } from '../api/client';
import { registerDemoServices } from '../utils/demoOtlpGenerator';
import { formatDurationMs, formatPercent, formatTimestamp } from '../utils/formatters';

const SERVICE_STATUSES = ['ACTIVE', 'DEGRADED', 'INACTIVE', 'MAINTENANCE'];

export default function ServicesPage() {
  const navigate = useNavigate();
  const [services, setServices] = useState([]);
  const [perfByName, setPerfByName] = useState({});
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [searchTerm, setSearchTerm] = useState('');
  const [statusFilter, setStatusFilter] = useState('ALL');

  const [modalOpen, setModalOpen] = useState(false);
  const [editingService, setEditingService] = useState(null);
  const [formState, setFormState] = useState({
    serviceName: '',
    serviceDescription: '',
    serviceStatus: 'ACTIVE',
    serviceUrl: '',
    healthCheckUrl: '',
  });
  const [formError, setFormError] = useState(null);
  const [healthUrlError, setHealthUrlError] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const [demoBusy, setDemoBusy] = useState(false);
  const [demoBanner, setDemoBanner] = useState(null);

  const loadServices = useCallback(async (signal) => {
    setLoading(true);
    setError(null);
    try {
      const [list, perf] = await Promise.all([
        servicesApi.getAll(signal),
        tracesApi.getServicesPerformance(signal).catch(() => []),
      ]);
      setServices(list);
      const map = {};
      for (const item of perf) {
        map[item.serviceName] = item;
      }
      setPerfByName(map);
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Failed to load registered services.');
      }
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    loadServices(controller.signal);
    return () => controller.abort();
  }, [loadServices]);

  const openCreateModal = () => {
    setEditingService(null);
    setFormState({
      serviceName: '',
      serviceDescription: '',
      serviceStatus: 'ACTIVE',
      serviceUrl: '',
      healthCheckUrl: '',
    });
    setFormError(null);
    setHealthUrlError(null);
    setModalOpen(true);
  };

  const openEditModal = (svc, event) => {
    event.stopPropagation();
    setEditingService(svc);
    setFormState({
      serviceName: svc.serviceName || '',
      serviceDescription: svc.serviceDescription || '',
      serviceStatus: svc.serviceStatus || 'ACTIVE',
      serviceUrl: svc.serviceUrl || '',
      healthCheckUrl: svc.healthCheckUrl || '',
    });
    setFormError(null);
    setHealthUrlError(null);
    setModalOpen(true);
  };

  const handleSubmit = async (event) => {
    event.preventDefault();
    setFormError(null);
    setHealthUrlError(null);
    if (!formState.serviceName.trim()) {
      setFormError('Service name is required.');
      return;
    }
    for (const [key, label, val] of [
      ['healthCheckUrl', 'Health-Check Endpoint URL', formState.healthCheckUrl],
      ['serviceUrl', 'Service Base URL', formState.serviceUrl],
    ]) {
      const trimmed = val.trim();
      if (trimmed) {
        try {
          const parsed = new URL(trimmed);
          if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
            const msg = `${label} must use http:// or https://.`;
            if (key === 'healthCheckUrl') {
              setHealthUrlError(msg);
            } else {
              setFormError(msg);
            }
            return;
          }
        } catch {
          const msg = `${label} must be a valid URL.`;
          if (key === 'healthCheckUrl') {
            setHealthUrlError(msg);
          } else {
            setFormError(msg);
          }
          return;
        }
      }
    }
    setSubmitting(true);
    try {
      if (editingService) {
        await servicesApi.update(editingService.id, formState);
      } else {
        await servicesApi.create(formState);
      }
      setModalOpen(false);
      await loadServices();
    } catch (err) {
      const msg = err.message || 'Failed to save service.';
      const isHealthUrlPolicyError =
        Boolean(formState.healthCheckUrl.trim()) &&
        /not allowed|HEALTH_MONITOR_|health-check|allowlist|metadata|localhost|loopback|credentials|valid hostname|invalid port|HTTP and HTTPS/i.test(
          msg,
        );
      if (isHealthUrlPolicyError) {
        setHealthUrlError(msg);
      } else {
        setFormError(msg);
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleDelete = async (svc, event) => {
    event.stopPropagation();
    if (!window.confirm(`Delete registered service "${svc.serviceName}"?`)) {
      return;
    }
    try {
      await servicesApi.remove(svc.id);
      await loadServices();
    } catch (err) {
      setError(err.message || 'Failed to delete service.');
    }
  };

  const handleRegisterDemoServices = async () => {
    setDemoBusy(true);
    setDemoBanner(null);
    setError(null);
    try {
      const res = await registerDemoServices();
      await loadServices();
      setDemoBanner(
        `Registered ${res.created} demo service(s) (order-service, payment-service, inventory-service) and ran live health probes. Offline targets report honest DOWN/UNKNOWN status.`,
      );
    } catch (err) {
      setError(err.message || 'Failed to register demo services.');
    } finally {
      setDemoBusy(false);
    }
  };

  const filtered = services.filter((svc) => {
    const matchesStatus = statusFilter === 'ALL' || String(svc.serviceStatus).toUpperCase() === statusFilter;
    const term = searchTerm.trim().toLowerCase();
    const matchesQuery =
      !term ||
      svc.serviceName?.toLowerCase().includes(term) ||
      svc.serviceDescription?.toLowerCase().includes(term);
    return matchesStatus && matchesQuery;
  });

  const columns = [
    {
      key: 'serviceName',
      header: 'Service Name',
      render: (row) => (
        <div style={{ display: 'flex', alignItems: 'center', gap: 9 }}>
          <Server size={15} color="var(--accent-cyan)" />
          <span style={{ fontWeight: 600 }}>{row.serviceName}</span>
          {row.demo ? <StatusBadge status="WARNING" label="DEMO DATA" /> : null}
        </div>
      ),
    },
    {
      key: 'serviceStatus',
      header: 'Registry',
      render: (row) => <StatusBadge status={row.serviceStatus} />,
    },
    {
      key: 'healthStatus',
      header: 'Live Health',
      render: (row) => (
        <div className="flex-row" style={{ gap: 6, whiteSpace: 'nowrap' }}>
          <StatusBadge status={row.healthStatus || 'UNKNOWN'} />
          {row.healthResponseTimeMs != null ? (
            <span className="mono text-xs text-muted">{formatDurationMs(row.healthResponseTimeMs)}</span>
          ) : null}
        </div>
      ),
    },
    {
      key: 'serviceDescription',
      header: 'Description',
      render: (row) => (
        <span style={{ color: 'var(--text-secondary)' }}>
          {row.serviceDescription || 'No description provided'}
        </span>
      ),
    },
    {
      key: 'perfAvg',
      header: 'Avg Latency',
      render: (row) => {
        const p = perfByName[row.serviceName];
        return p && p.totalRequests > 0 ? (
          <span className="mono">{formatDurationMs(p.averageResponseTimeMs)}</span>
        ) : (
          <span style={{ color: 'var(--text-muted)' }}>No traces</span>
        );
      },
    },
    {
      key: 'perfErr',
      header: 'Error Rate',
      render: (row) => {
        const p = perfByName[row.serviceName];
        return p && p.totalRequests > 0 ? (
          <span className="mono">{formatPercent(p.errorPercentage)}</span>
        ) : (
          <span style={{ color: 'var(--text-muted)' }}>—</span>
        );
      },
    },
    {
      key: 'createdAt',
      header: 'Registered',
      render: (row) => <span style={{ color: 'var(--text-secondary)' }}>{formatTimestamp(row.createdAt)}</span>,
    },
    {
      key: 'actions',
      header: 'Actions',
      render: (row) => (
        <div style={{ display: 'flex', gap: 8 }}>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={(e) => openEditModal(row, e)}
            aria-label={`Edit ${row.serviceName}`}
          >
            <Edit2 size={13} /> Edit
          </button>
          <button
            type="button"
            className="btn btn-danger btn-sm"
            onClick={(e) => handleDelete(row, e)}
            aria-label={`Delete ${row.serviceName}`}
          >
            <Trash2 size={13} />
          </button>
        </div>
      ),
    },
  ];

  return (
    <div>
      <PageHeader
        title="Monitored Microservices"
        subtitle="Manage registered services, health lifecycle status, and inspect per-service performance."
        actions={
          <>
            <Link to="/health" className="btn btn-secondary">
              <HeartPulse size={14} /> Service Health
            </Link>
            <button
              type="button"
              className="btn btn-secondary"
              onClick={handleRegisterDemoServices}
              disabled={demoBusy}
            >
              <Server size={14} /> {demoBusy ? 'Registering…' : 'Register Demo Services'}
            </button>
            <button type="button" className="btn btn-secondary" onClick={() => loadServices()}>
              <RefreshCw size={14} /> Refresh
            </button>
            <button type="button" className="btn btn-primary" onClick={openCreateModal}>
              <Plus size={15} /> Register Service
            </button>
          </>
        }
      />

      {demoBanner ? (
        <div
          className="card card-padded"
          style={{ marginBottom: 14, borderColor: 'var(--accent-cyan)', fontSize: 13 }}
        >
          {demoBanner}
        </div>
      ) : null}

      <div className="filter-bar">
        <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
          <Search size={14} style={{ position: 'absolute', left: 10, color: 'var(--text-muted)' }} />
          <input
            type="search"
            className="input"
            style={{ paddingLeft: 32, minWidth: 240 }}
            placeholder="Filter by name or description…"
            value={searchTerm}
            onChange={(e) => setSearchTerm(e.target.value)}
          />
        </div>
        <select
          className="select"
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          aria-label="Filter by service status"
        >
          <option value="ALL">All Statuses</option>
          {SERVICE_STATUSES.map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>
      </div>

      <div className="card">
        {loading ? (
          <LoadingState message="Loading registered services…" />
        ) : error ? (
          <ErrorState title="Could not load services" message={error} onRetry={() => loadServices()} />
        ) : (
          <DataTable
            columns={columns}
            rows={filtered}
            rowKey="id"
            onRowClick={(row) => navigate(`/services/${encodeURIComponent(row.id)}`)}
            emptyTitle="No services registered"
            emptyMessage="Register your first microservice to track live performance metrics and anomalies."
            emptyAction={
              <button type="button" className="btn btn-primary btn-sm" onClick={openCreateModal}>
                <Plus size={14} /> Register Service
              </button>
            }
          />
        )}
      </div>

      {modalOpen && (
        <div className="modal-overlay" role="dialog" aria-modal="true">
          <div className="modal-panel">
            <div className="modal-header">
              <h3 className="card-title">
                {editingService ? `Edit ${editingService.serviceName}` : 'Register Microservice'}
              </h3>
              <button type="button" className="icon-btn" onClick={() => setModalOpen(false)}>
                <X size={16} />
              </button>
            </div>
            <form onSubmit={handleSubmit} noValidate>
              <div className="modal-body">
                {formError && (
                  <div
                    style={{
                      padding: '10px 12px',
                      borderRadius: 'var(--radius-sm)',
                      backgroundColor: 'var(--status-danger-soft)',
                      color: '#fca5a5',
                      fontSize: 12.5,
                    }}
                  >
                    {formError}
                  </div>
                )}

                <div className="form-field">
                  <label className="form-label" htmlFor="svc-name">
                    Service Name *
                  </label>
                  <input
                    id="svc-name"
                    className="input"
                    required
                    placeholder="e.g. payment-service"
                    value={formState.serviceName}
                    onChange={(e) => setFormState((prev) => ({ ...prev, serviceName: e.target.value }))}
                  />
                </div>

                <div className="form-field">
                  <label className="form-label" htmlFor="svc-status">
                    Status *
                  </label>
                  <select
                    id="svc-status"
                    className="select"
                    value={formState.serviceStatus}
                    onChange={(e) => setFormState((prev) => ({ ...prev, serviceStatus: e.target.value }))}
                  >
                    {SERVICE_STATUSES.map((s) => (
                      <option key={s} value={s}>
                        {s}
                      </option>
                    ))}
                  </select>
                </div>

                <div className="form-field">
                  <label className="form-label" htmlFor="svc-health-url">
                    Health-Check Endpoint URL
                  </label>
                  <input
                    id="svc-health-url"
                    type="url"
                    className="input"
                    aria-invalid={Boolean(healthUrlError)}
                    aria-describedby={healthUrlError ? 'svc-health-url-error' : undefined}
                    placeholder="e.g. http://order-service:8081/actuator/health"
                    value={formState.healthCheckUrl}
                    onChange={(e) => {
                      setHealthUrlError(null);
                      setFormState((prev) => ({ ...prev, healthCheckUrl: e.target.value }));
                    }}
                  />
                  {healthUrlError ? (
                    <div
                      id="svc-health-url-error"
                      role="alert"
                      data-testid="health-url-field-error"
                      style={{
                        color: '#fca5a5',
                        backgroundColor: 'var(--status-danger-soft)',
                        padding: '8px 10px',
                        borderRadius: 'var(--radius-sm)',
                        fontSize: 12,
                      }}
                    >
                      {healthUrlError}
                    </div>
                  ) : null}
                </div>

                <div className="form-field">
                  <label className="form-label" htmlFor="svc-url">
                    Service Base URL
                  </label>
                  <input
                    id="svc-url"
                    type="url"
                    className="input"
                    placeholder="e.g. http://localhost:8080/api"
                    value={formState.serviceUrl}
                    onChange={(e) => setFormState((prev) => ({ ...prev, serviceUrl: e.target.value }))}
                  />
                </div>

                <div className="form-field">
                  <label className="form-label" htmlFor="svc-desc">
                    Description
                  </label>
                  <textarea
                    id="svc-desc"
                    className="textarea"
                    rows={3}
                    placeholder="What domain responsibility does this microservice handle?"
                    value={formState.serviceDescription}
                    onChange={(e) =>
                      setFormState((prev) => ({ ...prev, serviceDescription: e.target.value }))
                    }
                  />
                </div>
              </div>
              <div className="modal-footer">
                <button
                  type="button"
                  className="btn btn-secondary"
                  onClick={() => setModalOpen(false)}
                >
                  Cancel
                </button>
                <button type="submit" className="btn btn-primary" disabled={submitting}>
                  {submitting ? 'Saving…' : editingService ? 'Save Changes' : 'Create Service'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
