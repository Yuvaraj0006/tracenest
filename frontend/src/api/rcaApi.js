import apiClient from './client';

export const rcaApi = {
  async listIncidents({ page = 0, size = 20, sortBy = 'analysisTimestamp', sortDir = 'desc', status, severity } = {}, signal) {
    const params = { page, size, sortBy, sortDir };
    if (status) params.status = status;
    if (severity) params.severity = severity;

    const { data } = await apiClient.get('/v1/rca/incidents', { params, signal });
    return data;
  },

  async getIncidentById(incidentId, signal) {
    const { data } = await apiClient.get(`/v1/rca/incidents/${encodeURIComponent(incidentId)}`, { signal });
    return data;
  },

  async analyzeAnomaly(anomalyId) {
    const { data } = await apiClient.post(`/v1/rca/analyze/${encodeURIComponent(anomalyId)}`);
    return data;
  },

  async getRcaForAnomaly(anomalyId, signal) {
    const { data } = await apiClient.get(`/v1/rca/anomalies/${encodeURIComponent(anomalyId)}`, { signal });
    return data;
  },
};
