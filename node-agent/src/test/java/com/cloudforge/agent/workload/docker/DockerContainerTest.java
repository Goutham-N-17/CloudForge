package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.common.enums.WorkloadState;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Parsing and interpretation of container inspection output.
 */
class DockerContainerTest {

    private static final String STARTED_AT =
            "2026-07-17T10:00:00.123456789Z";

    private static final Map<String, String> HTTP_BINDING =
            Map.of("HostIp", "127.0.0.1", "HostPort", "18080");

    private static final DockerContainer.Limits LIMITS =
            new DockerContainer.Limits(
                    250_000_000L,
                    67_108_864L,
                    67_108_864L,
                    256L
            );

    private static final WorkloadIdentity IDENTITY =
            new WorkloadIdentity(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    1
            );

    // ========================================================
    // A. Parsing
    // ========================================================

    @Test
    void shouldParseInspectionOutput() {
        assertEquals(
                Optional.of(new DockerContainer(
                        "abc123",
                        "running",
                        0,
                        STARTED_AT,
                        Map.of("key", "value"),
                        LIMITS,
                        true,
                        Map.of("80/tcp", List.of(HTTP_BINDING)),
                        Map.of("80/tcp", List.of(HTTP_BINDING))
                )),
                DockerContainer.parse("""
                        {"id":"abc123","status":"running",\
                        "exitCode":0,\
                        "startedAt":"2026-07-17T10:00:00.123456789Z",\
                        "labels":{"key":"value"},\
                        "limits":{"nanoCpus":250000000,\
                        "memoryBytes":67108864,\
                        "memorySwapBytes":67108864,\
                        "processes":256},\
                        "networkAttached":true,\
                        "requestedPorts":{"80/tcp":[\
                        {"HostIp":"127.0.0.1","HostPort":"18080"}]},\
                        "publishedPorts":{"80/tcp":[\
                        {"HostIp":"127.0.0.1","HostPort":"18080"}]}}
                        """)
        );
    }

    @Test
    void shouldTreatNullCollectionsAsEmpty() {
        assertEquals(
                Optional.of(new DockerContainer(
                        "abc123",
                        "running",
                        0,
                        "now",
                        Map.of(),
                        LIMITS,
                        true,
                        Map.of(),
                        Map.of()
                )),
                DockerContainer.parse("""
                        {"id":"abc123","status":"running",\
                        "exitCode":0,"startedAt":"now",\
                        "labels":null,\
                        "limits":{"nanoCpus":250000000,\
                        "memoryBytes":67108864,\
                        "memorySwapBytes":67108864,\
                        "processes":256},\
                        "networkAttached":true,\
                        "requestedPorts":null,\
                        "publishedPorts":null}
                        """)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "null",
            "[]",
            "WARNING: something unexpected",
            "{\"id\":\"abc123\"",
            "{\"id\":\"abc123\"}",
            "{\"id\":\"\",\"status\":\"running\",\"exitCode\":0,"
                    + "\"startedAt\":\"now\",\"labels\":{},\"limits\":{},"
                    + "\"networkAttached\":true}",
            "{\"id\":\"a\",\"status\":\"running\",\"exitCode\":\"0\","
                    + "\"startedAt\":\"now\",\"labels\":{},\"limits\":{},"
                    + "\"networkAttached\":true}",
            "{\"id\":\"a\",\"status\":\"running\","
                    + "\"startedAt\":\"now\",\"labels\":{},\"limits\":{},"
                    + "\"networkAttached\":true}",
            "{\"id\":\"a\",\"status\":\"running\",\"exitCode\":0,"
                    + "\"startedAt\":\"now\",\"labels\":{},"
                    + "\"limits\":{}}",
            "{\"id\":\"a\",\"status\":\"running\",\"exitCode\":0,"
                    + "\"startedAt\":\"now\",\"labels\":{},"
                    + "\"networkAttached\":true}",
            "{\"id\":\"a\",\"status\":\"running\",\"exitCode\":0,"
                    + "\"startedAt\":\"now\",\"labels\":{},\"limits\":{},"
                    + "\"networkAttached\":true} extra"
    })
    void shouldRejectIncompleteOrUnexpectedOutput(String output) {
        assertEquals(
                Optional.empty(),
                DockerContainer.parse(output)
        );
    }

    // ========================================================
    // B. State conversion
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "created, CREATED, ",
            "running, RUNNING, ",
            "exited, EXITED, 137"
    })
    void shouldConvertSupportedStates(
            String status,
            WorkloadState state,
            Integer exitCode
    ) {
        assertEquals(
                Optional.of(new WorkloadObservation(
                        IDENTITY,
                        state,
                        "abc123",
                        exitCode
                )),
                container(status).observe(IDENTITY)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "paused", "restarting", "removing", "dead", "Running", ""
    })
    void shouldNotGuessUnsupportedStates(String status) {
        assertEquals(
                Optional.empty(),
                container(status).observe(IDENTITY)
        );
    }

    // ========================================================
    // C. Published ports
    // ========================================================

    @Test
    void shouldRequireEveryRequestedPortToBePublished() {

        Map<String, List<Map<String, String>>> http =
                Map.of("80/tcp", List.of(HTTP_BINDING));

        Map<String, List<Map<String, String>>> otherHostPort =
                Map.of("80/tcp", List.of(Map.of(
                        "HostIp", "127.0.0.1",
                        "HostPort", "18081"
                )));

        assertTrue(container(Map.of(), Map.of())
                .hasRequestedPorts());
        assertTrue(container(http, http).hasRequestedPorts());

        assertFalse(container(http, Map.of())
                .hasRequestedPorts());
        assertFalse(container(http, otherHostPort)
                .hasRequestedPorts());
    }

    private static DockerContainer container(String status) {
        return new DockerContainer(
                "abc123",
                status,
                137,
                STARTED_AT,
                Map.of(),
                LIMITS,
                true,
                Map.of(),
                Map.of()
        );
    }

    private static DockerContainer container(
            Map<String, List<Map<String, String>>> requested,
            Map<String, List<Map<String, String>>> published
    ) {
        return new DockerContainer(
                "abc123",
                "running",
                0,
                STARTED_AT,
                Map.of(),
                LIMITS,
                true,
                requested,
                published
        );
    }
}
