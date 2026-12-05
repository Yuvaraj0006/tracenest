export default function StatusBadge({ status, label }) {
  const normalized = String(status ?? '').toUpperCase();
  const display = label ?? (status || 'UNKNOWN');

  let variant = 'badge-neutral';
  if (
    ['ACTIVE', 'UP', 'OK', 'HEALTHY', 'SUCCESS', 'OPEN', 'LOW', '2XX', 'RESOLVED'].includes(normalized)
  ) {
    variant = normalized === 'OPEN' ? 'badge-info' : 'badge-success';
  }
  if (normalized === 'LOW') {
    variant = 'badge-info';
  }
  if (['DEGRADED', 'WARNING', 'MEDIUM', 'MODERATE', 'INCONCLUSIVE', 'PARALLEL'].includes(normalized)) {
    variant = 'badge-warning';
  }
  if (
    ['DOWN', 'INACTIVE', 'ERROR', 'CRITICAL', 'HIGH', 'FAILED', 'UNHEALTHY'].includes(normalized)
  ) {
    variant = 'badge-danger';
  }
  if (/^[23]\d{2}$/.test(normalized)) {
    variant = 'badge-success';
  } else if (/^4\d{2}$/.test(normalized)) {
    variant = 'badge-warning';
  } else if (/^5\d{2}$/.test(normalized)) {
    variant = 'badge-danger';
  }

  return <span className={`badge ${variant}`}>{display}</span>;
}
