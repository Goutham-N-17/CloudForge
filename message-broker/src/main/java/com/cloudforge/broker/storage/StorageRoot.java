package com.cloudforge.broker.storage;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * The data directory of the broker, owned by one broker process.
 *
 * <p>The directory must be private to the user of the broker: its
 * parent belongs to that user and no other user can write it, the
 * directory itself has the permissions rwx------, and no component of
 * its path is a symbolic link. It must be on a local file system
 * that persists data; network, shared and memory file systems are
 * refused because a forced write there does not reliably reach a
 * storage device.
 *
 * <p>An exclusive lock on broker.lock makes the process the only
 * writer. A second broker on the same directory fails to start. The
 * lock is released when the process ends, also when it is killed.
 *
 * <p>A new directory is marked as broker storage with broker.format.
 * A directory that is not empty and has no such mark is refused, so
 * the broker never takes over a directory that holds other data.
 */
public final class StorageRoot implements AutoCloseable {

    public static final String LOCK_FILE = "broker.lock";
    public static final String FORMAT_FILE = "broker.format";

    /** Content of broker.format for storage format version 1. */
    static final String FORMAT_CONTENT = "cloudforge-broker-storage 1\n";

    private static final int MAX_FORMAT_BYTES = 64;

    /** File systems that do not reliably persist a forced write, or do not persist at all. */
    static final Set<String> UNSUPPORTED_FILE_STORES = Set.of(
            "9p", "v9fs", "drvfs", "nfs", "nfs4", "cifs", "smb", "smb2", "smb3", "smbfs",
            "vboxsf", "afs", "ceph", "glusterfs", "tmpfs", "ramfs", "devtmpfs", "proc", "sysfs");

    static final Set<PosixFilePermission> PRIVATE_DIRECTORY =
            Set.copyOf(PosixFilePermissions.fromString("rwx------"));

    /** File identities of the locks this process holds; see {@link #lock(Path)}. */
    private static final Set<Object> HELD_FILE_KEYS = new HashSet<>();

    private final Path directory;
    private final FileChannel channel;
    private final FileLock lock;
    private final Object fileKey;

    private boolean closed;

    private StorageRoot(Path directory, FileChannel channel, FileLock lock, Object fileKey) {
        this.directory = directory;
        this.channel = channel;
        this.lock = lock;
        this.fileKey = fileKey;
    }

    /**
     * Prepares and locks the data directory, creating it when it does
     * not exist.
     */
    public static synchronized StorageRoot open(Path directory) throws StorageException {

        Objects.requireNonNull(directory, "Data directory is required");

        if (!directory.isAbsolute() || !directory.equals(directory.normalize())
                || directory.getParent() == null) {
            throw new StorageException("The data directory must be an absolute normalized path");
        }

        if (!directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            throw new StorageException("The data directory needs POSIX file permissions");
        }

        UserPrincipal user = currentUser(directory);

        prepareDirectory(directory, user);

        // Checked again: the data directory can be a mount point of
        // its own.
        requireSupportedFileStore(directory);

        // Checked before the lock file is created, so that a directory
        // with other data is left as it was, and again under the lock.
        requireFormat(directory, false);

        StorageRoot root = lock(directory);

        try {
            requireFormat(directory, true);
        } catch (StorageException exception) {
            root.close();
            throw exception;
        }

        return root;
    }

    /** The locked data directory. */
    public Path directory() {
        return directory;
    }

    /** Whether this process still holds the lock. */
    public synchronized boolean isHeld() {
        return !closed && channel.isOpen() && lock.isValid();
    }

    /** Releases the lock. The lock file stays, so no other process can race on its creation. */
    @Override
    public synchronized void close() {

        if (closed) {
            return;
        }

        closed = true;

        try {
            if (lock.isValid()) {
                lock.release();
            }
        } catch (IOException ignored) {
            // Closing the channel below releases the lock as well.
        } finally {
            try {
                channel.close();
            } catch (IOException ignored) {
                // The process no longer uses the channel.
            }
            synchronized (StorageRoot.class) {
                HELD_FILE_KEYS.remove(fileKey);
            }
        }
    }

    // ========================================================
    // Directory
    // ========================================================

    private static UserPrincipal currentUser(Path directory) throws StorageException {
        try {
            return directory.getFileSystem().getUserPrincipalLookupService()
                    .lookupPrincipalByName(System.getProperty("user.name"));
        } catch (IOException exception) {
            throw new StorageException("The user of the broker could not be determined");
        }
    }

    private static void prepareDirectory(Path directory, UserPrincipal user) throws StorageException {

        Path parent = directory.getParent();

        try {
            rejectSymbolicLinks(parent);

            PosixFileAttributes parentAttributes = attributes(parent);

            // Nothing is created on a file system that cannot hold
            // broker data.
            requireSupportedFileStore(parent);

            if (!parentAttributes.isDirectory()
                    || !parentAttributes.owner().equals(user)
                    || parentAttributes.permissions().contains(PosixFilePermission.GROUP_WRITE)
                    || parentAttributes.permissions().contains(PosixFilePermission.OTHERS_WRITE)) {
                throw new StorageException(
                        "The parent of the data directory must belong to the broker user and be writable by it only");
            }

            try {
                Files.createDirectory(directory, PosixFilePermissions.asFileAttribute(PRIVATE_DIRECTORY));
                AtomicFiles.forceDirectory(parent);
            } catch (FileAlreadyExistsException existing) {
                // An existing directory must pass the checks below.
            }

            if (Files.isSymbolicLink(directory)) {
                throw new StorageException("The data directory must not be a symbolic link");
            }

            PosixFileAttributes attributes = attributes(directory);

            if (!attributes.isDirectory()) {
                throw new StorageException("The data directory is not a directory");
            }

            if (!attributes.owner().equals(user) || !attributes.permissions().equals(PRIVATE_DIRECTORY)) {
                throw new StorageException(
                        "The data directory must belong to the broker user and have the permissions rwx------");
            }
        } catch (StorageException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new StorageException("The data directory could not be prepared");
        }
    }

