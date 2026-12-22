package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.auth.service.ProjectAccessTokenService;
import com.cloudforge.controlplane.security.SecretHasher;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tokens that act for one project.
 */
class ProjectTokenApiIntegrationTest
        extends ProvisioningApiTestSupport {

    @Autowired
    private ProjectAccessTokenService service;

    @Test
    void shouldReturnTheTokenOnceAndStoreOnlyItsHash()
            throws Exception {

        String project = newProject();

        JsonNode issued = issueToken(project, 30);
        String token = issued.get("token").asText();

        assertThat(issued.get("project").asText()).isEqualTo(project);
        assertThat(Duration.between(
                Instant.parse(issued.get("createdAt").asText()),
                Instant.parse(issued.get("expiresAt").asText())
        )).isEqualTo(Duration.ofDays(30));

        String row = jdbc.queryForObject(
                "SELECT t::text FROM project_access_tokens t"
                        + " WHERE id = ?",
                String.class,
                id(issued)
        );
        assertThat(row)
                .contains(new SecretHasher().hash(token))
                .doesNotContain(token);

        String listed = send(get(tokens(project)), OPERATOR_TOKEN)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andReturn().getResponse().getContentAsString();
        assertThat(listed)
                .contains(id(issued).toString())
                .doesNotContain(token)
                .doesNotContain(new SecretHasher().hash(token));
    }

    @Test
    void shouldLetOnlyTheOperatorManageTokens() throws Exception {

        String project = newProject();
        JsonNode issued = issueToken(project, 1);
        String own = issued.get("token").asText();

        for (String token : new String[] {null, own}) {

            send(
                    post(tokens(project))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{"),
                    token
            ).andExpect(status().isUnauthorized());
            send(get(tokens(project)), token)
                    .andExpect(status().isUnauthorized());
            send(delete(tokens(project) + "/" + id(issued)), token)
                    .andExpect(status().isUnauthorized());
        }

        send(get(databases(project)), own).andExpect(status().isOk());
    }

    @Test
    void shouldRefuseEveryTokenThatIsNotActive() throws Exception {

        String project = newProject();
        JsonNode revoked = issueToken(project, 1);
        JsonNode expired = issueToken(project, 1);
        String revokedToken = revoked.get("token").asText();
        String expiredToken = expired.get("token").asText();

        send(get(databases(project)), revokedToken)
                .andExpect(status().isOk());
        send(get(databases(project)), expiredToken)
                .andExpect(status().isOk());

        String path = tokens(project) + "/" + id(revoked);
        send(delete(path), OPERATOR_TOKEN)
                .andExpect(status().isNoContent());

        // The time of the first revocation is kept.
        Timestamp revokedAt = revokedAt(revoked);
        send(delete(path), OPERATOR_TOKEN)
                .andExpect(status().isNoContent());
        assertThat(revokedAt(revoked)).isNotNull().isEqualTo(revokedAt);

        jdbc.update(
                "UPDATE project_access_tokens"
                        + " SET created_at = ?, expires_at = ?"
                        + " WHERE id = ?",
                Timestamp.from(now().minusSeconds(60)),
                Timestamp.from(now().minusSeconds(1)),
                id(expired)
        );

        String nodeCredential = issueCredential(createNode(1000, 1024));

        for (String token : new String[] {
                null,
                "wrong",
                nodeCredential,
                revokedToken,
                expiredToken
        }) {
            // The invalid body must not be read before the token.
            send(
                    post(databases(project))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{"),
                    token
            )
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(
                            HttpHeaders.WWW_AUTHENTICATE,
                            "Bearer"
                    ))
                    .andExpect(jsonPath("$.code")
                            .value("AUTHENTICATION_FAILED"));
        }

        assertThat(read(send(get(tokens(project)), OPERATOR_TOKEN))
                .get("tokens")).isEmpty();
    }

    @Test
    void shouldNotRevokeTheTokenOfAnotherProject() throws Exception {

        String project = newProject();
        JsonNode issued = issueToken(project, 1);

        String other = newProject();
        issueToken(other, 1);

        for (String path : List.of(
                tokens(other) + "/" + id(issued),
                tokens(project) + "/" + UUID.randomUUID()
        )) {
            send(delete(path), OPERATOR_TOKEN)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code")
                            .value("RESOURCE_NOT_FOUND"));
        }

        send(get(databases(project)), issued.get("token").asText())
                .andExpect(status().isOk());
        send(get(tokens(newProject())), OPERATOR_TOKEN)
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"lifetimeDays\":0}",
            "{\"lifetimeDays\":366}",
            "{\"lifetimeDays\":-1}"
    })
    void shouldRejectOtherLifetimes(String body) throws Exception {

        String project = newProject();

        send(
                post(tokens(project))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body),
                OPERATOR_TOKEN
        )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("VALIDATION_FAILED"));

        assertThat(projectRows(project)).isZero();
    }

    @Test
    void shouldRejectAnInvalidProjectName() throws Exception {

        send(
                post(tokens("Shop_1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lifetimeDays\":1}"),
                OPERATOR_TOKEN
        )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message")
                        .value("The project name is not valid"));
    }

    @Test
    void shouldKeepTheLimitForCompetingRequests() throws Exception {

        String project = newProject();
        int limit = ProjectAccessTokenService.MAX_ACTIVE_TOKENS;

        Callable<Object> issue = () -> service.issue(project, 1);

        List<Object> results = runConcurrently(
                Collections.nCopies(limit + 4, issue)
        );

        assertThat(results.stream()
                .filter(RuntimeException.class::isInstance))
                .hasSize(4)
                .allMatch(failure -> failure.toString()
                        .endsWith("TOKEN_LIMIT_REACHED"));
        assertThat(service.list(project).tokens()).hasSize(limit);
        assertThat(projectRows(project)).isEqualTo(1);

        send(
                post(tokens(project))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lifetimeDays\":1}"),
                OPERATOR_TOKEN
        )
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("TOKEN_LIMIT_REACHED"));

        // Only active tokens count.
        service.revoke(
                project,
                service.list(project).tokens().getFirst().tokenId()
        );
        issueToken(project, 1);
    }

    @Test
    void shouldKeepTheTokenOutOfItsTextForm() {

        var issued = service.issue(newProject(), 1);

        assertThat(issued.toString())
                .contains(issued.tokenId().toString())
                .doesNotContain(issued.token());
    }

    private static UUID id(JsonNode issued) {
        return UUID.fromString(issued.get("tokenId").asText());
    }

    private Timestamp revokedAt(JsonNode issued) {
        return jdbc.queryForObject(
                "SELECT revoked_at FROM project_access_tokens"
                        + " WHERE id = ?",
                Timestamp.class,
                id(issued)
        );
    }

    private long projectRows(String project) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM projects WHERE name = ?",
                Long.class,
                project
        );
    }
}
