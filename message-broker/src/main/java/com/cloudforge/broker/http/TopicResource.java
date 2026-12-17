package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicException;
import com.cloudforge.broker.topic.TopicRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The topic resources: POST and GET /api/v1/topics and
 * GET /api/v1/topics/{topic}.
 */
public final class TopicResource implements ApiDispatcher {

    /** The largest create request body. */
    static final int MAX_CREATE_BYTES = 4 * 1024;

    private static final Set<String> CREATE_FIELDS = Set.of("name", "partitions", "owner");

    private final TopicRegistry registry;
    private final ErrorResponses errors;
    private final JsonExchange json;

    public TopicResource(TopicRegistry registry, ErrorResponses errors) {
        this.registry = Objects.requireNonNull(registry, "Topic registry is required");
        this.errors = Objects.requireNonNull(errors, "Error responses are required");
        this.json = new JsonExchange(errors);
    }

    @Override
    public boolean dispatch(HttpExchange exchange, Principal principal, List<String> segments) throws IOException {

        if (segments.isEmpty() || !"topics".equals(segments.get(0)) || segments.size() > 2) {
            return false;
        }

        if (exchange.getRequestURI().getRawQuery() != null) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return true;
        }

        String method = exchange.getRequestMethod();

        if (segments.size() == 1) {
            if ("POST".equals(method)) {
                create(exchange, principal);
            } else {
                list(exchange, principal);
            }
            return true;
        }

        if (!"GET".equals(method)) {
            errors.send(exchange, BrokerError.METHOD_NOT_ALLOWED, Map.of("Allow", "GET"));
            return true;
        }

        get(exchange, principal, segments.get(1));
        return true;
    }

    private void create(HttpExchange exchange, Principal principal) throws IOException {

        if (!(principal instanceof Principal.Admin)) {
            errors.send(exchange, BrokerError.FORBIDDEN);
            return;
        }

        Optional<JsonNode> body = json.readObject(exchange, MAX_CREATE_BYTES);

        if (body.isEmpty()) {
            return;
        }

        Optional<CreateRequest> request = CreateRequest.parse(body.get());

        if (request.isEmpty()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        TopicRegistry.Creation creation;

        try {
            creation = registry.create(request.get().name(), request.get().partitions(), request.get().owner());
        } catch (TopicException exception) {
            errors.send(exchange, errorOf(exception));
            return;
        }

        JsonExchange.send(exchange, creation.created() ? 201 : 200, view(creation.topic()),
                Map.of("Location", "/api/v1/topics/" + creation.topic().name()));
    }

    private void list(HttpExchange exchange, Principal principal) throws IOException {

        List<Map<String, Object>> topics = registry.list(principal).stream().map(TopicResource::view).toList();

        JsonExchange.send(exchange, 200, Map.of("topics", topics), Map.of());
    }

    private void get(HttpExchange exchange, Principal principal, String segment) throws IOException {

        Optional<ResourceName> name = ResourceName.parse(segment);

        if (name.isEmpty()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        try {
            JsonExchange.send(exchange, 200, view(registry.require(principal, name.get())), Map.of());
        } catch (TopicException exception) {
            errors.send(exchange, errorOf(exception));
        }
    }

    /** The answer for a topic; the internal identifier stays inside the broker. */
    static Map<String, Object> view(Topic topic) {

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", topic.name().value());
        fields.put("partitions", topic.partitions());
        fields.put("owner", topic.owner().value());
        fields.put("createdAt", topic.createdAt().toString());
        return fields;
    }

    /** The error answer of a refused topic request. */
    public static BrokerError errorOf(TopicException exception) {
        return switch (exception.reason()) {
            case INVALID_PARTITION_COUNT, UNKNOWN_OWNER, INVALID_PARTITION -> BrokerError.INVALID_REQUEST;
            case TOPIC_EXISTS -> BrokerError.TOPIC_EXISTS;
            case QUOTA_EXCEEDED -> BrokerError.QUOTA_EXCEEDED;
            case TOPIC_NOT_FOUND -> BrokerError.TOPIC_NOT_FOUND;
            case PARTITION_NOT_FOUND -> BrokerError.PARTITION_NOT_FOUND;
            case STORAGE_FAILED, CREATION_DISABLED -> BrokerError.INTERNAL_ERROR;
        };
    }

    /** A create request with exactly the fields name, partitions and owner. */
    record CreateRequest(ResourceName name, int partitions, ResourceName owner) {

        static Optional<CreateRequest> parse(JsonNode body) {

            if (body.size() != CREATE_FIELDS.size()) {
                return Optional.empty();
            }

            Iterator<String> fields = body.fieldNames();

            while (fields.hasNext()) {
                if (!CREATE_FIELDS.contains(fields.next())) {
                    return Optional.empty();
                }
            }

            JsonNode name = body.get("name");
            JsonNode partitions = body.get("partitions");
            JsonNode owner = body.get("owner");

            if (!name.isTextual() || !owner.isTextual()
                    || !partitions.isIntegralNumber() || !partitions.canConvertToInt()) {
                return Optional.empty();
            }

            Optional<ResourceName> topicName = ResourceName.parse(name.textValue());
            Optional<ResourceName> ownerName = ResourceName.parse(owner.textValue());

            if (topicName.isEmpty() || ownerName.isEmpty()) {
                return Optional.empty();
            }

            return Optional.of(new CreateRequest(topicName.get(), partitions.intValue(), ownerName.get()));
        }
    }
}
