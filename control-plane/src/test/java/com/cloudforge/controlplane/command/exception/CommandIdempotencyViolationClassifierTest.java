package com.cloudforge.controlplane.command.exception;

import org.hibernate.exception.ConstraintViolationException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class CommandIdempotencyViolationClassifierTest {

    private static final String IDEMPOTENCY_CONSTRAINT =
            "uq_commands_idempotency_key";

    private final CommandIdempotencyViolationClassifier classifier =
            new CommandIdempotencyViolationClassifier();

    private ConstraintViolationException violation(
            String sqlState,
            String constraintName
    ) {

        return new ConstraintViolationException(
                "Test database constraint violation",
                new SQLException(
                        "Test database failure",
                        sqlState
                ),
                constraintName
        );
    }

    // ========================================================
    // A. Recognized idempotency violations
    // ========================================================

    @Test
    void shouldRecognizeExactIdempotencyViolation() {

        assertTrue(
                classifier.isIdempotencyViolation(
                        violation(
                                "23505",
                                IDEMPOTENCY_CONSTRAINT
                        )
                )
        );
    }

    @Test
    void shouldRecognizeSpringWrappedViolation() {

        Throwable failure =
                new DataIntegrityViolationException(
                        "Persistence operation failed",
                        violation(
                                "23505",
                                IDEMPOTENCY_CONSTRAINT
                        )
                );

        assertTrue(
                classifier.isIdempotencyViolation(failure)
        );
    }

    @Test
    void shouldRecognizeDeeplyNestedViolation() {

        Throwable failure =
                new RuntimeException(
                        new IllegalStateException(
                                new DataIntegrityViolationException(
                                        "Persistence failure",
                                        violation(
                                                "23505",
                                                IDEMPOTENCY_CONSTRAINT
                                        )
                                )
                        )
                );

        assertTrue(
                classifier.isIdempotencyViolation(failure)
        );
    }

    // ========================================================
    // B. Unrelated database constraints
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "pk_commands",
            "uq_command_attempts_active",
            "other_constraint",
            "",
            "UQ_COMMANDS_IDEMPOTENCY_KEY",
            "uq_commands_idempotency_key_other"
    })
    void shouldRejectDifferentConstraintNames(
            String constraintName
    ) {

        assertFalse(
                classifier.isIdempotencyViolation(
                        violation(
                                "23505",
                                constraintName
                        )
                )
        );
    }

    @Test
    void shouldRejectMissingConstraintName() {

        assertFalse(
                classifier.isIdempotencyViolation(
                        violation("23505", null)
                )
        );
    }

    // ========================================================
    // C. Unrelated SQLSTATE values
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "23502",
            "23503",
            "23514",
            "40001",
            "40P01",
            "55P03",
            "08006",
            "00000",
            ""
    })
    void shouldRejectDifferentSqlStates(
            String sqlState
    ) {

        assertFalse(
                classifier.isIdempotencyViolation(
                        violation(
                                sqlState,
                                IDEMPOTENCY_CONSTRAINT
                        )
                )
        );
    }

    @Test
    void shouldRejectMissingSqlState() {

        assertFalse(
                classifier.isIdempotencyViolation(
                        violation(
                                null,
                                IDEMPOTENCY_CONSTRAINT
                        )
                )
        );
    }

    // ========================================================
    // D. Unrecognized exceptions
    // ========================================================

    @Test
    void shouldRejectNullFailure() {

        assertFalse(
                classifier.isIdempotencyViolation(null)
        );
    }

    @Test
    void shouldRejectOrdinaryRuntimeException() {

        assertFalse(
                classifier.isIdempotencyViolation(
                        new RuntimeException(
                                "Unexpected failure"
                        )
                )
        );
    }

    @Test
    void shouldNotClassifyUsingExceptionMessage() {

        Throwable failure = new RuntimeException(
                "23505 uq_commands_idempotency_key"
        );

        assertFalse(
                classifier.isIdempotencyViolation(failure)
        );
    }

    @Test
    void shouldRejectSqlStateWithoutConstraintMetadata() {

        Throwable failure = new SQLException(
                "uq_commands_idempotency_key",
                "23505"
        );

        assertFalse(
                classifier.isIdempotencyViolation(failure)
        );
    }

    @Test
    void shouldRejectWrappedUnrelatedConstraintViolation() {

        Throwable failure =
                new DataIntegrityViolationException(
                        "Persistence failure",
                        violation(
                                "23505",
                                "pk_commands"
                        )
                );

        assertFalse(
                classifier.isIdempotencyViolation(failure)
        );
    }

    // ========================================================
    // E. Cyclic exception protection
    // ========================================================

    @Test
    void shouldTerminateWhenCauseChainContainsCycle() {

        RuntimeException first =
                new RuntimeException("First");

        RuntimeException second =
                new RuntimeException("Second");

        first.initCause(second);

        second.initCause(first);

        assertFalse(
                classifier.isIdempotencyViolation(first)
        );
    }

    @Test
    void shouldRecognizeViolationBeforeRepeatedCause() {

        ConstraintViolationException failure =
                violation(
                        "23505",
                        IDEMPOTENCY_CONSTRAINT
                );

        RuntimeException wrapper =
                new RuntimeException(failure);

        assertTrue(
                classifier.isIdempotencyViolation(wrapper)
        );
    }
}