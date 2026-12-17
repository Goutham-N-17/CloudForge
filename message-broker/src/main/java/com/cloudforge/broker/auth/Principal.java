package com.cloudforge.broker.auth;

import com.cloudforge.broker.model.ResourceName;

import java.util.Objects;

/**
 * The authenticated caller of a broker API request.
 *
 * <p>The administrator creates and lists topics. A client publishes
 * to, reads and commits offsets for the topics it owns; its consumer
 * groups belong to it alone.
 */
public sealed interface Principal permits Principal.Admin, Principal.Client {

    /** The administrator. */
    Admin ADMIN = new Admin();

    /** The administrator of the broker. */
    record Admin() implements Principal {
    }

    /** A client with its configured identifier. */
    record Client(ResourceName id) implements Principal {

        public Client {
            Objects.requireNonNull(id, "Client identifier is required");
        }
    }
}
