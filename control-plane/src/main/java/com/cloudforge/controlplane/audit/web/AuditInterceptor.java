package com.cloudforge.controlplane.audit.web;

import com.cloudforge.controlplane.audit.domain.AuditActorType;
import com.cloudforge.controlplane.audit.domain.AuditEvent;
import com.cloudforge.controlplane.audit.domain.AuditOutcome;
import com.cloudforge.controlplane.audit.service.AuditService;
import com.cloudforge.controlplane.deployment.entity.ResourceName;
import com.cloudforge.controlplane.logging.RequestIdFilter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Records an audit event after every request to a method marked
 * {@link Audited}, once the answer is known.
 *
 * It runs before the authentication, so a refused request is
 * recorded too. A request without an accepted token, or for a
 * malformed project name, has no actor or project to record: it is
 * logged and not stored, so anonymous callers cannot fill the
 * table.
 */
@Component
public class AuditInterceptor implements HandlerInterceptor {

    private static final Logger AUDIT =
            LoggerFactory.getLogger("cloudforge.audit");

    private static final Pattern ERROR_CODE =
            Pattern.compile("[A-Z][A-Z0-9_]{0,63}");

    private final AuditService audit;

    private final Clock clock;

    public AuditInterceptor(AuditService audit, Clock clock) {
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception exception
    ) {
        if (!(handler instanceof HandlerMethod method)) {
            return;
        }

        Audited audited = method.getMethodAnnotation(Audited.class);

        if (audited == null) {
            return;
        }

        int status = response.getStatus();

        if (exception != null && status < 400) {
            status = 500;
        }

        String project = variable(request, "project");

        if (!(request.getAttribute(AuditContext.ACTOR_TYPE)
                instanceof AuditActorType actorType)
                || !ResourceName.isValid(project)) {
            AUDIT.warn(
                    "action={} outcome=NOT_RECORDED status={}"
                            + " actor={} project={}",
                    audited.value(),
                    status,
                    request.getAttribute(AuditContext.ACTOR_TYPE) == null
                            ? "none"
                            : "accepted",
                    ResourceName.isValid(project) ? project : "invalid"
            );
            return;
        }

        AuditOutcome outcome = status < 400
                ? AuditOutcome.SUCCEEDED
                : status == 403 ? AuditOutcome.DENIED : AuditOutcome.FAILED;

        audit.record(new AuditEvent(
                UUID.randomUUID(),
                clock.instant().truncatedTo(ChronoUnit.MICROS),
                requestId(request),
                actorType,
                actorType == AuditActorType.PROJECT_TOKEN
                        ? (UUID) request.getAttribute(AuditContext.ACTOR_ID)
                        : null,
                project,
                audited.value(),
                resource(request),
                outcome,
                outcome == AuditOutcome.SUCCEEDED
                        ? null
                        : reason(request, status)
        ));
    }

    private static String requestId(HttpServletRequest request) {
        String id = RequestIdFilter.current(request);
        return RequestIdFilter.isValid(id) ? id : UUID.randomUUID().toString();
    }

    /** The created resource, or the one the path names. */
    private static UUID resource(HttpServletRequest request) {

        if (request.getAttribute(AuditContext.RESOURCE_ID) instanceof UUID id) {
            return id;
        }

        for (String name : new String[] {"databaseId", "tokenId"}) {
            String value = variable(request, name);
            if (value != null) {
                try {
                    return UUID.fromString(value);
                } catch (IllegalArgumentException malformed) {
                    return null;
                }
            }
        }

        return null;
    }

    private static String reason(HttpServletRequest request, int status) {
        return request.getAttribute(AuditContext.ERROR_CODE) instanceof String code
                && ERROR_CODE.matcher(code).matches()
                ? code
                : "HTTP_" + status;
    }

    private static String variable(HttpServletRequest request, String name) {
        return request.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE
        ) instanceof Map<?, ?> variables
                && variables.get(name) instanceof String value
                ? value
                : null;
    }
}
