package com.cloudforge.broker;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.config.BrokerConfig;
import com.cloudforge.broker.http.ApiDispatcher;
import com.cloudforge.broker.http.BrokerApi;
import com.cloudforge.broker.http.BrokerServer;
import com.cloudforge.broker.http.ErrorResponses;
import com.cloudforge.broker.http.MetricsEndpoint;
import com.cloudforge.broker.group.GroupOffsets;
import com.cloudforge.broker.http.FetchResource;
import com.cloudforge.broker.http.GroupResource;
import com.cloudforge.broker.http.RecordResource;
import com.cloudforge.broker.http.TopicResource;
import com.cloudforge.broker.log.PartitionLogs;
import com.cloudforge.broker.metrics.BrokerMetrics;
import com.cloudforge.broker.partition.PartitionSelector;
import com.cloudforge.broker.storage.StorageException;
import com.cloudforge.broker.storage.StorageRoot;
import com.cloudforge.broker.topic.TopicRegistry;

import java.io.IOException;
import java.io.PrintStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Entry point of the broker process.
 *
 * <p>The broker reads its configuration, locks its data directory,
 * reads its topics, opens and checks every partition log and then
 * listens. Invalid configuration ends the process with exit code 2
 * before anything is opened; storage that cannot be used or a
 * listener that cannot be bound end it with exit code 3. On SIGTERM
 * the listener stops first, then the partition logs are closed and
 * the data directory is released last.
 */
public final class BrokerApplication {

    static final int EXIT_INVALID_CONFIGURATION = 2;
    static final int EXIT_START_FAILED = 3;

    static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(2);

    private BrokerApplication() {
    }

