package com.cloudforge.controlplane.gateway.controller;

import com.cloudforge.controlplane.deployment.service.DeploymentService;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;
import com.cloudforge.controlplane.workload.database.WorkloadDatabaseTestSupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class GatewayRouteApiIntegrationTest extends WorkloadDatabaseTestSupport {

    private static final String ROUTES = "/api/v1/gateway/routes";

    private static final String GATEWAY_TOKEN =
            new SecretGenerator().generateSecret();

    private static final String OPERATOR_TOKEN =
            new SecretGenerator().generateSecret();

    private static final String RUNTIME_ID = "a".repeat(64);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private DeploymentService deployments;

    @DynamicPropertySource
    static void configureTokens(DynamicPropertyRegistry registry) {
        registry.add(
                "cloudforge.security.gateway.token-hash",
                () -> new SecretHasher().hash(GATEWAY_TOKEN)
        );
        registry.add(
                "cloudforge.security.operator.token-hash",
                () -> new SecretHasher().hash(OPERATOR_TOKEN)
        );
    }

    // ========================================================
    // Access
    // ========================================================

    @Test
    void shouldRefuseRequestsWithoutTheGatewayToken() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String nodeCredential = issueCredential(nodeId);

        for (String authorization : new String[] {
                null,
                "Bearer wrong",
                "Bearer " + OPERATOR_TOKEN,
                "Bearer " + nodeCredential,
                "Basic " + GATEWAY_TOKEN
        }) {
            var request = get(ROUTES);

            if (authorization != null) {
                request.header(HttpHeaders.AUTHORIZATION, authorization);
            }

            mvc.perform(request)
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(
                            HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                    .andExpect(jsonPath("$.code")
                            .value("AUTHENTICATION_FAILED"))
                    .andExpect(jsonPath("$.message")
                            .value("Gateway authentication failed"));
        }
    }

    @Test
    void shouldGrantNoOperatorOrNodeAccessWithTheGatewayToken()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);

        mvc.perform(get("/api/v1/deployments/{id}", UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION,
                                "Bearer " + GATEWAY_TOKEN))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/v1/agents/{node}/commands/claim", nodeId)
                        .header(HttpHeaders.AUTHORIZATION,
                                "Bearer " + GATEWAY_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registrationEpoch\":1}"))
                .andExpect(status().isUnauthorized());
    }

    // ========================================================
    // Routes
    // ========================================================

    @Test
    void shouldListRunningWorkloadsOnReadyNodesOldestFirst()
            throws Exception {

        UUID nodeId = createNode(4000, 4096);

        UUID first = deploy("web", 18081);
        UUID second = deploy("web", 18082);
        UUID api = deploy("api", 18083);
        UUID stopped = deploy("stopped", 18084);
        UUID pending = deploy("pending", 18085);
        UUID exited = deploy("exited", 18086);
        UUID absent = deploy("absent", 18087);
        UUID unpublished = deploy("unpublished", null);

        for (UUID running : List.of(first, second, api, stopped, unpublished)) {
            observe(running, "RUNNING");
        }
        observe(exited, "EXITED");
        observe(absent, "ABSENT");
        jdbc.update(
                "UPDATE workloads SET desired_state = 'STOPPED'"
                        + " WHERE deployment_id = ?",
                stopped
        );

        MvcResult result = mvc.perform(get(ROUTES)
                        .header(HttpHeaders.AUTHORIZATION,
                                "Bearer " + GATEWAY_TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        JsonNode routes = ownRoutes(json.readTree(body));

        assertThat(json.readTree(body).get("generatedAt").asText())
                .isNotBlank();
        assertThat(routes).hasSize(2);

        assertThat(routes.get(0).get("application").asText())
                .isEqualTo("api");
        assertThat(deploymentIds(routes.get(0))).containsExactly(api);

        JsonNode web = routes.get(1);
        assertThat(web.get("project").asText()).isEqualTo(projectName);
        assertThat(web.get("application").asText()).isEqualTo("web");
        assertThat(deploymentIds(web))
                .containsExactlyElementsOf(oldestFirst(first, second));
        assertThat(web.get("backends").get(0).get("hostPort").asInt())
                .isIn(18081, 18082);
        assertThat(web.get("backends").get(0).fieldNames())
                .toIterable()
                .containsExactly("deploymentId", "hostPort", "createdAt");

        // Desired STOPPED, never observed, EXITED, ABSENT and
        // unpublished workloads are not routable.
        List<UUID> listed = new ArrayList<>();
        for (JsonNode route : routes) {
            listed.addAll(deploymentIds(route));
        }
        assertThat(listed)
                .containsExactlyInAnyOrder(first, second, api)
                .doesNotContain(stopped, pending, exited, absent, unpublished);

        // No address reported by an Agent reaches the gateway.
        assertThat(body)
                .doesNotContain(nodeId.toString())
                .doesNotContain("test-host");
    }

    @Test
    void shouldDropWorkloadsOfANodeThatIsNotReady() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        UUID web = deploy("web", 18081);
        observe(web, "RUNNING");

        assertThat(ownRoutes(routes())).hasSize(1);

        for (String status : List.of("SUSPECT", "UNREACHABLE", "DRAINING")) {

            jdbc.update(
                    "UPDATE nodes SET status = ? WHERE id = ?",
                    status,
                    nodeId
            );

            assertThat(ownRoutes(routes())).as(status).isEmpty();
        }

        jdbc.update(
                "UPDATE nodes SET status = 'READY' WHERE id = ?",
                nodeId
        );

        assertThat(ownRoutes(routes())).hasSize(1);
    }

    @Test
    void shouldAnswerWithoutRoutesWhenNothingRuns() throws Exception {

        createNode(1000, 1024);
        deploy("web", 18081);

        assertThat(ownRoutes(routes())).isEmpty();
    }

    // ========================================================
    // Helpers
    // ========================================================

    private UUID deploy(String application, Integer hostPort) {
        return deployments
                .deploy(request(application, LIMITS, hostPort))
                .deploymentId();
    }

    /**
     * Records an observation as an accepted status report would.
     */
    private void observe(UUID deploymentId, String state) {

        Timestamp now = Timestamp.from(now());

        jdbc.update(
                """
                UPDATE workloads
                SET observed_state = ?,
                    observed_epoch = 1,
                    observed_sequence = 1,
                    observed_at = ?,
                    updated_at = ?,
                    runtime_id = ?,
                    exit_code = ?
                WHERE deployment_id = ?
                """,
                state,
                now,
                now,
                "ABSENT".equals(state) ? null : RUNTIME_ID,
                "EXITED".equals(state) ? 0 : null,
                deploymentId
        );
    }

    private JsonNode routes() throws Exception {
        return json.readTree(mvc.perform(get(ROUTES)
                        .header(HttpHeaders.AUTHORIZATION,
                                "Bearer " + GATEWAY_TOKEN))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsByteArray());
    }

    /** Other test classes may leave routes of their own projects. */
    private JsonNode ownRoutes(JsonNode response) {

        var own = json.createArrayNode();

        for (JsonNode route : response.get("routes")) {
            if (projectName.equals(route.get("project").asText())) {
                own.add(route);
            }
        }

        return own;
    }

    private static List<UUID> deploymentIds(JsonNode route) {

        List<UUID> ids = new ArrayList<>();

        for (JsonNode backend : route.get("backends")) {
            ids.add(UUID.fromString(backend.get("deploymentId").asText()));
        }

        return ids;
    }

    private List<UUID> oldestFirst(UUID first, UUID second) {
        return jdbc.queryForList(
                """
                SELECT id
                FROM deployments
                WHERE id IN (?, ?)
                ORDER BY created_at, id
                """,
                UUID.class,
                first,
                second
        );
    }
}
