package com.cloudforge.gateway.balance;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * The balancing strategies a gateway can be configured with.
 */
public enum BalancingMode {

    ROUND_ROBIN("round-robin", RoundRobinStrategy::new),
    ACTIVE_BACKUP("active-backup", ActiveBackupStrategy::new);

    private final String configName;
    private final Supplier<BalancingStrategy> factory;

    BalancingMode(String configName, Supplier<BalancingStrategy> factory) {
        this.configName = configName;
        this.factory = factory;
    }

    /** The value of the mode in the configuration. */
    public String configName() {
        return configName;
    }

    public BalancingStrategy newStrategy() {
        return factory.get();
    }

    /**
     * Reads a configured mode.
     *
     * @throws IllegalArgumentException for any other value
     */
    public static BalancingMode fromConfig(String value) {

        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);

        return Arrays.stream(values())
                .filter(mode -> mode.configName.equals(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Balancing mode must be round-robin or active-backup"));
    }
}
