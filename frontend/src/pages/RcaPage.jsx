import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  AlertCircle,
  BrainCircuit,
  CheckSquare,
  FileSearch,
  GitBranch,
  Play,
  RefreshCw,
  Route as RouteIcon,
} from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import StatusBadge from '../components/common/StatusBadge';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import EmptyState from '../components/common/EmptyState';
import { rcaApi } from '../api/rcaApi';
import { anomaliesApi } from '../api/anomaliesApi';
import { isCanceledError } from '../api/client';
import { formatPercent, formatTimestamp, truncateId } from '../utils/formatters';

export default function RcaPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const initialIncidentId = searchParams.get('incidentId') || '';
  const analyzeAnomalyParam = searchParams.get('analyze') || '';

  const [incidentsPage, setIncidentsPage] = useState(null);
  const [recentAnomalies, setRecentAnomalies] = useState([]);
  const [selectedIncident, setSelectedIncident] = useState(null);
  const [selectedAnomalyToAnalyze, setSelectedAnomalyToAnalyze] = useState(analyzeAnomalyParam);

  const [statusFilter, setStatusFilter] = useState('');
  const [page, setPage] = useState(0);
  const [loadingList, setLoadingList] = useState(true);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [runningAnalysis, setRunningAnalysis] = useState(false);
  const [error, setError] = useState(null);

  const loadWorkspace = useCallback(async (signal) => {
    setLoadingList(true);
    setError(null);
    try {
      const [incPage, anomPage] = await Promise.all([
        rcaApi.listIncidents(
          { page, size: 15, status: statusFilter || undefined },
          signal
        ),
        anomaliesApi.list({ page: 0, size: 20 }, signal),
      ]);

      setIncidentsPage(incPage);
      const anomList = anomPage?.content || [];
      setRecentAnomalies(anomList);
      if (!analyzeAnomalyParam && anomList.length > 0 && !selectedAnomalyToAnalyze) {
        setSelectedAnomalyToAnalyze(anomList[0].anomalyId);
      }

      const list = incPage?.content || [];
      if (initialIncidentId) {
        const matched = list.find((i) => i.incidentId === initialIncidentId);
        if (matched) {
          setSelectedIncident(matched);
        } else {
          const fetched = await rcaApi.getIncidentById(initialIncidentId, signal);
          setSelectedIncident(fetched);
        }
      } else if (list.length > 0 && !selectedIncident) {
        setSelectedIncident(list[0]);
      }
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Unable to load RCA incidents.');
      }
    } finally {
      setLoadingList(false);
    }
  }, [page, statusFilter, initialIncidentId]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    const controller = new AbortController();
    loadWorkspace(controller.signal);
    return () => controller.abort();
  }, [loadWorkspace]);

  const handleAnalyzeAnomaly = async (targetAnomalyId) => {
    const id = targetAnomalyId || selectedAnomalyToAnalyze;
    if (!id) return;

    setRunningAnalysis(true);
    setError(null);
    try {
      const result = await rcaApi.analyzeAnomaly(id);
      setSelectedIncident(result);
      setSearchParams({ incidentId: result.incidentId }, { replace: true });
      await loadWorkspace();
    } catch (err) {
      setError(err.message || 'Root Cause Analysis failed.');
    } finally {
      setRunningAnalysis(false);
    }
  };

  const handleSelectIncident = async (incident) => {
    setLoadingDetail(true);
    setSearchParams({ incidentId: incident.incidentId }, { replace: true });
    try {
      const full = await rcaApi.getIncidentById(incident.incidentId);
      setSelectedIncident(full);
    } catch (err) {
      setError(err.message || 'Could not load incident details.');
    } finally {
      setLoadingDetail(false);
    }
  };

  const incidents = incidentsPage?.content || [];
  const confidencePct = Math.round((selectedIncident?.confidenceScore ?? 0) * 100);

  return (
    <div>
      <PageHeader
        title="Root Cause Analysis & Incidents"
        subtitle="Evidence-backed incident correlation across trace critical paths, span failures, and baseline deviations."
        actions={
          <button type="button" className="btn btn-secondary" onClick={() => loadWorkspace()}>
            <RefreshCw size={14} /> Refresh
          </button>
        }
      />

      {/* Trigger RCA Bar */}
      <div className="card card-padded" style={{ marginBottom: 18 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 8, fontWeight: 600 }}>
            <BrainCircuit size={17} color="var(--accent-cyan)" />
            <span>Analyze Anomaly:</span>
          </div>
          <select
            className="select"
            style={{ flex: 1, minWidth: 260 }}
            value={selectedAnomalyToAnalyze}
            onChange={(e) => setSelectedAnomalyToAnalyze(e.target.value)}
            aria-label="Select anomaly to investigate"
          >
            <option value="">
              {recentAnomalies.length === 0 ? 'No anomalies available to analyze' : 'Select a detected anomaly…'}
            </option>
            {recentAnomalies.map((a) => (
              <option key={a.anomalyId} value={a.anomalyId}>
                [{a.severity}] {a.serviceName} — {a.anomalyType} ({formatTimestamp(a.detectionTimestamp)})
              </option>
            ))}
          </select>
          <button
            type="button"
            className="btn btn-primary"
            disabled={!selectedAnomalyToAnalyze || runningAnalysis}
            onClick={() => handleAnalyzeAnomaly()}
          >
            <Play size={14} /> {runningAnalysis ? 'Running Investigation…' : 'Run Root Cause Analysis'}
          </button>
        </div>
      </div>

      {error && (
        <div style={{ marginBottom: 18 }}>
          <ErrorState title="RCA Workspace Error" message={error} onRetry={() => loadWorkspace()} />
        </div>
      )}

      <div className="split-layout">
        {/* Left: Incidents Queue */}
        <section className="card">
          <div className="card-header">
            <h3 className="card-title">Grouped Incidents ({incidentsPage?.totalElements ?? 0})</h3>
            <select
              className="select"
              style={{ padding: '4px 8px', fontSize: 12 }}
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value);
                setPage(0);
              }}
              aria-label="Filter incidents by status"
            >
              <option value="">All Status</option>
              <option value="OPEN">OPEN</option>
              <option value="INCONCLUSIVE">INCONCLUSIVE</option>
              <option value="RESOLVED">RESOLVED</option>
            </select>
          </div>

          {loadingList ? (
            <LoadingState message="Loading incidents…" />
          ) : incidents.length === 0 ? (
            <EmptyState
              title="No RCA incidents yet"
              message="Run Root Cause Analysis on an anomaly above to group correlated signals into an incident."
            />
          ) : (
            <div>
              {incidents.map((inc) => {
                const active = selectedIncident?.incidentId === inc.incidentId;
                return (
                  <div
                    key={inc.incidentId}
                    onClick={() => handleSelectIncident(inc)}
                    style={{
                      padding: '13px 16px',
                      borderBottom: '1px solid var(--border-subtle)',
                      cursor: 'pointer',
                      backgroundColor: active ? 'var(--accent-blue-soft)' : 'transparent',
                      borderLeft: active ? '3px solid var(--accent-cyan)' : '3px solid transparent',
                    }}
                  >
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8 }}>
                      <span style={{ fontWeight: 600, fontSize: 13 }}>
                        {inc.affectedServices?.join(', ') || 'Incident'}
                      </span>
                      <StatusBadge status={inc.severity} />
                    </div>
                    <div
                      style={{
                        fontSize: 12,
                        color: 'var(--text-secondary)',
                        marginTop: 4,
                        overflow: 'hidden',
                        textOverflow: 'ellipsis',
                        whiteSpace: 'nowrap',
                      }}
                    >
                      {inc.suspectedRootCause}
                    </div>
                    <div
                      style={{
                        display: 'flex',
                        justifyContent: 'space-between',
                        alignItems: 'center',
                        marginTop: 8,
                        fontSize: 11.5,
                        color: 'var(--text-muted)',
                      }}
                    >
                      <StatusBadge status={inc.status} />
                      <span>
                        Conf: {Math.round((inc.confidenceScore || 0) * 100)}% • {formatTimestamp(inc.analysisTimestamp)}
                      </span>
                    </div>
                  </div>
                );
              })}

              {incidentsPage && incidentsPage.totalPages > 1 && (
                <div className="pagination-bar">
                  <button
                    type="button"
                    className="btn btn-secondary btn-sm"
                    disabled={page <= 0}
                    onClick={() => setPage((p) => p - 1)}
                  >
                    Prev
                  </button>
                  <span>
                    {page + 1} / {incidentsPage.totalPages}
                  </span>
                  <button
                    type="button"
                    className="btn btn-secondary btn-sm"
                    disabled={page + 1 >= incidentsPage.totalPages}
                    onClick={() => setPage((p) => p + 1)}
                  >
                    Next
                  </button>
                </div>
              )}
            </div>
          )}
        </section>

        {/* Right: Detailed Investigation Report */}
        <section className="card">
          {loadingDetail ? (
            <LoadingState message="Loading incident investigation details…" />
          ) : !selectedIncident ? (
            <EmptyState
              icon={FileSearch}
              title="Select an incident to inspect"
              message="Choose a grouped incident on the left or run analysis on an anomaly to review evidence, hypotheses, and recommended checks."
            />
          ) : (
            <div>
              <div className="card-header">
                <div>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                    <h3 className="card-title">Incident Investigation</h3>
                    <StatusBadge status={selectedIncident.status} />
                    <StatusBadge status={selectedIncident.severity} />
                  </div>
                  <p className="card-subtitle mono" style={{ marginTop: 4 }}>
                    ID: {selectedIncident.incidentId} • Analyzed {formatTimestamp(selectedIncident.analysisTimestamp)}
                  </p>
                </div>
              </div>

              <div className="card-padded" style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
                {/* Suspected Root Cause & Confidence */}
                <div
                  style={{
                    padding: 16,
                    borderRadius: 'var(--radius-md)',
                    backgroundColor: 'var(--bg-surface-elevated)',
                    border: `1px solid ${
                      selectedIncident.conclusive ? 'rgba(6, 182, 212, 0.35)' : 'rgba(245, 158, 11, 0.35)'
                    }`,
                  }}
                >
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
                    <div style={{ fontSize: 12, textTransform: 'uppercase', letterSpacing: '0.05em', color: 'var(--text-muted)', fontWeight: 600 }}>
                      {selectedIncident.conclusive ? 'Suspected Root Cause Hypothesis' : 'Inconclusive Investigation'}
                    </div>
                    <span className="badge badge-info">
                      Confidence: {formatPercent(confidencePct)} ({selectedIncident.confidenceLevel})
                    </span>
                  </div>

                  <div style={{ fontSize: 15.5, fontWeight: 600, marginTop: 8, color: 'var(--text-primary)' }}>
                    {selectedIncident.suspectedRootCause}
                  </div>

                  {selectedIncident.affectedOperation && (
                    <div className="mono" style={{ marginTop: 6, fontSize: 12.5, color: 'var(--accent-cyan)' }}>
                      Affected Operation: {selectedIncident.affectedOperation}
                    </div>
                  )}

                  <div className="progress-track" style={{ marginTop: 12 }}>
                    <div
                      className="progress-fill"
                      style={{
                        width: `${confidencePct}%`,
                        backgroundColor:
                          confidencePct >= 75
                            ? 'var(--status-success)'
                            : confidencePct >= 35
                              ? 'var(--accent-cyan)'
                              : 'var(--status-warning)',
                      }}
                    />
                  </div>
                </div>

                {/* Problem Summary & Ranking Rationale */}
                <div className="two-col-grid">
                  <div>
                    <h4 style={{ margin: '0 0 6px', fontSize: 13, color: 'var(--text-secondary)' }}>
                      Problem Detected
                    </h4>
                    <p style={{ margin: 0, fontSize: 13 }}>{selectedIncident.problemSummary}</p>
                  </div>
                  <div>
                    <h4 style={{ margin: '0 0 6px', fontSize: 13, color: 'var(--text-secondary)' }}>
                      Evidence Scoring Rationale
                    </h4>
                    <p style={{ margin: 0, fontSize: 13 }}>{selectedIncident.rootCauseRationale}</p>
                  </div>
                </div>

                {/* Affected Services & Examined Traces */}
                <div className="two-col-grid">
                  <div>
                    <h4 style={{ margin: '0 0 8px', fontSize: 13, color: 'var(--text-secondary)' }}>
                      Affected Services ({selectedIncident.affectedServices?.length ?? 0})
                    </h4>
                    <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                      {selectedIncident.affectedServices?.map((svc) => (
                        <span key={svc} className="badge badge-neutral">
                          {svc}
                        </span>
                      ))}
                    </div>
                  </div>

                  <div>
                    <h4 style={{ margin: '0 0 8px', fontSize: 13, color: 'var(--text-secondary)' }}>
                      Examined Traces ({selectedIncident.examinedTraceIds?.length ?? 0})
                    </h4>
                    {selectedIncident.examinedTraceIds?.length ? (
                      <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                        {selectedIncident.examinedTraceIds.map((tid) => (
                          <div key={tid} style={{ display: 'inline-flex', gap: 4 }}>
                            <Link
                              to={`/traces/${encodeURIComponent(tid)}`}
                              className="btn btn-secondary btn-sm mono"
                            >
                              <GitBranch size={12} /> {truncateId(tid, 12)}
                            </Link>
                            <Link
                              to={`/critical-path/${encodeURIComponent(tid)}`}
                              className="btn btn-secondary btn-sm"
                              title="Open Critical Path"
                            >
                              <RouteIcon size={12} />
                            </Link>
                          </div>
                        ))}
                      </div>
                    ) : (
                      <span style={{ color: 'var(--text-muted)', fontSize: 12.5 }}>
                        No corroborating trace records were available.
                      </span>
                    )}
                  </div>
                </div>

                {/* Supporting Evidence */}
                <div>
                  <h4 style={{ margin: '0 0 8px', fontSize: 13, color: 'var(--text-secondary)', display: 'flex', alignItems: 'center', gap: 6 }}>
                    <AlertCircle size={14} color="var(--accent-cyan)" /> Supporting Evidence
                  </h4>
                  <ul style={{ margin: 0, paddingLeft: 18, display: 'flex', flexDirection: 'column', gap: 6, fontSize: 13 }}>
                    {selectedIncident.evidence?.map((item, idx) => (
                      <li key={idx}>{item}</li>
                    ))}
                  </ul>
                </div>

                {/* Contributing Factors & Recommended Investigation */}
                <div className="two-col-grid">
                  <div>
                    <h4 style={{ margin: '0 0 8px', fontSize: 13, color: 'var(--text-secondary)' }}>
                      Contributing Factors
                    </h4>
                    <ul style={{ margin: 0, paddingLeft: 18, display: 'flex', flexDirection: 'column', gap: 6, fontSize: 13 }}>
                      {selectedIncident.contributingFactors?.map((factor, idx) => (
                        <li key={idx}>{factor}</li>
                      ))}
                    </ul>
                  </div>

                  <div>
                    <h4 style={{ margin: '0 0 8px', fontSize: 13, color: 'var(--text-secondary)', display: 'flex', alignItems: 'center', gap: 6 }}>
                      <CheckSquare size={14} color="var(--status-success)" /> Recommended Investigation
                    </h4>
                    <ul style={{ margin: 0, paddingLeft: 18, display: 'flex', flexDirection: 'column', gap: 6, fontSize: 13 }}>
                      {selectedIncident.recommendedInvestigation?.map((rec, idx) => (
                        <li key={idx}>{rec}</li>
                      ))}
                    </ul>
                  </div>
                </div>
              </div>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
