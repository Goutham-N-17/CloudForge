package com.cloudforge.common.enums;

public enum CommandStatus {

    PENDING,

    CLAIMED,

    SUCCEEDED,

    FAILED,

    RECONCILING,

    CANCELLED,

    EXPIRED;

    public boolean isTerminal() {

        return switch (this) {

            case SUCCEEDED,
                 FAILED,
                 CANCELLED,
                 EXPIRED -> true;

            case PENDING,
                 CLAIMED,
                 RECONCILING -> false;
        };
    }

    public boolean isActive() {

        return !isTerminal();
    }
}