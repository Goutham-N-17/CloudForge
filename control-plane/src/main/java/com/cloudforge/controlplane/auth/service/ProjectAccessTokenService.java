package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.IssuedProjectToken;
import com.cloudforge.controlplane.auth.dto.ProjectTokenIdentity;
import com.cloudforge.controlplane.auth.dto.ProjectTokenListResponse;
import com.cloudforge.controlplane.auth.entity.ProjectAccessToken;
import com.cloudforge.controlplane.auth.exception.ProjectAccessException;
import com.cloudforge.controlplane.auth.exception.ProjectAccessException.Reason;
import com.cloudforge.controlplane.auth.repository.ProjectAccessTokenRepository;
import com.cloudforge.controlplane.deployment.entity.Project;
import com.cloudforge.controlplane.deployment.entity.ResourceName;
import com.cloudforge.controlplane.deployment.repository.ProjectRepository;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Issues, checks and revokes tokens that act for one project.
 */
@Service
public class ProjectAccessTokenService {

    public static final int MAX_LIFETIME_DAYS = 365;

    public static final int MAX_ACTIVE_TOKENS = 10;

    private final ProjectRepository projects;

    private final ProjectAccessTokenRepository tokens;

    private final SecretGenerator secretGenerator;

    private final SecretHasher secretHasher;

    private final Clock clock;

    public ProjectAccessTokenService(
            ProjectRepository projects,
            ProjectAccessTokenRepository tokens,
            SecretGenerator secretGenerator,
            SecretHasher secretHasher,
            Clock clock
    ) {
        this.projects = projects;
        this.tokens = tokens;
        this.secretGenerator = secretGenerator;
        this.secretHasher = secretHasher;
        this.clock = clock;
    }

    /**
     * Issues a token and creates the project if it is new, as a
     * deployment does.
     *
     * The raw token exists only in the returned value. If the
     * answer is lost, the operator issues another token and
     * revokes this one.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IssuedProjectToken issue(
            String projectName,
            Integer lifetimeDays
    ) {
        requireValidName(projectName);

        if (lifetimeDays == null
                || lifetimeDays < 1
                || lifetimeDays > MAX_LIFETIME_DAYS) {
            throw rejected(Reason.INVALID_TOKEN_LIFETIME);
        }

        projects.insertIfAbsent(UUID.randomUUID(), projectName, now());

        // Orders competing requests, so the limit holds.
        Project project = projects
                .findByNameForNoKeyUpdate(projectName)
                .orElseThrow();

        Instant now = now();

        if (tokens.findActive(project.getId(), now).size()
                >= MAX_ACTIVE_TOKENS) {
            throw rejected(Reason.TOKEN_LIMIT_REACHED);
        }

        String rawToken = secretGenerator.generateSecret();

        ProjectAccessToken token = tokens.saveAndFlush(
                new ProjectAccessToken(
                        project,
                        secretHasher.hash(rawToken),
                        now,
                        now.plus(Duration.ofDays(lifetimeDays))
                )
        );

        return new IssuedProjectToken(
                token.getId(),
                projectName,
                rawToken,
                token.getCreatedAt(),
                token.getExpiresAt()
        );
    }

    @Transactional(readOnly = true)
    public ProjectTokenListResponse list(String projectName) {

        Project project = projects.findByName(projectName)
                .orElseThrow(() -> rejected(Reason.RESOURCE_NOT_FOUND));

        return new ProjectTokenListResponse(
                projectName,
                tokens.findActive(project.getId(), now())
                        .stream()
                        .map(token -> new ProjectTokenListResponse.Token(
                                token.getId(),
                                token.getCreatedAt(),
                                token.getExpiresAt()
                        ))
                        .toList()
        );
    }

    /**
     * Revokes a token at once. Repeating it changes nothing.
     */
    @Transactional
    public void revoke(String projectName, UUID tokenId) {
        tokens.findByIdAndProject_Name(tokenId, projectName)
                .orElseThrow(() -> rejected(Reason.RESOURCE_NOT_FOUND))
                .revoke(now());
    }

    /**
     * Requires an active token of exactly this project.
     *
     * @param rawToken token in the format of the credential extractor
     */
    @Transactional(readOnly = true)
    public void requireAccess(String rawToken, String projectName) {

        if (!authenticate(rawToken).project().equals(projectName)) {
            throw rejected(Reason.ACCESS_DENIED);
        }
    }

    /**
     * Returns the active token with this value, whatever project
     * it belongs to.
     *
     * @param rawToken token in the format of the credential extractor
     */
    @Transactional(readOnly = true)
    public ProjectTokenIdentity authenticate(String rawToken) {

        ProjectAccessToken token = tokens
                .findByTokenHash(secretHasher.hash(rawToken))
                .filter(found -> found.isActive(now()))
                .orElseThrow(() -> rejected(
                        Reason.AUTHENTICATION_FAILED
                ));

        return new ProjectTokenIdentity(
                token.getId(),
                token.getProject().getName()
        );
    }

    private static void requireValidName(String projectName) {
        if (!ResourceName.isValid(projectName)) {
            throw rejected(Reason.INVALID_PROJECT_NAME);
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static ProjectAccessException rejected(Reason reason) {
        return new ProjectAccessException(reason);
    }
}
