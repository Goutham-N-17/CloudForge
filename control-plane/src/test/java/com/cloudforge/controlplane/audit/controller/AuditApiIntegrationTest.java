package com.cloudforge.controlplane.audit.controller;

import com.cloudforge.controlplane.provisioning.controller.ProvisioningApiTestSupport;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Audit events of token, database and credential requests, read
 * through the API of the operator. Events are found by their
 * content, not their order: the clock of a test machine may step
 * back.
 */
class AuditApiIntegrationTest extends ProvisioningApiTestSupport {

    private static final String EVENTS = "/api/v1/audit/events";

    private static final String REQUEST_ID = "X-Request-Id";

    @Test
    void shouldRecordSuccessfulRequestsWithTheirActorResourceAndRequestId()
            throws Exception {

        String project = newProject();

        MvcResult issued = send(
                post(tokens(project))
                        .header(REQUEST_ID, "audit-test-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lifetimeDays\":1}"),
                OPERATOR_TOKEN
        )
                .andExpect(status().isCreated())
                .andExpect(header().string(REQUEST_ID, "audit-test-0001"))
                .andReturn();

        JsonNode token = json.readTree(
                issued.getResponse().getContentAsByteArray()
        );
        String raw = token.get("token").asText();
        String tokenId = token.get("tokenId").asText();
        String databaseId = requested(project, raw, "orders")
                .get("databaseId").asText();

        List<JsonNode> events = events(project);

        assertThat(events).hasSize(2);

        JsonNode issue = only(events, action("PROJECT_TOKEN_ISSUE"));
        assertThat(issue.get("requestId").asText())
                .isEqualTo("audit-test-0001");
        assertThat(issue.get("actorType").asText()).isEqualTo("OPERATOR");
        assertThat(issue.get("actorId").isNull()).isTrue();
        assertThat(issue.get("resourceId").asText()).isEqualTo(tokenId);
        assertThat(issue.get("outcome").asText()).isEqualTo("SUCCEEDED");
        assertThat(issue.get("reason").isNull()).isTrue();

        JsonNode create = only(events, action("DATABASE_CREATE"));
        assertThat(create.get("actorType").asText())
                .isEqualTo("PROJECT_TOKEN");
        assertThat(create.get("actorId").asText()).isEqualTo(tokenId);
        assertThat(create.get("resourceId").asText()).isEqualTo(databaseId);
        assertThat(create.get("outcome").asText()).isEqualTo("SUCCEEDED");
        assertThat(create.get("project").asText()).isEqualTo(project);

        // Identifiers and codes only: never the token itself.
        assertThat(events.toString())
                .doesNotContain(raw)
                .doesNotContain(OPERATOR_TOKEN);
    }

    @Test
    void shouldRecordDeniedAndFailedRequestsWithTheErrorCodeOfTheAnswer()
            throws Exception {

        String project = newProject();
        String other = newProject();
        String token = projectToken(project);
        JsonNode otherIssued = issueToken(other, 1);
        String otherToken = otherIssued.get("token").asText();

        String deniedCode = code(requestDatabase(
                project,
                otherToken,
                UUID.randomUUID(),
                databaseBody("orders")
        ).andExpect(status().isForbidden()));

        Map<String, Object> tooSmall = databaseBody("orders");
        tooSmall.put("storageBytes", 1);
        String failedCode = code(requestDatabase(
                project,
                token,
                UUID.randomUUID(),
                tooSmall
        ).andExpect(status().isBadRequest()));

        List<JsonNode> events = events(project);

        JsonNode denied = only(events, outcome("DENIED"));
        assertThat(denied.get("action").asText()).isEqualTo("DATABASE_CREATE");
        assertThat(denied.get("actorType").asText())
                .isEqualTo("PROJECT_TOKEN");
        assertThat(denied.get("actorId").asText())
                .isEqualTo(otherIssued.get("tokenId").asText());
        assertThat(denied.get("reason").asText())
                .isEqualTo(deniedCode)
                .isEqualTo("ACCESS_DENIED");

        JsonNode failed = only(events, outcome("FAILED"));
        assertThat(failed.get("action").asText()).isEqualTo("DATABASE_CREATE");
        assertThat(failed.get("reason").asText()).isEqualTo(failedCode);
        assertThat(failed.get("resourceId").isNull()).isTrue();

        // The other project only saw its own token being issued.
        assertThat(events(other)).hasSize(1);
    }

    @Test
    void shouldNotStoreRequestsWithoutAnAcceptedTokenOrWithAMalformedProject()
            throws Exception {

        String project = newProject();
        String token = projectToken(project);

        requestDatabase(project, null, UUID.randomUUID(), databaseBody("a"))
                .andExpect(status().isUnauthorized());
        requestDatabase(project, "x".repeat(43), UUID.randomUUID(),
                databaseBody("a"))
                .andExpect(status().isUnauthorized());

        // A project token cannot issue tokens.
        send(
                post(tokens(project))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lifetimeDays\":1}"),
                token
        ).andExpect(status().isUnauthorized());

        send(
                post(tokens("Not_A_Project"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lifetimeDays\":1}"),
                OPERATOR_TOKEN
        ).andExpect(status().is4xxClientError());

        // Only the token issued by the operator.
        assertThat(events(project)).hasSize(1);
    }

