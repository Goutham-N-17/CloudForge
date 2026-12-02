
package com.cloudforge.controlplane.operator;

import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.service.NodeRegistrationService;
import com.cloudforge.controlplane.security.SecretHasher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import java.sql.Timestamp;

import java.time.Duration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

@SpringBootTest
@ActiveProfiles("test")
class EnrollmentTokenCommandIntegrationTest {

    private static final String COMMAND = "--cloudforge.operator.command=issue-enrollment-token";

    private static final String NON_WEB_MODE = "--spring.main.web-application-type=none";

    private static final String LIFETIME = "--cloudforge.operator.lifetime-minutes=";

    private static final String DESCRIPTION = "--cloudforge.operator.description=";

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private EnrollmentTokenService tokenService;

    @Autowired
    private NodeRegistrationService registrationService;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private EnrollmentTokenCommand command;

    private ByteArrayOutputStream buffer;

    private PrintStream output;

    @BeforeEach
    void setUp() {

        cleanDatabase();

        command = new EnrollmentTokenCommand(
                tokenService,
                new MockEnvironment()
                        .withProperty(
                                "spring.main.web-application-type",
                                "none"));

        buffer = new ByteArrayOutputStream();

        output = new PrintStream(
                buffer,
                true,
                StandardCharsets.UTF_8);
    }

    @AfterEach
    void tearDown() {

        cleanDatabase();

        output.close();

        buffer.reset();
    }