    private static void rejectSymbolicLinks(Path path) throws StorageException {

        Path current = path.getRoot();

        for (Path component : path) {
            current = current.resolve(component);
            if (Files.isSymbolicLink(current)) {
                throw new StorageException("The path of the data directory must not contain symbolic links");
            }
        }
    }

    private static void requireSupportedFileStore(Path directory) throws StorageException {

        String type;

        try {
            type = Files.getFileStore(directory).type();
        } catch (IOException exception) {
            throw new StorageException("The file system of the data directory could not be determined");
        }

        if (!isSupportedFileStore(type)) {
            throw new StorageException(
                    "The data directory must be on a local file system that persists data");
        }
    }

    /** Whether a file system of the given type can hold broker data. */
    static boolean isSupportedFileStore(String type) {

        if (type == null || type.isBlank()) {
            return false;
        }

        String normalized = type.toLowerCase(Locale.ROOT);

        return !UNSUPPORTED_FILE_STORES.contains(normalized) && !normalized.startsWith("fuse");
    }

    private static PosixFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    // ========================================================
    // Lock
    // ========================================================

    /**
     * Locks broker.lock. On Linux, closing any channel of a file
     * releases every lock the process holds on it, so a second open
     * in the same process would silently end the lock of the first.
     * The identities of held lock files are therefore checked before
     * a channel is opened.
     */
    private static StorageRoot lock(Path directory) throws StorageException {

        Path lockPath = directory.resolve(LOCK_FILE);
        FileChannel channel = null;

        try {
            if (!Files.notExists(lockPath, LinkOption.NOFOLLOW_LINKS)) {
                requireRegularFile(lockPath);
                if (HELD_FILE_KEYS.contains(fileKey(lockPath))) {
                    throw new StorageException("The data directory is in use by another broker");
                }
            }

            Set<OpenOption> options = Set.of(
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);

            channel = FileChannel.open(lockPath, options,
                    PosixFilePermissions.asFileAttribute(AtomicFiles.PRIVATE_FILE));

            requireRegularFile(lockPath);
            Object fileKey = fileKey(lockPath);

            FileLock lock;

            try {
                lock = channel.tryLock();
            } catch (OverlappingFileLockException exception) {
                lock = null;
            }

            if (lock == null) {
                throw new StorageException("The data directory is in use by another broker");
            }

            AtomicFiles.forceDirectory(directory);

            HELD_FILE_KEYS.add(fileKey);

            return new StorageRoot(directory, channel, lock, fileKey);

        } catch (StorageException exception) {
            closeQuietly(channel);
            throw exception;
        } catch (IOException | RuntimeException exception) {
            closeQuietly(channel);
            throw new StorageException("The data directory could not be locked");
        }
    }

    private static void requireRegularFile(Path path) throws IOException {

        PosixFileAttributes attributes = attributes(path);

        if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
            throw new StorageException("The broker lock file is not a regular file");
        }

        Number links = (Number) Files.getAttribute(path, "unix:nlink", LinkOption.NOFOLLOW_LINKS);

        if (links.longValue() != 1L) {
            throw new StorageException("The broker lock file must not have hard links");
        }
    }

    private static Object fileKey(Path path) throws IOException {

        Object key = attributes(path).fileKey();

        if (key == null) {
            throw new StorageException("The identity of the broker lock file is not available");
        }

        return key;
    }

    private static void closeQuietly(FileChannel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException ignored) {
                // Nothing was locked through this channel.
            }
        }
    }

    // ========================================================
    // Format
    // ========================================================

    /**
     * Accepts broker storage of format version 1 and a directory that
     * holds nothing but files of the broker itself. With create, such a
     * new directory is marked as broker storage.
     */
    private static void requireFormat(Path directory, boolean create) throws StorageException {

        Path format = directory.resolve(FORMAT_FILE);

        try {
            if (Files.exists(format, LinkOption.NOFOLLOW_LINKS)) {
                PosixFileAttributes attributes = attributes(format);
                if (!attributes.isRegularFile() || attributes.size() > MAX_FORMAT_BYTES
                        || !FORMAT_CONTENT.equals(
                                new String(Files.readAllBytes(format), StandardCharsets.US_ASCII))) {
                    throw new StorageException("The data directory has an unsupported storage format");
                }
                return;
            }

            Set<String> allowed = Set.of(LOCK_FILE, FORMAT_FILE + AtomicFiles.TEMPORARY_SUFFIX);

            try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
                for (Path entry : entries) {
                    if (!allowed.contains(entry.getFileName().toString())) {
                        throw new StorageException(
                                "The data directory is not empty and is not broker storage");
                    }
                }
            }

            if (create) {
                AtomicFiles.write(format, FORMAT_CONTENT.getBytes(StandardCharsets.US_ASCII));
            }

        } catch (StorageException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new StorageException("The storage format of the data directory could not be checked");
        }
    }
}
