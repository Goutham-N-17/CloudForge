package com.cloudforge.gateway.limit;

import java.time.Duration;
import java.util.Objects;

/**
 * The answer of a bucket to one request.
 *
 * @param allowed    whether the request may pass
 * @param retryAfter time until the request would pass, zero when allowed
 */
public record RateDecision(boolean allowed, Duration retryAfter) {

    public static final RateDecision ALLOWED = new RateDecision(true, Duration.ZERO);

    public RateDecision {

        Objects.requireNonNull(retryAfter, "Retry delay is required");

        if (allowed != retryAfter.isZero()) {
            throw new IllegalArgumentException("Only a refused request has a retry delay");
        }
    }

    public static RateDecision refused(Duration retryAfter) {
        return new RateDecision(false, retryAfter);
    }

    /** The delay in whole seconds for a Retry-After header, rounded up. */
    public long retryAfterSeconds() {

        long seconds = retryAfter.getSeconds();

        return retryAfter.getNano() == 0 ? seconds : seconds + 1;
    }
}
