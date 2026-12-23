package com.cloudforge.controlplane.audit.exception;

/**
 * A query of the audit events breaks a rule. The message names the
 * rule, never the rejected value.
 */
public class InvalidAuditQueryException extends RuntimeException {

    public InvalidAuditQueryException(String rule) {
        super(rule);
    }
}
