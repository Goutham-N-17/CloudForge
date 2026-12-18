package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.log.LogException;
import com.cloudforge.broker.log.PartitionLog;
import com.cloudforge.broker.log.RecordAppender;
import com.cloudforge.broker.log.RecordInput;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.partition.PartitionSelector;
import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicException;
import com.cloudforge.broker.topic.TopicRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * The producer resource: POST /api/v1/topics/{topic}/records.
 *
 * <p>Only the owner of a topic publishes to it. The topic is checked
 * before the body is read, the whole batch is checked before
 * anything is appended, and the answer is sent only after the append
 * reached the durability point of the sync policy. The answer names
 * the topic, the partition and the offsets of the records.
 */
public final class RecordResource implements ApiDispatcher {

    /** JSON bytes allowed per record beyond its Base64 data: field names, escapes, padding and spaces. */
    static final int RECORD_OVERHEAD_BYTES = 512;

    /** JSON bytes allowed for the request beyond its records. */
    static final int REQUEST_OVERHEAD_BYTES = 4 * 1024;

    private static final Set<String> REQUEST_FIELDS = Set.of("partition", "records");
    private static final Set<String> RECORD_FIELDS = Set.of("eventId", "key", "value");

    private final TopicRegistry registry;
    private final PartitionSelector selector;
    private final RecordAppender appender;
    private final BrokerLimits limits;
    private final ErrorResponses errors;
    private final JsonExchange json;
    private final int maxRequestBytes;

    public RecordResource(TopicRegistry registry, PartitionSelector selector, RecordAppender appender,
                          BrokerLimits limits, ErrorResponses errors) {
        this.registry = Objects.requireNonNull(registry, "Topic registry is required");
        this.selector = Objects.requireNonNull(selector, "Partition selector is required");
        this.appender = Objects.requireNonNull(appender, "Record appender is required");
        this.limits = Objects.requireNonNull(limits, "Limits are required");
        this.errors = Objects.requireNonNull(errors, "Error responses are required");
        this.json = new JsonExchange(errors);
        this.maxRequestBytes = maxRequestBytes(limits);
    }

    /**
     * The largest publish body: every byte of the largest batch in
     * Base64, which needs 4 characters for each 3 bytes, and a fixed
     * allowance per record and per request.
     */
    static int maxRequestBytes(BrokerLimits limits) {
        long base64 = 4L * ((limits.maxBatchBytes() + 2L) / 3);
        long total = base64 + (long) limits.maxBatchRecords() * RECORD_OVERHEAD_BYTES + REQUEST_OVERHEAD_BYTES;
        return (int) Math.min(Integer.MAX_VALUE - 8, total);
    }

    @Override
    public boolean dispatch(HttpExchange exchange, Principal principal, List<String> segments) throws IOException {

        if (segments.size() != 3 || !"topics".equals(segments.get(0)) || !"records".equals(segments.get(2))) {
            return false;
        }

        if (exchange.getRequestURI().getRawQuery() != null) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return true;
        }

        if (!"POST".equals(exchange.getRequestMethod())) {
            errors.send(exchange, BrokerError.METHOD_NOT_ALLOWED, Map.of("Allow", "POST"));
            return true;
        }

