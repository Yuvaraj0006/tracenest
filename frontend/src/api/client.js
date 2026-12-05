import axios from 'axios';

const envBaseUrl = import.meta.env?.VITE_API_BASE_URL?.trim();
export const API_BASE_URL = envBaseUrl || '/api';

const apiClient = axios.create({
  baseURL: API_BASE_URL,
  timeout: 15000,
  headers: {
    'Content-Type': 'application/json',
    Accept: 'application/json',
  },
});

export function setApiBaseUrl(nextBaseUrl) {
  const normalized = String(nextBaseUrl || '').trim();
  apiClient.defaults.baseURL = normalized || API_BASE_URL;
}

export function getEffectiveApiBaseUrl() {
  return apiClient.defaults.baseURL || API_BASE_URL;
}

/**
 * Normalize backend error payloads into clean, user-friendly Error objects
 * without exposing raw internal stack traces or network noise.
 */
apiClient.interceptors.response.use(
  (response) => response,
  (error) => {
    if (axios.isCancel(error)) {
      return Promise.reject(error);
    }

    const status = error.response?.status ?? null;
    const data = error.response?.data;

    let message = 'Unable to reach TraceNest backend.';
    if (data && typeof data === 'object') {
      if (data.errors && typeof data.errors === 'object') {
        const fieldSummary = Object.entries(data.errors)
          .map(([field, msg]) => `${field}: ${msg}`)
          .join('; ');
        message = fieldSummary || data.message || message;
      } else if (data.message) {
        message = data.message;
      } else if (data.error) {
        message = data.error;
      }
    } else if (error.code === 'ECONNABORTED') {
      message = 'Request timed out while waiting for the backend.';
    } else if (error.message) {
      message = error.message;
    }

    const normalized = new Error(message);
    normalized.status = status;
    normalized.details = data ?? null;
    normalized.isNetworkError = !error.response;
    return Promise.reject(normalized);
  }
);

export function isCanceledError(error) {
  return axios.isCancel(error) || error?.name === 'CanceledError';
}

export default apiClient;
