package com.cloudforge.broker;

import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerConfig;
import com.cloudforge.broker.http.ApiDispatcher;
import com.cloudforge.broker.http.BrokerServer;
import com.cloudforge.broker.storage.StorageException;
import com.cloudforge.broker.storage.StorageRoot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.BindException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class BrokerApplicationTest {

    private static final String ADMIN_TOKEN = "application-test-admin-token";

    @TempDir
    Path temporary;

    private BrokerConfig config(String... pairs) {

        Map<String, String> environment = new HashMap<>(Map.of(
                BrokerConfig.DATA_DIR, temporary.resolve("data").toString(),
                BrokerConfig.PORT, "18091"));

        for (int index = 0; index < pairs.length; index += 2) {
            environment.put(pairs[index], pairs[index + 1]);
        }

        return BrokerConfig.fromEnvironment(environment);
    }

    @Test
    void shouldReportInvalidConfigurationWithoutTheValue() {

        ByteArrayOutputStream err = new ByteArrayOutputStream();

        Optional<BrokerConfig> config = BrokerApplication.configure(
                Map.of(BrokerConfig.DATA_DIR, "/var/lib/broker",
                        BrokerConfig.ADMIN_TOKEN_HASH, "hunter2-plain-token"),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        String output = err.toString(StandardCharsets.UTF_8);

        assertTrue(config.isEmpty());
        assertEquals("Invalid broker configuration: "
                + "CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH must have 64 hexadecimal characters", output.strip());
        assertFalse(output.contains("hunter2"));
    }

    @Test
    void shouldReportAMissingDataDirectory() {

        ByteArrayOutputStream err = new ByteArrayOutputStream();

        assertTrue(BrokerApplication.configure(Map.of(), new PrintStream(err, true, StandardCharsets.UTF_8)).isEmpty());
        assertEquals("Invalid broker configuration: CLOUDFORGE_BROKER_DATA_DIR is required",
                err.toString(StandardCharsets.UTF_8).strip());
    }

    @Test
    void shouldLockTheStorageAndReportMissingPrincipals() throws Exception {

        List<String> logs = new CopyOnWriteArrayList<>();

        try (StorageRoot storage = BrokerApplication.openStorage(config(), logs::add)) {

            assertTrue(storage.isHeld());
            assertEquals(List.of(
                    "Broker storage locked, sync policy always",
                    "No administrator token hash is configured; topics cannot be created",
                    "No client is configured; records cannot be published or read"), logs);
        }
    }

    @Test
    void shouldReportOnlyTheSyncPolicyWhenPrincipalsAreConfigured() throws Exception {

        List<String> logs = new CopyOnWriteArrayList<>();

        BrokerConfig config = config(
                BrokerConfig.SYNC, "os",
                BrokerConfig.ADMIN_TOKEN_HASH, TokenHash.of(ADMIN_TOKEN).hex(),
                BrokerConfig.CLIENTS, "billing=" + TokenHash.of("billing-token").hex());

        try (StorageRoot ignored = BrokerApplication.openStorage(config, logs::add)) {
            assertEquals(List.of("Broker storage locked, sync policy os"), logs);
        }
    }

    @Test
    void shouldFailWhenTheStorageIsInUse() throws Exception {

        try (StorageRoot ignored = BrokerApplication.openStorage(config(), message -> { })) {

            StorageException error = assertThrows(StorageException.class,
                    () -> BrokerApplication.openStorage(config(), message -> { }));

            assertEquals("The data directory is in use by another broker", error.getMessage());
        }
    }

    @Test
    void shouldStartListeningAndRequireATokenForTheApi() throws Exception {

        List<String> logs = new CopyOnWriteArrayList<>();

        int port = 0;
        BrokerServer started = null;

        for (int attempt = 1; started == null; attempt++) {

            port = FreePorts.next();

            BrokerConfig config = config(
                    BrokerConfig.PORT, String.valueOf(port),
                    BrokerConfig.ADMIN_TOKEN_HASH, TokenHash.of(ADMIN_TOKEN).hex(),
                    BrokerConfig.MAX_CONCURRENT_REQUESTS, "3");

            try {
                started = BrokerApplication.start(config, ApiDispatcher.NONE, logs::add);
            } catch (BindException taken) {
                // Taken by a different process after it was chosen.
                if (attempt == FreePorts.BIND_ATTEMPTS) {
                    throw taken;
                }
            }
        }

        try (BrokerServer server = started) {

            HttpClient client = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + server.address().getPort();

            assertEquals(List.of("Broker listening on 127.0.0.1:" + port), logs);
            assertEquals(3, server.availablePermits());

            assertEquals(200, client.send(HttpRequest.newBuilder(URI.create(base + "/broker/health")).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode());

            assertEquals(401, client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/topics")).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode());

            HttpResponse<String> authorized = client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/topics"))
                    .header("Authorization", "Bearer " + ADMIN_TOKEN).build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(404, authorized.statusCode());
            assertTrue(authorized.body().contains("\"NOT_FOUND\""), authorized.body());
        }
    }

    @Test
    void shouldWriteTimestampedLogLines() {

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        BrokerApplication.logTo(new PrintStream(out, true, StandardCharsets.UTF_8)).accept("Broker stopping");

        String line = out.toString(StandardCharsets.UTF_8).strip();

        assertTrue(line.matches("\\d{4}-\\d{2}-\\d{2}T\\S+Z Broker stopping"), line);
    }
}
