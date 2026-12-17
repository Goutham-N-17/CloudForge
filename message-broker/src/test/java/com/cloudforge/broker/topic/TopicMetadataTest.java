package com.cloudforge.broker.topic;

import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.storage.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TopicMetadataTest {

    private static final UUID FIRST_ID = UUID.fromString("6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10");
    private static final UUID SECOND_ID = UUID.fromString("0b7e4f2c-1a3d-4e5f-8a9b-2c3d4e5f6a7b");

    private static final Instant CREATED = Instant.parse("2026-12-17T10:00:00.123Z");

    private static Topic topic(UUID id, String name, int partitions, String owner) {
        return new Topic(id, new ResourceName(name), partitions, new ResourceName(owner), CREATED);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String valid(String topicFields) {
        return "{\"version\":1,\"topics\":[{" + topicFields + "}]}";
    }

    private static final String FIELDS = "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\","
            + "\"partitions\":4,\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00.123Z\"";

    @Test
    void shouldWriteTopicsSortedByNameInAFixedFormat() {

        byte[] content = TopicMetadata.write(List.of(
                topic(FIRST_ID, "payments", 2, "billing"),
                topic(SECOND_ID, "invoices", 4, "billing")));

        assertEquals("{\"version\":1,\"topics\":["
                + "{\"id\":\"0b7e4f2c-1a3d-4e5f-8a9b-2c3d4e5f6a7b\",\"name\":\"invoices\",\"partitions\":4,"
                + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00.123Z\"},"
                + "{\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"payments\",\"partitions\":2,"
                + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00.123Z\"}]}",
                new String(content, StandardCharsets.UTF_8));
    }

    @Test
    void shouldReadWhatItWrites() throws Exception {

        List<Topic> topics = List.of(
                topic(SECOND_ID, "invoices", 4, "billing"),
                topic(FIRST_ID, "payments", 256, "shipping"));

        assertEquals(topics, TopicMetadata.read(TopicMetadata.write(topics)));
    }

    @Test
    void shouldReadAnEmptyList() throws Exception {
        assertEquals(List.of(), TopicMetadata.read(TopicMetadata.write(List.of())));
        assertEquals(List.of(), TopicMetadata.read(bytes("{\"topics\":[],\"version\":1}")));
    }

    @Test
    void shouldReadAValidTopic() throws Exception {
        assertEquals(List.of(topic(FIRST_ID, "invoices", 4, "billing")), TopicMetadata.read(bytes(valid(FIELDS))));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "null",
            "[]",
            "\"topics\"",
            "{}",
            "{\"version\":1}",
            "{\"topics\":[]}",
            "{\"version\":1,\"topics\":[],\"extra\":true}",
            "{\"version\":1,\"topics\":{}}",
            "{\"version\":1,\"topics\":null}",
            "{\"version\":1,\"topics\":[]} {}",
            "{\"version\":1,\"topics\":[]}x",
            "{\"version\":1,\"version\":1,\"topics\":[]}",
            "{\"version\":1,\"topics\":[",
            "{\"version\":1,\"topics\":[null]}",
            "{\"version\":1,\"topics\":[[]]}",
            "{\"version\":1,\"topics\":[{}]}"
    })
    void shouldRejectAMalformedDocument(String document) {
        assertEquals("The topic metadata is not valid",
                assertThrows(StorageException.class, () -> TopicMetadata.read(bytes(document))).getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "2", "-1", "1.0", "\"1\"", "null", "true", "4294967297"})
    void shouldRejectAnotherVersion(String version) {
        assertEquals("The topic metadata has an unsupported version",
                assertThrows(StorageException.class,
                        () -> TopicMetadata.read(bytes("{\"version\":" + version + ",\"topics\":[]}"))).getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // A field is missing, repeated, unknown or of the wrong type.
            "\"name\":\"invoices\",\"partitions\":4,\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\","
                    + "\"name\":\"invoices\",\"partitions\":4,\"owner\":\"billing\","
                    + "\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\",\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\",\"path\":\"/etc\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\",\"partitions\":\"4\","
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":7,\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":null,\"name\":\"invoices\",\"partitions\":4,\"owner\":\"billing\","
                    + "\"createdAt\":\"2026-12-17T10:00:00Z\"",
            // The identifier is not a UUID in the form the broker writes.
            "\"id\":\"6F0C2A54-8D1E-4C8A-9A51-3F4B2D7E9C10\",\"name\":\"invoices\",\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c1\",\"name\":\"invoices\",\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"1-1-1-1-1\",\"name\":\"invoices\",\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"../../etc\",\"name\":\"invoices\",\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            // The name or owner is not a valid name.
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"../invoices\",\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"Invoices\",\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\",\"partitions\":4,"
                    + "\"owner\":\"\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            // The partition count is outside 1 to 256.
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\",\"partitions\":0,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\",\"partitions\":257,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\",\"partitions\":4.0,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\",\"partitions\":4294967300,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00Z\"",
            // The creation time is not an instant in milliseconds.
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\",\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"yesterday\"",
            "\"id\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"name\":\"invoices\",\"partitions\":4,"
                    + "\"owner\":\"billing\",\"createdAt\":\"2026-12-17T10:00:00.000000001Z\""
    })
    void shouldRejectAnInvalidTopic(String fields) {
        assertEquals("The topic metadata is not valid",
                assertThrows(StorageException.class, () -> TopicMetadata.read(bytes(valid(fields)))).getMessage());
    }

    @Test
    void shouldRejectARepeatedIdentifierOrName() {

        byte[] sameId = TopicMetadata.write(List.of(
                topic(FIRST_ID, "invoices", 4, "billing"),
                topic(FIRST_ID, "payments", 4, "billing")));

        byte[] sameName = ("{\"version\":1,\"topics\":[{" + FIELDS + "},{"
                + FIELDS.replace(FIRST_ID.toString(), SECOND_ID.toString()) + "}]}")
                .getBytes(StandardCharsets.UTF_8);

        assertThrows(StorageException.class, () -> TopicMetadata.read(sameId));
        assertThrows(StorageException.class, () -> TopicMetadata.read(sameName));
    }

    @Test
    void shouldRejectADocumentAboveTheSizeLimit() {

        byte[] large = new byte[TopicMetadata.MAX_BYTES + 1];
        java.util.Arrays.fill(large, (byte) ' ');

        assertEquals("The topic metadata is not valid",
                assertThrows(StorageException.class, () -> TopicMetadata.read(large)).getMessage());
    }

    @Test
    void shouldAcceptOnlyCanonicalIdentifiers() throws Exception {

        assertEquals(FIRST_ID, TopicMetadata.canonicalId(FIRST_ID.toString()));
        assertThrows(StorageException.class, () -> TopicMetadata.canonicalId("not-a-uuid"));
        assertThrows(StorageException.class, () -> TopicMetadata.canonicalId(FIRST_ID.toString().toUpperCase()));
    }
}
