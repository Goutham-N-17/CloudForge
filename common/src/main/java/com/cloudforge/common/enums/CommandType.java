package com.cloudforge.common.enums;

public enum CommandType {

    NO_OP,

    /** Creates the container if needed and starts it. */
    WORKLOAD_START,

    WORKLOAD_STOP,

    WORKLOAD_RESTART;

    /** Returns whether commands of this type act on a workload. */
    public boolean targetsWorkload() {
        return this != NO_OP;
    }
}
