package com.cloudforge.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AgentConfigCanonicalizationTest {

    private static final String URL_VARIABLE =
            "CLOUDFORGE_CONTROL_PLANE_URL";

    private static final Duration CONNECT_TIMEOUT =
            Duration.ofSeconds(5);

    private static final Duration REQUEST_TIMEOUT =
            Duration.ofSeconds(10);

    // ==========================================
    // Reusable configuration fixtures
    // ==========================================

    private AgentConfig fromUrl(String url) {

        return AgentConfig.fromEnvironment(
                Map.of(URL_VARIABLE, url)
        );
    }

    private void assertCanonicalUrl(
            String input,
            String expected
    ) {

        AgentConfig config = fromUrl(input);

        assertEquals(
                expected,
                config.controlPlaneUrl().toString()
        );

        assertEquals(
                URI.create(expected),
                config.controlPlaneUrl()
        );
    }

    private void assertRejected(String url) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> fromUrl(url)
                );

        assertNotNull(exception.getMessage());

        assertNull(exception.getCause());

        assertFalse(
                exception.getMessage().contains(url)
        );
    }

    // ==========================================
    // Canonical URL representations
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "HTTPS://EXAMPLE.COM, https://example.com",
            "Https://Example.Com, https://example.com",
            "https://EXAMPLE.COM/, https://example.com",
            "https://example.com/, https://example.com",
            "https://example.com:443, https://example.com",
            "https://example.com:443/, https://example.com",
            "HTTPS://EXAMPLE.COM:443/, https://example.com",

            "HTTP://127.0.0.1, http://127.0.0.1",
            "http://127.0.0.1/, http://127.0.0.1",
            "http://127.0.0.1:80, http://127.0.0.1",
            "http://127.0.0.1:80/, http://127.0.0.1",

            "http://127.0.0.1:8080, http://127.0.0.1:8080",
            "http://127.0.0.1:8080/, http://127.0.0.1:8080",

            "https://example.com:8443, https://example.com:8443",
            "https://example.com:8443/, https://example.com:8443",

            "http://[::1], http://[::1]",
            "http://[::1]/, http://[::1]",
            "http://[::1]:80/, http://[::1]",
            "http://[::1]:8080/, http://[::1]:8080",

            "https://[::1]:443/, https://[::1]",
            "https://[2001:DB8::1]:443/, https://[2001:db8::1]",
            "https://[2001:DB8::1]:8443/, https://[2001:db8::1]:8443",

            "https://example.com:0443/, https://example.com",
            "http://127.0.0.1:080/, http://127.0.0.1",
            "https://example.com:08443/, https://example.com:8443"
    })
    void shouldCanonicalizeValidBaseUrls(
            String input,
            String expected
    ) {

        assertCanonicalUrl(input, expected);
    }

    // ==========================================
    // Explicit port boundaries
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "https://example.com:1/, https://example.com:1",
            "https://example.com:65535/, https://example.com:65535",
            "http://127.0.0.1:1/, http://127.0.0.1:1",
            "http://127.0.0.1:65535/, http://127.0.0.1:65535",
            "https://example.com:80/, https://example.com:80",
            "http://127.0.0.1:443/, http://127.0.0.1:443"
    })
    void shouldPreserveNondefaultValidPorts(
            String input,
            String expected
    ) {

        assertCanonicalUrl(input, expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com:",
            "https://example.com:/",
            "http://127.0.0.1:",
            "http://127.0.0.1:/",
            "https://[::1]:",
            "http://[::1]:/",
            "https://example.com:0",
            "https://example.com:0000",
            "https://example.com:65536",
            "https://example.com:99999",
            "https://example.com:-1",
            "https://example.com:+443",
            "https://example.com:abc",
            "https://example.com:443:443",
            "https://example.com:99999999999999999999"
    })
    void shouldRejectInvalidPorts(String url) {

        assertRejected(url);
    }

    // ==========================================
    // Raw path validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/api",
            "https://example.com/api/v1",
            "https://example.com//",
            "https://example.com/.",
            "https://example.com/..",
            "https://example.com/./",
            "https://example.com/../",
            "https://example.com/%2F",
            "https://example.com/%2f",
            "https://example.com/%2e",
            "https://example.com/%2E%2E",
            "https://example.com/%252F",
            "https://example.com/%61",
            "https://example.com/%00",
            "https://example.com/%20",
            "https://example.com/%5C",
            "https://example.com/;parameter",
            "http://127.0.0.1:8080/%2F"
    })
    void shouldRejectNonrootAndEncodedPaths(
            String url
    ) {

        assertRejected(url);
    }

    // ==========================================
    // IPv6 zone identifier restrictions
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "https://[fe80::1%eth0]",
            "https://[fe80::1%25eth0]",
            "https://[fe80::1%1]",
            "https://[::1%lo]",
            "http://[::1%lo]",
            "https://[fe80::1%eth0]:8443/"
    })
    void shouldRejectIpv6ZoneIdentifiers(
            String url
    ) {

        assertRejected(url);
    }

    // ==========================================
    // Plaintext HTTP restrictions
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "http://localhost",
            "http://LOCALHOST:8080",
            "http://example.com",
            "http://192.168.1.10",
            "http://10.0.0.10",
            "http://0.0.0.0",
            "http://127.0.0.2",
            "http://127.1",
            "http://2130706433",
            "http://0177.0.0.1",
            "http://127.0.0.01",
            "http://[::]",
            "http://[2001:db8::1]",
            "http://[0:0:0:0:0:0:0:1]",
            "http://[::ffff:127.0.0.1]",
            "http://127.0.0.1.example.com"
    })
    void shouldRejectNonapprovedPlaintextHosts(
            String url
    ) {

        assertRejected(url);
    }

    @ParameterizedTest
    @CsvSource({
            "https://localhost/, https://localhost",
            "https://192.168.1.10/, https://192.168.1.10",
            "https://10.0.0.10:8443/, https://10.0.0.10:8443",
            "https://127.0.0.1:443/, https://127.0.0.1"
    })
    void shouldAcceptValidHttpsHosts(
            String input,
            String expected
    ) {

        assertCanonicalUrl(input, expected);
    }

    // ==========================================
    // Unsupported URL structures
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "https://user@example.com",
            "https://user:password@example.com",
            "https://@example.com",
            "https://example.com?query=value",
            "https://example.com?",
            "https://example.com#fragment",
            "https://example.com#",
            "https://example.com/?query=value",
            "https://example.com/#fragment",
            "https:example.com",
            "https:///example.com",
            "https://",
            "//example.com",
            "ftp://example.com",
            "file:///tmp/cloudforge",
            "ws://example.com",
            "https://exa%6Dple.com",
            "https://example.com/%3Ftoken"
    })
    void shouldRejectUnsupportedUrlStructures(
            String url
    ) {

        assertRejected(url);
    }

    // ==========================================
    // Canonicalization idempotency
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "HTTPS://EXAMPLE.COM:443/",
            "https://example.com",
            "http://127.0.0.1:80/",
            "http://127.0.0.1:8080/",
            "http://[::1]:80/",
            "https://[2001:DB8::1]:8443/"
    })
    void shouldCanonicalizeIdempotently(
            String url
    ) {

        URI first =
                fromUrl(url).controlPlaneUrl();

        URI second =
                fromUrl(first.toString())
                        .controlPlaneUrl();

        assertEquals(first, second);

        assertEquals(
                first.toString(),
                second.toString()
        );
    }

    // ==========================================
    // Equivalent configuration identities
    // ==========================================

    @Test
    void shouldProduceEquivalentHttpsIdentity() {

        URI first =
                fromUrl("HTTPS://EXAMPLE.COM:443/")
                        .controlPlaneUrl();

        URI second =
                fromUrl("https://example.com/")
                        .controlPlaneUrl();

        URI third =
                fromUrl("https://example.com")
                        .controlPlaneUrl();

        assertEquals(first, second);

        assertEquals(second, third);

        assertEquals(
                first.toString(),
                third.toString()
        );
    }

    @Test
    void shouldProduceEquivalentHttpIdentity() {

        URI first =
                fromUrl("http://127.0.0.1:80/")
                        .controlPlaneUrl();

        URI second =
                fromUrl("http://127.0.0.1")
                        .controlPlaneUrl();

        assertEquals(first, second);

        assertEquals(
                first.toString(),
                second.toString()
        );
    }

    @Test
    void shouldPreserveDifferentServerPorts() {

        URI first =
                fromUrl("https://example.com")
                        .controlPlaneUrl();

        URI second =
                fromUrl("https://example.com:8443")
                        .controlPlaneUrl();

        assertNotEquals(first, second);
    }

    @Test
    void shouldPreserveDifferentTransportSchemes() {

        URI first =
                fromUrl("http://127.0.0.1:8080")
                        .controlPlaneUrl();

        URI second =
                fromUrl("https://127.0.0.1:8080")
                        .controlPlaneUrl();

        assertNotEquals(first, second);
    }

    @Test
    void shouldPreserveDifferentHostnames() {

        URI first =
                fromUrl("https://control-plane.example.com")
                        .controlPlaneUrl();

        URI second =
                fromUrl("https://alias.example.com")
                        .controlPlaneUrl();

        assertNotEquals(first, second);
    }

    // ==========================================
    // Constructor consistency
    // ==========================================

    @Test
    void shouldCanonicalizeThreeArgumentConstructor() {

        AgentConfig config = new AgentConfig(
                URI.create("HTTPS://EXAMPLE.COM:443/"),
                CONNECT_TIMEOUT,
                REQUEST_TIMEOUT
        );

        assertEquals(
                "https://example.com",
                config.controlPlaneUrl().toString()
        );
    }

    @Test
    void shouldCanonicalizeFiveArgumentConstructor() {

        Path home =
                Path.of(System.getProperty("user.home"))
                        .resolve(".cloudforge")
                        .resolve("agent");

        AgentConfig config = new AgentConfig(
                URI.create("HTTPS://EXAMPLE.COM:443/"),
                CONNECT_TIMEOUT,
                REQUEST_TIMEOUT,
                "cloudforge-node-01",
                home
        );

        assertEquals(
                "https://example.com",
                config.controlPlaneUrl().toString()
        );

        assertEquals(
                "cloudforge-node-01",
                config.nodeName()
        );

        assertEquals(
                home.normalize(),
                config.agentHome()
        );
    }

    @Test
    void shouldRejectUnsafeUrlThroughDirectConstructor() {

        assertThrows(
                IllegalArgumentException.class,

                () -> new AgentConfig(
                        URI.create("http://example.com"),
                        CONNECT_TIMEOUT,
                        REQUEST_TIMEOUT
                )
        );
    }

    // ==========================================
    // Endpoint resolution compatibility
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "HTTPS://EXAMPLE.COM:443/, https://example.com/api/v1/agents/register",
            "https://example.com:8443/, https://example.com:8443/api/v1/agents/register",
            "http://127.0.0.1:8080/, http://127.0.0.1:8080/api/v1/agents/register",
            "http://[::1]:8080/, http://[::1]:8080/api/v1/agents/register"
    })
    void shouldResolveRegistrationEndpoint(
            String url,
            String expected
    ) {

        URI endpoint =
                fromUrl(url)
                        .controlPlaneUrl()
                        .resolve("/api/v1/agents/register");

        assertEquals(
                expected,
                endpoint.toString()
        );
    }

    @Test
    void shouldResolveExistingHealthEndpoint() {

        URI endpoint =
                fromUrl("http://127.0.0.1:8080/")
                        .controlPlaneUrl()
                        .resolve("/api/v1/health");

        assertEquals(
                "http://127.0.0.1:8080/api/v1/health",
                endpoint.toString()
        );
    }

    // ==========================================
    // Existing configuration preservation
    // ==========================================

    @Test
    void shouldPreserveTimeoutsDuringCanonicalization() {

        AgentConfig config = new AgentConfig(
                URI.create("HTTPS://EXAMPLE.COM:443/"),
                Duration.ofSeconds(3),
                Duration.ofSeconds(7)
        );

        assertEquals(
                Duration.ofSeconds(3),
                config.connectTimeout()
        );

        assertEquals(
                Duration.ofSeconds(7),
                config.requestTimeout()
        );
    }

    @Test
    void shouldPreserveDefaultControlPlaneUrl() {

        AgentConfig config =
                AgentConfig.fromEnvironment(Map.of());

        assertEquals(
                "http://127.0.0.1:8080",
                config.controlPlaneUrl().toString()
        );
    }

    // ==========================================
    // Sensitive diagnostic protection
    // ==========================================

    @Test
    void shouldNotExposeEmbeddedCredentials() {

        String fictionalSecret =
                "fictional-sensitive-password";

        String url =
                "https://user:"
                        + fictionalSecret
                        + "@example.com";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> fromUrl(url)
                );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldNotExposeSensitiveQueryValue() {

        String fictionalSecret =
                "fictional-sensitive-query-token";

        String url =
                "https://example.com?token="
                        + fictionalSecret;

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> fromUrl(url)
                );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldNotExposeMalformedUrlContents() {

        String fictionalSecret =
                "fictional-sensitive-url-value";

        String url =
                "https://"
                        + fictionalSecret
                        + " invalid";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> fromUrl(url)
                );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertNull(exception.getCause());
    }
}