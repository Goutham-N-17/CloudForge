package com.cloudforge.controlplane.provisioning.server;

import java.util.Map;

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

    /**
     * Sets a new password of the role and allows it to log in.
     * Sessions that logged in with an earlier password are ended.
     *
     * Only the SCRAM-SHA-256 verifier of the password reaches the
     * server, so a statement log cannot contain the password.
     *
     * @param password the new password; it is not kept
     * @throws ManagedServerException if the password was not set;
     *         the earlier password may then have stopped working
     */
    void issueCredentials(ManagedObjects objects, char[] password);

    /**
     * Ends the login and the sessions of the role, then drops the
     * database and the role, or completes what an earlier attempt
     * left behind. Objects that do not carry the marker of this
     * managed database are never changed.
     *
     * @throws ManagedServerException if it did not finish
     */
    void delete(ManagedObjects objects);

    /**
     * Lists the roles and databases with generated names, without
     * changing anything.
     *
     * @throws ManagedServerException if the server cannot be used
     */
    ManagedInventory inventory();

    /**
     * Measures the size in bytes of every database that carries the
     * marker of its own name and accepts connections, without
     * changing anything. A database that is being deleted no longer
     * accepts connections and is left out.
     *
     * @return sizes by database name
     * @throws ManagedServerException if the server cannot be used
     */
    Map<String, Long> databaseSizes();
}
