package com.cloudforge.broker.config;

import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.model.ResourceName;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Validated configuration of the broker process.
 *
 * <p>Values come from environment variables. Every value except the
 * data directory has a safe default, and an invalid value stops the
 * broker before it opens its storage or accepts a connection. Error
 * messages name the variable but never repeat its value.
 *
 * <p>The broker is configured with SHA-256 hashes of the
 * administrator and client tokens only. Without an administrator
 * hash no topic can be created; without client hashes no record can
 * be published or read.
 */
public record BrokerConfig(
        InetSocketAddress listenAddress,
        Path dataDirectory,
        SyncPolicy sync,
        Optional<TokenHash> adminTokenHash,
        Map<ResourceName, TokenHash> clients,
        BrokerLimits limits
) {

    public static final String HOST = "CLOUDFORGE_BROKER_HOST";
    public static final String PORT = "CLOUDFORGE_BROKER_PORT";
    public static final String DATA_DIR = "CLOUDFORGE_BROKER_DATA_DIR";
    public static final String SYNC = "CLOUDFORGE_BROKER_SYNC";
    public static final String ADMIN_TOKEN_HASH = "CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH";
    public static final String CLIENTS = "CLOUDFORGE_BROKER_CLIENTS";
    public static final String MAX_VALUE_BYTES = "CLOUDFORGE_BROKER_MAX_VALUE_BYTES";
    public static final String MAX_KEY_BYTES = "CLOUDFORGE_BROKER_MAX_KEY_BYTES";
    public static final String MAX_BATCH_RECORDS = "CLOUDFORGE_BROKER_MAX_BATCH_RECORDS";
    public static final String MAX_BATCH_BYTES = "CLOUDFORGE_BROKER_MAX_BATCH_BYTES";
    public static final String MAX_PARTITIONS_PER_TOPIC = "CLOUDFORGE_BROKER_MAX_PARTITIONS_PER_TOPIC";
    public static final String MAX_TOPICS = "CLOUDFORGE_BROKER_MAX_TOPICS";
    public static final String MAX_TOTAL_PARTITIONS = "CLOUDFORGE_BROKER_MAX_TOTAL_PARTITIONS";
    public static final String MAX_PARTITION_BYTES = "CLOUDFORGE_BROKER_MAX_PARTITION_BYTES";
    public static final String MIN_FREE_DISK_BYTES = "CLOUDFORGE_BROKER_MIN_FREE_DISK_BYTES";
    public static final String MAX_CONCURRENT_REQUESTS = "CLOUDFORGE_BROKER_MAX_CONCURRENT_REQUESTS";
    public static final String MAX_FETCH_RECORDS = "CLOUDFORGE_BROKER_MAX_FETCH_RECORDS";
    public static final String MAX_FETCH_BYTES = "CLOUDFORGE_BROKER_MAX_FETCH_BYTES";

    static final String DEFAULT_HOST = "127.0.0.1";
    static final int DEFAULT_PORT = 8091;
    static final SyncPolicy DEFAULT_SYNC = SyncPolicy.ALWAYS;

    /** Most clients in CLOUDFORGE_BROKER_CLIENTS. */
    public static final int MAX_CLIENTS = 100;

    private static final Pattern IPV4 = Pattern.compile(
            "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}"
    );

    private static final Pattern DIGITS = Pattern.compile("\\d{1,13}");

    public BrokerConfig {

        Objects.requireNonNull(listenAddress, "Listen address is required");
        Objects.requireNonNull(dataDirectory, "Data directory is required");
        Objects.requireNonNull(sync, "Sync policy is required");
        Objects.requireNonNull(adminTokenHash, "Administrator token hash is required, empty when absent");
        Objects.requireNonNull(clients, "Clients are required");
        Objects.requireNonNull(limits, "Limits are required");

        if (listenAddress.isUnresolved() || !listenAddress.getAddress().isLoopbackAddress()) {
            throw new IllegalArgumentException("The broker listens on a loopback address only");
        }

        requireDataDirectory(dataDirectory);

        if (clients.size() > MAX_CLIENTS) {
            throw new IllegalArgumentException(CLIENTS + " must list at most " + MAX_CLIENTS + " clients");
        }

        Set<TokenHash> hashes = new HashSet<>(clients.values());
        if (hashes.size() != clients.size()
                || adminTokenHash.filter(hashes::contains).isPresent()) {
            throw new IllegalArgumentException("Every token hash must belong to one principal only");
        }

        clients = Collections.unmodifiableMap(new TreeMap<>(clients));
    }

    /** Whether an administrator token hash is configured. */
    public boolean hasAdmin() {
        return adminTokenHash.isPresent();
    }

    /** Never prints token hashes. */
    @Override
    public String toString() {
        return "BrokerConfig[listenAddress=" + listenAddress
                + ", dataDirectory=" + dataDirectory
                + ", sync=" + sync.configName()
                + ", adminTokenHash=" + (hasAdmin() ? "<set>" : "<none>")
                + ", clients=" + clients.keySet()
                + ", limits=" + limits + "]";
    }

    public static BrokerConfig fromEnvironment(Map<String, String> environment) {

        Objects.requireNonNull(environment, "Environment is required");

        InetAddress host = parseLoopbackHost(environment.getOrDefault(HOST, DEFAULT_HOST));
        int port = (int) parseNumber(environment, PORT, DEFAULT_PORT, 1, 65_535);

        return new BrokerConfig(
                new InetSocketAddress(host, port),
                parseDataDirectory(environment.get(DATA_DIR)),
                parseSync(environment.get(SYNC)),
                parseAdminHash(environment.get(ADMIN_TOKEN_HASH)),
                parseClients(environment.get(CLIENTS)),
                parseLimits(environment)
        );
    }

    // ========================================================
    // Parsing
    // ========================================================

    static BrokerLimits parseLimits(Map<String, String> environment) {

        BrokerLimits defaults = BrokerLimits.DEFAULTS;

        return new BrokerLimits(
                (int) parseNumber(environment, MAX_VALUE_BYTES, defaults.maxValueBytes(),
                        1, BrokerLimits.MAX_VALUE_LIMIT),
                (int) parseNumber(environment, MAX_KEY_BYTES, defaults.maxKeyBytes(),
                        1, BrokerLimits.MAX_KEY_LIMIT),
                (int) parseNumber(environment, MAX_BATCH_RECORDS, defaults.maxBatchRecords(),
                        1, BrokerLimits.MAX_BATCH_RECORDS_LIMIT),
                (int) parseNumber(environment, MAX_BATCH_BYTES, defaults.maxBatchBytes(),
                        BrokerLimits.MIN_BATCH_BYTES, BrokerLimits.MAX_BATCH_BYTES_LIMIT),
                (int) parseNumber(environment, MAX_PARTITIONS_PER_TOPIC, defaults.maxPartitionsPerTopic(),
                        1, BrokerLimits.MAX_PARTITIONS_PER_TOPIC_LIMIT),
                (int) parseNumber(environment, MAX_TOPICS, defaults.maxTopics(),
                        1, BrokerLimits.MAX_TOPICS_LIMIT),
                (int) parseNumber(environment, MAX_TOTAL_PARTITIONS, defaults.maxTotalPartitions(),
                        1, BrokerLimits.MAX_TOTAL_PARTITIONS_LIMIT),
                parseNumber(environment, MAX_PARTITION_BYTES, defaults.maxPartitionBytes(),
                        BrokerLimits.MIN_PARTITION_BYTES, BrokerLimits.MAX_PARTITION_BYTES_LIMIT),
                parseNumber(environment, MIN_FREE_DISK_BYTES, defaults.minFreeDiskBytes(),
                        0, BrokerLimits.MAX_FREE_DISK_LIMIT),
                (int) parseNumber(environment, MAX_CONCURRENT_REQUESTS, defaults.maxConcurrentRequests(),
                        1, BrokerLimits.MAX_CONCURRENCY_LIMIT),
                (int) parseNumber(environment, MAX_FETCH_RECORDS, defaults.maxFetchRecords(),
                        1, BrokerLimits.MAX_FETCH_RECORDS_LIMIT),
                (int) parseNumber(environment, MAX_FETCH_BYTES, defaults.maxFetchBytes(),
                        BrokerLimits.MIN_FETCH_BYTES, BrokerLimits.MAX_FETCH_BYTES_LIMIT)
        );
    }

    static Path parseDataDirectory(String value) {

        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException(DATA_DIR + " is required");
        }

        Path path;

        try {
            path = Path.of(value);
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException(DATA_DIR + " must be an absolute normalized path");
        }

        requireDataDirectory(path);

        return path;
    }

    private static void requireDataDirectory(Path path) {

        if (!path.isAbsolute() || !path.equals(path.normalize()) || path.getParent() == null) {
            throw new IllegalArgumentException(
                    DATA_DIR + " must be an absolute normalized path below the root directory");
        }
    }

    static SyncPolicy parseSync(String value) {

        if (value == null) {
            return DEFAULT_SYNC;
        }

        return SyncPolicy.fromConfigName(value).orElseThrow(() ->
                new IllegalArgumentException(SYNC + " must be always or os"));
    }

    static Optional<TokenHash> parseAdminHash(String value) {

        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }

        try {
            return Optional.of(TokenHash.parse(value));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(ADMIN_TOKEN_HASH + " must have 64 hexadecimal characters");
        }
    }

    /**
     * Reads clients written as id=hash pairs separated by commas, for
     * example {@code billing=<64 hex>,audit=<64 hex>}.
     */
    static Map<ResourceName, TokenHash> parseClients(String value) {

        Map<ResourceName, TokenHash> clients = new TreeMap<>();

        if (value == null || value.isEmpty()) {
            return clients;
        }

        String[] entries = value.split(",", -1);

        if (entries.length > MAX_CLIENTS) {
            throw new IllegalArgumentException(CLIENTS + " must list at most " + MAX_CLIENTS + " clients");
        }

        for (String entry : entries) {

            int separator = entry.indexOf('=');

            if (separator < 0) {
                throw new IllegalArgumentException(CLIENTS + " must list id=hash entries separated by commas");
            }

            Optional<ResourceName> id = ResourceName.parse(entry.substring(0, separator));

            if (id.isEmpty()) {
                throw new IllegalArgumentException(CLIENTS + " contains an invalid client identifier");
            }

            TokenHash hash;

            try {
                hash = TokenHash.parse(entry.substring(separator + 1));
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException(CLIENTS + " contains an invalid token hash");
            }

            if (clients.putIfAbsent(id.get(), hash) != null) {
                throw new IllegalArgumentException(CLIENTS + " names a client more than once");
            }
        }

        return clients;
    }

    static InetAddress parseLoopbackHost(String value) {

        // Only IP literals are accepted, so that no name lookup
        // decides where the broker listens.
        if (value == null || !(IPV4.matcher(value).matches() || "::1".equals(value))) {
            throw new IllegalArgumentException(HOST + " must be a loopback IP address");
        }

        InetAddress address;

        try {
            address = InetAddress.getByName(value);
        } catch (UnknownHostException exception) {
            throw new IllegalArgumentException(HOST + " must be a loopback IP address");
        }

        if (!address.isLoopbackAddress()) {
            throw new IllegalArgumentException(HOST + " must be a loopback IP address");
        }

        return address;
    }

    private static long parseNumber(
            Map<String, String> environment,
            String name,
            long defaultValue,
            long min,
            long max
    ) {

        String value = environment.get(name);

        if (value == null) {
            return defaultValue;
        }

        if (!DIGITS.matcher(value).matches()) {
            throw new IllegalArgumentException(name + " must be a whole number");
        }

        long parsed = Long.parseLong(value);

        BrokerLimits.requireBetween(name, parsed, min, max);

        return parsed;
    }
}
