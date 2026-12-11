package com.tracenest.health;

import com.tracenest.health.model.HealthMonitoringProperties;
import com.tracenest.health.security.HealthCheckUrlValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HealthCheckUrlValidatorTest {

    @Test
    @DisplayName("Blocks cloud metadata IPs, link-local, unspecified, and multicast targets even when allowlisted")
    void blocksMetadataLinkLocalUnspecifiedAndMulticastEvenIfAllowlisted() throws Exception {
        HealthCheckUrlValidator validator = validatorWith(
                true,
                true,
                List.of(
                        "169.254.169.254",
                        "169.254.20.5",
                        "metadata.google.internal",
                        "sneaky-metadata.internal",
                        "sneaky-linklocal.internal",
                        "sneaky-multicast.internal",
                        "0.0.0.0"
                ),
                Map.of(
                        "sneaky-metadata.internal", new InetAddress[]{InetAddress.getByName("169.254.169.254")},
                        "sneaky-linklocal.internal", new InetAddress[]{InetAddress.getByName("169.254.12.34")},
                        "sneaky-multicast.internal", new InetAddress[]{InetAddress.getByName("224.0.0.1")}
                )
        );

        assertThatThrownBy(() -> validator.validate("http://169.254.169.254/latest/meta-data/"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");

        assertThatThrownBy(() -> validator.validate("http://metadata.google.internal/computeMetadata/v1/"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");

        assertThatThrownBy(() -> validator.validate("http://100.100.100.200/latest/meta-data/"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");

        assertThatThrownBy(() -> validator.validate("http://169.254.20.5/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");

        assertThatThrownBy(() -> validator.validate("http://sneaky-metadata.internal/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");

        assertThatThrownBy(() -> validator.validate("http://sneaky-linklocal.internal/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("link-local");

        assertThatThrownBy(() -> validator.validate("http://0.0.0.0:8080/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unspecified");

        assertThatThrownBy(() -> validator.validate("http://sneaky-multicast.internal/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("multicast");
    }

    @Test
    @DisplayName("Rejects unsafe schemes and embedded credentials")
    void blocksUnsafeSchemesAndCredentials() {
        HealthCheckUrlValidator validator = validatorWith(true, true, List.of("*"), Map.of());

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
    @DisplayName("Allowlist overrides private-network block for hostnames resolving to RFC1918 or IPv6 ULA")
    void allowlistedHostsCanResolveToPrivateNetworks() throws Exception {
        HealthCheckUrlValidator validator = validatorWith(
                false,
                false,
                List.of(" internal-api ", "10.0.0.15", "192.168.1.50:8080", "ipv6-ula.internal", "[fd00:abcd::1]:9090"),
                Map.of(
                        "internal-api", new InetAddress[]{InetAddress.getByName("172.18.0.5")},
                        "ipv6-ula.internal", new InetAddress[]{InetAddress.getByName("fd00:1234::10")}
                )
        );

        assertThat(validator.validate("http://internal-api:8080/health").getHost()).isEqualTo("internal-api");
        assertThat(validator.validate("http://10.0.0.15:8080/health").getHost()).isEqualTo("10.0.0.15");
        assertThat(validator.validate("http://192.168.1.50:8080/actuator/health").getHost()).isEqualTo("192.168.1.50");
        assertThat(validator.validate("http://ipv6-ula.internal/health").getHost()).isEqualTo("ipv6-ula.internal");
        assertThat(validator.validate("http://[fd00:abcd::1]:9090/health").getPort()).isEqualTo(9090);

        // Wrong port on host:port allowlist rule stays blocked
        assertThatThrownBy(() -> validator.validate("http://192.168.1.50:9999/actuator/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HEALTH_MONITOR_ALLOWED_HOSTS");
    }

    @Test
    @DisplayName("Wildcard suffix matches subdomains only and ignores bare domain or partial string matches")
    void wildcardSuffixMatchesSubdomainsOnly() throws Exception {
        HealthCheckUrlValidator validator = validatorWith(
                false,
                false,
                List.of("  *.Example.COM ", "*.corp.local:8443"),
                Map.of(
                        "api.example.com", new InetAddress[]{InetAddress.getByName("93.184.216.34")},
                        "v2.api.example.com", new InetAddress[]{InetAddress.getByName("10.20.0.12")},
                        "svc.corp.local", new InetAddress[]{InetAddress.getByName("10.20.0.15")},
                        "example.com", new InetAddress[]{InetAddress.getByName("93.184.216.34")},
                        "badexample.com", new InetAddress[]{InetAddress.getByName("93.184.216.34")}
                )
        );

        assertThat(validator.validate("https://api.example.com/health").getHost()).isEqualTo("api.example.com");
        assertThat(validator.validate("https://v2.api.example.com/health").getHost()).isEqualTo("v2.api.example.com");
        assertThat(validator.validate("https://svc.corp.local:8443/health").getHost()).isEqualTo("svc.corp.local");

        assertThatThrownBy(() -> validator.validate("https://example.com/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HEALTH_MONITOR_ALLOWED_HOSTS");

        assertThatThrownBy(() -> validator.validate("https://badexample.com/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HEALTH_MONITOR_ALLOWED_HOSTS");
    }

    @Test
    @DisplayName("Blocks non-allowlisted public hosts by default and allows them when ALLOW_PUBLIC_HOSTS=true (while still blocking private IPs)")
    void publicHostsPolicyRespectsAllowPublicHostsSetting() throws Exception {
        Map<String, InetAddress[]> dns = Map.of(
                "status.example.org", new InetAddress[]{InetAddress.getByName("93.184.216.34")},
                "private.example.org", new InetAddress[]{InetAddress.getByName("10.0.1.40")}
        );

        HealthCheckUrlValidator strictValidator = validatorWith(false, false, List.of(), dns);
        assertThatThrownBy(() -> strictValidator.validate("https://status.example.org/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Host 'status.example.org' is not allowed")
                .hasMessageContaining("HEALTH_MONITOR_ALLOWED_HOSTS");

        HealthCheckUrlValidator publicAllowedValidator = validatorWith(false, true, List.of(), dns);
        assertThat(publicAllowedValidator.validate("https://status.example.org/health").getHost())
                .isEqualTo("status.example.org");

        // Private IPs remain blocked even when allowPublicHosts=true unless allowlisted
        assertThatThrownBy(() -> publicAllowedValidator.validate("http://private.example.org/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HEALTH_MONITOR_ALLOWED_HOSTS");
    }

    @Test
    @DisplayName("Blocks localhost and loopback unless ALLOW_LOCALHOST=true and sanitizes URL display")
    void localhostPolicyAndDisplaySanitization() throws Exception {
        Map<String, InetAddress[]> dns = Map.of(
                "loopback-alias.internal", new InetAddress[]{InetAddress.getByName("127.0.0.1")}
        );
        HealthCheckUrlValidator blocked = validatorWith(false, true, List.of("localhost", "loopback-alias.internal"), dns);

        assertThatThrownBy(() -> blocked.validate("http://localhost:8080/api/v1/health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HEALTH_MONITOR_ALLOW_LOCALHOST=true");
        assertThatThrownBy(() -> blocked.validate("http://127.0.0.1:8080/health"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> blocked.validate("http://[::1]:8080/health"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> blocked.validate("http://loopback-alias.internal:8080/health"))
                .isInstanceOf(IllegalArgumentException.class);

        HealthCheckUrlValidator allowed = validatorWith(true, false, List.of(), dns);
        URI uri = allowed.validate("http://localhost:8080/api/v1/health?token=secretValue");
        assertThat(uri.getHost()).isEqualTo("localhost");
        assertThat(allowed.sanitizeForDisplay(uri)).isEqualTo("http://localhost:8080/api/v1/health");
    }

    private HealthCheckUrlValidator validatorWith(
            boolean allowLocalhost,
            boolean allowPublicHosts,
            List<String> allowedHosts,
            Map<String, InetAddress[]> dnsOverrides
    ) {
        HealthMonitoringProperties props = new HealthMonitoringProperties();
        props.getSecurity().setAllowLocalhost(allowLocalhost);
        props.getSecurity().setAllowPublicHosts(allowPublicHosts);
        props.getSecurity().setAllowedHosts(allowedHosts);
        return new HealthCheckUrlValidator(props, host -> {
            if (dnsOverrides.containsKey(host)) {
                return dnsOverrides.get(host);
            }
            if (host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+") || host.contains(":")) {
                return InetAddress.getAllByName(host);
            }
            throw new UnknownHostException(host);
        });
    }
}
