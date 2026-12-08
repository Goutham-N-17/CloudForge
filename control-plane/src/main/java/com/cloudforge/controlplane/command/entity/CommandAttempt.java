package com.cloudforge.controlplane.command.entity;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "command_attempts")
public class CommandAttempt {

        private static final Pattern LEASE_HASH_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

        @Id
        @Column(name = "id", nullable = false, updatable = false)
        private UUID id;

        @Column(name = "command_id", nullable = false, updatable = false)
        private UUID commandId;

        @Column(name = "attempt_number", nullable = false, updatable = false)
        private int attemptNumber;

        @Column(name = "registration_epoch", nullable = false, updatable = false)
        private long registrationEpoch;

        @Column(name = "lease_token_hash", nullable = false, updatable = false, length = 64)
        private String leaseTokenHash;

        @Enumerated(EnumType.STRING)
        @Column(name = "status", nullable = false, length = 20)
        private CommandAttemptStatus status;

        @Column(name = "claimed_at", nullable = false, updatable = false)
        private Instant claimedAt;

        @Column(name = "lease_expires_at", nullable = false, updatable = false)
        private Instant leaseExpiresAt;

        @Column(name = "finished_at")
        private Instant finishedAt;

        @JdbcTypeCode(SqlTypes.JSON)
        @Column(name = "result", columnDefinition = "jsonb")
        private JsonNode result;

        @Column(name = "error_code", length = 100)
        private String errorCode;

        @Column(name = "error_message", length = 1024)
        private String errorMessage;

        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt;

        @Version
        @Column(name = "version", nullable = false)
        private long version;

        // Required by JPA.

        protected CommandAttempt() {
        }

        private CommandAttempt(
                        UUID id,
                        UUID commandId,
                        int attemptNumber,
                        long registrationEpoch,
                        String leaseTokenHash,
                        Instant claimedAt,
                        Instant leaseExpiresAt) {

                this.id = Objects.requireNonNull(id);

                this.commandId = Objects.requireNonNull(commandId);

                if (attemptNumber < 1
                                || attemptNumber > CommandLimits.MAX_ATTEMPTS) {

                        throw new IllegalArgumentException(
                                        "Invalid command attempt number");
                }

                if (registrationEpoch <= 0) {

                        throw new IllegalArgumentException(
                                        "Invalid registration epoch");
                }

                if (leaseTokenHash == null
                                || !LEASE_HASH_PATTERN
                                                .matcher(leaseTokenHash)
                                                .matches()) {

                        throw new IllegalArgumentException(
                                        "Invalid lease token hash");
                }

                this.claimedAt = normalizeTime(claimedAt);

                this.leaseExpiresAt = normalizeTime(leaseExpiresAt);

                if (!this.leaseExpiresAt.isAfter(
                                this.claimedAt)) {

                        throw new IllegalArgumentException(
                                        "Lease expiration must follow claim time");
                }

                this.attemptNumber = attemptNumber;

                this.registrationEpoch = registrationEpoch;

                this.leaseTokenHash = leaseTokenHash;

                this.status = CommandAttemptStatus.CLAIMED;

                this.finishedAt = null;

                this.result = null;

                this.errorCode = null;

                this.errorMessage = null;

                this.updatedAt = this.claimedAt;

                this.version = 0;
        }

        public static CommandAttempt createClaimed(
                        UUID id,
                        UUID commandId,
                        int attemptNumber,
                        long registrationEpoch,
                        String leaseTokenHash,
                        Instant claimedAt,
                        Instant leaseExpiresAt) {

                return new CommandAttempt(
                                id,
                                commandId,
                                attemptNumber,
                                registrationEpoch,
                                leaseTokenHash,
                                claimedAt,
                                leaseExpiresAt);
        }

        private static Instant normalizeTime(
                        Instant value) {

                return Objects.requireNonNull(value)
                                .truncatedTo(ChronoUnit.MICROS);
        }

        public boolean isTerminal() {

                return status.isTerminal();
        }

        public boolean isActive() {

                return status.isActive();
        }

        public boolean isLeaseExpiredAt(Instant now) {

                return !normalizeTime(now)
                                .isBefore(leaseExpiresAt);
        }

        public boolean hasValidLeaseAt(Instant now) {

                Instant currentTime = normalizeTime(now);

                return status == CommandAttemptStatus.CLAIMED
                                && !currentTime.isBefore(claimedAt)
                                && currentTime.isBefore(leaseExpiresAt);
        }

        public boolean matchesRegistrationEpoch(
                        long epoch) {

                return registrationEpoch == epoch;
        }

        // ========================================================
        // Execution attempt lifecycle transitions
        // ========================================================

        /**
         * Completes an execution attempt successfully.
         *
         * The result must be a JSON object and must arrive
         * before the execution lease expires.
         */
        public void markSucceeded(
                        JsonNode executionResult,
                        Instant now) {

                Instant transitionTime = validateTransitionTime(now);

                requireClaimed();

                requireValidLease(transitionTime);

                if (executionResult == null
                                || !executionResult.isObject()) {

                        throw new IllegalArgumentException(
                                        "Execution result must be a JSON object");
                }

                JsonNode resultCopy = executionResult.deepCopy();

                this.result = resultCopy;

                this.errorCode = null;

                this.errorMessage = null;

                complete(
                                CommandAttemptStatus.SUCCEEDED,
                                transitionTime);
        }

