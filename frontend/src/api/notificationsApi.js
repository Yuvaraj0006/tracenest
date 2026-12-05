import apiClient from './client';

export const notificationsApi = {
  async list(params = {}, signal) {
    const { data } = await apiClient.get('/v1/notifications', { params, signal });
    return data;
  },

  async listUnread(params = {}, signal) {
    const { data } = await apiClient.get('/v1/notifications/unread', { params, signal });
    return data;
  },

  async markRead(id) {
    const { data } = await apiClient.patch(`/v1/notifications/${encodeURIComponent(id)}/read`);
    return data;
  },

  async markAllRead() {
    const { data } = await apiClient.patch('/v1/notifications/read-all');
    return data;
  },
};
