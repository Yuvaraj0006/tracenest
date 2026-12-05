import StatusBadge from '../../common/StatusBadge';
import { formatDurationMs } from '../../../utils/formatters';
import { formatSignedDuration, getDeltaIndicator } from './comparisonHelpers';

export default function OperationDiffTable({ operationDiffs }) {
  return (
    <section className="card" style={{ marginBottom: 18 }}>
      <div className="card-header">
        <div>
          <h3 className="card-title">Operation-Level Total Span Time Comparison</h3>
          <p className="card-subtitle">Span operations grouped by service and operation name</p>
        </div>
      </div>
      <div className="table-scroll">
        <table className="data-table">
          <thead>
            <tr>
              <th>Service</th>
              <th>Operation</th>
              <th>Trace A (ms)</th>
              <th>Trace B (ms)</th>
              <th>Delta</th>
              <th>Failed (A → B)</th>
              <th>Status</th>
            </tr>
          </thead>
          <tbody>
            {operationDiffs.length === 0 ? (
              <tr>
                <td colSpan={7} style={{ textAlign: 'center', color: 'var(--text-muted)', padding: 20 }}>
                  No operations recorded in either trace.
                </td>
              </tr>
            ) : (
              operationDiffs.slice(0, 15).map((op) => {
                const ind = getDeltaIndicator(op.verdict);
                return (
                  <tr key={`${op.serviceName}::${op.operationName}`}>
                    <td style={{ fontWeight: 600 }}>{op.serviceName}</td>
                    <td className="mono text-xs">{op.operationName}</td>
                    <td className="mono">
                      {formatDurationMs(op.traceAMs)} ({op.traceACount})
                    </td>
                    <td className="mono">
                      {formatDurationMs(op.traceBMs)} ({op.traceBCount})
                    </td>
                    <td className="mono" style={{ color: ind.color, fontWeight: 600 }}>
                      {formatSignedDuration(op.deltaMs)}
                    </td>
                    <td className="mono">
                      {op.traceAFailedCount} → {op.traceBFailedCount}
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
  );
}
