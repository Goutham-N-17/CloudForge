package com.cloudforge.controlplane.deployment.controller;

import com.cloudforge.controlplane.auth.web.GatewayAuthenticationInterceptor;
import com.cloudforge.controlplane.auth.web.MonitoringAuthenticationInterceptor;
import com.cloudforge.controlplane.auth.web.OperatorAuthenticationInterceptor;
import com.cloudforge.controlplane.auth.web.ProjectAuthenticationInterceptor;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Access, validation and idempotency of the deployment API.
 */
class DeploymentApiIntegrationTest extends DeploymentApiTestSupport {

    private static final Set<Class<?>> AUTHENTICATION = Set.of(
            OperatorAuthenticationInterceptor.class,
            ProjectAuthenticationInterceptor.class,
            GatewayAuthenticationInterceptor.class,
            MonitoringAuthenticationInterceptor.class
    );

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    // ========================================================
    // Access
    // ========================================================

    @Test
    void shouldRefuseRequestsWithoutOperatorToken()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String nodeCredential = issueCredential(nodeId);

        // The invalid body must not be read before the token.
        for (String authorization : new String[] {
                null,
                "Bearer wrong",
                "Bearer " + nodeCredential,
                "Basic " + OPERATOR_TOKEN
        }) {
            var request = post(DEPLOYMENTS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{");

            if (authorization != null) {
                request.header(
                        HttpHeaders.AUTHORIZATION,
                        authorization
                );
            }

            mvc.perform(request)
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(
                            HttpHeaders.WWW_AUTHENTICATE,
                            "Bearer"
                    ))
                    .andExpect(jsonPath("$.code")
                            .value("AUTHENTICATION_FAILED"));
        }

        assertThat(count("workloads", nodeId)).isZero();
    }

    @Test
    void shouldNotAcceptOperatorTokenAsNodeCredential()
            throws Exception {

        claim(createNode(1000, 1024), OPERATOR_TOKEN)
                .andExpect(status().isUnauthorized());
    }

    /**
     * A new controller must not become public by accident.
     */
    @Test
    void shouldProtectEveryPathThatIsNotForAgentsOrHealth()
            throws Exception {

        Map<Class<?>, Integer> paths = new HashMap<>();

        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry
                : mappings.getHandlerMethods().entrySet()) {

            RequestMappingInfo mapping = entry.getKey();

            for (String pattern : mapping.getPatternValues()) {

                if (!pattern.startsWith("/api/")
                        || pattern.startsWith("/api/v1/agents/")
                        || pattern.equals("/api/v1/health")) {
                    continue;
                }

                String method = mapping.getMethodsCondition()
                        .getMethods()
                        .iterator()
                        .next()
                        .name();

                MockHttpServletRequest request =
                        new MockHttpServletRequest(
                                method,
                                pattern.replaceAll(
                                        "\\{[^}]+}",
                                        UUID.randomUUID().toString()
                                )
                        );
                request.setContentType(
                        MediaType.APPLICATION_JSON_VALUE
                );
                ServletRequestPathUtils.parseAndCache(request);

                HandlerExecutionChain chain =
                        mappings.getHandler(request);

                // Exactly one kind of token protects each path. A
                // project token opens only the databases and the
                // storage of its project, the gateway token only its
                // read API, the monitoring token only the metrics.
                Class<?> expected = pattern.startsWith("/api/v1/gateway/")
                        ? GatewayAuthenticationInterceptor.class
                        : pattern.startsWith("/api/v1/monitoring/")
                        ? MonitoringAuthenticationInterceptor.class
                        : pattern.startsWith(
                                "/api/v1/projects/{project}/databases"
                        ) || pattern.equals(
                                "/api/v1/projects/{project}/storage"
                        )
                        ? ProjectAuthenticationInterceptor.class
                        : OperatorAuthenticationInterceptor.class;

                assertThat(chain.getInterceptorList().stream()
                        .<Class<?>>map(Object::getClass)
                        .filter(AUTHENTICATION::contains))
                        .as(method + " " + pattern)
                        .containsExactly(expected);

                paths.merge(expected, 1, Integer::sum);
            }
        }

