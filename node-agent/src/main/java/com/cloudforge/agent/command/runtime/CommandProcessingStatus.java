package com.cloudforge.agent.command.runtime;

/**
 * Describes the outcome of one completed command
 * polling and processing cycle.
 */
public enum CommandProcessingStatus {

    /**
     * No eligible command was allocated.
     */
    IDLE,

    /**
     * A successful execution result was acknowledged
     * by the Control Plane.
     */
    SUCCEEDED,

    /**
     * A definitive failed execution result was
     * acknowledged by the Control Plane.
     */
    FAILED
}