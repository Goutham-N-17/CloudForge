package com.cloudforge.controlplane.command.e2e;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.cloudforge.controlplane.command.service.CommandCreationService;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

import org.springframework.jdbc.core.JdbcTemplate;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import org.junit.jupiter.api.AfterEach;

import java.net.URI;

import java.nio.file.Path;
import java.nio.file.Files;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import java.util.List;
import java.util.UUID;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Shared infrastructure for real command execution
 * end-to-end integration tests.
 *
 * Uses production enrollment, real HTTP communication,
 * an external Node Agent JVM and PostgreSQL.
 */
abstract class CommandE2eTestSupport {

        // ========================================================
        // A. Production dependencies
        // ========================================================

        @Autowired
        protected EnrollmentTokenService enrollmentTokens;

        @Autowired
        protected CommandCreationService creationService;

        @Autowired
        protected CommandRepository commands;

        @Autowired
        protected CommandAttemptRepository attempts;

        @Autowired
        protected NodeRepository nodes;

        @Autowired
        protected JdbcTemplate jdbc;

        @Autowired
        protected ObjectMapper objectMapper;

        @Autowired
        protected PlatformTransactionManager transactionManager;

        @Autowired
        protected Clock clock;

        @LocalServerPort
        protected int serverPort;

        @TempDir
        Path temporaryDirectory;

        // ========================================================
        // B. Isolated fixture state
        // ========================================================

        protected TransactionTemplate transaction;

        protected AgentProcessHarness agent;

        protected String nodeName;

        protected UUID nodeId;

        protected UUID enrollmentTokenId;

        protected boolean testDatabaseVerified;

        // ========================================================
        // C. Database and clock verification
        // ========================================================

        @BeforeEach
        void setUpE2eFixtures() {

                assertEquals(

                                "cloudforge_test",

                                jdbc.queryForObject(
                                                "SELECT current_database()",
                                                String.class),

                                "E2E tests require cloudforge_test");

                testDatabaseVerified = true;

                assertFalse(

                                TransactionSynchronizationManager
                                                .isActualTransactionActive(),

                                "E2E tests must not run inside an ambient transaction");

                Duration clockDifference = Duration.between(

                                Instant.now(),

                                clock.instant()

                ).abs();

                assertTrue(

                                clockDifference.compareTo(
                                                Duration.ofSeconds(2)) < 0,

                                "Control Plane clock must match system time");

                transaction = new TransactionTemplate(
                                transactionManager);

                transaction.setPropagationBehavior(

                                TransactionDefinition.PROPAGATION_REQUIRES_NEW);

                transaction.setIsolationLevel(

                                TransactionDefinition.ISOLATION_READ_COMMITTED);

                transaction.setTimeout(20);

                nodeName = "command-e2e-" + UUID.randomUUID();

                assertTrue(
                                findRegisteredNodeId().isEmpty());
        }

        // ========================================================
        // D. Transaction helper
        // ========================================================

        protected <T> T inTransaction(
                        Supplier<T> operation) {

                assertTrue(testDatabaseVerified);

                return transaction.execute(status -> {

                        jdbc.execute(
                                        "SET LOCAL lock_timeout = '10s'");

                        jdbc.execute(
                                        "SET LOCAL statement_timeout = '15s'");

                        return operation.get();
                });
        }

        // ========================================================
        // E. Control Plane URL
        // ========================================================

        protected URI controlPlaneUrl() {

                assertTrue(serverPort > 0);

                return URI.create(

                                "http://127.0.0.1:"

                                                + serverPort);
        }

        // ========================================================
        // F. Agent enrollment and startup
        // ========================================================

        protected void startEnrolledAgent()
                        throws Exception {

                startEnrolledAgent(controlPlaneUrl());
        }

