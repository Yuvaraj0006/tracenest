package com.tracenest.alert.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tracenest.alert.dto.NotificationResponse;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertingProperties;
import com.tracenest.alert.model.NotificationEventType;
import com.tracenest.entity.AlertEntity;
import com.tracenest.entity.NotificationEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.health.security.HealthCheckUrlValidator;
import com.tracenest.repository.NotificationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * NotificationService – Creates and manages persistent in-app alert notifications,
 * with optional SSRF-validated webhook delivery reporting genuine delivery outcomes.
 */
@Slf4j
@Service
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final AlertingProperties alertingProperties;
    private final HealthCheckUrlValidator urlValidator;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public NotificationService(
            NotificationRepository notificationRepository,
            AlertingProperties alertingProperties,
            HealthCheckUrlValidator urlValidator,
            ObjectMapper objectMapper
    ) {
        this.notificationRepository = notificationRepository;
        this.alertingProperties = alertingProperties;
        this.urlValidator = urlValidator;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(500, alertingProperties.getWebhook().getTimeoutMs())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Transactional
    public NotificationResponse notifyAlertTriggered(AlertEntity alert) {
        return createNotification(
                alert,
                NotificationEventType.ALERT_TRIGGERED,
                alert.getTitle(),
                alert.getMessage(),
                alert.getSeverity()
        );
    }

    @Transactional
    public NotificationResponse notifyAlertResolved(AlertEntity alert) {
        String title = "Resolved: " + alert.getRuleName() + " (" + alert.getServiceName() + ")";
        String message = alert.getResolutionNote() != null && !alert.getResolutionNote().isBlank()
                ? alert.getResolutionNote()
                : "Alert condition cleared for service " + alert.getServiceName();
        return createNotification(
                alert,
                NotificationEventType.ALERT_RESOLVED,
                title,
                message,
                AlertSeverity.LOW
        );
    }

    public Page<NotificationResponse> getNotifications(Pageable pageable) {
        return notificationRepository.findAllByOrderByCreatedAtDesc(pageable)
                .map(NotificationResponse::fromEntity);
    }

    public Page<NotificationResponse> getUnreadNotifications(Pageable pageable) {
        return notificationRepository.findByIsReadFalseOrderByCreatedAtDesc(pageable)
                .map(NotificationResponse::fromEntity);
    }

    public long countUnreadNotifications() {
        return notificationRepository.countByIsReadFalse();
    }

    @Transactional
    public NotificationResponse markAsRead(UUID id) {
        NotificationEntity entity = notificationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Notification with ID '%s' not found".formatted(id)
                ));

        if (!entity.isRead()) {
            entity.setRead(true);
            entity.setReadAt(Instant.now());
            entity = notificationRepository.save(entity);
        }
        return NotificationResponse.fromEntity(entity);
    }

    @Transactional
    public int markAllAsRead() {
        return notificationRepository.markAllAsRead(Instant.now());
    }

    private NotificationResponse createNotification(
            AlertEntity alert,
            NotificationEventType eventType,
            String title,
            String message,
            AlertSeverity severity
    ) {
        Instant now = Instant.now();
        String webhookStatus = dispatchOptionalWebhook(alert, eventType, title, message, severity, now);

        NotificationEntity entity = NotificationEntity.builder()
                .alertId(alert.getId())
                .serviceName(alert.getServiceName())
                .title(truncate(title, 200))
                .message(truncate(message, 1000))
                .severity(severity)
                .eventType(eventType)
                .channel("IN_APP")
                .webhookDeliveryStatus(webhookStatus)
                .isRead(false)
                .createdAt(now)
                .build();

        NotificationEntity saved = notificationRepository.save(entity);
        return NotificationResponse.fromEntity(saved);
    }

    private String dispatchOptionalWebhook(
            AlertEntity alert,
            NotificationEventType eventType,
            String title,
            String message,
            AlertSeverity severity,
            Instant timestamp
    ) {
        AlertingProperties.Webhook webhook = alertingProperties.getWebhook();
        if (webhook == null || !webhook.isEnabled() || webhook.getUrl() == null || webhook.getUrl().isBlank()) {
            return null;
        }

        URI validatedUri;
        try {
            validatedUri = urlValidator.validate(webhook.getUrl());
        } catch (IllegalArgumentException ex) {
            log.warn("Alert webhook URL rejected by security policy: {}", ex.getMessage());
            return "BLOCKED";
        }

        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("alertId", alert.getId());
            payload.put("serviceName", alert.getServiceName());
            payload.put("eventType", eventType.name());
            payload.put("severity", severity.name());
            payload.put("title", title);
            payload.put("message", message);
            payload.put("timestamp", timestamp.toString());

            String json = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(validatedUri)
                    .timeout(Duration.ofMillis(Math.max(500, webhook.getTimeoutMs())))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "TraceNest-Alerting/1.0")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();

            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                log.info("Webhook notification delivered for alert {} ({})",
                        alert.getId(), urlValidator.sanitizeForDisplay(validatedUri));
                return "DELIVERED";
            }
            log.warn("Webhook delivery failed with HTTP {} for alert {}", response.statusCode(), alert.getId());
            return "FAILED";
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Webhook delivery interrupted for alert {}", alert.getId());
            return "FAILED";
        } catch (Exception ex) {
            log.warn("Webhook delivery failed safely for alert {}: {}", alert.getId(), ex.getMessage());
            return "FAILED";
        }
    }

    private String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.length() <= maxLen) {
            return trimmed;
        }
        return trimmed.substring(0, maxLen - 3) + "...";
    }
}
