import { useCallback, useEffect, useState } from 'react';
import { healthApi } from '../api/healthApi';
import { anomaliesApi } from '../api/anomaliesApi';
import { alertsApi } from '../api/alertsApi';
import { isCanceledError } from '../api/client';

/**
 * Shared hook polling backend connectivity (/v1/health), active anomaly count,
 * and unread alert notifications at independent configured intervals.
 */
export function useBackendHealth(healthPollIntervalMs = 30000, alertPollIntervalMs = healthPollIntervalMs) {
  const [status, setStatus] = useState('checking'); // 'up' | 'down' | 'checking'
  const [anomalyCount, setAnomalyCount] = useState(0);
  const [unreadNotifications, setUnreadNotifications] = useState(0);
  const [lastChecked, setLastChecked] = useState(null);

  const refreshHealthAndAnomalies = useCallback(async (signal) => {
    try {
      const [health, summary] = await Promise.all([
        healthApi.getHealth(signal),
        anomaliesApi.getSummary(signal).catch(() => null),
      ]);

      setStatus(health?.status === 'UP' ? 'up' : 'down');
      if (summary && typeof summary.totalAnomalies === 'number') {
        setAnomalyCount(summary.totalAnomalies);
      }
      setLastChecked(new Date().toISOString());
    } catch (error) {
      if (!isCanceledError(error)) {
        setStatus('down');
        setLastChecked(new Date().toISOString());
      }
    }
  }, []);

  const refreshAlerts = useCallback(async (signal) => {
    try {
      const alertSummary = await alertsApi.getSummary(signal);
      if (alertSummary && typeof alertSummary.unreadNotifications === 'number') {
        setUnreadNotifications(alertSummary.unreadNotifications);
      }
    } catch {
      // Alert summary polling failures should not override backend liveness state
    }
  }, []);

  const refresh = useCallback(
    async (signal) => {
      await Promise.all([refreshHealthAndAnomalies(signal), refreshAlerts(signal)]);
    },
    [refreshHealthAndAnomalies, refreshAlerts],
  );

  useEffect(() => {
    const controller = new AbortController();
    refreshHealthAndAnomalies(controller.signal);

    if (!healthPollIntervalMs || healthPollIntervalMs <= 0) {
      return () => controller.abort();
    }

    const timer = setInterval(() => {
      refreshHealthAndAnomalies();
    }, healthPollIntervalMs);

    return () => {
      controller.abort();
      clearInterval(timer);
    };
  }, [healthPollIntervalMs, refreshHealthAndAnomalies]);

  useEffect(() => {
    const controller = new AbortController();
    refreshAlerts(controller.signal);

    if (!alertPollIntervalMs || alertPollIntervalMs <= 0) {
      return () => controller.abort();
    }

    const timer = setInterval(() => {
      refreshAlerts();
    }, alertPollIntervalMs);

    return () => {
      controller.abort();
      clearInterval(timer);
    };
  }, [alertPollIntervalMs, refreshAlerts]);

  return { status, anomalyCount, unreadNotifications, lastChecked, refresh };
}
