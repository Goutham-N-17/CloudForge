package com.cloudforge.agent.heartbeat;

import com.cloudforge.agent.dto.AgentHeartbeatRequest;
import com.cloudforge.agent.dto.AgentHeartbeatResponse;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.resource.ResourceCollector;
import com.cloudforge.agent.resource.ResourceSnapshot;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;

public final class HeartbeatLoop {

        @FunctionalInterface
        public interface HeartbeatClient {

                AgentHeartbeatResponse send(
                                AgentIdentity identity,
                                AgentHeartbeatRequest request) throws HeartbeatException, InterruptedException;
        }

        @FunctionalInterface
        public interface SequenceAllocator {

                long reserveNext(
                                AgentIdentity identity) throws IOException;
        }

        @FunctionalInterface
        public interface Sleeper {

                void sleep(Duration duration)
                                throws InterruptedException;
        }

        private final AgentIdentity identity;

        private final ResourceCollector resourceCollector;

        private final SequenceAllocator sequenceAllocator;

        private final HeartbeatClient heartbeatClient;

        private final HeartbeatRetryPolicy retryPolicy;

        private final Sleeper sleeper;

        private final Consumer<String> logger;

        private final Consumer<AgentHeartbeatResponse> acceptedHeartbeatListener;

        public HeartbeatLoop(
                        AgentIdentity identity,
                        ResourceCollector resourceCollector,
                        SequenceAllocator sequenceAllocator,
                        HeartbeatClient heartbeatClient,
                        HeartbeatRetryPolicy retryPolicy,
                        Sleeper sleeper,
                        Consumer<String> logger) {

                this(
                                identity,
                                resourceCollector,
                                sequenceAllocator,
                                heartbeatClient,
                                retryPolicy,
                                sleeper,
                                logger,
                                response -> {
                                        // Existing callers do not require
                                        // heartbeat acceptance notifications.
                                });
        }

        public HeartbeatLoop(
                        AgentIdentity identity,
                        ResourceCollector resourceCollector,
                        SequenceAllocator sequenceAllocator,
                        HeartbeatClient heartbeatClient,
                        HeartbeatRetryPolicy retryPolicy,
                        Sleeper sleeper,
                        Consumer<String> logger,
                        Consumer<AgentHeartbeatResponse> acceptedHeartbeatListener) {

                this.identity = Objects.requireNonNull(identity);

                this.resourceCollector = Objects.requireNonNull(resourceCollector);

                this.sequenceAllocator = Objects.requireNonNull(sequenceAllocator);

                this.heartbeatClient = Objects.requireNonNull(heartbeatClient);

                this.retryPolicy = Objects.requireNonNull(retryPolicy);

                this.sleeper = Objects.requireNonNull(sleeper);

                this.logger = Objects.requireNonNull(logger);

                this.acceptedHeartbeatListener = Objects.requireNonNull(
                                acceptedHeartbeatListener,
                                "Heartbeat acceptance listener is required");
        }

        public void run()
                        throws IOException, InterruptedException {

                int consecutiveFailures = 0;

                Duration heartbeatInterval = Duration.ofSeconds(
                                identity.heartbeatIntervalSeconds());

                logger.accept("Heartbeat loop started");

                try {

                        while (true) {

                                requireNotInterrupted();

                                ResourceSnapshot snapshot;

                                try {

                                        snapshot = resourceCollector.collectSnapshot();

                                } catch (IOException exception) {

                                        consecutiveFailures = incrementFailureCount(
                                                        consecutiveFailures);

                                        Duration retryDelay = retryPolicy.delayFor(
                                                        consecutiveFailures);

                                        logger.accept(
                                                        "Resource collection failed"
                                                                        + "; retry in "
                                                                        + retryDelay.toSeconds()
                                                                        + " seconds");

                                        sleeper.sleep(retryDelay);

                                        continue;
                                }

                                requireNotInterrupted();

                                // Persistence failures must terminate the loop.

                                long sequence = sequenceAllocator.reserveNext(identity);

                                requireNotInterrupted();

                                AgentHeartbeatRequest request = createRequest(snapshot, sequence);

                                AgentHeartbeatResponse response;

                                try {

                                        response = heartbeatClient.send(
                                                        identity,
                                                        request);

                                } catch (HeartbeatException exception) {

                                        if (!exception.isRetryable()) {

                                                logger.accept(
                                                                "Terminal heartbeat failure: "
                                                                                + exception.reason());

                                                throw exception;
                                        }

                                        consecutiveFailures = incrementFailureCount(
                                                        consecutiveFailures);

                                        Duration retryDelay = retryPolicy.delayFor(
                                                        consecutiveFailures);

                                        logger.accept(
                                                        "Heartbeat failed: "
                                                                        + exception.reason()
                                                                        + "; sequence="
                                                                        + sequence
                                                                        + "; retry in "
                                                                        + retryDelay.toSeconds()
                                                                        + " seconds");

                                        sleeper.sleep(retryDelay);

                                        continue;
                                }

                                consecutiveFailures = 0;

                                heartbeatInterval = Duration.ofSeconds(
                                                response.heartbeatIntervalSeconds());

                                logger.accept(
                                                "Heartbeat accepted"
                                                                + "; sequence="
                                                                + response.acceptedSequence()
                                                                + "; status="
                                                                + response.status()
                                                                + "; reconciliationRequired="
                                                                + response.reconciliationRequired()
                                                                + "; nextIntervalSeconds="
                                                                + heartbeatInterval.toSeconds());

                                requireNotInterrupted();

                                acceptedHeartbeatListener.accept(response);

                                requireNotInterrupted();

                                sleeper.sleep(heartbeatInterval);
                        }

                } finally {

                        logger.accept("Heartbeat loop stopped");
                }
        }

        private AgentHeartbeatRequest createRequest(
                        ResourceSnapshot snapshot,
                        long sequence) {

                return new AgentHeartbeatRequest(

                                identity.registrationEpoch(),

                                sequence,

                                snapshot.cpuUsagePercent(),

                                snapshot.memoryUsedMib(),

                                // Optional disk telemetry is deferred until
                                // registered capacity compatibility is verified.

                                null,

                                // Workload inventory is not implemented yet.

                                0);
        }

        private static int incrementFailureCount(
                        int current) {

                return current == Integer.MAX_VALUE

                                ? Integer.MAX_VALUE

                                : current + 1;
        }

        private static void requireNotInterrupted()
                        throws InterruptedException {

                if (Thread.currentThread().isInterrupted()) {

                        throw new InterruptedException(
                                        "Heartbeat loop interrupted");
                }
        }
}