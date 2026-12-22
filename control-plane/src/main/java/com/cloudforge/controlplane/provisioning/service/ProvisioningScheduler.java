package com.cloudforge.controlplane.provisioning.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the provisioning worker at a fixed delay on its own thread.
 */
@Component
@ConditionalOnWebApplication(
        type = ConditionalOnWebApplication.Type.SERVLET
)
@ConditionalOnProperty(
        prefix = "cloudforge.provisioning",
        name = {"enabled", "worker.enabled"},
        havingValue = "true"
)
public class ProvisioningScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger(
            ProvisioningScheduler.class
    );

    private final ProvisioningWorker worker;

    public ProvisioningScheduler(ProvisioningWorker worker) {
        this.worker = worker;
    }

    @Scheduled(
            scheduler = "provisioningTaskScheduler",
            fixedDelayString =
                    "${cloudforge.provisioning.worker.interval-ms}",
            initialDelayString =
                    "${cloudforge.provisioning.worker.interval-ms}"
    )
    public void provision() {
        try {
            worker.runOnce();
        } catch (RuntimeException exception) {
            // Keeps later cycles running.
            LOGGER.error(
                    "Provisioning cycle failed: exception={}",
                    exception.getClass().getSimpleName()
            );
        }
    }
}
