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

class WorkloadInventoryTest {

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

    @Test
    void shouldAcceptEmptyInventory() {
        assertValid(inventory(List.of(), List.of(), 0));
    }

    @Test
    void shouldAcceptEveryExistingState() {

        assertValid(inventory(
                List.of(
                        container(WorkloadState.CREATED, null),
                        container(WorkloadState.RUNNING, null),
                        container(WorkloadState.EXITED, 0)
                ),
                List.of(undetermined(UUID.randomUUID())),
                3
        ));
    }

    @Test
    void shouldRejectAbsentContainer() {

        assertInvalid(inventory(
                List.of(new WorkloadStatusReport.Observation(
                        UUID.randomUUID(), 1L,
                        WorkloadState.ABSENT, null, null)),
                List.of(),
                0
        ));
    }

    @Test
    void shouldRejectWorkloadNamedTwice() {

        WorkloadStatusReport.Observation running =
                container(WorkloadState.RUNNING, null);

        assertInvalid(inventory(
                List.of(running, running), List.of(), 0));
        assertInvalid(inventory(
                List.of(running),
                List.of(undetermined(running.workloadId())),
                0
        ));

        WorkloadInventory.Undetermined paused =
                undetermined(UUID.randomUUID());

        assertInvalid(inventory(
                List.of(), List.of(paused, paused), 0));
    }

    @Test
    void shouldLimitNumberOfContainers() {

        List<WorkloadStatusReport.Observation> containers =
                new ArrayList<>();
        List<WorkloadInventory.Undetermined> undetermined =
                new ArrayList<>();

        for (int index = 0;
                index < WorkloadInventory.MAX_CONTAINERS / 2;
                index++) {
            containers.add(container(WorkloadState.RUNNING, null));
            undetermined.add(undetermined(UUID.randomUUID()));
        }

        assertValid(inventory(containers, undetermined, 0));

        undetermined.add(undetermined(UUID.randomUUID()));

        assertInvalid(inventory(containers, undetermined, 0));
    }

    @Test
    void shouldRejectInvalidEntries() {

        assertInvalid(inventory(
                Collections.singletonList(null), List.of(), 0));
        assertInvalid(inventory(
                List.of(), Collections.singletonList(null), 0));
        assertInvalid(inventory(
                List.of(container(WorkloadState.EXITED, null)),
                List.of(),
                0
        ));
        assertInvalid(inventory(
                List.of(),
                List.of(new WorkloadInventory.Undetermined(
                        UUID.randomUUID(), 0L)),
                0
        ));
        assertInvalid(inventory(
                List.of(),
                List.of(new WorkloadInventory.Undetermined(null, 1L)),
                0
        ));
    }

    @Test
    void shouldRequireEveryField() {

        List<WorkloadStatusReport.Observation> none = List.of();
        List<WorkloadInventory.Undetermined> nothing = List.of();

        assertEquals(1, validator.validate(new WorkloadInventory(
                0L, 1L, none, nothing, 0)).size());
        assertEquals(1, validator.validate(new WorkloadInventory(
                1L, 0L, none, nothing, 0)).size());
        assertEquals(1, validator.validate(new WorkloadInventory(
                null, 1L, none, nothing, 0)).size());
        assertEquals(1, validator.validate(new WorkloadInventory(
                1L, null, none, nothing, 0)).size());
        assertEquals(1, validator.validate(new WorkloadInventory(
                1L, 1L, null, nothing, 0)).size());
        assertEquals(1, validator.validate(new WorkloadInventory(
                1L, 1L, none, null, 0)).size());
        assertEquals(1, validator.validate(new WorkloadInventory(
                1L, 1L, none, nothing, null)).size());
        assertEquals(1, validator.validate(new WorkloadInventory(
                1L, 1L, none, nothing, -1)).size());
    }

    // ========================================================
    // Helpers
    // ========================================================

    private static WorkloadStatusReport.Observation container(
            WorkloadState state,
            Integer exitCode
    ) {
        return new WorkloadStatusReport.Observation(
                UUID.randomUUID(), 1L, state, RUNTIME_ID, exitCode);
    }

    private static WorkloadInventory.Undetermined undetermined(
            UUID workloadId
    ) {
        return new WorkloadInventory.Undetermined(workloadId, 1L);
    }

    private static WorkloadInventory inventory(
            List<WorkloadStatusReport.Observation> containers,
            List<WorkloadInventory.Undetermined> undetermined,
            Integer unidentified
    ) {
        return new WorkloadInventory(
                1L, 1L, containers, undetermined, unidentified);
    }

    private static void assertValid(WorkloadInventory inventory) {
        assertTrue(validator.validate(inventory).isEmpty());
    }

    private static void assertInvalid(WorkloadInventory inventory) {
        assertFalse(validator.validate(inventory).isEmpty());
    }
}
