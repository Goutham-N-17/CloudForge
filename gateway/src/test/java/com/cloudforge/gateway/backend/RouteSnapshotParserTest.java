package com.cloudforge.gateway.backend;

import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteSnapshotParserTest {

    private static final String VALID = """
            {
              "generatedAt": "2026-12-16T10:00:05Z",
              "routes": [
                {
                  "project": "demo",
                  "application": "web",
                  "unknownField": true,
                  "backends": [
                    {"deploymentId": "00000000-0000-0000-0000-000000000002", "hostPort": 18082,
                     "createdAt": "2026-12-16T10:00:02Z"},
                    {"deploymentId": "00000000-0000-0000-0000-000000000001", "hostPort": 18081,
                     "createdAt": "2026-12-16T10:00:01Z"}
                  ]
                }
              ]
            }
            """;

    @Test
    void shouldReadAValidAnswer() throws Exception {

        RouteTable table = RouteSnapshotParser.parse(bytes(VALID));

        assertEquals(Instant.parse("2026-12-16T10:00:05Z"), table.generatedAt());
        assertEquals(2, table.backendCount());
        assertEquals(UUID.fromString("00000000-0000-0000-0000-000000000001"),
                table.backends(new RouteKey("demo", "web")).getFirst().deploymentId());
        assertEquals("127.0.0.1:18081",
                table.backends(new RouteKey("demo", "web")).getFirst().authority());
    }

    @Test
    void shouldReadAnAnswerWithoutRoutes() throws Exception {
        assertTrue(RouteSnapshotParser.parse(bytes(
                "{\"generatedAt\":\"2026-12-16T10:00:05Z\",\"routes\":[]}")).routes().isEmpty());
    }

    @Test
    void shouldRefuseTheWholeAnswerForOneInvalidPart() {

        String[] invalid = {
                "not json",
                "[]",
                "{}",
                "{\"generatedAt\":\"yesterday\",\"routes\":[]}",
                "{\"generatedAt\":\"2026-12-16T10:00:05Z\"}",
                VALID.replace("18082", "70000"),
                VALID.replace("18082", "\"18082\""),
                VALID.replace("\"web\"", "\"Web\""),
                VALID.replace("\"demo\"", "\"../x\""),
                VALID.replace("00000000-0000-0000-0000-000000000002", "not-a-uuid"),
                VALID.replace("00000000-0000-0000-0000-000000000002", "00000000-0000-0000-0000-000000000001"),
                VALID.replace("\"createdAt\": \"2026-12-16T10:00:02Z\"", "\"createdAt\": null"),
                "{\"generatedAt\":\"2026-12-16T10:00:05Z\",\"routes\":"
                        + "[{\"project\":\"demo\",\"application\":\"web\",\"backends\":[]}]}",
        };

        for (String answer : invalid) {
            RouteFetchException exception = assertThrows(RouteFetchException.class,
                    () -> RouteSnapshotParser.parse(bytes(answer)), answer);
            assertFalse(exception.getMessage().contains("18082"));
        }
    }

    @Test
    void shouldRefuseARouteThatAppearsTwice() {

        String twice = """
                {"generatedAt": "2026-12-16T10:00:05Z", "routes": [
                  {"project": "demo", "application": "web", "backends": [
                    {"deploymentId": "00000000-0000-0000-0000-000000000001", "hostPort": 18081,
                     "createdAt": "2026-12-16T10:00:01Z"}]},
                  {"project": "demo", "application": "web", "backends": [
                    {"deploymentId": "00000000-0000-0000-0000-000000000002", "hostPort": 18082,
                     "createdAt": "2026-12-16T10:00:02Z"}]}
                ]}
                """;

        assertThrows(RouteFetchException.class, () -> RouteSnapshotParser.parse(bytes(twice)));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
