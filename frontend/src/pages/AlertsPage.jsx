import { useCallback, useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  AlertOctagon,
  AlertTriangle,
  Bell,
  BellOff,
  Check,
  CheckCheck,
  CheckCircle2,
  Edit2,
  Play,
  Plus,
  Power,
  RefreshCw,
  Search,
  ShieldAlert,
  Sliders,
  Trash2,
  X,
} from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import MetricCard from '../components/common/MetricCard';
import DataTable from '../components/common/DataTable';
import StatusBadge from '../components/common/StatusBadge';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import { alertsApi } from '../api/alertsApi';
import { notificationsApi } from '../api/notificationsApi';
import { servicesApi } from '../api/servicesApi';
import { isCanceledError } from '../api/client';
import { formatTimestamp, truncateId } from '../utils/formatters';

const CONDITION_TYPES = [
  { value: 'SERVICE_DOWN', label: 'Service DOWN Status', requiresNumericThreshold: false, defaultThreshold: 1 },
  { value: 'SERVICE_DEGRADED', label: 'Service DEGRADED Status', requiresNumericThreshold: false, defaultThreshold: 1 },
  { value: 'HIGH_SERVICE_RESPONSE_TIME', label: 'High Health Check Latency (ms)', requiresNumericThreshold: true, defaultThreshold: 500 },
  { value: 'HIGH_ERROR_RATE', label: 'High Trace Error Rate (%)', requiresNumericThreshold: true, defaultThreshold: 10 },
  { value: 'HIGH_REQUEST_LATENCY', label: 'High Request Latency (ms)', requiresNumericThreshold: true, defaultThreshold: 500 },
  { value: 'CRITICAL_ANOMALY', label: 'Critical Anomaly Detected', requiresNumericThreshold: false, defaultThreshold: 1 },
];

const SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'];
const ALERT_STATUSES = ['ACTIVE', 'ACKNOWLEDGED', 'RESOLVED'];

function formatAlertStatusBadge(status) {
  if (status === 'ACTIVE') return <StatusBadge status="CRITICAL" label="ACTIVE" />;
  if (status === 'ACKNOWLEDGED') return <StatusBadge status="INFO" label="ACKNOWLEDGED" />;
  return <StatusBadge status="RESOLVED" label={status || 'RESOLVED'} />;
}

