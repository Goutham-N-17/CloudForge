package com.cloudforge.controlplane.deployment.service;

import com.cloudforge.controlplane.deployment.dto.DeploymentRequest;
import com.cloudforge.controlplane.deployment.dto.DeploymentResult;
import com.cloudforge.controlplane.deployment.entity.Application;
import com.cloudforge.controlplane.deployment.entity.Deployment;
import com.cloudforge.controlplane.deployment.entity.Project;
import com.cloudforge.controlplane.deployment.entity.Release;
import com.cloudforge.controlplane.deployment.exception.IdempotencyConflictException;
import com.cloudforge.controlplane.deployment.repository.ApplicationRepository;
import com.cloudforge.controlplane.deployment.repository.DeploymentRepository;
import com.cloudforge.controlplane.deployment.repository.ProjectRepository;
import com.cloudforge.controlplane.deployment.repository.ReleaseRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.service.NodeHealthPolicy;
import com.cloudforge.controlplane.workload.entity.Workload;
import com.cloudforge.controlplane.workload.exception.PlacementException;
import com.cloudforge.controlplane.workload.repository.WorkloadRepository;
import com.cloudforge.controlplane.workload.service.ResourceReservationService;
import com.cloudforge.controlplane.workload.service.WorkloadCommandFactory;

import jakarta.persistence.EntityManager;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * Creates a deployment on one specific node.
 *
 * The release, deployment, workload, reservation and start
 * command are committed together or not at all.
 *
 * Locks are taken in the order application, node.
 */
@Service
public class DeploymentTransaction {

    private final ProjectRepository projects;

    private final ApplicationRepository applications;

    private final ReleaseRepository releases;

    private final DeploymentRepository deployments;

    private final WorkloadRepository workloads;

    private final NodeRepository nodes;

    private final NodeHealthPolicy nodeHealthPolicy;

    private final ResourceReservationService reservations;

    private final WorkloadCommandFactory commands;

    private final EntityManager entityManager;

    private final Clock clock;

    public DeploymentTransaction(
            ProjectRepository projects,
            ApplicationRepository applications,
            ReleaseRepository releases,
            DeploymentRepository deployments,
            WorkloadRepository workloads,
            NodeRepository nodes,
            NodeHealthPolicy nodeHealthPolicy,
            ResourceReservationService reservations,
            WorkloadCommandFactory commands,
            EntityManager entityManager,
            Clock clock
    ) {
        this.projects = projects;
        this.applications = applications;
        this.releases = releases;
        this.deployments = deployments;
        this.workloads = workloads;
        this.nodes = nodes;
        this.nodeHealthPolicy = nodeHealthPolicy;
        this.reservations = reservations;
        this.commands = commands;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /**
     * Creates the deployment, or returns the one that was
     * already created for the same idempotency key.
     *
     * @throws PlacementException if the node is not eligible or
     *         the request does not fit. Nothing is stored then.
     * @throws IdempotencyConflictException if the key belongs to
     *         a different request
     */
    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED
    )
    public DeploymentResult deploy(
            UUID nodeId,
            DeploymentRequest request
    ) {
        Application application = lockApplication(request);

        Optional<DeploymentResult> existing = findExisting(request);

        if (existing.isPresent()) {
            return existing.get();
        }

        Node node = nodes.findByIdForUpdate(nodeId)
                .orElseThrow(DeploymentTransaction::notEligible);

        // Read after waiting for the locks, so it is not earlier
        // than a node change committed in the meantime.
        Instant now = currentTime();

        if (!nodeHealthPolicy.isSchedulingEligible(node, now)) {
            throw notEligible();
        }

        Release release = new Release(
                application,
                nextReleaseNumber(application),
                request.image(),
                request.limits(),
                request.port(),
                now
        );

        Deployment deployment = new Deployment(
                release,
                request.idempotencyKey(),
                request.fingerprint(),
                now
        );

        Workload workload = new Workload(deployment, nodeId, now);

        entityManager.persist(release);
        entityManager.persist(deployment);
        entityManager.persist(workload);

        reservations.reserve(
                node,
                workload.getId(),
                request.limits(),
                release.getHostPort(),
                now
        );

        entityManager.persist(commands.start(
                workload,
                release,
                request.idempotencyKey(),
                now
        ));

        // The repository reports violated constraints as Spring
        // exceptions, unlike the entity manager.
        deployments.flush();

        return new DeploymentResult(
                deployment.getId(),
                workload.getId(),
                nodeId,
                true
        );
    }

    /**
     * Returns the deployment stored for an idempotency key.
     */
    @Transactional(
            propagation = Propagation.REQUIRED,
            readOnly = true
    )
    public Optional<DeploymentResult> findExisting(
            DeploymentRequest request
    ) {
        return deployments
                .findByIdempotencyKey(request.idempotencyKey())
                .map(deployment -> {

                    if (!deployment.getRequestFingerprint()
                            .equals(request.fingerprint())) {
                        throw new IdempotencyConflictException();
                    }

                    Workload workload = workloads
                            .findByDeployment_Id(deployment.getId())
                            .orElseThrow();

                    return new DeploymentResult(
                            deployment.getId(),
                            workload.getId(),
                            workload.getNodeId(),
                            false
                    );
                });
    }

    /**
     * Creates a missing project and application and locks the
     * application, which orders its release numbers.
     *
     * A competing insert of the same name waits for the first
     * one to commit and then uses its row.
     */
    private Application lockApplication(
            DeploymentRequest request
    ) {
        Instant now = currentTime();

        projects.insertIfAbsent(
                UUID.randomUUID(),
                request.projectName(),
                now
        );

        Project project = projects
                .findByName(request.projectName())
                .orElseThrow();

        applications.insertIfAbsent(
                UUID.randomUUID(),
                project.getId(),
                request.applicationName(),
                now
        );

        return applications
                .findByNameForUpdate(
                        project.getId(),
                        request.applicationName()
                )
                .orElseThrow();
    }

    private int nextReleaseNumber(Application application) {
        return releases
                .findFirstByApplication_IdOrderByReleaseNumberDesc(
                        application.getId()
                )
                .map(latest -> latest.getReleaseNumber() + 1)
                .orElse(1);
    }

    private Instant currentTime() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static PlacementException notEligible() {
        return new PlacementException(
                PlacementException.Reason.NODE_NOT_ELIGIBLE
        );
    }
}
