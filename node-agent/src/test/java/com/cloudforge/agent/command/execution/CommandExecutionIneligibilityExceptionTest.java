package com.cloudforge.agent.command.execution;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.PrintWriter;
import java.io.StringWriter;

import java.lang.reflect.Modifier;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CommandExecutionIneligibilityExceptionTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final String MESSAGE_PREFIX =
            "Command execution rejected: ";

    private static CommandExecutionIneligibilityException
            exceptionFor(
                    CommandExecutionIneligibilityReason reason
            ) {

        return new CommandExecutionIneligibilityException(
                reason
        );
    }

    // ========================================================
    // B. Constructor validation
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldConstructExceptionForEveryReason(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                assertDoesNotThrow(
                        () -> exceptionFor(reason)
                );

        assertNotNull(exception);

        assertSame(
                reason,
                exception.reason()
        );
    }

    @Test
    void shouldRejectNullIneligibilityReason() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> exceptionFor(null)
                );

        assertEquals(
                "Execution ineligibility reason is required",
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }

    // ========================================================
    // C. Stable rejection reason
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldPreserveOriginalReasonIdentity(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                exceptionFor(reason);

        assertSame(
                reason,
                exception.reason()
        );
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldPreserveReasonAcrossRepeatedAccess(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                exceptionFor(reason);

        for (int index = 0; index < 25; index++) {

            assertSame(
                    reason,
                    exception.reason()
            );
        }
    }

    // ========================================================
    // D. Exception message contract
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldConstructExactExceptionMessage(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                exceptionFor(reason);

        assertEquals(
                MESSAGE_PREFIX + reason.name(),
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldPreserveLocalizedMessage(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                exceptionFor(reason);

        assertEquals(
                MESSAGE_PREFIX + reason.name(),
                exception.getLocalizedMessage()
        );
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldPreserveMessageAcrossRepeatedAccess(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                exceptionFor(reason);

        String expected =
                MESSAGE_PREFIX + reason.name();

        for (int index = 0; index < 25; index++) {

            assertEquals(
                    expected,
                    exception.getMessage()
            );
        }
    }

    @Test
    void shouldProduceDistinctMessagesForDistinctReasons() {

        Set<String> messages = new HashSet<>();

        for (CommandExecutionIneligibilityReason reason
                : CommandExecutionIneligibilityReason.values()) {

            assertTrue(
                    messages.add(
                            exceptionFor(reason).getMessage()
                    )
            );
        }

        assertEquals(
                CommandExecutionIneligibilityReason
                        .values().length,
                messages.size()
        );
    }

    // ========================================================
    // E. Exception cause protection
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldNotContainOriginalExceptionCause(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                exceptionFor(reason);

        assertNull(exception.getCause());
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldRejectSubsequentCauseInitialization(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                exceptionFor(reason);

        RuntimeException sensitiveCause =
                new RuntimeException(
                        "CONFIDENTIAL_LEASE_TOKEN"
                );

        assertThrows(
                IllegalStateException.class,
                () -> exception.initCause(
                        sensitiveCause
                )
        );

        assertNull(exception.getCause());

        assertSame(
                reason,
                exception.reason()
        );

        assertEquals(
                MESSAGE_PREFIX + reason.name(),
                exception.getMessage()
        );

        assertFalse(
                exception.toString().contains(
                        "CONFIDENTIAL_LEASE_TOKEN"
                )
        );
    }

    @Test
    void shouldRejectSubsequentNullCauseInitialization() {

        CommandExecutionIneligibilityException exception =
                exceptionFor(
                        CommandExecutionIneligibilityReason
                                .LEASE_EXPIRED
                );

        assertThrows(
                IllegalStateException.class,
                () -> exception.initCause(null)
        );

        assertNull(exception.getCause());
    }

    // ========================================================
    // F. Exception hierarchy and class contract
    // ========================================================

    @Test
    void shouldExtendCheckedException() {

        assertEquals(
                Exception.class,
                CommandExecutionIneligibilityException
                        .class.getSuperclass()
        );

        assertFalse(
                RuntimeException.class.isAssignableFrom(
                        CommandExecutionIneligibilityException
                                .class
                )
        );
    }

    @Test
    void shouldBeFinalExceptionClass() {

        assertTrue(
                Modifier.isFinal(
                        CommandExecutionIneligibilityException
                                .class.getModifiers()
                )
        );
    }

    @Test
    void shouldExposeOnlyReasonBasedPublicConstructor() {

        var constructors =
                CommandExecutionIneligibilityException
                        .class.getConstructors();

        assertEquals(
                1,
                constructors.length
        );

        assertArrayEquals(

                new Class<?>[] {
                        CommandExecutionIneligibilityReason
                                .class
                },

                constructors[0].getParameterTypes()
        );
    }

    @Test
    void shouldStoreReasonInFinalField()
            throws Exception {

        var field =
                CommandExecutionIneligibilityException
                        .class.getDeclaredField("reason");

        assertEquals(
                CommandExecutionIneligibilityReason.class,
                field.getType()
        );

        assertTrue(
                Modifier.isPrivate(
                        field.getModifiers()
                )
        );

        assertTrue(
                Modifier.isFinal(
                        field.getModifiers()
                )
        );

        assertFalse(
                Modifier.isStatic(
                        field.getModifiers()
                )
        );
    }

    @Test
    void shouldNotDeclareAssignmentOrCredentialFields() {

        Set<String> instanceFieldNames =
                new HashSet<>();

        Arrays.stream(
                CommandExecutionIneligibilityException
                        .class.getDeclaredFields()
        )
        .filter(
                field -> !Modifier.isStatic(
                        field.getModifiers()
                )
        )
        .forEach(
                field -> instanceFieldNames.add(
                        field.getName()
                )
        );

        assertEquals(
                Set.of("reason"),
                instanceFieldNames
        );
    }

    // ========================================================
    // G. Diagnostic output protection
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldProduceExactDiagnosticRepresentation(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                exceptionFor(reason);

        String expected =
                CommandExecutionIneligibilityException
                        .class.getName()

                        + ": "

                        + MESSAGE_PREFIX

                        + reason.name();

        assertEquals(
                expected,
                exception.toString()
        );
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldProduceSanitizedStackTrace(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException exception =
                exceptionFor(reason);

        StringWriter buffer =
                new StringWriter();

        try (PrintWriter writer =
                     new PrintWriter(buffer)) {

            exception.printStackTrace(writer);
        }

        String diagnostic =
                buffer.toString();

        assertTrue(
                diagnostic.startsWith(
                        exception.toString()
                )
        );

        assertTrue(
                diagnostic.contains(
                        MESSAGE_PREFIX + reason.name()
                )
        );

        assertFalse(
                diagnostic.contains("Caused by:")
        );

        assertFalse(
                diagnostic.contains("Suppressed:")
        );

        assertNull(exception.getCause());

        assertEquals(
                0,
                exception.getSuppressed().length
        );
    }

    @Test
    void shouldNotExposeRejectedSensitiveCauseInStackTrace() {

        CommandExecutionIneligibilityException exception =
                exceptionFor(
                        CommandExecutionIneligibilityReason
                                .NODE_ID_MISMATCH
                );

        String sensitiveValue =
                "CONFIDENTIAL_NODE_CREDENTIAL";

        RuntimeException cause =
                new RuntimeException(
                        sensitiveValue
                );

        assertThrows(
                IllegalStateException.class,
                () -> exception.initCause(cause)
        );

        StringWriter buffer =
                new StringWriter();

        try (PrintWriter writer =
                     new PrintWriter(buffer)) {

            exception.printStackTrace(writer);
        }

        assertFalse(
                buffer.toString()
                        .contains(sensitiveValue)
        );

        assertNull(exception.getCause());
    }

    // ========================================================
    // H. Independent exception instances
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldCreateIndependentExceptionInstances(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException first =
                exceptionFor(reason);

        CommandExecutionIneligibilityException second =
                exceptionFor(reason);

        assertNotSame(
                first,
                second
        );

        assertSame(
                first.reason(),
                second.reason()
        );

        assertEquals(
                first.getMessage(),
                second.getMessage()
        );

        assertNull(first.getCause());

        assertNull(second.getCause());
    }

    @Test
    void shouldPreserveIndependentRejectionReasons() {

        CommandExecutionIneligibilityException first =
                exceptionFor(
                        CommandExecutionIneligibilityReason
                                .NODE_ID_MISMATCH
                );

        CommandExecutionIneligibilityException second =
                exceptionFor(
                        CommandExecutionIneligibilityReason
                                .LEASE_EXPIRED
                );

        assertSame(
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH,
                first.reason()
        );

        assertSame(
                CommandExecutionIneligibilityReason
                        .LEASE_EXPIRED,
                second.reason()
        );

        assertNotEquals(
                first.getMessage(),
                second.getMessage()
        );
    }

    // ========================================================
    // I. Checked exception propagation
    // ========================================================

    private static void propagate(
            CommandExecutionIneligibilityException exception
    ) throws CommandExecutionIneligibilityException {

        throw exception;
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldPropagateOriginalException(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException expected =
                exceptionFor(reason);

        CommandExecutionIneligibilityException actual =
                assertThrows(
                        CommandExecutionIneligibilityException
                                .class,
                        () -> propagate(expected)
                );

        assertSame(
                expected,
                actual
        );

        assertSame(
                reason,
                actual.reason()
        );

        assertEquals(
                MESSAGE_PREFIX + reason.name(),
                actual.getMessage()
        );
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldPreserveReasonWhenCaughtAsCheckedException(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityException expected =
                exceptionFor(reason);

        Exception caught =
                assertThrows(
                        Exception.class,
                        () -> propagate(expected)
                );

        CommandExecutionIneligibilityException actual =
                assertInstanceOf(
                        CommandExecutionIneligibilityException
                                .class,
                        caught
                );

        assertSame(
                reason,
                actual.reason()
        );

        assertSame(
                expected,
                actual
        );
    }
}