package com.cloudforge.broker.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AtomicFilesTest {

    @TempDir
    Path directory;

    private List<String> entries() throws Exception {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void shouldWriteANewPrivateFile() throws Exception {

        Path target = directory.resolve("topics.json");

        AtomicFiles.write(target, "{}".getBytes(StandardCharsets.UTF_8));

        assertEquals("{}", Files.readString(target));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(target)));
        assertEquals(List.of("topics.json"), entries());
    }

    @Test
    void shouldReplaceTheContentInOneStep() throws Exception {

        Path target = directory.resolve("topics.json");

        AtomicFiles.write(target, "first content that is longer".getBytes(StandardCharsets.UTF_8));
        AtomicFiles.write(target, "second".getBytes(StandardCharsets.UTF_8));

        assertEquals("second", Files.readString(target));
        assertEquals(List.of("topics.json"), entries());
    }

    @Test
    void shouldReplaceATemporaryFileLeftByACrash() throws Exception {

        Path target = directory.resolve("topics.json");
        Files.writeString(directory.resolve("topics.json" + AtomicFiles.TEMPORARY_SUFFIX), "half written and long");

        AtomicFiles.write(target, "new".getBytes(StandardCharsets.UTF_8));

        assertEquals("new", Files.readString(target));
        assertEquals(List.of("topics.json"), entries());
    }

    @Test
    void shouldWriteEmptyContent() throws Exception {

        Path target = directory.resolve("empty");

        AtomicFiles.write(target, new byte[0]);

        assertEquals(0, Files.size(target));
    }

    @Test
    void shouldRequireItsArguments() {

        assertThrows(NullPointerException.class, () -> AtomicFiles.write(null, new byte[0]));
        assertThrows(NullPointerException.class, () -> AtomicFiles.write(directory.resolve("x"), null));
    }
}
