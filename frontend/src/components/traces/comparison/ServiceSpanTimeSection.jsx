import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Legend,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import ChartCard from '../../common/ChartCard';
import EmptyState from '../../common/EmptyState';
import StatusBadge from '../../common/StatusBadge';
import { formatDurationMs, formatPercent, truncateId } from '../../../utils/formatters';
import { formatSignedDuration, getDeltaIndicator } from './comparisonHelpers';

export default function ServiceSpanTimeSection({
  traceAId,
  traceBId,
  attributionMetric,
  parallelSpanNote,
  serviceBreakdown,
}) {
  const chartData = serviceBreakdown.map((item) => ({
    service: item.serviceName,
    traceATotalSpanMs: item.totalSpanTimeAMs,
    traceBTotalSpanMs: item.totalSpanTimeBMs,
    attributedDeltaMs: item.attributedDeltaMs,
  }));

  return (
    <>
      {parallelSpanNote ? (
        <div
          className="card card-padded"
          style={{
            marginBottom: 18,
            fontSize: 12.5,
            backgroundColor: 'var(--bg-input)',
          }}
        >
          <strong>Parallel Execution Note:</strong> {parallelSpanNote}
        </div>
      ) : null}

      <div className="two-col-grid" style={{ marginBottom: 18 }}>
        <ChartCard
          title="Service Total Span Time (Trace A vs Trace B)"
          subtitle="Sum of span durations per service (total span time ms)"
          height={300}
        >
          {chartData.length === 0 ? (
            <EmptyState
              title="No Service Span Time Breakdown"
              message="Neither trace contains span-level service timing data."
            />
          ) : (
            <ResponsiveContainer width="100%" height={280}>
              <BarChart data={chartData}>
                <CartesianGrid stroke="var(--border-subtle)" strokeDasharray="3 3" />
                <XAxis dataKey="service" stroke="var(--text-muted)" fontSize={12} />
                <YAxis stroke="var(--text-muted)" fontSize={12} unit=" ms" />
                <Tooltip
                  contentStyle={{
                    backgroundColor: 'var(--bg-surface)',
                    border: '1px solid var(--border-default)',
                    borderRadius: 8,
                  }}
                />
                <Legend />
                <Bar
                  dataKey="traceATotalSpanMs"
                  name={`Trace A (${truncateId(traceAId, 10)})`}
                  fill="#38bdf8"
                  radius={[4, 4, 0, 0]}
                />
                <Bar
                  dataKey="traceBTotalSpanMs"
                  name={`Trace B (${truncateId(traceBId, 10)})`}
                  fill="#818cf8"
                  radius={[4, 4, 0, 0]}
                />
              </BarChart>
            </ResponsiveContainer>
          )}
        </ChartCard>

        <ChartCard
          title={`Service Delta (${attributionMetric})`}
          subtitle="Positive values (red) indicate slower execution; negative values (green) indicate improvements"
          height={300}
        >
          {chartData.length === 0 ? (
            <EmptyState
              title="No Delta Data"
              message="No service timing differences could be computed because span data is missing."
            />
          ) : (
            <ResponsiveContainer width="100%" height={280}>
              <BarChart data={chartData}>
                <CartesianGrid stroke="var(--border-subtle)" strokeDasharray="3 3" />
                <XAxis dataKey="service" stroke="var(--text-muted)" fontSize={12} />
                <YAxis stroke="var(--text-muted)" fontSize={12} unit=" ms" />
                <ReferenceLine y={0} stroke="var(--text-muted)" />
                <Tooltip
                  contentStyle={{
                    backgroundColor: 'var(--bg-surface)',
                    border: '1px solid var(--border-default)',
                    borderRadius: 8,
                  }}
                />
                <Bar dataKey="attributedDeltaMs" name={`Delta (${attributionMetric})`} radius={[4, 4, 0, 0]}>
                  {chartData.map((entry) => (
                    <Cell
                      key={entry.service}
                      fill={
                        entry.attributedDeltaMs > 0
                          ? '#f87171'
                          : entry.attributedDeltaMs < 0
                            ? '#34d399'
                            : '#94a3b8'
                      }
                    />
                  ))}
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          )}
        </ChartCard>
      </div>

      <section className="card" style={{ marginBottom: 18 }}>
        <div className="card-header">
          <div>
            <h3 className="card-title">Per-Service Total Span Time Breakdown</h3>
            <p className="card-subtitle">
              Comparison of summed total span time (ms), {attributionMetric} delta, spans, and errors
            </p>
          </div>
        </div>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th>Service</th>
                <th>Total Span Time (A)</th>
                <th>Total Span Time (B)</th>
                <th>Total Span Delta</th>
                <th>Attributed Delta ({attributionMetric})</th>
                <th>Share</th>
                <th>Spans (A → B)</th>
                <th>Failed (A → B)</th>
                <th>Indicator</th>
              </tr>
            </thead>
            <tbody>
              {serviceBreakdown.length === 0 ? (
                <tr>
                  <td colSpan={9} style={{ textAlign: 'center', color: 'var(--text-muted)', padding: 20 }}>
                    No service spans recorded for either trace.
                  </td>
                </tr>
              ) : (
                serviceBreakdown.map((svc) => {
                  const ind = getDeltaIndicator(svc.verdict);
                  return (
                    <tr key={svc.serviceName}>
                      <td style={{ fontWeight: 600 }}>{svc.serviceName}</td>
                      <td className="mono">{formatDurationMs(svc.totalSpanTimeAMs)}</td>
                      <td className="mono">{formatDurationMs(svc.totalSpanTimeBMs)}</td>
                      <td className="mono">
                        {formatSignedDuration(svc.totalSpanTimeDeltaMs)}
                        {svc.totalSpanTimeDeltaPct != null
                          ? ` (${svc.totalSpanTimeDeltaPct > 0 ? '+' : ''}${formatPercent(svc.totalSpanTimeDeltaPct, 1)})`
                          : ''}
                      </td>
                      <td className="mono" style={{ color: ind.color, fontWeight: 600 }}>
                        {formatSignedDuration(svc.attributedDeltaMs)}
                      </td>
                      <td className="mono">
                        {svc.attributionSharePct > 0 ? formatPercent(svc.attributionSharePct, 1) : '—'}
                      </td>
                      <td className="mono">
                        {svc.traceASpanCount} → {svc.traceBSpanCount}
                      </td>
                      <td className="mono">
                        {svc.traceAFailedCount} → {svc.traceBFailedCount}
                      </td>
                      <td>
                        <StatusBadge status={ind.status} label={ind.label} />
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </section>
    </>
  );
}
