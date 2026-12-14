package com.cloudforge.agent.workload.docker;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Process handling, verified with small shell scripts that
 * take the place of the Docker executable.
 */
@EnabledOnOs(OS.LINUX)
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class DockerCliTest {

    private static final String HOST = "unix:///test/docker.sock";

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private static final Duration SHORT_TIMEOUT =
            Duration.ofSeconds(2);

    @TempDir
    Path directory;

    // ========================================================
    // A. Invocation
    // ========================================================

    @Test
    void shouldPassArgumentsWithoutShellInterpretation()
            throws Exception {

        List<String> arguments = List.of(
                "container",
                "two words",
                "$(touch injected)",
                "; exit 9",
                "*",
                ""
        );

        DockerCommandResult result = cli("""
                printf '[%s]\\n' "$@"
                """).run(arguments, TIMEOUT);

        assertEquals(
                """
                [--host]
                [unix:///test/docker.sock]
                [container]
                [two words]
                [$(touch injected)]
                [; exit 9]
                [*]
                []
                """,
                result.output()
        );
    }

    @Test
    void shouldReturnExitCodeAndBothStreams() throws Exception {

        DockerCommandResult result = cli("""
                echo normal
                echo problem >&2
                exit 7
                """).run(List.of(), TIMEOUT);

        assertEquals(
                DockerCommandResult.completed(
                        7,
                        "normal\n",
                        "problem\n",
                        false
                ),
                result
        );
        assertFalse(result.succeeded());
    }

    @Test
    void shouldPassOnlyHomeAndPathFromEnvironment()
            throws Exception {

        // /proc holds the environment the process received,
        // before the shell adds variables of its own.
        DockerCommandResult result = cli("""
                tr '\\0' '\\n' < /proc/$$/environ
                """).run(List.of(), TIMEOUT);

        Set<String> names = result.output()
                .lines()
                .map(line -> line.substring(0, line.indexOf('=')))
                .collect(Collectors.toSet());

        assertTrue(
                Set.of("HOME", "PATH").containsAll(names),
                "Unexpected variables: " + names
        );
        assertTrue(names.contains("PATH"));
    }

    @Test
    void shouldNotWaitForTerminalInput() throws Exception {
        assertEquals(
                "finished\n",
                cli("""
                        cat
                        echo finished
                        """).run(List.of(), TIMEOUT).output()
        );
    }

    @Test
    void shouldReportMissingExecutable() throws Exception {

        DockerCli missing = new DockerCli(
                directory.resolve("missing").toString(),
                HOST
        );

        assertEquals(
                DockerCommandResult.notStarted(),
                missing.run(List.of("version"), TIMEOUT)
        );
    }

    // ========================================================
    // B. Output limit
    // ========================================================

    @Test
    void shouldDrainButNotKeepExcessiveOutput() throws Exception {

        // Far more than a pipe buffer, on both streams. The
        // script can only finish if both are read to the end.
        DockerCommandResult result = cli("""
                head -c 2000000 /dev/zero | tr '\\0' 'o'
                head -c 2000000 /dev/zero | tr '\\0' 'e' >&2
                """).run(List.of(), TIMEOUT);

        assertTrue(result.succeeded());
        assertTrue(result.truncated());

        assertEquals(
                DockerCli.MAX_OUTPUT_BYTES,
                result.output().length()
        );
        assertEquals(
                DockerCli.MAX_OUTPUT_BYTES,
                result.errorOutput().length()
        );
    }

    @Test
    void shouldKeepOutputOfExactlyTheLimit() throws Exception {

        DockerCommandResult result = cli("""
                head -c 65536 /dev/zero | tr '\\0' 'o'
                """).run(List.of(), TIMEOUT);

        assertEquals(
                DockerCli.MAX_OUTPUT_BYTES,
                result.output().length()
        );
        assertFalse(result.truncated());
    }

    // ========================================================
    // C. Time limit and interruption
    // ========================================================

    @Test
    void shouldTerminateProcessTreeAtTimeLimit()
            throws Exception {

        DockerCommandResult result = cli(longRunningScript())
                .run(List.of(), SHORT_TIMEOUT);

        assertEquals(DockerCommandResult.timeout(), result);
        assertProcessTreeTerminated();
    }

    @Test
    void shouldTerminateProcessTreeWhenInterrupted()
            throws Exception {

        DockerCli cli = cli(longRunningScript());

        CompletableFuture<Throwable> thrown =
                new CompletableFuture<>();

        Thread caller = new Thread(() -> {
            try {
                cli.run(List.of(), TIMEOUT);
                thrown.complete(null);
            } catch (Throwable throwable) {
                thrown.complete(throwable);
            }
        });

        caller.start();
        awaitCondition(() -> Files.exists(processFile()));
        caller.interrupt();

        assertInstanceOf(
                InterruptedException.class,
                thrown.get(10, TimeUnit.SECONDS)
        );
        assertProcessTreeTerminated();
    }

    @Test
    void shouldNotLaunchProcessWhenAlreadyInterrupted()
            throws Exception {

        DockerCli cli = cli(longRunningScript());

        Thread.currentThread().interrupt();

        try {
            assertThrows(
                    InterruptedException.class,
                    () -> cli.run(List.of(), TIMEOUT)
            );
        } finally {
            // Never leak the interrupt flag into other tests.
            Thread.interrupted();
        }

        assertFalse(Files.exists(processFile()));
    }

    @Test
    void shouldRejectNonPositiveTimeout() throws Exception {

        DockerCli cli = cli("exit 0");

        for (Duration invalid : List.of(
                Duration.ZERO,
                Duration.ofNanos(-1)
        )) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> cli.run(List.of(), invalid)
            );
        }
    }

    // ========================================================
    // D. Helpers
    // ========================================================

    private DockerCli cli(String script) throws IOException {

        Path executable = directory.resolve("docker-stub");

        Files.writeString(executable, "#!/bin/sh\n" + script);

        Files.setPosixFilePermissions(
                executable,
                PosixFilePermissions.fromString("rwx------")
        );

        return new DockerCli(executable.toString(), HOST);
    }

    /**
     * Starts a child process, records both process IDs and
     * then waits far longer than any test time limit.
     */
    private String longRunningScript() {
        return """
                sleep 120 &
                echo "$$ $!" > '%1$s.tmp'
                mv '%1$s.tmp' '%1$s'
                wait
                """.formatted(processFile());
    }

    private Path processFile() {
        return directory.resolve("processes");
    }

    private void assertProcessTreeTerminated() throws Exception {

        String[] processIds = Files.readString(processFile())
                .strip()
                .split(" ");

        assertEquals(2, processIds.length);

        for (String processId : processIds) {
            awaitCondition(() -> !isRunning(processId));
        }
    }

    /**
     * A terminated process may remain as a zombie until it is
     * collected, so its state is read instead of its presence.
     */
    private static boolean isRunning(String processId)
            throws IOException {

        Path status = Path.of("/proc", processId, "status");

        try {
            return Files.readAllLines(status)
                    .stream()
                    .noneMatch(line -> line.startsWith("State:")
                            && line.contains("Z"));
        } catch (IOException exception) {
            return false;
        }
    }

    private static void awaitCondition(Condition condition)
            throws Exception {

        Deadline deadline = Deadline.after(Duration.ofSeconds(10));

        while (!condition.isMet()) {
            assertFalse(
                    deadline.hasPassed(),
                    "Condition was not met in time"
            );
            Thread.sleep(20);
        }
    }

    @FunctionalInterface
    private interface Condition {

        boolean isMet() throws Exception;
    }
}
