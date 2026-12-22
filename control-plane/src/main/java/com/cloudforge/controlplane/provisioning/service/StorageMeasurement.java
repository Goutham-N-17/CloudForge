package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.provisioning.server.ManagedServer;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Measures the sizes of the managed databases and records them
 * next to their reservations. Nothing is enforced.
 *
 * The managed server is asked outside of any transaction of the
 * platform database; the sizes are then recorded in a short one.
 */
@Service
public class StorageMeasurement {

    private static final Logger LOGGER = LoggerFactory.getLogger(
            StorageMeasurement.class
    );

    private final ManagedServer server;

    private final StorageAccounting storage;

    private final Clock clock;

    private String problem;

    public StorageMeasurement(
            ManagedServer server,
            StorageAccounting storage,
            Clock clock
    ) {
        this.server = server;
        this.storage = storage;
        this.clock = clock;
    }

    /**
     * @return allocations whose size was recorded, or -1 if the
     *         managed server could not be measured
     */
    public synchronized int measureOnce() {

        Map<String, Long> sizes;

        try {
            sizes = server.databaseSizes();
        } catch (ManagedServerException failure) {
            // Logged once, not every cycle of an outage.
            if (!failure.getMessage().equals(problem)) {
                LOGGER.warn(
                        "Storage of managed databases cannot be measured: {}",
                        failure.getMessage()
                );
            }
            problem = failure.getMessage();
            return -1;
        }

        if (problem != null) {
            LOGGER.info("Storage of managed databases can be measured again");
            problem = null;
        }

        return storage.record(
                sizes,
                clock.instant().truncatedTo(ChronoUnit.MICROS)
        );
    }
}
