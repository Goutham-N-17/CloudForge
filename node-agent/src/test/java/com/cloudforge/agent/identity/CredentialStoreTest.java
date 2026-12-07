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
class CredentialStoreTest {

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final int MAXIMUM_BYTES =
            16 * 1024;

    @TempDir
    Path temporaryDirectory;

    private AgentInstanceLock lock;

    private CredentialStore store;

    private Path agentHome() {

        return temporaryDirectory.resolve("agent");
    }

    private Path identityPath() {

        return agentHome().resolve("identity.json");
    }

    private static AgentIdentity identity() {

        return new AgentIdentity(

                1,

                URI.create("http://127.0.0.1:8080"),

                UUID.fromString(
                        "550e8400-e29b-41d4-a716-446655440000"
                ),

                "cloudforge-node-01",

                1,

                CREDENTIAL,

                10,

                Instant.parse("2026-12-07T10:00:00Z")
        );
    }

    @BeforeEach
    void setUp() throws IOException {

        lock = AgentInstanceLock.acquire(agentHome());

        store = new CredentialStore(lock);
    }

    @AfterEach
    void tearDown() throws IOException {

        if (lock != null) {

            lock.close();
        }
    }

    @Test
    void shouldReturnEmptyWhenIdentityIsMissing()
            throws IOException {

        assertTrue(store.load().isEmpty());

        assertFalse(Files.exists(identityPath()));
    }

    @Test
    void shouldPersistAndLoadIdentity()
            throws IOException {

        store.saveNew(identity());

        assertEquals(
                identity(),
                store.load().orElseThrow()
        );
    }

    @Test
    void shouldCreatePrivateIdentityFile()
            throws IOException {

        store.saveNew(identity());

        assertEquals(

                PosixFilePermissions.fromString("rw-------"),

                Files.getPosixFilePermissions(identityPath())
        );

        assertEquals(
                Files.getOwner(agentHome()),
                Files.getOwner(identityPath())
        );
    }

    @Test
    void shouldPersistExactlyEightFields()
            throws IOException {

        store.saveNew(identity());

        var json = AgentJson.createMapper()
                .readTree(
                        Files.readString(identityPath())
                );

        assertEquals(8, json.size());

        assertEquals(
                CREDENTIAL,
                json.path("credential").asText()
        );

        assertFalse(json.has("enrollmentToken"));

        assertFalse(json.has("status"));
    }

    @Test
    void shouldReuseIdentityAfterLockReacquisition()
            throws IOException {

        store.saveNew(identity());

        lock.close();

        lock = AgentInstanceLock.acquire(agentHome());

        store = new CredentialStore(lock);

        assertEquals(
                identity(),
                store.load().orElseThrow()
        );
    }

    @Test
    void shouldNeverOverwriteExistingIdentity()
            throws IOException {

        store.saveNew(identity());

        byte[] original =
                Files.readAllBytes(identityPath());

        assertThrows(
                IOException.class,
                () -> store.saveNew(identity())
        );

        assertArrayEquals(
                original,
                Files.readAllBytes(identityPath())
        );
    }

    @Test
    void shouldNotLeaveTemporaryFileAfterSuccessfulSave()
            throws IOException {

        store.saveNew(identity());

        try (var paths = Files.list(agentHome())) {

            assertEquals(
                    0L,
                    paths.filter(
                            path -> path.getFileName()
                                    .toString()
                                    .endsWith(".tmp")
                    ).count()
            );
        }
    }

    @Test
    void shouldRejectNullIdentityWithoutCreatingFile() {

        assertThrows(
                IOException.class,
                () -> store.saveNew(null)
        );

        assertFalse(Files.exists(identityPath()));
    }

