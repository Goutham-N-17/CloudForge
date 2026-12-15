package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandType;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

class CommandRetrySafetyPolicyTest {

    private final CommandRetrySafetyPolicy policy =
            new CommandRetrySafetyPolicy();

    // ========================================================
    // A. Safety classification
    // ========================================================

    @Test
    void shouldClassifyNoOpAsSafeToRetry() {

        assertEquals(
                CommandRetrySafety.SAFE_TO_RETRY,
                policy.classify(CommandType.NO_OP)
        );
    }

    @Test
    void shouldRequireReconciliationForNullCommandType() {

        assertEquals(
                CommandRetrySafety.REQUIRES_RECONCILIATION,
                policy.classify(null)
        );
    }

    @Test
    void shouldReturnNonNullClassificationForNullInput() {

        assertNotNull(
                policy.classify(null)
        );
    }

    @ParameterizedTest
    @EnumSource(CommandType.class)
    void shouldClassifyEverySupportedCommandType(
            CommandType commandType
    ) {

        assertNotNull(
                policy.classify(commandType)
        );
    }

    // ========================================================
    // B. Automatic retry authorization
    // ========================================================

    @Test
    void shouldAllowAutomaticRetryForNoOp() {

        assertTrue(
                policy.isSafeToRetry(CommandType.NO_OP)
        );
    }

    @Test
    void shouldRejectAutomaticRetryForNullCommandType() {

        assertFalse(
                policy.isSafeToRetry(null)
        );
    }

    @ParameterizedTest
    @EnumSource(CommandType.class)
    void shouldOnlyAutomaticallyRetryExplicitlySafeCommands(
            CommandType commandType
    ) {

        boolean expected =
                commandType != CommandType.WORKLOAD_RESTART;

        assertEquals(
                expected,
                policy.isSafeToRetry(commandType)
        );
    }

    // ========================================================
    // C. Enum behavior
    // ========================================================

    @Test
    void shouldAllowRetryForSafeClassification() {

        assertTrue(
                CommandRetrySafety.SAFE_TO_RETRY
                        .allowsAutomaticRetry()
        );
    }

    @Test
    void shouldRejectRetryWhenReconciliationIsRequired() {

        assertFalse(
                CommandRetrySafety.REQUIRES_RECONCILIATION
                        .allowsAutomaticRetry()
        );
    }

    @ParameterizedTest
    @EnumSource(CommandRetrySafety.class)
    void shouldOnlyAuthorizeSafeClassification(
            CommandRetrySafety safety
    ) {

        assertEquals(
                safety == CommandRetrySafety.SAFE_TO_RETRY,
                safety.allowsAutomaticRetry()
        );
    }

    // ========================================================
    // D. Policy consistency
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandType.class)
    void shouldKeepClassificationAndAuthorizationConsistent(
            CommandType commandType
    ) {

        assertEquals(
                policy.classify(commandType)
                        .allowsAutomaticRetry(),
                policy.isSafeToRetry(commandType)
        );
    }

    @Test
    void shouldKeepNullClassificationAndAuthorizationConsistent() {

        assertEquals(
                policy.classify(null)
                        .allowsAutomaticRetry(),
                policy.isSafeToRetry(null)
        );
    }

    @Test
    void shouldProduceDeterministicClassification() {

        CommandRetrySafety first =
                policy.classify(CommandType.NO_OP);

        for (int index = 0; index < 100; index++) {

            assertSame(
                    first,
                    policy.classify(CommandType.NO_OP)
            );
        }
    }

    @Test
    void shouldNotChangeClassificationAfterNullInput() {

        policy.classify(null);

        assertEquals(
                CommandRetrySafety.SAFE_TO_RETRY,
                policy.classify(CommandType.NO_OP)
        );
    }

    @Test
    void shouldNotAuthorizeNullAfterSafeCommandClassification() {

        policy.classify(CommandType.NO_OP);

        assertFalse(
                policy.isSafeToRetry(null)
        );
    }
}