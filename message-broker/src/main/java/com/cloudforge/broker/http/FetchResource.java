package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.log.LogException;
import com.cloudforge.broker.log.PartitionLog;
import com.cloudforge.broker.log.Record;
import com.cloudforge.broker.log.RecordReader;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicException;
import com.cloudforge.broker.topic.TopicRegistry;
import com.fasterxml.jackson.core.Base64Variants;
import com.fasterxml.jackson.core.JsonGenerator;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * The consumer resource:
 * GET /api/v1/topics/{topic}/partitions/{partition}/records.
 *
 * <p>Only the owner of a topic fetches from it. The request names
 * the offset to start at and may lower the record and byte bounds of
 * the broker. The records are read completely before the answer
 * starts, so a failure never leaves a partial answer; the answer is
 * then written as a stream, without holding a lock of the log.
 *
 * <p>Fetches use only a share of the request permits, so consumers
 * that read their answers slowly do not stop appends, commits or the
 * fetches of other clients.
 */
public final class FetchResource implements ApiDispatcher {

    static final String OFFSET = "offset";
    static final String MAX_RECORDS = "maxRecords";
    static final String MAX_BYTES = "maxBytes";

    private static final Set<String> PARAMETERS = Set.of(OFFSET, MAX_RECORDS, MAX_BYTES);

    /** Digits of the largest long, 9223372036854775807. */
    private static final int MAX_DIGITS = 19;

    private final TopicRegistry registry;
    private final RecordReader reader;
    private final BrokerLimits limits;
    private final ErrorResponses errors;
    private final FetchShares shares;

    public FetchResource(TopicRegistry registry, RecordReader reader, BrokerLimits limits, ErrorResponses errors) {
        this.registry = Objects.requireNonNull(registry, "Topic registry is required");
        this.reader = Objects.requireNonNull(reader, "Record reader is required");
        this.limits = Objects.requireNonNull(limits, "Limits are required");
        this.errors = Objects.requireNonNull(errors, "Error responses are required");
        this.shares = new FetchShares(limits.maxConcurrentRequests());
    }

    @Override
    public boolean dispatch(HttpExchange exchange, Principal principal, List<String> segments) throws IOException {

        if (segments.size() != 5 || !"topics".equals(segments.get(0)) || !"partitions".equals(segments.get(2))
                || !"records".equals(segments.get(4))) {
            return false;
        }

        if (!"GET".equals(exchange.getRequestMethod())) {
            errors.send(exchange, BrokerError.METHOD_NOT_ALLOWED, Map.of("Allow", "GET"));
            return true;
        }

        fetch(exchange, principal, segments.get(1), segments.get(3));
        return true;
    }

