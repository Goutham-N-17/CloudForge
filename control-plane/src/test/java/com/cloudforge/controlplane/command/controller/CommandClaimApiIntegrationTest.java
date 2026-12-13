package com.cloudforge.controlplane.command.controller;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;
import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;
import com.cloudforge.controlplane.command.service.CommandCreationService;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import com.cloudforge.controlplane.security.SecretGenerator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CommandClaimApiIntegrationTest {

        // ========================================================
        // A. Production dependencies
        // ========================================================

        @Autowired
        private MockMvc mockMvc;

        @Autowired
        private CommandCreationService creationService;

        @Autowired
        private CommandRepository commands;

        @Autowired
        private CommandAttemptRepository attempts;

        @Autowired
        private NodeRepository nodes;

        @Autowired
        private NodeCredentialService credentialService;

        @Autowired
        private CommandLeaseTokenService leaseTokenService;

        @Autowired
        private SecretGenerator secretGenerator;

        @Autowired
        private JdbcTemplate jdbc;

        @Autowired
        private ObjectMapper objectMapper;

        @Autowired
        private PlatformTransactionManager transactionManager;

        @Autowired
        private Clock clock;

        // ========================================================
        // B. Test fixture state
        // ========================================================

        private TransactionTemplate transaction;

        private NodeFixture primaryNode;

        private boolean testDatabaseVerified;

        private final List<UUID> fixtureNodeIds = new ArrayList<>();

        private record NodeFixture(
                        UUID nodeId,
                        long registrationEpoch,
                        String rawCredential) {

                @Override
                public String toString() {

                        return "NodeFixture[nodeId=" + nodeId
                                        + ", registrationEpoch=" + registrationEpoch
                                        + ", rawCredential=[REDACTED]]";
                }
        }

        // ========================================================
        // C. Test infrastructure
        // ========================================================

        @BeforeEach
        void setUp() {

                assertEquals(
                                "cloudforge_test",
                                jdbc.queryForObject(
                                                "SELECT current_database()",
                                                String.class));

                testDatabaseVerified = true;

                assertFalse(
                                TransactionSynchronizationManager
                                                .isActualTransactionActive());

                transaction = new TransactionTemplate(transactionManager);

                transaction.setPropagationBehavior(
                                TransactionDefinition.PROPAGATION_REQUIRES_NEW);

                transaction.setIsolationLevel(
                                TransactionDefinition.ISOLATION_READ_COMMITTED);

                transaction.setTimeout(20);

                primaryNode = createNode(true);
        }

        private <T> T inTransaction(
                        Supplier<T> operation) {

                return transaction.execute(status -> {

                        jdbc.execute(
                                        "SET LOCAL lock_timeout = '10s'");

                        jdbc.execute(
                                        "SET LOCAL statement_timeout = '15s'");

                        return operation.get();
                });
        }

        private Instant now() {

                return clock.instant()
                                .truncatedTo(ChronoUnit.MICROS);
        }

        // ========================================================
        // D. Node fixture creation
        // ========================================================

        private NodeFixture createNode(
                        boolean ready) {

                UUID nodeId = UUID.randomUUID();

                fixtureNodeIds.add(nodeId);

                return inTransaction(() -> {
                        java.sql.Timestamp fixtureTimestamp = java.sql.Timestamp.from(
                                        clock.instant()
                                                        .truncatedTo(
                                                                        java.time.temporal.ChronoUnit.MICROS));
                        jdbc.update(
                                        """
                                                        INSERT INTO nodes (
                                                            id,
                                                            node_name,
                                                            hostname,
                                                            platform,
                                                            architecture,
                                                            agent_version,
                                                            cpu_capacity_millicores,
                                                            memory_capacity_mib,
                                                            status,
                                                            status_changed_at,
                                                            created_at,
                                                            updated_at
                                                        )
                                                        VALUES (
                                                            ?, ?, 'test-host',
                                                            'Linux', 'x86_64',
                                                            '0.1.0-SNAPSHOT',
                                                            4000, 8192,
                                                            'REGISTERING',
                                                            ?, ?, ?
                                                        )
                                                        """,
                                        nodeId,
                                        "command-claim-api-" + nodeId,
                                        fixtureTimestamp,
                                        fixtureTimestamp,
                                        fixtureTimestamp);

                        Node node = nodes.findByIdForUpdate(nodeId)
                                        .orElseThrow();

                        var issued = credentialService.issueInitialCredential(
                                        node);

                        long epoch = node.getRegistrationEpoch();

                        if (ready) {

                                Instant heartbeatAt = now();

                                node.acceptHeartbeat(
                                                epoch,
                                                1L,
                                                10.0,
                                                1024L,
                                                null,
                                                0,
                                                heartbeatAt);

                                node.markReady(heartbeatAt);

                                nodes.flush();
                        }

                        return new NodeFixture(
                                        nodeId,
                                        epoch,
                                        issued.rawCredential());
                });
        }

        // ========================================================
        // E. Fixture cleanup
        // ========================================================

        @AfterEach
        void cleanUp() {

                if (!testDatabaseVerified
                                || transaction == null) {

                        return;
                }

                inTransaction(() -> {

                        for (UUID nodeId : fixtureNodeIds) {

                                jdbc.update(
                                                """
                                                                DELETE FROM command_attempts
                                                                WHERE command_id IN (
                                                                    SELECT id
                                                                    FROM commands
                                                                    WHERE node_id = ?
                                                                )
                                                                """,
                                                nodeId);

                                jdbc.update(
                                                "DELETE FROM commands WHERE node_id = ?",
                                                nodeId);

                                jdbc.update(
                                                "DELETE FROM node_credentials WHERE node_id = ?",
                                                nodeId);

                                jdbc.update(
                                                "DELETE FROM nodes WHERE id = ?",
                                                nodeId);
                        }

                        return null;
                });

                fixtureNodeIds.clear();

                primaryNode = null;
        }

        // ========================================================
        // F. Request helpers
        // ========================================================

        private String endpoint(UUID nodeId) {

                return "/api/v1/agents/"
                                + nodeId
                                + "/commands/claim";
        }

        private String body(long epoch) {

                return "{\"registrationEpoch\":"
                                + epoch
                                + "}";
        }

        private MockHttpServletRequestBuilder request(
                        UUID nodeId,
                        String credential,
                        String requestBody) {

                MockHttpServletRequestBuilder builder = post(endpoint(nodeId))

                                .contentType(
                                                MediaType.APPLICATION_JSON)

                                .accept(
                                                MediaType.APPLICATION_JSON)

                                .content(requestBody);

                if (credential != null) {

                        builder.header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + credential);
                }

                return builder;
        }

        private MockHttpServletRequestBuilder authenticatedRequest() {

                return request(
                                primaryNode.nodeId(),
                                primaryNode.rawCredential(),
                                body(primaryNode.registrationEpoch()));
        }

        // ========================================================
        // G. Command and persistence helpers
        // ========================================================

        private UUID createCommand() {

                return creationService.create(

                                CommandCreationRequest.withDefaults(
                                                primaryNode.nodeId(),
                                                CommandType.NO_OP,
                                                objectMapper.createObjectNode()
                                                                .put(
                                                                                "message",
                                                                                "HTTP integration test"),
                                                UUID.randomUUID())

                ).commandId();
        }

        private Command loadCommand(
                        UUID commandId) {

                return inTransaction(
                                () -> commands.findById(commandId)
                                                .orElseThrow());
        }

        private CommandAttempt loadAttempt(
                        UUID attemptId) {

                return inTransaction(
                                () -> attempts.findById(attemptId)
                                                .orElseThrow());
        }

        private long countAttempts(
                        UUID commandId) {

                return jdbc.queryForObject(
                                """
                                                SELECT COUNT(*)
                                                FROM command_attempts
                                                WHERE command_id = ?
                                                """,
                                Long.class,
                                commandId);
        }

        private void assertPendingWithoutAttempts(
                        UUID commandId) {

                Command command = loadCommand(commandId);

                assertEquals(
                                CommandStatus.PENDING,
                                command.getStatus());

                assertEquals(
                                0,
                                command.getAttemptCount());

                assertEquals(
                                0L,
                                countAttempts(commandId));
        }

        private JsonNode claimThroughHttp()
                        throws Exception {

                String responseBody = mockMvc.perform(
                                authenticatedRequest())

                                .andExpect(status().isOk())

                                .andExpect(
                                                header().string(
                                                                HttpHeaders.CACHE_CONTROL,
                                                                "no-store"))

                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                return objectMapper.readTree(
                                responseBody);
        }

        // ========================================================
        // H. Successful HTTP allocation
        // ========================================================

        @Test
        void shouldAllocateCommandThroughHttp()
                        throws Exception {

                UUID commandId = createCommand();

                mockMvc.perform(
                                authenticatedRequest())

                                .andExpect(status().isOk())

                                .andExpect(
                                                content().contentTypeCompatibleWith(
                                                                MediaType.APPLICATION_JSON))

                                .andExpect(
                                                header().string(
                                                                HttpHeaders.CACHE_CONTROL,
                                                                "no-store"))

                                .andExpect(
                                                jsonPath("$.commandId")
                                                                .value(commandId.toString()))

                                .andExpect(
                                                jsonPath("$.nodeId")
                                                                .value(
                                                                                primaryNode.nodeId()
                                                                                                .toString()))

                                .andExpect(
                                                jsonPath("$.registrationEpoch")
                                                                .value(
                                                                                primaryNode.registrationEpoch()))

                                .andExpect(
                                                jsonPath("$.commandType")
                                                                .value("NO_OP"))

                                .andExpect(
                                                jsonPath("$.payload.message")
                                                                .value("HTTP integration test"))

                                .andExpect(
                                                jsonPath("$.attemptNumber")
                                                                .value(1))

                                .andExpect(
                                                jsonPath("$.leaseToken").isString())

                                .andExpect(
                                                jsonPath("$.leaseTokenHash")
                                                                .doesNotExist());

                Command command = loadCommand(commandId);

                assertEquals(
                                CommandStatus.CLAIMED,
                                command.getStatus());

                assertEquals(
                                1,
                                command.getAttemptCount());

                assertEquals(
                                1L,
                                countAttempts(commandId));
        }

        @Test
        void shouldReturnLeaseMatchingPersistedAttempt()
                        throws Exception {

                UUID commandId = createCommand();

                JsonNode response = claimThroughHttp();

                UUID attemptId = UUID.fromString(
                                response.get("attemptId")
                                                .asText());

                CommandAttempt attempt = loadAttempt(attemptId);

                assertEquals(
                                commandId,
                                attempt.getCommandId());

                assertEquals(
                                CommandAttemptStatus.CLAIMED,
                                attempt.getStatus());

                assertTrue(
                                leaseTokenService.matches(
                                                response.get("leaseToken")
                                                                .asText(),
                                                attempt.getLeaseTokenHash()));

                assertEquals(
                                attempt.getClaimedAt(),
                                Instant.parse(
                                                response.get("claimedAt")
                                                                .asText()));

                assertEquals(
                                attempt.getLeaseExpiresAt(),
                                Instant.parse(
                                                response.get("leaseExpiresAt")
                                                                .asText()));

                assertFalse(
                                response.has("leaseTokenHash"));

                assertFalse(
                                response.has("credential"));
        }

        // ========================================================
        // I. Empty queue and repeated polling
        // ========================================================

        @Test
        void shouldReturnNoContentAfterCommandWasClaimed()
                        throws Exception {

                UUID commandId = createCommand();

                claimThroughHttp();

                mockMvc.perform(
                                authenticatedRequest())

                                .andExpect(status().isNoContent())

                                .andExpect(content().string(""))

                                .andExpect(
                                                header().string(
                                                                HttpHeaders.CACHE_CONTROL,
                                                                "no-store"));

                assertEquals(
                                1L,
                                countAttempts(commandId));

                assertEquals(
                                1,
                                loadCommand(commandId)
                                                .getAttemptCount());
        }

        @Test
        void shouldReturnNoContentForEmptyQueue()
                        throws Exception {

                mockMvc.perform(
                                authenticatedRequest())

                                .andExpect(status().isNoContent())

                                .andExpect(content().string(""))

                                .andExpect(
                                                header().string(
                                                                HttpHeaders.CACHE_CONTROL,
                                                                "no-store"));
        }

        // ========================================================
        // J. Authentication and authorization
        // ========================================================

        @Test
        void shouldRejectMissingCredential()
                        throws Exception {

                UUID commandId = createCommand();

                mockMvc.perform(
                                request(
                                                primaryNode.nodeId(),
                                                null,
                                                body(
                                                                primaryNode.registrationEpoch())))

                                .andExpect(status().isUnauthorized())

                                .andExpect(
                                                jsonPath("$.code")
                                                                .value("AUTHENTICATION_FAILED"))

                                .andExpect(
                                                header().string(
                                                                HttpHeaders.WWW_AUTHENTICATE,
                                                                "Bearer"));

                assertPendingWithoutAttempts(commandId);
        }

        @Test
        void shouldRejectUnknownCredential()
                        throws Exception {

                UUID commandId = createCommand();

                mockMvc.perform(
                                request(
                                                primaryNode.nodeId(),
                                                secretGenerator.generateSecret(),
                                                body(
                                                                primaryNode.registrationEpoch())))

                                .andExpect(status().isUnauthorized())

                                .andExpect(
                                                jsonPath("$.code")
                                                                .value("AUTHENTICATION_FAILED"));

                assertPendingWithoutAttempts(commandId);
        }

        @Test
        void shouldRejectRevokedCredential()
                        throws Exception {

                UUID commandId = createCommand();

                credentialService.revokeCredential(
                                primaryNode.nodeId(),
                                "HTTP integration test");

                mockMvc.perform(
                                authenticatedRequest())

                                .andExpect(status().isUnauthorized())

                                .andExpect(
                                                jsonPath("$.code")
                                                                .value("AUTHENTICATION_FAILED"));

                assertPendingWithoutAttempts(commandId);
        }

        @Test
        void shouldRejectCredentialBelongingToAnotherNode()
                        throws Exception {

                UUID commandId = createCommand();

                NodeFixture otherNode = createNode(true);

                mockMvc.perform(
                                request(
                                                primaryNode.nodeId(),
                                                otherNode.rawCredential(),
                                                body(
                                                                primaryNode.registrationEpoch())))

                                .andExpect(status().isForbidden())

                                .andExpect(
                                                jsonPath("$.code")
                                                                .value("ACCESS_DENIED"));

                assertPendingWithoutAttempts(commandId);
        }

        // ========================================================
        // K. Registration epoch and node eligibility
        // ========================================================

        @Test
        void shouldRejectIncorrectRegistrationEpoch()
                        throws Exception {

                UUID commandId = createCommand();

                mockMvc.perform(
                                request(
                                                primaryNode.nodeId(),
                                                primaryNode.rawCredential(),
                                                body(
                                                                primaryNode.registrationEpoch()
                                                                                + 1L)))

                                .andExpect(status().isConflict())

                                .andExpect(
                                                jsonPath("$.code")
                                                                .value(
                                                                                "REGISTRATION_EPOCH_MISMATCH"));

                assertPendingWithoutAttempts(commandId);
        }

        @Test
        void shouldRejectNodeWithStaleHeartbeat()
                        throws Exception {

                UUID commandId = createCommand();

                inTransaction(() -> {

                        jdbc.update(
                                        """
                                                        UPDATE nodes
                                                        SET last_heartbeat_at =
                                                            last_heartbeat_at - INTERVAL '5 minutes',
                                                            version = version + 1
                                                        WHERE id = ?
                                                        """,
                                        primaryNode.nodeId());

                        return null;
                });

                mockMvc.perform(
                                authenticatedRequest())

                                .andExpect(status().isConflict())

                                .andExpect(
                                                jsonPath("$.code")
                                                                .value("NODE_HEARTBEAT_STALE"));

                assertPendingWithoutAttempts(commandId);
        }

        @Test
        void shouldRejectRegisteringNodeWithoutHeartbeat()
                        throws Exception {

                NodeFixture registeringNode = createNode(false);

                mockMvc.perform(
                                request(
                                                registeringNode.nodeId(),
                                                registeringNode.rawCredential(),
                                                body(
                                                                registeringNode.registrationEpoch())))

                                .andExpect(status().isConflict())

                                .andExpect(
                                                jsonPath("$.code")
                                                                .value("NODE_NOT_ELIGIBLE"));
        }

        // ========================================================
        // L. Invalid request protection
        // ========================================================

        @Test
        void shouldRejectMalformedJsonWithoutAllocation()
                        throws Exception {

                UUID commandId = createCommand();

                mockMvc.perform(
                                request(
                                                primaryNode.nodeId(),
                                                primaryNode.rawCredential(),
                                                "{\"registrationEpoch\":\"1\"}"))

                                .andExpect(status().isBadRequest())

                                .andExpect(
                                                jsonPath("$.code")
                                                                .value("INVALID_REQUEST"))

                                .andExpect(
                                                header().string(
                                                                HttpHeaders.CACHE_CONTROL,
                                                                "no-store"));

                assertPendingWithoutAttempts(commandId);
        }
}