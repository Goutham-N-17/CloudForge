package com.cloudforge.agent.identity;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.json.AgentJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;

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

import java.time.Duration;
import java.time.Instant;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class EnrollmentAttemptStore {

    private static final String MARKER_FILE =
            "enrollment.pending";

    private static final int SCHEMA_VERSION = 1;

    private static final int MAXIMUM_BYTES = 16 * 1024;

    private static final Set<PosixFilePermission> PRIVATE_PERMISSIONS =
            Set.copyOf(
                    PosixFilePermissions.fromString("rw-------")
            );

    private static final Set<String> REQUIRED_FIELDS =
            Set.of(
                    "schemaVersion",
                    "attemptId",
                    "controlPlaneUrl",
                    "nodeName",
                    "createdAt"
            );

    private final AgentInstanceLock instanceLock;

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    public EnrollmentAttemptStore(
            AgentInstanceLock instanceLock
    ) {

        this.instanceLock = Objects.requireNonNull(
                instanceLock,
                "Agent instance lock is required"
        );
    }

    // Immutable pending enrollment metadata.

    public record Attempt(
            int schemaVersion,
            UUID attemptId,
            URI controlPlaneUrl,
            String nodeName,
            Instant createdAt
    ) {

        public Attempt {

            if (schemaVersion != SCHEMA_VERSION) {

                throw new IllegalArgumentException(
                        "Unsupported enrollment marker schema"
                );
            }

            Objects.requireNonNull(
                    attemptId,
                    "Attempt ID is required"
            );

            Objects.requireNonNull(
                    createdAt,
                    "Attempt timestamp is required"
            );

            AgentConfig config = new AgentConfig(
                    controlPlaneUrl,
                    Duration.ofSeconds(5),
                    Duration.ofSeconds(10)
            );

            controlPlaneUrl = config.controlPlaneUrl();

            if (nodeName == null
                    || nodeName.isBlank()
                    || nodeName.length() > 128
                    || nodeName.indexOf('\0') >= 0
                    || !nodeName.equals(nodeName.strip())) {

                throw new IllegalArgumentException(
                        "Invalid enrollment attempt node name"
                );
            }
        }

        public static Attempt create(
                URI controlPlaneUrl,
                String nodeName
        ) {

            return new Attempt(
                    SCHEMA_VERSION,
                    UUID.randomUUID(),
                    controlPlaneUrl,
                    nodeName,
                    Instant.now()
            );
        }

        public boolean matches(AgentIdentity identity) {

            return identity != null

                    && controlPlaneUrl.equals(
                            identity.controlPlaneUrl()
                    )

                    && nodeName.equals(
                            identity.nodeName()
                    );
        }

        @Override
        public String toString() {

            return "Attempt["

                    + "schemaVersion=" + schemaVersion

                    + ", attemptId=" + attemptId

                    + ", controlPlaneUrl=REDACTED"

                    + ", nodeName=REDACTED"

                    + ", createdAt=" + createdAt

                    + "]";
        }
    }

    // Load an existing pending marker.

    public Optional<Attempt> load()
            throws IOException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            Path marker = markerPath();

            try {

                if (Files.notExists(
                        marker,
                        LinkOption.NOFOLLOW_LINKS
                )) {

                    return Optional.empty();
                }

                validatePrivateFile(marker);

                byte[] bytes;

                try (FileChannel channel =
                             FileChannel.open(
                                     marker,
                                     StandardOpenOption.READ,
                                     LinkOption.NOFOLLOW_LINKS
                             )) {

                    bytes = Channels.newInputStream(channel)
                            .readNBytes(MAXIMUM_BYTES + 1);
                }

                if (bytes.length == 0
                        || bytes.length > MAXIMUM_BYTES) {

                    throw new IOException(
                            "Invalid enrollment marker size"
                    );
                }

                String json = StandardCharsets.UTF_8
                        .newDecoder()
                        .onMalformedInput(
                                CodingErrorAction.REPORT
                        )
                        .onUnmappableCharacter(
                                CodingErrorAction.REPORT
                        )
                        .decode(ByteBuffer.wrap(bytes))
                        .toString();

                if (json.startsWith("\uFEFF")) {

                    throw new IOException(
                            "Invalid enrollment marker encoding"
                    );
                }

                return Optional.of(deserialize(json));

            } catch (IOException | RuntimeException exception) {

                throw new IOException(
                        "Unable to load pending enrollment marker"
                );
            }
        }
    }

    // Persist the marker BEFORE sending registration.

    public void createNew(Attempt attempt)
            throws IOException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            Path destination = markerPath();

            Path temporary = null;

            try {

                Objects.requireNonNull(attempt);

                if (!Files.notExists(
                        destination,
                        LinkOption.NOFOLLOW_LINKS
                )) {

                    throw new IOException(
                            "Pending enrollment already exists"
                    );
                }

                // Enrollment must not begin if an identity
                // already exists or cannot be safely loaded.

                if (new CredentialStore(instanceLock)
                        .load().isPresent()) {

                    throw new IOException(
                            "Agent identity already exists"
                    );
                }

                byte[] bytes = serialize(attempt);

                if (bytes.length == 0
                        || bytes.length > MAXIMUM_BYTES) {

                    throw new IOException(
                            "Invalid enrollment marker size"
                    );
                }

                temporary = Files.createTempFile(
                        instanceLock.directory(),
                        ".enrollment-",
                        ".tmp",
                        PosixFilePermissions.asFileAttribute(
                                PRIVATE_PERMISSIONS
                        )
                );

                validatePrivateFile(temporary);

                try (FileChannel channel =
                             FileChannel.open(
                                     temporary,
                                     StandardOpenOption.WRITE,
                                     LinkOption.NOFOLLOW_LINKS
                             )) {

                    ByteBuffer buffer =
                            ByteBuffer.wrap(bytes);

                    while (buffer.hasRemaining()) {

                        channel.write(buffer);
                    }

                    channel.force(true);
                }

                if (!Files.notExists(
                        destination,
                        LinkOption.NOFOLLOW_LINKS
                )) {

                    throw new IOException(
                            "Pending enrollment already exists"
                    );
                }

                Files.move(
                        temporary,
                        destination,
                        StandardCopyOption.ATOMIC_MOVE
                );

                temporary = null;

                SecureAgentDirectory.forceDirectory(
                        instanceLock.directory()
                );

                validatePrivateFile(destination);

            } catch (IOException | RuntimeException exception) {

                throw new IOException(
                        "Unable to persist pending enrollment marker"
                );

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
    }

    // Clear only after confirming a persisted matching identity.

    public void clearAfterIdentity(Attempt expectedAttempt)
            throws IOException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            try {

                Objects.requireNonNull(expectedAttempt);

                Attempt actualAttempt =
                        load().orElseThrow(
                                () -> new IOException(
                                        "Pending enrollment is missing"
                                )
                        );

                if (!actualAttempt.equals(expectedAttempt)) {

                    throw new IOException(
                            "Pending enrollment attempt mismatch"
                    );
                }

                AgentIdentity persistedIdentity =
                        new CredentialStore(instanceLock)
                                .load()
                                .orElseThrow(
                                        () -> new IOException(
                                                "Agent identity is missing"
                                        )
                                );

                if (!actualAttempt.matches(persistedIdentity)) {

                    throw new IOException(
                            "Persisted identity does not match enrollment"
                    );
                }

                // Synchronize identity contents and directory
                // before removing the recovery marker.

                Path identityPath = instanceLock.directory()
                        .resolve("identity.json");

                try (FileChannel channel =
                             FileChannel.open(
                                     identityPath,
                                     StandardOpenOption.WRITE,
                                     LinkOption.NOFOLLOW_LINKS
                             )) {

                    channel.force(true);
                }

                SecureAgentDirectory.forceDirectory(
                        instanceLock.directory()
                );

                Files.delete(markerPath());

                SecureAgentDirectory.forceDirectory(
                        instanceLock.directory()
                );

            } catch (IOException | RuntimeException exception) {

                throw new IOException(
                        "Unable to finalize pending enrollment"
                );
            }
        }
    }

    // Explicit serialization: no secrets are included.

    private byte[] serialize(Attempt attempt)
            throws IOException {

        ObjectNode json = mapper.createObjectNode();

        json.put(
                "schemaVersion",
                attempt.schemaVersion()
        );

        json.put(
                "attemptId",
                attempt.attemptId().toString()
        );

        json.put(
                "controlPlaneUrl",
                attempt.controlPlaneUrl().toString()
        );

        json.put(
                "nodeName",
                attempt.nodeName()
        );

        json.put(
                "createdAt",
                attempt.createdAt().toString()
        );

        return mapper.writeValueAsBytes(json);
    }

    private Attempt deserialize(String json)
            throws IOException {

        JsonNode root = mapper.readTree(json);

        if (root == null
                || !root.isObject()
                || root.size() != REQUIRED_FIELDS.size()) {

            throw new IOException(
                    "Invalid enrollment marker structure"
            );
        }

        for (String field : REQUIRED_FIELDS) {

            if (!root.hasNonNull(field)) {

                throw new IOException(
                        "Missing enrollment marker field"
                );
            }
        }

        JsonNode version = root.get("schemaVersion");

        if (!version.isIntegralNumber()
                || !version.canConvertToInt()) {

            throw new IOException(
                    "Invalid enrollment marker schema"
            );
        }

        String rawId = requiredText(root, "attemptId");

        UUID attemptId = UUID.fromString(rawId);

        if (!attemptId.toString().equalsIgnoreCase(rawId)) {

            throw new IOException(
                    "Invalid enrollment attempt ID"
            );
        }

        String rawUrl =
                requiredText(root, "controlPlaneUrl");

        String timestamp =
                requiredText(root, "createdAt");

        if (!timestamp.endsWith("Z")) {

            throw new IOException(
                    "Invalid enrollment marker timestamp"
            );
        }

        Attempt attempt = new Attempt(
                version.intValue(),
                attemptId,
                URI.create(rawUrl),
                requiredText(root, "nodeName"),
                Instant.parse(timestamp)
        );

        if (!attempt.controlPlaneUrl()
                .toString().equals(rawUrl)) {

            throw new IOException(
                    "Noncanonical enrollment marker URL"
            );
        }

        return attempt;
    }

    private static String requiredText(
            JsonNode root,
            String field
    ) throws IOException {

        JsonNode value = root.get(field);

        if (value == null || !value.isTextual()) {

            throw new IOException(
                    "Invalid enrollment marker text field"
            );
        }

        return value.textValue();
    }

    private void validatePrivateFile(Path path)
            throws IOException {

        PosixFileAttributes attributes =
                Files.readAttributes(
                        path,
                        PosixFileAttributes.class,
                        LinkOption.NOFOLLOW_LINKS
                );

        if (!attributes.isRegularFile()
                || attributes.isSymbolicLink()) {

            throw new IOException(
                    "Invalid enrollment marker file type"
            );
        }

        if (!attributes.owner().equals(
                Files.getOwner(
                        instanceLock.directory(),
                        LinkOption.NOFOLLOW_LINKS
                )
        )) {

            throw new IOException(
                    "Invalid enrollment marker ownership"
            );
        }

        if (!attributes.permissions().equals(
                PRIVATE_PERMISSIONS
        )) {

            throw new IOException(
                    "Invalid enrollment marker permissions"
            );
        }

        Number links = (Number) Files.getAttribute(
                path,
                "unix:nlink",
                LinkOption.NOFOLLOW_LINKS
        );

        if (links.longValue() != 1L) {

            throw new IOException(
                    "Enrollment marker has hard links"
            );
        }
    }

    private Path markerPath() {

        return instanceLock.directory()
                .resolve(MARKER_FILE);
    }
}