    public static void main(String[] args) throws InterruptedException {

        Consumer<String> log = logTo(System.out);

        Optional<BrokerConfig> config = configure(System.getenv(), System.err);

        if (config.isEmpty()) {
            System.exit(EXIT_INVALID_CONFIGURATION);
            return;
        }

        StorageRoot storage;
        TopicRegistry topics;
        PartitionLogs partitions;
        GroupOffsets offsets;

        try {
            storage = openStorage(config.get(), log);
        } catch (StorageException exception) {
            System.err.println("Broker storage could not be opened: " + exception.getMessage());
            System.exit(EXIT_START_FAILED);
            return;
        }

        try {
            topics = openTopics(config.get(), storage, log);
            partitions = openPartitions(config.get(), topics, log);
        } catch (StorageException exception) {
            storage.close();
            System.err.println("Broker storage could not be opened: " + exception.getMessage());
            System.exit(EXIT_START_FAILED);
            return;
        }

        try {
            offsets = openOffsets(config.get(), storage, log);
        } catch (StorageException exception) {
            partitions.close();
            storage.close();
            System.err.println("Broker storage could not be opened: " + exception.getMessage());
            System.exit(EXIT_START_FAILED);
            return;
        }

        BrokerMetrics metrics = new BrokerMetrics();
        Optional<MetricsEndpoint> endpoint =
                metricsEndpoint(System.getenv(), metrics, topics, partitions, System.err, log);

        if (endpoint.isEmpty()) {
            offsets.close();
            partitions.close();
            storage.close();
            System.exit(EXIT_INVALID_CONFIGURATION);
            return;
        }

        BrokerServer server;

        try {
            server = start(config.get(), api(config.get(), topics, partitions, offsets, metrics), log,
                    partitions::unavailableCount, endpoint, metrics);
        } catch (IOException exception) {
            offsets.close();
            partitions.close();
            storage.close();
            System.err.println("Broker could not listen on "
                    + config.get().listenAddress() + ": " + exception.getClass().getSimpleName());
            System.exit(EXIT_START_FAILED);
            return;
        }

        CountDownLatch stopped = new CountDownLatch(1);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.accept("Broker stopping");
            server.close();
            offsets.close();
            partitions.close();
            storage.close();
            log.accept("Broker stopped");
            stopped.countDown();
        }, "cloudforge-broker-shutdown"));

        stopped.await();
    }

    /**
     * Reads the configuration and reports a single line when it is
     * invalid. The message never contains a configured value.
     */
    static Optional<BrokerConfig> configure(Map<String, String> environment, PrintStream err) {

        try {
            return Optional.of(BrokerConfig.fromEnvironment(environment));
        } catch (IllegalArgumentException exception) {
            err.println("Invalid broker configuration: " + exception.getMessage());
            return Optional.empty();
        }
    }

    static StorageRoot openStorage(BrokerConfig config, Consumer<String> log) throws StorageException {

        StorageRoot storage = StorageRoot.open(config.dataDirectory());

        log.accept("Broker storage locked, sync policy " + config.sync().configName());

        if (!config.hasAdmin()) {
            log.accept("No administrator token hash is configured; topics cannot be created");
        }

        if (config.clients().isEmpty()) {
            log.accept("No client is configured; records cannot be published or read");
        }

        return storage;
    }

    /**
     * Reads the topics of the locked storage. The log names counts
     * only, never topic names of clients that are not configured.
     */
    static TopicRegistry openTopics(BrokerConfig config, StorageRoot storage, Consumer<String> log)
            throws StorageException {

        TopicRegistry topics = TopicRegistry.open(
                storage, config.limits(), config.clients().keySet(), Clock.systemUTC(), log);

        log.accept("Topics loaded: " + topics.topicCount() + " topics with "
                + topics.totalPartitions() + " partitions");

        long withoutOwner = topics.topicsWithoutConfiguredOwner();

        if (withoutOwner > 0) {
            log.accept(withoutOwner + " topics belong to clients that are not configured");
        }

        return topics;
    }

    /**
     * Opens and checks the log of every partition. A damaged log is
     * quarantined and left unchanged; the broker still starts.
     */
    static PartitionLogs openPartitions(BrokerConfig config, TopicRegistry topics, Consumer<String> log)
            throws StorageException {

        long started = System.nanoTime();
        PartitionLogs partitions = PartitionLogs.open(topics, config.limits(), config.sync(), Clock.systemUTC(), log);
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;

        log.accept("Partition logs opened: " + partitions.openCount() + " with " + partitions.indexEntries()
                + " offset index entries in " + elapsedMillis + " ms");

        long quarantined = partitions.quarantinedCount();

        if (quarantined > 0) {
            log.accept(quarantined + " partitions are quarantined");
        }

        return partitions;
    }

    /**
     * Replays the consumer-group offsets journal. A damaged journal
     * stops the start, as damaged topic metadata does.
     */
    static GroupOffsets openOffsets(BrokerConfig config, StorageRoot storage, Consumer<String> log)
            throws StorageException {

        GroupOffsets offsets = GroupOffsets.open(storage.directory(), config.limits(), Clock.systemUTC(), log);

        log.accept("Consumer-group offsets loaded: " + offsets.scopeCount() + " groups and topics in "
                + offsets.journalBytes() + " bytes");

        return offsets;
    }

    /**
     * The metrics endpoint for the monitoring token hash in the
     * environment, or none and a single line when the hash is invalid.
     * The message never contains the configured value.
     */
    static Optional<MetricsEndpoint> metricsEndpoint(
            Map<String, String> environment,
            BrokerMetrics metrics,
            TopicRegistry topics,
            PartitionLogs partitions,
            PrintStream err,
            Consumer<String> log
    ) {
        try {
            MetricsEndpoint endpoint = MetricsEndpoint.fromEnvironment(
                    environment,
                    inFlight -> metrics.render(topics.topicCount(), topics.totalPartitions(),
                            partitions.unavailableCount(), inFlight),
                    errors(metrics));

            if (!endpoint.hasToken()) {
                log.accept("No monitoring token is configured; the metrics refuse all requests");
            }

            return Optional.of(endpoint);
        } catch (IllegalArgumentException exception) {
            err.println("Invalid broker configuration: " + exception.getMessage());
            return Optional.empty();
        }
    }

    /** Error responses that count every error they send. */
    static ErrorResponses errors(BrokerMetrics metrics) {
        return new ErrorResponses(Clock.systemUTC(), metrics::error);
    }

    /** The API resources of the broker. */
    static ApiDispatcher api(BrokerConfig config, TopicRegistry topics, PartitionLogs partitions,
                             GroupOffsets offsets) {
        return api(config, topics, partitions, offsets, new BrokerMetrics());
    }

    static ApiDispatcher api(BrokerConfig config, TopicRegistry topics, PartitionLogs partitions,
                             GroupOffsets offsets, BrokerMetrics metrics) {
        ErrorResponses errors = errors(metrics);
        return new BrokerApi(List.of(
                new TopicResource(topics, errors),
                new RecordResource(topics, new PartitionSelector(), partitions, config.limits(), errors),
                new FetchResource(topics, partitions, config.limits(), errors),
                new GroupResource(topics, offsets, partitions, errors)));
    }

    static BrokerServer start(BrokerConfig config, ApiDispatcher dispatcher, Consumer<String> log)
            throws IOException {
        return start(config, dispatcher, log, () -> 0);
    }

    /**
     * Starts the listener. Its health reports DEGRADED while any
     * partition refuses appends.
     */
    static BrokerServer start(BrokerConfig config, ApiDispatcher dispatcher, Consumer<String> log,
                              LongSupplier unavailablePartitions) throws IOException {
        return start(config, dispatcher, log, unavailablePartitions, Optional.empty(), new BrokerMetrics());
    }

    static BrokerServer start(BrokerConfig config, ApiDispatcher dispatcher, Consumer<String> log,
                              LongSupplier unavailablePartitions, Optional<MetricsEndpoint> metricsEndpoint,
                              BrokerMetrics metrics) throws IOException {

        Objects.requireNonNull(config, "Configuration is required");

        BrokerServer server = BrokerServer.start(
                config.listenAddress(),
                config.limits().maxConcurrentRequests(),
                new BrokerAuthenticator(config.adminTokenHash(), config.clients()),
                dispatcher,
                errors(metrics),
                log,
                SHUTDOWN_GRACE,
                unavailablePartitions,
                metricsEndpoint,
                metrics::request
        );

        log.accept("Broker listening on " + server.address().getAddress().getHostAddress()
                + ":" + server.address().getPort());

        return server;
    }

    static Consumer<String> logTo(PrintStream out) {
        return message -> out.println(Instant.now() + " " + message);
    }
}
