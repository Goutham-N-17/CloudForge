package com.cloudforge.common.command;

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

    public static final Duration DEFAULT_LEASE_DURATION =
            Duration.ofSeconds(30);

    public static final Duration DEFAULT_COMMAND_VALIDITY =
            Duration.ofMinutes(5);

    private CommandLimits() {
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
}