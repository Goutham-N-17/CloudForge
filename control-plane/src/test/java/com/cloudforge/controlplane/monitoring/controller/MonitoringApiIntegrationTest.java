package com.cloudforge.controlplane.monitoring.controller;

import com.cloudforge.controlplane.config.StorageProperties;
import com.cloudforge.controlplane.deployment.controller.DeploymentApiTestSupport;
import com.cloudforge.controlplane.monitoring.service.OperationalStateSampler;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Timestamp;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Access to the metrics and their values after real operations.
 */
class MonitoringApiIntegrationTest extends DeploymentApiTestSupport {

    private static final String METRICS = "/api/v1/monitoring/metrics";

    private static final String MONITORING_TOKEN =
            new SecretGenerator().generateSecret();

    private static final String GATEWAY_TOKEN =
            new SecretGenerator().generateSecret();

    /**
     * A series of the platform whose label values hold letters,
     * digits, underscores, dots and plus signs only: no identifier,
     * name or token.
     */
    private static final Pattern CLOUDFORGE_LABEL = Pattern.compile(
            "^cloudforge_[a-z_]+(\\{([a-z_]+=\"[A-Za-z0-9_.+]*\",?)*})?"
                    + " \\S+$"
    );

    @Autowired
    private OperationalStateSampler sampler;

    @Autowired
    private StorageProperties storage;

    @DynamicPropertySource
    static void configureMonitoringToken(
            DynamicPropertyRegistry registry
    ) {
        registry.add(
                "cloudforge.monitoring.token-hash",
                () -> new SecretHasher().hash(MONITORING_TOKEN)
        );
        registry.add(
                "cloudforge.security.gateway.token-hash",
                () -> new SecretHasher().hash(GATEWAY_TOKEN)
        );
    }

    // ========================================================
    // Access
    // ========================================================

