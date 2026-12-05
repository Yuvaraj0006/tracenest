import { AlertCircle, CheckCircle2, ShieldAlert } from 'lucide-react';
import StatusBadge from '../../common/StatusBadge';
import { formatDurationMs } from '../../../utils/formatters';
import { getDeltaIndicator } from './comparisonHelpers';

export default function ErrorsDiffPanel({ errorComparison, failedVerdict }) {
  const failedIndicator = getDeltaIndicator(failedVerdict);
  const newErrors = errorComparison?.newErrorMessages || [];
  const resolvedErrors = errorComparison?.resolvedErrorMessages || [];
  const failedA = errorComparison?.traceAFailedSpans || [];
  const failedB = errorComparison?.traceBFailedSpans || [];

  const noFailuresAtAll =
    newErrors.length === 0 && resolvedErrors.length === 0 && failedA.length === 0 && failedB.length === 0;

  return (
    <section className="card card-padded">
      <div className="flex-between" style={{ marginBottom: 12, flexWrap: 'wrap', gap: 8 }}>
        <div className="flex-row" style={{ gap: 8 }}>
          <ShieldAlert size={17} color="var(--status-danger)" />
          <div>
            <h3 className="card-title">Failed Spans &amp; Error Messages</h3>
            <p className="card-subtitle">Newly introduced, resolved, and persistent failures across both traces</p>
          </div>
        </div>
        <StatusBadge
          status={failedIndicator.status}
          label={`Trace A: ${errorComparison?.traceAErrorCount ?? 0} | Trace B: ${errorComparison?.traceBErrorCount ?? 0}`}
        />
      </div>

      {noFailuresAtAll ? (
        <div className="flex-row" style={{ gap: 8, color: 'var(--status-success)', fontSize: 13 }}>
          <CheckCircle2 size={16} />
          <span>Neither trace recorded failed spans or error messages.</span>
        </div>
      ) : (
        <div className="two-col-grid">
          <div>
            <h4 style={{ marginTop: 0, marginBottom: 8, fontSize: 13 }}>New Error Messages in Trace B</h4>
            {newErrors.length === 0 ? (
              <p className="text-xs text-muted">No new distinct span error messages in Trace B.</p>
            ) : (
              <ul style={{ margin: 0, paddingLeft: 18, fontSize: 12.5, color: 'var(--status-danger)' }}>
                {newErrors.map((msg, i) => (
                  <li key={i} className="mono">
                    {msg}
                  </li>
                ))}
              </ul>
            )}

            <h4 style={{ marginTop: 14, marginBottom: 8, fontSize: 13 }}>Trace B Failed Spans</h4>
            {failedB.length === 0 ? (
              <p className="text-xs text-muted">None.</p>
            ) : (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                {failedB.map((sp) => (
                  <div key={sp.spanId} className="card" style={{ padding: 8, fontSize: 12 }}>
                    <div className="flex-between">
                      <strong>{sp.serviceName}</strong>
                      <span className="mono">{formatDurationMs(sp.durationMs)}</span>
                    </div>
                    <div className="mono text-xs text-muted">{sp.operationName}</div>
                    <div style={{ color: 'var(--status-danger)', marginTop: 4 }}>
                      <AlertCircle size={12} style={{ verticalAlign: 'middle', marginRight: 4 }} />
                      {sp.errorMessage || 'Span marked ERROR (no errorMessage recorded)'}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>

          <div>
            <h4 style={{ marginTop: 0, marginBottom: 8, fontSize: 13 }}>Resolved Errors (Present in Trace A Only)</h4>
            {resolvedErrors.length === 0 ? (
              <p className="text-xs text-muted">No error messages resolved between Trace A and Trace B.</p>
            ) : (
              <ul style={{ margin: 0, paddingLeft: 18, fontSize: 12.5, color: 'var(--status-success)' }}>
                {resolvedErrors.map((msg, i) => (
                  <li key={i} className="mono">
                    {msg}
                  </li>
                ))}
              </ul>
            )}

            <h4 style={{ marginTop: 14, marginBottom: 8, fontSize: 13 }}>Trace A Failed Spans</h4>
            {failedA.length === 0 ? (
              <p className="text-xs text-muted">None.</p>
            ) : (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                {failedA.map((sp) => (
                  <div key={sp.spanId} className="card" style={{ padding: 8, fontSize: 12 }}>
                    <div className="flex-between">
                      <strong>{sp.serviceName}</strong>
                      <span className="mono">{formatDurationMs(sp.durationMs)}</span>
                    </div>
                    <div className="mono text-xs text-muted">{sp.operationName}</div>
                    <div style={{ marginTop: 4 }}>
                      {sp.errorMessage || 'Span marked ERROR (no errorMessage recorded)'}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </section>
  );
}
