package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;

import com.cloudforge.controlplane.command.service.CommandCreationService;
import com.cloudforge.controlplane.command.service.CommandResultService;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.jdbc.core.JdbcTemplate;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Shared PostgreSQL integration test infrastructure.
 *
 * All database mutations are restricted to uniquely
 * identified fixtures in cloudforge_test.
 */
abstract class CommandResultDatabaseTestSupport {

    // ========================================================
    // A. Production dependencies
    // ========================================================

    @Autowired
    protected CommandResultService resultService;

    @Autowired
    protected CommandCreationService creationService;

    @Autowired
    protected CommandLifecycleCoordinator lifecycleCoordinator;

    @Autowired
    protected CommandLeaseTokenService leaseTokenService;

    @Autowired
    protected NodeCredentialService credentialService;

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
    protected CommandResultTestClock clock;

    @Autowired
    protected Clock injectedClock;

    // ========================================================
    // B. Fixture state
    // ========================================================

    protected TransactionTemplate transaction;

    protected NodeFixture primaryNode;

    private boolean testDatabaseVerified;

    private final List<UUID> fixtureNodeIds =
            new ArrayList<>();

    // ========================================================
    // C. Fixture records
    // ========================================================

    protected record NodeFixture(
            UUID nodeId,
            long registrationEpoch,
            String rawCredential
    ) {

        @Override
        public String toString() {

            return "NodeFixture[nodeId=" + nodeId

                    + ", registrationEpoch="
                    + registrationEpoch

                    + ", rawCredential=[REDACTED]]";
        }
    }

    protected record ClaimedFixture(
            NodeFixture node,
            UUID commandId,
            UUID attemptId,
            String leaseToken,
            int attemptNumber,
            Instant claimedAt,
            Instant leaseExpiresAt,
            Instant commandExpiresAt
    ) {

        @Override
        public String toString() {

            return "ClaimedFixture[node=" + node

                    + ", commandId=" + commandId

                    + ", attemptId=" + attemptId

                    + ", attemptNumber=" + attemptNumber

                    + ", leaseToken=[REDACTED]]";
        }
    }

    // ========================================================
    // D. Integration test setup
    // ========================================================

    @BeforeEach
    void setUpDatabaseFixtures() {

        assertEquals(
                "cloudforge_test",
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Integration tests require cloudforge_test"
        );

        testDatabaseVerified = true;

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        assertSame(
                clock,
                injectedClock,
                "The controllable clock must be primary"
        );

        clock.resetToCurrentTime();

        transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.setPropagationBehavior(
                TransactionDefinition
                        .PROPAGATION_REQUIRES_NEW
        );

        transaction.setIsolationLevel(
                TransactionDefinition
                        .ISOLATION_READ_COMMITTED
        );

        transaction.setTimeout(20);

        primaryNode = createNode(true);
    }

    // ========================================================
    // E. Transaction helper
    // ========================================================

    protected <T> T inTransaction(
            Supplier<T> operation
    ) {

        assertTrue(testDatabaseVerified);

        return transaction.execute(status -> {

            jdbc.execute(
                    "SET LOCAL lock_timeout = '10s'"
            );

            jdbc.execute(
                    "SET LOCAL statement_timeout = '15s'"
            );

            return operation.get();
        });
    }

    protected Instant now() {

        return clock.instant()
                .truncatedTo(ChronoUnit.MICROS);
    }

    // ========================================================
    // F. Authenticated node fixture
    // ========================================================

