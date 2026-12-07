package com.cloudforge.agent.identity;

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

import java.time.Instant;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class CredentialStore {

    private static final String IDENTITY_FILE =
            "identity.json";

    private static final int MAXIMUM_BYTES =
            16 * 1024;

    private static final Set<PosixFilePermission> PRIVATE_PERMISSIONS =
            Set.copyOf(
                    PosixFilePermissions.fromString("rw-------")
            );

    private static final Set<String> REQUIRED_FIELDS =
            Set.of(
                    "schemaVersion",
                    "controlPlaneUrl",
                    "nodeId",
                    "nodeName",
                    "registrationEpoch",
                    "credential",
                    "heartbeatIntervalSeconds",
                    "registeredAt"
            );

    private final AgentInstanceLock instanceLock;

    private final ObjectMapper mapper;

    public CredentialStore(
            AgentInstanceLock instanceLock
    ) {

        this.instanceLock =
                Objects.requireNonNull(
                        instanceLock,
                        "Agent instance lock is required"
                );

        this.mapper = AgentJson.createMapper();
    }

    // Load existing identity.

    public Optional<AgentIdentity> load()
            throws IOException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            Path identityPath = identityPath();

            byte[] bytes = null;

            try {

                if (Files.notExists(
                        identityPath,
                        LinkOption.NOFOLLOW_LINKS
                )) {

                    return Optional.empty();
                }

                validatePrivateFile(identityPath);

                try (
                        FileChannel channel =
                                FileChannel.open(
                                        identityPath,
                                        StandardOpenOption.READ,
                                        LinkOption.NOFOLLOW_LINKS
                                )
                ) {

                    bytes = Channels.newInputStream(channel)
                            .readNBytes(MAXIMUM_BYTES + 1);
                }

                if (bytes.length == 0
                        || bytes.length > MAXIMUM_BYTES) {

                    throw new IOException(
                            "Invalid Agent identity size"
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
                            "Invalid Agent identity encoding"
                    );
                }

                AgentIdentity identity =
                        deserialize(json);

                return Optional.of(identity);

            } catch (IOException | RuntimeException exception) {

                throw new IOException(
                        "Unable to load secure Agent identity"
                );

            } finally {

                if (bytes != null) {

                    Arrays.fill(bytes, (byte) 0);
                }
            }
        }
    }

    // Persist a newly registered identity.

    public void saveNew(AgentIdentity identity)
            throws IOException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            Path destination = identityPath();

            Path temporary = null;

            byte[] bytes = null;

            try {

                Objects.requireNonNull(identity);

                if (!Files.notExists(
                        destination,
                        LinkOption.NOFOLLOW_LINKS
                )) {

                    throw new IOException(
                            "Agent identity already exists"
                    );
                }

                bytes = serialize(identity);

                if (bytes.length == 0
                        || bytes.length > MAXIMUM_BYTES) {

                    throw new IOException(
                            "Invalid Agent identity size"
                    );
                }

                temporary = Files.createTempFile(

                        instanceLock.directory(),

                        ".identity-",

                        ".tmp",

                        PosixFilePermissions.asFileAttribute(
                                PRIVATE_PERMISSIONS
                        )
                );

                validatePrivateFile(temporary);

                try (
                        FileChannel channel =
                                FileChannel.open(
                                        temporary,
                                        StandardOpenOption.WRITE,
                                        LinkOption.NOFOLLOW_LINKS
                                )
                ) {

                    ByteBuffer buffer =
                            ByteBuffer.wrap(bytes);

                    while (buffer.hasRemaining()) {

                        channel.write(buffer);
                    }

                    channel.force(true);
                }

                // Recheck before publication.

                if (!Files.notExists(
                        destination,
                        LinkOption.NOFOLLOW_LINKS
                )) {

                    throw new IOException(
                            "Agent identity already exists"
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
                        "Unable to persist secure Agent identity"
                );

            } finally {

                if (bytes != null) {

                    Arrays.fill(bytes, (byte) 0);
                }

                if (temporary != null) {

                    try {

                        Files.deleteIfExists(temporary);

                    } catch (IOException ignored) {

                        // A failed cleanup must not expose
                        // sensitive exception details.
                    }
                }
            }
        }
    }

    // Explicit identity serialization.

    private byte[] serialize(
            AgentIdentity identity
    ) throws IOException {

        ObjectNode json = mapper.createObjectNode();

        json.put(
                "schemaVersion",
                identity.schemaVersion()
        );

        json.put(
                "controlPlaneUrl",
                identity.controlPlaneUrl().toString()
        );

        json.put(
                "nodeId",
                identity.nodeId().toString()
        );

        json.put("nodeName", identity.nodeName());

        json.put(
                "registrationEpoch",
                identity.registrationEpoch()
        );

        json.put(
                "credential",
                identity.credential()
        );

        json.put(
                "heartbeatIntervalSeconds",
                identity.heartbeatIntervalSeconds()
        );

        json.put(
                "registeredAt",
                identity.registeredAt().toString()
        );

        return mapper.writeValueAsBytes(json);
    }

    // Strict identity deserialization.

    private AgentIdentity deserialize(String json)
            throws IOException {

        JsonNode root = mapper.readTree(json);

        if (root == null
                || !root.isObject()
                || root.size() != REQUIRED_FIELDS.size()) {

            throw new IOException(
                    "Invalid Agent identity structure"
            );
        }

        for (String field : REQUIRED_FIELDS) {

            if (!root.hasNonNull(field)) {

                throw new IOException(
                        "Missing Agent identity field"
                );
            }
        }

        String rawUrl = requiredText(
                root,
                "controlPlaneUrl"
        );

        String rawNodeId = requiredText(
                root,
                "nodeId"
        );

        UUID nodeId = UUID.fromString(rawNodeId);

        if (!nodeId.toString().equalsIgnoreCase(rawNodeId)) {

            throw new IOException(
                    "Invalid Agent identity node ID"
            );
        }

        String rawTimestamp = requiredText(
                root,
                "registeredAt"
        );

        if (!rawTimestamp.endsWith("Z")) {

            throw new IOException(
                    "Invalid Agent identity timestamp"
            );
        }

        AgentIdentity identity = new AgentIdentity(

                requiredInt(root, "schemaVersion"),

                URI.create(rawUrl),

                nodeId,

                requiredText(root, "nodeName"),

                requiredLong(root, "registrationEpoch"),

                requiredText(root, "credential"),

                requiredInt(
                        root,
                        "heartbeatIntervalSeconds"
                ),

                Instant.parse(rawTimestamp)
        );

        if (!identity.controlPlaneUrl()
                .toString().equals(rawUrl)) {

            throw new IOException(
                    "Noncanonical Agent identity URL"
            );
        }

        return identity;
    }

    private static String requiredText(
            JsonNode root,
            String field
    ) throws IOException {

        JsonNode value = root.get(field);

        if (value == null || !value.isTextual()) {

            throw new IOException(
                    "Invalid Agent identity text field"
            );
        }

        return value.textValue();
    }

    private static int requiredInt(
            JsonNode root,
            String field
    ) throws IOException {

        JsonNode value = root.get(field);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToInt()) {

            throw new IOException(
                    "Invalid Agent identity integer field"
            );
        }

        return value.intValue();
    }

    private static long requiredLong(
            JsonNode root,
            String field
    ) throws IOException {

        JsonNode value = root.get(field);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToLong()) {

            throw new IOException(
                    "Invalid Agent identity numeric field"
            );
        }

        return value.longValue();
    }

    // Validate file type, ownership and permissions.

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
                    "Invalid Agent identity file type"
            );
        }

        if (!attributes.owner().equals(
                Files.getOwner(
                        instanceLock.directory(),
                        LinkOption.NOFOLLOW_LINKS
                )
        )) {

            throw new IOException(
                    "Invalid Agent identity ownership"
            );
        }

        if (!attributes.permissions().equals(
                PRIVATE_PERMISSIONS
        )) {

            throw new IOException(
                    "Invalid Agent identity permissions"
            );
        }

        Number linkCount = (Number) Files.getAttribute(
                path,
                "unix:nlink",
                LinkOption.NOFOLLOW_LINKS
        );

        if (linkCount.longValue() != 1L) {

            throw new IOException(
                    "Agent identity must not have hard links"
            );
        }
    }

    private Path identityPath() {

        return instanceLock.directory()
                .resolve(IDENTITY_FILE);
    }
}