    @Test
    void shouldRejectLoadWithoutHeldLock()
            throws IOException {

        lock.close();

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectSaveWithoutHeldLock()
            throws IOException {

        lock.close();

        assertThrows(
                IOException.class,
                () -> store.saveNew(identity())
        );

        assertFalse(Files.exists(identityPath()));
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
    void shouldRejectInsecureIdentityPermissions(
            String permissions
    ) throws IOException {

        store.saveNew(identity());

        Files.setPosixFilePermissions(
                identityPath(),
                PosixFilePermissions.fromString(
                        permissions
                )
        );

        assertThrows(
                IOException.class,
                store::load
        );

        assertEquals(
                PosixFilePermissions.fromString(
                        permissions
                ),
                Files.getPosixFilePermissions(
                        identityPath()
                )
        );
    }

    @Test
    void shouldRejectSymbolicLink()
            throws IOException {

        Path target =
                temporaryDirectory.resolve("target.txt");

        Files.writeString(target, "preserve");

        Files.createSymbolicLink(
                identityPath(),
                target
        );

        assertThrows(
                IOException.class,
                store::load
        );

        assertThrows(
                IOException.class,
                () -> store.saveNew(identity())
        );

        assertEquals(
                "preserve",
                Files.readString(target)
        );
    }

    @Test
    void shouldRejectDanglingSymbolicLink()
            throws IOException {

        Path target =
                temporaryDirectory.resolve("missing");

        Files.createSymbolicLink(
                identityPath(),
                target
        );

        assertThrows(
                IOException.class,
                store::load
        );

        assertThrows(
                IOException.class,
                () -> store.saveNew(identity())
        );

        assertFalse(Files.exists(target));
    }

    @Test
    void shouldRejectHardLinkedIdentity()
            throws IOException {

        store.saveNew(identity());

        Files.createLink(
                temporaryDirectory.resolve("hard-link"),
                identityPath()
        );

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectDirectoryInsteadOfIdentity()
            throws IOException {

        Files.createDirectory(identityPath());

        assertThrows(
                IOException.class,
                store::load
        );

        assertThrows(
                IOException.class,
                () -> store.saveNew(identity())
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
    void shouldRejectCorruptedIdentity(String content)
            throws IOException {

        store.saveNew(identity());

        Files.writeString(
                identityPath(),
                content
        );

        assertThrows(
                IOException.class,
                store::load
        );

        assertThrows(
                IOException.class,
                () -> store.saveNew(identity())
        );

        assertEquals(
                content,
                Files.readString(identityPath())
        );
    }

    private ObjectNode readIdentityJson()
            throws IOException {

        return (ObjectNode) AgentJson.createMapper()
                .readTree(
                        Files.readString(identityPath())
                );
    }

    private void writeIdentityJson(ObjectNode json)
            throws IOException {

        Files.writeString(
                identityPath(),
                json.toString()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "schemaVersion",
            "controlPlaneUrl",
            "nodeId",
            "nodeName",
            "registrationEpoch",
            "credential",
            "heartbeatIntervalSeconds",
            "registeredAt"
    })
    void shouldRejectMissingRequiredField(String field)
            throws IOException {

        store.saveNew(identity());

        ObjectNode json = readIdentityJson();

        json.remove(field);

        writeIdentityJson(json);

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "schemaVersion",
            "controlPlaneUrl",
            "nodeId",
            "nodeName",
            "registrationEpoch",
            "credential",
            "heartbeatIntervalSeconds",
            "registeredAt"
    })
    void shouldRejectNullRequiredField(String field)
            throws IOException {

        store.saveNew(identity());

        ObjectNode json = readIdentityJson();

        json.putNull(field);

        writeIdentityJson(json);

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectUnsupportedSchemaVersion()
            throws IOException {

        store.saveNew(identity());

        ObjectNode json = readIdentityJson();

        json.put("schemaVersion", 2);

        writeIdentityJson(json);

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectUnexpectedJsonField()
            throws IOException {

        store.saveNew(identity());

        ObjectNode json = readIdentityJson();

        json.put("unexpected", true);

        writeIdentityJson(json);

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectDuplicateCredential()
            throws IOException {

        store.saveNew(identity());

        String json = Files.readString(identityPath());

        json = json.substring(0, json.length() - 1)

                + ",\"credential\":\""
                + CREDENTIAL
                + "\"}";

        Files.writeString(identityPath(), json);

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectTrailingJson()
            throws IOException {

        store.saveNew(identity());

        String json = Files.readString(identityPath());

        Files.writeString(
                identityPath(),
                json + " {}"
        );

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "schemaVersion",
            "registrationEpoch",
            "heartbeatIntervalSeconds"
    })
    void shouldRejectStringEncodedNumber(String field)
            throws IOException {

        store.saveNew(identity());

        ObjectNode json = readIdentityJson();

        json.put(field, "1");

        writeIdentityJson(json);

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectFractionalRegistrationEpoch()
            throws IOException {

        store.saveNew(identity());

        ObjectNode json = readIdentityJson();

        json.put("registrationEpoch", 1.5);

        writeIdentityJson(json);

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectInvalidCredential()
            throws IOException {

        store.saveNew(identity());

        ObjectNode json = readIdentityJson();

        json.put("credential", "invalid");

        writeIdentityJson(json);

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectNoncanonicalServerUrl()
            throws IOException {

        store.saveNew(identity());

        ObjectNode json = readIdentityJson();

        json.put(
                "controlPlaneUrl",
                "http://127.0.0.1:8080/"
        );

        writeIdentityJson(json);

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectMalformedUtf8()
            throws IOException {

        store.saveNew(identity());

        Files.write(
                identityPath(),
                new byte[]{(byte) 0xFF}
        );

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldRejectLeadingUtf8Bom()
            throws IOException {

        store.saveNew(identity());

        String json = Files.readString(identityPath());

        Files.writeString(
                identityPath(),
                "\uFEFF" + json
        );

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldAcceptExactMaximumSize()
            throws IOException {

        store.saveNew(identity());

        String json = Files.readString(identityPath());

        int padding = MAXIMUM_BYTES
                - (int) Files.size(identityPath());

        Files.writeString(
                identityPath(),
                json + " ".repeat(padding)
        );

        assertEquals(
                MAXIMUM_BYTES,
                Files.size(identityPath())
        );

        assertEquals(
                identity(),
                store.load().orElseThrow()
        );
    }

    @Test
    void shouldRejectOversizedIdentity()
            throws IOException {

        store.saveNew(identity());

        Files.writeString(
                identityPath(),
                " ".repeat(MAXIMUM_BYTES + 1)
        );

        assertThrows(
                IOException.class,
                store::load
        );
    }

    @Test
    void shouldSanitizeCorruptedCredentialDiagnostics()
            throws IOException {

        store.saveNew(identity());

        Files.writeString(
                identityPath(),
                "{\"credential\":\"" + CREDENTIAL
        );

        IOException exception = assertThrows(
                IOException.class,
                store::load
        );

        assertEquals(
                "Unable to load secure Agent identity",
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertFalse(
                exception.toString().contains(CREDENTIAL)
        );

        assertFalse(
                exception.toString().contains(
                        identityPath().toString()
                )
        );
    }
}