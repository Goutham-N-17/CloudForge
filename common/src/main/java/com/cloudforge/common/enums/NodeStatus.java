package com.cloudforge.common.enums;

public enum NodeStatus {

    REGISTERING,
    READY,
    SUSPECT,
    UNREACHABLE,
    DRAINING,
    DISABLED,
    REMOVED;

    public boolean isSchedulable() {
        return this == READY;
    }
}
