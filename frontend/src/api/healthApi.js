import apiClient from './client';

export const healthApi = {
  async getHealth(signal) {
    const { data } = await apiClient.get('/v1/health', { signal });
    return data;
  },

  async getActuatorHealth(signal) {
    const { data } = await apiClient.get('/actuator/health', { signal });
    return data;
  },

  async triggerDemoTrace(signal) {
    const { data } = await apiClient.get('/v1/demo/trace', { signal });
    return data;
  },

  async getServicesHealth(signal) {
    const { data } = await apiClient.get('/v1/health/services', { signal });
    return Array.isArray(data) ? data : [];
  },

  async getServiceHealth(serviceId, signal) {
    const { data } = await apiClient.get(
      `/v1/health/services/${encodeURIComponent(serviceId)}`,
      { signal },
    );
    return data;
  },

  async checkServiceHealth(serviceId) {
    const { data } = await apiClient.post(
      `/v1/health/services/${encodeURIComponent(serviceId)}/check`,
    );
    return data;
  },

  async checkAllServicesHealth() {
    const { data } = await apiClient.post('/v1/health/services/check-all');
    return Array.isArray(data) ? data : [];
  },

  async getHealthSummary(signal) {
    const { data } = await apiClient.get('/v1/health/summary', { signal });
    return data;
  },

  async getServiceHistory(serviceId, { limit = 50, from, to } = {}, signal) {
    const params = { limit };
    if (from) params.from = from;
    if (to) params.to = to;
    const { data } = await apiClient.get(
      `/v1/health/services/${encodeURIComponent(serviceId)}/history`,
      { params, signal },
    );
    return Array.isArray(data) ? data : [];
  },
};
