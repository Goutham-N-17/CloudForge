package com.cloudforge.gateway.health;

import com.cloudforge.gateway.backend.Backend;

/**
 * Checks once whether a backend answers.
 */
@FunctionalInterface
public interface HealthProbe {

    /**
     * Probes the backend. The call must end within the probe timeout
     * and must not throw.
     *
     * @return whether the probe succeeded
     */
    boolean check(Backend backend);
}