    @Test
    void shouldRecordCredentialsDeletionAndRevocationOfTheNamedResource()
            throws Exception {

        String project = newProject();
        JsonNode issued = issueToken(project, 1);
        String token = issued.get("token").asText();
        String tokenId = issued.get("tokenId").asText();
        String databaseId = requested(project, token, "orders")
                .get("databaseId").asText();
        String database = databases(project) + "/" + databaseId;

        // Not ready yet: refused, with the code of the answer.
        String credentialsCode = code(send(
                post(database + "/credentials"),
                token
        ).andExpect(status().is4xxClientError()));

        String mismatchCode = code(send(
                delete(database)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"other\"}"),
                token
        ).andExpect(status().is4xxClientError()));

        send(
                delete(database)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"orders\"}"),
                token
        ).andExpect(status().isAccepted());

        send(delete(tokens(project) + "/" + tokenId), OPERATOR_TOKEN)
                .andExpect(status().isNoContent());

        List<JsonNode> events = events(project);

        JsonNode credentials = only(
                events,
                action("DATABASE_CREDENTIALS_ISSUE")
        );
        assertThat(credentials.get("outcome").asText()).isEqualTo("FAILED");
        assertThat(credentials.get("reason").asText())
                .isEqualTo(credentialsCode);
        assertThat(credentials.get("resourceId").asText())
                .isEqualTo(databaseId);

        JsonNode mismatch = only(
                events,
                action("DATABASE_DELETE").and(outcome("FAILED"))
        );
        assertThat(mismatch.get("reason").asText()).isEqualTo(mismatchCode);
        assertThat(mismatch.get("resourceId").asText()).isEqualTo(databaseId);

        JsonNode deleted = only(
                events,
                action("DATABASE_DELETE").and(outcome("SUCCEEDED"))
        );
        assertThat(deleted.get("resourceId").asText()).isEqualTo(databaseId);
        assertThat(deleted.get("actorId").asText()).isEqualTo(tokenId);

        JsonNode revoked = only(events, action("PROJECT_TOKEN_REVOKE"));
        assertThat(revoked.get("outcome").asText()).isEqualTo("SUCCEEDED");
        assertThat(revoked.get("actorType").asText()).isEqualTo("OPERATOR");
        assertThat(revoked.get("resourceId").asText()).isEqualTo(tokenId);
    }

    @Test
    void shouldReplaceMalformedOrRepeatedRequestIds() throws Exception {

        String project = newProject();

        for (String[] sent : List.of(
                new String[] {"bad id\r\nINFO forged line"},
                new String[] {"short"},
                new String[] {"x".repeat(65)},
                new String[] {"audit-test-0002", "audit-test-0003"}
        )) {
            MvcResult result = send(
                    post(tokens(project))
                            .header(REQUEST_ID, (Object[]) sent)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"lifetimeDays\":1}"),
                    OPERATOR_TOKEN
            ).andExpect(status().isCreated()).andReturn();

            String returned = result.getResponse().getHeader(REQUEST_ID);
            assertThat(UUID.fromString(returned).toString())
                    .isEqualTo(returned);
            assertThat(events(project))
                    .anyMatch(event -> event.get("requestId").asText()
                            .equals(returned));
        }
    }

    @Test
    void shouldPageEventsForTheOperatorOnly() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        projectToken(project);
        projectToken(project);

        JsonNode first = read(send(
                get(EVENTS).param("project", project).param("limit", "2"),
                OPERATOR_TOKEN
        )
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")));

        assertThat(first.get("events")).hasSize(2);
        assertThat(first.get("nextBefore").isNull()).isFalse();

        JsonNode second = read(send(
                get(EVENTS)
                        .param("project", project)
                        .param("limit", "2")
                        .param("before", first.get("nextBefore").asText()),
                OPERATOR_TOKEN
        ).andExpect(status().isOk()));

        assertThat(second.get("events")).hasSize(1);
        assertThat(second.get("nextBefore").isNull()).isTrue();

        Set<String> ids = new HashSet<>();
        first.get("events").forEach(event -> ids.add(event.get("id").asText()));
        second.get("events").forEach(event -> ids.add(event.get("id").asText()));
        assertThat(ids).hasSize(3);

        send(get(EVENTS), token).andExpect(status().isUnauthorized());
        send(get(EVENTS), null).andExpect(status().isUnauthorized());

        for (Map<String, String> invalid : List.of(
                Map.of("limit", "0"),
                Map.of("limit", "201"),
                Map.of("project", "Not_A_Project"),
                Map.of("before", UUID.randomUUID().toString())
        )) {
            var request = get(EVENTS);
            invalid.forEach(request::param);
            send(request, OPERATOR_TOKEN)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    private List<JsonNode> events(String project) throws Exception {

        JsonNode page = read(send(
                get(EVENTS).param("project", project).param("limit", "200"),
                OPERATOR_TOKEN
        ).andExpect(status().isOk()));

        List<JsonNode> events = new ArrayList<>();
        page.get("events").forEach(events::add);

        return events;
    }

    private String code(ResultActions response) throws Exception {
        return read(response).get("code").asText();
    }

    private static JsonNode only(
            List<JsonNode> events,
            Predicate<JsonNode> matching
    ) {
        List<JsonNode> found = events.stream().filter(matching).toList();
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    private static Predicate<JsonNode> action(String action) {
        return event -> event.get("action").asText().equals(action);
    }

    private static Predicate<JsonNode> outcome(String outcome) {
        return event -> event.get("outcome").asText().equals(outcome);
    }
}
