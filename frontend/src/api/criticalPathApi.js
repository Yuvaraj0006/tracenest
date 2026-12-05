import apiClient from './client';

export const criticalPathApi = {
  async getCriticalPath(traceId, signal) {
    const { data } = await apiClient.get(
      `/v1/analysis/traces/${encodeURIComponent(traceId)}/critical-path`,
      { signal }
    );
    return data;
  },

  async getBottlenecks(traceId, signal) {
    const { data } = await apiClient.get(
      `/v1/analysis/traces/${encodeURIComponent(traceId)}/bottlenecks`,
      { signal }
    );
    return data;
  },
};
