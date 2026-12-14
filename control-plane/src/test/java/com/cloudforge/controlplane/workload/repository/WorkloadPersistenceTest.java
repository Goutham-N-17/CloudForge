package com.cloudforge.controlplane.workload.repository;

import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.deployment.entity.Application;
import com.cloudforge.controlplane.deployment.entity.Deployment;
import com.cloudforge.controlplane.deployment.entity.Project;
import com.cloudforge.controlplane.deployment.entity.Release;
import com.cloudforge.controlplane.deployment.repository.ApplicationRepository;
import com.cloudforge.controlplane.deployment.repository.DeploymentRepository;
import com.cloudforge.controlplane.deployment.repository.ProjectRepository;
import com.cloudforge.controlplane.deployment.repository.ReleaseRepository;
import com.cloudforge.controlplane.workload.domain.DesiredWorkloadState;
import com.cloudforge.controlplane.workload.domain.ReservationStatus;
import com.cloudforge.controlplane.workload.domain.WorkloadEventSource;
import com.cloudforge.controlplane.workload.entity.ResourceReservation;
import com.cloudforge.controlplane.workload.entity.Workload;
import com.cloudforge.controlplane.workload.entity.WorkloadEvent;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Mapping and database rules of the V4 schema. Every test runs
 * in a transaction that is rolled back.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class WorkloadPersistenceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-14T10:00:00.123456Z");

    private static final ResourceLimits LIMITS =
            new ResourceLimits(250, 64);

    private static final String FINGERPRINT = "a".repeat(64);

    private static final String RUNTIME_ID = "b".repeat(64);

    @Autowired
    private ProjectRepository projects;

    @Autowired
    private ApplicationRepository applications;

    @Autowired
    private ReleaseRepository releases;

    @Autowired
    private DeploymentRepository deployments;

    @Autowired
    private WorkloadRepository workloads;

    @Autowired
    private ResourceReservationRepository reservations;

    @Autowired
    private WorkloadEventRepository events;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID nodeId;

    private UUID otherNodeId;

    private Project project;

    private Application application;

    private Release release;

    private Deployment deployment;

    private Workload workload;

    private ResourceReservation reservation;

    @BeforeEach
    void persistWorkload() {

        nodeId = insertNode();
        otherNodeId = insertNode();

        project = new Project(
                "project-" + UUID.randomUUID(),
                NOW
        );
        application = new Application(project, "web", NOW);
        release = new Release(
                application,
                1,
                new ImageReference("nginx:alpine"),
                LIMITS,
                new PortMapping(18080, 80),
                NOW
        );
        deployment = new Deployment(
                release,
                UUID.randomUUID(),
                FINGERPRINT,
                NOW
        );
        workload = new Workload(deployment, nodeId, NOW);
        reservation = new ResourceReservation(
                workload.getId(),
                nodeId,
                LIMITS,
                18080,
                NOW
        );

        for (Object entity : List.of(
                project,
                application,
                release,
                deployment,
                workload,
                reservation
        )) {
            entityManager.persist(entity);
        }

        entityManager.flush();
        entityManager.clear();
    }

    // ========================================================
    // A. Entity mapping
    // ========================================================

    @Test
    void shouldLoadCompleteDeployment() {

        Deployment loaded = deployments
                .findByIdempotencyKey(deployment.getIdempotencyKey())
                .orElseThrow();

        Release loadedRelease = loaded.getRelease();

        assertThat(loaded.getId()).isEqualTo(deployment.getId());
        assertThat(loaded.getRequestFingerprint())
                .isEqualTo(FINGERPRINT);
        assertThat(loadedRelease.getReleaseNumber()).isEqualTo(1);
        assertThat(loadedRelease.getImage())
                .isEqualTo("nginx:alpine");
        assertThat(loadedRelease.getCpuMillicores())
                .isEqualTo(250);
        assertThat(loadedRelease.getMemoryMib()).isEqualTo(64);
        assertThat(loadedRelease.getHostPort()).isEqualTo(18080);
        assertThat(loadedRelease.getContainerPort()).isEqualTo(80);
        assertThat(loadedRelease.getApplication().getName())
                .isEqualTo("web");
        assertThat(
                loadedRelease.getApplication()
                        .getProject()
                        .getName()
        ).isEqualTo(project.getName());
    }

    @Test
    void shouldLoadNewWorkloadWithoutObservation() {

        Workload loaded = workloads
                .findByDeployment_Id(deployment.getId())
                .orElseThrow();

        assertThat(loaded.getNodeId()).isEqualTo(nodeId);
        assertThat(loaded.getGeneration()).isEqualTo(1L);
        assertThat(loaded.getDesiredState())
                .isEqualTo(DesiredWorkloadState.RUNNING);
        assertThat(loaded.getObservedState()).isNull();
        assertThat(loaded.getObservedSequence()).isNull();
        assertThat(loaded.getCreatedAt()).isEqualTo(NOW);
        assertThat(workloads.findAllByNodeIdOrderById(nodeId))
                .containsExactly(loaded);
        assertThat(workloads.findAllByNodeIdOrderById(otherNodeId))
                .isEmpty();
    }

    @Test
    void shouldFindNamedResourcesAndLatestRelease() {

        Project loadedProject = projects
                .findByName(project.getName())
                .orElseThrow();

        Application loadedApplication = applications
                .findByProject_IdAndName(
                        loadedProject.getId(),
                        "web"
                )
                .orElseThrow();

        entityManager.persist(new Release(
                loadedApplication,
                2,
                new ImageReference("nginx:1.27"),
                LIMITS,
                null,
                NOW
        ));

        Release latest = releases
                .findFirstByApplication_IdOrderByReleaseNumberDesc(
                        loadedApplication.getId()
                )
                .orElseThrow();

        assertThat(latest.getReleaseNumber()).isEqualTo(2);
        assertThat(latest.getHostPort()).isNull();
        assertThat(applications.findByProject_IdAndName(
                loadedProject.getId(),
                "other"
        )).isEmpty();
    }

    @Test
    void shouldRecordObservationAsEvent() {

        assertThatThrownBy(() -> new WorkloadEvent(
                workload,
                WorkloadEventSource.STATUS_REPORT
        )).isInstanceOf(IllegalArgumentException.class);

        jdbcTemplate.update(
                """
                UPDATE workloads
                SET observed_state = 'EXITED',
                    runtime_id = ?,
                    exit_code = 137,
                    observed_epoch = 2,
                    observed_sequence = 41,
                    observed_at = created_at
                WHERE id = ?
                """,
                RUNTIME_ID,
                workload.getId()
        );

        Workload observed = workloads
                .findByIdForUpdate(workload.getId())
                .orElseThrow();

        events.saveAndFlush(new WorkloadEvent(
                observed,
                WorkloadEventSource.STATUS_REPORT
        ));
        events.saveAndFlush(new WorkloadEvent(
                observed,
                WorkloadEventSource.INVENTORY
        ));
        entityManager.clear();

        List<WorkloadEvent> recorded =
                events.findByWorkloadIdOrderByIdDesc(
                        workload.getId(),
                        PageRequest.of(0, 10)
                );

        assertThat(recorded)
                .extracting(WorkloadEvent::getSource)
                .containsExactly(
                        WorkloadEventSource.INVENTORY,
                        WorkloadEventSource.STATUS_REPORT
                );
        assertThat(recorded).allSatisfy(event -> {
            assertThat(event.getObservedState())
                    .isEqualTo(WorkloadState.EXITED);
            assertThat(event.getRuntimeId()).isEqualTo(RUNTIME_ID);
            assertThat(event.getExitCode()).isEqualTo(137);
            assertThat(event.getRegistrationEpoch()).isEqualTo(2);
            assertThat(event.getReportSequence()).isEqualTo(41);
            assertThat(event.getRecordedAt()).isEqualTo(NOW);
        });
    }

    // ========================================================
    // B. Reservation lifecycle
    // ========================================================

    @Test
    void shouldAllowNewReservationAfterRelease() {

        ResourceReservation active = reservations
                .findByWorkloadIdAndStatus(
                        workload.getId(),
                        ReservationStatus.ACTIVE
                )
                .orElseThrow();

        assertThat(active.release(NOW.plusSeconds(60))).isTrue();
        assertThat(active.release(NOW.plusSeconds(90))).isFalse();
        entityManager.flush();

        // The same workload and port can be reserved again.
        ResourceReservation next = new ResourceReservation(
                workload.getId(),
                nodeId,
                LIMITS,
                18080,
                NOW.plusSeconds(120)
        );
        entityManager.persist(next);
        entityManager.flush();
        entityManager.clear();

        assertThat(reservations.findAllByNodeIdAndStatus(
                nodeId,
                ReservationStatus.ACTIVE
        )).extracting(ResourceReservation::getId)
                .containsExactly(next.getId());

        assertThat(reservations.findAllByNodeIdAndStatus(
                nodeId,
                ReservationStatus.RELEASED
        )).extracting(ResourceReservation::getReleasedAt)
                .containsExactly(NOW.plusSeconds(60));
    }

    @Test
    void shouldAllowSamePortOnAnotherNode() {

        Deployment other = new Deployment(
                entityManager.getReference(
                        Release.class,
                        release.getId()
                ),
                UUID.randomUUID(),
                FINGERPRINT,
                NOW
        );
        Workload otherWorkload =
                new Workload(other, otherNodeId, NOW);

        entityManager.persist(other);
        entityManager.persist(otherWorkload);
        entityManager.persist(new ResourceReservation(
                otherWorkload.getId(),
                otherNodeId,
                LIMITS,
                18080,
                NOW
        ));
        entityManager.flush();

        assertThat(reservations.findAllByNodeIdAndStatus(
                otherNodeId,
                ReservationStatus.ACTIVE
        )).hasSize(1);
    }

    // ========================================================
    // C. Rules enforced by the database
    // ========================================================

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidChanges")
    void shouldRejectInvalidChange(
            String constraint,
            String statement
    ) {
        assertThatThrownBy(() -> jdbcTemplate.update(
                statement
                        .replace(":project", quote(project.getId()))
                        .replace(
                                ":application",
                                quote(application.getId())
                        )
                        .replace(":release", quote(release.getId()))
                        .replace(
                                ":deployment",
                                quote(deployment.getId())
                        )
                        .replace(":workload", quote(workload.getId()))
                        .replace(":otherNode", quote(otherNodeId))
                        .replace(":node", quote(nodeId))
                        .replace(":hash", "'" + FINGERPRINT + "'")
                        .replace(":runtimeId", "'" + RUNTIME_ID + "'")
        ))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("\"" + constraint + "\"");
    }

    static Stream<Arguments> invalidChanges() {

        String newReservation = """
                INSERT INTO resource_reservations (
                    id, workload_id, node_id, cpu_millicores,
                    memory_mib, host_port, reserved_at
                )
                VALUES (
                    gen_random_uuid(), :workload, %s, 1, 1, %s,
                    NOW()
                )
                """;

        String newCommand = """
                INSERT INTO commands (
                    id, node_id, command_type, payload,
                    idempotency_key, initial_available_at,
                    available_at, expires_at, created_at,
                    updated_at, workload_id
                )
                VALUES (
                    gen_random_uuid(), %s, '%s', '{}',
                    gen_random_uuid(), NOW(), NOW(),
                    NOW() + INTERVAL '5 minutes', NOW(), NOW(), %s
                )
                """;

        String newRelease = """
                INSERT INTO releases (
                    id, application_id, release_number, image,
                    cpu_millicores, memory_mib, host_port,
                    container_port, created_at
                )
                VALUES (
                    gen_random_uuid(), :application, %s, %s, %s,
                    %s, NOW()
                )
                """;

        String observe = """
                UPDATE workloads
                SET observed_state = '%s',
                    runtime_id = %s,
                    exit_code = %s,
                    observed_epoch = 1,
                    observed_sequence = 1,
                    observed_at = created_at
                WHERE id = :workload
                """;

        return Stream.of(

                // Names and ownership
                arguments(
                        "ck_projects_name",
                        "UPDATE projects SET name = 'Not_Valid'"
                                + " WHERE id = :project"
                ),
                arguments(
                        "uq_applications_project_name",
                        "INSERT INTO applications VALUES ("
                                + "gen_random_uuid(), :project,"
                                + " 'web', NOW())"
                ),
                arguments(
                        "uq_workloads_deployment",
                        "INSERT INTO workloads (id, deployment_id,"
                                + " node_id, desired_state,"
                                + " created_at, updated_at)"
                                + " VALUES (gen_random_uuid(),"
                                + " :deployment, :node, 'RUNNING',"
                                + " NOW(), NOW())"
                ),
                arguments(
                        "fk_deployments_release",
                        "DELETE FROM releases WHERE id = :release"
                ),

                // Container specification
                arguments(
                        "uq_releases_application_number",
                        newRelease.formatted(
                                "1", "'nginx:1'", "1, 1",
                                "NULL, NULL"
                        )
                ),
                arguments(
                        "ck_releases_image",
                        newRelease.formatted(
                                "2", "'--privileged'", "1, 1",
                                "NULL, NULL"
                        )
                ),
                arguments(
                        "ck_releases_resources",
                        newRelease.formatted(
                                "2", "'nginx:1'", "0, 1",
                                "NULL, NULL"
                        )
                ),
                arguments(
                        "ck_releases_port",
                        newRelease.formatted(
                                "2", "'nginx:1'", "1, 1",
                                "18080, NULL"
                        )
                ),

                // Observations
                arguments(
                        "ck_workloads_observation",
                        "UPDATE workloads"
                                + " SET observed_state = 'ABSENT'"
                                + " WHERE id = :workload"
                ),
                arguments(
                        "ck_workloads_runtime_id",
                        observe.formatted("RUNNING", "NULL", "NULL")
                ),
                arguments(
                        "ck_workloads_exit_code",
                        observe.formatted(
                                "EXITED", ":runtimeId", "NULL"
                        )
                ),

                // Reservations
                arguments(
                        "uq_resource_reservations_active_workload",
                        newReservation.formatted(":node", "NULL")
                ),
                arguments(
                        "fk_resource_reservations_workload",
                        "UPDATE resource_reservations"
                                + " SET node_id = :otherNode"
                                + " WHERE workload_id = :workload"
                ),
                arguments(
                        "ck_resource_reservations_release",
                        "UPDATE resource_reservations"
                                + " SET status = 'RELEASED'"
                                + " WHERE workload_id = :workload"
                ),

                // Commands
                arguments(
                        "ck_commands_type",
                        newCommand.formatted(
                                ":node", "SHELL", ":workload"
                        )
                ),
                arguments(
                        "ck_commands_workload",
                        newCommand.formatted(
                                ":node", "WORKLOAD_START", "NULL"
                        )
                ),
                arguments(
                        "ck_commands_workload",
                        newCommand.formatted(
                                ":node", "NO_OP", ":workload"
                        )
                ),
                arguments(
                        "fk_commands_workload",
                        newCommand.formatted(
                                ":otherNode",
                                "WORKLOAD_START",
                                ":workload"
                        )
                )
        );
    }

    @Test
    void shouldRejectSamePortTwiceOnOneNode() {

        Deployment other = new Deployment(
                entityManager.getReference(
                        Release.class,
                        release.getId()
                ),
                UUID.randomUUID(),
                FINGERPRINT,
                NOW
        );
        Workload otherWorkload = new Workload(other, nodeId, NOW);

        entityManager.persist(other);
        entityManager.persist(otherWorkload);
        entityManager.flush();

        assertThatThrownBy(() -> reservations.saveAndFlush(
                new ResourceReservation(
                        otherWorkload.getId(),
                        nodeId,
                        LIMITS,
                        18080,
                        NOW
                )
        ))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(
                        "uq_resource_reservations_active_port"
                );
    }

    @Test
    void shouldAllowOnlyOneUnfinishedCommandPerWorkload() {

        insertStartCommand("PENDING");

        assertThatThrownBy(() -> insertStartCommand("PENDING"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_commands_active_workload");
    }

    // ========================================================
    // D. Transaction rollback
    // ========================================================

    @Test
    void shouldLeaveNothingBehindAfterRollback() {

        assertThat(countRows("workloads", workload.getId()))
                .isEqualTo(1);

        TestTransaction.flagForRollback();
        TestTransaction.end();

        assertThat(countRows("projects", project.getId())).isZero();
        assertThat(countRows("deployments", deployment.getId()))
                .isZero();
        assertThat(countRows("workloads", workload.getId()))
                .isZero();
        assertThat(countRows(
                "resource_reservations",
                reservation.getId()
        )).isZero();
    }

    // ========================================================
    // E. Helpers
    // ========================================================

    private UUID insertNode() {

        UUID id = UUID.randomUUID();

        jdbcTemplate.update(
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
                    status_changed_at,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, 'test-host', 'Linux', 'x86_64',
                    '0.1.0-SNAPSHOT', 4000, 8192,
                    NOW(), NOW(), NOW()
                )
                """,
                id,
                "test-node-" + id
        );

        return id;
    }

    private void insertStartCommand(String status) {
        jdbcTemplate.update(
                """
                INSERT INTO commands (
                    id,
                    node_id,
                    workload_id,
                    command_type,
                    payload,
                    idempotency_key,
                    status,
                    initial_available_at,
                    available_at,
                    expires_at,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?, 'WORKLOAD_START', '{}', ?, ?,
                    NOW(), NOW(), NOW() + INTERVAL '5 minutes',
                    NOW(), NOW()
                )
                """,
                UUID.randomUUID(),
                nodeId,
                workload.getId(),
                UUID.randomUUID(),
                status
        );
    }

    private long countRows(String table, UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE id = ?",
                Long.class,
                id
        );
    }

    private static String quote(UUID value) {
        return "'" + value + "'";
    }
}
