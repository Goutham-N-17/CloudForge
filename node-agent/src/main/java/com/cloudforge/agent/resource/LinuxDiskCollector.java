package com.cloudforge.agent.resource;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

public final class LinuxDiskCollector {

    private static final long BYTES_PER_MIB =
            1024L * 1024L;

    private final Path storagePath;

    public record DiskReading(
            long capacityMib,
            long freeMib
    ) {

        public DiskReading {

            if (capacityMib <= 0
                    || freeMib < 0
                    || freeMib > capacityMib) {

                throw new IllegalArgumentException(
                        "Invalid disk reading"
                );
            }
        }
    }

    public LinuxDiskCollector(Path storagePath) {

        Objects.requireNonNull(storagePath);

        if (!storagePath.isAbsolute()) {

            throw new IllegalArgumentException(
                    "Storage path must be absolute"
            );
        }

        this.storagePath = storagePath.normalize();
    }

    public DiskReading collect()
            throws IOException {

        FileStore store =
                Files.getFileStore(storagePath);

        return fromBytes(
                store.getTotalSpace(),
                store.getUsableSpace()
        );
    }

    static DiskReading fromBytes(
            long totalBytes,
            long usableBytes
    ) throws IOException {

        if (totalBytes < BYTES_PER_MIB
                || usableBytes < 0
                || usableBytes > totalBytes) {

            throw new IOException(
                    "Invalid filesystem capacity"
            );
        }

        return new DiskReading(
                totalBytes / BYTES_PER_MIB,
                usableBytes / BYTES_PER_MIB
        );
    }
}