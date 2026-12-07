package com.cloudforge.agent.dto;

import com.cloudforge.agent.security.SecretFormatValidator;

/**
 * Outbound registration request sent by the Node Agent
 * to the Control Plane.
 *
 * The enrollment token is intentionally serialized
 * into the HTTP request body but must never appear
 * in ordinary diagnostic output.
 */
public record AgentRegistrationRequest(

        String enrollmentToken,

        String nodeName,

        String hostname,

        String platform,

        String architecture,

        String osVersion,

        String agentVersion,

        Integer cpuCapacityMillicores,

        Long memoryCapacityMib,

        Long diskCapacityMib

) {

    private static final int MAX_NODE_NAME_LENGTH = 128;

    private static final int MAX_HOSTNAME_LENGTH = 255;

    private static final int MAX_PLATFORM_LENGTH = 50;

    private static final int MAX_ARCHITECTURE_LENGTH = 50;

    private static final int MAX_OS_VERSION_LENGTH = 128;

    private static final int MAX_AGENT_VERSION_LENGTH = 50;

    // ==========================================
    // Canonical constructor
    // ==========================================

    public AgentRegistrationRequest {

        SecretFormatValidator.requireValid(
                enrollmentToken
        );

        validateRequiredText(
                nodeName,
                "Node name",
                MAX_NODE_NAME_LENGTH
        );

        nodeName = nodeName.strip();

        validateRequiredText(
                hostname,
                "Hostname",
                MAX_HOSTNAME_LENGTH
        );

        validateRequiredText(
                platform,
                "Platform",
                MAX_PLATFORM_LENGTH
        );

        validateRequiredText(
                architecture,
                "Architecture",
                MAX_ARCHITECTURE_LENGTH
        );

        validateOptionalText(
                osVersion,
                "OS version",
                MAX_OS_VERSION_LENGTH
        );

        validateRequiredText(
                agentVersion,
                "Agent version",
                MAX_AGENT_VERSION_LENGTH
        );

        validateRequiredPositive(
                cpuCapacityMillicores,
                "CPU capacity"
        );

        validateRequiredPositive(
                memoryCapacityMib,
                "Memory capacity"
        );

        validateOptionalPositive(
                diskCapacityMib,
                "Disk capacity"
        );
    }

    // ==========================================
    // Required metadata validation
    // ==========================================

    private static void validateRequiredText(

            String value,

            String fieldName,

            int maximumLength

    ) {

        if (value == null || value.isBlank()) {

            throw new IllegalArgumentException(
                    fieldName + " is required"
            );
        }

        validateOptionalText(
                value,
                fieldName,
                maximumLength
        );
    }

    // ==========================================
    // Optional metadata validation
    // ==========================================

    private static void validateOptionalText(

            String value,

            String fieldName,

            int maximumLength

    ) {

        if (value == null) {

            return;
        }

        if (value.length() > maximumLength
                || value.indexOf('\0') >= 0) {

            throw new IllegalArgumentException(
                    "Invalid " + fieldName
            );
        }
    }

    // ==========================================
    // Required capacity validation
    // ==========================================

    private static void validateRequiredPositive(

            Number value,

            String fieldName

    ) {

        if (value == null) {

            throw new IllegalArgumentException(
                    fieldName + " is required"
            );
        }

        validateOptionalPositive(
                value,
                fieldName
        );
    }

    // ==========================================
    // Optional capacity validation
    // ==========================================

    private static void validateOptionalPositive(

            Number value,

            String fieldName

    ) {

        if (value != null
                && value.longValue() <= 0) {

            throw new IllegalArgumentException(
                    fieldName + " must be positive"
            );
        }
    }

    // ==========================================
    // Safe diagnostic representation
    // ==========================================

    @Override
    public String toString() {

        return "AgentRegistrationRequest["
                + "enrollmentToken=REDACTED, "
                + "nodeMetadata=REDACTED"
                + "]";
    }
}