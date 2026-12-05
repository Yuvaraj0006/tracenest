import { useMemo, useState } from 'react';
import {
  ChevronDown,
  ChevronRight,
  ChevronsDownUp,
  ChevronsUpDown,
  GitBranch,
  Search,
} from 'lucide-react';
import StatusBadge from '../common/StatusBadge';
import { formatDurationMs } from '../../utils/formatters';
import {
  collectParentIds,
  flattenVisibleNodes,
  getServiceColor,
} from '../../utils/traceTree';

export default function TraceWaterfall({
  treeData,
  selectedSpanId,
  onSelectSpan,
  highlightCriticalPath,
  onToggleCriticalPath,
  hasCriticalPathData,
}) {
  const [expandedIds, setExpandedIds] = useState(() => collectParentIds(treeData?.roots));
  const [spanQuery, setSpanQuery] = useState('');
  const [hoveredSpan, setHoveredSpan] = useState(null);

  const visibleRows = useMemo(
    () => flattenVisibleNodes(treeData?.roots || [], expandedIds, spanQuery),
    [treeData, expandedIds, spanQuery],
  );

  const totalMs = Math.max(treeData?.totalTimelineMs || 1, 1);

  const ticks = useMemo(() => {
    const fractions = [0, 0.25, 0.5, 0.75, 1];
    return fractions.map((f) => ({
      pct: f * 100,
      label: formatDurationMs(totalMs * f),
    }));
  }, [totalMs]);

  const toggleExpand = (spanId, event) => {
    event.stopPropagation();
    setExpandedIds((prev) => {
      const next = new Set(prev);
      if (next.has(spanId)) {
        next.delete(spanId);
      } else {
        next.add(spanId);
      }
      return next;
    });
  };

  const expandAll = () => setExpandedIds(collectParentIds(treeData?.roots));
  const collapseAll = () => setExpandedIds(new Set());

  const totalSpanCount = treeData?.allNodes?.length || 0;

  return (
    <div className="card">
      <div className="card-header" style={{ flexWrap: 'wrap', gap: 10 }}>
        <div>
          <h2 className="card-title">Trace Waterfall &amp; Span Hierarchy</h2>
          <p className="card-subtitle">
            Showing {visibleRows.length} of {totalSpanCount} spans · Total window{' '}
            <span className="font-mono">{formatDurationMs(totalMs)}</span>
          </p>
        </div>

        <div className="flex-row" style={{ gap: 8, flexWrap: 'wrap' }}>
          <div style={{ position: 'relative' }}>
            <Search
              size={14}
              style={{
                position: 'absolute',
                left: 9,
                top: '50%',
                transform: 'translateY(-50%)',
                color: 'var(--text-muted)',
              }}
            />
            <input
              type="text"
              className="input"
              style={{ paddingLeft: 28, height: 32, width: 185, fontSize: 12.5 }}
              placeholder="Filter service / op..."
              value={spanQuery}
              onChange={(e) => setSpanQuery(e.target.value)}
            />
          </div>

          <button type="button" className="btn btn-secondary btn-sm" onClick={expandAll}>
            <ChevronsUpDown size={13} />
            Expand All
          </button>

          <button type="button" className="btn btn-secondary btn-sm" onClick={collapseAll}>
            <ChevronsDownUp size={13} />
            Collapse All
          </button>

          <button
            type="button"
            className={`btn btn-sm ${highlightCriticalPath ? 'btn-primary' : 'btn-secondary'}`}
            onClick={onToggleCriticalPath}
            disabled={!hasCriticalPathData}
            title={
              hasCriticalPathData
                ? 'Highlight backend-computed critical path spans'
                : 'Critical path data unavailable'
            }
          >
            <GitBranch size={13} />
            {highlightCriticalPath ? 'Critical Path On' : 'Highlight Critical Path'}
          </button>
        </div>
      </div>

      <div
        className="card-body"
        style={{ padding: '10px 14px', borderBottom: '1px solid var(--border-subtle)' }}
      >
        <div className="flex-between" style={{ flexWrap: 'wrap', gap: 10 }}>
          <div className="legend-strip">
            <span className="legend-item">
              <span className="legend-swatch" style={{ backgroundColor: '#38bdf8' }} />
              Service Color
            </span>
            <span className="legend-item">
              <span
                className="legend-swatch"
                style={{ backgroundColor: '#f59e0b', boxShadow: '0 0 0 1px #fbbf24' }}
              />
              Critical Path
            </span>
            <span className="legend-item">
              <span
                className="legend-swatch"
                style={{
                  backgroundColor: '#818cf8',
                  backgroundImage:
                    'repeating-linear-gradient(-45deg, rgba(255,255,255,0.28), rgba(255,255,255,0.28) 3px, transparent 3px, transparent 6px)',
                }}
              />
              Parallel / Overlapping
            </span>
            <span className="legend-item">
              <span className="legend-swatch" style={{ backgroundColor: 'var(--status-critical)' }} />
              Error Span
            </span>
          </div>

          {hoveredSpan ? (
            <div className="text-xs font-mono text-muted" data-testid="waterfall-hover-tooltip">
              {hoveredSpan.serviceName} · {hoveredSpan.operationName} · start +
              {formatDurationMs(hoveredSpan.startOffsetMs)} · dur{' '}
              {formatDurationMs(hoveredSpan.durationMs)}
              {hoveredSpan.isCritical ? ' · [CRITICAL]' : ''}
            </div>
          ) : (
            <div className="text-xs text-muted">Hover or click any span bar to inspect</div>
          )}
        </div>
      </div>

      {visibleRows.length === 0 ? (
        <div className="card-body">
          <p className="text-muted text-sm" style={{ margin: 0 }}>
            No spans match the current filter.
          </p>
        </div>
      ) : (
        <div className="waterfall-scroll">
          <div className="waterfall-grid-container">
            <div className="waterfall-header-row">
              <span>Service &amp; Span Operation</span>
              <div className="waterfall-ruler">
                {ticks.map((tick) => (
                  <span key={tick.pct}>{tick.label}</span>
                ))}
              </div>
              <span style={{ textAlign: 'right' }}>Duration</span>
            </div>

            {visibleRows.map((span) => {
              const hasChildren = span.children && span.children.length > 0;
              const isExpanded = spanQuery.trim() ? true : expandedIds.has(span.spanId);
              const isSelected = selectedSpanId === span.spanId;
              const isDimmed = highlightCriticalPath && hasCriticalPathData && !span.isCritical;
              const isParallel = span.executionMode === 'PARALLEL' || span.overlapsSibling;

              const leftPct = Math.min(99, Math.max(0, (span.startOffsetMs / totalMs) * 100));
              const rawWidthPct = (span.durationMs / totalMs) * 100;
              const widthPct = Math.max(0.8, Math.min(100 - leftPct, rawWidthPct));

              const baseColor = span.isError
                ? 'var(--status-critical)'
                : span.isCritical && highlightCriticalPath
                  ? '#f59e0b'
                  : getServiceColor(span.serviceName);

              const rowClasses = [
                'waterfall-interactive-row',
                isSelected ? 'selected' : '',
                highlightCriticalPath && span.isCritical ? 'critical-highlight' : '',
                isDimmed ? 'dimmed' : '',
              ]
                .filter(Boolean)
                .join(' ');

              const barClasses = [
                'waterfall-bar-lg',
                span.isCritical ? 'critical' : '',
                isParallel ? 'parallel' : '',
              ]
                .filter(Boolean)
                .join(' ');

              return (
                <div
                  key={span.spanId}
                  className={rowClasses}
                  onClick={() => onSelectSpan(span)}
                  onMouseEnter={() => setHoveredSpan(span)}
                  onMouseLeave={() => setHoveredSpan(null)}
                  role="button"
                  tabIndex={0}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      onSelectSpan(span);
                    }
                  }}
                >
                  <div className="span-tree-cell" style={{ paddingLeft: `${span.depth * 18}px` }}>
                    {hasChildren ? (
                      <button
                        type="button"
                        className="tree-toggle-btn"
                        onClick={(e) => toggleExpand(span.spanId, e)}
                        aria-label={isExpanded ? 'Collapse child spans' : 'Expand child spans'}
                      >
                        {isExpanded ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
                      </button>
                    ) : (
                      <span className="tree-toggle-spacer" />
                    )}

                    <span
                      className="service-dot"
                      style={{ backgroundColor: getServiceColor(span.serviceName) }}
                    />

                    <div style={{ minWidth: 0, flex: 1 }}>
                      <div
                        className="flex-row"
                        style={{ gap: 6, minWidth: 0 }}
                      >
                        <span
                          className="text-sm"
                          style={{
                            fontWeight: hasChildren ? 600 : 500,
                            overflow: 'hidden',
                            textOverflow: 'ellipsis',
                            whiteSpace: 'nowrap',
                          }}
                          title={`${span.serviceName}: ${span.operationName}`}
                        >
                          {span.operationName}
                        </span>
                        {span.isError ? <StatusBadge status="ERROR" /> : null}
                        {span.orphan ? <StatusBadge status="WARNING" label="Orphan" /> : null}
                      </div>
                      <div className="text-xs text-muted" style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                        {span.serviceName}
                        {span.depth === 0 ? ' · Root' : ''}
                        {isParallel ? ' · Parallel' : span.depth > 0 ? ' · Seq' : ''}
                      </div>
                    </div>
                  </div>

                  <div className="waterfall-track-lg">
                    {[25, 50, 75].map((pct) => (
                      <span
                        key={pct}
                        className="waterfall-gridline"
                        style={{ left: `${pct}%` }}
                      />
                    ))}
                    <div
                      className={barClasses}
                      style={{
                        left: `${leftPct}%`,
                        width: `${widthPct}%`,
                        backgroundColor: baseColor,
                      }}
                      title={`${span.operationName} (${span.serviceName}) — Start +${formatDurationMs(span.startOffsetMs)}, Duration ${formatDurationMs(span.durationMs)}`}
                    />
                  </div>

                  <div className="font-mono text-xs" style={{ textAlign: 'right' }}>
                    <div style={{ color: 'var(--text-primary)', fontWeight: 600 }}>
                      {formatDurationMs(span.durationMs)}
                    </div>
                    <div className="text-muted">+{formatDurationMs(span.startOffsetMs)}</div>
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      )}
    </div>
  );
}