    private void fetch(HttpExchange exchange, Principal principal, String topicSegment, String partitionSegment)
            throws IOException {

        Optional<ResourceName> name = ResourceName.parse(topicSegment);
        OptionalLong partitionNumber = decimal(partitionSegment);

        if (name.isEmpty() || partitionNumber.isEmpty()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        // Only owners fetch; the administrator manages topics.
        if (!(principal instanceof Principal.Client owner)) {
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

        if (partitionNumber.getAsLong() >= topic.partitions()) {
            errors.send(exchange, BrokerError.PARTITION_NOT_FOUND);
            return;
        }

        int partition = (int) partitionNumber.getAsLong();
        Optional<FetchRequest> request = FetchRequest.parse(exchange.getRequestURI().getRawQuery(), limits);

        if (request.isEmpty()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        if (!shares.tryAcquire(owner.id())) {
            errors.send(exchange, BrokerError.BROKER_BUSY, Map.of("Retry-After", "1"));
            return;
        }

        try {
            readAndSend(exchange, topic, partition, request.get());
        } finally {
            shares.release(owner.id());
        }
    }

    private void readAndSend(HttpExchange exchange, Topic topic, int partition, FetchRequest request)
            throws IOException {

        PartitionLog.Fetched fetched;

        try {
            fetched = reader.read(topic, partition, request.offset(), request.maxRecords(), request.maxBytes());
        } catch (LogException exception) {
            errors.send(exchange, RecordResource.errorOf(exception));
            return;
        }

        send(exchange, topic, partition, fetched);
    }

    /**
     * Writes the answer as a stream: keys and values are encoded to
     * Base64 while they are written, so no second copy of the records
     * is built in memory.
     */
    private static void send(HttpExchange exchange, Topic topic, int partition, PartitionLog.Fetched fetched)
            throws IOException {

        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json");
        headers.set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, 0);

        try (OutputStream output = exchange.getResponseBody();
             JsonGenerator generator = JsonExchange.JSON.getFactory().createGenerator(output)) {

            generator.writeStartObject();
            generator.writeStringField("topic", topic.name().value());
            generator.writeNumberField("partition", partition);
            generator.writeArrayFieldStart("records");

            for (Record record : fetched.records()) {
                generator.writeStartObject();
                generator.writeNumberField("offset", record.offset());
                generator.writeStringField("timestamp", Instant.ofEpochMilli(record.timestamp()).toString());

                if (record.eventId().isPresent()) {
                    generator.writeStringField("eventId", record.eventId().get());
                }

                Optional<byte[]> key = record.key();

                if (key.isPresent()) {
                    generator.writeFieldName("key");
                    generator.writeBinary(Base64Variants.MIME_NO_LINEFEEDS, key.get(), 0, key.get().length);
                }

                byte[] value = record.value();
                generator.writeFieldName("value");
                generator.writeBinary(Base64Variants.MIME_NO_LINEFEEDS, value, 0, value.length);
                generator.writeEndObject();
            }

            generator.writeEndArray();
            generator.writeNumberField("nextOffset", fetched.nextOffset());
            generator.writeNumberField("logEndOffset", fetched.logEndOffset());
            generator.writeEndObject();
        }
    }

    /** A non-negative decimal without sign or leading zeros, or none. */
    static OptionalLong decimal(String text) {

        if (text == null || text.isEmpty() || text.length() > MAX_DIGITS
                || (text.length() > 1 && text.charAt(0) == '0')) {
            return OptionalLong.empty();
        }

        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) < '0' || text.charAt(i) > '9') {
                return OptionalLong.empty();
            }
        }

        try {
            return OptionalLong.of(Long.parseLong(text));
        } catch (NumberFormatException exception) {
            // Nineteen digits above the largest long.
            return OptionalLong.empty();
        }
    }

    /**
     * A fetch request: the offset to start at, required, and the
     * record and byte bounds, which default to the limits of the
     * broker and may only lower them.
     */
    record FetchRequest(long offset, int maxRecords, int maxBytes) {

        static Optional<FetchRequest> parse(String query, BrokerLimits limits) {

            if (query == null || query.isEmpty()) {
                return Optional.empty();
            }

            Map<String, Long> values = new HashMap<>();

            for (String parameter : query.split("&", -1)) {

                int equals = parameter.indexOf('=');

                if (equals < 0) {
                    return Optional.empty();
                }

                String name = parameter.substring(0, equals);
                OptionalLong value = decimal(parameter.substring(equals + 1));

                if (!PARAMETERS.contains(name) || value.isEmpty() || values.put(name, value.getAsLong()) != null) {
                    return Optional.empty();
                }
            }

            Long offset = values.get(OFFSET);
            long maxRecords = values.getOrDefault(MAX_RECORDS, (long) limits.maxFetchRecords());
            long maxBytes = values.getOrDefault(MAX_BYTES, (long) limits.maxFetchBytes());

            if (offset == null || maxRecords < 1 || maxRecords > limits.maxFetchRecords()
                    || maxBytes < 1 || maxBytes > limits.maxFetchBytes()) {
                return Optional.empty();
            }

            return Optional.of(new FetchRequest(offset, (int) maxRecords, (int) maxBytes));
        }
    }
}
