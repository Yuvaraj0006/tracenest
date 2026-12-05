package com.tracenest.health.service;

import com.tracenest.health.model.HealthProbeResult;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ServiceHealthSnapshotStore – Holds the most recent in-memory probe result per service ID
 * so live latency and check timestamps remain visible without forcing redundant DB writes
 * when service status has not changed.
 */
@Component
public class ServiceHealthSnapshotStore {

    private final ConcurrentHashMap<UUID, HealthProbeResult> snapshots = new ConcurrentHashMap<>();

    public void put(UUID serviceId, HealthProbeResult result) {
        if (serviceId != null && result != null) {
            snapshots.put(serviceId, result);
        }
    }

    public HealthProbeResult get(UUID serviceId) {
        return serviceId != null ? snapshots.get(serviceId) : null;
    }

    public void evict(UUID serviceId) {
        if (serviceId != null) {
            snapshots.remove(serviceId);
        }
    }

    public void retainOnly(Collection<UUID> activeIds) {
        if (activeIds == null) {
            return;
        }
        Set<UUID> keep = Set.copyOf(activeIds);
        snapshots.keySet().removeIf(id -> !keep.contains(id));
    }
}
