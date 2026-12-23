package com.cloudforge.controlplane.auth.web;

import com.cloudforge.controlplane.audit.web.AuditContext;
import com.cloudforge.controlplane.auth.dto.ProjectTokenIdentity;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.ProjectAccessException;
import com.cloudforge.controlplane.auth.service.ProjectAccessTokenService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

/**
 * Requires the operator token, or a token of the project named in
 * the path, before a request body is read.
 */
@Component
public class ProjectAuthenticationInterceptor
        implements HandlerInterceptor {

    /** Name of the path variable in every protected path. */
    public static final String PROJECT_VARIABLE = "project";

    private final BearerCredentialExtractor credentialExtractor;

    private final OperatorTokenVerifier operatorToken;

    private final ProjectAccessTokenService projectTokens;

    public ProjectAuthenticationInterceptor(
            BearerCredentialExtractor credentialExtractor,
            OperatorTokenVerifier operatorToken,
            ProjectAccessTokenService projectTokens
    ) {
        this.credentialExtractor = credentialExtractor;
        this.operatorToken = operatorToken;
        this.projectTokens = projectTokens;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler
    ) {
        String token;

        try {
            token = credentialExtractor.extract(request);
        } catch (AuthenticationException exception) {
            throw new ProjectAccessException(
                    ProjectAccessException.Reason.AUTHENTICATION_FAILED
            );
        }

        if (operatorToken.matches(token)) {
            AuditContext.operator(request);
            return true;
        }

        ProjectTokenIdentity identity = projectTokens.authenticate(token);

        // Known before the project is compared, so a refusal of
        // another project's token is audited with its actor.
        AuditContext.projectToken(request, identity.tokenId());

        if (!identity.project().equals(project(request))) {
            throw new ProjectAccessException(
                    ProjectAccessException.Reason.ACCESS_DENIED
            );
        }

        return true;
    }

    /** Returns null without the variable, which matches no project. */
    private static String project(HttpServletRequest request) {

        Object variables = request.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE
        );

        return variables instanceof Map<?, ?> map
                && map.get(PROJECT_VARIABLE) instanceof String name
                ? name
                : null;
    }
}
