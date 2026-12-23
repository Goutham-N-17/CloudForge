package com.cloudforge.controlplane.audit.domain;

/**
 * How an audited request ended.
 */
public enum AuditOutcome {

    /** Answered with 2xx. */
    SUCCEEDED,

    /** Refused with 403 to an authenticated caller. */
    DENIED,

    /** Any other error answer of an authenticated caller. */
    FAILED
}
