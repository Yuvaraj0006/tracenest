package com.tracenest.health.security;

import com.tracenest.health.model.HealthMonitoringProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/**
 * HealthCheckUrlValidator – Validates registered service and health-check URLs
 * against SSRF, cloud metadata access, link-local/multicast/unspecified targets,
 * unsafe schemes, and embedded credentials while letting explicit allowlist rules
 * approve internal/private targets safely.
 */
@Component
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

    @FunctionalInterface
    public interface HostAddressResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private final HealthMonitoringProperties properties;
    private final HostAddressResolver hostAddressResolver;

    @Autowired
    public HealthCheckUrlValidator(HealthMonitoringProperties properties) {
        this(properties, InetAddress::getAllByName);
    }

    public HealthCheckUrlValidator(HealthMonitoringProperties properties, HostAddressResolver hostAddressResolver) {
        this.properties = properties;
        this.hostAddressResolver = hostAddressResolver;
    }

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

        boolean allowLocalhost = properties.getSecurity().isAllowLocalhost();
        boolean allowPublicHosts = properties.getSecurity().isAllowPublicHosts();
        int effectivePort = resolveEffectivePort(uri);

        if (LOCALHOST_LITERALS.contains(host)) {
            if (!allowLocalhost) {
                throw new IllegalArgumentException(
                        "Localhost health-check targets require HEALTH_MONITOR_ALLOW_LOCALHOST=true (allow-localhost=true)"
                );
            }
            return uri;
        }

        boolean isAllowlisted = isInConfiguredAllowlist(host, effectivePort);
        validateResolvedAddresses(host, isAllowlisted, allowLocalhost, allowPublicHosts);

        if (!isAllowlisted && !allowPublicHosts) {
            throw new IllegalArgumentException(
                    "Host '%s' is not allowed by the allowlist policy. Ask an admin to add it to HEALTH_MONITOR_ALLOWED_HOSTS"
                            .formatted(host)
            );
        }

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

    private void validateResolvedAddresses(
            String host,
            boolean isAllowlisted,
            boolean allowLocalhost,
            boolean allowPublicHosts
    ) {
        InetAddress[] addresses;
        try {
            addresses = hostAddressResolver.resolve(host);
        } catch (UnknownHostException ex) {
            // Unresolvable hostnames still pass DNS check so allowlist/allowPublicHosts decides next
            return;
        }

        for (InetAddress address : addresses) {
            String ip = normalizeHost(address.getHostAddress());
            if (isBlockedMetadataHost(ip) || address.isLinkLocalAddress()) {
                throw new IllegalArgumentException("Cloud metadata or link-local addresses are blocked");
            }
            if (address.isAnyLocalAddress() || address.isMulticastAddress()) {
                throw new IllegalArgumentException("Unspecified or multicast target addresses are blocked");
            }
            if (address.isLoopbackAddress()) {
                if (!allowLocalhost) {
                    throw new IllegalArgumentException(
                            "Localhost/loopback targets require HEALTH_MONITOR_ALLOW_LOCALHOST=true (allow-localhost=true)"
                    );
                }
                continue;
            }
            if (isPrivateOrReservedAddress(address) && !isAllowlisted) {
                if (!allowPublicHosts) {
                    throw new IllegalArgumentException(
                            "Host '%s' is not allowed by the allowlist policy. Ask an admin to add it to HEALTH_MONITOR_ALLOWED_HOSTS"
                                    .formatted(host)
                    );
                }
                throw new IllegalArgumentException(
                        "Host '%s' resolves to a private/internal network and is not allowed. Ask an admin to add it to HEALTH_MONITOR_ALLOWED_HOSTS"
                                .formatted(host)
                );
            }
        }
    }

    private boolean isInConfiguredAllowlist(String normalizedHost, int effectivePort) {
        if (properties.getSecurity().getAllowedHosts() == null) {
            return false;
        }
        for (String rawEntry : properties.getSecurity().getAllowedHosts()) {
            AllowlistRule rule = parseAllowlistRule(rawEntry);
            if (rule == null) {
                continue;
            }
            if (rule.port() != null && rule.port() != effectivePort) {
                continue;
            }
            if (matchesHostPattern(normalizedHost, rule.hostPattern())) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesHostPattern(String normalizedHost, String pattern) {
        if (pattern.startsWith("*.")) {
            String suffix = pattern.substring(2);
            if (suffix.isEmpty() || suffix.contains("*")) {
                return false;
            }
            // Match subdomains only (never the bare domain itself)
            return normalizedHost.endsWith("." + suffix) && normalizedHost.length() > suffix.length() + 1;
        }
        return normalizedHost.equals(pattern);
    }

    private AllowlistRule parseAllowlistRule(String rawEntry) {
        if (rawEntry == null || rawEntry.isBlank()) {
            return null;
        }
        String entry = rawEntry.trim().toLowerCase(Locale.ROOT);
        Integer port = null;
        String hostPart = entry;

        if (entry.startsWith("[")) {
            int closingIdx = entry.indexOf(']');
            if (closingIdx <= 1) {
                return null;
            }
            hostPart = entry.substring(1, closingIdx);
            String remainder = entry.substring(closingIdx + 1);
            if (!remainder.isEmpty()) {
                if (!remainder.startsWith(":")) {
                    return null;
                }
                port = parseOptionalPort(remainder.substring(1));
                if (port == null) {
                    return null;
                }
            }
        } else {
            int firstColon = entry.indexOf(':');
            int lastColon = entry.lastIndexOf(':');
            // Single colon indicates host:port; multiple colons indicate an IPv6 literal
            if (firstColon > 0 && firstColon == lastColon) {
                port = parseOptionalPort(entry.substring(lastColon + 1));
                if (port == null) {
                    return null;
                }
                hostPart = entry.substring(0, lastColon);
            }
        }

        hostPart = hostPart.trim();
        if (hostPart.isEmpty()) {
            return null;
        }
        return new AllowlistRule(hostPart, port);
    }

    private Integer parseOptionalPort(String portText) {
        if (portText == null || portText.isBlank()) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(portText.trim());
            return (parsed >= 1 && parsed <= 65535) ? parsed : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private int resolveEffectivePort(URI uri) {
        if (uri.getPort() > 0) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private boolean isBlockedMetadataHost(String host) {
        if (host == null) {
            return false;
        }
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
        int zoneIdx = lower.indexOf('%');
        if (zoneIdx > 0) {
            lower = lower.substring(0, zoneIdx);
        }
        if (lower.startsWith("[") && lower.endsWith("]") && lower.length() > 2) {
            return lower.substring(1, lower.length() - 1);
        }
        return lower;
    }

    private record AllowlistRule(String hostPattern, Integer port) {}
}
