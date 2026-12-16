package com.cloudforge.gateway.health;

/**
 * What the gateway has seen of a backend. It is separate from the
 * state of the workload that the Control Plane reports.
 */
public enum HealthState {

    /** Discovered, but no probe has succeeded or failed often enough yet. */
    UNKNOWN,

    /** Answering probes; the backend may receive requests. */
    HEALTHY,

    /** Failed enough consecutive probes; the backend receives no requests. */
    UNHEALTHY
}
