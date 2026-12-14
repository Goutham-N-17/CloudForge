package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.agent.workload.WorkloadState;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Parsing and interpretation of container inspection output.
 */
class DockerContainerTest {

    private static final String STARTED_AT =
            "2026-07-17T10:00:00.123456789Z";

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
                        Map.of("key", "value")
                )),
                DockerContainer.parse("""
                        {"id":"abc123","status":"running",\
                        "exitCode":0,\
                        "startedAt":"2026-07-17T10:00:00.123456789Z",\
                        "labels":{"key":"value"}}
                        """)
        );
    }

    @Test
    void shouldTreatMissingLabelsAsEmpty() {
        assertEquals(
                Optional.of(Map.of()),
                DockerContainer.parse("""
                        {"id":"abc123","status":"running",\
                        "exitCode":0,"startedAt":"now",\
                        "labels":null}
                        """).map(DockerContainer::labels)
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
                    + "\"startedAt\":\"now\",\"labels\":{}}",
            "{\"id\":\"a\",\"status\":\"running\",\"exitCode\":\"0\","
                    + "\"startedAt\":\"now\",\"labels\":{}}",
            "{\"id\":\"a\",\"status\":\"running\","
                    + "\"startedAt\":\"now\",\"labels\":{}}",
            "{\"id\":\"a\",\"status\":\"running\",\"exitCode\":0,"
                    + "\"startedAt\":\"now\",\"labels\":{}} extra"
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

    private static DockerContainer container(String status) {
        return new DockerContainer(
                "abc123",
                status,
                137,
                STARTED_AT,
                Map.of()
        );
    }
}
