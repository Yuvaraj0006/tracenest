import apiClient from './client';

export const anomaliesApi = {
  async list({ page = 0, size = 20, sortBy = 'detectedAt', sortDir = 'desc', serviceName, severity, type } = {}, signal) {
    const params = { page, size, sortBy, sortDir };
    if (serviceName) params.serviceName = serviceName;
    if (severity) params.severity = severity;
    if (type) params.type = type;

    const { data } = await apiClient.get('/v1/anomalies', { params, signal });
    return data;
  },

  async getById(id, signal) {
    const { data } = await apiClient.get(`/v1/anomalies/${encodeURIComponent(id)}`, { signal });
    return data;
  },

  async listByService(serviceName, { page = 0, size = 20, severity, type } = {}, signal) {
    const params = { page, size };
    if (severity) params.severity = severity;
    if (type) params.type = type;

    const { data } = await apiClient.get(
      `/v1/anomalies/services/${encodeURIComponent(serviceName)}`,
      { params, signal }
    );
    return data;
  },

  async getSummary(signal) {
    const { data } = await apiClient.get('/v1/anomalies/summary', { signal });
    return data;
  },
};
