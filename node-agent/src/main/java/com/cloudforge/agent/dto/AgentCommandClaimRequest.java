package com.cloudforge.agent.dto;

/**
 * Authenticated command polling request.
 *
 * The registration epoch identifies the current
 * registration generation of the Node Agent.
 */
public record AgentCommandClaimRequest(

        long registrationEpoch

) {

    public AgentCommandClaimRequest {

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }
    }
}