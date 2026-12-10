package com.cloudforge.controlplane.command.exception;

import org.hibernate.exception.ConstraintViolationException;

import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Identifies database failures caused specifically by
 * the global command idempotency uniqueness constraint.
 *
 * Unrelated persistence failures must not be treated
 * as idempotency conflicts.
 */
@Component
public final class CommandIdempotencyViolationClassifier {

    // ========================================================
    // A. Database error contract
    // ========================================================

    private static final String UNIQUE_VIOLATION_SQL_STATE =
            "23505";

    private static final String IDEMPOTENCY_CONSTRAINT =
            "uq_commands_idempotency_key";

    // ========================================================
    // B. Exception classification
    // ========================================================

    public boolean isIdempotencyViolation(
            Throwable failure
    ) {

        if (failure == null) {

            return false;
        }

        Set<Throwable> visited =
                Collections.newSetFromMap(
                        new IdentityHashMap<>()
                );

        Throwable current = failure;

        while (current != null
                && visited.add(current)) {

            if (current instanceof
                    ConstraintViolationException violation) {

                if (matchesIdempotencyConstraint(
                        violation
                )) {

                    return true;
                }
            }

            current = current.getCause();
        }

        return false;
    }

    // ========================================================
    // C. Exact constraint matching
    // ========================================================

    private boolean matchesIdempotencyConstraint(
            ConstraintViolationException violation
    ) {

        return UNIQUE_VIOLATION_SQL_STATE.equals(
                    violation.getSQLState()
                )

                && IDEMPOTENCY_CONSTRAINT.equals(
                    violation.getConstraintName()
                );
    }
}