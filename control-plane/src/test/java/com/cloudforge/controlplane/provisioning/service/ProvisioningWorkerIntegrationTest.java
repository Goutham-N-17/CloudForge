package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.provisioning.controller.ProvisioningApiTestSupport;
import com.cloudforge.controlplane.provisioning.dto.ProvisioningOperation;
import com.cloudforge.controlplane.provisioning.server.ManagedInventory;
import com.cloudforge.controlplane.provisioning.server.ManagedObjects;
import com.cloudforge.controlplane.provisioning.server.ManagedServer;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException.Reason;

import com.fasterxml.jackson.databind.JsonNode;

import io.micrometer.core.instrument.MeterRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The worker against the platform database, with a managed server
 * that the test controls.
 */
@Import(ProvisioningWorkerIntegrationTest.Fakes.class)
class ProvisioningWorkerIntegrationTest extends ProvisioningApiTestSupport {

    private static final int MAX_ATTEMPTS = 3;

    private static final int TIMEOUT_SECONDS = 60;

    @Autowired
    private ProvisioningWorker worker;

    @Autowired
    private ProvisioningTransaction transaction;

    @Autowired
    private FakeServer server;

    @Autowired
    private MutableClock testClock;

    @Autowired
    private MeterRegistry meters;

    @DynamicPropertySource
    static void configureAttempts(DynamicPropertyRegistry registry) {
        registry.add(
                "cloudforge.provisioning.max-attempts",
                () -> MAX_ATTEMPTS
        );
        registry.add(
                "cloudforge.provisioning.operation-timeout-seconds",
                () -> TIMEOUT_SECONDS
        );
    }

