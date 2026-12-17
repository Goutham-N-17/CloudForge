package com.cloudforge.broker.config;

import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.model.ResourceName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrokerConfigTest {

    private static final String DATA = "/var/lib/cloudforge/broker";

    private static final String ADMIN_HASH = TokenHash.of("admin-token").hex();
    private static final String BILLING_HASH = TokenHash.of("billing-token").hex();
    private static final String AUDIT_HASH = TokenHash.of("audit-token").hex();

    private static Map<String, String> environment(String... pairs) {

        Map<String, String> environment = new HashMap<>();
        environment.put(BrokerConfig.DATA_DIR, DATA);

        for (int index = 0; index < pairs.length; index += 2) {
            environment.put(pairs[index], pairs[index + 1]);
        }

        return environment;
    }

    private static IllegalArgumentException invalid(String... pairs) {
        return assertThrows(IllegalArgumentException.class, () -> BrokerConfig.fromEnvironment(environment(pairs)));
    }

    @Test
    void shouldUseSafeDefaults() {

        BrokerConfig config = BrokerConfig.fromEnvironment(environment());

        assertEquals("127.0.0.1", config.listenAddress().getAddress().getHostAddress());
        assertEquals(8091, config.listenAddress().getPort());
        assertEquals(Path.of(DATA), config.dataDirectory());
        assertEquals(SyncPolicy.ALWAYS, config.sync());
        assertEquals(Optional.empty(), config.adminTokenHash());
        assertFalse(config.hasAdmin());
        assertEquals(Map.of(), config.clients());
        assertEquals(BrokerLimits.DEFAULTS, config.limits());
    }

    @Test
    void shouldReadEveryValue() {

        BrokerConfig config = BrokerConfig.fromEnvironment(environment(
                BrokerConfig.HOST, "127.0.0.2",
                BrokerConfig.PORT, "18091",
                BrokerConfig.SYNC, "os",
                BrokerConfig.ADMIN_TOKEN_HASH, ADMIN_HASH.toUpperCase(),
                BrokerConfig.CLIENTS, "billing=" + BILLING_HASH + ",audit=" + AUDIT_HASH,
                BrokerConfig.MAX_VALUE_BYTES, "2048",
                BrokerConfig.MAX_KEY_BYTES, "64",
                BrokerConfig.MAX_BATCH_RECORDS, "10",
                BrokerConfig.MAX_BATCH_BYTES, "8192",
                BrokerConfig.MAX_PARTITIONS_PER_TOPIC, "4",
                BrokerConfig.MAX_TOPICS, "3",
                BrokerConfig.MAX_TOTAL_PARTITIONS, "8",
                BrokerConfig.MAX_PARTITION_BYTES, "2097152",
                BrokerConfig.MIN_FREE_DISK_BYTES, "0",
                BrokerConfig.MAX_CONCURRENT_REQUESTS, "2",
                BrokerConfig.MAX_FETCH_RECORDS, "5",
                BrokerConfig.MAX_FETCH_BYTES, "4096"
        ));

        assertEquals("127.0.0.2", config.listenAddress().getAddress().getHostAddress());
        assertEquals(18091, config.listenAddress().getPort());
        assertEquals(SyncPolicy.OS, config.sync());
        assertEquals(Optional.of(TokenHash.parse(ADMIN_HASH)), config.adminTokenHash());
        assertTrue(config.hasAdmin());
        assertEquals(List.of(new ResourceName("audit"), new ResourceName("billing")),
                List.copyOf(config.clients().keySet()));
        assertEquals(TokenHash.parse(BILLING_HASH), config.clients().get(new ResourceName("billing")));
        assertEquals(new BrokerLimits(2048, 64, 10, 8192, 4, 3, 8, 2_097_152L, 0L, 2, 5, 4096), config.limits());
    }

    @Test
    void shouldAcceptTheIpv6Loopback() {

        assertTrue(BrokerConfig.fromEnvironment(environment(BrokerConfig.HOST, "::1"))
                .listenAddress().getAddress().isLoopbackAddress());
    }

    @Test
    void shouldAcceptLargeByteValues() {

        BrokerConfig config = BrokerConfig.fromEnvironment(environment(
                BrokerConfig.MAX_PARTITION_BYTES, String.valueOf(BrokerLimits.TIB),
                BrokerConfig.MIN_FREE_DISK_BYTES, String.valueOf(BrokerLimits.TIB)));

        assertEquals(BrokerLimits.TIB, config.limits().maxPartitionBytes());
        assertEquals(BrokerLimits.TIB, config.limits().minFreeDiskBytes());
    }

    @Test
    void shouldRequireTheDataDirectory() {

        Map<String, String> environment = environment();
        environment.remove(BrokerConfig.DATA_DIR);

        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> BrokerConfig.fromEnvironment(environment));

        assertEquals("CLOUDFORGE_BROKER_DATA_DIR is required", missing.getMessage());
        assertEquals("CLOUDFORGE_BROKER_DATA_DIR is required",
                invalid(BrokerConfig.DATA_DIR, "").getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"relative/broker", "broker", "/", "/var/lib/../broker", "/var/./broker", "../broker"})
    void shouldRejectDataDirectoriesThatAreNotAbsoluteAndNormalized(String value) {

        assertEquals("CLOUDFORGE_BROKER_DATA_DIR must be an absolute normalized path below the root directory",
                invalid(BrokerConfig.DATA_DIR, value).getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0.0.0", "10.0.0.5", "192.168.1.10", "::", "localhost", "example.org", "127.0.0.256", ""})
    void shouldListenOnLoopbackIpAddressesOnly(String host) {

        assertEquals("CLOUDFORGE_BROKER_HOST must be a loopback IP address",
                invalid(BrokerConfig.HOST, host).getMessage());
    }

    @Test
    void shouldRejectNonLoopbackAddressesInTheConstructor() {

        assertThrows(IllegalArgumentException.class, () -> new BrokerConfig(
                new InetSocketAddress("10.0.0.5", 8091), Path.of(DATA), SyncPolicy.ALWAYS,
                Optional.empty(), Map.of(), BrokerLimits.DEFAULTS));
        assertThrows(IllegalArgumentException.class, () -> new BrokerConfig(
                InetSocketAddress.createUnresolved("localhost", 8091), Path.of(DATA), SyncPolicy.ALWAYS,
                Optional.empty(), Map.of(), BrokerLimits.DEFAULTS));
        assertThrows(IllegalArgumentException.class, () -> new BrokerConfig(
                new InetSocketAddress("127.0.0.1", 8091), Path.of("relative"), SyncPolicy.ALWAYS,
                Optional.empty(), Map.of(), BrokerLimits.DEFAULTS));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "65536", "-1", "abc", "1.5", " 8091", "99999999999999"})
    void shouldRejectInvalidPorts(String port) {

        IllegalArgumentException error = invalid(BrokerConfig.PORT, port);

        assertTrue(error.getMessage().startsWith("CLOUDFORGE_BROKER_PORT must be"), error.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ALWAYS", "Always", "never", "fsync", "os "})
    void shouldRejectUnknownSyncPolicies(String sync) {

        assertEquals("CLOUDFORGE_BROKER_SYNC must be always or os", invalid(BrokerConfig.SYNC, sync).getMessage());
    }

    @Test
    void shouldTreatAnEmptyAdministratorHashAsAbsent() {

        assertFalse(BrokerConfig.fromEnvironment(environment(BrokerConfig.ADMIN_TOKEN_HASH, "")).hasAdmin());
    }

    @Test
    void shouldRejectAMalformedAdministratorHashWithoutTheValue() {

        IllegalArgumentException error = invalid(BrokerConfig.ADMIN_TOKEN_HASH, "plain-admin-token");

        assertEquals("CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH must have 64 hexadecimal characters", error.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "billing",
            "billing=",
            "=" + "0000000000000000000000000000000000000000000000000000000000000000",
            "Billing=0000000000000000000000000000000000000000000000000000000000000000",
            "../billing=0000000000000000000000000000000000000000000000000000000000000000",
            "billing=secret-token",
            "billing=0000000000000000000000000000000000000000000000000000000000000000,",
            ",billing=0000000000000000000000000000000000000000000000000000000000000000",
            "billing=0000000000000000000000000000000000000000000000000000000000000000 ",
            "billing=0000000000000000000000000000000000000000000000000000000000000000;audit=11"
    })
    void shouldRejectMalformedClientsWithoutTheValue(String clients) {

        IllegalArgumentException error = invalid(BrokerConfig.CLIENTS, clients);

        assertTrue(error.getMessage().startsWith("CLOUDFORGE_BROKER_CLIENTS"), error.getMessage());
        assertFalse(error.getMessage().contains("secret-token"));
        assertFalse(error.getMessage().contains("0000000000"));
    }

    @Test
    void shouldRejectARepeatedClient() {

        assertEquals("CLOUDFORGE_BROKER_CLIENTS names a client more than once",
                invalid(BrokerConfig.CLIENTS, "billing=" + BILLING_HASH + ",billing=" + AUDIT_HASH).getMessage());
    }

    @Test
    void shouldRejectATokenHashSharedByTwoPrincipals() {

        assertEquals("Every token hash must belong to one principal only",
                invalid(BrokerConfig.CLIENTS, "billing=" + BILLING_HASH + ",audit=" + BILLING_HASH).getMessage());
        assertEquals("Every token hash must belong to one principal only",
                invalid(BrokerConfig.ADMIN_TOKEN_HASH, ADMIN_HASH,
                        BrokerConfig.CLIENTS, "billing=" + ADMIN_HASH).getMessage());
    }

    @Test
    void shouldAcceptAtMostOneHundredClients() {

        assertEquals(BrokerConfig.MAX_CLIENTS,
                BrokerConfig.fromEnvironment(environment(BrokerConfig.CLIENTS, clients(BrokerConfig.MAX_CLIENTS)))
                        .clients().size());
        assertEquals("CLOUDFORGE_BROKER_CLIENTS must list at most 100 clients",
                invalid(BrokerConfig.CLIENTS, clients(BrokerConfig.MAX_CLIENTS + 1)).getMessage());

        Map<ResourceName, TokenHash> tooMany = new TreeMap<>();
        for (int index = 0; index <= BrokerConfig.MAX_CLIENTS; index++) {
            tooMany.put(new ResourceName("client" + index), TokenHash.of("token-" + index));
        }
        assertThrows(IllegalArgumentException.class, () -> new BrokerConfig(
                new InetSocketAddress("127.0.0.1", 8091), Path.of(DATA), SyncPolicy.ALWAYS,
                Optional.empty(), tooMany, BrokerLimits.DEFAULTS));
    }

    private static String clients(int count) {

        StringJoiner joiner = new StringJoiner(",");

        for (int index = 0; index < count; index++) {
            joiner.add("client" + index + "=" + TokenHash.of("token-" + index).hex());
        }

        return joiner.toString();
    }

    @Test
    void shouldKeepClientsUnmodifiable() {

        BrokerConfig config = BrokerConfig.fromEnvironment(environment(BrokerConfig.CLIENTS, "billing=" + BILLING_HASH));

        assertThrows(UnsupportedOperationException.class,
                () -> config.clients().put(new ResourceName("audit"), TokenHash.parse(AUDIT_HASH)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            BrokerConfig.MAX_VALUE_BYTES,
            BrokerConfig.MAX_KEY_BYTES,
            BrokerConfig.MAX_BATCH_RECORDS,
            BrokerConfig.MAX_BATCH_BYTES,
            BrokerConfig.MAX_PARTITIONS_PER_TOPIC,
            BrokerConfig.MAX_TOPICS,
            BrokerConfig.MAX_TOTAL_PARTITIONS,
            BrokerConfig.MAX_PARTITION_BYTES,
            BrokerConfig.MAX_CONCURRENT_REQUESTS,
            BrokerConfig.MAX_FETCH_RECORDS,
            BrokerConfig.MAX_FETCH_BYTES
    })
    void shouldRejectLimitsOutOfRange(String name) {

        assertTrue(invalid(name, "0").getMessage().startsWith(name + " must be between"));
        assertTrue(invalid(name, "9999999999999").getMessage().startsWith(name + " must be between"));
        assertEquals(name + " must be a whole number", invalid(name, "-5").getMessage());
        assertEquals(name + " must be a whole number", invalid(name, "1e3").getMessage());
    }

    @Test
    void shouldRejectFreeDiskSpaceAboveTheLimit() {

        assertTrue(invalid(BrokerConfig.MIN_FREE_DISK_BYTES, String.valueOf(BrokerLimits.TIB + 1))
                .getMessage().startsWith("CLOUDFORGE_BROKER_MIN_FREE_DISK_BYTES must be between"));
    }

    @Test
    void shouldRejectLimitsThatDoNotAgree() {

        assertEquals("Maximum batch size must hold one record of the largest key, value and event ID",
                invalid(BrokerConfig.MAX_VALUE_BYTES, String.valueOf(8 * BrokerLimits.MIB)).getMessage());
        assertEquals("Maximum partition size must hold one batch of the largest size",
                invalid(BrokerConfig.MAX_PARTITION_BYTES, String.valueOf(2 * BrokerLimits.MIB)).getMessage());
        assertEquals("Maximum total partitions must hold one topic with the most partitions",
                invalid(BrokerConfig.MAX_TOTAL_PARTITIONS, "16").getMessage());
    }

    @Test
    void shouldNeverPrintTokenHashes() {

        BrokerConfig config = BrokerConfig.fromEnvironment(environment(
                BrokerConfig.ADMIN_TOKEN_HASH, ADMIN_HASH,
                BrokerConfig.CLIENTS, "billing=" + BILLING_HASH));

        assertFalse(config.toString().contains(ADMIN_HASH));
        assertFalse(config.toString().contains(BILLING_HASH));
        assertTrue(config.toString().contains("adminTokenHash=<set>"));
        assertTrue(config.toString().contains("clients=[billing]"));
        assertTrue(BrokerConfig.fromEnvironment(environment()).toString().contains("adminTokenHash=<none>"));
    }

    @Test
    void shouldReadSyncPoliciesByTheirExactName() {

        assertEquals(Optional.of(SyncPolicy.ALWAYS), SyncPolicy.fromConfigName("always"));
        assertEquals(Optional.of(SyncPolicy.OS), SyncPolicy.fromConfigName("os"));
        assertEquals(Optional.empty(), SyncPolicy.fromConfigName(null));
        assertEquals("always", SyncPolicy.ALWAYS.configName());
    }
}
