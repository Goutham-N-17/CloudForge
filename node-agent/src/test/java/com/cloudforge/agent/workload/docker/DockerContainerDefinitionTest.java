package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Container name, ownership labels and creation options.
 */
class DockerContainerDefinitionTest {

    private static final UUID NODE_ID = UUID.fromString(
            "11111111-1111-4111-8111-111111111111"
    );

    private static final UUID WORKLOAD_ID = UUID.fromString(
            "22222222-2222-4222-8222-222222222222"
    );

    private static final WorkloadIdentity IDENTITY =
            new WorkloadIdentity(NODE_ID, WORKLOAD_ID, 3);

    private static final ImageReference IMAGE =
            new ImageReference("nginx:alpine");

    private static final PortMapping HTTP =
            new PortMapping(18080, 80);

    private static final PortMapping ADMIN =
            new PortMapping(18081, 8081);

    // ========================================================
    // A. Creation options
    // ========================================================

    @Test
    void shouldCreateContainerWithFixedSafetyOptions() {

        WorkloadSpec spec = spec(250, 64, HTTP, ADMIN);

        List<String> arguments = new ArrayList<>(
                DockerContainerDefinition.createArguments(spec)
        );

        List<String> labels = removeOptions(arguments, "--label");

        assertEquals(
                List.of(
                        "container", "create",
                        "--name", "cloudforge-" + WORKLOAD_ID,
                        "--pull", "never",
                        "--cpus", "0.250",
                        "--memory", "64m",
                        "--memory-swap", "64m",
                        "--pids-limit", "256",
                        "--security-opt", "no-new-privileges",
                        "--restart", "no",
                        "--log-driver", "json-file",
                        "--log-opt", "max-size=10m",
                        "--log-opt", "max-file=3",
                        "--publish", "127.0.0.1:18080:80/tcp",
                        "--publish", "127.0.0.1:18081:8081/tcp",
                        "nginx:alpine"
                ),
                arguments
        );

        assertEquals(
                List.of(
                        "com.cloudforge.generation=3",
                        "com.cloudforge.managed=true",
                        "com.cloudforge.node-id=" + NODE_ID,
                        "com.cloudforge.spec-fingerprint="
                                + DockerContainerDefinition
                                        .fingerprint(spec),
                        "com.cloudforge.workload-id=" + WORKLOAD_ID
                ),
                labels.stream().sorted().toList()
        );
    }

    @ParameterizedTest
    @CsvSource({
            "10, 0.010",
            "250, 0.250",
            "1000, 1.000",
            "1500, 1.500",
            "128000, 128.000"
    })
    void shouldConvertMillicoresExactly(
            int millicores,
            String expected
    ) {
        List<String> arguments =
                DockerContainerDefinition.createArguments(
                        spec(millicores, 64)
                );

        assertEquals(
                expected,
                arguments.get(arguments.indexOf("--cpus") + 1)
        );
    }

    // ========================================================
    // B. Ownership
    // ========================================================

