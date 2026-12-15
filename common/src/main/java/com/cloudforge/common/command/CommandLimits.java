package com.cloudforge.common.command;

import com.cloudforge.common.enums.CommandType;

import java.time.Duration;

public final class CommandLimits {

    public static final int MIN_PRIORITY = 0;

    public static final int MAX_PRIORITY = 100;

    public static final int DEFAULT_PRIORITY = 0;

    public static final int MIN_ATTEMPTS = 1;

    public static final int MAX_ATTEMPTS = 10;

    public static final int DEFAULT_MAX_ATTEMPTS = 3;

    public static final int PAYLOAD_VERSION_1 = 1;

    public static final int LEASE_TOKEN_BYTES = 32;

    public static final int LEASE_TOKEN_HASH_LENGTH = 64;

    public static final int MAX_ERROR_CODE_LENGTH = 100;

    public static final int MAX_ERROR_MESSAGE_LENGTH = 1024;

    // ========================================================
    // Command creation limits
    // ========================================================

    public static final int MAX_PAYLOAD_BYTES = 16 * 1024;

    /**
     * Maximum serialized UTF-8 size of a non-null
     * command execution result JSON object.
     */
    public static final int MAX_RESULT_BYTES = 16 * 1024;

    /**
     * Maximum raw HTTP request body size accepted
     * for command result submission.
     *
     * Includes execution result, attempt identity,
     * lease token and error information.
     */
    public static final int MAX_RESULT_REQUEST_BYTES = 32 * 1024;

    /**
     * Maximum HTTP response body size accepted
     * for command result acknowledgement.
     */
    public static final int MAX_RESULT_RESPONSE_BYTES = 16 * 1024;

    public static final int MAX_NO_OP_MESSAGE_LENGTH = 1024;

    public static final Duration DEFAULT_INITIAL_DELAY = Duration.ZERO;

    public static final Duration MAX_INITIAL_DELAY = Duration.ofHours(1);

    public static final Duration MIN_COMMAND_VALIDITY = Duration.ofSeconds(1);

    public static final Duration MAX_COMMAND_VALIDITY = Duration.ofHours(24);

    public static final Duration DEFAULT_LEASE_DURATION = Duration.ofSeconds(30);

    /**
     * Lease of commands that act on a container. Covers the
     * download of an image.
     */
    public static final Duration WORKLOAD_LEASE_DURATION = Duration.ofMinutes(5);

    public static final Duration DEFAULT_COMMAND_VALIDITY = Duration.ofMinutes(5);

    /**
     * Validity of commands that act on a container. Covers
     * several attempts that may each download an image.
     */
    public static final Duration WORKLOAD_COMMAND_VALIDITY = Duration.ofMinutes(20);

    private CommandLimits() {
    }

    public static Duration leaseDuration(CommandType commandType) {

        return commandType.targetsWorkload()
                ? WORKLOAD_LEASE_DURATION
                : DEFAULT_LEASE_DURATION;
    }

    public static boolean isValidPriority(int priority) {

        return priority >= MIN_PRIORITY
                && priority <= MAX_PRIORITY;
    }

    public static boolean isValidMaxAttempts(int attempts) {

        return attempts >= MIN_ATTEMPTS
                && attempts <= MAX_ATTEMPTS;
    }

    public static boolean isSupportedPayloadVersion(int version) {

        return version == PAYLOAD_VERSION_1;
    }

    /**
     * Validates the requested initial command delay.
     */
    public static boolean isValidInitialDelay(
            Duration delay) {

        return delay != null
                && !delay.isNegative()
                && delay.compareTo(MAX_INITIAL_DELAY) <= 0
                && hasMicrosecondPrecision(delay);
    }

    /**
     * Validates the requested command validity duration.
     */
    public static boolean isValidCommandValidity(
            Duration validity) {

        return validity != null
                && validity.compareTo(MIN_COMMAND_VALIDITY) >= 0
                && validity.compareTo(MAX_COMMAND_VALIDITY) <= 0
                && hasMicrosecondPrecision(validity);
    }

    /**
     * Validates the complete command scheduling window.
     */
    public static boolean isValidSchedulingWindow(
            Duration initialDelay,
            Duration validity) {

        return isValidInitialDelay(initialDelay)
                && isValidCommandValidity(validity)
                && initialDelay.compareTo(validity) < 0;
    }

    /**
     * Validates serialized JSON payload size in UTF-8 bytes.
     */
    public static boolean isValidPayloadSize(
            int payloadBytes) {

        return payloadBytes > 0
                && payloadBytes <= MAX_PAYLOAD_BYTES;
    }

    /**
     * Returns whether a serialized non-null execution
     * result fits within the permitted byte limit.
     *
     * Null result handling belongs to the result
     * contract validator.
     */
    public static boolean isValidResultSize(
            int sizeBytes) {

        return sizeBytes > 0
                && sizeBytes <= MAX_RESULT_BYTES;
    }

    /**
     * Returns whether a serialized result submission
     * request fits within the permitted body limit.
     */
    public static boolean isValidResultRequestSize(
            int sizeBytes) {

        return sizeBytes > 0
                && sizeBytes <= MAX_RESULT_REQUEST_BYTES;
    }

    /**
     * Returns whether a result acknowledgement
     * response fits within the permitted body limit.
     */
    public static boolean isValidResultResponseSize(
            int sizeBytes) {

        return sizeBytes > 0
                && sizeBytes <= MAX_RESULT_RESPONSE_BYTES;
    }

    /**
     * Ensures durations can be represented without losing
     * precision in PostgreSQL timestamps.
     */
    private static boolean hasMicrosecondPrecision(
            Duration duration) {

        return duration.getNano() % 1000 == 0;
    }
}