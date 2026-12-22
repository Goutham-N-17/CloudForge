package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.provisioning.server.ManagedInventory;
import com.cloudforge.controlplane.provisioning.server.ManagedObjects;
import com.cloudforge.controlplane.provisioning.server.ManagedServer;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Credentials over HTTP, with a managed server that the test
 * controls and that records every password it receives.
 */
@Import(ManagedDatabaseCredentialApiIntegrationTest.Fakes.class)
@ExtendWith(OutputCaptureExtension.class)
class ManagedDatabaseCredentialApiIntegrationTest
        extends ProvisioningApiTestSupport {

    @Autowired
    private CredentialServer server;

    @BeforeEach
    void reset() {
        server.reset();
    }

    @Test
    void shouldReturnAPasswordOnceAndStoreOnlyItsTime(
            CapturedOutput output
    ) throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID id = ready(project, token);
        String suffix = id.toString().replace("-", "");

        MockHttpServletResponse response = send(
                post(credentials(project, id)),
                token
        )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andReturn()
                .getResponse();

        JsonNode answer = json.readTree(response.getContentAsByteArray());
        String password = answer.get("password").asText();

        List<String> fields = new ArrayList<>();
        answer.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly(
                "databaseId", "host", "port", "database",
                "username", "password", "issuedAt"
        );
        assertThat(answer.get("databaseId").asText())
                .isEqualTo(id.toString());
        assertThat(answer.get("host").asText()).isEqualTo("127.0.0.1");
        assertThat(answer.get("port").asInt()).isEqualTo(1);
        assertThat(answer.get("database").asText())
                .isEqualTo("cfdb_" + suffix);
        assertThat(answer.get("username").asText())
                .isEqualTo("cfrole_" + suffix);

        // 32 random bytes, URL-safe Base64 without padding.
        assertThat(password).matches("[A-Za-z0-9_-]{43}");
        assertThat(server.issued).containsExactly(
                "cfrole_" + suffix + ":" + password
        );

        // Only the time is stored.
        assertThat(jdbc.queryForObject(
                "SELECT row_to_json(d)::text FROM managed_databases d"
                        + " WHERE id = ?",
                String.class,
                id
        )).doesNotContain(password);
        Instant issuedAt = Instant.parse(answer.get("issuedAt").asText());
        assertThat(issuedAt(id)).isEqualTo(issuedAt);

        // Never shown again, and never outside of the body.
        String inspected = inspect(project, token, id)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(inspected).doesNotContain(password);
        assertThat(Instant.parse(json.readTree(inspected)
                .get("credentialsIssuedAt").asText())).isEqualTo(issuedAt);

        assertThat(send(get(databases(project)), token)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString()).doesNotContain(password);

        for (String name : response.getHeaderNames()) {
            assertThat(response.getHeaders(name).toString())
                    .doesNotContain(password);
        }

        assertThat(output.getAll())
                .contains("Credentials of managed database " + id
                        + " were issued")
                .doesNotContain(password);
    }

    @Test
    void shouldReplaceThePasswordWhenAskedAgain() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID id = ready(project, token);

        JsonNode first = read(send(post(credentials(project, id)), token)
                .andExpect(status().isOk()));
        JsonNode second = read(send(
                post(credentials(project, id)),
                OPERATOR_TOKEN
        ).andExpect(status().isOk()));

        String role = first.get("username").asText();

        assertThat(second.get("password").asText())
                .isNotEqualTo(first.get("password").asText());
        assertThat(server.issued).containsExactly(
                role + ":" + first.get("password").asText(),
                role + ":" + second.get("password").asText()
        );

        Instant latest = Instant.parse(second.get("issuedAt").asText());
        assertThat(latest).isAfterOrEqualTo(
                Instant.parse(first.get("issuedAt").asText())
        );
        assertThat(issuedAt(id)).isEqualTo(latest);
    }

    @Test
    void shouldRefuseADatabaseThatIsNotReady() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID id = UUID.fromString(
                requested(project, token, "orders")
                        .get("databaseId").asText()
        );

        assertError(
                send(post(credentials(project, id)), token)
                        .andExpect(status().isConflict()),
                "DATABASE_NOT_READY"
        );

        assertThat(server.issued).isEmpty();
        assertThat(issuedAt(id)).isNull();
    }

    @Test
    void shouldRefuseEveryoneButTheProjectAndTheOperator()
            throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID id = ready(project, token);

        String other = newProject();
        String otherToken = projectToken(other);

        send(post(credentials(project, id)), otherToken)
                .andExpect(status().isForbidden());
        send(post(credentials(project, id)), null)
                .andExpect(status().isUnauthorized());
        send(post(credentials(project, id)), "not-a-token")
                .andExpect(status().isUnauthorized());

        // Its own path does not reach a database of another project.
        assertError(
                send(post(credentials(other, id)), otherToken)
                        .andExpect(status().isNotFound()),
                "RESOURCE_NOT_FOUND"
        );
        assertError(
                send(post(credentials(project, UUID.randomUUID())), token)
                        .andExpect(status().isNotFound()),
                "RESOURCE_NOT_FOUND"
        );

        assertThat(server.issued).isEmpty();
        assertThat(issuedAt(id)).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            "SERVER_UNAVAILABLE, 503, MANAGED_SERVER_UNAVAILABLE",
            "PLATFORM_SERVER, 503, MANAGED_SERVER_UNAVAILABLE",
            "ROLE_NOT_RESTRICTED, 503, MANAGED_SERVER_UNAVAILABLE",
            "OPERATION_BUSY, 409, DATABASE_BUSY",
            "SERVER_ERROR, 502, MANAGED_SERVER_ERROR",
            "UNEXPECTED_OBJECT, 502, MANAGED_SERVER_ERROR",
            "OBJECT_MISSING, 502, MANAGED_SERVER_ERROR"
    })
    void shouldReportAFailureOfTheManagedServer(
            ManagedServerException.Reason reason,
            int status,
            String code,
            CapturedOutput output
    ) throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID id = ready(project, token);

        server.failure.set(reason);

        String body = send(post(credentials(project, id)), token)
                .andExpect(status().is(status))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(json.readTree(body).get("code").asText())
                .isEqualTo(code);
        assertThat(server.issued).hasSize(1);

        String password = server.issued.getFirst().split(":", 2)[1];
        assertThat(body).doesNotContain(password);
        assertThat(output.getAll())
                .contains("Credentials of managed database " + id
                        + " were not issued: " + reason)
                .doesNotContain(password);
        assertThat(issuedAt(id)).isNull();
    }

    @Test
    void shouldNotRecordCredentialsOfADatabaseThatIsBeingDeleted()
            throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID id = ready(project, token);

        // A deletion starts while the server sets the password.
        server.during.set(() -> jdbc.update(
                "UPDATE managed_databases SET status = 'DELETING',"
                        + " next_attempt_at = now() WHERE id = ?",
                id
        ));

        assertError(
                send(post(credentials(project, id)), token)
                        .andExpect(status().isConflict()),
                "DATABASE_NOT_READY"
        );
        assertThat(issuedAt(id)).isNull();
    }

    // ========================================================
    // Helpers
    // ========================================================

    private static String credentials(String project, UUID databaseId) {
        return databases(project) + "/" + databaseId + "/credentials";
    }

    /** A requested database, made ready as the worker would. */
    private UUID ready(String project, String token) throws Exception {

        UUID id = UUID.fromString(
                requested(project, token, "orders")
                        .get("databaseId").asText()
        );

        assertThat(jdbc.update(
                """
                UPDATE managed_databases
                SET status = 'READY', next_attempt_at = NULL,
                    ready_at = created_at, attempt_count = 1
                WHERE id = ?
                """,
                id
        )).isEqualTo(1);

        return id;
    }

    private Instant issuedAt(UUID id) {
        Timestamp time = jdbc.queryForObject(
                "SELECT credentials_issued_at FROM managed_databases"
                        + " WHERE id = ?",
                Timestamp.class,
                id
        );
        return time == null ? null : time.toInstant();
    }

    private void assertError(
            org.springframework.test.web.servlet.ResultActions response,
            String code
    ) throws Exception {
        assertThat(read(response).get("code").asText()).isEqualTo(code);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {

        @Bean
        @Primary
        CredentialServer credentialTestServer() {
            return new CredentialServer();
        }
    }

    /** Records "role:password" for every issue it receives. */
    static final class CredentialServer implements ManagedServer {

        final List<String> issued =
                Collections.synchronizedList(new ArrayList<>());

        final AtomicReference<ManagedServerException.Reason> failure =
                new AtomicReference<>();

        final AtomicReference<Runnable> during = new AtomicReference<>();

        void reset() {
            issued.clear();
            failure.set(null);
            during.set(null);
        }

        @Override
        public void verify() {
            // Always usable.
        }

        @Override
        public void provision(ManagedObjects objects) {
            throw new UnsupportedOperationException(
                    "The worker does not run in this test"
            );
        }

        @Override
        public void issueCredentials(
                ManagedObjects objects,
                char[] password
        ) {
            issued.add(objects.roleName() + ":" + new String(password));

            Runnable action = during.get();
            if (action != null) {
                action.run();
            }

            ManagedServerException.Reason reason = failure.get();
            if (reason != null) {
                throw new ManagedServerException(reason);
            }
        }

        @Override
        public void delete(ManagedObjects objects) {
            throw new UnsupportedOperationException(
                    "The worker does not run in this test"
            );
        }

        @Override
        public ManagedInventory inventory() {
            throw new UnsupportedOperationException(
                    "Not reconciled in this test"
            );
        }

        @Override
        public Map<String, Long> databaseSizes() {
            throw new UnsupportedOperationException(
                    "Not measured in this test"
            );
        }
    }
}