    private void cleanDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class),
                "Refusing to clean a non-test database");

        jdbcTemplate.update(
                "DELETE FROM node_metrics");

        jdbcTemplate.update(
                "DELETE FROM node_credentials");

        jdbcTemplate.update(
                "DELETE FROM enrollment_tokens");

        jdbcTemplate.update(
                "DELETE FROM nodes");
    }

    private DefaultApplicationArguments arguments(
            String... extraOptions) {

        List<String> options = new ArrayList<>();

        options.add(COMMAND);

        options.add(NON_WEB_MODE);

        options.addAll(
                Arrays.asList(extraOptions));

        return new DefaultApplicationArguments(
                options.toArray(String[]::new));
    }

    private String capturedOutput() {

        return buffer.toString(
                StandardCharsets.UTF_8);
    }

    private String extractOutputValue(
            String prefix) {

        List<String> matches = capturedOutput()
                .lines()
                .filter(
                        line -> line.startsWith(prefix))
                .map(
                        line -> line.substring(
                                prefix.length()).strip())
                .toList();

        assertEquals(
                1,
                matches.size(),
                "Expected exactly one output value");

        return matches.getFirst();
    }

    private String issueToken(
            String... options) {

        buffer.reset();

        command.execute(
                arguments(options),
                output);

        String rawToken = extractOutputValue(
                "Enrollment token: ");

        assertTrue(
                secretHasher.isValidSecretFormat(rawToken),
                "Issued token has an invalid format");

        return rawToken;
    }

    private long tokenCount() {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM enrollment_tokens",
                Long.class);
    }

    private long tokenLifetimeMinutes(
            String rawToken) {

        var row = jdbcTemplate.queryForMap(
                """
                        SELECT created_at, expires_at
                        FROM enrollment_tokens
                        WHERE token_hash = ?
                        """,
                secretHasher.hash(rawToken));

        Timestamp createdAt = (Timestamp) row.get("created_at");

        Timestamp expiresAt = (Timestamp) row.get("expires_at");

        return Duration.between(
                createdAt.toInstant(),
                expiresAt.toInstant()).toMinutes();
    }

    private ApplicationContextRunner contextRunner() {

        EntityManagerFactory entityManagerFactory = mock(EntityManagerFactory.class);

        EntityManager entityManager = mock(EntityManager.class);

        org.mockito.Mockito.when(
                entityManagerFactory.createEntityManager()).thenReturn(entityManager);

        return new ApplicationContextRunner()
                .withBean(
                        "entityManagerFactory",
                        EntityManagerFactory.class,
                        () -> entityManagerFactory)
                .withBean(
                        EnrollmentTokenService.class,
                        () -> mock(
                                EnrollmentTokenService.class))
                .withUserConfiguration(
                        EnrollmentTokenCommand.class);
    }

    // Conditional bean activation

    @Test
    void shouldNotActivateOperatorDuringNormalStartup() {

        assertTrue(
                applicationContext.getBeansOfType(
                        EnrollmentTokenCommand.class).isEmpty());

        assertEquals(0L, tokenCount());
    }

    @Test
    void shouldNotActivateUnknownOperatorCommand() {

        contextRunner()
                .withPropertyValues(
                        "cloudforge.operator.command=unknown")
                .run(context -> {

                    assertNull(
                            context.getStartupFailure());

                    assertTrue(
                            context.getBeansOfType(
                                    EnrollmentTokenCommand.class).isEmpty());
                });
    }

    @Test
    void shouldActivateExplicitEnrollmentTokenCommand() {

        contextRunner()
                .withPropertyValues(
                        "cloudforge.operator.command="
                                + "issue-enrollment-token",

                        "spring.main.web-application-type=none")
                .run(context -> {

                    assertNull(
                            context.getStartupFailure());

                    assertEquals(
                            1,
                            context.getBeansOfType(
                                    EnrollmentTokenCommand.class).size());
                });

        assertEquals(0L, tokenCount());
    }

    // Real PostgreSQL persistence

    @Test
    void shouldPersistOnlyEnrollmentTokenHash() {

        String rawToken = issueToken(
                DESCRIPTION + "Operator integration test");

        UUID tokenId = UUID.fromString(
                extractOutputValue("Token ID: "));

        var row = jdbcTemplate.queryForMap(
                """
                        SELECT token_hash,
                               description,
                               consumed_at,
                               revoked_at,
                               consumed_by_node_id
                        FROM enrollment_tokens
                        WHERE id = ?
                        """,
                tokenId);

        String storedHash = (String) row.get("token_hash");

        assertTrue(
                secretHasher.hash(rawToken)
                        .equals(storedHash));

        assertFalse(
                rawToken.equals(storedHash));

        assertEquals(
                64,
                storedHash.length());

        assertEquals(
                "Operator integration test",
                row.get("description"));

        assertNull(row.get("consumed_at"));

        assertNull(row.get("revoked_at"));

        assertNull(
                row.get("consumed_by_node_id"));

        assertEquals(1L, tokenCount());
    }

    @Test
    void shouldUseDefaultTokenLifetime() {

        String rawToken = issueToken();

        assertEquals(
                15L,
                tokenLifetimeMinutes(rawToken));

        assertEquals(1L, tokenCount());
    }

    @Test
    void shouldUseRequestedTokenLifetime() {

        String rawToken = issueToken(
                LIFETIME + "30");

        assertEquals(
                30L,
                tokenLifetimeMinutes(rawToken));

        assertEquals(1L, tokenCount());
    }

    // Invalid command execution

    @Test
    void shouldNotPersistTokenForInvalidLifetime() {

        assertThrows(
                IllegalArgumentException.class,
                () -> command.execute(
                        arguments(
                                LIFETIME + "61"),
                        output));

        assertEquals(0L, tokenCount());

        assertTrue(
                capturedOutput().isEmpty());
    }

    @Test
    void shouldNotPersistTokenInWebMode() {

        Environment webEnvironment = new MockEnvironment()
                .withProperty(
                        "spring.main.web-application-type",
                        "servlet");

        EnrollmentTokenCommand webCommand = new EnrollmentTokenCommand(
                tokenService,
                webEnvironment);

        assertThrows(
                IllegalArgumentException.class,
                () -> webCommand.execute(
                        arguments(),
                        output));

        assertEquals(0L, tokenCount());

        assertTrue(
                capturedOutput().isEmpty());
    }

    @Test
    void shouldNotPersistTokenForInvalidDescription() {

        EnrollmentTokenException exception = assertThrows(
                EnrollmentTokenException.class,
                () -> command.execute(
                        arguments(
                                DESCRIPTION
                                        + "x".repeat(256)),
                        output));

        assertEquals(
                EnrollmentTokenException.Reason.INVALID_DESCRIPTION,
                exception.getReason());

        assertEquals(0L, tokenCount());

        assertTrue(
                capturedOutput().isEmpty());
    }

    // Token uniqueness

    @Test
    void shouldIssueUniqueEnrollmentTokens() {

        String firstToken = issueToken();

        String firstTokenId = extractOutputValue("Token ID: ");

        String secondToken = issueToken();

        String secondTokenId = extractOutputValue("Token ID: ");

        assertFalse(
                firstToken.equals(secondToken),
                "Enrollment tokens must be unique");

        assertNotEquals(
                firstTokenId,
                secondTokenId);

        assertEquals(2L, tokenCount());

        assertEquals(
                2L,
                jdbcTemplate.queryForObject(
                        """
                                SELECT COUNT(DISTINCT token_hash)
                                FROM enrollment_tokens
                                """,
                        Long.class));
    }

    // Integration with node registration

    @Test
    void shouldRegisterNodeUsingOperatorIssuedToken() {

        String rawToken = issueToken(
                DESCRIPTION + "Worker registration");

        NodeRegistrationRequest request = new NodeRegistrationRequest(
                rawToken,
                "operator-worker",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                8192L,
                100000L);

        var response = registrationService.register(request);

        assertNotNull(
                response.nodeId());

        assertEquals(
                "operator-worker",
                response.nodeName());

        assertEquals(
                "REGISTERING",
                response.status().name());

        assertTrue(
                secretHasher.isValidSecretFormat(
                        response.credential()));

        assertEquals(
                1L,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM nodes",
                        Long.class));

        assertEquals(
                1L,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM node_credentials",
                        Long.class));

        assertEquals(
                1L,
                jdbcTemplate.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM enrollment_tokens
                                WHERE token_hash = ?
                                  AND consumed_at IS NOT NULL
                                  AND consumed_by_node_id = ?
                                """,
                        Long.class,
                        secretHasher.hash(rawToken),
                        response.nodeId()));
    }

    @Test
    void shouldNotIssueTokenWithoutExplicitCommand() {

        assertThrows(
                IllegalArgumentException.class,
                () -> command.execute(
                        new DefaultApplicationArguments(
                                NON_WEB_MODE),
                        output));

        assertEquals(0L, tokenCount());

        assertTrue(
                capturedOutput().isEmpty());
    }
}