export default function AlertsPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const initialTab = searchParams.get('tab');
  const [activeTab, setActiveTab] = useState(
    ['alerts', 'notifications', 'rules'].includes(initialTab) ? initialTab : 'alerts',
  );

  const [summary, setSummary] = useState(null);
  const [alertsPage, setAlertsPage] = useState(0);
  const [alertsData, setAlertsData] = useState(null);
  const [notificationsPage, setNotificationsPage] = useState(0);
  const [notificationsData, setNotificationsData] = useState(null);
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [rules, setRules] = useState([]);
  const [services, setServices] = useState([]);

  const [statusFilter, setStatusFilter] = useState('');
  const [severityFilter, setSeverityFilter] = useState('');
  const [serviceFilter, setServiceFilter] = useState('');

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [actionBanner, setActionBanner] = useState(null);
  const [busyActionId, setBusyActionId] = useState(null);
  const [evaluating, setEvaluating] = useState(false);

  const [ruleModalOpen, setRuleModalOpen] = useState(false);
  const [editingRule, setEditingRule] = useState(null);
  const [ruleFormError, setRuleFormError] = useState(null);
  const [savingRule, setSavingRule] = useState(false);
  const [ruleForm, setRuleForm] = useState({
    ruleName: '',
    description: '',
    conditionType: 'SERVICE_DOWN',
    targetServiceName: '',
    thresholdValue: '1',
    evaluationIntervalSeconds: '60',
    cooldownSeconds: '300',
    severity: 'CRITICAL',
    enabled: true,
  });

  const loadWorkspace = useCallback(async (signal) => {
    setLoading(true);
    setError(null);
    try {
      const notifPromise = unreadOnly
        ? notificationsApi.listUnread({ page: notificationsPage, size: 15 }, signal)
        : notificationsApi.list({ page: notificationsPage, size: 15 }, signal);

      const [sumRes, alertsRes, notifRes, rulesRes, svcsRes] = await Promise.all([
        alertsApi.getSummary(signal),
        alertsApi.listAlerts(
          {
            page: alertsPage,
            size: 15,
            status: statusFilter || undefined,
            severity: severityFilter || undefined,
            serviceName: serviceFilter.trim() || undefined,
          },
          signal,
        ),
        notifPromise,
        alertsApi.listRules(signal),
        servicesApi.getAll(signal).catch(() => []),
      ]);

      setSummary(sumRes);
      setAlertsData(alertsRes);
      setNotificationsData(notifRes);
      setRules(rulesRes);
      setServices(svcsRes);
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Failed to load alerts, rules, and notifications.');
      }
    } finally {
      setLoading(false);
    }
  }, [alertsPage, notificationsPage, unreadOnly, statusFilter, severityFilter, serviceFilter]);

  useEffect(() => {
    const controller = new AbortController();
    loadWorkspace(controller.signal);
    return () => controller.abort();
  }, [loadWorkspace]);

  const handleTabChange = (nextTab) => {
    setActiveTab(nextTab);
    setSearchParams({ tab: nextTab }, { replace: true });
  };

  const handleEvaluateRules = async () => {
    setEvaluating(true);
    setError(null);
    try {
      const res = await alertsApi.evaluateNow();
      setActionBanner(
        `Evaluated ${res.rulesEvaluated} rule(s): ${res.alertsCreated} created, ${res.alertsResolved} resolved, ${res.notificationsCreated} notification(s) dispatched.`,
      );
      await loadWorkspace();
    } catch (err) {
      setError(err.message || 'Rule evaluation failed.');
    } finally {
      setEvaluating(false);
    }
  };

  const handleAcknowledge = async (alertId) => {
    setBusyActionId(alertId);
    try {
      await alertsApi.acknowledgeAlert(alertId, { actor: 'sre-console' });
      await loadWorkspace();
    } catch (err) {
      setError(err.message || 'Failed to acknowledge alert.');
    } finally {
      setBusyActionId(null);
    }
  };

  const handleResolve = async (alertId) => {
    setBusyActionId(alertId);
    try {
      await alertsApi.resolveAlert(alertId, { note: 'Resolved via TraceNest dashboard' });
      await loadWorkspace();
    } catch (err) {
      setError(err.message || 'Failed to resolve alert.');
    } finally {
      setBusyActionId(null);
    }
  };

  const handleMarkNotificationRead = async (notifId) => {
    setBusyActionId(notifId);
    try {
      await notificationsApi.markRead(notifId);
      await loadWorkspace();
    } catch (err) {
      setError(err.message || 'Failed to mark notification as read.');
    } finally {
      setBusyActionId(null);
    }
  };

  const handleMarkAllRead = async () => {
    setBusyActionId('read-all');
    try {
      const res = await notificationsApi.markAllRead();
      setActionBanner(`Marked ${res.updatedCount ?? 0} notification(s) as read.`);
      await loadWorkspace();
    } catch (err) {
      setError(err.message || 'Failed to mark notifications as read.');
    } finally {
      setBusyActionId(null);
    }
  };

  const openCreateRuleModal = () => {
    setEditingRule(null);
    setRuleForm({
      ruleName: '',
      description: '',
      conditionType: 'SERVICE_DOWN',
      targetServiceName: '',
      thresholdValue: '1',
      evaluationIntervalSeconds: '60',
      cooldownSeconds: '300',
      severity: 'CRITICAL',
      enabled: true,
    });
    setRuleFormError(null);
    setRuleModalOpen(true);
  };

  const openEditRuleModal = (rule) => {
    setEditingRule(rule);
    setRuleForm({
      ruleName: rule.ruleName || '',
      description: rule.description || '',
      conditionType: rule.conditionType || 'SERVICE_DOWN',
      targetServiceName: rule.targetServiceName || '',
      thresholdValue: String(rule.thresholdValue ?? 1),
      evaluationIntervalSeconds: String(rule.evaluationIntervalSeconds ?? 60),
      cooldownSeconds: String(rule.cooldownSeconds ?? 300),
      severity: rule.severity || 'HIGH',
      enabled: Boolean(rule.enabled),
    });
    setRuleFormError(null);
    setRuleModalOpen(true);
  };

  const handleConditionTypeChange = (nextType) => {
    const meta = CONDITION_TYPES.find((c) => c.value === nextType);
    setRuleForm((prev) => ({
      ...prev,
      conditionType: nextType,
      thresholdValue: String(meta?.defaultThreshold ?? 1),
    }));
  };

  const handleSaveRule = async (e) => {
    e.preventDefault();
    setRuleFormError(null);
    setSavingRule(true);

    const payload = {
      ruleName: ruleForm.ruleName.trim(),
      description: ruleForm.description.trim() || null,
      conditionType: ruleForm.conditionType,
      targetServiceName: ruleForm.targetServiceName.trim() || null,
      thresholdValue: ruleForm.thresholdValue === '' ? null : Number(ruleForm.thresholdValue),
      evaluationIntervalSeconds: Number(ruleForm.evaluationIntervalSeconds) || 60,
      cooldownSeconds: ruleForm.cooldownSeconds === '' ? 300 : Number(ruleForm.cooldownSeconds),
      severity: ruleForm.severity,
      enabled: Boolean(ruleForm.enabled),
    };

    try {
      if (editingRule) {
        await alertsApi.updateRule(editingRule.id, payload);
      } else {
        await alertsApi.createRule(payload);
      }
      setRuleModalOpen(false);
      await loadWorkspace();
    } catch (err) {
      setRuleFormError(err.message || 'Unable to save alert rule.');
    } finally {
      setSavingRule(false);
    }
  };

  const handleToggleRule = async (rule) => {
    setBusyActionId(rule.id);
    try {
      await alertsApi.toggleRule(rule.id, !rule.enabled);
      await loadWorkspace();
    } catch (err) {
      setError(err.message || 'Unable to toggle rule.');
    } finally {
      setBusyActionId(null);
    }
  };

  const handleDeleteRule = async (rule) => {
    if (!window.confirm(`Delete alert rule "${rule.ruleName}"?`)) {
      return;
    }
    setBusyActionId(rule.id);
    try {
      await alertsApi.deleteRule(rule.id);
      await loadWorkspace();
    } catch (err) {
      setError(err.message || 'Unable to delete alert rule.');
    } finally {
      setBusyActionId(null);
    }
  };

  const alertColumns = [
    {
      key: 'title',
      header: 'Alert / Rule',
      render: (row) => (
        <div>
          <div className="flex-row" style={{ gap: 6, flexWrap: 'wrap' }}>
            <span style={{ fontWeight: 600 }}>{row.title}</span>
            {row.demo ? <StatusBadge status="WARNING" label="DEMO DATA" /> : null}
          </div>
          <div className="text-xs text-muted" style={{ maxWidth: 360 }}>
            {row.message}
          </div>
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
      key: 'status',
      header: 'Lifecycle',
      render: (row) => formatAlertStatusBadge(row.status),
    },
    {
      key: 'observedValue',
      header: 'Observed',
      render: (row) => (
        <span className="mono text-xs">
          {row.observedValue != null ? `${row.observedValue} ${row.metricUnit || ''}` : '—'}
          {row.occurrenceCount > 1 ? ` (×${row.occurrenceCount})` : ''}
        </span>
      ),
    },
    {
      key: 'lastTriggeredAt',
      header: 'Last Triggered',
      render: (row) => (
        <span className="text-xs" style={{ color: 'var(--text-secondary)' }}>
          {formatTimestamp(row.lastTriggeredAt || row.createdAt)}
        </span>
      ),
    },
    {
      key: 'actions',
      header: 'Actions',
      render: (row) => {
        const busy = busyActionId === row.id;
        return (
          <div className="flex-row" style={{ gap: 6 }}>
            {row.status === 'ACTIVE' ? (
              <button
                type="button"
                className="btn btn-secondary btn-sm"
                disabled={busy}
                onClick={() => handleAcknowledge(row.id)}
              >
                <Check size={12} /> Ack
              </button>
            ) : null}
            {row.status !== 'RESOLVED' ? (
              <button
                type="button"
                className="btn btn-primary btn-sm"
                disabled={busy}
                onClick={() => handleResolve(row.id)}
              >
                <CheckCircle2 size={12} /> Resolve
              </button>
            ) : (
              <span className="text-xs text-muted">
                {row.resolvedAt ? `Resolved ${formatTimestamp(row.resolvedAt)}` : 'Resolved'}
              </span>
            )}
          </div>
        );
      },
    },
  ];

  const notificationColumns = [
    {
      key: 'title',
      header: 'Notification',
      render: (row) => (
        <div>
          <div className="flex-row" style={{ gap: 6 }}>
            {!row.read ? (
              <span
                style={{
                  width: 7,
                  height: 7,
                  borderRadius: '50%',
                  backgroundColor: 'var(--accent-cyan)',
                  display: 'inline-block',
                }}
                title="Unread"
              />
            ) : null}
            <span style={{ fontWeight: row.read ? 500 : 700 }}>{row.title}</span>
          </div>
          <div className="text-xs text-muted" style={{ maxWidth: 420 }}>
            {row.message}
          </div>
        </div>
      ),
    },
    {
      key: 'severity',
      header: 'Severity',
      render: (row) => <StatusBadge status={row.severity} />,
    },
    {
      key: 'eventType',
      header: 'Event',
      render: (row) => (
        <StatusBadge
          status={row.eventType === 'ALERT_RESOLVED' ? 'RESOLVED' : 'WARNING'}
          label={row.eventType === 'ALERT_RESOLVED' ? 'RESOLVED' : 'TRIGGERED'}
        />
      ),
    },
    {
      key: 'alertId',
      header: 'Alert ID',
      render: (row) => (
        <span className="mono text-xs" style={{ color: 'var(--accent-cyan)' }} title={row.alertId}>
          {truncateId(row.alertId, 10)}
        </span>
      ),
    },
    {
      key: 'createdAt',
      header: 'Timestamp',
      render: (row) => (
        <span className="text-xs" style={{ color: 'var(--text-secondary)' }}>
          {formatTimestamp(row.createdAt)}
        </span>
      ),
    },
    {
      key: 'readState',
      header: 'Status',
      render: (row) =>
        row.read ? (
          <StatusBadge status="NEUTRAL" label="Read" />
        ) : (
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            disabled={busyActionId === row.id}
            onClick={() => handleMarkNotificationRead(row.id)}
          >
            <Check size={12} /> Mark Read
          </button>
        ),
    },
  ];

  const ruleColumns = [
    {
      key: 'ruleName',
      header: 'Rule Name',
      render: (row) => (
        <div>
          <div style={{ fontWeight: 600 }}>{row.ruleName}</div>
          <div className="text-xs text-muted">{row.description || 'No description'}</div>
        </div>
      ),
    },
    {
      key: 'conditionType',
      header: 'Condition',
      render: (row) => <span className="mono text-xs">{row.conditionType}</span>,
    },
    {
      key: 'targetServiceName',
      header: 'Scope',
      render: (row) => (
        <span className="text-xs">{row.targetServiceName || 'All monitored services'}</span>
      ),
    },
    {
      key: 'thresholdValue',
      header: 'Threshold / Interval',
      render: (row) => (
        <span className="mono text-xs">
          {row.thresholdValue} • {row.evaluationIntervalSeconds}s (cd {row.cooldownSeconds}s)
        </span>
      ),
    },
    {
      key: 'severity',
      header: 'Severity',
      render: (row) => <StatusBadge status={row.severity} />,
    },
    {
      key: 'enabled',
      header: 'State',
      render: (row) => (
        <button
          type="button"
          className={`btn btn-sm ${row.enabled ? 'btn-secondary' : 'btn-ghost'}`}
          disabled={busyActionId === row.id}
          onClick={() => handleToggleRule(row)}
          title="Toggle rule enabled state"
        >
          <Power size={12} /> {row.enabled ? 'Enabled' : 'Disabled'}
        </button>
      ),
    },
    {
      key: 'actions',
      header: 'Actions',
      render: (row) => (
        <div className="flex-row" style={{ gap: 6 }}>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={() => openEditRuleModal(row)}
            aria-label={`Edit ${row.ruleName}`}
          >
            <Edit2 size={12} />
          </button>
          <button
            type="button"
            className="btn btn-danger btn-sm"
            disabled={busyActionId === row.id}
            onClick={() => handleDeleteRule(row)}
            aria-label={`Delete ${row.ruleName}`}
          >
            <Trash2 size={12} />
          </button>
        </div>
      ),
    },
  ];

  const selectedConditionMeta = CONDITION_TYPES.find((c) => c.value === ruleForm.conditionType);

  return (
    <div>
      <PageHeader
        title="Alerts & Notifications"
        subtitle="Manage threshold alert rules, inspect active and historical alerts, acknowledge or resolve incidents, and review in-app notifications."
        actions={
          <>
            <button
              type="button"
              className="btn btn-secondary"
              onClick={handleEvaluateRules}
              disabled={evaluating}
            >
              <Play size={14} /> {evaluating ? 'Evaluating…' : 'Evaluate Rules'}
            </button>
            <button type="button" className="btn btn-secondary" onClick={() => loadWorkspace()}>
              <RefreshCw size={14} /> Refresh
            </button>
            <button type="button" className="btn btn-primary" onClick={openCreateRuleModal}>
              <Plus size={15} /> Create Alert Rule
            </button>
          </>
        }
      />

      <section className="metrics-grid cols-5">
        <MetricCard
          label="Active Alerts"
          value={summary?.activeAlerts ?? 0}
          hint={`${summary?.enabledRules ?? rules.filter((r) => r.enabled).length} enabled rule(s)`}
          icon={AlertOctagon}
          tone={(summary?.activeAlerts ?? 0) > 0 ? 'danger' : 'success'}
        />
        <MetricCard
          label="Critical Alerts"
          value={summary?.criticalActiveAlerts ?? 0}
          hint="Open CRITICAL severity"
          icon={ShieldAlert}
          tone={(summary?.criticalActiveAlerts ?? 0) > 0 ? 'danger' : 'neutral'}
        />
        <MetricCard
          label="High Severity"
          value={summary?.highActiveAlerts ?? 0}
          hint="Open HIGH severity"
          icon={AlertTriangle}
          tone={(summary?.highActiveAlerts ?? 0) > 0 ? 'warning' : 'neutral'}
        />
        <MetricCard
          label="Acknowledged"
          value={summary?.acknowledgedAlerts ?? 0}
          hint="Active triage in progress"
          icon={Check}
        />
        <MetricCard
          label="Resolved"
          value={summary?.resolvedAlerts ?? 0}
          hint={`${summary?.unreadNotifications ?? 0} unread notification(s)`}
          icon={CheckCircle2}
          tone="success"
        />
      </section>

      {actionBanner ? (
        <div
          className="card card-padded"
          style={{
            marginBottom: 16,
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            borderColor: 'rgba(56, 189, 248, 0.4)',
          }}
        >
          <span className="text-sm">{actionBanner}</span>
          <button type="button" className="btn btn-ghost btn-sm" onClick={() => setActionBanner(null)}>
            <X size={14} />
          </button>
        </div>
      ) : null}

      <div className="filter-bar" style={{ justifyContent: 'space-between' }}>
        <div className="flex-row" style={{ gap: 8, flexWrap: 'wrap' }}>
          <button
            type="button"
            className={`btn btn-sm ${activeTab === 'alerts' ? 'btn-primary' : 'btn-secondary'}`}
            onClick={() => handleTabChange('alerts')}
          >
            <AlertOctagon size={14} /> Alerts &amp; History ({summary?.totalAlerts ?? 0})
          </button>
          <button
            type="button"
            className={`btn btn-sm ${activeTab === 'notifications' ? 'btn-primary' : 'btn-secondary'}`}
            onClick={() => handleTabChange('notifications')}
          >
            <Bell size={14} /> Notifications ({summary?.unreadNotifications ?? 0} unread)
          </button>
          <button
            type="button"
            className={`btn btn-sm ${activeTab === 'rules' ? 'btn-primary' : 'btn-secondary'}`}
            onClick={() => handleTabChange('rules')}
          >
            <Sliders size={14} /> Alert Rules ({rules.length})
          </button>
        </div>

        {activeTab === 'notifications' ? (
          <div className="flex-row" style={{ gap: 8 }}>
            <button
              type="button"
              className={`btn btn-sm ${unreadOnly ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => {
                setUnreadOnly((prev) => !prev);
                setNotificationsPage(0);
              }}
            >
              {unreadOnly ? <Bell size={13} /> : <BellOff size={13} />}
              {unreadOnly ? 'Showing Unread Only' : 'Filter Unread'}
            </button>
            <button
              type="button"
              className="btn btn-secondary btn-sm"
              onClick={handleMarkAllRead}
              disabled={busyActionId === 'read-all' || (summary?.unreadNotifications ?? 0) === 0}
            >
              <CheckCheck size={13} /> Mark All Read
            </button>
          </div>
        ) : null}
      </div>

      {activeTab === 'alerts' ? (
        <div className="filter-bar">
          <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
            <Search size={14} style={{ position: 'absolute', left: 10, color: 'var(--text-muted)' }} />
            <input
              type="search"
              className="input"
              style={{ paddingLeft: 32, minWidth: 220 }}
              placeholder="Filter service name…"
              value={serviceFilter}
              onChange={(e) => {
                setServiceFilter(e.target.value);
                setAlertsPage(0);
              }}
            />
          </div>
          <select
            className="select"
            value={statusFilter}
            onChange={(e) => {
              setStatusFilter(e.target.value);
              setAlertsPage(0);
            }}
            aria-label="Filter alerts by status"
          >
            <option value="">All Lifecycle States</option>
            {ALERT_STATUSES.map((st) => (
              <option key={st} value={st}>
                {st}
              </option>
            ))}
          </select>
          <select
            className="select"
            value={severityFilter}
            onChange={(e) => {
              setSeverityFilter(e.target.value);
              setAlertsPage(0);
            }}
            aria-label="Filter alerts by severity"
          >
            <option value="">All Severities</option>
            {SEVERITIES.map((sev) => (
              <option key={sev} value={sev}>
                {sev}
              </option>
            ))}
          </select>
        </div>
      ) : null}

      <div className="card">
        {loading ? (
          <LoadingState message="Loading alerting & notification data…" />
        ) : error ? (
          <ErrorState
            title="Could not load alert data"
            message={error}
            onRetry={() => loadWorkspace()}
          />
        ) : activeTab === 'alerts' ? (
          <DataTable
            columns={alertColumns}
            rows={alertsData?.content || []}
            rowKey="id"
            emptyTitle="No alerts recorded"
            emptyMessage="Create alert rules and run evaluations against live service health, traces, or anomalies."
            emptyAction={
              <button type="button" className="btn btn-primary btn-sm" onClick={openCreateRuleModal}>
                <Plus size={13} /> Create Alert Rule
              </button>
            }
            pagination={
              alertsData
                ? {
                    page: alertsData.number ?? alertsPage,
                    totalPages: alertsData.totalPages ?? 1,
                    totalElements: alertsData.totalElements ?? 0,
                    onPageChange: setAlertsPage,
                  }
                : null
            }
          />
        ) : activeTab === 'notifications' ? (
          <DataTable
            columns={notificationColumns}
            rows={notificationsData?.content || []}
            rowKey="id"
            emptyTitle={unreadOnly ? 'No unread notifications' : 'No notifications recorded'}
            emptyMessage="Notifications are generated automatically whenever monitored alerts trigger or resolve."
            pagination={
              notificationsData
                ? {
                    page: notificationsData.number ?? notificationsPage,
                    totalPages: notificationsData.totalPages ?? 1,
                    totalElements: notificationsData.totalElements ?? 0,
                    onPageChange: setNotificationsPage,
                  }
                : null
            }
          />
        ) : (
          <DataTable
            columns={ruleColumns}
            rows={rules}
            rowKey="id"
            emptyTitle="No alert rules configured"
            emptyMessage="Define rules for DOWN/DEGRADED services, response time, HTTP error rate, request latency, or critical anomalies."
            emptyAction={
              <button type="button" className="btn btn-primary btn-sm" onClick={openCreateRuleModal}>
                <Plus size={13} /> Create Alert Rule
              </button>
            }
          />
        )}
      </div>

      {ruleModalOpen ? (
        <div className="modal-overlay" role="dialog" aria-modal="true">
          <div className="modal-panel">
            <div className="modal-header">
              <h3 className="card-title">
                {editingRule ? `Edit Rule: ${editingRule.ruleName}` : 'Create Alert Rule'}
              </h3>
              <button type="button" className="icon-btn" onClick={() => setRuleModalOpen(false)}>
                <X size={16} />
              </button>
            </div>
            <form onSubmit={handleSaveRule}>
              <div className="modal-body">
                {ruleFormError ? (
                  <div
                    style={{
                      padding: '10px 12px',
                      borderRadius: 'var(--radius-sm)',
                      backgroundColor: 'var(--status-danger-soft)',
                      color: '#fca5a5',
                      fontSize: 12.5,
                    }}
                  >
                    {ruleFormError}
                  </div>
                ) : null}

                <div className="form-field">
                  <label className="form-label" htmlFor="rule-name">
                    Rule Name *
                  </label>
                  <input
                    id="rule-name"
                    className="input"
                    required
                    placeholder="e.g. Service Unreachable Critical"
                    value={ruleForm.ruleName}
                    onChange={(e) => setRuleForm((prev) => ({ ...prev, ruleName: e.target.value }))}
                  />
                </div>

                <div className="two-col-grid">
                  <div className="form-field">
                    <label className="form-label" htmlFor="rule-condition">
                      Condition Type *
                    </label>
                    <select
                      id="rule-condition"
                      className="select"
                      value={ruleForm.conditionType}
                      onChange={(e) => handleConditionTypeChange(e.target.value)}
                    >
                      {CONDITION_TYPES.map((c) => (
                        <option key={c.value} value={c.value}>
                          {c.label}
                        </option>
                      ))}
                    </select>
                  </div>

                  <div className="form-field">
                    <label className="form-label" htmlFor="rule-severity">
                      Severity *
                    </label>
                    <select
                      id="rule-severity"
                      className="select"
                      value={ruleForm.severity}
                      onChange={(e) => setRuleForm((prev) => ({ ...prev, severity: e.target.value }))}
                    >
                      {SEVERITIES.map((s) => (
                        <option key={s} value={s}>
                          {s}
                        </option>
                      ))}
                    </select>
                  </div>
                </div>

                <div className="two-col-grid">
                  <div className="form-field">
                    <label className="form-label" htmlFor="rule-threshold">
                      Threshold {selectedConditionMeta?.requiresNumericThreshold ? '*' : '(Count)'}
                    </label>
                    <input
                      id="rule-threshold"
                      type="number"
                      step="any"
                      className="input"
                      required
                      value={ruleForm.thresholdValue}
                      onChange={(e) => setRuleForm((prev) => ({ ...prev, thresholdValue: e.target.value }))}
                    />
                  </div>

                  <div className="form-field">
                    <label className="form-label" htmlFor="rule-service">
                      Target Service (Optional)
                    </label>
                    <input
                      id="rule-service"
                      className="input"
                      placeholder="All services"
                      list="rule-services-list"
                      value={ruleForm.targetServiceName}
                      onChange={(e) =>
                        setRuleForm((prev) => ({ ...prev, targetServiceName: e.target.value }))
                      }
                    />
                    <datalist id="rule-services-list">
                      {services.map((s) => (
                        <option key={s.id} value={s.serviceName} />
                      ))}
                    </datalist>
                  </div>
                </div>

                <div className="two-col-grid">
                  <div className="form-field">
                    <label className="form-label" htmlFor="rule-interval">
                      Evaluation Interval (sec)
                    </label>
                    <input
                      id="rule-interval"
                      type="number"
                      min="10"
                      max="86400"
                      className="input"
                      required
                      value={ruleForm.evaluationIntervalSeconds}
                      onChange={(e) =>
                        setRuleForm((prev) => ({ ...prev, evaluationIntervalSeconds: e.target.value }))
                      }
                    />
                  </div>

                  <div className="form-field">
                    <label className="form-label" htmlFor="rule-cooldown">
                      Cooldown Period (sec)
                    </label>
                    <input
                      id="rule-cooldown"
                      type="number"
                      min="0"
                      max="86400"
                      className="input"
                      required
                      value={ruleForm.cooldownSeconds}
                      onChange={(e) =>
                        setRuleForm((prev) => ({ ...prev, cooldownSeconds: e.target.value }))
                      }
                    />
                  </div>
                </div>

                <div className="form-field">
                  <label className="form-label" htmlFor="rule-description">
                    Description
                  </label>
                  <textarea
                    id="rule-description"
                    className="textarea"
                    rows={2}
                    placeholder="Operational rationale or runbook summary"
                    value={ruleForm.description}
                    onChange={(e) => setRuleForm((prev) => ({ ...prev, description: e.target.value }))}
                  />
                </div>

                <label className="flex-row" style={{ gap: 8, cursor: 'pointer', fontSize: 13 }}>
                  <input
                    type="checkbox"
                    checked={ruleForm.enabled}
                    onChange={(e) => setRuleForm((prev) => ({ ...prev, enabled: e.target.checked }))}
                  />
                  Enable automatic rule evaluation immediately
                </label>
              </div>
              <div className="modal-footer">
                <button
                  type="button"
                  className="btn btn-secondary"
                  onClick={() => setRuleModalOpen(false)}
                >
                  Cancel
                </button>
                <button type="submit" className="btn btn-primary" disabled={savingRule}>
                  {savingRule ? 'Saving…' : editingRule ? 'Save Rule' : 'Create Rule'}
                </button>
              </div>
            </form>
          </div>
        </div>
      ) : null}
    </div>
  );
}
