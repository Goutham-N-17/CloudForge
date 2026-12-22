package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.deployment.entity.Project;
import com.cloudforge.controlplane.deployment.repository.ProjectRepository;
import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseCredentialsResponse;
import com.cloudforge.controlplane.provisioning.entity.ManagedDatabase;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException.Reason;
import com.cloudforge.controlplane.provisioning.repository.ManagedDatabaseRepository;
import com.cloudforge.controlplane.provisioning.server.ManagedObjects;
import com.cloudforge.controlplane.provisioning.server.ManagedServer;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;
import com.cloudforge.controlplane.security.SecretGenerator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Issues the login of a ready managed database.
 *
 * A password of 32 random bytes is generated, set on the managed
 * server and returned once. It is never stored or logged; only the
 * time is kept. Asking again sets a new password and ends the
 * sessions of the old one: that rotates a password and recovers an
 * answer that was lost.
 *
 * The platform database is not locked while the managed server
 * works. Two issues for one database at the same time are kept
 * apart by the lock of the managed server: the second is refused
 * and can be repeated.
 */
@Service
public class ManagedDatabaseCredentialService {

    private static final Logger log =
            LoggerFactory.getLogger(ManagedDatabaseCredentialService.class);

    private final ProvisioningProperties properties;

    private final ProjectRepository projects;

    private final ManagedDatabaseRepository databases;

    private final ManagedServer server;

    private final SecretGenerator secrets;

    private final TransactionTemplate transactions;

    private final Clock clock;

    public ManagedDatabaseCredentialService(
            ProvisioningProperties properties,
            ProjectRepository projects,
            ManagedDatabaseRepository databases,
            ManagedServer server,
            SecretGenerator secrets,
            TransactionTemplate transactions,
            Clock clock
    ) {
        this.properties = properties;
        this.projects = projects;
        this.databases = databases;
        this.server = server;
        this.secrets = secrets;
        this.transactions = transactions;
        this.clock = clock;
    }

    /**
     * Sets a new password and returns it with the login.
     *
     * @throws ProvisioningException if the database is not ready or
     *         the managed server did not set the password; the
     *         earlier password may then have stopped working
     */
    public ManagedDatabaseCredentialsResponse issue(
            String projectName,
            UUID databaseId
    ) {
        if (!properties.enabled()) {
            throw rejected(Reason.PROVISIONING_DISABLED);
        }

        ManagedObjects objects = transactions.execute(status -> {
            ManagedDatabase database = find(projectName, databaseId);
            requireReady(database);
            return new ManagedObjects(
                    database.getId(),
                    database.getDatabaseName(),
                    database.getRoleName()
            );
        });

        String password = secrets.generateSecret();

        try {
            server.issueCredentials(objects, password.toCharArray());
        } catch (ManagedServerException exception) {
            // The message holds a reason and a SQL state, never a
            // password or a statement.
            log.warn(
                    "Credentials of managed database {} were not issued: {}",
                    objects.id(),
                    exception.getMessage()
            );
            throw rejected(reasonOf(exception.getReason()));
        }

        Instant issuedAt = transactions.execute(status -> {
            ManagedDatabase database = databases
                    .findByIdForUpdate(objects.id())
                    .orElseThrow(() -> rejected(
                            Reason.DATABASE_NOT_FOUND
                    ));

            // A deletion may have started meanwhile.
            requireReady(database);

            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            Instant time = now.isBefore(database.getUpdatedAt())
                    ? database.getUpdatedAt()
                    : now;

            database.recordCredentials(time);
            return time;
        });

        log.info(
                "Credentials of managed database {} were issued",
                objects.id()
        );

        ProvisioningProperties.Server address = properties.server();

        return new ManagedDatabaseCredentialsResponse(
                objects.id(),
                address.host(),
                address.port(),
                objects.databaseName(),
                objects.roleName(),
                password,
                issuedAt
        );
    }

    private ManagedDatabase find(String projectName, UUID databaseId) {

        Project project = projects.findByName(projectName)
                .orElseThrow(() -> rejected(Reason.PROJECT_NOT_FOUND));

        return databases
                .findByIdAndProject_Id(databaseId, project.getId())
                .orElseThrow(() -> rejected(Reason.DATABASE_NOT_FOUND));
    }

    private static void requireReady(ManagedDatabase database) {
        if (database.getStatus() != ManagedDatabaseStatus.READY) {
            throw rejected(Reason.DATABASE_NOT_READY);
        }
    }

    static Reason reasonOf(ManagedServerException.Reason reason) {
        return switch (reason) {
            case SERVER_UNAVAILABLE,
                    PLATFORM_SERVER,
                    ROLE_NOT_RESTRICTED -> Reason.MANAGED_SERVER_UNAVAILABLE;
            case OPERATION_BUSY -> Reason.DATABASE_BUSY;
            case SERVER_ERROR,
                    UNEXPECTED_OBJECT,
                    OBJECT_MISSING -> Reason.MANAGED_SERVER_ERROR;
        };
    }

    private static ProvisioningException rejected(Reason reason) {
        return new ProvisioningException(reason);
    }
}
