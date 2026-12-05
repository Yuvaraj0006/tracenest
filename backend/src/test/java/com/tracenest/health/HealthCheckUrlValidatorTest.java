package com.tracenest.health;

import com.tracenest.health.model.HealthMonitoringProperties;
import com.tracenest.health.security.HealthCheckUrlValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HealthCheckUrlValidatorTest {

    @Test
    @DisplayName("Blocks cloud metadata IPs and hostnames even when localhost is allowed")
    void blocksCloudMetadataEndpoints() {
        HealthCheckUrlValidator validator = validatorWith(true, List.of("169.254.169.254", "metadata.google.internal"));

        assertThatThrownBy(() -> validator.validate("http://169.254.169.254/latest/meta-data/"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");

        assertThatThrownBy(() -> validator.validate("http://metadata.google.internal/computeMetadata/v1/"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");

        assertThatThrownBy(() -> validator.validate("http://100.100.100.200/latest/meta-data/"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");
    }

    @Test
    @DisplayName("Rejects unsafe schemes and embedded credentials")
    void blocksUnsafeSchemesAndCredentials() {
        HealthCheckUrlValidator validator = validatorWith(true, List.of());

        assertThatThrownBy(() -> validator.validate("file:///etc/passwd"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HTTP and HTTPS");

        assertThatThrownBy(() -> validator.validate("ftp://localhost:21/status"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HTTP and HTTPS");

        assertThatThrownBy(() -> validator.validate("http://admin:secret@localhost:8080/actuator/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("credentials");
    }

    @Test
    @DisplayName("Blocks arbitrary external hosts and private-network IP literals")
    void blocksArbitraryExternalAndPrivateTargets() {
        HealthCheckUrlValidator validator = validatorWith(false, List.of());

        assertThatThrownBy(() -> validator.validate("https://example.com/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("allowlist");

        assertThatThrownBy(() -> validator.validate("http://10.0.0.15:8080/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("allowlist");

        assertThatThrownBy(() -> validator.validate("http://192.168.1.50/actuator/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("allowlist");

        assertThatThrownBy(() -> validator.validate("http://localhost:8080/api/v1/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("allow-localhost=true");
    }

    @Test
    @DisplayName("Allows localhost explicitly when allow-localhost is enabled and strips query params for logs")
    void allowsExplicitLocalhostAndSanitizesDisplay() {
        HealthCheckUrlValidator validator = validatorWith(true, List.of());

        URI uri = validator.validate("http://localhost:8080/api/v1/health?token=secretValue");
        assertThat(uri.getHost()).isEqualTo("localhost");
        assertThat(validator.sanitizeForDisplay(uri)).isEqualTo("http://localhost:8080/api/v1/health");
    }

    @Test
    @DisplayName("Permits allowlisted demo service hostnames while keeping SSRF protections active")
    void permitsAllowlistedDemoServicesWithSsrfProtectionActive() {
        HealthCheckUrlValidator validator = validatorWith(
                false,
                List.of("backend", "order-service", "payment-service", "inventory-service")
        );

        assertThat(validator.validate("http://order-service:8081/actuator/health").getHost())
                .isEqualTo("order-service");
        assertThat(validator.validate("http://payment-service:8082/actuator/health").getHost())
                .isEqualTo("payment-service");
        assertThat(validator.validate("http://inventory-service:8083/actuator/health").getHost())
                .isEqualTo("inventory-service");

        assertThatThrownBy(() -> validator.validate("http://localhost:8080/api/v1/health"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validate("http://169.254.169.254/latest/meta-data/"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validate("http://evil-internal-host:8080/health"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private HealthCheckUrlValidator validatorWith(boolean allowLocalhost, List<String> allowedHosts) {
        HealthMonitoringProperties props = new HealthMonitoringProperties();
        props.getSecurity().setAllowLocalhost(allowLocalhost);
        props.getSecurity().setAllowedHosts(allowedHosts);
        return new HealthCheckUrlValidator(props);
    }
}
