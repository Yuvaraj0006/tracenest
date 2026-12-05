import apiClient from './client';

export const tracesApi = {
  async list(
    { page = 0, size = 20, service, traceId, status, environment, from, to, q } = {},
    signal,
  ) {
    const params = { page, size };
    if (service && service !== 'ALL') params.service = service;
    if (traceId && traceId.trim()) params.traceId = traceId.trim();
    if (status && status !== 'ALL') params.status = status;
    if (environment && environment !== 'ALL') params.environment = environment;
    if (from) params.from = from;
    if (to) params.to = to;
    if (q && q.trim()) params.q = q.trim();

    const { data } = await apiClient.get('/v1/traces', { params, signal });
    return data;
  },

  async getByTraceId(traceId, signal) {
    const { data } = await apiClient.get(`/v1/traces/${encodeURIComponent(traceId)}`, { signal });
    return data;
  },

  async analyzeTrace(traceId, signal) {
    const { data } = await apiClient.get(`/v1/analysis/traces/${encodeURIComponent(traceId)}`, { signal });
    return data;
  },

  async getServicesPerformance(signal) {
    const { data } = await apiClient.get('/v1/analysis/services', { signal });
    return Array.isArray(data) ? data : [];
  },

  async getAnalyticsSummary(signal) {
    const { data } = await apiClient.get('/v1/analytics/summary', { signal });
    return data;
  },

  async getAnalyticsLatency(signal) {
    const { data } = await apiClient.get('/v1/analytics/latency', { signal });
    return data;
  },

  async getSlowSpans({ page = 0, size = 20, sortBy = 'durationMs', sortDir = 'desc', minDurationMs } = {}, signal) {
    const params = { page, size, sortBy, sortDir };
    if (minDurationMs !== undefined && minDurationMs !== null && minDurationMs !== '') {
      params.minDurationMs = minDurationMs;
    }
    const { data } = await apiClient.get('/v1/analysis/slow-spans', { params, signal });
    return data;
  },

  async getErrors(limit = 10, signal) {
    const { data } = await apiClient.get('/v1/analysis/errors', {
      params: { limit },
      signal,
    });
    return data;
  },

  async compareTraces(traceA, traceB, signal) {
    const { data } = await apiClient.get('/v1/traces/compare', {
      params: { traceA, traceB },
      signal,
    });
    return data;
  },
};
