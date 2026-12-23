package com.cloudforge.controlplane.audit.domain;

/**
 * Requests that leave an audit event: they grant access, take it
 * away, or create or remove data.
 */
public enum AuditAction {

    PROJECT_TOKEN_ISSUE,

    PROJECT_TOKEN_REVOKE,

    DATABASE_CREATE,

    DATABASE_DELETE,

    DATABASE_CREDENTIALS_ISSUE
}
