package com.cloudforge.controlplane.config;

import jakarta.validation.constraints.Min;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Resources of every node that are kept free for its operating
 * system, Docker and the Agent.
 */
@Validated
@ConfigurationProperties(prefix = "cloudforge.workload")
public record WorkloadProperties(

        @Min(0)
        int headroomCpuMillicores,

        @Min(0)
        long headroomMemoryMib

) {
}