    @BeforeEach
    void reset() {
        server.reset();
        testClock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));

        // The worker takes any due row, so none may be left over.
        assertThat(jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM managed_databases
                WHERE status IN ('REQUESTED', 'PROVISIONING')
                """,
                Long.class
        )).isZero();
    }

    @Test
    void shouldMakeARequestReady() throws Exception {

        String project = project();
        JsonNode requested = requested(project, OPERATOR_TOKEN, "orders");
        UUID id = UUID.fromString(requested.get("databaseId").asText());

        assertThat(worker.runOnce()).isEqualTo(1);

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("READY");
        assertThat(row.get("attempt_count")).isEqualTo(1);
        assertThat(row.get("operation_id")).isNull();
        assertThat(row.get("operation_expires_at")).isNull();
        assertThat(row.get("next_attempt_at")).isNull();
        assertThat(row.get("error_code")).isNull();
        assertThat(row.get("ready_at")).isNotNull();

        assertThat(server.provisioned)
                .containsExactly(row.get("database_name").toString());

        JsonNode answer = read(inspect(project, OPERATOR_TOKEN, id));
        assertThat(answer.get("status").asText()).isEqualTo("READY");
        assertThat(answer.get("readyAt").isNull()).isFalse();

        assertThat(worker.runOnce()).isZero();
    }

    @Test
    void shouldRetryAfterAFailureThatCanPass() throws Exception {

        UUID id = request();
        server.failures.add(Reason.SERVER_ERROR);
        double failedBefore = attempts("failed", "server_error");
        double succeededBefore = attempts("succeeded", "none");

        assertThat(worker.runOnce()).isEqualTo(1);

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("PROVISIONING");
        assertThat(row.get("error_code")).isEqualTo("SERVER_ERROR");
        assertThat(row.get("operation_id")).isNull();
        assertThat(instant(row, "next_attempt_at"))
                .isEqualTo(testClock.instant().plusSeconds(2));

        // Not due yet.
        testClock.advance(Duration.ofMillis(1999));
        assertThat(worker.runOnce()).isZero();

        testClock.advance(Duration.ofMillis(1));
        assertThat(worker.runOnce()).isEqualTo(1);

        row = row(id);
        assertThat(row.get("status")).isEqualTo("READY");
        assertThat(row.get("attempt_count")).isEqualTo(2);
        assertThat(row.get("error_code")).isNull();

        // Each saved attempt is counted once, with its reason.
        assertThat(attempts("failed", "server_error") - failedBefore)
                .isEqualTo(1.0);
        assertThat(attempts("succeeded", "none") - succeededBefore)
                .isEqualTo(1.0);
    }

    @Test
    void shouldFailAtOnceForAnObjectItDidNotCreate() throws Exception {

        UUID id = request();
        server.failures.add(Reason.UNEXPECTED_OBJECT);
        double before = attempts("failed", "unexpected_object");

        worker.runOnce();

        assertThat(attempts("failed", "unexpected_object") - before)
                .isEqualTo(1.0);

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("error_code")).isEqualTo("UNEXPECTED_OBJECT");
        assertThat(row.get("attempt_count")).isEqualTo(1);
        assertThat(row.get("next_attempt_at")).isNull();
        assertThat(row.get("ready_at")).isNull();

        testClock.advance(Duration.ofHours(1));
        assertThat(worker.runOnce()).isZero();
    }

    @Test
    void shouldFailWhenTheAttemptsAreUsedUp() throws Exception {

        UUID id = request();

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            server.failures.add(Reason.SERVER_UNAVAILABLE);
            assertThat(worker.runOnce()).isEqualTo(1);
            testClock.advance(Duration.ofMinutes(1));
        }

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("error_code")).isEqualTo("SERVER_UNAVAILABLE");
        assertThat(row.get("attempt_count")).isEqualTo(MAX_ATTEMPTS);
        assertThat(server.provisioned).hasSize(MAX_ATTEMPTS);
    }

    @Test
    void shouldNotSpendAttemptsWhileTheServerCannotBeUsed()
            throws Exception {

        UUID id = request();
        server.verifyFailure.set(Reason.SERVER_UNAVAILABLE);

        for (int cycle = 0; cycle < MAX_ATTEMPTS + 2; cycle++) {
            assertThat(worker.runOnce()).isZero();
            testClock.advance(Duration.ofMinutes(1));
        }

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("REQUESTED");
        assertThat(row.get("attempt_count")).isEqualTo(0);
        assertThat(server.provisioned).isEmpty();

        server.verifyFailure.set(null);

        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(row(id).get("status")).isEqualTo("READY");
    }

    @Test
    void shouldIgnoreTheResultOfAnAttemptThatWasTakenOver()
            throws Exception {

        UUID id = request();

        ProvisioningOperation first = transaction.begin().orElseThrow();

        // Owned until its time runs out.
        testClock.advance(Duration.ofSeconds(TIMEOUT_SECONDS - 1));
        assertThat(transaction.begin()).isEmpty();

        testClock.advance(Duration.ofSeconds(1));
        ProvisioningOperation second = transaction.begin().orElseThrow();

        assertThat(second.databaseId()).isEqualTo(id);
        assertThat(second.attempt()).isEqualTo(2);
        assertThat(second.operationId()).isNotEqualTo(first.operationId());

        assertThat(transaction.succeed(first)).isFalse();
        assertThat(transaction.fail(first, Reason.UNEXPECTED_OBJECT))
                .isFalse();
        assertThat(row(id).get("operation_id"))
                .isEqualTo(second.operationId());

        assertThat(transaction.succeed(second)).isTrue();
        assertThat(row(id).get("status")).isEqualTo("READY");
        assertThat(transaction.succeed(second)).isFalse();
    }

    @Test
    void shouldGiveUpAnInterruptedAttemptWithoutAttemptsLeft()
            throws Exception {

        UUID id = request();

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            assertThat(transaction.begin()).isPresent();
            testClock.advance(Duration.ofSeconds(TIMEOUT_SECONDS));
        }

        assertThat(transaction.begin()).isEmpty();

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("error_code")).isEqualTo("OPERATION_INTERRUPTED");
        assertThat(row.get("attempt_count")).isEqualTo(MAX_ATTEMPTS);
        assertThat(row.get("operation_id")).isNull();
    }

    @Test
    void shouldGiveEveryAttemptToOneWorker() throws Exception {

        String project = project();
        List<UUID> ids = new ArrayList<>();

        for (int index = 0; index < MAX_DATABASES; index++) {
            ids.add(UUID.fromString(requested(
                    project,
                    OPERATOR_TOKEN,
                    "db" + index
            ).get("databaseId").asText()));
        }

        int workers = 4;
        CyclicBarrier start = new CyclicBarrier(workers);
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        List<Future<List<ProvisioningOperation>>> results = new ArrayList<>();

        try {
            for (int index = 0; index < workers; index++) {
                results.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    List<ProvisioningOperation> taken = new ArrayList<>();
                    Optional<ProvisioningOperation> next;
                    while ((next = transaction.begin()).isPresent()) {
                        taken.add(next.get());
                    }
                    return taken;
                }));
            }

            List<UUID> taken = new ArrayList<>();
            for (Future<List<ProvisioningOperation>> result : results) {
                for (ProvisioningOperation operation
                        : result.get(30, TimeUnit.SECONDS)) {
                    taken.add(operation.databaseId());
                }
            }

            assertThat(taken).containsExactlyInAnyOrderElementsOf(ids);
            assertThat(new HashSet<>(taken)).hasSize(ids.size());
        } finally {
            pool.shutdownNow();
        }

        for (UUID id : ids) {
            assertThat(row(id).get("attempt_count")).isEqualTo(1);
        }
    }

    @Test
    void shouldKeepTimesInOrderWhenTheClockStepsBack() throws Exception {

        UUID id = request();
        Instant created = instant(row(id), "updated_at");

        // Due only when the clock reaches the request again.
        testClock.set(created.minusSeconds(30));
        assertThat(worker.runOnce()).isZero();

        testClock.set(created);
        ProvisioningOperation operation = transaction.begin().orElseThrow();

        testClock.set(created.minusSeconds(10));
        assertThat(transaction.fail(operation, Reason.SERVER_ERROR))
                .isTrue();

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("PROVISIONING");
        assertThat(instant(row, "updated_at")).isEqualTo(created);
        assertThat(instant(row, "next_attempt_at"))
                .isEqualTo(created.plusSeconds(2));
    }

    @Test
    void shouldDoublePauseBetweenAttemptsUpToAMinute() {

        assertThat(ProvisioningTransaction.delay(1))
                .isEqualTo(Duration.ofSeconds(2));
        assertThat(ProvisioningTransaction.delay(2))
                .isEqualTo(Duration.ofSeconds(4));
        assertThat(ProvisioningTransaction.delay(5))
                .isEqualTo(Duration.ofSeconds(32));
        assertThat(ProvisioningTransaction.delay(6))
                .isEqualTo(Duration.ofMinutes(1));
        assertThat(ProvisioningTransaction.delay(100))
                .isEqualTo(Duration.ofMinutes(1));
    }

    // ========================================================
    // Deletion
    // ========================================================

    @Test
    void shouldDeleteAReadyDatabaseAndFreeItsName() throws Exception {

        String project = project();
        UUID id = requestIn(project);
        assertThat(storage(id)).isEqualTo("RESERVED");
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(storage(id)).isEqualTo("ATTACHED");

        JsonNode deleting = read(deleteDatabase(project, id, "orders")
                .andExpect(status().isAccepted()));
        // Still in use until the objects are gone.
        assertThat(storage(id)).isEqualTo("ATTACHED");
        assertThat(deleting.get("status").asText()).isEqualTo("DELETING");

        Map<String, Object> row = row(id);
        assertThat(row.get("attempt_count")).isEqualTo(0);
        assertThat(row.get("ready_at")).isNotNull();

        assertThat(worker.runOnce()).isEqualTo(1);

        row = row(id);
        assertThat(row.get("status")).isEqualTo("DELETED");
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat(row.get("attempt_count")).isEqualTo(1);
        assertThat(row.get("next_attempt_at")).isNull();
        assertThat(row.get("operation_id")).isNull();
        assertThat(server.deleted)
                .containsExactly(row.get("database_name").toString());
        assertThat(storage(id)).isEqualTo("RELEASED");
        Object released = jdbc.queryForObject(
                "SELECT released_at FROM storage_allocations"
                        + " WHERE managed_database_id = ?",
                Object.class,
                id
        );
        assertThat(released).isNotNull();

        // Repeated, it changes nothing.
        assertThat(read(deleteDatabase(project, id, "orders")
                .andExpect(status().isOk())).get("status").asText())
                .isEqualTo("DELETED");
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT released_at FROM storage_allocations"
                        + " WHERE managed_database_id = ?",
                Object.class,
                id
        )).isEqualTo(released);

        // The name can be used again.
        UUID again = requestIn(project);
        assertThat(again).isNotEqualTo(id);
        assertThat(storage(again)).isEqualTo("RESERVED");
    }

    @Test
    void shouldDeleteARequestThatWasNeverProvisioned() throws Exception {

        String project = project();
        UUID id = requestIn(project);

        deleteDatabase(project, id, "orders")
                .andExpect(status().isAccepted());
        assertThat(worker.runOnce()).isEqualTo(1);

        assertThat(row(id).get("status")).isEqualTo("DELETED");
        assertThat(server.provisioned).isEmpty();
        assertThat(server.deleted).hasSize(1);
        assertThat(storage(id)).isEqualTo("RELEASED");
    }

    @Test
    void shouldRetryADeletionAndStopAtAnObjectItDidNotCreate()
            throws Exception {

        String project = project();
        UUID id = requestIn(project);
        worker.runOnce();
        deleteDatabase(project, id, "orders");

        server.failures.add(Reason.SERVER_ERROR);
        assertThat(worker.runOnce()).isEqualTo(1);

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("DELETING");
        assertThat(row.get("error_code")).isEqualTo("SERVER_ERROR");
        assertThat(instant(row, "next_attempt_at"))
                .isEqualTo(testClock.instant().plusSeconds(2));

        testClock.advance(Duration.ofSeconds(2));
        server.failures.add(Reason.UNEXPECTED_OBJECT);
        assertThat(worker.runOnce()).isEqualTo(1);

        row = row(id);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("error_code")).isEqualTo("UNEXPECTED_OBJECT");
        assertThat(row.get("next_attempt_at")).isNull();
        testClock.advance(Duration.ofHours(1));
        assertThat(worker.runOnce()).isZero();

        // Once the object is sorted out, the deletion is asked again.
        deleteDatabase(project, id, "orders")
                .andExpect(status().isAccepted());
        assertThat(row(id).get("error_code")).isNull();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(row(id).get("status")).isEqualTo("DELETED");
    }

    @Test
    void shouldGiveUpADeletionWhoseAttemptsAreUsedUp() throws Exception {

        String project = project();
        UUID id = requestIn(project);
        worker.runOnce();
        deleteDatabase(project, id, "orders");

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            server.failures.add(Reason.SERVER_ERROR);
            assertThat(worker.runOnce()).isEqualTo(1);
            testClock.advance(Duration.ofMinutes(1));
        }

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("error_code")).isEqualTo("SERVER_ERROR");
        assertThat(row.get("attempt_count")).isEqualTo(MAX_ATTEMPTS);
        assertThat(server.deleted).hasSize(MAX_ATTEMPTS);

        // The objects may still exist, so the capacity stays reserved.
        assertThat(storage(id)).isEqualTo("ATTACHED");
    }

    @Test
    void shouldResumeAnInterruptedDeletionAndWaitForTheServer()
            throws Exception {

        String project = project();
        UUID id = requestIn(project);
        worker.runOnce();
        deleteDatabase(project, id, "orders");

        // An attempt that never reports, as after a crash.
        ProvisioningOperation lost = transaction.begin().orElseThrow();
        assertThat(lost.deletion()).isTrue();

        // While the server cannot be used, no attempt is spent.
        server.verifyFailure.set(Reason.SERVER_UNAVAILABLE);
        testClock.advance(Duration.ofSeconds(TIMEOUT_SECONDS));
        assertThat(worker.runOnce()).isZero();
        assertThat(row(id).get("attempt_count")).isEqualTo(1);

        server.verifyFailure.set(null);
        assertThat(worker.runOnce()).isEqualTo(1);

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("DELETED");
        assertThat(row.get("attempt_count")).isEqualTo(2);
        assertThat(transaction.succeed(lost)).isFalse();
    }

    @Test
    void shouldRefuseADeletionDuringAnAttempt() throws Exception {

        String project = project();
        UUID id = requestIn(project);
        ProvisioningOperation running = transaction.begin().orElseThrow();

        assertThat(read(deleteDatabase(project, id, "orders")
                .andExpect(status().isConflict())).get("code").asText())
                .isEqualTo("DATABASE_BUSY");
        assertThat(row(id).get("status")).isEqualTo("PROVISIONING");

        assertThat(transaction.succeed(running)).isTrue();
        deleteDatabase(project, id, "orders")
                .andExpect(status().isAccepted());
    }

    private UUID requestIn(String project) throws Exception {
        return UUID.fromString(requested(
                project,
                OPERATOR_TOKEN,
                "orders"
        ).get("databaseId").asText());
    }

    private ResultActions deleteDatabase(
            String project,
            UUID id,
            String name
    ) throws Exception {
        return send(
                MockMvcRequestBuilders.delete(databases(project) + "/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"),
                OPERATOR_TOKEN
        );
    }

    private UUID request() throws Exception {
        return UUID.fromString(requested(
                project(),
                OPERATOR_TOKEN,
                "orders"
        ).get("databaseId").asText());
    }

    /** A new project; issuing a token creates it. */
    private String project() throws Exception {
        String project = newProject();
        issueToken(project, 1);
        return project;
    }

    private String storage(UUID id) {
        return jdbc.queryForObject(
                "SELECT status FROM storage_allocations"
                        + " WHERE managed_database_id = ?",
                String.class,
                id
        );
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.queryForMap(
                "SELECT * FROM managed_databases WHERE id = ?",
                id
        );
    }

    private static Instant instant(Map<String, Object> row, String column) {
        return ((java.sql.Timestamp) row.get(column)).toInstant();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {

        @Bean
        @Primary
        FakeServer fakeManagedServer() {
            return new FakeServer();
        }

        @Bean
        @Primary
        MutableClock provisioningTestClock() {
            return new MutableClock(Instant.now());
        }
    }

    /** Fails with the queued reasons, then succeeds. */
    static final class FakeServer implements ManagedServer {

        final ConcurrentLinkedQueue<Reason> failures =
                new ConcurrentLinkedQueue<>();

        final AtomicReference<Reason> verifyFailure =
                new AtomicReference<>();

        final List<String> provisioned =
                Collections.synchronizedList(new ArrayList<>());

        final List<String> deleted =
                Collections.synchronizedList(new ArrayList<>());

        void reset() {
            failures.clear();
            verifyFailure.set(null);
            provisioned.clear();
            deleted.clear();
        }

        @Override
        public void verify() {
            Reason reason = verifyFailure.get();
            if (reason != null) {
                throw new ManagedServerException(reason);
            }
        }

        @Override
        public void provision(ManagedObjects objects) {
            provisioned.add(objects.databaseName());
            Reason reason = failures.poll();
            if (reason != null) {
                throw new ManagedServerException(reason);
            }
        }

        @Override
        public void issueCredentials(
                ManagedObjects objects,
                char[] password
        ) {
            throw new UnsupportedOperationException(
                    "The worker issues no credentials"
            );
        }

        @Override
        public void delete(ManagedObjects objects) {
            deleted.add(objects.databaseName());
            Reason reason = failures.poll();
            if (reason != null) {
                throw new ManagedServerException(reason);
            }
        }

        @Override
        public ManagedInventory inventory() {
            throw new UnsupportedOperationException(
                    "The worker does not reconcile"
            );
        }

        @Override
        public Map<String, Long> databaseSizes() {
            throw new UnsupportedOperationException(
                    "The worker does not measure"
            );
        }
    }

    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> now;

        MutableClock(Instant start) {
            this.now = new AtomicReference<>(start);
        }

        void set(Instant instant) {
            now.set(instant);
        }

        void advance(Duration duration) {
            now.updateAndGet(current -> current.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    /** Provisioning attempts counted with the given result. */
    private double attempts(String outcome, String reason) {
        return meters.get("cloudforge.provisioning.attempts")
                .tag("operation", "provision")
                .tag("outcome", outcome)
                .tag("reason", reason)
                .counter()
                .count();
    }
}
