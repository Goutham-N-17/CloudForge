package com.cloudforge.controlplane.workload.service;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.common.workload.WorkloadStartPayload;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.validation.CommandPayloadValidator;
import com.cloudforge.controlplane.deployment.entity.Application;
import com.cloudforge.controlplane.deployment.entity.Deployment;
import com.cloudforge.controlplane.deployment.entity.Project;
import com.cloudforge.controlplane.deployment.entity.Release;
import com.cloudforge.controlplane.workload.entity.Workload;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WorkloadCommandFactoryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Instant NOW =
            Instant.parse("2026-12-14T10:00:00Z");

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = 18080)
    void shouldDescribeReleaseInStartCommand(Integer hostPort)
            throws JsonProcessingException {

        PortMapping port = hostPort == null
                ? null
                : new PortMapping(hostPort, 80);
        ResourceLimits limits = new ResourceLimits(250, 64);
        Release release = new Release(
                new Application(new Project("shop", NOW), "web", NOW),
                1,
                new ImageReference("nginx:alpine"),
                limits,
                port,
                NOW
        );
        Workload workload = new Workload(
                new Deployment(
                        release,
                        UUID.randomUUID(),
                        "a".repeat(64),
                        NOW
                ),
                UUID.randomUUID(),
                NOW
        );
        UUID key = UUID.randomUUID();

        Command command = new WorkloadCommandFactory(MAPPER)
                .start(workload, release, key, NOW);

        assertEquals(workload.getNodeId(), command.getNodeId());
        assertEquals(workload.getId(), command.getWorkloadId());
        assertEquals(key, command.getIdempotencyKey());
        assertEquals(
                CommandType.WORKLOAD_START,
                command.getCommandType()
        );
        assertEquals(CommandStatus.PENDING, command.getStatus());
        assertEquals(
                NOW.plus(CommandLimits.WORKLOAD_COMMAND_VALIDITY),
                command.getExpiresAt()
        );
        assertEquals(
                new WorkloadStartPayload(
                        workload.getId(),
                        1,
                        "nginx:alpine",
                        limits,
                        port
                ),
                MAPPER.treeToValue(
                        command.getPayload(),
                        WorkloadStartPayload.class
                )
        );
        assertDoesNotThrow(() ->
                new CommandPayloadValidator(MAPPER).validate(
                        command.getCommandType(),
                        command.getPayloadVersion(),
                        command.getPayload()
                ));
    }
}