        protected void startEnrolledAgent(
                        URI agentEndpoint) throws Exception {

                assertTrue(testDatabaseVerified);

                assertNull(
                                agent,
                                "Agent fixture already initialized");

                assertNotNull(
                                agentEndpoint,
                                "Agent endpoint is required");

                agent = new AgentProcessHarness(

                                AgentProcessHarness.resolveAgentJar(),

                                temporaryDirectory,

                                agentEndpoint,

                                nodeName);

                var issued = enrollmentTokens.issueToken(

                                nodeName,

                                null);

                enrollmentTokenId = issued.tokenId();

                agent.start(
                                issued.rawToken());

                agent.await(

                                () -> findRegisteredNodeId()
                                                .isPresent(),

                                Duration.ofSeconds(45));

                nodeId = findRegisteredNodeId()
                                .orElseThrow();

                agent.await(

                                () -> loadNode().getStatus() == NodeStatus.READY,

                                Duration.ofSeconds(45));

                assertTrue(

                                Files.isRegularFile(

                                                agent.agentHome()
                                                                .resolve("identity.json")),

                                "Agent identity was not persisted");

                assertTrue(

                                Files.isRegularFile(

                                                agent.agentHome()
                                                                .resolve(
                                                                                "heartbeat-sequence.json")),

                                "Heartbeat sequence was not persisted");

                agent.requireRunning();
        }

        // ========================================================
        // G. Registered node discovery
        // ========================================================

        protected Optional<UUID> findRegisteredNodeId() {

                assertTrue(testDatabaseVerified);

                List<UUID> matches = jdbc.query(

                                """
                                                SELECT id
                                                FROM nodes
                                                WHERE node_name = ?
                                                """,

                                (resultSet, rowNumber) -> resultSet.getObject(
                                                "id",
                                                UUID.class),

                                nodeName);

                assertTrue(

                                matches.size() <= 1,

                                "Multiple nodes matched the isolated fixture");

                return matches.stream()
                                .findFirst();
        }

        protected Node loadNode() {

                assertNotNull(nodeId);

                return inTransaction(

                                () -> nodes.findById(nodeId)
                                                .orElseThrow());
        }

        // ========================================================
        // H. Production command creation
        // ========================================================

        protected UUID createNoOpCommand(
                        String message) {

                assertTrue(testDatabaseVerified);

                assertNotNull(nodeId);

                assertNotNull(agent);

                agent.requireRunning();

                assertEquals(

                                NodeStatus.READY,

                                loadNode().getStatus());

                var payload = objectMapper.createObjectNode();

                payload.put(
                                "message",
                                message);

                return creationService.create(

                                CommandCreationRequest.withDefaults(

                                                nodeId,

                                                CommandType.NO_OP,

                                                payload,

                                                UUID.randomUUID())

                ).commandId();
        }

        // ========================================================
        // I. Persisted command inspection
        // ========================================================

        protected Command loadCommand(
                        UUID commandId) {

                assertNotNull(commandId);

                return inTransaction(() -> {

                        Command command = commands.findById(commandId)
                                        .orElseThrow();

                        assertEquals(

                                        nodeId,

                                        command.getNodeId(),

                                        "Command belongs to a different fixture");

                        return command;
                });
        }

        protected List<CommandAttempt> loadAttempts(
                        UUID commandId) {

                loadCommand(commandId);

                return inTransaction(

                                () -> attempts
                                                .findAllByCommandIdOrderByAttemptNumberAsc(
                                                                commandId));
        }

        protected long countAttempts(
                        UUID commandId) {

                loadCommand(commandId);

                return jdbc.queryForObject(

                                """
                                                SELECT COUNT(*)
                                                FROM command_attempts
                                                WHERE command_id = ?
                                                """,

                                Long.class,

                                commandId);
        }

        // ========================================================
        // J. Await command completion
        // ========================================================

        protected Command awaitSucceededCommand(
                        UUID commandId) throws InterruptedException {

                agent.await(

                                () -> {

                                        CommandStatus status = loadCommand(commandId)
                                                        .getStatus();

                                        if (status == CommandStatus.SUCCEEDED) {

                                                return true;
                                        }

                                        if (status == CommandStatus.FAILED

                                                        || status == CommandStatus.CANCELLED

                                                        || status == CommandStatus.EXPIRED

                                                        || status == CommandStatus.RECONCILING) {

                                                throw new AssertionError(

                                                                "Command reached unexpected state: "

                                                                                + status);
                                        }

                                        return false;
                                },

                                Duration.ofSeconds(45));

                return loadCommand(commandId);
        }

        // ========================================================
        // K. Enrollment token inspection
        // ========================================================

        protected long countEnrollmentTokens() {

                assertTrue(testDatabaseVerified);

                assertNotNull(enrollmentTokenId);

                return jdbc.queryForObject(

                                """
                                                SELECT COUNT(*)
                                                FROM enrollment_tokens
                                                WHERE id = ?
                                                """,

                                Long.class,

                                enrollmentTokenId);
        }

        // ========================================================
        // L. Agent process cleanup
        // ========================================================