        /**
         * Records a definitive execution failure.
         *
         * Failure reporting requires a valid lease and
         * a nonblank error code.
         */
        public void markFailed(
                        String code,
                        String message,
                        JsonNode executionResult,
                        Instant now) {

                Instant transitionTime = validateTransitionTime(now);

                requireClaimed();

                requireValidLease(transitionTime);

                String validatedCode = validateErrorCode(code);

                String validatedMessage = validateErrorMessage(message);

                JsonNode resultCopy = validateOptionalResult(executionResult);

                this.result = resultCopy;

                this.errorCode = validatedCode;

                this.errorMessage = validatedMessage;

                complete(
                                CommandAttemptStatus.FAILED,
                                transitionTime);
        }

        /**
         * Marks an execution lease as expired.
         *
         * Lease expiration does not establish that remote
         * execution has actually stopped.
         */
        public void markLeaseExpired(Instant now) {

                Instant transitionTime = validateTransitionTime(now);

                requireClaimed();

                if (!isLeaseExpiredAt(transitionTime)) {

                        throw new IllegalStateException(
                                        "Execution lease has not expired");
                }

                this.result = null;

                this.errorCode = "LEASE_EXPIRED";

                this.errorMessage = "Execution lease deadline reached";

                complete(
                                CommandAttemptStatus.LEASE_EXPIRED,
                                transitionTime);
        }

        /**
         * Cancels an active execution attempt.
         *
         * The coordinating service must independently
         * establish that cancellation is safe.
         */
        public void cancel(Instant now) {

                Instant transitionTime = validateTransitionTime(now);

                requireClaimed();

                requireValidLease(transitionTime);

                this.result = null;

                this.errorCode = "ATTEMPT_CANCELLED";

                this.errorMessage = null;

                complete(
                                CommandAttemptStatus.CANCELLED,
                                transitionTime);
        }

        // ========================================================
        // Internal lifecycle validation
        // ========================================================

        private Instant validateTransitionTime(Instant now) {

                Instant transitionTime = normalizeTime(now);

                if (transitionTime.isBefore(updatedAt)) {

                        throw new IllegalArgumentException(
                                        "Attempt transition cannot precede last update");
                }

                return transitionTime;
        }

        private void requireClaimed() {

                if (status != CommandAttemptStatus.CLAIMED) {

                        throw new IllegalStateException(
                                        "Illegal attempt transition from " + status);
                }
        }

        private void requireValidLease(Instant now) {

                if (!hasValidLeaseAt(now)) {

                        throw new IllegalStateException(
                                        "Execution lease is not valid");
                }
        }

        private static String validateErrorCode(String code) {

                if (code == null) {

                        throw new IllegalArgumentException(
                                        "Execution error code is required");
                }

                String normalized = code.strip();

                if (normalized.isEmpty()
                                || normalized.length() > CommandLimits.MAX_ERROR_CODE_LENGTH
                                || containsControlCharacters(normalized)) {

                        throw new IllegalArgumentException(
                                        "Invalid execution error code");
                }

                return normalized;
        }

        private static String validateErrorMessage(
                        String message) {

                if (message == null) {
                        return null;
                }

                String normalized = message.strip();

                if (normalized.isEmpty()
                                || normalized.length() > CommandLimits.MAX_ERROR_MESSAGE_LENGTH
                                || containsControlCharacters(normalized)) {

                        throw new IllegalArgumentException(
                                        "Invalid execution error message");
                }

                return normalized;
        }

        private static boolean containsControlCharacters(
                        String value) {

                return value.codePoints()
                                .anyMatch(Character::isISOControl);
        }

        private static JsonNode validateOptionalResult(
                        JsonNode executionResult) {

                if (executionResult == null) {
                        return null;
                }

                if (!executionResult.isObject()) {

                        throw new IllegalArgumentException(
                                        "Execution result must be a JSON object");
                }

                return executionResult.deepCopy();
        }

        private void complete(
                        CommandAttemptStatus terminalStatus,
                        Instant transitionTime) {

                if (!terminalStatus.isTerminal()) {

                        throw new IllegalArgumentException(
                                        "Completion requires a terminal attempt status");
                }

                this.status = terminalStatus;

                this.finishedAt = transitionTime;

                this.updatedAt = transitionTime;
        }

        public UUID getId() {

                return id;
        }

        public UUID getCommandId() {

                return commandId;
        }

        public int getAttemptNumber() {

                return attemptNumber;
        }

        public long getRegistrationEpoch() {

                return registrationEpoch;
        }

        public String getLeaseTokenHash() {

                return leaseTokenHash;
        }

        public CommandAttemptStatus getStatus() {

                return status;
        }

        public Instant getClaimedAt() {

                return claimedAt;
        }

        public Instant getLeaseExpiresAt() {

                return leaseExpiresAt;
        }

        public Instant getFinishedAt() {

                return finishedAt;
        }

        public JsonNode getResult() {

                return result == null
                                ? null
                                : result.deepCopy();
        }

        public String getErrorCode() {

                return errorCode;
        }

        public String getErrorMessage() {

                return errorMessage;
        }

        public Instant getUpdatedAt() {

                return updatedAt;
        }

        public long getVersion() {

                return version;
        }
}