package com.cloudforge.agent.identity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class HeartbeatSequenceStoreTest {

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final AgentIdentity IDENTITY =
            new AgentIdentity(
                    1,
                    URI.create("http://127.0.0.1:8080"),
                    NODE_ID,
                    "test-node",
                    1,
                    "A".repeat(43),
                    10,
                    Instant.parse("2026-12-08T04:00:00Z")
            );

    @TempDir
    Path temporaryDirectory;

    private Path agentHome;

    @BeforeEach
    void setUp() throws Exception {

        Files.setPosixFilePermissions(
                temporaryDirectory,
                PosixFilePermissions.fromString("rwx------")
        );

        agentHome = temporaryDirectory.resolve("agent");

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            new CredentialStore(lock).saveNew(IDENTITY);
        }
    }

    private Path sequencePath() {

        return agentHome.resolve("heartbeat-sequence.json");
    }

    private void initialize() throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            new HeartbeatSequenceStore(lock)
                    .initializeNew(IDENTITY);
        }
    }

    private String sequenceJson(long sequence) {

        return """
                {
                  "schemaVersion": 1,
                  "nodeId": "%s",
                  "registrationEpoch": 1,
                  "lastReservedSequence": %d
                }
                """.formatted(NODE_ID, sequence);
    }

    @Test
    void shouldInitializeSequenceAtZero()
            throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            store.initializeNew(IDENTITY);

            var state = store.load(IDENTITY);

            assertEquals(1, state.schemaVersion());
            assertEquals(NODE_ID, state.nodeId());
            assertEquals(1, state.registrationEpoch());
            assertEquals(0, state.lastReservedSequence());
        }
    }

    @Test
    void shouldReserveIncreasingSequences()
            throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            store.initializeNew(IDENTITY);

            for (long expected = 1; expected <= 20; expected++) {

                assertEquals(
                        expected,
                        store.reserveNext(IDENTITY)
                );

                assertEquals(
                        expected,
                        store.load(IDENTITY)
                                .lastReservedSequence()
                );
            }
        }
    }

    @Test
    void shouldPreserveSequenceAcrossRestart()
            throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            store.initializeNew(IDENTITY);

            assertEquals(1, store.reserveNext(IDENTITY));
            assertEquals(2, store.reserveNext(IDENTITY));
        }

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertEquals(
                    2,
                    store.load(IDENTITY)
                            .lastReservedSequence()
            );

            assertEquals(3, store.reserveNext(IDENTITY));
        }
    }

    @Test
    void shouldNotReuseUnacknowledgedSequence()
            throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            store.initializeNew(IDENTITY);

            // Simulate reservation followed by a crash
            // or an unknown network outcome.

            assertEquals(1, store.reserveNext(IDENTITY));
        }

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertEquals(2, store.reserveNext(IDENTITY));
        }
    }

    @Test
    void shouldRejectDuplicateInitialization()
            throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            store.initializeNew(IDENTITY);

            store.reserveNext(IDENTITY);

            assertThrows(
                    IOException.class,
                    () -> store.initializeNew(IDENTITY)
            );

            assertEquals(
                    1,
                    store.load(IDENTITY)
                            .lastReservedSequence()
            );
        }
    }

    @Test
    void shouldRejectMissingSequenceFile()
            throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertThrows(
                    IOException.class,
                    () -> store.load(IDENTITY)
            );

            assertThrows(
                    IOException.class,
                    () -> store.reserveNext(IDENTITY)
            );

            assertFalse(Files.exists(sequencePath()));
        }
    }

    @Test
    void shouldNotRecreateDeletedSequenceFile()
            throws Exception {

        initialize();

        Files.delete(sequencePath());

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertThrows(
                    IOException.class,
                    () -> store.reserveNext(IDENTITY)
            );

            assertFalse(Files.exists(sequencePath()));
        }
    }

    @Test
    void shouldMaintainPrivateFilePermissions()
            throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            store.initializeNew(IDENTITY);

            assertEquals(
                    PosixFilePermissions.fromString("rw-------"),
                    Files.getPosixFilePermissions(sequencePath())
            );

            store.reserveNext(IDENTITY);

            assertEquals(
                    PosixFilePermissions.fromString("rw-------"),
                    Files.getPosixFilePermissions(sequencePath())
            );
        }
    }

    @Test
    void shouldRejectInsecurePermissions()
            throws Exception {

        initialize();

        Files.setPosixFilePermissions(
                sequencePath(),
                PosixFilePermissions.fromString("rw-r--r--")
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertThrows(
                    IOException.class,
                    () -> store.load(IDENTITY)
            );

            assertThrows(
                    IOException.class,
                    () -> store.reserveNext(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectSymbolicLink()
            throws Exception {

        initialize();

        Path target =
                agentHome.resolve("sequence-backup.json");

        Files.move(sequencePath(), target);

        Files.createSymbolicLink(sequencePath(), target);

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertThrows(
                    IOException.class,
                    () -> store.load(IDENTITY)
            );

            assertThrows(
                    IOException.class,
                    () -> store.reserveNext(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectHardLink()
            throws Exception {

        initialize();

        Files.createLink(
                agentHome.resolve("sequence-hardlink.json"),
                sequencePath()
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertThrows(
                    IOException.class,
                    () -> store.load(IDENTITY)
            );

            assertThrows(
                    IOException.class,
                    () -> store.reserveNext(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectDirectoryInsteadOfFile()
            throws Exception {

        Files.createDirectory(sequencePath());

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertThrows(
                    IOException.class,
                    () -> store.load(IDENTITY)
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "null",
            "[]",
            "{}",
            "invalid-json",
            "{\"schemaVersion\":1}"
    })
    void shouldRejectCorruptedState(String content)
            throws Exception {

        initialize();

        Files.writeString(sequencePath(), content);

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertThrows(
                    IOException.class,
                    () -> store.load(IDENTITY)
            );

            assertThrows(
                    IOException.class,
                    () -> store.reserveNext(IDENTITY)
            );

            assertEquals(
                    content,
                    Files.readString(sequencePath())
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "-1",
            "1.5",
            "\"1\"",
            "null",
            "true",
            "9223372036854775808"
    })
    void shouldRejectInvalidSequenceValues(String value)
            throws Exception {

        initialize();

        Files.writeString(
                sequencePath(),
                sequenceJson(0).replace(
                        "\"lastReservedSequence\": 0",
                        "\"lastReservedSequence\": " + value
                )
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            assertThrows(
                    IOException.class,
                    () -> new HeartbeatSequenceStore(lock)
                            .load(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectMismatchedNodeId()
            throws Exception {

        initialize();

        Files.writeString(
                sequencePath(),
                sequenceJson(10).replace(
                        NODE_ID.toString(),
                        "660e8400-e29b-41d4-a716-446655440000"
                )
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            assertThrows(
                    IOException.class,
                    () -> new HeartbeatSequenceStore(lock)
                            .load(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectMismatchedRegistrationEpoch()
            throws Exception {

        initialize();

        Files.writeString(
                sequencePath(),
                sequenceJson(10).replace(
                        "\"registrationEpoch\": 1",
                        "\"registrationEpoch\": 2"
                )
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            assertThrows(
                    IOException.class,
                    () -> new HeartbeatSequenceStore(lock)
                            .load(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectUnsupportedSchemaVersion()
            throws Exception {

        initialize();

        Files.writeString(
                sequencePath(),
                sequenceJson(10).replace(
                        "\"schemaVersion\": 1",
                        "\"schemaVersion\": 2"
                )
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            assertThrows(
                    IOException.class,
                    () -> new HeartbeatSequenceStore(lock)
                            .load(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectSequenceOverflow()
            throws Exception {

        initialize();

        Files.writeString(
                sequencePath(),
                sequenceJson(Long.MAX_VALUE)
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            assertThrows(
                    IOException.class,
                    () -> store.reserveNext(IDENTITY)
            );

            assertEquals(
                    Long.MAX_VALUE,
                    store.load(IDENTITY)
                            .lastReservedSequence()
            );
        }
    }

    @Test
    void shouldRejectOversizedFile()
            throws Exception {

        initialize();

        Files.writeString(
                sequencePath(),
                "x".repeat(20 * 1024)
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            assertThrows(
                    IOException.class,
                    () -> new HeartbeatSequenceStore(lock)
                            .load(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectMalformedUtf8()
            throws Exception {

        initialize();

        Files.write(
                sequencePath(),
                new byte[]{(byte) 0xC3, (byte) 0x28}
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            assertThrows(
                    IOException.class,
                    () -> new HeartbeatSequenceStore(lock)
                            .load(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectDuplicateJsonFields()
            throws Exception {

        initialize();

        Files.writeString(
                sequencePath(),
                sequenceJson(10).replace(
                        "\"schemaVersion\": 1",
                        "\"schemaVersion\": 1, \"schemaVersion\": 1"
                )
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            assertThrows(
                    IOException.class,
                    () -> new HeartbeatSequenceStore(lock)
                            .load(IDENTITY)
            );
        }
    }

    @Test
    void shouldRejectUnknownJsonField()
            throws Exception {

        initialize();

        Files.writeString(
                sequencePath(),
                sequenceJson(10).replace(
                        "\"schemaVersion\": 1",
                        "\"schemaVersion\": 1, \"unknown\": true"
                )
        );

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            assertThrows(
                    IOException.class,
                    () -> new HeartbeatSequenceStore(lock)
                            .load(IDENTITY)
            );
        }
    }

    @Test
    void shouldReserveUniqueSequencesConcurrently()
            throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            store.initializeNew(IDENTITY);

            try (var executor = Executors.newFixedThreadPool(4)) {

                var tasks = new ArrayList<Callable<Long>>();

                for (int i = 0; i < 50; i++) {

                    tasks.add(
                            () -> store.reserveNext(IDENTITY)
                    );
                }

                var results = executor.invokeAll(tasks);

                var sequences = new HashSet<Long>();

                for (var result : results) {

                    assertTrue(sequences.add(result.get()));
                }

                var expected = LongStream
                        .rangeClosed(1, 50)
                        .boxed()
                        .collect(Collectors.toSet());

                assertEquals(expected, sequences);
            }

            assertEquals(
                    50,
                    store.load(IDENTITY)
                            .lastReservedSequence()
            );
        }
    }

    @Test
    void shouldNotPersistCredentialInSequenceFile()
            throws Exception {

        initialize();

        String content = Files.readString(sequencePath());

        assertFalse(content.contains(IDENTITY.credential()));
        assertFalse(content.contains("\"credential\""));
        assertFalse(content.contains("\"enrollmentToken\""));
    }

    @Test
    void shouldLeaveNoTemporaryFilesAfterReservation()
            throws Exception {

        try (var lock = AgentInstanceLock.acquire(agentHome)) {

            var store = new HeartbeatSequenceStore(lock);

            store.initializeNew(IDENTITY);

            for (int i = 0; i < 5; i++) {

                store.reserveNext(IDENTITY);
            }

            try (var files = Files.list(agentHome)) {

                assertFalse(
                        files.anyMatch(
                                path -> path.getFileName()
                                        .toString()
                                        .startsWith(
                                                ".heartbeat-sequence-"
                                        )
                        )
                );
            }
        }
    }
}