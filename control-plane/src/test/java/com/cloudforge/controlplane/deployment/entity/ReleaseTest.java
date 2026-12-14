package com.cloudforge.controlplane.deployment.entity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReleaseTest {

    private static final Instant NOW =
            Instant.parse("2026-12-14T10:00:00Z");

    private static final Application APPLICATION =
            new Application(new Project("shop", NOW), "web", NOW);

    @Test
    void shouldKeepContainerSpecification() {

        Release release = release(3, 250, 64, 18080, 80);

        assertNotNull(release.getId());
        assertEquals(3, release.getReleaseNumber());
        assertEquals("nginx:alpine", release.getImage());
        assertEquals(250, release.getCpuMillicores());
        assertEquals(64, release.getMemoryMib());
        assertEquals(18080, release.getHostPort());
        assertEquals(80, release.getContainerPort());
    }

    @Test
    void shouldAllowReleaseWithoutPublishedPort() {

        Release release = release(1, 250, 64, null, null);

        assertNull(release.getHostPort());
        assertNull(release.getContainerPort());
    }

    @ParameterizedTest
    @CsvSource({
            "0,  250, 64, 18080, 80",
            "-1, 250, 64, 18080, 80",
            "1,  0,   64, 18080, 80",
            "1,  250, 0,  18080, 80",
            "1,  250, 64, ,      80",
            "1,  250, 64, 18080, "
    })
    void shouldRejectInvalidSpecification(
            int releaseNumber,
            int cpuMillicores,
            long memoryMib,
            Integer hostPort,
            Integer containerPort
    ) {
        assertThrows(
                IllegalArgumentException.class,
                () -> release(
                        releaseNumber,
                        cpuMillicores,
                        memoryMib,
                        hostPort,
                        containerPort
                )
        );
    }

    private static Release release(
            int releaseNumber,
            int cpuMillicores,
            long memoryMib,
            Integer hostPort,
            Integer containerPort
    ) {
        return new Release(
                APPLICATION,
                releaseNumber,
                "nginx:alpine",
                cpuMillicores,
                memoryMib,
                hostPort,
                containerPort,
                NOW
        );
    }
}
