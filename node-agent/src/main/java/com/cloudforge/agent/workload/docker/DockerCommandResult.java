package com.cloudforge.agent.workload.docker;

import java.util.Objects;

/**
 * Describes how one Docker command ended.
 *
 * @param status whether the command ran to completion
 * @param exitCode process exit code, meaningful when COMPLETED
 * @param output captured standard output
 * @param errorOutput captured standard error
 * @param truncated whether captured output exceeded its limit
 */
record DockerCommandResult(
        Status status,
        int exitCode,
        String output,
        String errorOutput,
        boolean truncated
) {

    enum Status {

        /** The command ended on its own. */
        COMPLETED,

        /** The command was stopped when its time limit ended. */
        TIMED_OUT,

        /** The Docker executable could not be launched. */
        NOT_STARTED
    }

    DockerCommandResult {
        Objects.requireNonNull(status);
        Objects.requireNonNull(output);
        Objects.requireNonNull(errorOutput);
    }

    static DockerCommandResult completed(
            int exitCode,
            String output,
            String errorOutput,
            boolean truncated
    ) {
        return new DockerCommandResult(
                Status.COMPLETED,
                exitCode,
                output,
                errorOutput,
                truncated
        );
    }

    static DockerCommandResult timeout() {
        return new DockerCommandResult(
                Status.TIMED_OUT,
                -1,
                "",
                "",
                false
        );
    }

    static DockerCommandResult notStarted() {
        return new DockerCommandResult(
                Status.NOT_STARTED,
                -1,
                "",
                "",
                false
        );
    }

    boolean succeeded() {
        return status == Status.COMPLETED && exitCode == 0;
    }

    boolean timedOut() {
        return status == Status.TIMED_OUT;
    }

    /**
     * Omits captured output, which is untrusted text.
     */
    @Override
    public String toString() {
        return "DockerCommandResult["
                + "status=" + status
                + ", exitCode=" + exitCode
                + ", truncated=" + truncated
                + "]";
    }
}
