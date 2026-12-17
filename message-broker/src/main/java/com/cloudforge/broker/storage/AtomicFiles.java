package com.cloudforge.broker.storage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;
import java.util.Set;

/**
 * Replaces small files so that a reader sees either the old or the
 * new content, also after a crash.
 *
 * <p>The new content is written to a temporary file next to the
 * target, forced to the device, renamed over the target in one step
 * and the rename is made durable by forcing the directory.
 */
public final class AtomicFiles {

    /** Suffix of the temporary file; a leftover one is replaced. */
    public static final String TEMPORARY_SUFFIX = ".tmp";

    static final Set<PosixFilePermission> PRIVATE_FILE =
            Set.copyOf(PosixFilePermissions.fromString("rw-------"));

    private AtomicFiles() {
    }

    public static void write(Path target, byte[] content) throws IOException {

        Objects.requireNonNull(target, "Target is required");
        Objects.requireNonNull(content, "Content is required");

        Path directory = target.getParent();
        Path temporary = directory.resolve(target.getFileName() + TEMPORARY_SUFFIX);

        try (FileChannel channel = FileChannel.open(temporary,
                Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                        StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS),
                PosixFilePermissions.asFileAttribute(PRIVATE_FILE))) {

            ByteBuffer buffer = ByteBuffer.wrap(content);

            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }

            channel.force(true);
        }

        Files.move(temporary, target,
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

        forceDirectory(directory);
    }

    /** Makes the entries of a directory durable. */
    public static void forceDirectory(Path directory) throws IOException {

        try (FileChannel channel = FileChannel.open(directory,
                StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
    }
}
