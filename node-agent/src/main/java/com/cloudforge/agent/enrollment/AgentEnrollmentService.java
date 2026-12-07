package com.cloudforge.agent.enrollment;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentRegistrationRequest;
import com.cloudforge.agent.dto.AgentRegistrationResponse;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.identity.AgentInstanceLock;
import com.cloudforge.agent.identity.CredentialStore;
import com.cloudforge.agent.identity.EnrollmentAttemptStore;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

public final class AgentEnrollmentService {

    @FunctionalInterface
    public interface RegistrationClient {

        AgentRegistrationResponse register(
                AgentRegistrationRequest request
        ) throws IOException, InterruptedException;
    }

    @FunctionalInterface
    public interface RegistrationRequestFactory {

        AgentRegistrationRequest create(
                String enrollmentToken,
                String nodeName
        ) throws IOException;
    }

    private final AgentConfig config;

    private final AgentInstanceLock instanceLock;

    private final CredentialStore credentials;

    private final EnrollmentAttemptStore attempts;

    private final RegistrationClient registrationClient;

    private final RegistrationRequestFactory requestFactory;

    private final Supplier<Optional<EnrollmentInput>> enrollmentInput;

    public AgentEnrollmentService(
            AgentConfig config,
            AgentInstanceLock instanceLock,
            RegistrationClient registrationClient,
            RegistrationRequestFactory requestFactory,
            Supplier<Optional<EnrollmentInput>> enrollmentInput
    ) {

        this.config = Objects.requireNonNull(config);

        this.instanceLock =
                Objects.requireNonNull(instanceLock);

        this.registrationClient =
                Objects.requireNonNull(registrationClient);

        this.requestFactory =
                Objects.requireNonNull(requestFactory);

        this.enrollmentInput =
                Objects.requireNonNull(enrollmentInput);

        if (!config.agentHome().equals(
                instanceLock.directory()
        )) {

            throw new IllegalArgumentException(
                    "Agent configuration and lock directory mismatch"
            );
        }

        this.credentials =
                new CredentialStore(instanceLock);

        this.attempts =
                new EnrollmentAttemptStore(instanceLock);
    }

    public AgentIdentity initialize()
            throws IOException, InterruptedException {

        synchronized (instanceLock) {

            instanceLock.requireHeld();

            Optional<AgentIdentity> existing =
                    credentials.load();

            Optional<EnrollmentAttemptStore.Attempt> pending =
                    attempts.load();

            if (existing.isPresent()) {

                return recoverExistingIdentity(
                        existing.orElseThrow(),
                        pending
                );
            }

            if (pending.isPresent()) {

                throw new IOException(
                        "Unresolved enrollment attempt; "
                                + "operator recovery required"
                );
            }

            return enrollNewAgent();
        }
    }

    private AgentIdentity recoverExistingIdentity(
            AgentIdentity identity,
            Optional<EnrollmentAttemptStore.Attempt> pending
    ) throws IOException {

        validateConfiguredIdentity(identity);

        if (pending.isPresent()) {

            var attempt = pending.orElseThrow();

            if (!attempt.matches(identity)) {

                throw new IOException(
                        "Pending enrollment and identity mismatch"
                );
            }

            attempts.clearAfterIdentity(attempt);
        }

        return identity;
    }

    private AgentIdentity enrollNewAgent()
            throws IOException, InterruptedException {

        String nodeName = config.nodeName();

        if (nodeName == null) {

            throw new IOException(
                    "Node name is required for first enrollment"
            );
        }

        EnrollmentInput input;

        AgentRegistrationRequest request;

        try {

            input = enrollmentInput.get().orElseThrow(
                    () -> new IOException(
                            "Enrollment token is required"
                    )
            );

            request = requestFactory.create(
                    input.enrollmentToken(),
                    nodeName
            );

            if (request == null
                    || !nodeName.equals(request.nodeName())
                    || !input.enrollmentToken().equals(
                            request.enrollmentToken()
                    )) {

                throw new IOException(
                        "Invalid registration request"
                );
            }

        } catch (IOException | RuntimeException exception) {

            throw new IOException(
                    "Unable to prepare Agent enrollment"
            );
        }

        var attempt =
                EnrollmentAttemptStore.Attempt.create(
                        config.controlPlaneUrl(),
                        nodeName
                );

        // Durable marker must exist before network submission.

        attempts.createNew(attempt);

        AgentRegistrationResponse response;

        try {

            response = registrationClient.register(request);

        } catch (RegistrationException exception) {

            // Structured, sanitized production client failure.
            // Preserve the pending marker.

            throw exception;

        } catch (IOException | RuntimeException exception) {

            throw new IOException(
                    "Agent registration could not be completed"
            );
        }

        AgentIdentity identity;

        try {

            identity = AgentIdentity.fromRegistration(
                    config.controlPlaneUrl(),
                    response
            );

            validateConfiguredIdentity(identity);

        } catch (IOException | RuntimeException exception) {

            throw new IOException(
                    "Invalid enrolled Agent identity"
            );
        }

        // If persistence fails, the marker remains available
        // for conservative recovery.

        credentials.saveNew(identity);

        attempts.clearAfterIdentity(attempt);

        return identity;
    }

    private void validateConfiguredIdentity(
            AgentIdentity identity
    ) throws IOException {

        if (!identity.matchesControlPlane(
                config.controlPlaneUrl()
        )) {

            throw new IOException(
                    "Stored identity belongs to a different Control Plane"
            );
        }

        if (!identity.matchesNodeName(
                config.nodeName()
        )) {

            throw new IOException(
                    "Stored identity belongs to a different node name"
            );
        }
    }
}