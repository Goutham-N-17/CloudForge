package com.cloudforge.controlplane.workload.dto;

import com.cloudforge.common.enums.WorkloadState;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkloadStatusReportTest {

    private static final String RUNTIME_ID = "a".repeat(64);

    private static ValidatorFactory validatorFactory;

    private static Validator validator;

    @BeforeAll
    static void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        validatorFactory.close();
    }

    // ========================================================
    // A. Observations
    // ========================================================

    @Test
    void shouldAcceptEveryConsistentState() {

        assertValid(report(List.of(
                observation(WorkloadState.ABSENT, null, null),
                observation(WorkloadState.CREATED, RUNTIME_ID, null),
                observation(WorkloadState.RUNNING, RUNTIME_ID, null),
                observation(WorkloadState.EXITED, RUNTIME_ID, 137)
        )));
    }

    @Test
    void shouldRequireContainerIdExactlyForExistingContainers() {

        assertInvalid(observation(
                WorkloadState.ABSENT, RUNTIME_ID, null));
        assertInvalid(observation(
                WorkloadState.RUNNING, null, null));
        assertInvalid(observation(
                WorkloadState.RUNNING, "A".repeat(64), null));
        assertInvalid(observation(
                WorkloadState.RUNNING, "a".repeat(12), null));
    }

    @Test
    void shouldRequireExitCodeExactlyForExitedContainers() {

        assertInvalid(observation(
                WorkloadState.EXITED, RUNTIME_ID, null));
        assertInvalid(observation(
                WorkloadState.RUNNING, RUNTIME_ID, 0));
        assertInvalid(observation(
                WorkloadState.ABSENT, null, 0));
    }

    @Test
    void shouldRequireIdentityAndPositiveGeneration() {

        assertInvalid(new WorkloadStatusReport.Observation(
                null, 1L, WorkloadState.ABSENT, null, null));
        assertInvalid(new WorkloadStatusReport.Observation(
                UUID.randomUUID(), 0L,
                WorkloadState.ABSENT, null, null));
        assertInvalid(new WorkloadStatusReport.Observation(
                UUID.randomUUID(), null,
                WorkloadState.ABSENT, null, null));
        assertInvalid(new WorkloadStatusReport.Observation(
                UUID.randomUUID(), 1L, null, null, null));
    }

    // ========================================================
    // B. Report
    // ========================================================

    @Test
    void shouldRejectWorkloadNamedTwice() {

        WorkloadStatusReport.Observation first =
                observation(WorkloadState.ABSENT, null, null);
        WorkloadStatusReport.Observation second =
                new WorkloadStatusReport.Observation(
                        first.workloadId(), 1L,
                        WorkloadState.RUNNING, RUNTIME_ID, null);

        assertFalse(validator
                .validate(report(List.of(first, second)))
                .isEmpty());
    }

    @Test
    void shouldLimitNumberOfObservations() {

        List<WorkloadStatusReport.Observation> full =
                new ArrayList<>();

        for (int index = 0;
                index < WorkloadStatusReport.MAX_OBSERVATIONS;
                index++) {
            full.add(observation(WorkloadState.ABSENT, null, null));
        }

        assertValid(report(full));

        full.add(observation(WorkloadState.ABSENT, null, null));

        assertFalse(validator.validate(report(full)).isEmpty());
        assertFalse(validator
                .validate(report(List.of()))
                .isEmpty());
        assertFalse(validator
                .validate(report(Collections.singletonList(null)))
                .isEmpty());
    }

    @Test
    void shouldRequirePositiveEpochAndSequence() {

        List<WorkloadStatusReport.Observation> one = List.of(
                observation(WorkloadState.ABSENT, null, null));

        assertEquals(1, validator.validate(
                new WorkloadStatusReport(0L, 1L, one)).size());
        assertEquals(1, validator.validate(
                new WorkloadStatusReport(1L, 0L, one)).size());
        assertEquals(1, validator.validate(
                new WorkloadStatusReport(null, 1L, one)).size());
        assertEquals(1, validator.validate(
                new WorkloadStatusReport(1L, null, one)).size());
        assertEquals(1, validator.validate(
                new WorkloadStatusReport(1L, 1L, null)).size());
    }

    // ========================================================
    // Helpers
    // ========================================================

    private static WorkloadStatusReport.Observation observation(
            WorkloadState state,
            String runtimeId,
            Integer exitCode
    ) {
        return new WorkloadStatusReport.Observation(
                UUID.randomUUID(), 1L, state, runtimeId, exitCode);
    }

    private static WorkloadStatusReport report(
            List<WorkloadStatusReport.Observation> observations
    ) {
        return new WorkloadStatusReport(1L, 1L, observations);
    }

    private static void assertValid(WorkloadStatusReport report) {
        assertTrue(validator.validate(report).isEmpty());
    }

    private static void assertInvalid(
            WorkloadStatusReport.Observation observation
    ) {
        assertFalse(validator
                .validate(report(List.of(observation)))
                .isEmpty());
    }
}
