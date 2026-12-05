export default function MetricCard({ label, value, hint, icon: Icon, tone = 'info' }) {
  const toneColors = {
    info: { bg: 'var(--accent-blue-soft)', fg: 'var(--accent-cyan)' },
    success: { bg: 'var(--status-success-soft)', fg: 'var(--status-success)' },
    warning: { bg: 'var(--status-warning-soft)', fg: 'var(--status-warning)' },
    danger: { bg: 'var(--status-danger-soft)', fg: 'var(--status-danger)' },
  };
  const colors = toneColors[tone] || toneColors.info;

  return (
    <div className="metric-card">
      <div className="metric-card-top">
        <span className="metric-card-label">{label}</span>
        {Icon && (
          <span
            className="metric-card-icon"
            style={{ backgroundColor: colors.bg, color: colors.fg }}
          >
            <Icon size={16} />
          </span>
        )}
      </div>
      <div className="metric-card-value">{value}</div>
      {hint && <div className="metric-card-hint">{hint}</div>}
    </div>
  );
}
