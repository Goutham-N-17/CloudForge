package com.cloudforge.broker.config;

import java.util.Arrays;
import java.util.Optional;

/**
 * When the broker confirms a publish request.
 */
public enum SyncPolicy {

    /**
     * After the records are written and forced to the storage device.
     * Confirmed records survive a crash of the broker process and of
     * the operating system.
     */
    ALWAYS("always"),

    /**
     * After the records are written to the file, before they are
     * forced to the device. Confirmed records survive a crash of the
     * broker process but can be lost when the operating system stops
     * or power fails.
     */
    OS("os");

    private final String configName;

    SyncPolicy(String configName) {
        this.configName = configName;
    }

    /** The value of the policy in CLOUDFORGE_BROKER_SYNC. */
    public String configName() {
        return configName;
    }

    /** The policy with the given configuration value, matched exactly. */
    public static Optional<SyncPolicy> fromConfigName(String value) {
        return Arrays.stream(values()).filter(policy -> policy.configName.equals(value)).findFirst();
    }
}