    @Test
    void shouldRefuseRequestsWithoutTheMonitoringToken()
            throws Exception {

        String nodeCredential = issueCredential(createNode(1000, 1024));

        for (String authorization : new String[] {
                null,
                "Bearer wrong",
                "Bearer " + OPERATOR_TOKEN,
                "Bearer " + GATEWAY_TOKEN,
                "Bearer " + nodeCredential,
                "Basic " + MONITORING_TOKEN
        }) {
            var request = get(METRICS);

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
                            .value("Monitoring authentication failed"));
        }
    }

    @Test
    void shouldGrantNoOtherAccessWithTheMonitoringToken()
            throws Exception {

        for (String path : new String[] {
                DEPLOYMENTS + "/" + UUID.randomUUID(),
                "/api/v1/gateway/routes",
                "/api/v1/projects/" + projectName + "/storage",
                "/api/v1/provisioning/storage"
        }) {
            mvc.perform(get(path).header(
                            HttpHeaders.AUTHORIZATION,
                            "Bearer " + MONITORING_TOKEN))
                    .andExpect(status().isUnauthorized());
        }
    }

    // ========================================================
    // Format
    // ========================================================

    @Test
    void shouldServeEveryOperationalSeriesInPrometheusTextFormat()
            throws Exception {

        String body = mvc.perform(get(METRICS).header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + MONITORING_TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CONTENT_TYPE,
                        "text/plain;version=0.0.4;charset=utf-8"))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body)
                .contains("# TYPE cloudforge_command_results_total"
                        + " counter")
                .contains("cloudforge_command_results_total{outcome="
                        + "\"failed\",type=\"workload_start\"}")
                .contains("# TYPE cloudforge_command_duration_seconds"
                        + " histogram")
                .contains("cloudforge_command_duration_seconds_bucket{"
                        + "outcome=\"succeeded\",type=\"workload_start\","
                        + "le=\"60.0\"}")
                .contains("cloudforge_provisioning_attempts_total{"
                        + "operation=\"delete\",outcome=\"failed\","
                        + "reason=\"object_missing\"}")
                .contains("cloudforge_provisioning_attempt_duration"
                        + "_seconds_count{operation=\"provision\","
                        + "outcome=\"succeeded\"}")
                .contains("cloudforge_nodes{status=\"unreachable\"}")
                .contains("cloudforge_commands{status=\"expired\"}")
                .contains("cloudforge_workloads{desired=\"running\","
                        + "observed=\"none\"}")
                .contains("cloudforge_managed_databases{status="
                        + "\"deleting\"}")
                .contains("cloudforge_storage_capacity_bytes ")
                .contains("cloudforge_storage_reserved_bytes ")
                .contains("cloudforge_state_sampled_at_seconds ")
                .contains("cloudforge_state_samples_total{outcome="
                        + "\"failed\"}")
                .contains("http_server_requests_seconds")
                .contains("jvm_memory_used_bytes");
    }

    // ========================================================
    // Values after real operations
    // ========================================================

    @Test
    void shouldCountResultsReportedThroughTheAgentApi()
            throws Exception {

        UUID nodeId = createNode(4000, 4096);
        String credential = issueCredential(nodeId);

        String before = scrape();

        unpublished("metrics-ok");
        reportState(
                claimed(nodeId, credential, "WORKLOAD_START"),
                credential,
                "RUNNING"
        ).andExpect(status().isOk());

        unpublished("metrics-failed");
        JsonNode failing = claimed(nodeId, credential, "WORKLOAD_START");
        reportFailure(failing, credential, "IMAGE_PULL_FAILED")
                .andExpect(status().isOk());

        // A replay of the same result counts nothing.
        reportFailure(failing, credential, "IMAGE_PULL_FAILED")
                .andExpect(status().isOk());

        String after = scrape();

        String succeeded = "cloudforge_command_results_total{outcome="
                + "\"succeeded\",type=\"workload_start\"}";
        String failed = "cloudforge_command_results_total{outcome="
                + "\"failed\",type=\"workload_start\"}";
        String succeededTimes = "cloudforge_command_duration_seconds"
                + "_count{outcome=\"succeeded\",type=\"workload_start\"}";

        assertThat(value(after, succeeded) - value(before, succeeded))
                .isEqualTo(1.0);
        assertThat(value(after, failed) - value(before, failed))
                .isEqualTo(1.0);
        assertThat(value(after, succeededTimes)
                - value(before, succeededTimes))
                .isEqualTo(1.0);
        assertThat(value(after, "cloudforge_command_results_total{"
                + "outcome=\"succeeded\",type=\"workload_stop\"}")
                - value(before, "cloudforge_command_results_total{"
                + "outcome=\"succeeded\",type=\"workload_stop\"}"))
                .isZero();
    }

    @Test
    void shouldReportTheStateOfThePlatformAfterASample()
            throws Exception {

        assertThat(sampler.sampleOnce()).isTrue();
        String before = scrape();

        UUID nodeId = createNode(4000, 4096);
        String credential = issueCredential(nodeId);
        UUID started = unpublished("metrics-state");
        reportState(
                claimed(nodeId, credential, "WORKLOAD_START"),
                credential,
                "RUNNING"
        ).andExpect(status().isOk());
        observeRunning(started);
        unpublished("metrics-pending");

        assertThat(sampler.sampleOnce()).isTrue();
        String after = scrape();

        assertThat(delta(before, after,
                "cloudforge_nodes{status=\"ready\"}")).isEqualTo(1.0);
        assertThat(delta(before, after,
                "cloudforge_commands{status=\"succeeded\"}"))
                .isEqualTo(1.0);
        assertThat(delta(before, after,
                "cloudforge_commands{status=\"pending\"}"))
                .isEqualTo(1.0);
        assertThat(delta(before, after,
                "cloudforge_workloads{desired=\"running\","
                        + "observed=\"running\"}"))
                .isEqualTo(1.0);
        assertThat(delta(before, after,
                "cloudforge_workloads{desired=\"running\","
                        + "observed=\"none\"}"))
                .isEqualTo(1.0);
        assertThat(value(after, "cloudforge_storage_capacity_bytes"))
                .isEqualTo((double) storage.capacityBytes());
        assertThat(value(after, "cloudforge_state_sampled_at_seconds"))
                .isCloseTo(now().getEpochSecond(), within(60.0));
    }

    // ========================================================
    // Labels
    // ========================================================

    @Test
    void shouldKeepIdentifiersNamesAndTokensOutOfTheMetrics()
            throws Exception {

        UUID nodeId = createNode(4000, 4096);
        String credential = issueCredential(nodeId);
        UUID deploymentId = unpublished("label-check");
        reportState(
                claimed(nodeId, credential, "WORKLOAD_START"),
                credential,
                "RUNNING"
        ).andExpect(status().isOk());

        mvc.perform(get("/api/v1/projects/{project}/storage", projectName)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + credential));
        mvc.perform(get("/" + UUID.randomUUID()));
        assertThat(sampler.sampleOnce()).isTrue();

        String body = scrape();

        assertThat(body)
                .doesNotContain(nodeId.toString())
                .doesNotContain(deploymentId.toString())
                .doesNotContain(projectName)
                .doesNotContain("label-check")
                .doesNotContain(credential)
                .doesNotContain(OPERATOR_TOKEN)
                .doesNotContain(MONITORING_TOKEN)
                .doesNotContain(new SecretHasher().hash(MONITORING_TOKEN));

        for (String line : body.split("\n")) {
            if (line.startsWith("cloudforge_")) {
                assertThat(line).matches(CLOUDFORGE_LABEL);
            }
        }
    }

    // ========================================================
    // Helpers
    // ========================================================

    /** Deploys without a port, so that one node takes several. */
    private UUID unpublished(String application) throws Exception {

        Map<String, Object> body = deployBody(application);
        body.remove("hostPort");
        body.remove("containerPort");

        return UUID.fromString(read(
                deploy(UUID.randomUUID(), body)
                        .andExpect(status().isCreated())
        ).get("deploymentId").asText());
    }

    /** Records an observation as an accepted status report would. */
    private void observeRunning(UUID deploymentId) {

        Timestamp now = Timestamp.from(now());

        jdbc.update(
                """
                UPDATE workloads
                SET observed_state = 'RUNNING',
                    observed_epoch = 1,
                    observed_sequence = 1,
                    observed_at = ?,
                    updated_at = ?,
                    runtime_id = ?
                WHERE deployment_id = ?
                """,
                now,
                now,
                "a".repeat(64),
                deploymentId
        );
    }

    private String scrape() throws Exception {
        return mvc.perform(get(METRICS).header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + MONITORING_TOKEN))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private static double delta(String before, String after, String series) {
        return value(after, series) - value(before, series);
    }

    /** The value of one series, which must be present. */
    private static double value(String body, String series) {
        Matcher matcher = Pattern.compile(
                "^" + Pattern.quote(series) + " (\\S+)$",
                Pattern.MULTILINE
        ).matcher(body);

        assertThat(matcher.find()).as(series).isTrue();

        return Double.parseDouble(matcher.group(1));
    }
}
