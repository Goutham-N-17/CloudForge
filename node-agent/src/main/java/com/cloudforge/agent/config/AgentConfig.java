package com.cloudforge.agent.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

public record AgentConfig(

                URI controlPlaneUrl,

                Duration connectTimeout,

                Duration requestTimeout,

                String nodeName,

                Path agentHome

) {

        private static final String DEFAULT_CONTROL_PLANE_URL = "http://127.0.0.1:8080";

        private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);

        private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(10);

        private static final int MAX_NODE_NAME_LENGTH = 128;

        // ==========================================
        // Canonical constructor
        // ==========================================

        public AgentConfig {

                Objects.requireNonNull(
                                controlPlaneUrl,
                                "Control Plane URL is required");

                Objects.requireNonNull(
                                connectTimeout,
                                "Connection timeout is required");

                Objects.requireNonNull(
                                requestTimeout,
                                "Request timeout is required");

                controlPlaneUrl = canonicalizeControlPlaneUrl(controlPlaneUrl);

                validateTimeout(
                                connectTimeout,
                                "Connection timeout");

                validateTimeout(
                                requestTimeout,
                                "Request timeout");

                nodeName = normalizeNodeName(nodeName);

                agentHome = validateAgentHome(agentHome);
        }

        // ==========================================
        // Backward-compatible constructor
        // ==========================================

        public AgentConfig(

                        URI controlPlaneUrl,

                        Duration connectTimeout,

                        Duration requestTimeout

        ) {

                this(
                                controlPlaneUrl,
                                connectTimeout,
                                requestTimeout,
                                null,
                                defaultAgentHome());
        }

        // ==========================================
        // Environment configuration
        // ==========================================

        public static AgentConfig fromEnvironment() {

                return fromEnvironment(System.getenv());
        }

        public static AgentConfig fromEnvironment(
                        Map<String, String> environment) {

                Objects.requireNonNull(
                                environment,
                                "Environment is required");

                String rawControlPlaneUrl = environment.getOrDefault(
                                "CLOUDFORGE_CONTROL_PLANE_URL",
                                DEFAULT_CONTROL_PLANE_URL);

                URI controlPlaneUrl = parseControlPlaneUrl(rawControlPlaneUrl);

                String nodeName = environment.get("CLOUDFORGE_NODE_NAME");

                String rawAgentHome = environment.get("CLOUDFORGE_AGENT_HOME");

                Path agentHome = rawAgentHome == null
                                ? defaultAgentHome()
                                : parseAgentHome(rawAgentHome);

                return new AgentConfig(
                                controlPlaneUrl,
                                DEFAULT_CONNECT_TIMEOUT,
                                DEFAULT_REQUEST_TIMEOUT,
                                nodeName,
                                agentHome);
        }

        // ==========================================
        // Control Plane URL validation
        // ==========================================

        private static URI parseControlPlaneUrl(String value) {

                if (value == null || value.isBlank()) {

                        throw new IllegalArgumentException(
                                        "Control Plane URL is required");
                }

                try {

                        return URI.create(value);

                } catch (IllegalArgumentException exception) {

                        throw new IllegalArgumentException(
                                        "Invalid Control Plane URL");
                }
        }

        private static URI canonicalizeControlPlaneUrl(
                        URI uri) {

                String scheme = uri.getScheme();

                boolean http = "http".equalsIgnoreCase(scheme);

                boolean https = "https".equalsIgnoreCase(scheme);

                if (!http && !https) {

                        throw new IllegalArgumentException(
                                        "Control Plane URL must use HTTP or HTTPS");
                }

                String host = uri.getHost();

                String rawPath = uri.getRawPath();

                String rawAuthority = uri.getRawAuthority();

                int port = uri.getPort();

                // ==========================================
                // Base URL structure validation
                // ==========================================

                if (uri.isOpaque()
                                || host == null
                                || rawAuthority == null
                                || uri.getRawUserInfo() != null
                                || uri.getRawQuery() != null
                                || uri.getRawFragment() != null
                                || rawPath == null
                                || (!rawPath.isEmpty()
                                                && !"/".equals(rawPath))) {

                        throw new IllegalArgumentException(
                                        "Invalid Control Plane base URL");
                }

                // ==========================================
                // IPv6 zone identifier restriction
                // ==========================================

                if (host.indexOf('%') >= 0) {

                        throw new IllegalArgumentException(
                                        "Invalid Control Plane base URL");
                }

                // ==========================================
                // Port validation
                // ==========================================

                if (port == 0 || port > 65535 || port < -1) {

                        throw new IllegalArgumentException(
                                        "Invalid Control Plane port");
                }

                // ==========================================
                // Authority validation
                // ==========================================

                String authorityHost = host;

                if (host.indexOf(':') >= 0
                                && !host.startsWith("[")) {

                        authorityHost = "[" + host + "]";
                }

                if (port == -1) {

                        if (!rawAuthority.equalsIgnoreCase(
                                        authorityHost)) {

                                throw new IllegalArgumentException(
                                                "Invalid Control Plane port");
                        }

                } else {

                        String prefix = authorityHost + ":";

                        if (!rawAuthority.regionMatches(
                                        true,
                                        0,
                                        prefix,
                                        0,
                                        prefix.length())) {

                                throw new IllegalArgumentException(
                                                "Invalid Control Plane base URL");
                        }

                        String rawPort = rawAuthority.substring(prefix.length());

                        if (!rawPort.matches("[0-9]+")) {

                                throw new IllegalArgumentException(
                                                "Invalid Control Plane port");
                        }
                }

                // ==========================================
                // Plaintext HTTP restriction
                // ==========================================

                if (http && !isAllowedLoopbackHost(host)) {

                        throw new IllegalArgumentException(
                                        "HTTP is restricted to numeric loopback addresses");
                }

                // ==========================================
                // Canonical scheme and hostname
                // ==========================================

                String normalizedScheme = scheme.toLowerCase(Locale.ROOT);

                String normalizedHost = host.toLowerCase(Locale.ROOT);

                // ==========================================
                // Default port normalization
                // ==========================================

                int normalizedPort = port;

                if ((http && port == 80)
                                || (https && port == 443)) {

                        normalizedPort = -1;
                }

                // ==========================================
                // Construct canonical base URL
                // ==========================================

                try {

                        return new URI(
                                        normalizedScheme,
                                        null,
                                        normalizedHost,
                                        normalizedPort,
                                        null,
                                        null,
                                        null);

                } catch (URISyntaxException exception) {

                        throw new IllegalArgumentException(
                                        "Invalid Control Plane URL");
                }
        }

        private static boolean isAllowedLoopbackHost(
                        String host) {

                return "127.0.0.1".equals(host)
                                || "[::1]".equals(host)
                                || "::1".equals(host);
        }

        // ==========================================
        // Timeout validation
        // ==========================================

        private static void validateTimeout(

                        Duration timeout,

                        String propertyName

        ) {

                if (timeout.isZero() || timeout.isNegative()) {

                        throw new IllegalArgumentException(
                                        propertyName + " must be positive");
                }
        }

        // ==========================================
        // Node name validation
        // ==========================================

        private static String normalizeNodeName(String value) {

                if (value == null) {

                        return null;
                }

                if (value.length() > MAX_NODE_NAME_LENGTH
                                || value.indexOf('\0') >= 0) {

                        throw new IllegalArgumentException(
                                        "Invalid node name");
                }

                String normalized = value.strip();

                if (normalized.isBlank()) {

                        throw new IllegalArgumentException(
                                        "Node name must not be blank");
                }

                return normalized;
        }

        // ==========================================
        // Agent home validation
        // ==========================================

        private static Path defaultAgentHome() {

                String userHome = System.getProperty("user.home");

                if (userHome == null || userHome.isBlank()) {

                        throw new IllegalArgumentException(
                                        "User home directory is unavailable");
                }

                return parseAgentHome(userHome)
                                .resolve(".cloudforge")
                                .resolve("agent")
                                .normalize();
        }

        private static Path parseAgentHome(String value) {

                if (value == null || value.isBlank()) {

                        throw new IllegalArgumentException(
                                        "Agent home directory is required");
                }

                try {

                        return validateAgentHome(Path.of(value));

                } catch (InvalidPathException exception) {

                        throw new IllegalArgumentException(
                                        "Invalid Agent home directory");
                }
        }

        private static Path validateAgentHome(Path path) {

                Objects.requireNonNull(
                                path,
                                "Agent home directory is required");

                if (!path.isAbsolute()) {

                        throw new IllegalArgumentException(
                                        "Agent home directory must be absolute");
                }

                return path.normalize();
        }
}