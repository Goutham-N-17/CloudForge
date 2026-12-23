package com.cloudforge.controlplane.audit.web;

import com.cloudforge.controlplane.audit.domain.AuditActorType;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Objects;
import java.util.UUID;

/**
 * What the authentication, the controller and the error handler
 * learn about a request, kept for its audit event.
 */
public final class AuditContext {

    private static final String PREFIX = AuditContext.class.getName();

    static final String ACTOR_TYPE = PREFIX + ".actorType";

    static final String ACTOR_ID = PREFIX + ".actorId";

    static final String RESOURCE_ID = PREFIX + ".resourceId";

    static final String ERROR_CODE = PREFIX + ".errorCode";

    private AuditContext() {
    }

    /** The operator token was accepted. */
    public static void operator(HttpServletRequest request) {
        request.setAttribute(ACTOR_TYPE, AuditActorType.OPERATOR);
        request.removeAttribute(ACTOR_ID);
    }

    /** An active project token was accepted as a credential. */
    public static void projectToken(
            HttpServletRequest request,
            UUID tokenId
    ) {
        request.setAttribute(ACTOR_TYPE, AuditActorType.PROJECT_TOKEN);
        request.setAttribute(
                ACTOR_ID,
                Objects.requireNonNull(tokenId, "tokenId")
        );
    }

    /** The resource that a request created. */
    public static void resource(HttpServletRequest request, UUID id) {
        request.setAttribute(RESOURCE_ID, Objects.requireNonNull(id, "id"));
    }

    /** The error code of the answer. */
    public static void errorCode(HttpServletRequest request, String code) {
        if (request != null && code != null) {
            request.setAttribute(ERROR_CODE, code);
        }
    }
}
