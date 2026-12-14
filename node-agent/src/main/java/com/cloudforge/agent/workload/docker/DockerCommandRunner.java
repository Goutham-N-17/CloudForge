package com.cloudforge.agent.workload.docker;

import java.time.Duration;
import java.util.List;

/**
 * Executes one Docker command and reports how it ended.
 *
 * Separates container lifecycle rules from process handling
 * so that each can be tested independently.
 */
@FunctionalInterface
interface DockerCommandRunner {

    /**
     * Runs Docker with the supplied arguments.
     *
     * Each list element reaches Docker as exactly one
     * argument. No shell interprets the values.
     *
     * @param arguments arguments following the executable
     * @param timeout positive execution time limit
     *
     * @return non-null description of the execution
     *
     * @throws InterruptedException if the caller is interrupted
     */
    DockerCommandResult run(
            List<String> arguments,
            Duration timeout
    ) throws InterruptedException;
}
