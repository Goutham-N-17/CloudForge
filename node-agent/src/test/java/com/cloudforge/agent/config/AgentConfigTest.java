package com.cloudforge.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AgentConfigTest {

        private static final String URL_VARIABLE = "CLOUDFORGE_CONTROL_PLANE_URL";

        private static final String NODE_NAME_VARIABLE = "CLOUDFORGE_NODE_NAME";

        private static final String AGENT_HOME_VARIABLE = "CLOUDFORGE_AGENT_HOME";

        private static final URI DEFAULT_URL = URI.create("http://127.0.0.1:8080");

        private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

        private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

        @TempDir
        Path temporaryDirectory;

        // ==========================================
        // Default configuration
        // ==========================================

        @Test
        void shouldLoadDefaultConfiguration() {

                AgentConfig config = AgentConfig.fromEnvironment(Map.of());

                assertEquals(
                                DEFAULT_URL,
                                config.controlPlaneUrl());

                assertEquals(
                                CONNECT_TIMEOUT,
                                config.connectTimeout());

                assertEquals(
                                REQUEST_TIMEOUT,
                                config.requestTimeout());

                assertNull(config.nodeName());

                Path expectedHome = Path.of(
                                System.getProperty("user.home"),
                                ".cloudforge",
                                "agent").normalize();

                assertEquals(
                                expectedHome,
                                config.agentHome());
        }

        // ==========================================
        // Valid Control Plane URLs
        // ==========================================

        @ParameterizedTest
        @CsvSource({
                        "http://127.0.0.1:8080, http://127.0.0.1:8080",

                        "http://127.0.0.1:8080/, http://127.0.0.1:8080",

                        "http://[::1]:8080, http://[::1]:8080",

                        "http://[::1]:8080/, http://[::1]:8080",

                        "https://cloudforge.example.com, https://cloudforge.example.com",

                        "https://cloudforge.example.com:8443, https://cloudforge.example.com:8443",

                        "https://cloudforge.example.com/, https://cloudforge.example.com",

                        "https://127.0.0.1:8443, https://127.0.0.1:8443"
        })
        void shouldAcceptValidControlPlaneUrls(
                        String inputUrl,
                        String expectedUrl) {

                AgentConfig config = AgentConfig.fromEnvironment(
                                Map.of(
                                                "CLOUDFORGE_CONTROL_PLANE_URL",
                                                inputUrl));

                assertEquals(
                                URI.create(expectedUrl),
                                config.controlPlaneUrl());

                assertEquals(
                                expectedUrl,
                                config.controlPlaneUrl().toString());
        }

        // ==========================================
        // Invalid Control Plane URLs
        // ==========================================

        @ParameterizedTest
        @ValueSource(strings = {
                        "",
                        "   ",
                        "not-a-url",
                        "ftp://localhost",
                        "http:///missing-host",
                        "http://127.0.0.1:0",
                        "http://127.0.0.1:65536",
                        "http://user:password@127.0.0.1",
                        "http://127.0.0.1?token=123",
                        "http://127.0.0.1#fragment",
                        "http://127.0.0.1/api",
                        "http://localhost:8080",
                        "http://192.168.1.10:8080",
                        "http://10.0.0.1:8080",
                        "http://example.com",
                        "http://0.0.0.0:8080",
                        "http://[::]:8080",
                        "https://user:password@example.com",
                        "https://example.com?token=123",
                        "https://example.com#fragment",
                        "https://example.com/api",
                        "https://example.com:65536",
                        "http:127.0.0.1"
        })
        void shouldRejectInvalidControlPlaneUrls(
                        String url) {

                assertThrows(
                                IllegalArgumentException.class,

                                () -> AgentConfig.fromEnvironment(
                                                Map.of(URL_VARIABLE, url)));
        }

        // ==========================================
        // Node name configuration
        // ==========================================

        @Test
        void shouldAcceptConfiguredNodeName() {

                AgentConfig config = AgentConfig.fromEnvironment(
                                Map.of(
                                                NODE_NAME_VARIABLE,
                                                "cloudforge-node-01"));

                assertEquals(
                                "cloudforge-node-01",
                                config.nodeName());
        }

        @Test
        void shouldNormalizeNodeName() {

                AgentConfig config = AgentConfig.fromEnvironment(
                                Map.of(
                                                NODE_NAME_VARIABLE,
                                                "  cloudforge-node-01  "));

                assertEquals(
                                "cloudforge-node-01",
                                config.nodeName());
        }

        @Test
        void shouldAcceptMaximumLengthNodeName() {

                String nodeName = "a".repeat(128);

                AgentConfig config = AgentConfig.fromEnvironment(
                                Map.of(
                                                NODE_NAME_VARIABLE,
                                                nodeName));

                assertEquals(
                                nodeName,
                                config.nodeName());
        }

        @ParameterizedTest
        @ValueSource(strings = {
                        "",
                        " ",
                        "   ",
                        "\t",
                        "\n",
                        "\u0000",
                        "node\u0000name"
        })
        void shouldRejectInvalidNodeNames(
                        String nodeName) {

                assertThrows(
                                IllegalArgumentException.class,

                                () -> AgentConfig.fromEnvironment(
                                                Map.of(
                                                                NODE_NAME_VARIABLE,
                                                                nodeName)));
        }

        @Test
        void shouldRejectOversizedNodeName() {

                assertThrows(
                                IllegalArgumentException.class,

                                () -> AgentConfig.fromEnvironment(
                                                Map.of(
                                                                NODE_NAME_VARIABLE,
                                                                "a".repeat(129))));
        }

        // ==========================================
        // Agent home configuration
        // ==========================================

        @Test
        void shouldAcceptCustomAgentHome() {

                Path customHome = temporaryDirectory.resolve("agent");

                AgentConfig config = AgentConfig.fromEnvironment(
                                Map.of(
                                                AGENT_HOME_VARIABLE,
                                                customHome.toString()));

                assertEquals(
                                customHome,
                                config.agentHome());
        }

        @Test
        void shouldNormalizeAgentHome() {

                Path suppliedPath = temporaryDirectory
                                .resolve("temporary")
                                .resolve("..")
                                .resolve("agent");

                AgentConfig config = AgentConfig.fromEnvironment(
                                Map.of(
                                                AGENT_HOME_VARIABLE,
                                                suppliedPath.toString()));

                assertEquals(
                                temporaryDirectory.resolve("agent"),
                                config.agentHome());
        }

        @ParameterizedTest
        @ValueSource(strings = {
                        "",
                        "   ",
                        "relative-directory",
                        "./agent",
                        "../agent",
                        "invalid\u0000path"
        })
        void shouldRejectInvalidAgentHome(
                        String agentHome) {

                assertThrows(
                                IllegalArgumentException.class,

                                () -> AgentConfig.fromEnvironment(
                                                Map.of(
                                                                AGENT_HOME_VARIABLE,
                                                                agentHome)));
        }

        @Test
        void shouldNotCreateAgentHomeDirectory() {

                Path customHome = temporaryDirectory.resolve(
                                "not-created-yet");

                assertFalse(
                                Files.exists(customHome));

                AgentConfig config = AgentConfig.fromEnvironment(
                                Map.of(
                                                AGENT_HOME_VARIABLE,
                                                customHome.toString()));

                assertEquals(
                                customHome,
                                config.agentHome());

                assertFalse(
                                Files.exists(customHome));
        }

        // ==========================================
        // Timeout validation
        // ==========================================

        @Test
        void shouldRejectZeroConnectionTimeout() {

                IllegalArgumentException exception = assertThrows(
                                IllegalArgumentException.class,

                                () -> new AgentConfig(
                                                DEFAULT_URL,
                                                Duration.ZERO,
                                                REQUEST_TIMEOUT));

                assertEquals(
                                "Connection timeout must be positive",
                                exception.getMessage());
        }

        @Test
        void shouldRejectNegativeConnectionTimeout() {

                IllegalArgumentException exception = assertThrows(
                                IllegalArgumentException.class,

                                () -> new AgentConfig(
                                                DEFAULT_URL,
                                                Duration.ofSeconds(-1),
                                                REQUEST_TIMEOUT));

                assertEquals(
                                "Connection timeout must be positive",
                                exception.getMessage());
        }

        @Test
        void shouldRejectZeroRequestTimeout() {

                IllegalArgumentException exception = assertThrows(
                                IllegalArgumentException.class,

                                () -> new AgentConfig(
                                                DEFAULT_URL,
                                                CONNECT_TIMEOUT,
                                                Duration.ZERO));

                assertEquals(
                                "Request timeout must be positive",
                                exception.getMessage());
        }

        @Test
        void shouldRejectNegativeRequestTimeout() {

                IllegalArgumentException exception = assertThrows(
                                IllegalArgumentException.class,

                                () -> new AgentConfig(
                                                DEFAULT_URL,
                                                CONNECT_TIMEOUT,
                                                Duration.ofSeconds(-1)));

                assertEquals(
                                "Request timeout must be positive",
                                exception.getMessage());
        }

        // ==========================================
        // Constructor compatibility
        // ==========================================

        @Test
        void shouldPreserveThreeArgumentConstructor() {

                AgentConfig config = new AgentConfig(
                                DEFAULT_URL,
                                CONNECT_TIMEOUT,
                                REQUEST_TIMEOUT);

                assertEquals(
                                DEFAULT_URL,
                                config.controlPlaneUrl());

                assertEquals(
                                CONNECT_TIMEOUT,
                                config.connectTimeout());

                assertEquals(
                                REQUEST_TIMEOUT,
                                config.requestTimeout());

                assertNull(config.nodeName());

                assertEquals(
                                Path.of(
                                                System.getProperty("user.home"),
                                                ".cloudforge",
                                                "agent").normalize(),

                                config.agentHome());
        }

        @Test
        void shouldValidateDirectConstructorInputs() {

                assertThrows(
                                IllegalArgumentException.class,

                                () -> new AgentConfig(
                                                URI.create("http://example.com"),
                                                CONNECT_TIMEOUT,
                                                REQUEST_TIMEOUT,
                                                "node-01",
                                                temporaryDirectory));
        }

        // ==========================================
        // Enrollment secret isolation
        // ==========================================

        @Test
        void shouldExcludeEnrollmentTokenFromConfiguration() {

                String fictionalToken = "A".repeat(43);

                AgentConfig config = AgentConfig.fromEnvironment(
                                Map.of(
                                                "CLOUDFORGE_ENROLLMENT_TOKEN",
                                                fictionalToken));

                AgentConfig configWithoutToken = AgentConfig.fromEnvironment(Map.of());

                assertEquals(
                                configWithoutToken,
                                config);

                assertFalse(
                                config.toString()
                                                .contains(fictionalToken));
        }

        @Test
        void shouldNotExposeInvalidUrlCredentials() {

                String sensitiveValue = "fictional-sensitive-password";

                IllegalArgumentException exception = assertThrows(
                                IllegalArgumentException.class,

                                () -> AgentConfig.fromEnvironment(
                                                Map.of(
                                                                URL_VARIABLE,

                                                                "https://user:"
                                                                                + sensitiveValue
                                                                                + "@example.com")));

                assertFalse(
                                exception.getMessage()
                                                .contains(sensitiveValue));
        }
}