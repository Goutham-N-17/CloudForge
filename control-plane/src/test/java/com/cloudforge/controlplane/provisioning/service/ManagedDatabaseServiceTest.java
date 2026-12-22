package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.deployment.repository.ProjectRepository;
import com.cloudforge.controlplane.exception.GlobalExceptionHandler;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseRequest;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException;
import com.cloudforge.controlplane.provisioning.repository.ManagedDatabaseRepository;

import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class ManagedDatabaseServiceTest {

    @Test
    void shouldRefuseNewDatabasesWhileProvisioningIsDisabled() {

        ProjectRepository projects = mock(ProjectRepository.class);
        ManagedDatabaseRepository databases =
                mock(ManagedDatabaseRepository.class);
        StorageAccounting storage = mock(StorageAccounting.class);

        ManagedDatabaseService service = new ManagedDatabaseService(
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
                storage,
                Clock.systemUTC()
        );

        ProvisioningException rejection = catchThrowableOfType(
                ProvisioningException.class,
                () -> service.request(new ManagedDatabaseRequest(
                        UUID.randomUUID(),
                        "shop",
                        "orders",
                        ManagedDatabaseRequest.MIN_STORAGE_BYTES
                ))
        );

        verifyNoInteractions(projects, databases, storage);

        var answer = new GlobalExceptionHandler(Clock.systemUTC())
                .handleProvisioning(
                        rejection,
                        new MockHttpServletRequest()
                );
        assertThat(answer.getStatusCode().value()).isEqualTo(503);
        assertThat(answer.getBody().code())
                .isEqualTo("PROVISIONING_DISABLED");
    }
}
