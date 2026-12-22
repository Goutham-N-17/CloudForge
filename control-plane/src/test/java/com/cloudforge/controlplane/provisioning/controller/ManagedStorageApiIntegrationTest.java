package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseRequest;
import com.cloudforge.controlplane.provisioning.entity.ManagedDatabase;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException;
import com.cloudforge.controlplane.provisioning.repository.ManagedDatabaseRepository;
import com.cloudforge.controlplane.provisioning.server.ManagedInventory;
import com.cloudforge.controlplane.provisioning.server.ManagedObjects;
import com.cloudforge.controlplane.provisioning.server.ManagedServer;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;
import com.cloudforge.controlplane.provisioning.service.ManagedDatabaseService;
import com.cloudforge.controlplane.provisioning.service.StorageAccounting;
import com.cloudforge.controlplane.provisioning.service.StorageMeasurement;
import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reservation, release, measurement and visibility of the storage
 * of managed databases, with a pool that holds three of them.
 */
class ManagedStorageApiIntegrationTest
        extends ProvisioningApiTestSupport {

    private static final long CAPACITY = 3 * STORAGE_BYTES;

    private static final String POOL = "/api/v1/provisioning/storage";

    @Autowired
    private ManagedDatabaseService service;

    @Autowired
    private StorageAccounting storage;

    @Autowired
    private ManagedDatabaseRepository databaseRows;

    @Autowired
    private Clock clock;

    @DynamicPropertySource
    static void configureStorage(DynamicPropertyRegistry registry) {
        registry.add(
                "cloudforge.provisioning.storage.capacity-bytes",
                () -> CAPACITY
        );
    }

    // ========================================================
    // Reservation
    // ========================================================

    @Test
    void shouldReserveTheRequestedCapacityOnce() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID key = UUID.randomUUID();

        JsonNode database = read(requestDatabase(
                project, token, key, databaseBody("orders")
        ).andExpect(status().isAccepted()));
        requestDatabase(project, token, key, databaseBody("orders"))
                .andExpect(status().isOk());

        UUID id = UUID.fromString(database.get("databaseId").asText());

        JsonNode own = read(send(get(storageOf(project)), token)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));
        assertThat(own.get("project").asText()).isEqualTo(project);
        assertThat(own.get("reservedBytes").asLong())
                .isEqualTo(STORAGE_BYTES);
        assertThat(own.get("usedBytes").asLong()).isZero();
        assertThat(own.get("allocations")).hasSize(1);
        JsonNode allocation = own.get("allocations").get(0);
        assertThat(allocation.get("databaseId").asText())
                .isEqualTo(id.toString());
        assertThat(allocation.get("name").asText()).isEqualTo("orders");
        assertThat(allocation.get("status").asText())
                .isEqualTo("RESERVED");
        assertThat(allocation.get("requestedBytes").asLong())
                .isEqualTo(STORAGE_BYTES);
        assertThat(allocation.get("usedBytes").isNull()).isTrue();

        // The backend reference is the generated name, never a path.
        assertThat(jdbc.queryForObject(
                "SELECT backend_reference FROM storage_allocations"
                        + " WHERE managed_database_id = ?",
                String.class,
                id
        )).isEqualTo("cfdb_" + id.toString().replace("-", ""));

        JsonNode pool = read(send(get(POOL), OPERATOR_TOKEN)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));
        assertThat(pool.get("pool").asText()).isEqualTo("managed-postgres");
        assertThat(pool.get("backend").asText())
                .isEqualTo("MANAGED_POSTGRES");
        assertThat(pool.get("capacityBytes").asLong()).isEqualTo(CAPACITY);
        assertThat(pool.get("reservedBytes").asLong())
                .isEqualTo(STORAGE_BYTES);
        assertThat(pool.get("availableBytes").asLong())
                .isEqualTo(CAPACITY - STORAGE_BYTES);
        assertThat(pool.get("allocations").asLong()).isEqualTo(1);
        assertThat(pool.get("unmeasured").asLong()).isEqualTo(1);
        assertThat(pool.get("overReservation")).isEmpty();
    }

    @Test
    void shouldNotReserveMoreThanTheCapacity() throws Exception {

        List<String> projects = IntStream.range(0, 8)
                .mapToObj(i -> newProject())
                .toList();
        for (String project : projects) {
            projectToken(project);
        }

        List<Object> results = runConcurrently(
                projects.stream()
                        .<Callable<Object>>map(project -> () ->
                                service.request(
                                        new ManagedDatabaseRequest(
                                                UUID.randomUUID(),
                                                project,
                                                "orders",
                                                STORAGE_BYTES
                                        )
                                ))
                        .toList()
        );

        assertThat(results.stream()
                .filter(ProvisioningException.class::isInstance)
                .map(ProvisioningException.class::cast)
                .map(ProvisioningException::getReason))
                .hasSize(5)
                .containsOnly(ProvisioningException.Reason
                        .STORAGE_CAPACITY_EXHAUSTED);
        assertThat(reserved()).isEqualTo(CAPACITY);

        // A refused request leaves no database behind.
        assertThat(projects.stream().mapToLong(this::databaseRows).sum())
                .isEqualTo(3);

        String project = newProject();
        String token = projectToken(project);
        JsonNode refused = read(requestDatabase(
                project, token, UUID.randomUUID(), databaseBody("orders")
        ).andExpect(status().isConflict()));
        assertThat(refused.get("code").asText())
                .isEqualTo("STORAGE_CAPACITY_EXHAUSTED");
        assertThat(databaseRows(project)).isZero();

        JsonNode pool = read(send(get(POOL), OPERATOR_TOKEN)
                .andExpect(status().isOk()));
        assertThat(pool.get("availableBytes").asLong()).isZero();
        assertThat(pool.get("allocations").asLong()).isEqualTo(3);
    }

    // ========================================================
    // Release
    // ========================================================

    @Test
    void shouldReleaseOnlyADeletedDatabaseAndOnlyOnce() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID id = UUID.fromString(requested(project, token, "orders")
                .get("databaseId").asText());
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        // Storage of a database that is not deleted may be in use.
        assertThatThrownBy(() -> transaction.executeWithoutResult(
                status -> storage.release(database(id), now)
        )).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> transaction.executeWithoutResult(
                status -> storage.attach(database(id), now)
        )).isInstanceOf(IllegalStateException.class);
        assertThat(allocationStatus(id)).isEqualTo("RESERVED");

        jdbc.update("""
                UPDATE managed_databases
                SET status = 'DELETED', next_attempt_at = NULL,
                    deleted_at = updated_at
                WHERE id = ?
                """, id);

        Boolean first = transaction.execute(
                status -> storage.release(database(id), now)
        );
        Boolean repeated = transaction.execute(
                status -> storage.release(database(id), now)
        );
        assertThat(first).isTrue();
        assertThat(repeated).isFalse();
        assertThat(allocationStatus(id)).isEqualTo("RELEASED");
        assertThat(reserved()).isZero();
        JsonNode pool = read(send(get(POOL), OPERATOR_TOKEN)
                .andExpect(status().isOk()));
        assertThat(pool.get("reservedBytes").asLong()).isZero();
        assertThat(pool.get("availableBytes").asLong()).isEqualTo(CAPACITY);
        assertThat(pool.get("allocations").asLong()).isZero();
        assertThat(read(send(get(storageOf(project)), token)
                .andExpect(status().isOk()))
                .get("allocations")).isEmpty();

        // A released allocation is not measured any more.
        SizeServer server = new SizeServer();
        server.sizes.put(name(id), 1L);
        assertThat(new StorageMeasurement(server, storage, clock)
                .measureOnce()).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT used_bytes FROM storage_allocations"
                        + " WHERE managed_database_id = ?",
                Long.class,
                id
        )).isNull();

        // The name and the capacity can be used again, three times.
        for (String name : List.of("orders", "events", "audit")) {
            requested(project, token, name);
        }
        assertThat(reserved()).isEqualTo(CAPACITY);
        assertThat(read(send(get(storageOf(project)), token)
                .andExpect(status().isOk()))
                .get("allocations")).hasSize(3);
    }

    // ========================================================
    // Measurement
    // ========================================================

    @Test
    void shouldReportMeasuredSizesWithoutEnforcingThem() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID large = UUID.fromString(requested(project, token, "large")
                .get("databaseId").asText());
        UUID small = UUID.fromString(requested(project, token, "small")
                .get("databaseId").asText());

        SizeServer server = new SizeServer();
        StorageMeasurement measurement =
                new StorageMeasurement(server, storage, clock);

        server.sizes.put(name(large), STORAGE_BYTES + 1);
        server.sizes.put(name(small), 8L * 1024 * 1024);
        server.sizes.put(name(UUID.randomUUID()), 5L);

        assertThat(measurement.measureOnce()).isEqualTo(2);

        JsonNode own = read(send(get(storageOf(project)), token)
                .andExpect(status().isOk()));
        assertThat(own.get("reservedBytes").asLong())
                .isEqualTo(2 * STORAGE_BYTES);
        assertThat(own.get("usedBytes").asLong())
                .isEqualTo(STORAGE_BYTES + 1 + 8L * 1024 * 1024);
        assertThat(own.get("allocations").get(0).get("usedBytes").asLong())
                .isEqualTo(STORAGE_BYTES + 1);
        String measuredAt = own.get("allocations").get(0)
                .get("measuredAt").asText();
        assertThat(measuredAt).isNotEmpty();

        JsonNode pool = read(send(get(POOL), OPERATOR_TOKEN)
                .andExpect(status().isOk()));
        assertThat(pool.get("reservedBytes").asLong())
                .isEqualTo(2 * STORAGE_BYTES);
        assertThat(pool.get("unmeasured").asLong()).isZero();
        assertThat(pool.get("overReservation")).hasSize(1);
        JsonNode over = pool.get("overReservation").get(0);
        assertThat(over.get("databaseId").asText())
                .isEqualTo(large.toString());
        assertThat(over.get("project").asText()).isEqualTo(project);
        assertThat(over.get("name").asText()).isEqualTo("large");
        assertThat(over.get("usedBytes").asLong())
                .isEqualTo(STORAGE_BYTES + 1);

        // Nothing is enforced: the database is still requested and
        // a further request is still accepted.
        assertThat(databaseStatus(large)).isEqualTo("REQUESTED");
        requested(project, token, "third");

        // An outage keeps the last measurement.
        server.failure.set(ManagedServerException.Reason.SERVER_UNAVAILABLE);
        assertThat(measurement.measureOnce()).isEqualTo(-1);
        assertThat(read(send(get(storageOf(project)), token)
                .andExpect(status().isOk()))
                .get("allocations").get(0).get("measuredAt").asText())
                .isEqualTo(measuredAt);
    }

    // ========================================================
    // Access
    // ========================================================

    @Test
    void shouldShowStorageOnlyToTheProjectAndTheOperator()
            throws Exception {

        String project = newProject();
        String token = projectToken(project);
        requested(project, token, "orders");

        String other = newProject();
        String otherToken = projectToken(other);

        send(get(storageOf(project)), otherToken)
                .andExpect(status().isForbidden());
        send(get(storageOf(project)), null)
                .andExpect(status().isUnauthorized());
        assertThat(read(send(get(storageOf(other)), otherToken)
                .andExpect(status().isOk()))
                .get("allocations")).isEmpty();
        assertThat(read(send(get(storageOf(project)), OPERATOR_TOKEN)
                .andExpect(status().isOk()))
                .get("allocations")).hasSize(1);
        assertThat(read(send(get(storageOf("test-" + UUID.randomUUID())),
                OPERATOR_TOKEN)
                .andExpect(status().isNotFound()))
                .get("code").asText()).isEqualTo("RESOURCE_NOT_FOUND");

        send(get(POOL), token).andExpect(status().isUnauthorized());
        send(get(POOL), null).andExpect(status().isUnauthorized());
    }

    // ========================================================
    // Helpers
    // ========================================================

    private static String storageOf(String project) {
        return "/api/v1/projects/" + project + "/storage";
    }

    private static String name(UUID id) {
        return "cfdb_" + id.toString().replace("-", "");
    }

    private ManagedDatabase database(UUID id) {
        return databaseRows.findById(id).orElseThrow();
    }

    private long reserved() {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(requested_bytes), 0)
                FROM storage_allocations
                WHERE status <> 'RELEASED'
                """, Long.class);
    }

    private String allocationStatus(UUID id) {
        return jdbc.queryForObject(
                "SELECT status FROM storage_allocations"
                        + " WHERE managed_database_id = ?",
                String.class,
                id
        );
    }

    private String databaseStatus(UUID id) {
        return jdbc.queryForObject(
                "SELECT status FROM managed_databases WHERE id = ?",
                String.class,
                id
        );
    }

    /** Answers only measurements. */
    private static final class SizeServer implements ManagedServer {

        final Map<String, Long> sizes = new HashMap<>();

        final AtomicReference<ManagedServerException.Reason> failure =
                new AtomicReference<>();

        @Override
        public Map<String, Long> databaseSizes() {
            ManagedServerException.Reason reason = failure.get();
            if (reason != null) {
                throw new ManagedServerException(reason);
            }
            return Map.copyOf(sizes);
        }

        @Override
        public void verify() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void provision(ManagedObjects objects) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void issueCredentials(
                ManagedObjects objects,
                char[] password
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(ManagedObjects objects) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ManagedInventory inventory() {
            throw new UnsupportedOperationException();
        }
    }
}
