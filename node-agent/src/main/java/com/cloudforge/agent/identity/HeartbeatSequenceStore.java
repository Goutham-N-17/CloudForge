package com.cloudforge.agent.identity;

import com.cloudforge.agent.json.AgentJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;

import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;

import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class HeartbeatSequenceStore {

    private static final String SEQUENCE_FILE = "heartbeat-sequence.json";

    private static final int MAXIMUM_BYTES = 16 * 1024;

    private static final Set<PosixFilePermission> PRIVATE_PERMISSIONS = Set.copyOf(
            PosixFilePermissions.fromString(
                    "rw-------"));

    private final AgentInstanceLock instanceLock;

    private final ObjectMapper mapper = AgentJson.createMapper();

    public HeartbeatSequenceStore(
            AgentInstanceLock instanceLock) {

        this.instanceLock = Objects.requireNonNull(instanceLock);
    }

    // Explicit initialization only.

    public void initializeNew(
            AgentIdentity identity) throws IOException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            try {

                requirePersistedIdentity(identity);

                if (!Files.notExists(
                        sequencePath(),
                        LinkOption.NOFOLLOW_LINKS)) {

                    throw new IOException(
                            "Heartbeat sequence already exists");
                }

                persist(
                        HeartbeatSequenceState.initial(identity),
                        false);

            } catch (IOException | RuntimeException exception) {

                throw new IOException(
                        "Unable to initialize heartbeat sequence");
            }
        }
    }

    // Load existing state. Missing state is an error.

    public HeartbeatSequenceState load(
            AgentIdentity identity) throws IOException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            try {

                requirePersistedIdentity(identity);

                return readState(identity);

            } catch (IOException | RuntimeException exception) {

                throw new IOException(
                        "Unable to load heartbeat sequence");
            }
        }
    }

    // Persist the next sequence BEFORE returning it.

    public long reserveNext(
            AgentIdentity identity) throws IOException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            try {

                requirePersistedIdentity(identity);

                HeartbeatSequenceState current = readState(identity);

                HeartbeatSequenceState next = current.next();

                persist(next, true);

                return next.lastReservedSequence();

            } catch (IOException | RuntimeException exception) {

                throw new IOException(
                        "Unable to reserve heartbeat sequence");
            }
        }
    }

    private void requirePersistedIdentity(
            AgentIdentity expected) throws IOException {

        Objects.requireNonNull(expected);

        AgentIdentity persisted = new CredentialStore(instanceLock)
                .load()
                .orElseThrow(
                        () -> new IOException(
                                "Agent identity is missing"));

        if (!persisted.equals(expected)) {

            throw new IOException(
                    "Agent identity mismatch");
        }
    }

    private HeartbeatSequenceState readState(
            AgentIdentity identity) throws IOException {

        Path path = sequencePath();

        validatePrivateFile(path);

        byte[] bytes;

        try (
                FileChannel channel = FileChannel.open(
                        path,
                        StandardOpenOption.READ,
                        LinkOption.NOFOLLOW_LINKS)) {

            bytes = Channels.newInputStream(channel)
                    .readNBytes(MAXIMUM_BYTES + 1);
        }

        if (bytes.length == 0
                || bytes.length > MAXIMUM_BYTES) {

            throw new IOException(
                    "Invalid heartbeat sequence file size");
        }

        String json = StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString();

        if (json.startsWith("\uFEFF")) {

            throw new IOException(
                    "Invalid heartbeat sequence encoding");
        }

        HeartbeatSequenceState state = deserialize(json);

        if (!state.matches(identity)) {

            throw new IOException(
                    "Heartbeat sequence identity mismatch");
        }

        return state;
    }

    private void persist(
            HeartbeatSequenceState state,
            boolean replaceExisting) throws IOException {

        Path destination = sequencePath();

        Path temporary = null;

        try {

            byte[] bytes = serialize(state);

            if (bytes.length == 0
                    || bytes.length > MAXIMUM_BYTES) {

                throw new IOException(
                        "Invalid heartbeat sequence size");
            }

            temporary = Files.createTempFile(
                    instanceLock.directory(),
                    ".heartbeat-sequence-",
                    ".tmp",
                    PosixFilePermissions.asFileAttribute(
                            PRIVATE_PERMISSIONS));

            validatePrivateFile(temporary);

            try (
                    FileChannel channel = FileChannel.open(
                            temporary,
                            StandardOpenOption.WRITE,
                            LinkOption.NOFOLLOW_LINKS)) {

                ByteBuffer buffer = ByteBuffer.wrap(bytes);

                while (buffer.hasRemaining()) {

                    channel.write(buffer);
                }

                channel.force(true);
            }

            if (replaceExisting) {

                validatePrivateFile(destination);

                Files.move(
                        temporary,
                        destination,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);

            } else {

                if (!Files.notExists(
                        destination,
                        LinkOption.NOFOLLOW_LINKS)) {

                    throw new IOException(
                            "Heartbeat sequence already exists");
                }

                Files.move(
                        temporary,
                        destination,
                        StandardCopyOption.ATOMIC_MOVE);
            }

            temporary = null;

            SecureAgentDirectory.forceDirectory(
                    instanceLock.directory());

            validatePrivateFile(destination);

        } finally {

            if (temporary != null) {

                try {

                    Files.deleteIfExists(temporary);

                } catch (IOException ignored) {

                    // Preserve sanitized diagnostics.
                }
            }
        }
    }

    private byte[] serialize(
            HeartbeatSequenceState state) throws IOException {

        var json = mapper.createObjectNode();

        json.put(
                "schemaVersion",
                state.schemaVersion());

        json.put(
                "nodeId",
                state.nodeId().toString());

        json.put(
                "registrationEpoch",
                state.registrationEpoch());

        json.put(
                "lastReservedSequence",
                state.lastReservedSequence());

        return mapper.writeValueAsBytes(json);
    }

    private HeartbeatSequenceState deserialize(
            String json) throws IOException {

        JsonNode root = mapper.readTree(json);

        if (root == null
                || !root.isObject()
                || root.size() != 4) {

            throw new IOException(
                    "Invalid heartbeat sequence structure");
        }

        JsonNode version = root.get("schemaVersion");

        if (version == null
                || !version.isIntegralNumber()
                || !version.canConvertToInt()) {

            throw new IOException(
                    "Invalid heartbeat sequence schema");
        }

        JsonNode rawId = root.get("nodeId");

        if (rawId == null
                || !rawId.isTextual()) {

            throw new IOException(
                    "Invalid heartbeat sequence node ID");
        }

        UUID nodeId = UUID.fromString(rawId.textValue());

        if (!nodeId.toString().equals(
                rawId.textValue())) {

            throw new IOException(
                    "Noncanonical heartbeat sequence node ID");
        }

        return new HeartbeatSequenceState(
                version.intValue(),
                nodeId,
                requiredLong(root, "registrationEpoch"),
                requiredLong(root, "lastReservedSequence"));
    }

    private static long requiredLong(
            JsonNode root,
            String field) throws IOException {

        JsonNode value = root.get(field);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToLong()) {

            throw new IOException(
                    "Invalid heartbeat sequence numeric field");
        }

        return value.longValue();
    }

    private void validatePrivateFile(
            Path path) throws IOException {

        PosixFileAttributes attributes = Files.readAttributes(
                path,
                PosixFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS);

        if (!attributes.isRegularFile()
                || attributes.isSymbolicLink()) {

            throw new IOException(
                    "Invalid heartbeat sequence file type");
        }

        if (!attributes.owner().equals(
                Files.getOwner(
                        instanceLock.directory(),
                        LinkOption.NOFOLLOW_LINKS))) {

            throw new IOException(
                    "Invalid heartbeat sequence file ownership");
        }

        if (!attributes.permissions().equals(
                PRIVATE_PERMISSIONS)) {

            throw new IOException(
                    "Invalid heartbeat sequence permissions");
        }

        Number links = (Number) Files.getAttribute(
                path,
                "unix:nlink",
                LinkOption.NOFOLLOW_LINKS);

        if (links.longValue() != 1L) {

            throw new IOException(
                    "Heartbeat sequence must not have hard links");
        }
    }

    private Path sequencePath() {

        return instanceLock.directory()
                .resolve(SEQUENCE_FILE);
    }

    public void initializeDuringEnrollment(
            AgentIdentity identity) throws IOException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            requirePersistedIdentity(identity);

            var attempt = new EnrollmentAttemptStore(instanceLock)
                    .load()
                    .orElseThrow(
                            () -> new IOException(
                                    "Pending enrollment is required"));

            if (!attempt.matches(identity)) {

                throw new IOException(
                        "Pending enrollment identity mismatch");
            }

            if (Files.notExists(
                    sequencePath(),
                    LinkOption.NOFOLLOW_LINKS)) {

                initializeNew(identity);

            } else {

                HeartbeatSequenceState state = load(identity);

                if (state.lastReservedSequence() != 0) {

                    throw new IOException(
                            "Enrollment sequence must be zero");
                }

                try (
                        FileChannel channel = FileChannel.open(
                                sequencePath(),
                                StandardOpenOption.WRITE,
                                LinkOption.NOFOLLOW_LINKS)) {

                    channel.force(true);
                }

                SecureAgentDirectory.forceDirectory(
                        instanceLock.directory());
            }
        }
    }
}