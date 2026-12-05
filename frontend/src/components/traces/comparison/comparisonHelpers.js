import { ArrowDownRight, ArrowRightLeft, ArrowUpRight, Minus } from 'lucide-react';
import { formatDurationMs } from '../../../utils/formatters';

export function getDeltaIndicator(verdict) {
  const v = String(verdict || 'UNCHANGED').toUpperCase();
  if (v === 'IMPROVEMENT' || v === 'REDUCED') {
    return { status: 'OK', label: v, color: 'var(--status-success)', Icon: ArrowDownRight };
  }
  if (v === 'REGRESSION' || v === 'INCREASED' || v === 'ADDED') {
    return { status: 'ERROR', label: v, color: 'var(--status-danger)', Icon: ArrowUpRight };
  }
  if (v === 'MIXED' || v === 'REMOVED') {
    return { status: 'WARNING', label: v, color: 'var(--status-warning)', Icon: ArrowRightLeft };
  }
  return { status: 'NEUTRAL', label: 'UNCHANGED', color: 'var(--text-muted)', Icon: Minus };
}

export function formatSignedDuration(deltaMs) {
  if (deltaMs == null) return '—';
  if (deltaMs === 0) return '0 ms';
  return `${deltaMs > 0 ? '+' : ''}${formatDurationMs(deltaMs)}`;
}

export function formatSignedCount(delta) {
  if (delta == null) return '—';
  if (delta === 0) return '0';
  return `${delta > 0 ? '+' : ''}${delta}`;
}
