package com.cloudforge.common.enums;

public enum CommandAttemptStatus {

    CLAIMED,

    SUCCEEDED,

    FAILED,

    LEASE_EXPIRED,

    CANCELLED;

    public boolean isTerminal() {

        return switch (this) {

            case SUCCEEDED,
                 FAILED,
                 LEASE_EXPIRED,
                 CANCELLED -> true;

            case CLAIMED -> false;
        };
    }

    public boolean isActive() {

        return !isTerminal();
    }
}