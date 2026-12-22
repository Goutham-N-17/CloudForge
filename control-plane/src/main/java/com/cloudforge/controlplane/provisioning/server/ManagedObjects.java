package com.cloudforge.controlplane.provisioning.server;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Names of the objects of one managed database on its server.
 *
 * Only generated names are accepted, so they need no escaping and
 * can never name an object that CloudForge did not create.
 */
public record ManagedObjects(
        UUID id,
        String databaseName,
        String roleName
) {

    private static final Pattern DATABASE =
            Pattern.compile("cfdb_[0-9a-f]{32}");

    private static final Pattern ROLE =
            Pattern.compile("cfrole_[0-9a-f]{32}");

    public ManagedObjects {
        Objects.requireNonNull(id, "id");

        String suffix = id.toString().replace("-", "");

        if (databaseName == null
                || roleName == null
                || !DATABASE.matcher(databaseName).matches()
                || !ROLE.matcher(roleName).matches()
                || !databaseName.endsWith(suffix)
                || !roleName.endsWith(suffix)) {
            throw new IllegalArgumentException(
                    "The names do not belong to the managed database"
            );
        }
    }

    /**
     * Comment that marks the objects on the server as created for
     * this managed database.
     */
    String marker() {
        return "cloudforge:managed-database:" + id;
    }

    String quotedDatabase() {
        return '"' + databaseName + '"';
    }

    String quotedRole() {
        return '"' + roleName + '"';
    }

    /** Key of the lock that serializes work on these objects. */
    long lockKey() {
        return id.getMostSignificantBits()
                ^ id.getLeastSignificantBits();
    }
}
