package com.cloudforge.agent.heartbeat;

import java.io.IOException;
import java.io.Serial;
import java.util.Objects;
import java.util.OptionalInt;

public final class HeartbeatException extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final HeartbeatFailureReason reason;

    private final Integer httpStatus;

    public HeartbeatException(
            HeartbeatFailureReason reason
    ) {

        this(reason, null);
    }

    public HeartbeatException(
            HeartbeatFailureReason reason,
            Integer httpStatus
    ) {

        super(
                "Heartbeat failed: "
                        + Objects.requireNonNull(reason).name()
        );

        if (httpStatus != null
                && (httpStatus < 100 || httpStatus > 599)) {

            throw new IllegalArgumentException(
                    "Invalid HTTP status"
            );
        }

        this.reason = reason;
        this.httpStatus = httpStatus;
    }

    public HeartbeatFailureReason reason() {

        return reason;
    }

    public boolean isRetryable() {

        return reason.isRetryable();
    }

    public OptionalInt httpStatus() {

        return httpStatus == null
                ? OptionalInt.empty()
                : OptionalInt.of(httpStatus);
    }
}