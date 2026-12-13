package com.cloudforge.controlplane.command.e2e;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;
import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;
import com.cloudforge.controlplane.command.dto.CommandCreationRequest;

/**
 * Real end-to-end command execution integration tests.
 *
 * Runs the production Control Plane in an embedded
 * HTTP server and launches the packaged Node Agent
 * in an independent Java process.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,

                properties = {

                                "server.address=127.0.0.1",

                                "spring.datasource.url="
                                                + "jdbc:postgresql://127.0.0.1:5433/cloudforge_test",

                                "spring.flyway.clean-disabled=true",

                                "cloudforge.command.recovery.enabled=true",

                                "cloudforge.command.recovery.interval-ms=250",

                                "cloudforge.command.recovery.initial-delay-ms=250",

                                "cloudforge.command.recovery.batch-size=100",

                                "cloudforge.command.recovery.max-batches-per-cycle=10"
                })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ActiveProfiles("test")
@EnabledOnOs(OS.LINUX)
@EnabledIfSystemProperty(named = "cloudforge.e2e.enabled", matches = "true")
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class CommandExecutionE2eTest
                extends CommandE2eTestSupport {

        @Autowired
        private CommandLifecycleCoordinator recoveryLifecycleCoordinator;

        @Autowired
        private CommandLeaseTokenService recoveryLeaseTokenService;

        // ========================================================
        // A. Infrastructure acceptance
        // ========================================================

        @Test
        void shouldInitializeIsolatedTestInfrastructure()
                        throws Exception {

                assertTrue(serverPort > 0);

                assertEquals(
                                "127.0.0.1",
                                controlPlaneUrl().getHost());

                assertEquals(
                                serverPort,
                                controlPlaneUrl().getPort());

                assertTrue(testDatabaseVerified);

                assertTrue(
                                Files.isRegularFile(
                                                AgentProcessHarness.resolveAgentJar()));

                assertTrue(
                                Files.isDirectory(temporaryDirectory));

                assertTrue(
                                findRegisteredNodeId().isEmpty());

                assertNull(agent);

                Instant before = clock.instant();

                Thread.sleep(50);

                Instant after = clock.instant();

                assertTrue(
                                after.isAfter(before),
                                "Control Plane must use an advancing clock");
        }

        // ========================================================
        // B. Real enrollment and readiness
        // ========================================================

        @Test
        void shouldEnrollRealAgentAndReachReadyState()
                        throws Exception {

                startEnrolledAgent();

                assertNotNull(nodeId);

                assertNotNull(enrollmentTokenId);

                assertEquals(
                                NodeStatus.READY,
                                loadNode().getStatus());

                assertTrue(agent.isAlive());

                assertEquals(
                                1L,
                                countEnrollmentTokens());

                assertTrue(
                                Files.isRegularFile(
                                                agent.agentHome().resolve("identity.json")));

                stopAgentGracefully();

                assertFalse(agent.isAlive());
        }

        // ========================================================
        // C. Successful command verification helpers
        // ========================================================

        private CommandAttempt assertSuccessfulCommand(
                        UUID commandId) throws Exception {

                Command command = awaitSucceededCommand(commandId);

                List<CommandAttempt> executionAttempts = loadAttempts(commandId);

                assertEquals(
                                1,
                                executionAttempts.size(),
                                "Exactly one execution attempt is expected");

                CommandAttempt attempt = executionAttempts.getFirst();

                assertAll(
                                "Persisted command state",

                                () -> assertEquals(
                                                commandId,
                                                command.getId()),

                                () -> assertEquals(
                                                nodeId,
                                                command.getNodeId()),

                                () -> assertEquals(
                                                CommandType.NO_OP,
                                                command.getCommandType()),

                                () -> assertEquals(
                                                CommandStatus.SUCCEEDED,
                                                command.getStatus()),

                                () -> assertEquals(
                                                1,
                                                command.getAttemptCount()),

                                () -> assertNotNull(
                                                command.getCompletedAt()));

                assertAll(
                                "Persisted execution attempt",

                                () -> assertEquals(
                                                commandId,
                                                attempt.getCommandId()),

                                () -> assertEquals(
                                                CommandAttemptStatus.SUCCEEDED,
                                                attempt.getStatus()),

                                () -> assertEquals(
                                                1,
                                                attempt.getAttemptNumber()),

                                () -> assertEquals(
                                                loadNode().getRegistrationEpoch(),
                                                attempt.getRegistrationEpoch()),

                                () -> assertEquals(
                                                objectMapper.createObjectNode()
                                                                .put("acknowledged", true),
                                                attempt.getResult()),

                                () -> assertNull(
                                                attempt.getErrorCode()),

                                () -> assertNull(
                                                attempt.getErrorMessage()),

                                () -> assertNotNull(
                                                attempt.getFinishedAt()),

                                () -> assertEquals(
                                                command.getCompletedAt(),
                                                attempt.getFinishedAt()));

                assertAll(
                                "Execution timestamps",

                                () -> assertFalse(
                                                attempt.getClaimedAt()
                                                                .isBefore(command.getCreatedAt())),

                                () -> assertFalse(
                                                attempt.getFinishedAt()
                                                                .isBefore(attempt.getClaimedAt())),

                                () -> assertTrue(
                                                attempt.getFinishedAt()
                                                                .isBefore(attempt.getLeaseExpiresAt())),

                                () -> assertTrue(
                                                command.getCompletedAt()
                                                                .isBefore(command.getExpiresAt())));

                assertEquals(
                                1L,
                                countAttempts(commandId));

                return attempt;
        }

        private void awaitAgentAcknowledgement(
                        UUID commandId) throws InterruptedException {

                agent.await(
                                () -> {
                                        try {
                                                return agent.readOutput()
                                                                .lines()
                                                                .anyMatch(line -> line.contains(
                                                                                "Command result acknowledged")
                                                                                && line.contains(
                                                                                                "commandId=" + commandId)
                                                                                && line.contains(
                                                                                                "status=SUCCEEDED")
                                                                                && line.contains(
                                                                                                "idempotentReplay=false"));
                                        } catch (java.io.IOException exception) {
                                                throw new IllegalStateException(
                                                                "Unable to inspect Agent output");
                                        }
                                },
                                Duration.ofSeconds(15));
        }

        // ========================================================
        // D. Real successful command execution — 4 tests
        // ========================================================

        @Test
        void shouldExecuteNoOpThroughCompleteDistributedLifecycle()
                        throws Exception {

                startEnrolledAgent();

                UUID commandId = createNoOpCommand(
                                "Complete distributed lifecycle");

                CommandAttempt attempt = assertSuccessfulCommand(commandId);

                assertNotNull(attempt.getId());

                awaitAgentAcknowledgement(commandId);

                assertEquals(
                                NodeStatus.READY,
                                loadNode().getStatus());

                agent.requireRunning();

                stopAgentGracefully();
        }

        @Test
        void shouldPersistSuccessfulResultAfterAgentShutdown()
                        throws Exception {

                startEnrolledAgent();

                UUID commandId = createNoOpCommand(
                                "Durable execution result");

                CommandAttempt originalAttempt = assertSuccessfulCommand(commandId);

                awaitAgentAcknowledgement(commandId);

                Command originalCommand = loadCommand(commandId);

                stopAgentGracefully();

                Command persistedCommand = loadCommand(commandId);

                List<CommandAttempt> persistedAttempts = loadAttempts(commandId);

                assertEquals(1, persistedAttempts.size());

                CommandAttempt persistedAttempt = persistedAttempts.getFirst();

                assertAll(

                                () -> assertEquals(
                                                CommandStatus.SUCCEEDED,
                                                persistedCommand.getStatus()),

                                () -> assertEquals(
                                                originalCommand.getCompletedAt(),
                                                persistedCommand.getCompletedAt()),

                                () -> assertEquals(
                                                originalCommand.getVersion(),
                                                persistedCommand.getVersion()),

                                () -> assertEquals(
                                                originalAttempt.getId(),
                                                persistedAttempt.getId()),

                                () -> assertEquals(
                                                originalAttempt.getResult(),
                                                persistedAttempt.getResult()),

                                () -> assertEquals(
                                                originalAttempt.getFinishedAt(),
                                                persistedAttempt.getFinishedAt()),

                                () -> assertEquals(
                                                originalAttempt.getVersion(),
                                                persistedAttempt.getVersion()));

                assertFalse(agent.isAlive());
        }

        @Test
        void shouldNotReexecuteSuccessfullyCompletedCommand()
                        throws Exception {

                startEnrolledAgent();

                UUID commandId = createNoOpCommand(
                                "Completed command must not execute again");

                CommandAttempt originalAttempt = assertSuccessfulCommand(commandId);

                awaitAgentAcknowledgement(commandId);

                Command originalCommand = loadCommand(commandId);

                // Allow several two-second idle polling intervals
                // to elapse after the completed execution.

                Thread.sleep(Duration.ofSeconds(7));

                agent.requireRunning();

                Command currentCommand = loadCommand(commandId);

                List<CommandAttempt> currentAttempts = loadAttempts(commandId);

                assertEquals(1, currentAttempts.size());

                CommandAttempt currentAttempt = currentAttempts.getFirst();

                assertAll(

                                () -> assertEquals(
                                                CommandStatus.SUCCEEDED,
                                                currentCommand.getStatus()),

                                () -> assertEquals(
                                                1,
                                                currentCommand.getAttemptCount()),

                                () -> assertEquals(
                                                originalCommand.getVersion(),
                                                currentCommand.getVersion()),

                                () -> assertEquals(
                                                originalAttempt.getId(),
                                                currentAttempt.getId()),

                                () -> assertEquals(
                                                originalAttempt.getVersion(),
                                                currentAttempt.getVersion()),

                                () -> assertEquals(
                                                originalAttempt.getFinishedAt(),
                                                currentAttempt.getFinishedAt()));

                long acknowledgementCount = agent.readOutput()
                                .lines()
                                .filter(line -> line.contains(
                                                "Command result acknowledged")
                                                && line.contains(
                                                                "commandId=" + commandId))
                                .count();

                assertEquals(1L, acknowledgementCount);

                stopAgentGracefully();
        }

        @Test
        void shouldPreserveCommandPayloadAfterExecution()
                        throws Exception {

                startEnrolledAgent();

                String message = "Verify immutable NO_OP command payload";

                UUID commandId = createNoOpCommand(message);

                assertSuccessfulCommand(commandId);

                awaitAgentAcknowledgement(commandId);

                Command command = loadCommand(commandId);

                assertAll(

                                () -> assertEquals(
                                                objectMapper.createObjectNode()
                                                                .put("message", message),
                                                command.getPayload()),

                                () -> assertEquals(
                                                1,
                                                command.getPayloadVersion()),

                                () -> assertNotNull(
                                                command.getIdempotencyKey()),

                                () -> assertEquals(
                                                nodeId,
                                                command.getNodeId()),

                                () -> assertEquals(
                                                CommandStatus.SUCCEEDED,
                                                command.getStatus()));

                stopAgentGracefully();
        }

        // ========================================================
        // E. Continuous heartbeat verification helpers
        // ========================================================

        private long readHeartbeatSequence() {

                Long sequence = jdbc.queryForObject(
                                """
                                                SELECT last_heartbeat_sequence
                                                FROM nodes
                                                WHERE id = ?
                                                """,
                                Long.class,
                                nodeId);

                assertNotNull(sequence);

                assertTrue(sequence > 0);

                return sequence;
        }

        private Instant readLastHeartbeatTime() {

                java.sql.Timestamp timestamp = jdbc.queryForObject(
                                """
                                                SELECT last_heartbeat_at
                                                FROM nodes
                                                WHERE id = ?
                                                """,
                                java.sql.Timestamp.class,
                                nodeId);

                assertNotNull(timestamp);

                return timestamp.toInstant();
        }

        private void awaitHeartbeatProgress(
                        long previousSequence) throws InterruptedException {

                agent.await(
                                () -> readHeartbeatSequence() > previousSequence,
                                Duration.ofSeconds(45));
        }

        private long countCommandAcknowledgements(
                        UUID commandId) throws Exception {

                return agent.readOutput()
                                .lines()
                                .filter(line -> line.contains(
                                                "Command result acknowledged")
                                                && line.contains(
                                                                "commandId=" + commandId))
                                .count();
        }

        // ========================================================
        // F. Sequential and continuous command execution
        // ========================================================

        @Test
        void shouldExecuteMultipleSequentialCommandsWithoutRestart()
                        throws Exception {

                startEnrolledAgent();

                long originalPid = agent.pid();

                UUID originalNodeId = nodeId;

                long originalEpoch = loadNode().getRegistrationEpoch();

                List<UUID> commandIds = new ArrayList<>();

                Set<UUID> attemptIds = new HashSet<>();

                for (int index = 1; index <= 3; index++) {

                        UUID commandId = createNoOpCommand(
                                        "Sequential command " + index);

                        commandIds.add(commandId);

                        CommandAttempt attempt = assertSuccessfulCommand(commandId);

                        awaitAgentAcknowledgement(commandId);

                        assertTrue(
                                        attemptIds.add(attempt.getId()),
                                        "Execution attempt ID must be unique");

                        assertEquals(
                                        originalPid,
                                        agent.pid());

                        assertEquals(
                                        originalNodeId,
                                        nodeId);

                        assertEquals(
                                        originalEpoch,
                                        loadNode().getRegistrationEpoch());

                        agent.requireRunning();
                }

                assertEquals(
                                3,
                                new HashSet<>(commandIds).size());

                assertEquals(
                                3,
                                attemptIds.size());

                for (UUID commandId : commandIds) {

                        assertEquals(
                                        CommandStatus.SUCCEEDED,
                                        loadCommand(commandId).getStatus());

                        assertEquals(
                                        1L,
                                        countAttempts(commandId));

                        assertEquals(
                                        1L,
                                        countCommandAcknowledgements(commandId));
                }

                stopAgentGracefully();
        }

        @Test
        void shouldProcessBatchOfPendingCommands()
                        throws Exception {

                startEnrolledAgent();

                List<UUID> commandIds = new ArrayList<>();

                Set<UUID> attemptIds = new HashSet<>();

                // Submit commands without waiting for
                // individual execution results.

                for (int index = 1; index <= 5; index++) {

                        commandIds.add(
                                        createNoOpCommand(
                                                        "Batch command " + index));
                }

                assertEquals(
                                5,
                                new HashSet<>(commandIds).size());

                for (UUID commandId : commandIds) {

                        CommandAttempt attempt = assertSuccessfulCommand(commandId);

                        awaitAgentAcknowledgement(commandId);

                        assertTrue(
                                        attemptIds.add(attempt.getId()));
                }

                assertEquals(
                                5,
                                attemptIds.size());

                for (UUID commandId : commandIds) {

                        assertEquals(
                                        1L,
                                        countAttempts(commandId));

                        assertEquals(
                                        1L,
                                        countCommandAcknowledgements(commandId));
                }

                agent.requireRunning();

                stopAgentGracefully();
        }

        @Test
        void shouldContinueHeartbeatsAfterCommandCompletion()
                        throws Exception {

                startEnrolledAgent();

                UUID commandId = createNoOpCommand(
                                "Heartbeat continuity test");

                assertSuccessfulCommand(commandId);

                awaitAgentAcknowledgement(commandId);

                long sequenceAfterCompletion = readHeartbeatSequence();

                Instant heartbeatAfterCompletion = readLastHeartbeatTime();

                // Require a newly accepted heartbeat after
                // the execution acknowledgement.

                awaitHeartbeatProgress(
                                sequenceAfterCompletion);

                assertTrue(
                                readHeartbeatSequence() > sequenceAfterCompletion);

                assertTrue(
                                readLastHeartbeatTime()
                                                .isAfter(heartbeatAfterCompletion));

                assertEquals(
                                NodeStatus.READY,
                                loadNode().getStatus());

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                loadCommand(commandId).getStatus());

                assertEquals(
                                1L,
                                countAttempts(commandId));

                agent.requireRunning();

                stopAgentGracefully();
        }

        @Test
        void shouldResumeCommandExecutionAfterIdlePeriod()
                        throws Exception {

                startEnrolledAgent();

                long originalPid = agent.pid();

                UUID firstCommand = createNoOpCommand(
                                "Command before idle period");

                assertSuccessfulCommand(firstCommand);

                awaitAgentAcknowledgement(firstCommand);

                long previousSequence = readHeartbeatSequence();

                // Wait for two additional accepted heartbeats
                // without creating any new commands.

                awaitHeartbeatProgress(previousSequence);

                long nextSequence = readHeartbeatSequence();

                awaitHeartbeatProgress(nextSequence);

                agent.requireRunning();

                UUID secondCommand = createNoOpCommand(
                                "Command after idle period");

                assertSuccessfulCommand(secondCommand);

                awaitAgentAcknowledgement(secondCommand);

                assertNotEquals(
                                firstCommand,
                                secondCommand);

                assertEquals(
                                originalPid,
                                agent.pid());

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                loadCommand(firstCommand).getStatus());

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                loadCommand(secondCommand).getStatus());

                assertEquals(
                                1L,
                                countAttempts(firstCommand));

                assertEquals(
                                1L,
                                countAttempts(secondCommand));

                assertEquals(
                                1L,
                                countCommandAcknowledgements(firstCommand));

                assertEquals(
                                1L,
                                countCommandAcknowledgements(secondCommand));

                stopAgentGracefully();
        }

        @Test
        void shouldExecuteCommandsWithoutOverlappingAttempts()
                        throws Exception {

                startEnrolledAgent();

                List<UUID> commandIds = new ArrayList<>();

                for (int index = 1; index <= 5; index++) {

                        commandIds.add(
                                        createNoOpCommand(
                                                        "Non-overlapping execution " + index));
                }

                List<CommandAttempt> completedAttempts = new ArrayList<>();

                for (UUID commandId : commandIds) {

                        completedAttempts.add(
                                        assertSuccessfulCommand(commandId));

                        awaitAgentAcknowledgement(commandId);
                }

                completedAttempts.sort(
                                java.util.Comparator.comparing(
                                                CommandAttempt::getClaimedAt));

                for (int index = 1; index < completedAttempts.size(); index++) {

                        CommandAttempt previous = completedAttempts.get(index - 1);

                        CommandAttempt current = completedAttempts.get(index);

                        assertFalse(
                                        current.getClaimedAt()
                                                        .isBefore(previous.getFinishedAt()),
                                        "Sequential execution attempts must not overlap");
                }

                assertEquals(
                                5,
                                completedAttempts.size());

                agent.requireRunning();

                stopAgentGracefully();
        }

        // ========================================================
        // G. Failure and shutdown scenarios
        // ========================================================

        @Test
        void shouldRejectUnknownEnrollmentToken()
                        throws Exception {

                agent = new AgentProcessHarness(
                                AgentProcessHarness.resolveAgentJar(),
                                temporaryDirectory,
                                controlPlaneUrl(),
                                nodeName);

                // Syntactically valid but unissued enrollment token.

                String unknownToken = "A".repeat(43);

                agent.start(unknownToken);

                int exitCode = agent.awaitExit(
                                Duration.ofSeconds(45));

                assertEquals(
                                1,
                                exitCode,
                                "Unknown enrollment token must fail startup");

                assertFalse(agent.isAlive());

                assertTrue(
                                findRegisteredNodeId().isEmpty(),
                                "Rejected enrollment must not create a node");

                assertFalse(
                                Files.exists(
                                                agent.agentHome()
                                                                .resolve("identity.json")),
                                "Rejected enrollment must not persist identity");
        }

        @Test
        void shouldRejectPreviouslyConsumedEnrollmentToken()
                        throws Exception {

                var issued = enrollmentTokens.issueToken(
                                nodeName,
                                null);

                enrollmentTokenId = issued.tokenId();

                agent = new AgentProcessHarness(
                                AgentProcessHarness.resolveAgentJar(),
                                temporaryDirectory,
                                controlPlaneUrl(),
                                nodeName);

                agent.start(issued.rawToken());

                agent.await(
                                () -> findRegisteredNodeId().isPresent(),
                                Duration.ofSeconds(45));

                nodeId = findRegisteredNodeId()
                                .orElseThrow();

                agent.await(
                                () -> loadNode().getStatus() == NodeStatus.READY,
                                Duration.ofSeconds(45));

                long originalEpoch = loadNode().getRegistrationEpoch();

                UUID originalNodeId = nodeId;

                String competingNodeName = nodeName;

                // Use a separate private Agent home but the same
                // consumed enrollment token.

                try (
                                AgentProcessHarness competingAgent = new AgentProcessHarness(
                                                AgentProcessHarness.resolveAgentJar(),
                                                temporaryDirectory,
                                                controlPlaneUrl(),
                                                competingNodeName)) {

                        competingAgent.start(
                                        issued.rawToken());

                        int exitCode = competingAgent.awaitExit(
                                        Duration.ofSeconds(45));

                        assertEquals(
                                        1,
                                        exitCode,
                                        "Consumed enrollment token must be rejected");

                        assertFalse(
                                        competingAgent.isAlive());

                        assertFalse(
                                        Files.exists(
                                                        competingAgent.agentHome()
                                                                        .resolve("identity.json")));
                }

                assertEquals(
                                originalNodeId,
                                findRegisteredNodeId().orElseThrow());

                assertEquals(
                                originalEpoch,
                                loadNode().getRegistrationEpoch());

                assertEquals(
                                NodeStatus.READY,
                                loadNode().getStatus());

                agent.requireRunning();

                UUID commandId = createNoOpCommand(
                                "Original agent remains operational");

                assertSuccessfulCommand(commandId);

                awaitAgentAcknowledgement(commandId);

                stopAgentGracefully();
        }

        @Test
        void shouldTerminateWhenAgentCredentialIsRevoked()
                        throws Exception {

                startEnrolledAgent();

                UUID commandId = createNoOpCommand(
                                "Command before credential revocation");

                CommandAttempt originalAttempt = assertSuccessfulCommand(commandId);

                awaitAgentAcknowledgement(commandId);

                Command originalCommand = loadCommand(commandId);

                // Inject a revoked credential state into the
                // isolated test database.

                inTransaction(() -> {

                        nodes.findByIdForUpdate(nodeId)
                                        .orElseThrow();

                        int updated = jdbc.update(
                                        """
                                                        UPDATE node_credentials
                                                        SET revoked_at = ?,
                                                            revocation_reason = ?
                                                        WHERE node_id = ?
                                                        AND revoked_at IS NULL
                                                        """,
                                        Timestamp.from(Instant.now()),
                                        "E2E_TEST_REVOCATION",
                                        nodeId);

                        assertEquals(
                                        1,
                                        updated,
                                        "Expected one active fixture credential");

                        return null;
                });

                int exitCode = agent.awaitExit(
                                Duration.ofSeconds(45));

                assertEquals(
                                1,
                                exitCode,
                                "Revoked credential must terminate the Agent");

                assertFalse(agent.isAlive());

                // Previously acknowledged results must remain durable.

                Command persistedCommand = loadCommand(commandId);

                List<CommandAttempt> persistedAttempts = loadAttempts(commandId);

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                persistedCommand.getStatus());

                assertEquals(
                                originalCommand.getVersion(),
                                persistedCommand.getVersion());

                assertEquals(
                                1,
                                persistedAttempts.size());

                CommandAttempt persistedAttempt = persistedAttempts.getFirst();

                assertAll(

                                () -> assertEquals(
                                                originalAttempt.getId(),
                                                persistedAttempt.getId()),

                                () -> assertEquals(
                                                originalAttempt.getResult(),
                                                persistedAttempt.getResult()),

                                () -> assertEquals(
                                                originalAttempt.getVersion(),
                                                persistedAttempt.getVersion()),

                                () -> assertEquals(
                                                CommandAttemptStatus.SUCCEEDED,
                                                persistedAttempt.getStatus()));
        }

        @Test
        void shouldShutdownCleanlyDuringIdlePolling()
                        throws Exception {

                startEnrolledAgent();

                long previousSequence = readHeartbeatSequence();

                awaitHeartbeatProgress(
                                previousSequence);

                agent.requireRunning();

                stopAgentGracefully();

                assertFalse(agent.isAlive());

                String output = agent.readOutput();

                assertAll(

                                () -> assertTrue(
                                                output.contains(
                                                                "Agent runtime supervisor stopped")),

                                () -> assertTrue(
                                                output.contains(
                                                                "Heartbeat loop stopped")),

                                () -> assertTrue(
                                                output.contains(
                                                                "Command polling loop stopped")));

                assertTrue(
                                Files.isRegularFile(
                                                agent.agentHome()
                                                                .resolve("identity.json")),
                                "Graceful shutdown must preserve Agent identity");

                Long commandCount = jdbc.queryForObject(
                                """
                                                SELECT COUNT(*)
                                                FROM commands
                                                WHERE node_id = ?
                                                """,
                                Long.class,
                                nodeId);

                assertEquals(
                                0L,
                                commandCount);
        }

        @Test
        void shouldPreserveMultipleCommittedResultsAfterShutdown()
                        throws Exception {

                startEnrolledAgent();

                List<UUID> commandIds = new ArrayList<>();

                List<CommandAttempt> originalAttempts = new ArrayList<>();

                List<Command> originalCommands = new ArrayList<>();

                for (int index = 1; index <= 3; index++) {

                        UUID commandId = createNoOpCommand(
                                        "Shutdown durability command " + index);

                        commandIds.add(commandId);

                        originalAttempts.add(
                                        assertSuccessfulCommand(commandId));

                        awaitAgentAcknowledgement(commandId);

                        originalCommands.add(
                                        loadCommand(commandId));
                }

                stopAgentGracefully();

                assertFalse(agent.isAlive());

                for (int index = 0; index < commandIds.size(); index++) {

                        UUID commandId = commandIds.get(index);

                        Command originalCommand = originalCommands.get(index);

                        CommandAttempt originalAttempt = originalAttempts.get(index);

                        Command persistedCommand = loadCommand(commandId);

                        List<CommandAttempt> persistedAttempts = loadAttempts(commandId);

                        assertEquals(
                                        1,
                                        persistedAttempts.size());

                        CommandAttempt persistedAttempt = persistedAttempts.getFirst();

                        assertAll(

                                        () -> assertEquals(
                                                        CommandStatus.SUCCEEDED,
                                                        persistedCommand.getStatus()),

                                        () -> assertEquals(
                                                        originalCommand.getVersion(),
                                                        persistedCommand.getVersion()),

                                        () -> assertEquals(
                                                        originalCommand.getCompletedAt(),
                                                        persistedCommand.getCompletedAt()),

                                        () -> assertEquals(
                                                        originalAttempt.getId(),
                                                        persistedAttempt.getId()),

                                        () -> assertEquals(
                                                        originalAttempt.getVersion(),
                                                        persistedAttempt.getVersion()),

                                        () -> assertEquals(
                                                        originalAttempt.getResult(),
                                                        persistedAttempt.getResult()),

                                        () -> assertEquals(
                                                        originalAttempt.getFinishedAt(),
                                                        persistedAttempt.getFinishedAt()));
                }
        }

        // ========================================================
        // Automatic lease recovery and real Agent restart
        // ========================================================

        @Test
        void shouldExecuteRecoveredCommandAfterAgentRestart()
                        throws Exception {

                // ----------------------------------------------------
                // 1. Enroll a real Agent.
                // ----------------------------------------------------

                startEnrolledAgent();

                UUID originalNodeId = nodeId;

                long originalEpoch = loadNode().getRegistrationEpoch();

                long originalTokenCount = countEnrollmentTokens();

                Path previousAgentHome = agent.agentHome();

                assertTrue(
                                Files.isRegularFile(
                                                previousAgentHome.resolve("identity.json")));

                assertTrue(
                                Files.isRegularFile(
                                                previousAgentHome.resolve(
                                                                "heartbeat-sequence.json")));

                // ----------------------------------------------------
                // 2. Stop the real Agent.
                // ----------------------------------------------------

                stopAgentGracefully();

                closeAgent();

                byte[] originalIdentity = Files.readAllBytes(
                                previousAgentHome.resolve("identity.json"));

                // ----------------------------------------------------
                // 3. Create a command while the Agent is disconnected.
                // ----------------------------------------------------

                String message = "Recovered command execution";

                UUID commandId = creationService.create(

                                CommandCreationRequest.withDefaults(

                                                originalNodeId,

                                                CommandType.NO_OP,

                                                objectMapper.createObjectNode()
                                                                .put("message", message),

                                                UUID.randomUUID())

                ).commandId();

                assertEquals(
                                CommandStatus.PENDING,
                                loadCommand(commandId).getStatus());

                // ----------------------------------------------------
                // 4. Allocate an abandoned execution attempt.
                //
                // This is a controlled failure fixture using the
                // production lifecycle coordinator.
                //
                // A short lease avoids waiting for the normal
                // 30-second execution lease during testing.
                // ----------------------------------------------------

                UUID abandonedAttemptId = inTransaction(() -> {

                        var node = nodes.findByIdForUpdate(
                                        originalNodeId).orElseThrow();

                        var command = commands.findByIdForUpdate(
                                        commandId).orElseThrow();

                        var token = recoveryLeaseTokenService.generate();

                        Instant claimedAt = clock.instant()
                                        .truncatedTo(ChronoUnit.MICROS);

                        var attempt = recoveryLifecycleCoordinator.claim(

                                        command,

                                        UUID.randomUUID(),

                                        node.getRegistrationEpoch(),

                                        token.tokenHash(),

                                        Duration.ofSeconds(3),

                                        claimedAt);

                        return attempts.saveAndFlush(attempt).getId();
                });

                assertEquals(
                                1L,
                                countAttempts(commandId));

                // ----------------------------------------------------
                // 5. Wait for autonomous Control Plane recovery.
                //
                // No manual invocation of the recovery transaction
                // or recovery engine is permitted here.
                // ----------------------------------------------------

                awaitRecoveredCommand(commandId);

                var recoveredCommand = loadCommand(commandId);

                var recoveredAttempts = loadAttempts(commandId);

                assertEquals(1, recoveredAttempts.size());

                var abandonedAttempt = recoveredAttempts.getFirst();

                assertEquals(
                                abandonedAttemptId,
                                abandonedAttempt.getId());

                assertEquals(
                                CommandAttemptStatus.LEASE_EXPIRED,
                                abandonedAttempt.getStatus());

                assertEquals(
                                CommandStatus.PENDING,
                                recoveredCommand.getStatus());

                assertEquals(
                                1,
                                recoveredCommand.getAttemptCount());

                assertFalse(
                                abandonedAttempt.getFinishedAt().isBefore(
                                                abandonedAttempt.getLeaseExpiresAt()));

                assertEquals(
                                abandonedAttempt.getFinishedAt()
                                                .plusSeconds(2),

                                recoveredCommand.getAvailableAt());

                assertNull(
                                recoveredCommand.getCompletedAt());

                long abandonedAttemptVersion = abandonedAttempt.getVersion();

                // ----------------------------------------------------
                // 6. Restart using the persisted Agent identity.
                //
                // No new enrollment token is issued.
                // ----------------------------------------------------

                restartAgentWithPersistedIdentity(
                                previousAgentHome);

                // ----------------------------------------------------
                // 7. Wait for the real Agent to claim, execute
                // and report the recovered command.
                // ----------------------------------------------------

                var completedCommand = awaitSucceededCommand(commandId);

                awaitAgentAcknowledgement(commandId);
                assertEquals(
                                CommandStatus.SUCCEEDED,
                                completedCommand.getStatus());

                assertEquals(
                                2,
                                completedCommand.getAttemptCount());

                assertNotNull(
                                completedCommand.getCompletedAt());

                assertEquals(
                                2L,
                                countAttempts(commandId));

                // ----------------------------------------------------
                // 8. Verify durable execution history.
                // ----------------------------------------------------

                var completedAttempts = loadAttempts(commandId);

                assertEquals(2, completedAttempts.size());

                var firstAttempt = completedAttempts.getFirst();

                var secondAttempt = completedAttempts.getLast();

                assertEquals(
                                1,
                                firstAttempt.getAttemptNumber());

                assertEquals(
                                2,
                                secondAttempt.getAttemptNumber());

                assertEquals(
                                abandonedAttemptId,
                                firstAttempt.getId());

                assertNotEquals(
                                firstAttempt.getId(),
                                secondAttempt.getId());

                assertTrue(
                                !firstAttempt.getLeaseTokenHash().equals(
                                                secondAttempt.getLeaseTokenHash()),
                                "Retry must receive a different execution lease");

                assertEquals(
                                CommandAttemptStatus.LEASE_EXPIRED,
                                firstAttempt.getStatus());

                assertEquals(
                                abandonedAttemptVersion,
                                firstAttempt.getVersion());

                assertEquals(
                                abandonedAttempt.getFinishedAt(),
                                firstAttempt.getFinishedAt());

                assertEquals(
                                "LEASE_EXPIRED",
                                firstAttempt.getErrorCode());

                assertNull(firstAttempt.getResult());

                assertEquals(
                                CommandAttemptStatus.SUCCEEDED,
                                secondAttempt.getStatus());

                assertFalse(
                                secondAttempt.getClaimedAt().isBefore(
                                                recoveredCommand.getAvailableAt()));

                assertNotNull(secondAttempt.getResult());

                assertTrue(
                                secondAttempt.getResult()
                                                .path("acknowledged")
                                                .asBoolean(false));

                assertNull(secondAttempt.getErrorCode());

                assertNull(secondAttempt.getErrorMessage());

                assertEquals(
                                secondAttempt.getFinishedAt(),
                                completedCommand.getCompletedAt());

                // ----------------------------------------------------
                // 9. Verify identity continuity.
                // ----------------------------------------------------

                assertEquals(
                                originalNodeId,
                                findRegisteredNodeId().orElseThrow());

                assertEquals(
                                originalEpoch,
                                loadNode().getRegistrationEpoch());

                assertEquals(
                                originalEpoch,
                                secondAttempt.getRegistrationEpoch());

                assertEquals(
                                originalTokenCount,
                                countEnrollmentTokens());

                byte[] restartedIdentity = Files.readAllBytes(
                                agent.agentHome().resolve("identity.json"));

                // Use a boolean assertion to avoid printing
                // credential-containing identity bytes on failure.

                assertTrue(
                                java.util.Arrays.equals(
                                                originalIdentity,
                                                restartedIdentity),
                                "Persisted Agent identity unexpectedly changed");

                assertEquals(
                                message,
                                completedCommand.getPayload()
                                                .path("message")
                                                .asText());

                // ----------------------------------------------------
                // 10. Verify committed state survives shutdown.
                // ----------------------------------------------------

                stopAgentGracefully();

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                loadCommand(commandId).getStatus());

                assertEquals(
                                2L,
                                countAttempts(commandId));
        }

        // ========================================================
        // Autonomous recovery wait helper
        // ========================================================

        private void awaitRecoveredCommand(
                        UUID commandId) throws InterruptedException {

                long startedAt = System.nanoTime();

                long timeoutNanos = Duration.ofSeconds(30).toNanos();

                while (System.nanoTime() - startedAt < timeoutNanos) {

                        var command = loadCommand(commandId);

                        if (command.getStatus() == CommandStatus.PENDING
                                        && command.getAttemptCount() == 1) {

                                return;
                        }

                        assertFalse(
                                        command.getStatus().isTerminal(),
                                        "Command became terminal before retry");

                        Thread.sleep(100);
                }

                fail(
                                "Automatic lease recovery did not schedule retry");
        }

        // ========================================================
        // Restart using an isolated copy of persisted identity
        // ========================================================

        private void restartAgentWithPersistedIdentity(
                        Path previousAgentHome) throws Exception {

                agent = new AgentProcessHarness(

                                AgentProcessHarness.resolveAgentJar(),

                                temporaryDirectory,

                                controlPlaneUrl(),

                                nodeName);

                Path restartedHome = agent.agentHome();

                Files.createDirectory(

                                restartedHome,

                                PosixFilePermissions.asFileAttribute(
                                                PosixFilePermissions.fromString(
                                                                "rwx------")));

                for (String filename : List.of(
                                "identity.json",
                                "heartbeat-sequence.json")) {

                        Path source = previousAgentHome.resolve(filename);

                        Path destination = restartedHome.resolve(filename);

                        assertTrue(
                                        Files.isRegularFile(source),
                                        "Required Agent state file is missing");

                        Files.copy(

                                        source,

                                        destination,

                                        StandardCopyOption.COPY_ATTRIBUTES);

                        Files.setPosixFilePermissions(

                                        destination,

                                        PosixFilePermissions.fromString(
                                                        "rw-------"));
                }

                // Existing identity is sufficient for startup.
                // Do not issue or supply an enrollment token.

                agent.start(null);
        }
}