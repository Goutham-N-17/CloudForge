
package com.cloudforge.controlplane.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;


@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnWebApplication(
        type = ConditionalOnWebApplication.Type.SERVLET
)
public class SchedulingConfiguration {

    @Bean(name = "nodeHealthTaskScheduler")
    @ConditionalOnProperty(
            prefix = "cloudforge.node.health-monitor",
            name = "enabled",
            havingValue = "true"
    )
    public ThreadPoolTaskScheduler nodeHealthTaskScheduler() {

        return createScheduler(
                "cloudforge-health-"
        );
    }


    @Bean(name = "metricRetentionTaskScheduler")
    @ConditionalOnProperty(
            prefix = "cloudforge.node.metric-retention",
            name = "enabled",
            havingValue = "true"
    )
    public ThreadPoolTaskScheduler metricRetentionTaskScheduler() {

        return createScheduler(
                "cloudforge-retention-"
        );
    }

        /**
     * Dedicated scheduler for command lease recovery
     * and pending command expiration.
     */
    @Bean(name = "commandRecoveryTaskScheduler")
    @ConditionalOnProperty(
            prefix = "cloudforge.command.recovery",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true
    )
    public ThreadPoolTaskScheduler commandRecoveryTaskScheduler() {

        return createScheduler(
                "cloudforge-command-recovery-"
        );
    }

    /**
     * Dedicated scheduler for the provisioning of managed
     * databases, which waits for another PostgreSQL instance.
     */
    @Bean(name = "provisioningTaskScheduler")
    @ConditionalOnProperty(
            prefix = "cloudforge.provisioning",
            name = {"enabled", "worker.enabled"},
            havingValue = "true"
    )
    public ThreadPoolTaskScheduler provisioningTaskScheduler() {

        return createScheduler(
                "cloudforge-provisioning-"
        );
    }

    /**
     * Dedicated scheduler for the samples of the state of the
     * platform that the metrics report.
     */
    @Bean(name = "monitoringTaskScheduler")
    @ConditionalOnProperty(
            prefix = "cloudforge.monitoring",
            name = "state-enabled",
            havingValue = "true"
    )
    public ThreadPoolTaskScheduler monitoringTaskScheduler() {

        return createScheduler(
                "cloudforge-monitoring-"
        );
    }

    /**
     * Dedicated scheduler for the deletion of audit events after
     * their retention.
     */
    @Bean(name = "auditTaskScheduler")
    @ConditionalOnProperty(
            prefix = "cloudforge.audit",
            name = "retention-enabled",
            havingValue = "true"
    )
    public ThreadPoolTaskScheduler auditTaskScheduler() {

        return createScheduler(
                "cloudforge-audit-"
        );
    }

    private ThreadPoolTaskScheduler createScheduler(
            String threadNamePrefix
    ) {

        ThreadPoolTaskScheduler scheduler =
                new ThreadPoolTaskScheduler();

        scheduler.setPoolSize(1);

        scheduler.setThreadNamePrefix(
                threadNamePrefix
        );

        scheduler.setRemoveOnCancelPolicy(true);

        scheduler.setWaitForTasksToCompleteOnShutdown(
                true
        );

        scheduler.setAwaitTerminationSeconds(10);

        scheduler.setContinueExistingPeriodicTasksAfterShutdownPolicy(
                false
        );

        scheduler.setExecuteExistingDelayedTasksAfterShutdownPolicy(
                false
        );

        return scheduler;
    }
}
