package com.cloudforge.controlplane.monitoring.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Samples the state of the platform at a fixed delay on its own
 * thread.
 */
@Component
@ConditionalOnWebApplication(
        type = ConditionalOnWebApplication.Type.SERVLET
)
@ConditionalOnProperty(
        prefix = "cloudforge.monitoring",
        name = "state-enabled",
        havingValue = "true"
)
public class MonitoringScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger(
            MonitoringScheduler.class
    );

    private final OperationalStateSampler sampler;

    public MonitoringScheduler(OperationalStateSampler sampler) {
        this.sampler = sampler;
    }

    @Scheduled(
            scheduler = "monitoringTaskScheduler",
            fixedDelayString = "${cloudforge.monitoring.state-refresh-ms}"
    )
    public void sample() {
        try {
            sampler.sampleOnce();
        } catch (RuntimeException exception) {
            // Keeps later samples running.
            LOGGER.error(
                    "State sample failed: exception={}",
                    exception.getClass().getSimpleName()
            );
        }
    }
}
