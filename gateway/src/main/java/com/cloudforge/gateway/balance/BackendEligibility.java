package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;

/**
 * Tells whether a backend of the route table may receive new requests.
 */
@FunctionalInterface
public interface BackendEligibility {

    /** Every backend of the route table may receive requests. */
    BackendEligibility ALL = backend -> true;

    boolean isEligible(Backend backend);
}
