/**
 * Shared formatting utilities for durations, timestamps, numbers, and status normalization.
 */

export function formatDurationMs(value) {
  if (value === null || value === undefined || Number.isNaN(Number(value))) {
    return '—';
  }
  const num = Number(value);
  if (num < 1000) {
    return `${Math.round(num * 100) / 100} ms`;
  }
  return `${(num / 1000).toFixed(2)} s`;
}

export function formatTimestamp(isoString) {
  if (!isoString) {
    return '—';
  }
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) {
    return String(isoString);
  }
  return date.toLocaleString(undefined, {
    year: 'numeric',
    month: 'short',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  });
}

export function formatShortTime(isoString) {
  if (!isoString) {
    return '—';
  }
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) {
    return String(isoString);
  }
  return date.toLocaleTimeString(undefined, {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  });
}

export function formatPercent(value) {
  if (value === null || value === undefined || Number.isNaN(Number(value))) {
    return '0.0%';
  }
  return `${Number(value).toFixed(2).replace(/\.00$/, '.0')}%`;
}

export function truncateId(id, visibleChars = 12) {
  if (!id) {
    return '—';
  }
  const str = String(id);
  if (str.length <= visibleChars) {
    return str;
  }
  return `${str.slice(0, visibleChars)}…`;
}
