package com.cloudforge.broker.log;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * The file operations of a partition log. Tests replace it to inject
 * short writes and failures.
 */
public interface LogChannel extends AutoCloseable {

    /** Writes some bytes at the position; returns how many. */
    int write(ByteBuffer source, long position) throws IOException;

    /** Reads some bytes at the position; returns how many, or -1 at the end. */
    int read(ByteBuffer target, long position) throws IOException;

    /** Forces the written bytes and the file size to the storage device. */
    void force() throws IOException;

    long size() throws IOException;

    void truncate(long size) throws IOException;

    @Override
    void close() throws IOException;

    /** Opens an existing log file for reading and writing, without following links. */
    static LogChannel open(Path file) throws IOException {

        FileChannel channel = FileChannel.open(file,
                StandardOpenOption.READ, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);

        return new LogChannel() {

            @Override
            public int write(ByteBuffer source, long position) throws IOException {
                return channel.write(source, position);
            }

            @Override
            public int read(ByteBuffer target, long position) throws IOException {
                return channel.read(target, position);
            }

            @Override
            public void force() throws IOException {
                // fdatasync: the data and the file size, which reading it needs.
                channel.force(false);
            }

            @Override
            public long size() throws IOException {
                return channel.size();
            }

            @Override
            public void truncate(long size) throws IOException {
                channel.truncate(size);
            }

            @Override
            public void close() throws IOException {
                channel.close();
            }
        };
    }
}
