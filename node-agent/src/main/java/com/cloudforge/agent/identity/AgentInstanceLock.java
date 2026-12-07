package com.cloudforge.agent.identity;

import java.io.IOException;

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.StandardOpenOption;

import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;

import java.util.Set;
import java.util.HashSet;

public final class AgentInstanceLock implements AutoCloseable {

    private static final String LOCK_FILE = "agent.lock";
    private static final Set<Object> HELD_FILE_KEYS = new HashSet<>();

    private final Object fileKey;

    private static final Set<PosixFilePermission> PRIVATE_PERMISSIONS = Set.copyOf(
            PosixFilePermissions.fromString("rw-------"));

    private final Path directory;

    private final FileChannel channel;

    private final FileLock lock;

    private boolean closed;

    private AgentInstanceLock(
            Path directory,
            FileChannel channel,
            FileLock lock,
            Object fileKey) {
        this.directory = directory;
        this.channel = channel;
        this.lock = lock;
        this.fileKey = fileKey;
    }

    public static synchronized AgentInstanceLock acquire(
            Path agentHome) throws IOException {

        Path directory = SecureAgentDirectory.prepare(agentHome);

        Path lockPath = directory.resolve(LOCK_FILE);

        FileChannel channel = null;

        try {

            if (!Files.notExists(
                    lockPath,
                    LinkOption.NOFOLLOW_LINKS)) {

                validateLockFile(directory, lockPath);

                Object existingKey = readFileKey(lockPath);

                if (HELD_FILE_KEYS.contains(existingKey)) {

                    throw new IOException(
                            "Agent instance lock is already held");
                }
            }

            Set<OpenOption> options = Set.of(
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS);

            channel = FileChannel.open(
                    lockPath,
                    options,
                    PosixFilePermissions.asFileAttribute(
                            PRIVATE_PERMISSIONS));

            validateLockFile(directory, lockPath);

            Object fileKey = readFileKey(lockPath);

            FileLock lock;

            try {

                lock = channel.tryLock();

            } catch (OverlappingFileLockException exception) {

                throw new IOException(
                        "Agent instance lock is already held");
            }

            if (lock == null) {

                throw new IOException(
                        "Agent instance lock is already held");
            }

            channel.force(true);

            SecureAgentDirectory.forceDirectory(directory);

            AgentInstanceLock instance = new AgentInstanceLock(
                    directory,
                    channel,
                    lock,
                    fileKey);

            HELD_FILE_KEYS.add(fileKey);

            return instance;

        } catch (IOException | RuntimeException exception) {

            closeQuietly(channel);

            if ("Agent instance lock is already held"
                    .equals(exception.getMessage())) {

                throw new IOException(
                        "Agent instance lock is already held");
            }

            throw new IOException(
                    "Unable to acquire secure Agent instance lock");
        }
    }

    private static Object readFileKey(Path path)
            throws IOException {

        Object key = Files.readAttributes(
                path,
                PosixFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS).fileKey();

        if (key == null) {

            throw new IOException(
                    "Agent lock file identity is unavailable");
        }

        return key;
    }

    private static void validateLockFile(
            Path directory,
            Path lockPath) throws IOException {

        PosixFileAttributes attributes = Files.readAttributes(
                lockPath,
                PosixFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS);

        if (!attributes.isRegularFile()
                || attributes.isSymbolicLink()) {

            throw new IOException(
                    "Invalid Agent lock file type");
        }

        if (!attributes.owner().equals(
                Files.getOwner(
                        directory,
                        LinkOption.NOFOLLOW_LINKS))) {

            throw new IOException(
                    "Invalid Agent lock file ownership");
        }

        if (!attributes.permissions().equals(
                PRIVATE_PERMISSIONS)) {

            throw new IOException(
                    "Invalid Agent lock file permissions");
        }

        Number linkCount = (Number) Files.getAttribute(
                lockPath,
                "unix:nlink",
                LinkOption.NOFOLLOW_LINKS);

        if (linkCount.longValue() != 1L) {

            throw new IOException(
                    "Agent lock file must not have hard links");
        }
    }

    public Path directory() {

        return directory;
    }

    public synchronized boolean isHeld() {

        return !closed
                && channel.isOpen()
                && lock.isValid();
    }

    public synchronized void requireHeld()
            throws IOException {

        if (!isHeld()) {

            throw new IOException(
                    "Agent instance lock is not held");
        }
    }

    @Override
    public synchronized void close()
            throws IOException {

        if (closed) {
            return;
        }

        closed = true;

        boolean failed = false;

        try {

            if (lock.isValid()) {
                lock.release();
            }

        } catch (IOException exception) {

            failed = true;

        } finally {

            try {

                channel.close();

            } catch (IOException exception) {

                failed = true;
            }

            synchronized (AgentInstanceLock.class) {

                if (!channel.isOpen()) {

                    HELD_FILE_KEYS.remove(fileKey);
                }
            }
        }

        if (failed) {

            throw new IOException(
                    "Unable to release Agent instance lock");
        }
    }

    private static void closeQuietly(
            FileChannel channel) {

        if (channel == null) {
            return;
        }

        try {

            channel.close();

        } catch (IOException ignored) {

            // Preserve sanitized acquisition failure.
        }
    }
}