        publish(exchange, principal, segments.get(1));
        return true;
    }

    private void publish(HttpExchange exchange, Principal principal, String segment) throws IOException {

        Optional<ResourceName> name = ResourceName.parse(segment);

        if (name.isEmpty()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        // Only owners publish; the administrator manages topics.
        if (!(principal instanceof Principal.Client)) {
            errors.send(exchange, BrokerError.FORBIDDEN);
            return;
        }

        Topic topic;

        try {
            topic = registry.require(principal, name.get());
        } catch (TopicException exception) {
            errors.send(exchange, TopicResource.errorOf(exception));
            return;
        }

        Optional<JsonNode> body = json.readObject(exchange, maxRequestBytes);

        if (body.isEmpty()) {
            return;
        }

        PublishRequest request;

        try {
            request = PublishRequest.parse(body.get(), limits);
        } catch (Refusal refusal) {
            errors.send(exchange, refusal.error);
            return;
        }

        int partition;

        try {
            partition = selector.select(topic, request.partition(), request.key());
        } catch (TopicException exception) {
            errors.send(exchange, TopicResource.errorOf(exception));
            return;
        }

        PartitionLog.Appended appended;

        try {
            appended = appender.append(topic, partition, request.records());
        } catch (LogException exception) {
            errors.send(exchange, errorOf(exception));
            return;
        }

        JsonExchange.send(exchange, 200, view(topic, partition, appended), Map.of());
    }

    /** The answer for an acknowledged batch. */
    static Map<String, Object> view(Topic topic, int partition, PartitionLog.Appended appended) {

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("topic", topic.name().value());
        fields.put("partition", partition);
        fields.put("baseOffset", appended.baseOffset());
        fields.put("lastOffset", appended.lastOffset());
        fields.put("count", appended.count());
        fields.put("timestamp", Instant.ofEpochMilli(appended.timestamp()).toString());
        return fields;
    }

    /** The error answer of a refused append or fetch. */
    static BrokerError errorOf(LogException exception) {
        return switch (exception.reason()) {
            case INVALID_BATCH -> BrokerError.INVALID_REQUEST;
            case TOO_LARGE -> BrokerError.PAYLOAD_TOO_LARGE;
            case STORAGE_FULL -> BrokerError.STORAGE_FULL;
            case UNAVAILABLE -> BrokerError.PARTITION_UNAVAILABLE;
            case OFFSET_OUT_OF_RANGE -> BrokerError.OFFSET_OUT_OF_RANGE;
        };
    }

    /** A request refused before anything was appended. */
    static final class Refusal extends Exception {

        final BrokerError error;

        Refusal(BrokerError error) {
            super(error.name(), null, false, false);
            this.error = error;
        }
    }

    /**
     * A publish request: an optional partition and 1 to the batch
     * limit of records, each with an optional event ID, an optional
     * Base64 key and a Base64 value.
     */
    record PublishRequest(OptionalInt partition, Optional<byte[]> key, List<RecordInput> records) {

        static PublishRequest parse(JsonNode body, BrokerLimits limits) throws Refusal {

            requireFields(body, REQUEST_FIELDS, Set.of("records"));

            OptionalInt partition = OptionalInt.empty();
            JsonNode partitionNode = body.get("partition");

            if (partitionNode != null) {
                if (!partitionNode.isIntegralNumber() || !partitionNode.canConvertToInt()) {
                    throw new Refusal(BrokerError.INVALID_REQUEST);
                }
                partition = OptionalInt.of(partitionNode.intValue());
            }

            JsonNode recordsNode = body.get("records");

            if (!recordsNode.isArray() || recordsNode.isEmpty() || recordsNode.size() > limits.maxBatchRecords()) {
                throw new Refusal(BrokerError.INVALID_REQUEST);
            }

            List<RecordInput> records = new ArrayList<>(recordsNode.size());
            long batchBytes = 0;

            for (JsonNode recordNode : recordsNode) {

                RecordInput record = parseRecord(recordNode, limits);
                records.add(record);

                batchBytes += record.eventId().map(String::length).orElse(0)
                        + record.key().map(key -> key.length).orElse(0)
                        + record.value().length;
            }

            if (batchBytes > limits.maxBatchBytes()) {
                throw new Refusal(BrokerError.PAYLOAD_TOO_LARGE);
            }

            return new PublishRequest(partition, keyOf(partition, records), List.copyOf(records));
        }

        /**
         * The key that chooses the partition when none is named: the
         * records of one request either all have the same key or all
         * have none.
         */
        private static Optional<byte[]> keyOf(OptionalInt partition, List<RecordInput> records) throws Refusal {

            Optional<byte[]> first = records.get(0).key();

            if (partition.isPresent()) {
                return first;
            }

            for (RecordInput record : records) {
                Optional<byte[]> key = record.key();
                if (key.isPresent() != first.isPresent()
                        || (key.isPresent() && !Arrays.equals(key.get(), first.get()))) {
                    throw new Refusal(BrokerError.INVALID_REQUEST);
                }
            }

            return first;
        }

        private static RecordInput parseRecord(JsonNode node, BrokerLimits limits) throws Refusal {

            if (!node.isObject()) {
                throw new Refusal(BrokerError.INVALID_REQUEST);
            }

            requireFields(node, RECORD_FIELDS, Set.of("value"));

            Optional<String> eventId = Optional.empty();
            JsonNode eventIdNode = node.get("eventId");

            if (eventIdNode != null) {
                if (!eventIdNode.isTextual() || !RecordInput.isValidEventId(eventIdNode.textValue())) {
                    throw new Refusal(BrokerError.INVALID_REQUEST);
                }
                eventId = Optional.of(eventIdNode.textValue());
            }

            Optional<byte[]> key = Optional.empty();
            JsonNode keyNode = node.get("key");

            if (keyNode != null) {
                key = Optional.of(base64(keyNode, limits.maxKeyBytes()));
            }

            byte[] value = base64(node.get("value"), limits.maxValueBytes());

            return new RecordInput(eventId, key, value);
        }

        /**
         * Decodes canonical Base64 with padding. The decoded size is
         * computed from the text length first, so an oversized field is
         * refused before it is decoded.
         */
        private static byte[] base64(JsonNode node, int maxBytes) throws Refusal {

            if (!node.isTextual()) {
                throw new Refusal(BrokerError.INVALID_REQUEST);
            }

            String text = node.textValue();

            if (text.length() % 4 != 0) {
                throw new Refusal(BrokerError.INVALID_REQUEST);
            }

            long padding = text.endsWith("==") ? 2 : text.endsWith("=") ? 1 : 0;

            if ((long) text.length() / 4 * 3 - padding > maxBytes) {
                throw new Refusal(BrokerError.PAYLOAD_TOO_LARGE);
            }

            byte[] bytes;

            try {
                bytes = Base64.getDecoder().decode(text);
            } catch (IllegalArgumentException exception) {
                throw new Refusal(BrokerError.INVALID_REQUEST);
            }

            // Only the one canonical text of the bytes is accepted.
            if (!Base64.getEncoder().encodeToString(bytes).equals(text)) {
                throw new Refusal(BrokerError.INVALID_REQUEST);
            }

            return bytes;
        }

        private static void requireFields(JsonNode node, Set<String> allowed, Set<String> required) throws Refusal {

            Iterator<String> names = node.fieldNames();

            while (names.hasNext()) {
                if (!allowed.contains(names.next())) {
                    throw new Refusal(BrokerError.INVALID_REQUEST);
                }
            }

            for (String name : required) {
                if (!node.has(name)) {
                    throw new Refusal(BrokerError.INVALID_REQUEST);
                }
            }
        }
    }
}
