import { AlertTriangle, Clock, GitBranch, Layers, X } from 'lucide-react';
import StatusBadge from '../common/StatusBadge';
import { formatDurationMs, formatPercent, formatTimestamp } from '../../utils/formatters';
import { getServiceColor } from '../../utils/traceTree';

export default function SpanDetailsPanel({
  span,
  totalTimelineMs,
  traceStatusCode,
  traceHttpMethod,
  onClose,
}) {
  if (!span) {
    return (
      <div className="card span-details-panel">
        <div className="card-header">
          <h2 className="card-title">Span Details</h2>
        </div>
        <div className="card-body">
          <p className="text-muted text-sm" style={{ margin: 0 }}>
            Click any span bar or row in the waterfall to inspect timestamps, hierarchy links,
            execution mode, and critical path contribution.
          </p>
        </div>
      </div>
    );
  }

  const serviceColor = getServiceColor(span.serviceName);
  const effectiveMethod = span.httpMethod || (span.depth === 0 ? traceHttpMethod : null);
  const effectiveStatusCode = span.statusCode ?? (span.depth === 0 ? traceStatusCode : null);
  const tracePercent =
    totalTimelineMs > 0 ? Math.min(100, (span.durationMs / totalTimelineMs) * 100) : 0;

  return (
    <div className="card span-details-panel" data-testid="span-details-panel">
      <div className="card-header">
        <div className="flex-row" style={{ gap: 8, minWidth: 0 }}>
          <span className="service-dot" style={{ backgroundColor: serviceColor }} />
          <div style={{ minWidth: 0 }}>
            <h2 className="card-title" style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
              {span.operationName}
            </h2>
            <p className="card-subtitle">{span.serviceName}</p>
          </div>
        </div>
        {onClose ? (
          <button
            type="button"
            className="btn btn-ghost btn-sm"
            onClick={onClose}
            aria-label="Close span details"
          >
            <X size={15} />
          </button>
        ) : null}
      </div>

      <div className="card-body">
        <div className="flex-row" style={{ gap: 6, flexWrap: 'wrap', marginBottom: 14 }}>
          <StatusBadge status={span.isError ? 'ERROR' : 'OK'} />
          {span.demo ? <StatusBadge status="WARNING" label="DEMO DATA" /> : null}
          {span.isCritical ? <StatusBadge status="CRITICAL" label="Critical Path" /> : null}
          {span.executionMode ? (
            <StatusBadge
              status={span.executionMode === 'PARALLEL' ? 'INFO' : 'NEUTRAL'}
              label={span.executionMode}
            />
          ) : span.overlapsSibling ? (
            <StatusBadge status="INFO" label="Overlapping" />
          ) : (
            <StatusBadge status="NEUTRAL" label="Sequential" />
          )}
          {span.orphan ? <StatusBadge status="WARNING" label="Missing Parent" /> : null}
        </div>

        <div className="detail-kv-list">
          <div className="detail-kv-row">
            <span className="detail-kv-label">Trace ID</span>
            <span className="detail-kv-value font-mono text-xs">{span.traceId || '—'}</span>
          </div>

          <div className="detail-kv-row">
            <span className="detail-kv-label">Span ID</span>
            <span className="detail-kv-value font-mono text-xs">{span.spanId}</span>
          </div>

          <div className="detail-kv-row">
            <span className="detail-kv-label">Parent Span ID</span>
            <span className="detail-kv-value font-mono text-xs">
              {span.parentSpanId || 'Root span (no parent)'}
            </span>
          </div>

          <div className="detail-kv-row">
            <span className="detail-kv-label">Service / Operation</span>
            <span className="detail-kv-value">
              <strong style={{ color: serviceColor }}>{span.serviceName}</strong> · {span.operationName}
            </span>
          </div>

          <div className="detail-kv-row">
            <span className="detail-kv-label">Duration &amp; Timeline Offset</span>
            <span className="detail-kv-value font-mono">
              <Clock size={12} style={{ verticalAlign: 'middle', marginRight: 5 }} />
              {formatDurationMs(span.durationMs)} ({formatPercent(tracePercent, 1)} of trace)
            </span>
            <span className="text-xs text-muted font-mono">
              Offset +{formatDurationMs(span.startOffsetMs)} from trace start
            </span>
          </div>

          <div className="detail-kv-row">
            <span className="detail-kv-label">Start Timestamp</span>
            <span className="detail-kv-value font-mono text-xs">
              {formatTimestamp(span.startTime)}
            </span>
          </div>

          <div className="detail-kv-row">
            <span className="detail-kv-label">End Timestamp</span>
            <span className="detail-kv-value font-mono text-xs">
              {formatTimestamp(span.endTime)}
            </span>
          </div>

          {effectiveMethod || effectiveStatusCode != null ? (
            <div className="detail-kv-row">
              <span className="detail-kv-label">HTTP Attributes</span>
              <span className="detail-kv-value font-mono">
                {effectiveMethod || 'REQUEST'} · Status {effectiveStatusCode ?? '—'}
              </span>
            </div>
          ) : null}

          <div className="detail-kv-row">
            <span className="detail-kv-label">Hierarchy Depth &amp; Children</span>
            <span className="detail-kv-value">
              <Layers size={12} style={{ verticalAlign: 'middle', marginRight: 5 }} />
              Depth {span.depth} · {span.children?.length || 0} direct child span
              {(span.children?.length || 0) === 1 ? '' : 's'}
            </span>
          </div>

          {span.isCritical ? (
            <div className="detail-kv-row">
              <span className="detail-kv-label">Critical Path Contribution</span>
              <span className="detail-kv-value font-mono">
                <GitBranch size={12} style={{ verticalAlign: 'middle', marginRight: 5 }} />
                {span.criticalContributionMs != null
                  ? `${formatDurationMs(span.criticalContributionMs)} (${formatPercent(span.contributionPercentage, 1)})`
                  : 'Included on critical path'}
              </span>
            </div>
          ) : null}

          {span.parallelWithSpanIds && span.parallelWithSpanIds.length > 0 ? (
            <div className="detail-kv-row">
              <span className="detail-kv-label">Parallel With Spans</span>
              <span className="detail-kv-value font-mono text-xs">
                {span.parallelWithSpanIds.join(', ')}
              </span>
            </div>
          ) : null}

          {span.errorMessage ? (
            <div className="detail-kv-row">
              <span className="detail-kv-label" style={{ color: 'var(--status-danger)' }}>
                Error Message
              </span>
              <span className="detail-kv-value font-mono text-xs" style={{ color: 'var(--status-danger)' }}>
                {span.errorMessage}
              </span>
            </div>
          ) : null}

          {span.attributes && Object.keys(span.attributes).length > 0 ? (
            <div className="detail-kv-row">
              <span className="detail-kv-label">Attributes</span>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 3 }}>
                {Object.entries(span.attributes).map(([k, v]) => (
                  <span key={k} className="detail-kv-value font-mono text-xs">
                    {k}: {String(v)}
                  </span>
                ))}
              </div>
            </div>
          ) : null}

          {span.orphan ? (
            <div className="detail-kv-row" style={{ borderBottom: 'none', paddingBottom: 0 }}>
              <span className="detail-kv-label" style={{ color: 'var(--status-warning)' }}>
                <AlertTriangle size={12} style={{ verticalAlign: 'middle', marginRight: 4 }} />
                Parent Missing
              </span>
              <span className="detail-kv-value text-xs text-muted">
                Parent span <span className="font-mono">{span.parentSpanId}</span> was not present
                in stored trace records. Promoted safely to root level.
              </span>
            </div>
          ) : null}
        </div>
      </div>
    </div>
  );
}
