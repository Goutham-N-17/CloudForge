package com.cloudforge.controlplane.command.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Periodically invokes the bounded command recovery engine.
 *
 * Scheduling is enabled only in the servlet-based
 * Control Plane application when explicitly permitted
 * by configuration.
 *
 * Individual database transactions are managed by
 * the recovery engine's transactional collaborators.
 */
@Component
@ConditionalOnWebApplication(
        type = ConditionalOnWebApplication.Type.SERVLET
)
@ConditionalOnProperty(
        prefix = "cloudforge.command.recovery",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class CommandRecoveryScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(
                    CommandRecoveryScheduler.class
            );

    private final CommandRecoveryEngine recoveryEngine;

    public CommandRecoveryScheduler(
            CommandRecoveryEngine recoveryEngine
    ) {

        this.recoveryEngine =
                Objects.requireNonNull(recoveryEngine);
    }

    /**
     * Executes one bounded recovery cycle.
     *
     * Fixed delay prevents scheduled invocations
     * from overlapping on this scheduler.
     */
    @Scheduled(
            scheduler = "commandRecoveryTaskScheduler",
            fixedDelayString =
                    "${cloudforge.command.recovery.interval-ms:5000}",
            initialDelayString =
                    "${cloudforge.command.recovery.initial-delay-ms:5000}"
    )
    public void recoverCommands() {

        try {

            recoveryEngine.runOnce();

        } catch (RuntimeException exception) {

            // Protect subsequent recovery cycles from
            // unexpected engine-level failures.

            log.error(
                    "Command recovery cycle failed: exception={}",
                    exception.getClass().getSimpleName()
            );
        }
    }
}