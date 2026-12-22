package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.deployment.repository.ProjectRepository;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException;
import com.cloudforge.controlplane.provisioning.repository.ManagedDatabaseRepository;
import com.cloudforge.controlplane.provisioning.server.ManagedServer;
import com.cloudforge.controlplane.security.SecretGenerator;

import org.junit.jupiter.api.Test;

import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class ManagedDatabaseCredentialServiceTest {

    @Test
    void shouldRefuseWhileProvisioningIsDisabled() {

        ProjectRepository projects = mock(ProjectRepository.class);
        ManagedDatabaseRepository databases =
                mock(ManagedDatabaseRepository.class);
        ManagedServer server = mock(ManagedServer.class);
        TransactionTemplate transactions = mock(TransactionTemplate.class);

        ManagedDatabaseCredentialService service =
                new ManagedDatabaseCredentialService(
                        new ProvisioningProperties(
                                false,
                                5,
                                8,
                                120,
                                new ProvisioningProperties.Server(
                                        "127.0.0.1",
                                        5434,
                                        "postgres",
                                        "cloudforge_provisioner",
                                        "unused"
                                )
                        ),
                        projects,
                        databases,
                        server,
                        new SecretGenerator(),
                        transactions,
                        Clock.systemUTC()
                );

        ProvisioningException refusal = catchThrowableOfType(
                ProvisioningException.class,
                () -> service.issue("shop", UUID.randomUUID())
        );

        assertThat(refusal.getReason()).isEqualTo(
                ProvisioningException.Reason.PROVISIONING_DISABLED
        );
        verifyNoInteractions(projects, databases, server, transactions);
    }
}
