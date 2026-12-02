
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.cloudforge.controlplane.config.NodeProperties;

import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationResponse;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.exception.NodeRegistrationException;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.validation.Validator;

import org.hibernate.exception.ConstraintViolationException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class NodeRegistrationService {

    private static final String NODE_NAME_CONSTRAINT =
            "uq_nodes_node_name";

    private static final String UNIQUE_VIOLATION_SQL_STATE =
            "23505";


    private final NodeRepository nodeRepository;

    private final EnrollmentTokenService enrollmentTokenService;

    private final NodeCredentialService nodeCredentialService;

    private final NodeProperties nodeProperties;

    private final Validator validator;

    private final Clock clock;


    public NodeRegistrationService(

            NodeRepository nodeRepository,

            EnrollmentTokenService enrollmentTokenService,

            NodeCredentialService nodeCredentialService,

            NodeProperties nodeProperties,

            Validator validator,

            Clock clock

    ) {

        this.nodeRepository = nodeRepository;

        this.enrollmentTokenService = enrollmentTokenService;

        this.nodeCredentialService = nodeCredentialService;

        this.nodeProperties = nodeProperties;

        this.validator = validator;

        this.clock = clock;
    }


    @Transactional
    public NodeRegistrationResponse register(
            NodeRegistrationRequest request
    ) {

        // 1. Validate incoming registration metadata.

        validateRequest(request);


        // 2. Lock and validate the single-use enrollment token.

        EnrollmentToken enrollmentToken =
                enrollmentTokenService.lockUsableToken(
                        request.enrollmentToken()
                );


        // 3. Normalize the node name.

        String normalizedNodeName =
                request.nodeName().strip();


        // 4. Perform a preliminary uniqueness check.

        if (nodeRepository.existsByNodeName(
                normalizedNodeName
        )) {

            throw new NodeRegistrationException(
                    NodeRegistrationException.Reason
                            .NODE_NAME_CONFLICT
            );
        }


        // 5. Capture server-controlled registration time.

        Instant now = clock.instant()
                .truncatedTo(ChronoUnit.MICROS);


        // 6. Construct and persist the node.

        Node node = createNode(
                request,
                normalizedNodeName,
                now
        );

        Node persistedNode = persistNode(node);


        // 7. Consume the locked enrollment token.

        enrollmentTokenService.consumeLockedToken(
                enrollmentToken,
                persistedNode
        );


        // 8. Issue the initial node credential.

        IssuedNodeCredential issuedCredential =
                nodeCredentialService.issueInitialCredential(
                        persistedNode
                );


        // 9. Construct the successful registration response.

        return new NodeRegistrationResponse(

                persistedNode.getId(),

                persistedNode.getNodeName(),

                persistedNode.getStatus(),

                persistedNode.getRegistrationEpoch(),

                issuedCredential.rawCredential(),

                nodeProperties.heartbeatIntervalSeconds(),

                persistedNode.getCreatedAt()
        );
    }


    private void validateRequest(
            NodeRegistrationRequest request
    ) {

        if (request == null
                || !validator.validate(request).isEmpty()) {

            throw new NodeRegistrationException(
                    NodeRegistrationException.Reason
                            .INVALID_REQUEST
            );
        }
    }


    private Node createNode(

            NodeRegistrationRequest request,

            String normalizedNodeName,

            Instant now

    ) {

        try {

            return new Node(

                    normalizedNodeName,

                    request.hostname(),

                    request.platform(),

                    request.architecture(),

                    request.osVersion(),

                    request.agentVersion(),

                    request.cpuCapacityMillicores(),

                    request.memoryCapacityMib(),

                    request.diskCapacityMib(),

                    now
            );

        } catch (IllegalArgumentException exception) {

            throw new NodeRegistrationException(
                    NodeRegistrationException.Reason
                            .INVALID_REQUEST
            );
        }
    }


    private Node persistNode(Node node) {

        try {

            return nodeRepository.saveAndFlush(node);

        } catch (DataIntegrityViolationException exception) {

            if (isNodeNameConflict(exception)) {

                throw new NodeRegistrationException(
                        NodeRegistrationException.Reason
                                .NODE_NAME_CONFLICT
                );
            }

            // Unexpected persistence failures must propagate.

            throw exception;
        }
    }


    private boolean isNodeNameConflict(
            Throwable exception
    ) {

        Throwable current = exception;

        while (current != null) {

            if (current instanceof
                    ConstraintViolationException violation) {

                return UNIQUE_VIOLATION_SQL_STATE.equals(
                            violation.getSQLState()
                        )

                        && NODE_NAME_CONSTRAINT.equals(
                            violation.getConstraintName()
                        );
            }

            Throwable next = current.getCause();

            if (next == current) {
                break;
            }

            current = next;
        }

        return false;
    }
}
