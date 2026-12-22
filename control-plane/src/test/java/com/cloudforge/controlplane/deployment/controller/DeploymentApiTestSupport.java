package com.cloudforge.controlplane.deployment.controller;

import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;
import com.cloudforge.controlplane.workload.database.WorkloadDatabaseTestSupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP calls of an operator and of a Node Agent.
 */
@AutoConfigureMockMvc
public abstract class DeploymentApiTestSupport
        extends WorkloadDatabaseTestSupport {

    protected static final String DEPLOYMENTS =
            "/api/v1/deployments";

    protected static final String OPERATOR_TOKEN =
            new SecretGenerator().generateSecret();

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    @DynamicPropertySource
    static void configureOperatorToken(
            DynamicPropertyRegistry registry
    ) {
        registry.add(
                "cloudforge.security.operator.token-hash",
                () -> new SecretHasher().hash(OPERATOR_TOKEN)
        );
    }

    // ========================================================
    // Operator
    // ========================================================

    protected Map<String, Object> deployBody(String application) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("project", projectName);
        body.put("application", application);
        body.put("image", "nginx:alpine");
        body.put("cpuMillicores", 250);
        body.put("memoryMib", 64);
        body.put("hostPort", 18080);
        body.put("containerPort", 80);

        return body;
    }

    protected ResultActions deploy(
            UUID idempotencyKey,
            Map<String, Object> body
    ) throws Exception {

        return mvc.perform(post(DEPLOYMENTS)
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + OPERATOR_TOKEN
                )
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body)));
    }

    protected UUID deployed(String application) throws Exception {
        return UUID.fromString(read(
                deploy(UUID.randomUUID(), deployBody(application))
                        .andExpect(status().isCreated())
        ).get("deploymentId").asText());
    }

    protected ResultActions operate(
            String operation,
            UUID deploymentId,
            UUID idempotencyKey
    ) throws Exception {

        return mvc.perform(post(
                DEPLOYMENTS + "/{id}/" + operation,
                deploymentId
        )
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + OPERATOR_TOKEN
                )
                .header("Idempotency-Key", idempotencyKey));
    }

    protected JsonNode deployment(UUID deploymentId)
            throws Exception {

        return read(mvc.perform(
                get(DEPLOYMENTS + "/{id}", deploymentId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + OPERATOR_TOKEN
                        )
        ).andExpect(status().isOk()));
    }

    protected void assertOperation(
            UUID deploymentId,
            String type,
            String commandStatus,
            String desiredState
    ) throws Exception {

        JsonNode deployment = deployment(deploymentId);
        JsonNode operation = deployment.get("lastOperation");

        assertThat(operation.get("type").asText())
                .isEqualTo(type);
        assertThat(operation.get("status").asText())
                .isEqualTo(commandStatus);
        assertThat(deployment.get("desiredState").asText())
                .isEqualTo(desiredState);
    }

    // ========================================================
    // Node Agent
    // ========================================================

    protected ResultActions claim(UUID nodeId, String credential)
            throws Exception {

        // Keeps a slow test run from making the node stale.
        jdbc.update(
                "UPDATE nodes SET last_heartbeat_at = ?"
                        + " WHERE id = ?",
                Timestamp.from(now()),
                nodeId
        );

        return mvc.perform(post(
                "/api/v1/agents/{node}/commands/claim",
                nodeId
        )
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + credential
                )
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"registrationEpoch\":1}"));
    }

    protected JsonNode claimed(
            UUID nodeId,
            String credential,
            String expectedType
    ) throws Exception {

        JsonNode assignment = read(
                claim(nodeId, credential).andExpect(status().isOk())
        );

        assertThat(assignment.get("commandType").asText())
                .isEqualTo(expectedType);

        return assignment;
    }

    protected ResultActions reportState(
            JsonNode assignment,
            String credential,
            String state
    ) throws Exception {

        return report(
                assignment,
                credential,
                "SUCCEEDED",
                Map.of("state", state),
                null
        );
    }

    protected ResultActions reportFailure(
            JsonNode assignment,
            String credential,
            String errorCode
    ) throws Exception {

        return report(
                assignment,
                credential,
                "FAILED",
                null,
                errorCode
        );
    }

    private ResultActions report(
            JsonNode assignment,
            String credential,
            String status,
            Object result,
            String errorCode
    ) throws Exception {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("attemptId", assignment.get("attemptId"));
        body.put("registrationEpoch", 1);
        body.put("leaseToken", assignment.get("leaseToken"));
        body.put("status", status);
        body.put("result", result);
        body.put("errorCode", errorCode);
        body.put("errorMessage", errorCode == null
                ? null
                : "The workload command failed");

        return mvc.perform(post(
                "/api/v1/agents/{node}/commands/{command}/result",
                assignment.get("nodeId").asText(),
                assignment.get("commandId").asText()
        )
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + credential
                )
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body)));
    }

    /**
     * Executes the next command of the node successfully.
     */
    protected void complete(
            UUID nodeId,
            String credential,
            String type,
            String state
    ) throws Exception {

        reportState(
                claimed(nodeId, credential, type),
                credential,
                state
        ).andExpect(status().isOk());
    }

    // ========================================================
    // Database
    // ========================================================

    protected long activeReservations(UUID nodeId) {
        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM resource_reservations
                WHERE node_id = ? AND status = 'ACTIVE'
                """,
                Long.class,
                nodeId
        );
    }

    protected JsonNode read(ResultActions response)
            throws Exception {

        return json.readTree(response.andReturn()
                .getResponse()
                .getContentAsByteArray());
    }
}
