import { FileSearch, Info } from 'lucide-react';
import StatusBadge from '../../common/StatusBadge';
import { getDeltaIndicator } from './comparisonHelpers';

export default function ComparisonInsightsPanel({ insights }) {
  if (!insights) {
    return null;
  }

  const verdictIndicator = getDeltaIndicator(insights.verdict);

  return (
    <section className="card card-padded" style={{ marginBottom: 18 }} data-testid="comparison-insights-panel">
      <div className="flex-between" style={{ gap: 12, flexWrap: 'wrap', marginBottom: 12 }}>
        <div className="flex-row" style={{ gap: 10 }}>
          <FileSearch size={20} color="var(--accent-cyan)" />
          <div>
            <h2 className="card-title" style={{ marginBottom: 2 }}>
              Evidence-based summary (rule-based)
            </h2>
            <p className="card-subtitle" style={{ margin: 0 }}>
              {insights.headline}
            </p>
          </div>
        </div>
        <div className="flex-row" style={{ gap: 8 }}>
          <StatusBadge status={verdictIndicator.status} label={insights.verdict} />
          <StatusBadge
            status={insights.confidence === 'HIGH' ? 'OK' : insights.confidence === 'LIMITED' ? 'WARNING' : 'INFO'}
            label={`Confidence: ${insights.confidence}`}
          />
        </div>
      </div>

      <p style={{ marginTop: 0, marginBottom: 14, lineHeight: 1.6, fontSize: 13.5 }}>
        {insights.summaryNarrative}
      </p>

      <div className="two-col-grid" style={{ gap: 14 }}>
        <div className="card" style={{ backgroundColor: 'var(--bg-input)', padding: 12 }}>
          <div className="text-xs text-muted uppercase" style={{ marginBottom: 8, fontWeight: 600 }}>
            Key Measured Findings
          </div>
          <ul style={{ margin: 0, paddingLeft: 18, display: 'flex', flexDirection: 'column', gap: 6, fontSize: 13 }}>
            {(insights.keyFindings || []).map((finding, idx) => (
              <li key={idx}>{finding}</li>
            ))}
          </ul>
        </div>

        <div className="card" style={{ backgroundColor: 'var(--bg-input)', padding: 12 }}>
          <div className="text-xs text-muted uppercase" style={{ marginBottom: 8, fontWeight: 600 }}>
            Observed Telemetry Evidence ({insights.evidenceItems?.length ?? 0})
          </div>
          {(insights.evidenceItems || []).length === 0 ? (
            <p className="text-sm text-muted" style={{ margin: 0 }}>
              No span-level evidence records were available.
            </p>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              {insights.evidenceItems.map((item, idx) => (
                <div key={idx} style={{ fontSize: 12.5, borderLeft: '2px solid var(--accent-cyan)', paddingLeft: 8 }}>
                  <div className="flex-row" style={{ gap: 6, marginBottom: 2, flexWrap: 'wrap' }}>
                    <span className="badge badge-neutral">{item.category}</span>
                    <span className="mono text-xs" style={{ fontWeight: 600 }}>{item.traceReference}</span>
                    <span className="text-xs text-muted">{item.metric}</span>
                  </div>
                  <div>{item.observation}</div>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>

      {(insights.limitations || []).length > 0 ? (
        <div
          style={{
            marginTop: 12,
            padding: '10px 12px',
            borderRadius: 'var(--radius-sm)',
            backgroundColor: 'var(--status-warning-soft)',
            border: '1px solid var(--status-warning)',
            fontSize: 12.5,
            display: 'flex',
            gap: 8,
            alignItems: 'flex-start',
          }}
        >
          <Info size={16} style={{ flexShrink: 0, marginTop: 2 }} />
          <div>
            <strong>Evidence Limitations:</strong> {insights.limitations.join(' ')}
          </div>
        </div>
      ) : null}
    </section>
  );
}
