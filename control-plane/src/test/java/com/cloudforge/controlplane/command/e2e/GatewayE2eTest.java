package com.cloudforge.controlplane.command.e2e;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sends requests through the packaged gateway to real nginx
 * containers that the operator API deployed to a packaged Node
 * Agent, and changes the containers while requests continue.
 */
@EnabledOnOs(OS.LINUX)
@EnabledIfSystemProperty(named = "cloudforge.e2e.enabled", matches = "true")
@Timeout(value = 240, unit = TimeUnit.SECONDS)
class GatewayE2eTest extends GatewayE2eSupport {

    // ========================================================
    // A. Forwarding and round robin
    // ========================================================

    @Test
    void shouldForwardToTwoRealWorkloadsInTurn() throws Exception {

        enroll("a");

        Workload first = deployRunning("web");
        Workload second = deployRunning("web");

        // The routes API lists both, oldest deployment first,
        // without node data.
        JsonNode routes = routes();
        JsonNode route = routeOf(routes, "web");

        assertEquals(2, route.get("backends").size());
        assertEquals(first.deploymentId().toString(),
                route.get("backends").get(0).get("deploymentId").asText());
        assertEquals(first.hostPort(), route.get("backends").get(0).get("hostPort").asInt());
        assertEquals(second.hostPort(), route.get("backends").get(1).get("hostPort").asInt());
        assertFalse(routes.toString().contains(nodeIds.getFirst().toString()));

        GatewayProcessHarness gateway = startGateway(Map.of("CLOUDFORGE_GATEWAY_RATE_CAPACITY", "0"));
        awaitHealthy(gateway, first, 1);
        awaitHealthy(gateway, second, 1);

        // Twenty requests, each with its own tag, alternate.
        for (int index = 0; index < 20; index++) {
            HttpResponse<String> response = get(gateway, "/apps/" + fixture + "/web/?e2e=rr-" + index);
            assertEquals(200, response.statusCode(), response.body());
            assertTrue(response.body().contains("Welcome to nginx"), response.body());
        }

        awaitLogged(List.of(first, second), "e2e=rr-", 20);
        assertEquals(10, logged(first, "e2e=rr-"));
        assertEquals(10, logged(second, "e2e=rr-"));

        for (int index = 0; index < 20; index++) {
            String tag = "e2e=rr-" + index + " ";
            assertEquals(1, logged(first, tag) + logged(second, tag), tag);
        }

        // Path and query reach the backend without the route prefix.
        assertTrue((accessLog(first) + accessLog(second)).contains("\"GET /?e2e=rr-0 HTTP/1.1\" 200"));

        // Backend answers pass through unchanged.
        HttpResponse<String> missing = get(gateway, "/apps/" + fixture + "/web/missing.html?e2e=missing");
        assertEquals(404, missing.statusCode());
        assertTrue(missing.body().contains("nginx"), missing.body());

        HttpResponse<String> post = http.send(HttpRequest.newBuilder(
                        gateway.uri("/apps/" + fixture + "/web/?e2e=post"))
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString("payload"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(405, post.statusCode());
        assertTrue(post.body().contains("nginx"), post.body());

        HttpResponse<Void> head = http.send(HttpRequest.newBuilder(gateway.uri("/apps/" + fixture + "/web/"))
                .timeout(Duration.ofSeconds(10))
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.discarding());
        assertEquals(200, head.statusCode());

        // A forwarding header chosen by the client never reaches the backend.
        HttpResponse<String> spoofed = http.send(HttpRequest.newBuilder(
                        gateway.uri("/apps/" + fixture + "/web/?e2e=spoofed"))
                .timeout(Duration.ofSeconds(10))
                .header("X-Forwarded-For", "203.0.113.9")
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, spoofed.statusCode());
        awaitLogged(List.of(first, second), "e2e=spoofed", 1);

        String spoofedLine = (accessLog(first) + accessLog(second)).lines()
                .filter(line -> line.contains("e2e=spoofed")).findFirst().orElseThrow();

        assertFalse(spoofedLine.contains("203.0.113.9"), spoofedLine);
        assertTrue(spoofedLine.endsWith("\"127.0.0.1\""), spoofedLine);

        // Another application of the project has no route.
        HttpResponse<String> other = get(gateway, "/apps/" + fixture + "/other/");
        assertEquals(404, other.statusCode());
        assertEquals("ROUTE_NOT_FOUND", json.readTree(other.body()).get("code").asText());
    }

    // ========================================================
    // B. Failover, recovery and removal
    // ========================================================

    @Test
    void shouldFailOverToTheBackupAndRecoverWithRealContainers() throws Exception {

        enroll("a");

        Workload primary = deployRunning("web");
        Workload backup = deployRunning("web");

        GatewayProcessHarness gateway = startGateway(Map.of(
                "CLOUDFORGE_GATEWAY_BALANCING", "active-backup",
                "CLOUDFORGE_GATEWAY_RATE_CAPACITY", "0"));
        awaitHealthy(gateway, primary, 1);
        awaitHealthy(gateway, backup, 1);

        assertEquals(List.of(200, 200, 200, 200, 200), statuses(gateway, "ab-a", 5));
        awaitLogged(List.of(primary, backup), "e2e=ab-a-", 5);
        assertEquals(5, logged(primary, "e2e=ab-a-"));
        assertEquals(0, logged(backup, "e2e=ab-a-"));

        // The primary stops answering but stays RUNNING for the
        // Control Plane: only the health probes notice.
        long paused = System.nanoTime();
        pause(primary);
        gateway.awaitOutput(unhealthy(primary), 1, GATEWAY_TIMEOUT);
        System.out.println("Gateway E2E: primary unhealthy "
                + Duration.ofNanos(System.nanoTime() - paused).toMillis() + " ms after docker pause began");

        assertEquals(List.of(200, 200, 200, 200, 200), statuses(gateway, "ab-b", 5));
        awaitLogged(List.of(backup), "e2e=ab-b-", 5);

        // Without a healthy backend the route answers 503.
        pause(backup);
        gateway.awaitOutput(unhealthy(backup), 1, GATEWAY_TIMEOUT);

        HttpResponse<String> unavailable = get(gateway, "/apps/" + fixture + "/web/?e2e=ab-none");
        assertEquals(503, unavailable.statusCode());
        assertEquals("NO_HEALTHY_BACKEND", json.readTree(unavailable.body()).get("code").asText());

        // Both recover; the primary receives traffic again.
        long resumed = System.nanoTime();
        unpause(primary);
        unpause(backup);
        awaitHealthy(gateway, primary, 2);
        System.out.println("Gateway E2E: primary healthy again "
                + Duration.ofNanos(System.nanoTime() - resumed).toMillis() + " ms after docker unpause began");
        awaitHealthy(gateway, backup, 2);

        assertEquals(List.of(200, 200, 200, 200, 200), statuses(gateway, "ab-c", 5));
        awaitLogged(List.of(primary), "e2e=ab-c-", 5);
        assertEquals(0, logged(backup, "e2e=ab-c-"));

        // No tagged request was received twice or by both.
        for (String phase : List.of("ab-a-", "ab-b-", "ab-c-")) {
            for (int index = 0; index < 5; index++) {
                String tag = "e2e=" + phase + index + " ";
                assertEquals(1, logged(primary, tag) + logged(backup, tag), tag);
            }
        }
        assertEquals(0, logged(primary, "e2e=ab-none") + logged(backup, "e2e=ab-none"));

        // Stopping the primary through the operator API removes it from the routes.
        operate("stop", primary.deploymentId());
        awaitDeployment(primary.deploymentId(), STATE_TIMEOUT,
                operation("WORKLOAD_STOP", "SUCCEEDED", "EXITED"));
        gateway.awaitOutput("Routes updated: 1 routes, 1 backends", 1, GATEWAY_TIMEOUT);

        assertEquals(List.of(200, 200, 200), statuses(gateway, "ab-d", 3));
        awaitLogged(List.of(backup), "e2e=ab-d-", 3);

        // Without any running workload the route disappears.
        operate("stop", backup.deploymentId());
        awaitDeployment(backup.deploymentId(), STATE_TIMEOUT,
                operation("WORKLOAD_STOP", "SUCCEEDED", "EXITED"));
        gateway.awaitOutput("Routes updated: 0 routes, 0 backends", 1, GATEWAY_TIMEOUT);

        HttpResponse<String> gone = get(gateway, "/apps/" + fixture + "/web/");
        assertEquals(404, gone.statusCode());
        assertEquals("ROUTE_NOT_FOUND", json.readTree(gone.body()).get("code").asText());
    }

    // ========================================================
    // C. Rate limits
    // ========================================================

    @Test
    void shouldLimitEachClientOfARealWorkload() throws Exception {

        enroll("a");

        Workload web = deployRunning("web");

        GatewayProcessHarness gateway = startGateway(Map.of(
                "CLOUDFORGE_GATEWAY_RATE_CAPACITY", "5",
                "CLOUDFORGE_GATEWAY_RATE_PER_SECOND", "1"));
        awaitHealthy(gateway, web, 1);

        List<Callable<HttpResponse<String>>> burst = new ArrayList<>();

        for (int index = 0; index < 20; index++) {
            String target = "/apps/" + fixture + "/web/?e2e=lim-" + index;
            String forwarded = "198.51.100." + index;
            burst.add(() -> http.send(HttpRequest.newBuilder(gateway.uri(target))
                    .timeout(Duration.ofSeconds(10))
                    .header("X-Forwarded-For", forwarded)
                    .GET().build(), HttpResponse.BodyHandlers.ofString()));
        }

        long started = System.nanoTime();
        List<HttpResponse<String>> responses = runConcurrently(burst);
        long elapsedSeconds = Math.ceilDiv(System.nanoTime() - started, 1_000_000_000L);

        long accepted = responses.stream().filter(response -> response.statusCode() == 200).count();
        List<HttpResponse<String>> refused = responses.stream()
                .filter(response -> response.statusCode() == 429)
                .toList();

        System.out.println("Gateway E2E: " + accepted + " of 20 concurrent requests accepted, "
                + refused.size() + " refused with 429 in at most " + elapsedSeconds + " s");

        // Spoofed X-Forwarded-For values do not create new budgets.
        assertEquals(20, accepted + refused.size());
        assertTrue(accepted >= 5 && accepted <= 5 + elapsedSeconds, "accepted " + accepted);

        for (HttpResponse<String> response : refused) {
            assertEquals("RATE_LIMITED", json.readTree(response.body()).get("code").asText());
            assertEquals("1", response.headers().firstValue("Retry-After").orElseThrow());
        }

        // Only accepted requests reached the container.
        awaitLogged(List.of(web), "e2e=lim-", accepted);
        Thread.sleep(500);
        assertEquals(accepted, logged(web, "e2e=lim-"));

        // Another client address has its own budget.
        assertEquals(200, statusFrom("127.0.0.2", gateway, "/apps/" + fixture + "/web/?e2e=lim-other"));
    }
}
