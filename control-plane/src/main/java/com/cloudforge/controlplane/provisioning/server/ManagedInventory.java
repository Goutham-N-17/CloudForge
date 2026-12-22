package com.cloudforge.controlplane.provisioning.server;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Roles and databases on the managed server whose names have the
 * generated form, with their comments.
 *
 * @param roles     role name to comment, which may be null
 * @param databases database name to comment, which may be null
 */
public record ManagedInventory(
        Map<String, String> roles,
        Map<String, String> databases
) {

    public ManagedInventory {
        // Comments may be null, which Map.copyOf does not accept.
        roles = Collections.unmodifiableMap(new HashMap<>(roles));
        databases = Collections.unmodifiableMap(new HashMap<>(databases));
    }
}
