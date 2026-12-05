import { API_BASE_URL, setApiBaseUrl } from '../api/client.js';

const PREFS_STORAGE_KEY = 'tracenest_preferences';
const LEGACY_POLL_MS_KEY = 'tracenest_poll_ms';
export const PREFS_CHANGED_EVENT = 'tracenest:prefs-changed';

export function getDefaultPreferences() {
  return {
    apiBaseUrl: API_BASE_URL,
    healthPollingSec: 30,
    alertPollingSec: 30,
    theme: 'dark',
    autoRefresh: true,
  };
}

export function validatePreferences(candidate) {
  const errors = {};
  const defaults = getDefaultPreferences();

  const rawUrl = String(candidate?.apiBaseUrl ?? defaults.apiBaseUrl).trim();
  if (!rawUrl) {
    errors.apiBaseUrl = 'Backend API Base URL is required.';
  } else if (rawUrl.startsWith('/')) {
    if (/\s/.test(rawUrl)) {
      errors.apiBaseUrl = 'Relative API path must not contain spaces.';
    }
  } else {
    try {
      const parsed = new URL(rawUrl);
      if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
        errors.apiBaseUrl = 'API Base URL must use http://, https://, or start with "/".';
      } else if (parsed.username || parsed.password) {
        errors.apiBaseUrl = 'API Base URL must not contain embedded credentials.';
      }
    } catch {
      errors.apiBaseUrl = 'Enter a valid URL (e.g. "/api" or "http://localhost:8080/api").';
    }
  }

  const healthSec = Number(candidate?.healthPollingSec);
  if (!Number.isFinite(healthSec) || healthSec < 5 || healthSec > 3600) {
    errors.healthPollingSec = 'Health polling interval must be between 5 and 3600 seconds.';
  }

  const alertSec = Number(candidate?.alertPollingSec);
  if (!Number.isFinite(alertSec) || alertSec < 5 || alertSec > 3600) {
    errors.alertPollingSec = 'Alert polling interval must be between 5 and 3600 seconds.';
  }

  const theme = candidate?.theme === 'light' ? 'light' : 'dark';
  const autoRefresh = Boolean(candidate?.autoRefresh);

  const normalizedUrl =
    rawUrl.length > 1 && rawUrl.endsWith('/') ? rawUrl.slice(0, -1) : rawUrl;

  return {
    valid: Object.keys(errors).length === 0,
    errors,
    normalized: {
      apiBaseUrl: normalizedUrl || defaults.apiBaseUrl,
      healthPollingSec: Number.isFinite(healthSec) ? Math.round(healthSec) : defaults.healthPollingSec,
      alertPollingSec: Number.isFinite(alertSec) ? Math.round(alertSec) : defaults.alertPollingSec,
      theme,
      autoRefresh,
    },
  };
}

export function applyTheme(theme) {
  if (typeof document !== 'undefined') {
    const resolved = theme === 'light' ? 'light' : 'dark';
    document.documentElement.setAttribute('data-theme', resolved);
  }
}

export function loadPreferences() {
  const defaults = getDefaultPreferences();
  if (typeof window === 'undefined' || !window.localStorage) {
    return defaults;
  }

  try {
    const raw = window.localStorage.getItem(PREFS_STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      const { valid, normalized } = validatePreferences({ ...defaults, ...parsed });
      if (valid) {
        return normalized;
      }
    }

    // Legacy single-interval fallback compatibility
    const legacyPoll = Number(window.localStorage.getItem(LEGACY_POLL_MS_KEY));
    if (Number.isFinite(legacyPoll)) {
      if (legacyPoll === 0) {
        return { ...defaults, autoRefresh: false };
      }
      if (legacyPoll >= 5000) {
        const sec = Math.round(legacyPoll / 1000);
        return { ...defaults, healthPollingSec: sec, alertPollingSec: sec };
      }
    }
  } catch {
    // Ignore malformed localStorage entries cleanly
  }

  return defaults;
}

export function savePreferences(candidate) {
  const result = validatePreferences(candidate);
  if (!result.valid) {
    return result;
  }

  const { normalized } = result;
  if (typeof window !== 'undefined' && window.localStorage) {
    window.localStorage.setItem(PREFS_STORAGE_KEY, JSON.stringify(normalized));
    window.localStorage.setItem(
      LEGACY_POLL_MS_KEY,
      normalized.autoRefresh ? String(normalized.healthPollingSec * 1000) : '0',
    );
  }

  applyTheme(normalized.theme);
  setApiBaseUrl(normalized.apiBaseUrl);

  if (typeof window !== 'undefined') {
    window.dispatchEvent(new CustomEvent(PREFS_CHANGED_EVENT, { detail: normalized }));
  }

  return result;
}

export function initializePreferences() {
  const prefs = loadPreferences();
  applyTheme(prefs.theme);
  setApiBaseUrl(prefs.apiBaseUrl);
  return prefs;
}
