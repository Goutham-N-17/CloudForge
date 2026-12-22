package com.cloudforge.controlplane.provisioning.domain;

/**
 * Lifecycle of the storage that a managed database reserved.
 *
 * The capacity counts against its pool until the allocation is
 * RELEASED, which happens only when the database is DELETED.
 */
public enum StorageAllocationStatus {

    /** Reserved when the database was requested. */
    RESERVED,

    /** The database became ready and uses the storage. */
    ATTACHED,

    /** The database was deleted; the capacity is free again. */
    RELEASED
}
