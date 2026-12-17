package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.storage.StorageRoot;
import com.cloudforge.broker.topic.TopicException;
import com.cloudforge.broker.topic.TopicRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 60, unit = TimeUnit.SECONDS)
class TopicResourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC);

    private static final String ADMIN_TOKEN = "admin-token-for-tests";
    private static final String BILLING_TOKEN = "billing-token-for-tests";
    private static final String SHIPPING_TOKEN = "shipping-token-for-tests";

    private static final ResourceName BILLING = new ResourceName("billing");
    private static final ResourceName SHIPPING = new ResourceName("shipping");

    private static final BrokerAuthenticator AUTHENTICATOR = new BrokerAuthenticator(
            Optional.of(TokenHash.of(ADMIN_TOKEN)),
            Map.of(BILLING, TokenHash.of(BILLING_TOKEN), SHIPPING, TokenHash.of(SHIPPING_TOKEN)));

    private static final String INVOICES = "{\"name\":\"invoices\",\"partitions\":4,\"owner\":\"billing\"}";

    @TempDir
    Path temporary;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private final List<String> logs = new CopyOnWriteArrayList<>();

    private StorageRoot storage;
    private TopicRegistry registry;
    private BrokerServer server;

    @BeforeEach
    void start() throws Exception {

        storage = StorageRoot.open(temporary.resolve("data"));
        registry = TopicRegistry.open(storage, BrokerLimits.DEFAULTS, java.util.Set.of(BILLING, SHIPPING), CLOCK, logs::add);

        ErrorResponses errors = new ErrorResponses(CLOCK);
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), 16, AUTHENTICATOR,
                new BrokerApi(List.of(new TopicResource(registry, errors))), errors, logs::add, Duration.ZERO);
    }

    @AfterEach
    void stop() {
        server.close();
        storage.close();
    }

    private URI uri(String target) {
        return URI.create("http://127.0.0.1:" + server.address().getPort() + target);
    }

    private HttpResponse<String> get(String target, String token) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(target)).header("Authorization", "Bearer " + token).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String target, String token, String contentType, String body) throws Exception {

        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(target))
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(body));

        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }

        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> create(String body) throws Exception {
        return post("/api/v1/topics", ADMIN_TOKEN, "application/json", body);
    }

    private static void assertError(HttpResponse<String> response, BrokerError error) throws IOException {

        assertEquals(error.status(), response.statusCode(), response.body());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());

        JsonNode body = JSON.readTree(response.body());

        assertEquals(error.name(), body.get("code").asText());
        assertEquals(error.message(), body.get("message").asText());
        assertEquals(4, body.size(), "The error never echoes the request");
    }

    private static void assertTopic(HttpResponse<String> response, int status, String name, int partitions,
                                    String owner) throws IOException {

        assertEquals(status, response.statusCode(), response.body());
        assertEquals("application/json", response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());

        JsonNode body = JSON.readTree(response.body());

        assertEquals(List.of("name", "partitions", "owner", "createdAt"), fieldNames(body));
        assertEquals(name, body.get("name").asText());
        assertEquals(partitions, body.get("partitions").asInt());
        assertEquals(owner, body.get("owner").asText());
        assertEquals("2026-12-17T10:00:00Z", body.get("createdAt").asText());
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new java.util.ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static List<String> topicNames(HttpResponse<String> response) throws IOException {

        assertEquals(200, response.statusCode(), response.body());

        JsonNode body = JSON.readTree(response.body());
        assertEquals(1, body.size());

        List<String> names = new java.util.ArrayList<>();
        body.get("topics").forEach(topic -> names.add(topic.get("name").asText()));
        return names;
    }

    // ========================================================
    // Create
    // ========================================================

    @Test
    void shouldCreateATopic() throws Exception {

        HttpResponse<String> response = create(INVOICES);

        assertTopic(response, 201, "invoices", 4, "billing");
        assertEquals("/api/v1/topics/invoices", response.headers().firstValue("Location").orElseThrow());
        assertFalse(response.body().contains(registry.list(Principal.ADMIN).get(0).id().toString()),
                "The internal identifier stays inside the broker");
        assertTrue(logs.contains("Topic created: invoices with 4 partitions for billing"), logs.toString());
    }

    @Test
    void shouldAnswerARepeatedCreateWithTheExistingTopic() throws Exception {

        HttpResponse<String> first = create(INVOICES);
        HttpResponse<String> second = create("{\"owner\":\"billing\",\"partitions\":4,\"name\":\"invoices\"}");

        assertTopic(second, 200, "invoices", 4, "billing");
        assertEquals(first.body(), second.body());
        assertEquals(1, registry.topicCount());
    }

    @Test
    void shouldRefuseTheSameNameWithOtherSettings() throws Exception {

        create(INVOICES);

        assertError(create("{\"name\":\"invoices\",\"partitions\":8,\"owner\":\"billing\"}"), BrokerError.TOPIC_EXISTS);
        assertError(create("{\"name\":\"invoices\",\"partitions\":4,\"owner\":\"shipping\"}"), BrokerError.TOPIC_EXISTS);
    }

    @Test
    void shouldLetOnlyTheAdministratorCreateTopics() throws Exception {

        assertError(post("/api/v1/topics", BILLING_TOKEN, "application/json", INVOICES), BrokerError.FORBIDDEN);
        assertEquals(0, registry.topicCount());
    }

    @Test
    void shouldRefuseAClientBeforeReadingItsBody() throws Exception {

        assertError(post("/api/v1/topics", BILLING_TOKEN, "text/plain", "x".repeat(10_000)), BrokerError.FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"name\":\"invoices\",\"partitions\":4}",
            "{\"name\":\"invoices\",\"partitions\":4,\"owner\":\"billing\",\"id\":\"x\"}",
            "{\"name\":\"Invoices\",\"partitions\":4,\"owner\":\"billing\"}",
            "{\"name\":\"../invoices\",\"partitions\":4,\"owner\":\"billing\"}",
            "{\"name\":\"in..voices\",\"partitions\":4,\"owner\":\"billing\"}",
            "{\"name\":\"\",\"partitions\":4,\"owner\":\"billing\"}",
            "{\"name\":7,\"partitions\":4,\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":\"4\",\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":4.0,\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":4.5,\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":null,\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":4294967300,\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":0,\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":33,\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":-1,\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":4,\"owner\":\"BILLING\"}",
            "{\"name\":\"invoices\",\"partitions\":4,\"owner\":\"unknown\"}",
            "{\"name\":\"invoices\",\"name\":\"other\",\"partitions\":4,\"owner\":\"billing\"}",
            "{\"name\":\"invoices\",\"partitions\":4,\"owner\":\"billing\"} {}",
            "{\"name\":\"invoices\",\"partitions\":4,\"owner\":\"billing\"",
            "[]",
            "null",
            "\"invoices\"",
            ""
    })
    void shouldRejectAnInvalidCreateRequest(String body) throws Exception {

        assertError(create(body), BrokerError.INVALID_REQUEST);
        assertEquals(0, registry.topicCount());
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/xml", "application/json; charset=latin1",
            "application/json; charset=utf-8; x=1", "application/jsonx", "multipart/form-data"})
    void shouldRequireJson(String contentType) throws Exception {

        assertError(post("/api/v1/topics", ADMIN_TOKEN, contentType, INVOICES), BrokerError.UNSUPPORTED_MEDIA_TYPE);
        assertError(post("/api/v1/topics", ADMIN_TOKEN, null, INVOICES), BrokerError.UNSUPPORTED_MEDIA_TYPE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/json", "Application/JSON", "application/json;charset=UTF-8",
            "application/json; charset=\"utf-8\""})
    void shouldAcceptJsonWithAnOptionalUtf8Charset(String contentType) throws Exception {
        assertTopic(post("/api/v1/topics", ADMIN_TOKEN, contentType, INVOICES), 201, "invoices", 4, "billing");
    }

    @Test
    void shouldRefuseABodyAboveTheLimit() throws Exception {

        String padded = INVOICES.substring(0, INVOICES.length() - 1)
                + " ".repeat(TopicResource.MAX_CREATE_BYTES) + "}";

        assertError(create(padded), BrokerError.PAYLOAD_TOO_LARGE);
        assertEquals(0, registry.topicCount());
    }

    @Test
    void shouldAcceptABodyAtTheLimit() throws Exception {

        String padded = INVOICES.substring(0, INVOICES.length() - 1)
                + " ".repeat(TopicResource.MAX_CREATE_BYTES - INVOICES.length()) + "}";

        assertEquals(TopicResource.MAX_CREATE_BYTES, padded.length());
        assertTopic(create(padded), 201, "invoices", 4, "billing");
    }

    @Test
    void shouldRefuseAChunkedBodyAboveTheLimit() throws Exception {

        String chunk = " ".repeat(TopicResource.MAX_CREATE_BYTES + 1);
        String request = "POST /api/v1/topics HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "Authorization: Bearer " + ADMIN_TOKEN + "\r\n"
                + "Content-Type: application/json\r\n"
                + "Transfer-Encoding: chunked\r\n"
                + "Connection: close\r\n\r\n"
                + Integer.toHexString(chunk.length()) + "\r\n" + chunk + "\r\n0\r\n\r\n";

        String response = raw(request);

        assertTrue(response.startsWith("HTTP/1.1 413"), response);
        assertTrue(response.contains("\"code\":\"PAYLOAD_TOO_LARGE\""), response);
    }

    @Test
    void shouldEnforceTheQuota() throws Exception {

        for (int i = 0; i < 8; i++) {
            assertEquals(201, create("{\"name\":\"topic-" + i + "\",\"partitions\":32,\"owner\":\"billing\"}")
                    .statusCode());
        }

        assertError(create("{\"name\":\"topic-8\",\"partitions\":1,\"owner\":\"billing\"}"), BrokerError.QUOTA_EXCEEDED);
    }

    // ========================================================
    // List and get
    // ========================================================

    @Test
    void shouldListTopicsByPrincipal() throws Exception {

        create("{\"name\":\"payments\",\"partitions\":1,\"owner\":\"billing\"}");
        create("{\"name\":\"invoices\",\"partitions\":1,\"owner\":\"billing\"}");
        create("{\"name\":\"parcels\",\"partitions\":1,\"owner\":\"shipping\"}");

        assertEquals(List.of("invoices", "parcels", "payments"), topicNames(get("/api/v1/topics", ADMIN_TOKEN)));
        assertEquals(List.of("invoices", "payments"), topicNames(get("/api/v1/topics", BILLING_TOKEN)));
        assertEquals(List.of("parcels"), topicNames(get("/api/v1/topics", SHIPPING_TOKEN)));
    }

    @Test
    void shouldListNoTopicsOfAnEmptyBroker() throws Exception {

        HttpResponse<String> response = get("/api/v1/topics", BILLING_TOKEN);

        assertEquals("{\"topics\":[]}", response.body());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
    }

    @Test
    void shouldGetATopicForTheAdministratorAndItsOwner() throws Exception {

        create(INVOICES);

        assertTopic(get("/api/v1/topics/invoices", ADMIN_TOKEN), 200, "invoices", 4, "billing");
        assertTopic(get("/api/v1/topics/invoices", BILLING_TOKEN), 200, "invoices", 4, "billing");
    }

    @Test
    void shouldAnswerTheTopicOfAnotherClientLikeAMissingTopic() throws Exception {

        create(INVOICES);

        HttpResponse<String> foreign = get("/api/v1/topics/invoices", SHIPPING_TOKEN);
        HttpResponse<String> missing = get("/api/v1/topics/payments", SHIPPING_TOKEN);

        assertError(foreign, BrokerError.TOPIC_NOT_FOUND);
        assertError(missing, BrokerError.TOPIC_NOT_FOUND);
        assertEquals(foreign.headers().map().keySet(), missing.headers().map().keySet());
        assertEquals(foreign.body(), missing.body());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Invoices", "1invoices", "in..voices", "invoices~",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void shouldRejectAnInvalidTopicName(String name) throws Exception {
        assertError(get("/api/v1/topics/" + name, ADMIN_TOKEN), BrokerError.INVALID_REQUEST);
    }

    @Test
    void shouldRejectAQuery() throws Exception {

        create(INVOICES);

        assertError(get("/api/v1/topics?owner=billing", ADMIN_TOKEN), BrokerError.INVALID_REQUEST);
        assertError(get("/api/v1/topics/invoices?x=1", ADMIN_TOKEN), BrokerError.INVALID_REQUEST);
        assertError(post("/api/v1/topics?x=1", ADMIN_TOKEN, "application/json",
                "{\"name\":\"payments\",\"partitions\":1,\"owner\":\"billing\"}"), BrokerError.INVALID_REQUEST);
        assertEquals(1, registry.topicCount());
    }

    @Test
    void shouldAllowOnlyGetOnATopic() throws Exception {

        create(INVOICES);

        HttpResponse<String> response = post("/api/v1/topics/invoices", ADMIN_TOKEN, "application/json", INVOICES);

        assertError(response, BrokerError.METHOD_NOT_ALLOWED);
        assertEquals("GET", response.headers().firstValue("Allow").orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1", "/api/v1/topic", "/api/v1/topics/invoices/partitions",
            "/api/v1/topics/invoices/partitions/0/records", "/api/v1/groups/g/offsets"})
    void shouldAnswerNotFoundForOtherPaths(String path) throws Exception {

        create(INVOICES);

        assertError(get(path, ADMIN_TOKEN), BrokerError.NOT_FOUND);
    }

    @Test
    void shouldAuthenticateBeforeTheTopicIsLookedUp() throws Exception {

        create(INVOICES);

        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/api/v1/topics/invoices")).GET()
                .build(), HttpResponse.BodyHandlers.ofString());

        assertError(response, BrokerError.UNAUTHORIZED);
    }

    // ========================================================
    // Error mapping and media types
    // ========================================================

    @ParameterizedTest
    @EnumSource(TopicException.Reason.class)
    void shouldMapEveryRefusalToAFixedError(TopicException.Reason reason) {

        BrokerError error = TopicResource.errorOf(new TopicException(reason));

        BrokerError expected = switch (reason) {
            case INVALID_PARTITION_COUNT, UNKNOWN_OWNER, INVALID_PARTITION -> BrokerError.INVALID_REQUEST;
            case TOPIC_EXISTS -> BrokerError.TOPIC_EXISTS;
            case QUOTA_EXCEEDED -> BrokerError.QUOTA_EXCEEDED;
            case TOPIC_NOT_FOUND -> BrokerError.TOPIC_NOT_FOUND;
            case PARTITION_NOT_FOUND -> BrokerError.PARTITION_NOT_FOUND;
            case STORAGE_FAILED, CREATION_DISABLED -> BrokerError.INTERNAL_ERROR;
        };

        assertEquals(expected, error);
    }

    @Test
    void shouldRecognizeJsonMediaTypes() {

        assertTrue(JsonExchange.isJson(List.of("application/json")));
        assertTrue(JsonExchange.isJson(List.of(" application/json ; charset=utf-8 ")));
        assertFalse(JsonExchange.isJson(null));
        assertFalse(JsonExchange.isJson(List.of()));
        assertFalse(JsonExchange.isJson(List.of("application/json", "application/json")));
        assertFalse(JsonExchange.isJson(List.of("")));
        assertFalse(JsonExchange.isJson(List.of("application/json;")));
        assertFalse(JsonExchange.isJson(List.of("application/json; charset=utf-16")));
    }

    private String raw(String request) throws IOException {

        try (Socket socket = new Socket("127.0.0.1", server.address().getPort())) {

            socket.setSoTimeout(10_000);

            OutputStream output = socket.getOutputStream();
            output.write(request.getBytes(StandardCharsets.US_ASCII));
            output.flush();

            InputStream input = socket.getInputStream();

            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
