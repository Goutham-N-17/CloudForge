package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.group.GroupOffsets;
import com.cloudforge.broker.log.EndOffsets;
import com.cloudforge.broker.log.LogException;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicException;
import com.cloudforge.broker.topic.TopicRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * The consumer-group resource: POST and GET
 * /api/v1/groups/{group}/offsets.
 *
 * <p>A client commits, for a topic it owns, the next offset its group
 * reads per partition, and reads the committed offsets back. Groups
 * belong to the client: the same group name of two clients never
 * shares progress. A commit is answered after it was forced to the
 * journal; an offset beyond the log end or below the committed one is
 * refused and nothing is stored.
 */
public final class GroupResource implements ApiDispatcher {

    /** Largest commit body: a topic name and one entry for each of up to 256 partitions. */
    static final int MAX_REQUEST_BYTES = 64 * 1024;

    private static final Set<String> REQUEST_FIELDS = Set.of("topic", "offsets");
    private static final Set<String> ENTRY_FIELDS = Set.of("partition", "offset");

    private final TopicRegistry registry;
    private final GroupOffsets offsets;
    private final EndOffsets ends;
    private final ErrorResponses errors;
    private final JsonExchange json;

    public GroupResource(TopicRegistry registry, GroupOffsets offsets, EndOffsets ends, ErrorResponses errors) {
        this.registry = Objects.requireNonNull(registry, "Topic registry is required");
        this.offsets = Objects.requireNonNull(offsets, "Group offsets are required");
        this.ends = Objects.requireNonNull(ends, "End offsets are required");
        this.errors = Objects.requireNonNull(errors, "Error responses are required");
        this.json = new JsonExchange(errors);
    }

    @Override
    public boolean dispatch(HttpExchange exchange, Principal principal, List<String> segments) throws IOException {

        if (segments.size() != 3 || !"groups".equals(segments.get(0)) || !"offsets".equals(segments.get(2))) {
            return false;
        }

        String method = exchange.getRequestMethod();

        if (!"POST".equals(method) && !"GET".equals(method)) {
            errors.send(exchange, BrokerError.METHOD_NOT_ALLOWED, Map.of("Allow", "GET, POST"));
            return true;
        }

        Optional<ResourceName> group = ResourceName.parse(segments.get(1));

        if (group.isEmpty()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return true;
        }

        // Groups belong to clients; the administrator manages topics.
        if (!(principal instanceof Principal.Client client)) {
            errors.send(exchange, BrokerError.FORBIDDEN);
            return true;
        }

        if ("POST".equals(method)) {
            commit(exchange, client, group.get());
        } else {
            read(exchange, client, group.get());
        }

        return true;
    }

    private void commit(HttpExchange exchange, Principal.Client client, ResourceName group) throws IOException {

        if (exchange.getRequestURI().getRawQuery() != null) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        Optional<JsonNode> body = json.readObject(exchange, MAX_REQUEST_BYTES);

        if (body.isEmpty()) {
            return;
        }

        Optional<CommitRequest> request = CommitRequest.parse(body.get());

        if (request.isEmpty()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        Topic topic;

        try {
            topic = registry.require(client, request.get().topic());
        } catch (TopicException exception) {
            errors.send(exchange, TopicResource.errorOf(exception));
            return;
        }

        SortedMap<Integer, Long> wanted = request.get().offsets();

        if (wanted.size() > topic.partitions() || wanted.lastKey() >= topic.partitions()) {
            errors.send(exchange, BrokerError.PARTITION_NOT_FOUND);
            return;
        }

        try {
            // A log end only grows, so an offset checked here stays within the log.
            for (Map.Entry<Integer, Long> entry : wanted.entrySet()) {
                if (entry.getValue() > ends.endOffset(topic, entry.getKey())) {
                    errors.send(exchange, BrokerError.OFFSET_OUT_OF_RANGE);
                    return;
                }
            }
        } catch (LogException exception) {
            errors.send(exchange, RecordResource.errorOf(exception));
            return;
        }

        SortedMap<Integer, Long> committed;

        try {
            committed = offsets.commit(client.id(), group, topic.id(), wanted);
        } catch (GroupOffsets.OffsetException exception) {
            errors.send(exchange, switch (exception.reason()) {
                case REGRESSION -> BrokerError.OFFSET_REGRESSION;
                case STORAGE_FULL -> BrokerError.STORAGE_FULL;
                case UNAVAILABLE -> BrokerError.INTERNAL_ERROR;
            });
            return;
        }

        JsonExchange.send(exchange, 200, view(group, topic, committed), Map.of());
    }

    private void read(HttpExchange exchange, Principal.Client client, ResourceName group) throws IOException {

        String query = exchange.getRequestURI().getRawQuery();

        if (query == null || !query.startsWith("topic=")) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        Optional<ResourceName> topicName = ResourceName.parse(query.substring("topic=".length()));

        if (topicName.isEmpty()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        Topic topic;

        try {
            topic = registry.require(client, topicName.get());
        } catch (TopicException exception) {
            errors.send(exchange, TopicResource.errorOf(exception));
            return;
        }

        JsonExchange.send(exchange, 200, view(group, topic, offsets.committed(client.id(), group, topic.id())),
                Map.of());
    }

    static Map<String, Object> view(ResourceName group, Topic topic, SortedMap<Integer, Long> committed) {

        List<Map<String, Object>> entries = new ArrayList<>();

        committed.forEach((partition, offset) -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("partition", partition);
            entry.put("offset", offset);
            entries.add(entry);
        });

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("group", group.value());
        fields.put("topic", topic.name().value());
        fields.put("offsets", entries);
        return fields;
    }

    /**
     * A commit: the topic and, for 1 to 256 distinct partitions, the
     * next offset the group reads.
     */
    record CommitRequest(ResourceName topic, SortedMap<Integer, Long> offsets) {

        static final int MAX_ENTRIES = 256;

        static Optional<CommitRequest> parse(JsonNode body) {

            if (!hasExactly(body, REQUEST_FIELDS)) {
                return Optional.empty();
            }

            JsonNode topicNode = body.get("topic");
            JsonNode entriesNode = body.get("offsets");

            if (!topicNode.isTextual() || !ResourceName.isValid(topicNode.textValue())
                    || !entriesNode.isArray() || entriesNode.isEmpty() || entriesNode.size() > MAX_ENTRIES) {
                return Optional.empty();
            }

            SortedMap<Integer, Long> offsets = new TreeMap<>();

            for (JsonNode entry : entriesNode) {

                if (!entry.isObject() || !hasExactly(entry, ENTRY_FIELDS)) {
                    return Optional.empty();
                }

                JsonNode partition = entry.get("partition");
                JsonNode offset = entry.get("offset");

                if (!partition.isIntegralNumber() || !partition.canConvertToInt() || partition.intValue() < 0
                        || !offset.isIntegralNumber() || !offset.canConvertToLong() || offset.longValue() < 0
                        || offsets.put(partition.intValue(), offset.longValue()) != null) {
                    return Optional.empty();
                }
            }

            return Optional.of(new CommitRequest(new ResourceName(topicNode.textValue()), offsets));
        }

        private static boolean hasExactly(JsonNode node, Set<String> fields) {
            if (node.size() != fields.size()) {
                return false;
            }
            for (Iterator<String> names = node.fieldNames(); names.hasNext(); ) {
                if (!fields.contains(names.next())) {
                    return false;
                }
            }
            return true;
        }
    }
}
