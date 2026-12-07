package com.cloudforge.agent.enrollment;

/**
 * Represents what the Agent can safely determine
 * about a failed registration attempt.
 *
 * These outcomes describe the current attempt,
 * not the complete registration history of a node.
 */
public enum RegistrationOutcome {

    /**
     * Registration failed locally before the HTTP
     * request was submitted.
     */
    NOT_SUBMITTED,

    /**
     * The expected Control Plane registration
     * endpoint explicitly rejected the request.
     */
    REJECTED,

    /**
     * The Agent cannot determine whether the
     * registration operation committed.
     */
    UNKNOWN
}