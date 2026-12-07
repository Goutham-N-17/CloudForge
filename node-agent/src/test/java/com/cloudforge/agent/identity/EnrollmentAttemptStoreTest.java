package com.cloudforge.agent.identity;

import com.cloudforge.agent.json.AgentJson;

import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;

import org.junit.jupiter.api.io.TempDir;

import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.URI;

import java.nio.file.Files;
import java.nio.file.Path;

import java.nio.file.attribute.PosixFilePermissions;

import java.time.Instant;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class EnrollmentAttemptStoreTest {

    private static final URI URL =
            URI.create("http://127.0.0.1:8080");

    private static final String NODE_NAME =
            "cloudforge-node-01";

    private static final String CREDENTIAL =
            "A".repeat(43);

    @TempDir
    Path temporaryDirectory;

    private AgentInstanceLock lock;

    private EnrollmentAttemptStore store;

    private CredentialStore credentials;

    private Path agentHome() {

        return temporaryDirectory.resolve("agent");
    }

    private Path markerPath() {

        return agentHome().resolve("enrollment.pending");
    }

    private EnrollmentAttemptStore.Attempt attempt() {

        return EnrollmentAttemptStore.Attempt.create(
                URL,
                NODE_NAME
        );
    }

    private AgentIdentity identity(
            URI url,
            String name
    ) {

        return new AgentIdentity(
                1,
                url,
                UUID.randomUUID(),
                name,
                1,
                CREDENTIAL,
                10,
                Instant.now()
        );
    }

    private AgentIdentity identity() {

        return identity(URL, NODE_NAME);
    }

    @BeforeEach
    void setUp() throws IOException {

        lock = AgentInstanceLock.acquire(agentHome());

        store = new EnrollmentAttemptStore(lock);

        credentials = new CredentialStore(lock);
    }

    @AfterEach
    void tearDown() throws IOException {

        if (lock != null) {

            lock.close();
        }
    }

    @Test
    void shouldReturnEmptyWhenMarkerMissing()
            throws IOException {

        assertTrue(store.load().isEmpty());
    }

    @Test
    void shouldPersistAndLoadAttempt()
            throws IOException {

        var attempt = attempt();

        store.createNew(attempt);

        assertEquals(
                attempt,
                store.load().orElseThrow()
        );
    }

    @Test
    void shouldCreateUniqueAttemptIds() {

        assertNotEquals(
                attempt().attemptId(),
                attempt().attemptId()
        );
    }

    @Test
    void shouldCreatePrivateMarker()
            throws IOException {

        store.createNew(attempt());

        assertEquals(
                PosixFilePermissions.fromString("rw-------"),
                Files.getPosixFilePermissions(markerPath())
        );

        assertEquals(
                Files.getOwner(agentHome()),
                Files.getOwner(markerPath())
        );
    }

    @Test
    void shouldPersistExactlyFiveNonSecretFields()
            throws IOException {

        store.createNew(attempt());

        var json = AgentJson.createMapper()
                .readTree(
                        Files.readString(markerPath())
                );

        assertEquals(5, json.size());

        assertFalse(json.has("credential"));

        assertFalse(json.has("enrollmentToken"));
    }

    @Test
    void shouldPreserveMarkerAcrossLockReacquisition()
            throws IOException {

        var attempt = attempt();

        store.createNew(attempt);

        lock.close();

        lock = AgentInstanceLock.acquire(agentHome());

        store = new EnrollmentAttemptStore(lock);

        assertEquals(
                attempt,
                store.load().orElseThrow()
        );
    }

    @Test
    void shouldNeverOverwriteExistingMarker()
            throws IOException {

        var original = attempt();

        store.createNew(original);

        assertThrows(
                IOException.class,
                () -> store.createNew(attempt())
        );

        assertEquals(
                original,
                store.load().orElseThrow()
        );
    }

    @Test
    void shouldRejectAttemptWhenIdentityExists()
            throws IOException {

        credentials.saveNew(identity());

        assertThrows(
                IOException.class,
                () -> store.createNew(attempt())
        );

        assertFalse(Files.exists(markerPath()));
    }

    @Test
    void shouldRejectNullAttempt() {

        assertThrows(
                IOException.class,
                () -> store.createNew(null)
        );

        assertFalse(Files.exists(markerPath()));
    }

    @Test
    void shouldNotLeaveTemporaryFiles()
            throws IOException {

        store.createNew(attempt());

        try (var files = Files.list(agentHome())) {

            assertEquals(
                    0L,
                    files.filter(
                            file -> file.toString().endsWith(".tmp")
                    ).count()
            );
        }
    }

    @Test
    void shouldClearMarkerAfterPersistingMatchingIdentity()
            throws IOException {

        var attempt = attempt();

        store.createNew(attempt);

        AgentIdentity identity = identity();

        credentials.saveNew(identity);

        store.clearAfterIdentity(attempt);

        assertTrue(store.load().isEmpty());

        assertEquals(
                identity,
                credentials.load().orElseThrow()
        );
    }

    @Test
    void shouldPreserveMarkerWhenIdentityMissing()
            throws IOException {

        var attempt = attempt();

        store.createNew(attempt);

        assertThrows(
                IOException.class,
                () -> store.clearAfterIdentity(attempt)
        );

        assertEquals(
                attempt,
                store.load().orElseThrow()
        );
    }

    @Test
    void shouldPreserveMarkerWhenNodeNameDiffers()
            throws IOException {

        var attempt = attempt();

        store.createNew(attempt);

        credentials.saveNew(
                identity(URL, "different-node")
        );

        assertThrows(
                IOException.class,
                () -> store.clearAfterIdentity(attempt)
        );

        assertEquals(
                attempt,
                store.load().orElseThrow()
        );
    }

    @Test
    void shouldPreserveMarkerWhenServerDiffers()
            throws IOException {

        var attempt = attempt();

        store.createNew(attempt);

        credentials.saveNew(
                identity(
                        URI.create("http://127.0.0.1:8081"),
                        NODE_NAME
                )
        );

        assertThrows(
                IOException.class,
                () -> store.clearAfterIdentity(attempt)
        );

        assertTrue(store.load().isPresent());
    }

    @Test
    void shouldRejectDifferentAttemptDuringCleanup()
            throws IOException {

        var original = attempt();

        store.createNew(original);

        credentials.saveNew(identity());

        assertThrows(
                IOException.class,
                () -> store.clearAfterIdentity(attempt())
        );

        assertEquals(
                original,
                store.load().orElseThrow()
        );
    }

    @Test
    void shouldRejectCleanupWhenIdentityCorrupted()
            throws IOException {

        var attempt = attempt();

        store.createNew(attempt);

        credentials.saveNew(identity());

        Files.writeString(
                agentHome().resolve("identity.json"),
                "{}"
        );

        assertThrows(
                IOException.class,
                () -> store.clearAfterIdentity(attempt)
        );

        assertTrue(Files.exists(markerPath()));
    }

    @Test
    void shouldRejectCleanupWhenMarkerMissing()
            throws IOException {

        credentials.saveNew(identity());

        assertThrows(
                IOException.class,
                () -> store.clearAfterIdentity(attempt())
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "rw-r--r--",
            "rw-rw----",
            "rw-rw-rw-",
            "r--------",
            "rwx------",
            "---------"
    })
    void shouldRejectInsecurePermissions(String permissions)
            throws IOException {

        store.createNew(attempt());

        Files.setPosixFilePermissions(
                markerPath(),
                PosixFilePermissions.fromString(permissions)
        );

        assertThrows(
                IOException.class,
                store::load
        );

        assertEquals(
                PosixFilePermissions.fromString(permissions),
                Files.getPosixFilePermissions(markerPath())
        );
    }

    @Test
    void shouldRejectSymbolicLink()
            throws IOException {

        Path target =
                temporaryDirectory.resolve("target");

        Files.writeString(target, "preserve");

        Files.createSymbolicLink(markerPath(), target);

        assertThrows(IOException.class, store::load);

        assertThrows(
                IOException.class,
                () -> store.createNew(attempt())
        );

        assertEquals("preserve", Files.readString(target));
    }

    @Test
    void shouldRejectDanglingSymbolicLink()
            throws IOException {

        Path target =
                temporaryDirectory.resolve("missing");

        Files.createSymbolicLink(markerPath(), target);

        assertThrows(IOException.class, store::load);

        assertThrows(
                IOException.class,
                () -> store.createNew(attempt())
        );

        assertFalse(Files.exists(target));
    }

    @Test
    void shouldRejectHardLinkedMarker()
            throws IOException {

        store.createNew(attempt());

        Files.createLink(
                temporaryDirectory.resolve("hard-link"),
                markerPath()
        );

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectDirectoryAtMarkerPath()
            throws IOException {

        Files.createDirectory(markerPath());

        assertThrows(IOException.class, store::load);

        assertThrows(
                IOException.class,
                () -> store.createNew(attempt())
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "{",
            "{}",
            "[]",
            "null",
            "not-json"
    })
    void shouldRejectCorruptedMarker(String content)
            throws IOException {

        store.createNew(attempt());

        Files.writeString(markerPath(), content);

        assertThrows(IOException.class, store::load);

        assertThrows(
                IOException.class,
                () -> store.createNew(attempt())
        );

        assertEquals(
                content,
                Files.readString(markerPath())
        );
    }

    private ObjectNode readJson()
            throws IOException {

        return (ObjectNode) AgentJson.createMapper()
                .readTree(
                        Files.readString(markerPath())
                );
    }

    private void writeJson(ObjectNode json)
            throws IOException {

        Files.writeString(
                markerPath(),
                json.toString()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "schemaVersion",
            "attemptId",
            "controlPlaneUrl",
            "nodeName",
            "createdAt"
    })
    void shouldRejectMissingField(String field)
            throws IOException {

        store.createNew(attempt());

        ObjectNode json = readJson();

        json.remove(field);

        writeJson(json);

        assertThrows(IOException.class, store::load);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "schemaVersion",
            "attemptId",
            "controlPlaneUrl",
            "nodeName",
            "createdAt"
    })
    void shouldRejectNullField(String field)
            throws IOException {

        store.createNew(attempt());

        ObjectNode json = readJson();

        json.putNull(field);

        writeJson(json);

        assertThrows(IOException.class, store::load);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "credential",
            "enrollmentToken",
            "unexpected"
    })
    void shouldRejectUnexpectedField(String field)
            throws IOException {

        store.createNew(attempt());

        ObjectNode json = readJson();

        json.put(field, "fictional");

        writeJson(json);

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectUnsupportedSchema()
            throws IOException {

        store.createNew(attempt());

        ObjectNode json = readJson();

        json.put("schemaVersion", 2);

        writeJson(json);

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectStringSchemaVersion()
            throws IOException {

        store.createNew(attempt());

        ObjectNode json = readJson();

        json.put("schemaVersion", "1");

        writeJson(json);

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectInvalidAttemptId()
            throws IOException {

        store.createNew(attempt());

        ObjectNode json = readJson();

        json.put("attemptId", "invalid");

        writeJson(json);

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectNoncanonicalUrl()
            throws IOException {

        store.createNew(attempt());

        ObjectNode json = readJson();

        json.put("controlPlaneUrl", URL + "/");

        writeJson(json);

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectDuplicateProperty()
            throws IOException {

        store.createNew(attempt());

        String json = Files.readString(markerPath());

        Files.writeString(
                markerPath(),
                json.substring(0, json.length() - 1)
                        + ",\"nodeName\":\""
                        + NODE_NAME
                        + "\"}"
        );

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectTrailingJson()
            throws IOException {

        store.createNew(attempt());

        Files.writeString(
                markerPath(),
                Files.readString(markerPath()) + " {}"
        );

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectMalformedUtf8()
            throws IOException {

        store.createNew(attempt());

        Files.write(
                markerPath(),
                new byte[]{(byte) 0xFF}
        );

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectLeadingUtf8Bom()
            throws IOException {

        store.createNew(attempt());

        Files.writeString(
                markerPath(),
                "\uFEFF" + Files.readString(markerPath())
        );

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectOversizedMarker()
            throws IOException {

        store.createNew(attempt());

        Files.writeString(
                markerPath(),
                " ".repeat(16 * 1024 + 1)
        );

        assertThrows(IOException.class, store::load);
    }

    @Test
    void shouldRejectOperationsWithoutLock()
            throws IOException {

        lock.close();

        assertThrows(IOException.class, store::load);

        assertThrows(
                IOException.class,
                () -> store.createNew(attempt())
        );

        assertThrows(
                IOException.class,
                () -> store.clearAfterIdentity(attempt())
        );
    }

    @Test
    void shouldSanitizeCorruptedMarkerDiagnostics()
            throws IOException {

        store.createNew(attempt());

        Files.writeString(
                markerPath(),
                "{\"nodeName\":\"fictional-sensitive"
        );

        IOException exception = assertThrows(
                IOException.class,
                store::load
        );

        assertEquals(
                "Unable to load pending enrollment marker",
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertFalse(
                exception.toString()
                        .contains("fictional-sensitive")
        );
    }
}