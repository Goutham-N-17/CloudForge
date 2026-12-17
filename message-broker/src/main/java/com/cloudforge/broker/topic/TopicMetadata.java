package com.cloudforge.broker.topic;

import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.storage.StorageException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Reads and writes topics.json, the topic metadata of the broker.
 *
 * <pre>
 * {"version":1,"topics":[{"id":"...","name":"...","partitions":4,
 *   "owner":"...","createdAt":"2026-12-17T10:00:00Z"}]}
 * </pre>
 *
 * <p>Reading is strict: an unknown or missing field, a repeated key,
 * a value of the wrong type, a non-canonical identifier, a repeated
 * identifier or name, or text after the document makes the whole
 * file invalid. The broker then refuses to start and leaves the file
 * as it is.
 */
public final class TopicMetadata {

    /** Version of the metadata format. */
    public static final int VERSION = 1;

    /** The largest metadata file that is read. */
    public static final int MAX_BYTES = 16 * 1024 * 1024;

    /** The most topics a metadata file can hold, whatever the configured limit. */
    public static final int MAX_TOPICS = 10_000;

    private static final String INVALID = "The topic metadata is not valid";

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private static final Set<String> ROOT_FIELDS = Set.of("version", "topics");

    private static final Set<String> TOPIC_FIELDS = Set.of("id", "name", "partitions", "owner", "createdAt");

    private TopicMetadata() {
    }

    /** The metadata document of the topics, sorted by name. */
    public static byte[] write(Collection<Topic> topics) {

        ObjectNode root = JSON.createObjectNode();
        root.put("version", VERSION);
        ArrayNode array = root.putArray("topics");

        topics.stream()
                .sorted(Comparator.comparing(Topic::name))
                .forEach(topic -> {
                    ObjectNode node = array.addObject();
                    node.put("id", topic.id().toString());
                    node.put("name", topic.name().value());
                    node.put("partitions", topic.partitions());
                    node.put("owner", topic.owner().value());
                    node.put("createdAt", topic.createdAt().toString());
                });

        try {
            return JSON.writeValueAsBytes(root);
        } catch (IOException exception) {
            throw new IllegalStateException("Topic metadata could not be written", exception);
        }
    }

    /** The topics of a metadata document. */
    public static List<Topic> read(byte[] content) throws StorageException {

        if (content.length > MAX_BYTES) {
            throw new StorageException(INVALID);
        }

        JsonNode root;

        try {
            root = JSON.readTree(content);
        } catch (IOException exception) {
            throw new StorageException(INVALID);
        }

        if (root == null || !root.isObject() || !fieldsAre(root, ROOT_FIELDS)) {
            throw new StorageException(INVALID);
        }

        JsonNode version = root.get("version");

        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != VERSION) {
            throw new StorageException("The topic metadata has an unsupported version");
        }

        JsonNode array = root.get("topics");

        if (!array.isArray() || array.size() > MAX_TOPICS) {
            throw new StorageException(INVALID);
        }

        List<Topic> topics = new ArrayList<>(array.size());
        Set<UUID> ids = new HashSet<>();
        Set<ResourceName> names = new HashSet<>();

        for (JsonNode node : array) {

            Topic topic = topic(node);

            if (!ids.add(topic.id()) || !names.add(topic.name())) {
                throw new StorageException(INVALID);
            }

            topics.add(topic);
        }

        return List.copyOf(topics);
    }

    private static Topic topic(JsonNode node) throws StorageException {

        if (!node.isObject() || !fieldsAre(node, TOPIC_FIELDS)) {
            throw new StorageException(INVALID);
        }

        JsonNode partitions = node.get("partitions");

        if (!partitions.isIntegralNumber() || !partitions.canConvertToInt()
                || partitions.intValue() < 1 || partitions.intValue() > Topic.MAX_PARTITIONS) {
            throw new StorageException(INVALID);
        }

        try {
            return new Topic(
                    canonicalId(text(node, "id")),
                    ResourceName.parse(text(node, "name")).orElseThrow(() -> new StorageException(INVALID)),
                    partitions.intValue(),
                    ResourceName.parse(text(node, "owner")).orElseThrow(() -> new StorageException(INVALID)),
                    createdAt(text(node, "createdAt"))
            );
        } catch (IllegalArgumentException exception) {
            throw new StorageException(INVALID);
        }
    }

    /** A UUID only in its lowercase form with hyphens, the form the broker writes. */
    static UUID canonicalId(String text) throws StorageException {

        UUID id;

        try {
            id = UUID.fromString(text);
        } catch (IllegalArgumentException exception) {
            throw new StorageException(INVALID);
        }

        if (!id.toString().equals(text)) {
            throw new StorageException(INVALID);
        }

        return id;
    }

    private static Instant createdAt(String text) throws StorageException {

        try {
            Instant instant = Instant.parse(text);

            if (!instant.equals(instant.truncatedTo(ChronoUnit.MILLIS))) {
                throw new StorageException(INVALID);
            }

            return instant;
        } catch (DateTimeParseException exception) {
            throw new StorageException(INVALID);
        }
    }

    private static String text(JsonNode node, String field) throws StorageException {

        JsonNode value = node.get(field);

        if (!value.isTextual()) {
            throw new StorageException(INVALID);
        }

        return value.textValue();
    }

    private static boolean fieldsAre(JsonNode node, Set<String> expected) {

        if (node.size() != expected.size()) {
            return false;
        }

        Iterator<String> names = node.fieldNames();

        while (names.hasNext()) {
            if (!expected.contains(names.next())) {
                return false;
            }
        }

        return true;
    }
}