    protected NodeFixture createNode(boolean ready) {

        UUID nodeId = UUID.randomUUID();

        fixtureNodeIds.add(nodeId);

        return inTransaction(() -> {

            Instant createdAt = now();

            Timestamp timestamp =
                    Timestamp.from(createdAt);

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
                    "command-result-test-" + nodeId,
                    timestamp,
                    timestamp,
                    timestamp
            );

            Node node =
                    nodes.findByIdForUpdate(nodeId)
                            .orElseThrow();

            var issued =
                    credentialService
                            .issueInitialCredential(node);

            long epoch =
                    node.getRegistrationEpoch();

            if (ready) {

                Instant heartbeatAt = now();

                node.acceptHeartbeat(
                        epoch,
                        1L,
                        10.0,
                        1024L,
                        null,
                        0,
                        heartbeatAt
                );

                node.markReady(heartbeatAt);
            }

            nodes.flush();

            return new NodeFixture(
                    nodeId,
                    epoch,
                    issued.rawCredential()
            );
        });
    }

    // ========================================================
    // G. Command creation
    // ========================================================

    protected UUID createCommand(NodeFixture node) {

        return creationService.create(

                CommandCreationRequest.withDefaults(
                        node.nodeId(),
                        CommandType.NO_OP,
                        objectMapper.createObjectNode()
                                .put(
                                        "message",
                                        "Result integration test"
                                ),
                        UUID.randomUUID()
                )

        ).commandId();
    }

    // ========================================================
    // H. Claimed execution fixture
    // ========================================================

    protected ClaimedFixture createClaimedCommand() {

        return createClaimedCommand(
                primaryNode,
                Duration.ofSeconds(30)
        );
    }

    protected ClaimedFixture createClaimedCommand(
            NodeFixture node,
            Duration leaseDuration
    ) {

        UUID commandId =
                createCommand(node);

        return inTransaction(() -> {

            nodes.findByIdForUpdate(
                    node.nodeId()
            ).orElseThrow();

            Command command =
                    commands.findByIdForUpdate(
                            commandId
                    ).orElseThrow();

            var lease =
                    leaseTokenService.generate();

            UUID attemptId =
                    UUID.randomUUID();

            CommandAttempt attempt =
                    lifecycleCoordinator.claim(
                            command,
                            attemptId,
                            node.registrationEpoch(),
                            lease.tokenHash(),
                            leaseDuration,
                            now()
                    );

            attempts.saveAndFlush(attempt);

            return new ClaimedFixture(
                    node,
                    command.getId(),
                    attempt.getId(),
                    lease.rawToken(),
                    attempt.getAttemptNumber(),
                    attempt.getClaimedAt(),
                    attempt.getLeaseExpiresAt(),
                    command.getExpiresAt()
            );
        });
    }

    // ========================================================
    // I. Result request helpers
    // ========================================================

    protected CommandResultRequest successRequest(
            ClaimedFixture fixture
    ) {

        return new CommandResultRequest(
                fixture.attemptId(),
                fixture.node().registrationEpoch(),
                fixture.leaseToken(),
                CommandAttemptStatus.SUCCEEDED,
                objectMapper.createObjectNode()
                        .put("acknowledged", true),
                null,
                null
        );
    }

    protected CommandResultRequest failedRequest(
            ClaimedFixture fixture
    ) {

        return failedRequest(
                fixture,
                "EXECUTION_FAILED",
                "Command execution failed"
        );
    }

    protected CommandResultRequest failedRequest(
            ClaimedFixture fixture,
            String errorCode,
            String errorMessage
    ) {

        return new CommandResultRequest(
                fixture.attemptId(),
                fixture.node().registrationEpoch(),
                fixture.leaseToken(),
                CommandAttemptStatus.FAILED,
                null,
                errorCode,
                errorMessage
        );
    }

    protected CommandResultResponse report(
            ClaimedFixture fixture,
            CommandResultRequest request
    ) {

        return resultService.reportResult(
                fixture.node().nodeId(),
                fixture.commandId(),
                fixture.node().rawCredential(),
                request
        );
    }

    // ========================================================
    // J. Database state inspection
    // ========================================================

    protected Command loadCommand(UUID commandId) {

        return inTransaction(
                () -> commands.findById(commandId)
                        .orElseThrow()
        );
    }

    protected CommandAttempt loadAttempt(UUID attemptId) {

        return inTransaction(
                () -> attempts.findById(attemptId)
                        .orElseThrow()
        );
    }

    protected Node loadNode(UUID nodeId) {

        return inTransaction(
                () -> nodes.findById(nodeId)
                        .orElseThrow()
        );
    }

    protected long countAttempts(UUID commandId) {

        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM command_attempts
                WHERE command_id = ?
                """,
                Long.class,
                commandId
        );
    }

    // ========================================================
    // K. Fixture cleanup
    // ========================================================

    @AfterEach
    void cleanUpDatabaseFixtures() {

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
                        nodeId
                );

                jdbc.update(
                        "DELETE FROM commands WHERE node_id = ?",
                        nodeId
                );

                jdbc.update(
                        "DELETE FROM node_credentials WHERE node_id = ?",
                        nodeId
                );

                jdbc.update(
                        "DELETE FROM nodes WHERE id = ?",
                        nodeId
                );
            }

            return null;
        });

        fixtureNodeIds.clear();

        primaryNode = null;

        clock.resetToCurrentTime();
    }
}