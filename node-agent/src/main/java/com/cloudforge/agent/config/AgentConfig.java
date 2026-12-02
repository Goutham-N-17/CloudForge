
package com.cloudforge.agent.config;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

public record AgentConfig(
        URI controlPlaneUrl,
        Duration connectTimeout,
        Duration requestTimeout
) {

    public AgentConfig {

        Objects.requireNonNull(controlPlaneUrl);
        Objects.requireNonNull(connectTimeout);
        Objects.requireNonNull(requestTimeout);

        String scheme = controlPlaneUrl.getScheme();

        if (!"http".equalsIgnoreCase(scheme)
                && !"https".equalsIgnoreCase(scheme)) {

            throw new IllegalArgumentException(
                    "Control Plane URL must use HTTP or HTTPS"
            );
        }

        if (controlPlaneUrl.getHost() == null
                || controlPlaneUrl.getUserInfo() != null
                || controlPlaneUrl.getQuery() != null
                || controlPlaneUrl.getFragment() != null
                || (!controlPlaneUrl.getPath().isEmpty()
                    && !"/".equals(controlPlaneUrl.getPath()))) {

            throw new IllegalArgumentException(
                    "Invalid Control Plane base URL"
            );
        }

        if (controlPlaneUrl.getPort() == 0
                || controlPlaneUrl.getPort() > 65535) {

            throw new IllegalArgumentException(
                    "Invalid Control Plane port"
            );
        }

        if (connectTimeout.isNegative()
                || connectTimeout.isZero()) {

            throw new IllegalArgumentException(
                    "Connection timeout must be positive"
            );
        }

        if (requestTimeout.isNegative()
                || requestTimeout.isZero()) {

            throw new IllegalArgumentException(
                    "Request timeout must be positive"
            );
        }
    }

    public static AgentConfig fromEnvironment() {
        return fromEnvironment(System.getenv());
    }

    public static AgentConfig fromEnvironment(
            Map<String, String> environment
    ) {

        String baseUrl = environment.getOrDefault(
                "CLOUDFORGE_CONTROL_PLANE_URL",
                "http://127.0.0.1:8080"
        );

        URI uri;

        try {
            uri = URI.create(baseUrl);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "Invalid Control Plane URL"
            );
        }

        return new AgentConfig(
                uri,
                Duration.ofSeconds(5),
                Duration.ofSeconds(10)
        );
    }
}
