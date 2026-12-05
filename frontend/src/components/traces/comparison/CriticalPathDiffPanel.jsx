import { Link } from 'react-router-dom';
import { Route as RouteIcon } from 'lucide-react';
import StatusBadge from '../../common/StatusBadge';
import { formatDurationMs } from '../../../utils/formatters';
import { formatSignedDuration, getDeltaIndicator } from './comparisonHelpers';

export default function CriticalPathDiffPanel({ traceAId, traceBId, criticalPathComparison }) {
  const cpIndicator = getDeltaIndicator(criticalPathComparison?.verdict);

  return (
    <section className="card card-padded" style={{ marginBottom: 18 }}>
      <div className="flex-between" style={{ marginBottom: 12, flexWrap: 'wrap', gap: 8 }}>
        <div className="flex-row" style={{ gap: 8 }}>
          <RouteIcon size={17} color="var(--accent-cyan)" />
          <div>
            <h3 className="card-title">Critical Path Comparison</h3>
            <p className="card-subtitle">Determining execution chains for Trace A vs Trace B</p>
          </div>
        </div>
        <StatusBadge
          status={cpIndicator.status}
          label={`Critical Path ${formatSignedDuration(criticalPathComparison?.deltaMs)}`}
        />
      </div>

      <div className="two-col-grid">
        {[
          {
            title: 'Trace A Critical Path',
            traceId: traceAId,
            durationMs: criticalPathComparison?.traceADurationMs ?? 0,
            bottleneckSvc: criticalPathComparison?.traceABottleneckService,
            bottleneckOp: criticalPathComparison?.traceABottleneckOperation,
            chain: criticalPathComparison?.traceACriticalChain || [],
          },
          {
            title: 'Trace B Critical Path',
            traceId: traceBId,
            durationMs: criticalPathComparison?.traceBDurationMs ?? 0,
            bottleneckSvc: criticalPathComparison?.traceBBottleneckService,
            bottleneckOp: criticalPathComparison?.traceBBottleneckOperation,
            chain: criticalPathComparison?.traceBCriticalChain || [],
          },
        ].map((side) => (
          <div key={side.title} className="card" style={{ backgroundColor: 'var(--bg-input)', padding: 12 }}>
            <div className="flex-between" style={{ marginBottom: 8 }}>
              <strong>{side.title}</strong>
              <span className="mono">{formatDurationMs(side.durationMs)}</span>
            </div>
            <div className="text-xs text-muted" style={{ marginBottom: 8 }}>
              Primary bottleneck:{' '}
              <span className="mono">
                {side.bottleneckSvc || '—'} {side.bottleneckOp ? `· ${side.bottleneckOp}` : ''}
              </span>
            </div>
            {side.chain.length === 0 ? (
              <p className="text-xs text-muted" style={{ margin: 0 }}>
                No critical path spans recorded.
              </p>
            ) : (
              <ol style={{ margin: 0, paddingLeft: 18, fontSize: 12.5, display: 'flex', flexDirection: 'column', gap: 4 }}>
                {side.chain.map((step, idx) => (
                  <li key={idx} className="mono">
                    {step}
                  </li>
                ))}
              </ol>
            )}
            <div style={{ marginTop: 10 }}>
              <Link to={`/critical-path/${encodeURIComponent(side.traceId)}`} className="btn btn-secondary btn-sm">
                Open Critical Path View
              </Link>
            </div>
          </div>
        ))}
      </div>
    </section>
  );
}
