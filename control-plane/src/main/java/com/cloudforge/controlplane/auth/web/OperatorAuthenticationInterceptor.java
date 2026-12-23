package com.cloudforge.controlplane.auth.web;

import com.cloudforge.controlplane.audit.web.AuditContext;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.OperatorAuthenticationException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Requires the operator token before a request body is read.
 *
 * Node credentials do not grant access, and the operator token
 * does not authenticate a node.
 */
@Component
public class OperatorAuthenticationInterceptor
        implements HandlerInterceptor {

    private final BearerCredentialExtractor credentialExtractor;

    private final OperatorTokenVerifier operatorToken;

    public OperatorAuthenticationInterceptor(
            BearerCredentialExtractor credentialExtractor,
            OperatorTokenVerifier operatorToken
    ) {
        this.credentialExtractor = credentialExtractor;
        this.operatorToken = operatorToken;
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
            throw new OperatorAuthenticationException();
        }

        if (!operatorToken.matches(token)) {
            throw new OperatorAuthenticationException();
        }

        AuditContext.operator(request);
        return true;
    }
}
