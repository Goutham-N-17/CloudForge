package com.cloudforge.controlplane.audit.domain;

/**
 * Who made an audited request. A caller without a valid token is
 * not an actor: its attempt is logged, not stored.
 */
public enum AuditActorType {

    OPERATOR,

    PROJECT_TOKEN
}