    @Test
    void shouldRecognizeOwnedContainer() {

        Map<String, String> labels = ownedLabels();
        labels.put("maintainer", "unrelated");

        assertTrue(DockerContainerDefinition.isOwnedBy(
                IDENTITY,
                labels
        ));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "com.cloudforge.managed",
            "com.cloudforge.node-id",
            "com.cloudforge.workload-id",
            "com.cloudforge.generation"
    })
    void shouldRequireEveryOwnershipLabel(String label) {

        Map<String, String> missing = ownedLabels();
        missing.remove(label);

        assertFalse(DockerContainerDefinition.isOwnedBy(
                IDENTITY,
                missing
        ));

        Map<String, String> different = ownedLabels();
        different.put(label, "different");

        assertFalse(DockerContainerDefinition.isOwnedBy(
                IDENTITY,
                different
        ));
    }

    @Test
    void shouldListOnlyManagedContainersOfTheNode() {

        assertEquals(
                List.of(
                        "--filter", "label=com.cloudforge.managed=true",
                        "--filter",
                        "label=com.cloudforge.node-id=" + NODE_ID
                ),
                DockerContainerDefinition.nodeFilters(NODE_ID)
        );
    }

    @Test
    void shouldReadIdentityFromLabels() {

        Map<String, String> labels = ownedLabels();
        labels.put("maintainer", "unrelated");

        assertEquals(
                Optional.of(IDENTITY),
                DockerContainerDefinition.identityOf(NODE_ID, labels)
        );
    }

    @ParameterizedTest
    @CsvSource({
            "com.cloudforge.node-id, 11111111-1111-4111-8111-111111111112",
            "com.cloudforge.managed, false",
            "com.cloudforge.workload-id, not-a-workload",
            "com.cloudforge.workload-id, 22222222-2222-4222-8222-22222222222",
            "com.cloudforge.workload-id, 22222222-2222-4222-8222-22222222222A",
            "com.cloudforge.generation, 0",
            "com.cloudforge.generation, 03",
            "com.cloudforge.generation, three"
    })
    void shouldNotReadIdentityFromOtherLabels(String label, String value) {

        Map<String, String> labels = ownedLabels();
        labels.put(label, value);

        assertEquals(
                Optional.empty(),
                DockerContainerDefinition.identityOf(NODE_ID, labels)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "com.cloudforge.managed",
            "com.cloudforge.node-id",
            "com.cloudforge.workload-id",
            "com.cloudforge.generation"
    })
    void shouldNotReadIdentityWithoutEveryLabel(String label) {

        Map<String, String> labels = ownedLabels();
        labels.remove(label);

        assertEquals(
                Optional.empty(),
                DockerContainerDefinition.identityOf(NODE_ID, labels)
        );
    }

    // ========================================================
    // C. Specification fingerprint
    // ========================================================

    @Test
    void shouldIgnorePortOrderInFingerprint() {
        assertEquals(
                fingerprint(spec(250, 64, HTTP, ADMIN)),
                fingerprint(spec(250, 64, ADMIN, HTTP))
        );
    }

    /**
     * Existing containers carry this value. A changed format
     * would make every one of them look like a conflict.
     */
    @Test
    void shouldKeepFingerprintFormatStable() {
        assertEquals(
                "504ae0f94ed75383adde83d36768d99b"
                        + "6881a251497a2d812576513d909713a7",
                fingerprint(spec(250, 64, HTTP, ADMIN))
        );
    }

    @Test
    void shouldChangeFingerprintWithEverySetting() {

        String original = fingerprint(spec(250, 64, HTTP));

        List<WorkloadSpec> changes = List.of(
                new WorkloadSpec(
                        IDENTITY,
                        new ImageReference("nginx:1.27"),
                        new ResourceLimits(250, 64),
                        List.of(HTTP)
                ),
                spec(251, 64, HTTP),
                spec(250, 65, HTTP),
                spec(250, 64),
                spec(250, 64, HTTP, ADMIN),
                spec(250, 64, new PortMapping(18082, 80)),
                spec(250, 64, new PortMapping(18080, 81))
        );

        for (WorkloadSpec change : changes) {
            assertNotEquals(original, fingerprint(change));
        }
    }

    // ========================================================
    // D. Applied limits
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "10, 6, 10000000, 6291456",
            "250, 64, 250000000, 67108864",
            "1024000, 16777216, 1024000000000, 17592186044416"
    })
    void shouldConvertLimitsToDockerUnits(
            int millicores,
            long memoryMib,
            long nanoCpus,
            long memoryBytes
    ) {
        assertEquals(
                new DockerContainer.Limits(
                        nanoCpus,
                        memoryBytes,
                        memoryBytes,
                        256L
                ),
                DockerContainerDefinition.appliedLimits(
                        new ResourceLimits(millicores, memoryMib)
                )
        );
    }

    // ========================================================
    // E. Helpers
    // ========================================================

    private static WorkloadSpec spec(
            int cpuMillicores,
            long memoryMib,
            PortMapping... ports
    ) {
        return new WorkloadSpec(
                IDENTITY,
                IMAGE,
                new ResourceLimits(cpuMillicores, memoryMib),
                List.of(ports)
        );
    }

    private static String fingerprint(WorkloadSpec spec) {
        return DockerContainerDefinition.fingerprint(spec);
    }

    private static Map<String, String> ownedLabels() {
        return new HashMap<>(Map.of(
                "com.cloudforge.managed", "true",
                "com.cloudforge.node-id", NODE_ID.toString(),
                "com.cloudforge.workload-id",
                WORKLOAD_ID.toString(),
                "com.cloudforge.generation", "3"
        ));
    }

    /**
     * Removes each occurrence of an option and returns the
     * removed values.
     */
    private static List<String> removeOptions(
            List<String> arguments,
            String option
    ) {
        List<String> values = new ArrayList<>();
        int index;

        while ((index = arguments.indexOf(option)) >= 0) {
            arguments.remove(index);
            values.add(arguments.remove(index));
        }

        return values;
    }
}
