package com.cloudforge.agent.workload.docker;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Runs the Docker command-line client as a child process.
 *
 * The executable and the daemon address are fixed. The child
 * receives only the HOME and PATH environment variables, so
 * settings such as DOCKER_HOST cannot redirect it to another
 * daemon, and Agent configuration is not passed on.
 *
 * Both output streams are always drained. Otherwise a child
 * writing more than the pipe can hold would block forever.
 */
final class DockerCli implements DockerCommandRunner {

    static final int MAX_OUTPUT_BYTES = 64 * 1024;

    private static final String DEFAULT_EXECUTABLE =
            "/usr/bin/docker";

    private static final String DEFAULT_HOST =
            "unix:///var/run/docker.sock";

    private static final Set<String> INHERITED_ENVIRONMENT =
            Set.of("HOME", "PATH");

    private final String executable;

    private final String host;

    DockerCli() {
        this(DEFAULT_EXECUTABLE, DEFAULT_HOST);
    }

    DockerCli(String executable, String host) {
        this.executable = Objects.requireNonNull(executable);
        this.host = Objects.requireNonNull(host);
    }

    // ========================================================
    // A. Command execution
    // ========================================================

    @Override
    public DockerCommandResult run(
            List<String> arguments,
            Duration timeout
    ) throws InterruptedException {

        Objects.requireNonNull(
                arguments,
                "Docker arguments are required"
        );

        Deadline deadline = Deadline.after(timeout);

        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException(
                    "Docker command interrupted"
            );
        }

        Process process;

        try {
            process = startProcess(arguments);
        } catch (IOException exception) {
            return DockerCommandResult.notStarted();
        }

        try {
            return awaitResult(process, deadline);
        } finally {
            terminate(process);
        }
    }

    private Process startProcess(
            List<String> arguments
    ) throws IOException {

        List<String> command = new ArrayList<>();
        command.add(executable);
        command.add("--host");
        command.add(host);
        command.addAll(arguments);

        ProcessBuilder builder = new ProcessBuilder(command);

        builder.environment()
                .keySet()
                .retainAll(INHERITED_ENVIRONMENT);

        // Docker must never wait for terminal input.
        builder.redirectInput(new File("/dev/null"));

        return builder.start();
    }

    private static DockerCommandResult awaitResult(
            Process process,
            Deadline deadline
    ) throws InterruptedException {

        OutputCollector output = OutputCollector.start(
                process.getInputStream(),
                "cloudforge-docker-stdout"
        );

        OutputCollector errorOutput = OutputCollector.start(
                process.getErrorStream(),
                "cloudforge-docker-stderr"
        );

        boolean finished = process.waitFor(
                deadline.remaining().toNanos(),
                TimeUnit.NANOSECONDS
        );

        if (!finished
                || !output.awaitEnd(deadline)
                || !errorOutput.awaitEnd(deadline)) {
            return DockerCommandResult.timeout();
        }

        return DockerCommandResult.completed(
                process.exitValue(),
                output.text(),
                errorOutput.text(),
                output.truncated() || errorOutput.truncated()
        );
    }

    /**
     * Stops the client and everything it launched.
     *
     * This does not cancel work the Docker daemon has already
     * accepted, which is why a timeout is an uncertain result.
     */
    private static void terminate(Process process) {
        process.descendants()
                .forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    // ========================================================
    // B. Bounded output capture
    // ========================================================

    /**
     * Reads a stream to its end but keeps only the first
     * MAX_OUTPUT_BYTES bytes.
     */
    private static final class OutputCollector {

        private final ByteArrayOutputStream captured =
                new ByteArrayOutputStream();

        private boolean truncated;

        private Thread reader;

        static OutputCollector start(
                InputStream stream,
                String threadName
        ) {
            OutputCollector collector = new OutputCollector();

            collector.reader = new Thread(
                    () -> collector.drain(stream),
                    threadName
            );

            collector.reader.setDaemon(true);
            collector.reader.start();

            return collector;
        }

        private void drain(InputStream stream) {

            byte[] buffer = new byte[8 * 1024];

            try (stream) {

                int count;

                while ((count = stream.read(buffer)) >= 0) {

                    int accepted = Math.min(
                            count,
                            MAX_OUTPUT_BYTES - captured.size()
                    );

                    captured.write(buffer, 0, accepted);

                    if (accepted < count) {
                        truncated = true;
                    }
                }

            } catch (IOException exception) {
                // The stream closes early when the process is
                // terminated. Output read so far is incomplete.
                truncated = true;
            }
        }

        // The accessors below are safe only after awaitEnd has
        // returned true: joining a thread publishes its writes.

        boolean awaitEnd(Deadline deadline)
                throws InterruptedException {
            return reader.join(deadline.remaining());
        }

        String text() {
            return captured.toString(StandardCharsets.UTF_8);
        }

        boolean truncated() {
            return truncated;
        }
    }
}
