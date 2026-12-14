package com.cloudforge.controlplane.deployment.entity;

import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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

        Release release = release(3, new PortMapping(18080, 80));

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

        Release release = release(1, null);

        assertNull(release.getHostPort());
        assertNull(release.getContainerPort());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void shouldRejectNonPositiveReleaseNumber(int number) {
        assertThrows(
                IllegalArgumentException.class,
                () -> release(number, null)
        );
    }

    private static Release release(
            int releaseNumber,
            PortMapping port
    ) {
        return new Release(
                APPLICATION,
                releaseNumber,
                new ImageReference("nginx:alpine"),
                new ResourceLimits(250, 64),
                port,
                NOW
        );
    }
}
