package com.cloudforge.controlplane.deployment.dto;

import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeploymentRequestTest {

    private static final PortMapping HTTP =
            new PortMapping(18080, 80);

    @Test
    void shouldIgnoreKeyInFingerprint() {

        String first = request("shop", "web", "nginx:1", 250, 64, HTTP)
                .fingerprint();
        String second = request("shop", "web", "nginx:1", 250, 64, HTTP)
                .fingerprint();

        assertEquals(first, second);
        assertTrue(first.matches("[0-9a-f]{64}"));
    }

    @Test
    void shouldChangeFingerprintWithEveryOtherField() {

        List<DeploymentRequest> requests = List.of(
                request("shop", "web", "nginx:1", 250, 64, HTTP),
                request("shop2", "web", "nginx:1", 250, 64, HTTP),
                request("shop", "web2", "nginx:1", 250, 64, HTTP),
                request("shop", "web", "nginx:2", 250, 64, HTTP),
                request("shop", "web", "nginx:1", 251, 64, HTTP),
                request("shop", "web", "nginx:1", 250, 65, HTTP),
                request("shop", "web", "nginx:1", 250, 64, null),
                request(
                        "shop", "web", "nginx:1", 250, 64,
                        new PortMapping(18081, 80)
                ),
                request(
                        "shop", "web", "nginx:1", 250, 64,
                        new PortMapping(18080, 81)
                )
        );

        Set<String> fingerprints = new HashSet<>();
        requests.forEach(request ->
                fingerprints.add(request.fingerprint()));

        assertEquals(requests.size(), fingerprints.size());
    }

    @Test
    void shouldRejectInvalidNames() {
        assertThrows(
                IllegalArgumentException.class,
                () -> request("Shop", "web", "nginx:1", 250, 64, null)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> request("shop", "web/1", "nginx:1", 250, 64, null)
        );
    }

    private static DeploymentRequest request(
            String project,
            String application,
            String image,
            int cpuMillicores,
            long memoryMib,
            PortMapping port
    ) {
        return new DeploymentRequest(
                UUID.randomUUID(),
                project,
                application,
                new ImageReference(image),
                new ResourceLimits(cpuMillicores, memoryMib),
                port
        );
    }
}
