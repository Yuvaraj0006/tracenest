package com.tracenest.health.security;

import com.tracenest.health.model.HealthMonitoringProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/**
 * HealthCheckUrlValidator – Validates registered service and health-check URLs
 * against SSRF, cloud metadata access, private network probing, unsafe schemes,
 * and embedded credentials.
 */
@Component
@RequiredArgsConstructor
public class HealthCheckUrlValidator {

    private static final int MAX_URL_LENGTH = 500;
    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");
    private static final Set<String> BLOCKED_METADATA_HOSTS = Set.of(
            "169.254.169.254",
            "169.254.170.2",
            "100.100.100.200",
            "metadata.google.internal",
            "metadata.goog",
            "metadata",
            "instance-data",
            "fd00:ec2::254"
    );
    private static final Set<String> LOCALHOST_LITERALS = Set.of(
            "localhost",
            "127.0.0.1",
            "::1"
    );

    private final HealthMonitoringProperties properties;

    /**
     * Validates a target health-check or service URL according to security policy.
     *
     * @param rawUrl the candidate URL
     * @return validated {@link URI}
     * @throws IllegalArgumentException if the URL violates security or syntax rules
     */
    public URI validate(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Health-check URL must not be blank");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.length() > MAX_URL_LENGTH) {
            throw new IllegalArgumentException("Health-check URL must not exceed " + MAX_URL_LENGTH + " characters");
        }

        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("Malformed health-check URL");
        }

        String scheme = uri.getScheme();
        if (scheme == null || !ALLOWED_SCHEMES.contains(scheme.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Only HTTP and HTTPS health-check URLs are allowed");
        }

        if (uri.getRawUserInfo() != null && !uri.getRawUserInfo().isBlank()) {
            throw new IllegalArgumentException("Health-check URL must not contain embedded credentials");
        }

        String host = normalizeHost(uri.getHost());
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Health-check URL must include a valid hostname");
        }

        if (uri.getPort() < -1 || uri.getPort() > 65535 || uri.getPort() == 0) {
            throw new IllegalArgumentException("Health-check URL specifies an invalid port");
        }

        if (isBlockedMetadataHost(host)) {
            throw new IllegalArgumentException("Cloud metadata endpoints are blocked for health checks");
        }

        boolean isExplicitLocalhostLiteral = LOCALHOST_LITERALS.contains(host);
        boolean allowLocalhost = properties.getSecurity().isAllowLocalhost();
        boolean isAllowedConfiguredHost = isInConfiguredAllowlist(host);

        if (isExplicitLocalhostLiteral) {
            if (!allowLocalhost) {
                throw new IllegalArgumentException(
                        "Localhost health-check targets require explicit local development configuration (allow-localhost=true)"
                );
            }
            return uri;
        }

        if (!isAllowedConfiguredHost) {
            throw new IllegalArgumentException(
                    "Health-check target host '%s' is not permitted by allowlist policy".formatted(host)
            );
        }

        validateResolvedAddresses(host, allowLocalhost);
        return uri;
    }

    /**
     * Strips query strings, fragments, and user info before logging or storing error summaries.
     */
    public String sanitizeForDisplay(URI uri) {
        if (uri == null) {
            return "";
        }
        String portPart = uri.getPort() > 0 ? ":" + uri.getPort() : "";
        String path = uri.getPath() != null ? uri.getPath() : "";
        return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getHost() + portPart + path;
    }

    private void validateResolvedAddresses(String host, boolean allowLocalhost) {
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException ex) {
            // Allow allowlisted host to reach probe client, which will cleanly report unreachable DOWN
            return;
        }

        for (InetAddress address : addresses) {
            String ip = address.getHostAddress();
            if (BLOCKED_METADATA_HOSTS.contains(ip.toLowerCase(Locale.ROOT)) || address.isLinkLocalAddress()) {
                throw new IllegalArgumentException("Cloud metadata or link-local addresses are blocked");
            }
            if (address.isAnyLocalAddress() || address.isMulticastAddress()) {
                throw new IllegalArgumentException("Unspecified or multicast target addresses are blocked");
            }
            if (address.isLoopbackAddress()) {
                if (!allowLocalhost) {
                    throw new IllegalArgumentException("Loopback targets are disabled by configuration");
                }
                continue;
            }
            if (isPrivateOrReservedAddress(address)) {
                throw new IllegalArgumentException("Private or reserved network addresses are blocked");
            }
        }
    }

    private boolean isInConfiguredAllowlist(String normalizedHost) {
        if (properties.getSecurity().getAllowedHosts() == null) {
            return false;
        }
        for (String allowed : properties.getSecurity().getAllowedHosts()) {
            if (allowed != null && !allowed.isBlank()
                    && normalizedHost.equals(allowed.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private boolean isBlockedMetadataHost(String host) {
        if (BLOCKED_METADATA_HOSTS.contains(host)) {
            return true;
        }
        return host.endsWith(".metadata.google.internal") || host.startsWith("169.254.");
    }

    private boolean isPrivateOrReservedAddress(InetAddress address) {
        if (address.isSiteLocalAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            // CGNAT 100.64.0.0/10 and 0.0.0.0/8
            if (b0 == 0) {
                return true;
            }
            if (b0 == 100 && b1 >= 64 && b1 <= 127) {
                return true;
            }
            // Benchmark 198.18.0.0/15
            if (b0 == 198 && (b1 == 18 || b1 == 19)) {
                return true;
            }
        } else if (bytes.length == 16) {
            int firstByte = bytes[0] & 0xFF;
            // IPv6 Unique Local Address (fc00::/7)
            if ((firstByte & 0xFE) == 0xFC) {
                return true;
            }
        }
        return false;
    }

    private String normalizeHost(String host) {
        if (host == null) {
            return null;
        }
        String lower = host.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("[") && lower.endsWith("]") && lower.length() > 2) {
            return lower.substring(1, lower.length() - 1);
        }
        return lower;
    }
}
