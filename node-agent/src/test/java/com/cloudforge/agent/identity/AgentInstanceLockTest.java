package com.cloudforge.agent.identity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.TimeUnit;

import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class AgentInstanceLockTest {

    @TempDir
    Path temporaryDirectory;

    private Path agentHome() {

        return temporaryDirectory.resolve("agent");
    }

    private Path lockPath() {

        return agentHome().resolve("agent.lock");
    }

    @Test
    void shouldAcquireExclusiveLock()
            throws IOException {

        try (AgentInstanceLock lock = AgentInstanceLock.acquire(agentHome())) {

            assertTrue(lock.isHeld());

            assertEquals(
                    agentHome(),
                    lock.directory());

            assertDoesNotThrow(lock::requireHeld);
        }
    }

    @Test
    void shouldCreatePrivateLockFile()
            throws IOException {

        try (AgentInstanceLock ignored = AgentInstanceLock.acquire(agentHome())) {

            assertTrue(
                    Files.isRegularFile(
                            lockPath(),
                            LinkOption.NOFOLLOW_LINKS));

            assertEquals(
                    PosixFilePermissions.fromString("rw-------"),
                    Files.getPosixFilePermissions(lockPath()));

            assertEquals(
                    Files.getOwner(agentHome()),
                    Files.getOwner(lockPath()));
        }
    }

    @Test
    void shouldRejectSecondLockInSameJvm()
            throws IOException {

        try (AgentInstanceLock first = AgentInstanceLock.acquire(agentHome())) {

            IOException exception = assertThrows(
                    IOException.class,

                    () -> {
                        try (AgentInstanceLock ignored = AgentInstanceLock.acquire(agentHome())) {
                            fail("Second lock was acquired");
                        }
                    });

            assertEquals(
                    "Agent instance lock is already held",
                    exception.getMessage());

            assertTrue(first.isHeld());
        }
    }

    @Test
    void shouldAllowReacquisitionAfterRelease()
            throws IOException {

        try (AgentInstanceLock first = AgentInstanceLock.acquire(agentHome())) {

            assertTrue(first.isHeld());
        }

        try (AgentInstanceLock second = AgentInstanceLock.acquire(agentHome())) {

            assertTrue(second.isHeld());
        }
    }

    @Test
    void shouldPreserveLockFileAfterRelease()
            throws IOException {

        Object originalFileKey;

        try (AgentInstanceLock ignored = AgentInstanceLock.acquire(agentHome())) {

            originalFileKey = Files.readAttributes(
                    lockPath(),
                    java.nio.file.attribute.BasicFileAttributes.class).fileKey();
        }

        assertTrue(Files.exists(lockPath()));

        try (AgentInstanceLock ignored = AgentInstanceLock.acquire(agentHome())) {

            Object currentFileKey = Files.readAttributes(
                    lockPath(),
                    java.nio.file.attribute.BasicFileAttributes.class).fileKey();

            assertEquals(
                    originalFileKey,
                    currentFileKey);
        }
    }

    @Test
    void shouldReportReleasedLockAsNotHeld()
            throws IOException {

        AgentInstanceLock lock = AgentInstanceLock.acquire(agentHome());

        lock.close();

        assertFalse(lock.isHeld());

        assertThrows(
                IOException.class,
                lock::requireHeld);
    }

    @Test
    void shouldAllowRepeatedClose()
            throws IOException {

        AgentInstanceLock lock = AgentInstanceLock.acquire(agentHome());

        lock.close();

        assertDoesNotThrow(lock::close);

        assertFalse(lock.isHeld());
    }

    @Test
    void shouldReleaseLockWhenTryBlockFails()
            throws IOException {

        assertThrows(

                IllegalStateException.class,

                () -> {

                    try (AgentInstanceLock ignored = AgentInstanceLock.acquire(agentHome())) {

                        throw new IllegalStateException(
                                "Intentional test failure");
                    }
                });

        try (AgentInstanceLock next = AgentInstanceLock.acquire(agentHome())) {

            assertTrue(next.isHeld());
        }
    }

    @Test
    void shouldAllowIndependentAgentDirectories()
            throws IOException {

        Path secondHome = temporaryDirectory.resolve("second-agent");

        try (
                AgentInstanceLock first = AgentInstanceLock.acquire(agentHome());

                AgentInstanceLock second = AgentInstanceLock.acquire(secondHome)) {

            assertTrue(first.isHeld());

            assertTrue(second.isHeld());

            assertNotEquals(
                    first.directory(),
                    second.directory());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "rw-r--r--",
            "rw-rw----",
            "rw-rw-rw-",
            "r--------",
            "rwx------",
            "---------"
    })
    void shouldRejectInsecureLockFilePermissions(
            String permissions) throws IOException {

        SecureAgentDirectory.prepare(agentHome());

        Files.createFile(
                lockPath(),
                PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rw-------")));

        // Explicitly establish the intended test permissions.
        Files.setPosixFilePermissions(
                lockPath(),
                PosixFilePermissions.fromString(permissions));

        // Verify the test precondition.
        assertEquals(
                PosixFilePermissions.fromString(permissions),
                Files.getPosixFilePermissions(lockPath()));

        assertThrows(
                IOException.class,
                () -> AgentInstanceLock.acquire(agentHome()));

        // Verify that production code did not modify permissions.
        assertEquals(
                PosixFilePermissions.fromString(permissions),
                Files.getPosixFilePermissions(lockPath()));
    }

    @Test
    void shouldRejectSymbolicLinkLockFile()
            throws IOException {

        SecureAgentDirectory.prepare(agentHome());

        Path target = temporaryDirectory.resolve("target.txt");

        Files.writeString(target, "preserve");

        Files.createSymbolicLink(lockPath(), target);

        assertThrows(
                IOException.class,
                () -> AgentInstanceLock.acquire(agentHome()));

        assertTrue(Files.isSymbolicLink(lockPath()));

        assertEquals(
                "preserve",
                Files.readString(target));
    }

    @Test
    void shouldRejectDanglingLockFileSymbolicLink()
            throws IOException {

        SecureAgentDirectory.prepare(agentHome());

        Path target = temporaryDirectory.resolve("missing");

        Files.createSymbolicLink(lockPath(), target);

        assertThrows(
                IOException.class,
                () -> AgentInstanceLock.acquire(agentHome()));

        assertFalse(Files.exists(target));
    }

    @Test
    void shouldRejectHardLinkedLockFile()
            throws IOException {

        SecureAgentDirectory.prepare(agentHome());

        Path target = temporaryDirectory.resolve("target.txt");

        Files.createFile(
                target,
                PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rw-------")));

        Files.createLink(lockPath(), target);

        assertThrows(
                IOException.class,
                () -> AgentInstanceLock.acquire(agentHome()));
    }

    @Test
    void shouldRejectDirectoryAtLockFilePath()
            throws IOException {

        SecureAgentDirectory.prepare(agentHome());

        Files.createDirectory(lockPath());

        assertThrows(
                IOException.class,
                () -> AgentInstanceLock.acquire(agentHome()));

        assertTrue(Files.isDirectory(lockPath()));
    }

    @Test
    void shouldRejectInsecureAgentDirectory()
            throws IOException {

        Files.createDirectory(agentHome());

        Files.setPosixFilePermissions(
                agentHome(),
                PosixFilePermissions.fromString("rwxrwxrwx"));

        assertThrows(
                IOException.class,
                () -> AgentInstanceLock.acquire(agentHome()));

        assertFalse(Files.exists(lockPath()));
    }

    @Test
    void shouldRejectNullAgentDirectory() {

        assertThrows(
                IOException.class,
                () -> AgentInstanceLock.acquire(null));
    }

    @Test
    void shouldRejectRelativeAgentDirectory() {

        assertThrows(
                IOException.class,
                () -> AgentInstanceLock.acquire(
                        Path.of("relative-agent")));
    }

    @Test
    void shouldSanitizeLockAcquisitionFailure()
            throws IOException {

        SecureAgentDirectory.prepare(agentHome());

        Files.createDirectory(lockPath());

        IOException exception = assertThrows(
                IOException.class,
                () -> AgentInstanceLock.acquire(agentHome()));

        assertEquals(
                "Unable to acquire secure Agent instance lock",
                exception.getMessage());

        assertNull(exception.getCause());

        assertFalse(
                exception.toString().contains(
                        temporaryDirectory.toString()));
    }

    public static class ExternalLockProbe {

        public static void main(String[] args)
                throws Exception {

            try (
                    FileChannel channel = FileChannel.open(
                            Path.of(args[0]),
                            StandardOpenOption.WRITE);

                    FileLock lock = channel.tryLock()) {

                System.exit(lock == null ? 2 : 0);
            }
        }
    }

    private int runExternalLockProbe()
            throws Exception {

        String javaExecutable = Path.of(
                System.getProperty("java.home"),
                "bin",
                "java").toString();

        Process process = new ProcessBuilder(
                javaExecutable,
                "-cp",
                System.getProperty("java.class.path"),
                ExternalLockProbe.class.getName(),
                lockPath().toString()).redirectErrorStream(true).start();

        try {

            assertTrue(
                    process.waitFor(10, TimeUnit.SECONDS),
                    "External lock probe timed out");

            return process.exitValue();

        } finally {

            if (process.isAlive()) {

                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void shouldPreserveOsLockAfterSameJvmContention()
            throws Exception {

        try (AgentInstanceLock first = AgentInstanceLock.acquire(agentHome())) {

            // Another JVM must not acquire the OS lock.
            assertEquals(2, runExternalLockProbe());

            // Another instance in this JVM must fail.
            assertThrows(
                    IOException.class,
                    () -> {
                        try (AgentInstanceLock ignored = AgentInstanceLock.acquire(agentHome())) {

                            fail("Second instance acquired lock");
                        }
                    });

            assertTrue(first.isHeld());

            // The actual OS lock must still be held.
            assertEquals(2, runExternalLockProbe());
        }

        // After release, another JVM must acquire the lock.
        assertEquals(0, runExternalLockProbe());
    }
}