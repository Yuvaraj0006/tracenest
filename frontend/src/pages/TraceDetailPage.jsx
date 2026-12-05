import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  AlertCircle,
  ArrowLeft,
  ArrowRight,
  Clock,
  GitBranch,
  GitCompare,
  Layers,
  Route as RouteIcon,
  ShieldAlert,
} from 'lucide-react';
import PageHeader from '../components/common/PageHeader';
import MetricCard from '../components/common/MetricCard';
import StatusBadge from '../components/common/StatusBadge';
import LoadingState from '../components/common/LoadingState';
import ErrorState from '../components/common/ErrorState';
import EmptyState from '../components/common/EmptyState';
import TraceWaterfall from '../components/traces/TraceWaterfall';
import SpanDetailsPanel from '../components/traces/SpanDetailsPanel';
import { tracesApi } from '../api/tracesApi';
import { criticalPathApi } from '../api/criticalPathApi';
import { isCanceledError } from '../api/client';
import { formatDurationMs, formatPercent, formatTimestamp, truncateId } from '../utils/formatters';
import { buildSpanTree, getServiceColor } from '../utils/traceTree';

export default function TraceDetailPage() {
  const { traceId } = useParams();
  const navigate = useNavigate();

  const [traceDetail, setTraceDetail] = useState(null);
  const [analysis, setAnalysis] = useState(null);
  const [criticalPath, setCriticalPath] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  const [selectedSpanId, setSelectedSpanId] = useState(null);
  const [showDetailsPanel, setShowDetailsPanel] = useState(true);
  const [highlightCriticalPath, setHighlightCriticalPath] = useState(true);

  const loadTrace = useCallback(async (signal) => {
    setLoading(true);
    setError(null);

    try {
      const [detailRes, analysisRes, cpRes] = await Promise.allSettled([
        tracesApi.getByTraceId(traceId, signal),
        tracesApi.analyzeTrace(traceId, signal),
        criticalPathApi.getCriticalPath(traceId, signal),
      ]);

      if (
        (detailRes.status === 'rejected' && isCanceledError(detailRes.reason)) ||
        (analysisRes.status === 'rejected' && isCanceledError(analysisRes.reason))
      ) {
        return;
      }

      const detailData = detailRes.status === 'fulfilled' ? detailRes.value : null;
      const analysisData = analysisRes.status === 'fulfilled' ? analysisRes.value : null;
      const cpData = cpRes.status === 'fulfilled' ? cpRes.value : null;

      if (!detailData && !analysisData) {
        const msg =
          detailRes.status === 'rejected'
            ? detailRes.reason?.message
            : analysisRes.status === 'rejected'
              ? analysisRes.reason?.message
              : null;
        setError(msg || 'Trace details could not be retrieved.');
        setTraceDetail(null);
        setAnalysis(null);
        setCriticalPath(null);
        return;
      }

      setTraceDetail(detailData);
      setAnalysis(analysisData);
      setCriticalPath(cpData);

      const initialTree = buildSpanTree(detailData, analysisData, cpData);
      setSelectedSpanId(initialTree.roots[0]?.spanId || initialTree.allNodes[0]?.spanId || null);
      setShowDetailsPanel(true);
    } catch (err) {
      if (!isCanceledError(err)) {
        setError(err.message || 'Unable to load trace explorer data.');
      }
    } finally {
      setLoading(false);
    }
  }, [traceId]);

  useEffect(() => {
    const controller = new AbortController();
    loadTrace(controller.signal);
    return () => controller.abort();
  }, [loadTrace]);

  const treeData = useMemo(
    () => buildSpanTree(traceDetail, analysis, criticalPath),
    [traceDetail, analysis, criticalPath],
  );

  const selectedSpan = useMemo(() => {
    if (!selectedSpanId) return null;
    return treeData.nodeMap.get(selectedSpanId) || null;
  }, [treeData, selectedSpanId]);

  if (loading) {
    return <LoadingState message={`Loading distributed trace ${traceId}…`} />;
  }

  if (error || (!traceDetail && !analysis)) {
    return (
      <ErrorState
        title="Trace Not Found"
        message={error || 'Trace details could not be retrieved.'}
        onRetry={() => loadTrace()}
      />
    );
  }

  const effectiveTraceId = traceDetail?.traceId || analysis?.traceId || traceId;
  const httpMethod = traceDetail?.httpMethod || analysis?.httpMethod || 'TRACE';
  const endpoint = traceDetail?.endpoint || analysis?.endpoint || truncateId(effectiveTraceId, 16);
  const serviceName = traceDetail?.serviceName || analysis?.serviceName || 'unknown-service';
  const statusCode = traceDetail?.statusCode ?? analysis?.statusCode;
  const timestamp = traceDetail?.timestamp || analysis?.timestamp;

  const totalDurationMs =
    analysis?.totalDurationMs ?? traceDetail?.durationMs ?? criticalPath?.totalTraceDurationMs ?? 0;
  const criticalDurationMs = criticalPath?.criticalPathDurationMs ?? null;
  const slowestService =
    criticalPath?.slowestService || analysis?.slowestService || serviceName || '—';
  const mainContributorOp =
    criticalPath?.slowestOperation ||
    analysis?.slowestSpan?.operationName ||
    'No operation data';
  const contributorPct = criticalPath?.latencyContributionPercentage;
  const errorCount =
    analysis?.errorSpanCount ?? (typeof statusCode === 'number' && statusCode >= 400 ? 1 : 0);

  const diagnostics = [
    ...(analysis?.relationshipIssues || []),
    ...(criticalPath?.analysisWarnings || []),
  ];

  const handleSelectSpan = (span) => {
    setSelectedSpanId(span.spanId);
    setShowDetailsPanel(true);
  };

  return (
    <div>
      <div style={{ marginBottom: 12 }}>
        <Link to="/traces" style={{ display: 'inline-flex', alignItems: 'center', gap: 6, fontSize: 13 }}>
          <ArrowLeft size={14} /> Back to Traces
        </Link>
      </div>

      <PageHeader
        title={`${httpMethod} ${endpoint}`}
        subtitle={`Trace ID: ${effectiveTraceId} • Entry Service: ${serviceName} • ${formatTimestamp(timestamp)}`}
        actions={
          <>
            {traceDetail?.demo ? <StatusBadge status="WARNING" label="DEMO DATA" /> : null}
            {statusCode != null ? <StatusBadge status={String(statusCode)} /> : null}
            {analysis ? (
              <StatusBadge
                status={analysis.traceComplete ? 'OK' : 'WARNING'}
                label={analysis.traceComplete ? 'Complete Hierarchy' : 'Incomplete Hierarchy'}
              />
            ) : null}
            <button
              type="button"
              className="btn btn-secondary"
              onClick={() => navigate(`/traces/compare?a=${encodeURIComponent(effectiveTraceId)}`)}
            >
              <GitCompare size={14} /> Compare Trace
            </button>
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => navigate(`/critical-path/${encodeURIComponent(effectiveTraceId)}`)}
            >
              <RouteIcon size={14} /> Critical Path View
            </button>
          </>
        }
      />

      <section className="metrics-grid cols-4">
        <MetricCard
          label="Total Duration"
          value={formatDurationMs(totalDurationMs)}
          hint={`${treeData.allNodes.length} span(s) • Max depth ${analysis?.maxDepth ?? 0}`}
          icon={Clock}
        />
        <MetricCard
          label="Critical Path Duration"
          value={criticalDurationMs != null ? formatDurationMs(criticalDurationMs) : 'N/A'}
          hint={
            criticalPath?.criticalPathSpans?.length
              ? `${criticalPath.criticalPathSpans.length} critical span(s)`
              : 'Critical path summary unavailable'
          }
          icon={GitBranch}
          tone="warning"
        />
        <MetricCard
          label="Main Bottleneck"
          value={slowestService}
          hint={
            contributorPct != null
              ? `${mainContributorOp} (${formatPercent(contributorPct, 1)})`
              : mainContributorOp
          }
          icon={Layers}
        />
        <MetricCard
          label="Errors & Status"
          value={errorCount > 0 ? `${errorCount} span error(s)` : '0 errors'}
          hint={
            analysis
              ? `Span error rate: ${formatPercent(analysis.errorPercentage, 1)}`
              : `HTTP ${statusCode ?? '—'}`
          }
          icon={ShieldAlert}
          tone={errorCount > 0 || analysis?.failedRequest ? 'danger' : 'success'}
        />
      </section>

      {diagnostics.length > 0 ? (
        <div
          className="card card-padded"
          style={{
            marginBottom: 18,
            borderColor: 'rgba(245, 158, 11, 0.35)',
            backgroundColor: 'rgba(245, 158, 11, 0.08)',
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: 8, fontWeight: 600, color: '#fbbf24' }}>
            <AlertCircle size={16} /> Trace Hierarchy &amp; Critical Path Diagnostics
          </div>
          <ul style={{ margin: '8px 0 0', paddingLeft: 20, color: 'var(--text-secondary)' }}>
            {diagnostics.map((issue, idx) => (
              <li key={idx}>{issue}</li>
            ))}
          </ul>
        </div>
      ) : null}

      <div className="card card-padded" style={{ marginBottom: 18 }}>
        <div className="flex-between" style={{ marginBottom: 10, flexWrap: 'wrap', gap: 8 }}>
          <div>
            <h2 className="card-title">Service Execution Flow</h2>
            <p className="card-subtitle">
              {treeData.serviceFlow.services.length} participating service
              {treeData.serviceFlow.services.length === 1 ? '' : 's'} ·{' '}
              {treeData.serviceFlow.hops.length} cross-service call
              {treeData.serviceFlow.hops.length === 1 ? '' : 's'}
            </p>
          </div>
        </div>

        <div className="service-flow-strip">
          {treeData.serviceFlow.services.map((svc) => (
            <span key={svc} className="service-hop-chip">
              <span className="service-dot" style={{ backgroundColor: getServiceColor(svc) }} />
              <strong>{svc}</strong>
            </span>
          ))}

          {treeData.serviceFlow.hops.map((hop) => (
            <span
              key={`${hop.from}->${hop.to}`}
              className="service-hop-chip"
              style={{
                borderColor: hop.hasError
                  ? 'rgba(239, 68, 68, 0.45)'
                  : hop.isCritical
                    ? 'rgba(245, 158, 11, 0.45)'
                    : 'var(--border-default)',
              }}
            >
              <span>{hop.from}</span>
              <ArrowRight size={12} style={{ color: 'var(--text-muted)' }} />
              <span>{hop.to}</span>
              <span className="text-muted font-mono text-xs">({hop.operationName})</span>
            </span>
          ))}
        </div>
      </div>

      {treeData.allNodes.length === 0 ? (
        <EmptyState
          title="No spans recorded"
          message="This trace record does not contain any child spans in storage."
        />
      ) : (
        <div className={`trace-explorer-layout ${showDetailsPanel ? '' : 'no-panel'}`}>
          <TraceWaterfall
            key={effectiveTraceId}
            treeData={treeData}
            selectedSpanId={selectedSpanId}
            onSelectSpan={handleSelectSpan}
            highlightCriticalPath={highlightCriticalPath}
            onToggleCriticalPath={() => setHighlightCriticalPath((prev) => !prev)}
            hasCriticalPathData={Boolean(criticalPath?.criticalPathSpans?.length)}
          />

          {showDetailsPanel ? (
            <SpanDetailsPanel
              span={selectedSpan}
              totalTimelineMs={treeData.totalTimelineMs}
              traceStatusCode={statusCode}
              traceHttpMethod={httpMethod}
              onClose={() => setShowDetailsPanel(false)}
            />
          ) : null}
        </div>
      )}
    </div>
  );
}