        assertThat(paths).isEqualTo(Map.of(
                OperatorAuthenticationInterceptor.class, 10,
                ProjectAuthenticationInterceptor.class, 6,
                GatewayAuthenticationInterceptor.class, 1,
                MonitoringAuthenticationInterceptor.class, 1
        ));
    }

    // ========================================================
    // Deploy
    // ========================================================

    @Test
    void shouldCreateDeploymentOnceForRepeatedRequest()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        UUID key = UUID.randomUUID();

        JsonNode created = read(deploy(key, deployBody("web"))
                .andExpect(status().isCreated())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));

        assertThat(created.get("project").asText())
                .isEqualTo(projectName);
        assertThat(created.get("application").asText())
                .isEqualTo("web");
        assertThat(created.get("releaseNumber").asInt())
                .isEqualTo(1);
        assertThat(created.get("nodeId").asText())
                .isEqualTo(nodeId.toString());
        assertThat(created.get("desiredState").asText())
                .isEqualTo("RUNNING");
        assertThat(created.get("observedState").isNull()).isTrue();
        assertThat(created.get("lastOperation").get("type")
                .asText()).isEqualTo("WORKLOAD_START");
        assertThat(created.get("lastOperation").get("status")
                .asText()).isEqualTo("PENDING");

        assertThat(read(deploy(key, deployBody("web"))
                .andExpect(status().isOk()))).isEqualTo(created);

        Map<String, Object> changed = deployBody("web");
        changed.put("memoryMib", 65);

        deploy(key, changed)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("IDEMPOTENCY_CONFLICT"));

        assertThat(count("workloads", nodeId)).isEqualTo(1);
        assertThat(count("commands", nodeId)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({
            "project, Web",
            "application, a_b",
            "image, nginx",
            "image, https://nginx:alpine",
            "cpuMillicores, 0",
            "memoryMib, 1",
            "hostPort, 65536",
            "containerPort, 0",
            "project,",
            "image,",
            "cpuMillicores,",
            "memoryMib,",
            "hostPort,",
            "containerPort,"
    })
    void shouldRejectInvalidValue(String field, String value)
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        Map<String, Object> body = deployBody("web");

        body.put(field, value != null
                && body.get(field) instanceof Integer
                ? Integer.valueOf(value)
                : value);

        deploy(UUID.randomUUID(), body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("VALIDATION_FAILED"));

        assertThat(count("workloads", nodeId)).isZero();
    }

    @Test
    void shouldRejectUnknownFieldsAndMissingKey()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        Map<String, Object> body = deployBody("web");
        body.put("privileged", true);

        deploy(UUID.randomUUID(), body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("INVALID_REQUEST"));

        mvc.perform(post(DEPLOYMENTS)
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + OPERATOR_TOKEN
                )
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(
                        deployBody("web")
                )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("INVALID_REQUEST"));

        assertThat(count("workloads", nodeId)).isZero();
    }

    @Test
    void shouldStoreNothingIfNoNodeIsSuitable() throws Exception {

        UUID nodeId = createNode(100, 1024);

        deploy(UUID.randomUUID(), deployBody("web"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("NO_SUITABLE_NODE"));

        assertThat(count("workloads", nodeId)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM projects WHERE name = ?",
                Long.class,
                projectName
        )).isZero();
    }

    // ========================================================
    // Unknown deployment
    // ========================================================

    @Test
    void shouldReportUnknownDeployment() throws Exception {

        UUID unknown = UUID.randomUUID();

        mvc.perform(get(DEPLOYMENTS + "/{id}", unknown)
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + OPERATOR_TOKEN
                ))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code")
                        .value("RESOURCE_NOT_FOUND"));

        for (String operation : new String[] {"stop", "restart"}) {
            operate(operation, unknown, UUID.randomUUID())
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code")
                            .value("RESOURCE_NOT_FOUND"));
        }
    }
}
