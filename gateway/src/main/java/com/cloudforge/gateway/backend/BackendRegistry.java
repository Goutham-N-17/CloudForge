package com.cloudforge.gateway.backend;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The current route table of the gateway.
 *
 * <p>A new table replaces the old one as a whole. A table that is
 * older than the current one is refused, so a delayed answer of the
 * Control Plane cannot bring back a backend that a newer answer had
 * removed.
 */
public final class BackendRegistry {

    private final AtomicReference<RouteTable> current = new AtomicReference<>(RouteTable.EMPTY);

    public RouteTable current() {
        return current.get();
    }

    /**
     * Installs the table unless the current table is newer.
     *
     * @return whether the table was installed
     */
    public boolean replace(RouteTable table) {

        Objects.requireNonNull(table, "Route table is required");

        while (true) {
            RouteTable existing = current.get();
            if (table.generatedAt().isBefore(existing.generatedAt())) {
                return false;
            }
            if (current.compareAndSet(existing, table)) {
                return true;
            }
        }
    }
}