        protected void stopAgentGracefully()
                        throws InterruptedException {

                assertNotNull(agent);

                agent.requireRunning();

                agent.stopGracefully();

                assertFalse(
                                agent.isAlive());
        }

        protected void closeAgent()
                        throws InterruptedException {

                if (agent != null) {

                        agent.close();

                        assertFalse(
                                        agent.isAlive());
                }
        }

        // ========================================================
        // M. Isolated database fixture cleanup
        // ========================================================

        @AfterEach
        void cleanUpE2eFixtures() throws Exception {

                // Stop the Agent before deleting any database records.
                //
                // If process termination fails, database cleanup
                // must not proceed while the Agent remains active.

                boolean interrupted = false;

                try {

                        closeAgent();

                } catch (InterruptedException exception) {

                        interrupted = true;

                        // AgentProcessHarness.close() completes its
                        // termination attempt before propagating interruption.

                        Thread.interrupted();
                }

                try {

                        if (agent != null && agent.isAlive()) {

                                throw new IllegalStateException(
                                                "Cannot clean database while Agent is running");
                        }

                        if (!testDatabaseVerified
                                        || transaction == null
                                        || nodeName == null) {

                                return;
                        }

                        cleanDatabaseFixtures();

                } finally {

                        if (interrupted) {

                                Thread.currentThread().interrupt();
                        }
                }

                if (interrupted) {

                        throw new InterruptedException(
                                        "Interrupted during E2E fixture cleanup");
                }
        }

        private void cleanDatabaseFixtures() {

                assertEquals(
                                "cloudforge_test",
                                jdbc.queryForObject(
                                                "SELECT current_database()",
                                                String.class));

                assertTrue(
                                nodeName.startsWith("command-e2e-"),
                                "Invalid E2E fixture name");

                inTransaction(() -> {

                        // Recover the registered node even if registration
                        // completed before the Agent received its response.

                        Optional<UUID> discoveredNode = findRegisteredNodeId();

                        if (nodeId != null && discoveredNode.isPresent()) {

                                assertEquals(
                                                nodeId,
                                                discoveredNode.get(),
                                                "Fixture node identity mismatch");
                        }

                        UUID cleanupNodeId = discoveredNode.orElse(nodeId);

                        if (cleanupNodeId != null) {

                                deleteNodeDependentRecords(cleanupNodeId);
                        }

                        // Delete only the token issued by this fixture.
                        // This also handles unsuccessful registration.

                        if (enrollmentTokenId != null) {

                                jdbc.update(
                                                """
                                                                DELETE FROM enrollment_tokens
                                                                WHERE id = ?
                                                                AND description = ?
                                                                """,
                                                enrollmentTokenId,
                                                nodeName);
                        }

                        if (cleanupNodeId != null) {

                                jdbc.update(
                                                """
                                                                DELETE FROM nodes
                                                                WHERE id = ?
                                                                AND node_name = ?
                                                                """,
                                                cleanupNodeId,
                                                nodeName);
                        }

                        assertTrue(
                                        findRegisteredNodeId().isEmpty(),
                                        "E2E node fixture was not removed");

                        if (enrollmentTokenId != null) {

                                assertEquals(
                                                0L,
                                                countEnrollmentTokens(),
                                                "E2E enrollment token was not removed");
                        }

                        return null;
                });
        }

        private void deleteNodeDependentRecords(UUID cleanupNodeId) {

                // Verify ownership before deleting dependent records.

                Long matchingNodes = jdbc.queryForObject(
                                """
                                                SELECT COUNT(*)
                                                FROM nodes
                                                WHERE id = ?
                                                AND node_name = ?
                                                """,
                                Long.class,
                                cleanupNodeId,
                                nodeName);

                assertEquals(
                                1L,
                                matchingNodes,
                                "Cleanup node does not belong to this fixture");

                jdbc.update(
                                """
                                                DELETE FROM command_attempts
                                                WHERE command_id IN (
                                                    SELECT id
                                                    FROM commands
                                                    WHERE node_id = ?
                                                )
                                                """,
                                cleanupNodeId);

                jdbc.update(
                                "DELETE FROM commands WHERE node_id = ?",
                                cleanupNodeId);

                jdbc.update(
                                "DELETE FROM node_metrics WHERE node_id = ?",
                                cleanupNodeId);

                jdbc.update(
                                "DELETE FROM node_credentials WHERE node_id = ?",
                                cleanupNodeId);
        }

}