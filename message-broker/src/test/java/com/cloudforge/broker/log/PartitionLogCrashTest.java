package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Kills a process that appends with the sync policy always and
 * checks that every append it acknowledged is read back.
 */
class PartitionLogCrashTest {

    private static final int ACKNOWLEDGED_BEFORE_KILL = 300;

    @TempDir
    Path temporary;

    /** Appends single records until it is killed and prints each acknowledged offset. */
    public static final class AppendWorker {

        public static void main(String[] args) throws Exception {

            Path file = Path.of(args[0]);
            PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);

            try (PartitionLog log = PartitionLog.open(file, "crash/0", BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS,
                    Clock.systemUTC(), message -> { })) {

                for (long sequence = log.end().nextOffset(); ; sequence++) {
                    PartitionLog.Appended appended = log.append(List.of(record(sequence)));
                    out.println("ack " + appended.baseOffset());
                }
            }
        }
    }

    static RecordInput record(long sequence) {
        return RecordInput.of(("{\"sequence\":" + sequence + ",\"padding\":\"" + "x".repeat((int) (sequence % 200))
                + "\"}").getBytes(StandardCharsets.UTF_8));
    }

    private static List<Long> runAndKill(Path file) throws Exception {

        Process process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"),
                AppendWorker.class.getName(), file.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();

        List<Long> acknowledged = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {

            String line;
            while (acknowledged.size() < ACKNOWLEDGED_BEFORE_KILL && (line = reader.readLine()) != null) {
                acknowledged.add(Long.parseLong(line.substring("ack ".length())));
            }

            // Killed while it is still appending. Acknowledgements
            // printed after the last line read are not checked.
            process.destroyForcibly();
            assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        } finally {
            process.destroyForcibly();
        }

        return acknowledged;
    }

    @Test
    void shouldKeepEveryAcknowledgedRecordWhenTheProcessIsKilled() throws Exception {

        Path file = Files.createFile(temporary.resolve(PartitionLog.FILE_NAME));
        List<String> logs = new CopyOnWriteArrayList<>();
        long expectedNext = 0;

        for (int run = 0; run < 3; run++) {

            List<Long> acknowledged = runAndKill(file);

            assertTrue(acknowledged.size() >= ACKNOWLEDGED_BEFORE_KILL, "run " + run + ": " + acknowledged.size());
            assertEquals(expectedNext, acknowledged.get(0), "run " + run + " resumes after the last record");

            try (PartitionLog restarted = PartitionLog.open(file, "crash/0", BrokerLimits.DEFAULTS,
                    SyncPolicy.ALWAYS, Clock.systemUTC(), logs::add)) {

                assertEquals(PartitionLog.State.AVAILABLE, restarted.state(), logs.toString());

                List<Record> stored = restarted.readCommitted();
                long last = acknowledged.get(acknowledged.size() - 1);

                assertTrue(stored.size() > last, "run " + run + ": " + stored.size() + " <= " + last);

                for (long offset : acknowledged) {
                    assertTrue(stored.get((int) offset).holds(record(offset)), "offset " + offset);
                }

                for (int offset = 0; offset < stored.size(); offset++) {
                    assertEquals(offset, stored.get(offset).offset());
                    assertTrue(stored.get(offset).holds(record(offset)), "offset " + offset);
                }

                expectedNext = restarted.end().nextOffset();
                assertEquals(Files.size(file), restarted.end().position());
            }
        }
    }
}
