import apiClient from './client';

export const alertsApi = {
  async listRules(signal) {
    const { data } = await apiClient.get('/v1/alerts/rules', { signal });
    return Array.isArray(data) ? data : [];
  },

  async createRule(payload) {
    const { data } = await apiClient.post('/v1/alerts/rules', payload);
    return data;
  },

  async updateRule(id, payload) {
    const { data } = await apiClient.put(`/v1/alerts/rules/${encodeURIComponent(id)}`, payload);
    return data;
  },

  async toggleRule(id, enabled) {
    const { data } = await apiClient.patch(
      `/v1/alerts/rules/${encodeURIComponent(id)}/toggle`,
      null,
      { params: { enabled } },
    );
    return data;
  },

  async deleteRule(id) {
    await apiClient.delete(`/v1/alerts/rules/${encodeURIComponent(id)}`);
  },

  async listAlerts(params = {}, signal) {
    const { data } = await apiClient.get('/v1/alerts', { params, signal });
    return data;
  },

  async acknowledgeAlert(id, payload = { actor: 'sre-console' }) {
    const { data } = await apiClient.post(
      `/v1/alerts/${encodeURIComponent(id)}/acknowledge`,
      payload,
    );
    return data;
  },

  async resolveAlert(id, payload = { note: 'Resolved via dashboard' }) {
    const { data } = await apiClient.post(
      `/v1/alerts/${encodeURIComponent(id)}/resolve`,
      payload,
    );
    return data;
  },

  async evaluateNow() {
    const { data } = await apiClient.post('/v1/alerts/evaluate');
    return data;
  },

  async getSummary(signal) {
    const { data } = await apiClient.get('/v1/alerts/summary', { signal });
    return data;
  },
};
