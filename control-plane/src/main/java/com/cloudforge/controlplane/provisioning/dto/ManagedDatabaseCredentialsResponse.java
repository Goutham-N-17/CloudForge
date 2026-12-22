package com.cloudforge.controlplane.provisioning.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Login of a managed database, returned once.
 *
 * The password is not stored anywhere. A client that loses this
 * answer asks again, which sets a new password and ends the
 * sessions of the old one.
 *
 * @param host address of the managed server
 * @param database name of the database on the managed server
 * @param username role of the database
 * @param issuedAt time the password was set
 */
public record ManagedDatabaseCredentialsResponse(
        UUID databaseId,
        String host,
        int port,
        String database,
        String username,
        String password,
        Instant issuedAt
) {

    /** Leaves the password out of logs and exception messages. */
    @Override
    public String toString() {
        return "ManagedDatabaseCredentialsResponse[databaseId="
                + databaseId
                + ", host=" + host
                + ", port=" + port
                + ", database=" + database
                + ", username=" + username
                + ", password=[REDACTED]"
                + ", issuedAt=" + issuedAt
                + "]";
    }
}
