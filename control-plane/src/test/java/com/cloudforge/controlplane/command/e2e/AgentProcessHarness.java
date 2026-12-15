package com.cloudforge.controlplane.command.e2e;

import java.io.IOException;
import java.io.UncheckedIOException;

import java.net.URI;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import java.time.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import java.util.concurrent.TimeUnit;

import java.util.function.BooleanSupplier;

/**
 * Manages an isolated, real Node Agent subprocess
 * for end-to-end integration testing.
 *
 * Never uses the operator's existing Agent home.
 *
 * Child output is redirected to a private test file
 * to prevent subprocess output-pipe deadlocks.
 */
final class AgentProcessHarness
                implements AutoCloseable {

        // ========================================================
        // A. Runtime configuration
        // ========================================================

        private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(45);

        private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(25);

        private static final Duration FORCE_STOP_TIMEOUT = Duration.ofSeconds(10);

        private static final Duration POLL_INTERVAL = Duration.ofMillis(100);

        // ========================================================
        // B. Isolated process state
        // ========================================================

        private final Path agentJar;

        private final Path workspace;

        private final Path agentHome;

        private final Path outputFile;

        private final URI controlPlaneUrl;

        private final String nodeName;

        private Process process;

        private boolean started;

        private boolean restartCreated;
        // ========================================================
        // C. Constructor
        // ========================================================

        AgentProcessHarness(

                        Path agentJar,

                        Path temporaryDirectory,

                        URI controlPlaneUrl,

                        String nodeName

        ) throws IOException {

                this.agentJar = Objects.requireNonNull(agentJar)
                                .toAbsolutePath()
                                .normalize();

                if (!Files.isRegularFile(this.agentJar)
                                || !Files.isReadable(this.agentJar)) {

                        throw new IOException(
                                        "Node Agent executable JAR is unavailable");
                }

                this.controlPlaneUrl = Objects.requireNonNull(controlPlaneUrl);

                this.nodeName = Objects.requireNonNull(nodeName);

                if (nodeName.isBlank()) {

                        throw new IllegalArgumentException(
                                        "Test node name is required");
                }

                Path testRoot = Objects.requireNonNull(temporaryDirectory)
                                .toAbsolutePath()
                                .normalize();

                // Create a unique private child directory.
                //
                // Never accept an existing Agent home as the
                // directory that the subprocess directly uses.

                this.workspace = Files.createTempDirectory(

                                testRoot,

                                "cloudforge-e2e-",

                                PosixFilePermissions.asFileAttribute(
                                                PosixFilePermissions.fromString(
                                                                "rwx------")));

                this.agentHome = workspace.resolve("agent");

                this.outputFile = workspace.resolve("agent-output.log");

                Files.createFile(

                                outputFile,

                                PosixFilePermissions.asFileAttribute(
                                                PosixFilePermissions.fromString(
                                                                "rw-------")));
        }

        /**
         * Creates a new process harness using the persisted
         * state of a previously terminated test Agent.
         */
        private AgentProcessHarness(
                        AgentProcessHarness previous) throws IOException {

                this.agentJar = previous.agentJar;

                this.controlPlaneUrl = previous.controlPlaneUrl;

                this.nodeName = previous.nodeName;

                this.agentHome = previous.agentHome;

                this.workspace = Files.createTempDirectory(

                                previous.workspace.getParent(),

                                "cloudforge-e2e-restart-",

                                PosixFilePermissions.asFileAttribute(
                                                PosixFilePermissions.fromString(
                                                                "rwx------")));

                this.outputFile = workspace.resolve(
                                "agent-output.log");

                Files.createFile(

                                outputFile,

                                PosixFilePermissions.asFileAttribute(
                                                PosixFilePermissions.fromString(
                                                                "rw-------")));
        }

        /**
         * Creates one replacement harness after the current
         * Agent process has terminated.
         *
         * The replacement uses the same persistent Agent home
         * without copying or resetting its state.
         */
        synchronized AgentProcessHarness forRestart()
                        throws IOException {

                if (!started || process == null) {

                        throw new IllegalStateException(
                                        "Original Agent has not been started");
                }

                if (process.isAlive()) {

                        throw new IllegalStateException(
                                        "Original Agent must terminate before restart");
                }

                if (restartCreated) {

                        throw new IllegalStateException(
                                        "Replacement harness has already been created");
                }

                if (!Files.isDirectory(
                                agentHome,
                                java.nio.file.LinkOption.NOFOLLOW_LINKS)) {

                        throw new IOException(
                                        "Persisted Agent home is unavailable");
                }

                for (String filename : List.of(
                                "identity.json",
                                "heartbeat-sequence.json")) {

                        if (!Files.isRegularFile(
                                        agentHome.resolve(filename),
                                        java.nio.file.LinkOption.NOFOLLOW_LINKS)) {

                                throw new IOException(
                                                "Required persisted Agent state is unavailable");
                        }
                }

                AgentProcessHarness replacement = new AgentProcessHarness(this);

                restartCreated = true;

                return replacement;
        }
        // ========================================================
        // D. Executable JAR resolution
        // ========================================================

        static Path resolveAgentJar() {

                String configuredJar = System.getProperty(
                                "cloudforge.e2e.agent.jar");

                if (configuredJar == null
                                || configuredJar.isBlank()) {

                        throw new IllegalStateException(

                                        "Set cloudforge.e2e.agent.jar "

                                                        + "to the freshly built Node Agent JAR");
                }

                return Path.of(configuredJar)
                                .toAbsolutePath()
                                .normalize();
        }

        // ========================================================
        // E. Start isolated Agent
        // ========================================================

        synchronized void start(
                        String enrollmentToken) throws IOException {

                if (started) {

                        throw new IllegalStateException(
                                        "Agent process harness is single-use");
                }

                Path javaExecutable = Path.of(

                                System.getProperty("java.home"),

                                "bin",

                                "java");

                List<String> command = new ArrayList<>();

                command.add(
                                javaExecutable.toString());

                command.add("-jar");

                command.add(
                                agentJar.toString());

                ProcessBuilder builder = new ProcessBuilder(command);

                builder.directory(
                                workspace.toFile());

                var environment = builder.environment();

                // Remove inherited CloudForge settings.
                //
                // Prevent accidental reuse of development
                // credentials, enrollment tokens or Agent home.

                environment.keySet().removeIf(

                                key -> key.startsWith("CLOUDFORGE_"));

                environment.remove("JAVA_TOOL_OPTIONS");

                environment.remove("JDK_JAVA_OPTIONS");

                environment.remove("_JAVA_OPTIONS");

                environment.put(

                                "CLOUDFORGE_CONTROL_PLANE_URL",

                                controlPlaneUrl.toString());

                environment.put(

                                "CLOUDFORGE_AGENT_HOME",

                                agentHome.toString());

                environment.put(

                                "CLOUDFORGE_NODE_NAME",

                                nodeName);

                if (enrollmentToken != null) {

                        if (enrollmentToken.isBlank()) {

                                throw new IllegalArgumentException(
                                                "Enrollment token must not be blank");
                        }

                        environment.put(

                                        "CLOUDFORGE_ENROLLMENT_TOKEN",

                                        enrollmentToken);
                }

                builder.redirectErrorStream(true);

                builder.redirectOutput(
                                outputFile.toFile());

                process = builder.start();

                started = true;

                // The test Agent does not require interactive
                // standard input.

                process.getOutputStream().close();
        }

        // ========================================================
        // F. Await runtime events
        // ========================================================

        void await(
                        BooleanSupplier condition) throws InterruptedException {

                await(
                                condition,
                                STARTUP_TIMEOUT);
        }

        void await(

                        BooleanSupplier condition,

                        Duration timeout

        ) throws InterruptedException {

                Objects.requireNonNull(condition);

                Objects.requireNonNull(timeout);

                if (timeout.isNegative()
                                || timeout.isZero()) {

                        throw new IllegalArgumentException(
                                        "Test timeout must be positive");
                }

                long startedAt = System.nanoTime();

                long timeoutNanos = timeout.toNanos();

                while (true) {

                        requireRunning();

                        if (condition.getAsBoolean()) {

                                return;
                        }

                        long elapsed = System.nanoTime() - startedAt;

                        if (elapsed >= timeoutNanos) {

                                throw new AssertionError(

                                                "Timed out waiting for Agent runtime event");
                        }

                        Thread.sleep(POLL_INTERVAL);
                }
        }

        void awaitOutput(

                        String expectedMessage,

                        Duration timeout

        ) throws InterruptedException {

                Objects.requireNonNull(expectedMessage);

                // The Control Plane commits before it answers, and the
                // Agent logs the answer only after it arrives. A state
                // seen in PostgreSQL therefore does not mean that the
                // matching log line has been written yet.

                await(
                                () -> {
                                        try {
                                                return outputContains(
                                                                expectedMessage);
                                        } catch (IOException exception) {
                                                throw new UncheckedIOException(
                                                                exception);
                                        }
                                },
                                timeout);
        }

        // ========================================================
        // G. Process state inspection
        // ========================================================

        synchronized boolean isAlive() {

                return process != null
                                && process.isAlive();
        }

        synchronized long pid() {

                if (process == null) {

                        throw new IllegalStateException(
                                        "Agent process has not been started");
                }

                return process.pid();
        }

        synchronized void requireRunning() {

                if (process == null) {

                        throw new IllegalStateException(
                                        "Agent process has not been started");
                }

                if (!process.isAlive()) {

                        throw new AssertionError(

                                        "Agent terminated unexpectedly"

                                                        + "; exitCode="

                                                        + process.exitValue());
                }
        }

        // ========================================================
        // H. Output and fixture locations
        // ========================================================

        Path agentHome() {

                return agentHome;
        }

        Path workspace() {

                return workspace;
        }

        Path outputFile() {

                return outputFile;
        }

        String readOutput()
                        throws IOException {

                return Files.readString(

                                outputFile,

                                StandardCharsets.UTF_8);
        }

        boolean outputContains(
                        String expectedMessage) throws IOException {

                Objects.requireNonNull(expectedMessage);

                return readOutput()
                                .contains(expectedMessage);
        }

        // ========================================================
        // I. Cooperative shutdown
        // ========================================================

        /**
         * Simulates unexpected Agent process termination.
         *
         * Unlike graceful shutdown, this operation does not
         * request cooperative JVM termination.
         *
         * This method is intended exclusively for isolated
         * end-to-end recovery tests.
         */
        synchronized int terminateForcibly()
                        throws InterruptedException {

                if (process == null) {

                        throw new IllegalStateException(
                                        "Agent process has not been started");
                }

                if (!process.isAlive()) {

                        throw new IllegalStateException(
                                        "Agent process is not running");
                }

                process.destroyForcibly();

                boolean terminated = process.waitFor(
                                15,
                                TimeUnit.SECONDS);

                if (!terminated || process.isAlive()) {

                        throw new AssertionError(
                                        "Agent did not terminate within "
                                                        + "the forced termination deadline");
                }

                return process.exitValue();
        }

        synchronized void stopGracefully()
                        throws InterruptedException {

                if (process == null
                                || !process.isAlive()) {

                        return;
                }

                // Linux Process.destroy() requests normal
                // process termination through SIGTERM.

                process.destroy();

                if (!process.waitFor(

                                SHUTDOWN_TIMEOUT.toMillis(),

                                TimeUnit.MILLISECONDS

                )) {

                        throw new AssertionError(

                                        "Agent did not terminate within "

                                                        + "the graceful shutdown deadline");
                }
        }

        // ========================================================
        // J. Guaranteed cleanup attempt
        // ========================================================

        @Override
        public synchronized void close()
                        throws InterruptedException {

                if (process == null
                                || !process.isAlive()) {

                        return;
                }

                boolean interrupted = false;

                try {

                        process.destroy();

                        try {

                                process.waitFor(

                                                SHUTDOWN_TIMEOUT.toMillis(),

                                                TimeUnit.MILLISECONDS);

                        } catch (InterruptedException exception) {

                                interrupted = true;
                        }

                } finally {

                        if (process.isAlive()) {

                                process.destroyForcibly();

                                long cleanupStarted = System.nanoTime();

                                while (process.isAlive()) {

                                        long elapsed =

                                                        System.nanoTime()
                                                                        - cleanupStarted;

                                        long remaining =

                                                        FORCE_STOP_TIMEOUT.toNanos()
                                                                        - elapsed;

                                        if (remaining <= 0) {

                                                break;
                                        }

                                        try {

                                                process.waitFor(

                                                                remaining,

                                                                TimeUnit.NANOSECONDS);

                                        } catch (InterruptedException exception) {

                                                interrupted = true;
                                        }
                                }
                        }

                        if (interrupted) {

                                Thread.currentThread().interrupt();
                        }
                }

                if (process.isAlive()) {

                        throw new AssertionError(
                                        "Failed to terminate isolated Agent process");
                }

                if (interrupted) {

                        throw new InterruptedException(
                                        "Interrupted during Agent process cleanup");
                }
        }

        // ========================================================
        // K. Expected process termination
        // ========================================================

        int awaitExit(Duration timeout)
                        throws InterruptedException {

                Objects.requireNonNull(timeout);

                if (timeout.isNegative() || timeout.isZero()) {

                        throw new IllegalArgumentException(
                                        "Exit timeout must be positive");
                }

                Process currentProcess;

                synchronized (this) {

                        if (process == null) {

                                throw new IllegalStateException(
                                                "Agent process has not been started");
                        }

                        currentProcess = process;
                }

                if (!currentProcess.waitFor(
                                timeout.toNanos(),
                                TimeUnit.NANOSECONDS)) {

                        throw new AssertionError(
                                        "Agent did not terminate within the expected deadline");
                }

                return currentProcess.exitValue();
        }

        synchronized int exitCode() {

                if (process == null) {

                        throw new IllegalStateException(
                                        "Agent process has not been started");
                }

                if (process.isAlive()) {

                        throw new IllegalStateException(
                                        "Agent process is still running");
                }

                return process.exitValue();
        }

}