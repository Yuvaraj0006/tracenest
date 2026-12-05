import { Link } from 'react-router-dom';
import { CheckCircle2 } from 'lucide-react';
import MetricCard from '../../common/MetricCard';
import StatusBadge from '../../common/StatusBadge';
import { formatDurationMs, formatPercent, formatTimestamp, truncateId } from '../../../utils/formatters';
import { formatSignedCount, formatSignedDuration, getDeltaIndicator } from './comparisonHelpers';

export default function ComparisonSummaryCards({
  traceA,
  traceB,
  attributionMetric,
  durationComparison,
  criticalPathComparison,
  spanCountComparison,
  failedSpanComparison,
  regressionContributors,
}) {
  const durationIndicator = getDeltaIndicator(durationComparison?.verdict);
  const cpIndicator = getDeltaIndicator(criticalPathComparison?.verdict);
  const spanIndicator = getDeltaIndicator(spanCountComparison?.verdict);
  const failedIndicator = getDeltaIndicator(failedSpanComparison?.verdict);

  return (
    <>
      <section className="metrics-grid cols-4" style={{ marginBottom: 18 }}>
        <MetricCard
          label="Total Duration Delta"
          value={formatSignedDuration(durationComparison?.deltaMs)}
          hint={`${formatDurationMs(durationComparison?.traceAMs)} → ${formatDurationMs(durationComparison?.traceBMs)}${
            durationComparison?.deltaPercentage != null
              ? ` (${durationComparison.deltaPercentage > 0 ? '+' : ''}${formatPercent(durationComparison.deltaPercentage, 1)})`
              : ''
          }`}
          accent={
            durationIndicator.status === 'OK'
              ? 'var(--status-success)'
              : durationIndicator.status === 'ERROR'
                ? 'var(--status-danger)'
                : 'var(--text-secondary)'
          }
          badge={<StatusBadge status={durationIndicator.status} label={durationIndicator.label} />}
        />

        <MetricCard
          label="Critical Path Delta"
          value={formatSignedDuration(criticalPathComparison?.deltaMs)}
          hint={`${formatDurationMs(criticalPathComparison?.traceADurationMs)} → ${formatDurationMs(criticalPathComparison?.traceBDurationMs)}`}
          accent={
            cpIndicator.status === 'OK'
              ? 'var(--status-success)'
              : cpIndicator.status === 'ERROR'
                ? 'var(--status-danger)'
                : 'var(--text-secondary)'
          }
          badge={<StatusBadge status={cpIndicator.status} label={cpIndicator.label} />}
        />

        <MetricCard
          label="Span Count Diff"
          value={formatSignedCount(spanCountComparison?.delta)}
          hint={`${spanCountComparison?.traceACount ?? 0} spans → ${spanCountComparison?.traceBCount ?? 0} spans`}
          badge={<StatusBadge status={spanIndicator.status} label={spanIndicator.label} />}
        />

        <MetricCard
          label="Failed Spans Diff"
          value={formatSignedCount(failedSpanComparison?.delta)}
          hint={`${failedSpanComparison?.traceACount ?? 0} failed → ${failedSpanComparison?.traceBCount ?? 0} failed`}
          accent={
            failedIndicator.status === 'OK'
              ? 'var(--status-success)'
              : failedIndicator.status === 'ERROR'
                ? 'var(--status-danger)'
                : 'var(--text-secondary)'
          }
          badge={<StatusBadge status={failedIndicator.status} label={failedIndicator.label} />}
        />
      </section>

      <section className="card card-padded" style={{ marginBottom: 18 }}>
        <div className="flex-between" style={{ marginBottom: 12, flexWrap: 'wrap', gap: 8 }}>
          <div>
            <h3 className="card-title">Services Causing Additional Latency</h3>
            <p className="card-subtitle">
              Attributed consistently using <strong>{attributionMetric}</strong> in Trace B vs Trace A
            </p>
          </div>
          {criticalPathComparison?.bottleneckShifted ? (
            <StatusBadge
              status="WARNING"
              label={`Bottleneck shifted → ${criticalPathComparison.traceBBottleneckService || 'Unknown'}`}
            />
          ) : null}
        </div>

        {regressionContributors.length === 0 ? (
          <div className="flex-row" style={{ gap: 8, color: 'var(--status-success)', fontSize: 13 }}>
            <CheckCircle2 size={16} />
            <span>No service showed increased latency in Trace B compared to Trace A.</span>
          </div>
        ) : (
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: 12 }}>
            {regressionContributors.map((svc) => (
              <div
                key={svc.serviceName}
                className="card"
                style={{
                  padding: 12,
                  borderColor: 'var(--status-danger)',
                  backgroundColor: 'var(--bg-input)',
                }}
              >
                <div className="flex-between" style={{ marginBottom: 6 }}>
                  <span style={{ fontWeight: 600 }}>{svc.serviceName}</span>
                  <StatusBadge
                    status="ERROR"
                    label={`${formatSignedDuration(svc.attributedDeltaMs)} (${svc.attributionMetric})`}
                  />
                </div>
                <div className="text-xs text-muted" style={{ marginBottom: 4 }}>
                  {svc.attributionMetric}:{' '}
                  <span className="mono">
                    {formatDurationMs(svc.attributedAMs)} → {formatDurationMs(svc.attributedBMs)}
                  </span>
                  {svc.attributionSharePct > 0
                    ? ` (${formatPercent(svc.attributionSharePct, 1)} share)`
                    : ''}
                </div>
                <div className="text-xs text-muted">
                  Total span time:{' '}
                  <span className="mono">
                    {formatDurationMs(svc.totalSpanTimeAMs)} → {formatDurationMs(svc.totalSpanTimeBMs)}
                  </span>
                </div>
              </div>
            ))}
          </div>
        )}
      </section>

      <div className="two-col-grid" style={{ marginBottom: 18 }}>
        {[
          { title: 'Trace A (Baseline)', data: traceA },
          { title: 'Trace B (Target)', data: traceB },
        ].map(({ title, data }) => (
          <div key={title} className="card card-padded">
            <div className="flex-between" style={{ marginBottom: 12, gap: 8 }}>
              <div style={{ minWidth: 0 }}>
                <span className="text-xs text-muted uppercase">{title}</span>
                <h3 className="card-title" style={{ marginTop: 2 }}>
                  {data.httpMethod} {data.endpoint}
                </h3>
                <div className="font-mono text-xs text-muted">
                  {truncateId(data.traceId, 20)} · {data.environment || 'default'} · {formatTimestamp(data.timestamp)}
                </div>
              </div>
              <div className="flex-row" style={{ gap: 6, flexShrink: 0 }}>
                {data.demo ? <StatusBadge status="WARNING" label="DEMO DATA" /> : null}
                {data.statusCode != null ? <StatusBadge status={String(data.statusCode)} /> : null}
                <Link to={`/traces/${encodeURIComponent(data.traceId)}`} className="btn btn-secondary btn-sm">
                  Explore
                </Link>
              </div>
            </div>

            <div className="detail-kv-list">
              <div className="detail-kv-row" style={{ flexDirection: 'row', justifyContent: 'space-between' }}>
                <span className="detail-kv-label">Total Request Duration</span>
                <span className="detail-kv-value font-mono" style={{ fontWeight: 600 }}>
                  {formatDurationMs(data.totalDurationMs)}
                </span>
              </div>
              <div className="detail-kv-row" style={{ flexDirection: 'row', justifyContent: 'space-between' }}>
                <span className="detail-kv-label">Critical Path Duration</span>
                <span className="detail-kv-value font-mono">
                  {formatDurationMs(data.criticalPathDurationMs)} ({formatPercent(data.criticalPathRatioPct, 1)})
                </span>
              </div>
              <div className="detail-kv-row" style={{ flexDirection: 'row', justifyContent: 'space-between' }}>
                <span className="detail-kv-label">Span Count / Failed Spans</span>
                <span className="detail-kv-value font-mono">
                  {data.spanCount} total / {data.failedSpanCount} failed
                </span>
              </div>
              <div
                className="detail-kv-row"
                style={{ flexDirection: 'row', justifyContent: 'space-between', borderBottom: 'none', paddingBottom: 0 }}
              >
                <span className="detail-kv-label">Slowest Service</span>
                <span className="detail-kv-value font-mono">
                  {data.slowestService || '—'}
                  {data.criticalSlowestOperation ? ` (${data.criticalSlowestOperation})` : ''}
                </span>
              </div>
            </div>
          </div>
        ))}
      </div>
    </>
  );
}
