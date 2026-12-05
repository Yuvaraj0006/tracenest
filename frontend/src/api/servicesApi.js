import apiClient from './client';

export const servicesApi = {
  async getAll(signal) {
    const { data } = await apiClient.get('/v1/services', { signal });
    return Array.isArray(data) ? data : [];
  },

  async getById(id, signal) {
    const { data } = await apiClient.get(`/v1/services/${encodeURIComponent(id)}`, { signal });
    return data;
  },

  async create(payload) {
    const { data } = await apiClient.post('/v1/services', payload);
    return data;
  },

  async update(id, payload) {
    const { data } = await apiClient.put(`/v1/services/${encodeURIComponent(id)}`, payload);
    return data;
  },

  async remove(id) {
    await apiClient.delete(`/v1/services/${encodeURIComponent(id)}`);
  },
};
