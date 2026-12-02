
package com.cloudforge.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AgentConfigTest {

    @Test
    void shouldLoadDefaultConfiguration() {

        AgentConfig config =
                AgentConfig.fromEnvironment(Map.of());

        assertEquals(
                URI.create("http://127.0.0.1:8080"),
                config.controlPlaneUrl()
        );

        assertEquals(
                Duration.ofSeconds(5),
                config.connectTimeout()
        );

        assertEquals(
                Duration.ofSeconds(10),
                config.requestTimeout()
        );
    }

    @Test
    void shouldAcceptCustomControlPlaneUrl() {

        AgentConfig config =
                AgentConfig.fromEnvironment(
                        Map.of(
                                "CLOUDFORGE_CONTROL_PLANE_URL",
                                "https://cloudforge.example.com:8443"
                        )
                );

        assertEquals(
                URI.create(
                        "https://cloudforge.example.com:8443"
                ),
                config.controlPlaneUrl()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "not-a-url",
            "ftp://localhost",
            "http:///missing-host",
            "http://localhost:0",
            "http://localhost:65536",
            "http://user:password@localhost",
            "http://localhost?token=123",
            "http://localhost#fragment",
            "http://localhost/api"
    })
    void shouldRejectInvalidControlPlaneUrls(String url) {

        assertThrows(
                IllegalArgumentException.class,
                () -> AgentConfig.fromEnvironment(
                        Map.of(
                                "CLOUDFORGE_CONTROL_PLANE_URL",
                                url
                        )
                )
        );
    }

    @Test
    void shouldRejectZeroConnectionTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentConfig(
                        URI.create("http://localhost:8080"),
                        Duration.ZERO,
                        Duration.ofSeconds(10)
                )
        );
    }

    @Test
    void shouldRejectNegativeRequestTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentConfig(
                        URI.create("http://localhost:8080"),
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(-1)
                )
        );
    }
}
