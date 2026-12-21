package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ends a process exactly at a step of its fourth append and reads the
 * log it leaves. The three records acknowledged before are there in
 * every case; the fourth was never acknowledged, so it may be there
 * or not, but never in part.
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class PartitionLogBoundaryTest {

    private static final int ENDED = 9;
    private static final int ACKNOWLEDGED = 3;

    @TempDir
    Path temporary;

    enum Boundary {
        BEFORE_THE_WRITE,
        INSIDE_THE_WRITE,
        BEFORE_THE_FORCE,
        AFTER_THE_FORCE
    }

    private static RecordInput record(int number) {
        return RecordInput.of(("record-" + number).getBytes(StandardCharsets.UTF_8));
    }

    /** Appends three records, prints how many were acknowledged and ends itself inside the fourth append. */
    public static final class Worker {

        public static void main(String[] args) throws Exception {

            Path file = Path.of(args[0]);
            Boundary boundary = Boundary.valueOf(args[1]);
            EndingChannel channel = new EndingChannel(LogChannel.open(file), boundary);

            PartitionLog log = PartitionLog.open(channel, "boundary/0", BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS,
                    Clock.systemUTC(), () -> Long.MAX_VALUE, message -> { });

            for (int number = 0; number < ACKNOWLEDGED; number++) {
                log.append(List.of(record(number)));
                System.out.println("ack " + number);
            }

            System.out.flush();
            channel.armed = true;
            log.append(List.of(record(ACKNOWLEDGED)));
            System.out.println("ack " + ACKNOWLEDGED);
        }
    }

    private static final class EndingChannel implements LogChannel {

        private final LogChannel file;
        private final Boundary boundary;
        private boolean armed;

        private EndingChannel(LogChannel file, Boundary boundary) {
            this.file = file;
            this.boundary = boundary;
        }

        private void endAt(Boundary step) {
            if (armed && boundary == step) {
                Runtime.getRuntime().halt(ENDED);
            }
        }

        @Override
        public int write(ByteBuffer source, long position) throws IOException {
            endAt(Boundary.BEFORE_THE_WRITE);
            if (armed && boundary == Boundary.INSIDE_THE_WRITE) {
                file.write(source.slice(source.position(), source.remaining() / 2), position);
                endAt(Boundary.INSIDE_THE_WRITE);
            }
            return file.write(source, position);
        }

        @Override
        public void force() throws IOException {
            endAt(Boundary.BEFORE_THE_FORCE);
            file.force();
            endAt(Boundary.AFTER_THE_FORCE);
        }

        @Override
        public int read(ByteBuffer target, long position) throws IOException {
            return file.read(target, position);
        }

        @Override
        public long size() throws IOException {
            return file.size();
        }

        @Override
        public void truncate(long size) throws IOException {
            file.truncate(size);
        }

        @Override
        public void close() throws IOException {
            file.close();
        }
    }

    /**
     * A process that ends keeps what it wrote in the page cache of the
     * system, so a completely written record is there without a force.
     */
    @ParameterizedTest
    @CsvSource({
            "BEFORE_THE_WRITE, 3, false",
            "INSIDE_THE_WRITE, 3, true",
            "BEFORE_THE_FORCE, 4, false",
            "AFTER_THE_FORCE, 4, false"
    })
    void shouldKeepAcknowledgedRecordsWhenTheProcessEndsAt(Boundary boundary, int expected, boolean incompleteTail)
            throws Exception {

        Path file = Files.createFile(temporary.resolve(PartitionLog.FILE_NAME));
        Path output = temporary.resolve("worker.log");

        Process worker = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), Worker.class.getName(), file.toString(),
                boundary.name()).redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();

        try {
            assertTrue(worker.waitFor(60, TimeUnit.SECONDS), "The worker did not end");
        } finally {
            worker.destroyForcibly();
        }

        assertEquals(ENDED, worker.exitValue());
        assertEquals(List.of("ack 0", "ack 1", "ack 2"), Files.readAllLines(output));

        List<String> logs = new CopyOnWriteArrayList<>();
        long left = Files.size(file);

        try (PartitionLog log = PartitionLog.open(file, "boundary/0", BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS,
                Clock.systemUTC(), logs::add)) {

            assertEquals(PartitionLog.State.AVAILABLE, log.state(), logs.toString());
            assertEquals(expected, log.end().nextOffset());
            assertEquals(incompleteTail, left > log.end().position(), "An incomplete record was left and cut");
            assertEquals(log.end().position(), Files.size(file));

            assertEquals(expected, log.append(List.of(record(expected))).baseOffset());

            List<Record> records = log.readCommitted();
            for (int number = 0; number <= expected; number++) {
                assertEquals(number, records.get(number).offset());
                assertTrue(records.get(number).holds(record(number)), "Record " + number);
            }
        }
    }
}
