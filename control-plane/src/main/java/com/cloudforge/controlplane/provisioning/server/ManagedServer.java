package com.cloudforge.controlplane.provisioning.server;

/**
 * The PostgreSQL instance that holds the databases of projects.
 *
 * Every operation can be repeated after any failure and then
 * continues from what exists. Must not be called in a transaction
 * of the platform database.
 */
public interface ManagedServer {

    /**
     * Checks that the server can be reached, is not the server of
     * the platform database and is used with a restricted role.
     *
     * @throws ManagedServerException if any of it does not hold
     */
    void verify();

    /**
     * Creates the role and the database, or completes what an
     * earlier attempt left behind. The role cannot log in yet.
     *
     * @throws ManagedServerException if it did not finish
     */
    void provision(ManagedObjects objects);
}
