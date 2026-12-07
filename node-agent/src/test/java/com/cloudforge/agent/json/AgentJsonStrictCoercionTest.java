package com.cloudforge.agent.json;

import com.cloudforge.common.enums.NodeStatus;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class AgentJsonStrictCoercionTest {

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    // ==========================================
    // Independent test DTOs
    // ==========================================

    record IntegerPayload(int value) {
    }

    record LongPayload(long value) {
    }

    record NullableIntegerPayload(Integer value) {
    }

    record TextPayload(String value) {
    }

    record StatusPayload(NodeStatus value) {
    }

    record BooleanPayload(boolean value) {
    }

    record TimestampPayload(Instant value) {
    }

    record OptionalPayload(
            String name,
            Long capacity
    ) {
    }

    // ==========================================
    // Reusable JSON helpers
    // ==========================================

    private static String json(String rawValue) {

        return "{\"value\":" + rawValue + "}";
    }

    private void assertRejected(
            String body,
            Class<?> targetType
    ) {

        assertThrows(
                JsonProcessingException.class,

                () -> mapper.readValue(
                        body,
                        targetType
                )
        );
    }

    // ==========================================
    // Valid integer values
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1,
            10,
            Integer.MAX_VALUE
    })
    void shouldAcceptValidIntegers(int value)
            throws JsonProcessingException {

        IntegerPayload payload =
                mapper.readValue(
                        json(Integer.toString(value)),
                        IntegerPayload.class
                );

        assertEquals(
                value,
                payload.value()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            Long.MIN_VALUE,
            -1L,
            0L,
            1L,
            2147483648L,
            Long.MAX_VALUE
    })
    void shouldAcceptValidLongValues(long value)
            throws JsonProcessingException {

        LongPayload payload =
                mapper.readValue(
                        json(Long.toString(value)),
                        LongPayload.class
                );

        assertEquals(
                value,
                payload.value()
        );
    }

    // ==========================================
    // Reject integer coercion
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "\"1\"",
            "\"10\"",
            "\"-1\"",
            "\"\"",
            "\" \"",
            "\"null\"",
            "1.0",
            "1.9",
            "1e0",
            "true",
            "false",
            "[]",
            "{}",
            "null"
    })
    void shouldRejectInvalidPrimitiveIntegerTypes(
            String rawValue
    ) {

        assertRejected(
                json(rawValue),
                IntegerPayload.class
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"1\"",
            "\"10\"",
            "\"\"",
            "\" \"",
            "1.0",
            "1.9",
            "1e0",
            "true",
            "false",
            "[]",
            "{}",
            "null"
    })
    void shouldRejectInvalidPrimitiveLongTypes(
            String rawValue
    ) {

        assertRejected(
                json(rawValue),
                LongPayload.class
        );
    }

    // ==========================================
    // Numeric overflow protection
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "2147483648",
            "-2147483649",
            "9223372036854775807"
    })
    void shouldRejectIntegerOverflow(
            String rawValue
    ) {

        assertRejected(
                json(rawValue),
                IntegerPayload.class
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "9223372036854775808",
            "-9223372036854775809"
    })
    void shouldRejectLongOverflow(
            String rawValue
    ) {

        assertRejected(
                json(rawValue),
                LongPayload.class
        );
    }

    // ==========================================
    // Nullable wrapper values
    // ==========================================

    @Test
    void shouldAcceptNullWrapperInteger()
            throws JsonProcessingException {

        NullableIntegerPayload payload =
                mapper.readValue(
                        json("null"),
                        NullableIntegerPayload.class
                );

        assertNull(
                payload.value()
        );
    }

    @Test
    void shouldAcceptMissingNullableInteger()
            throws JsonProcessingException {

        NullableIntegerPayload payload =
                mapper.readValue(
                        "{}",
                        NullableIntegerPayload.class
                );

        assertNull(
                payload.value()
        );
    }

    @Test
    void shouldAcceptValidWrapperInteger()
            throws JsonProcessingException {

        NullableIntegerPayload payload =
                mapper.readValue(
                        json("10"),
                        NullableIntegerPayload.class
                );

        assertEquals(
                Integer.valueOf(10),
                payload.value()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"10\"",
            "\"\"",
            "\" \"",
            "10.0",
            "10.9",
            "true",
            "false",
            "[]",
            "{}"
    })
    void shouldRejectInvalidWrapperIntegerTypes(
            String rawValue
    ) {

        assertRejected(
                json(rawValue),
                NullableIntegerPayload.class
        );
    }

    // ==========================================
    // Strict text values
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "cloudforge-node-01",
            "123",
            "true",
            "REGISTERING"
    })
    void shouldPreserveValidTextValues(
            String value
    ) throws JsonProcessingException {

        String body =
                mapper.writeValueAsString(
                        new TextPayload(value)
                );

        TextPayload payload =
                mapper.readValue(
                        body,
                        TextPayload.class
                );

        assertEquals(
                value,
                payload.value()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "123",
            "-1",
            "1.0",
            "1.9",
            "true",
            "false",
            "[]",
            "{}"
    })
    void shouldRejectNonTextValuesForStrings(
            String rawValue
    ) {

        assertRejected(
                json(rawValue),
                TextPayload.class
        );
    }

    @Test
    void shouldAcceptNullTextValue()
            throws JsonProcessingException {

        TextPayload payload =
                mapper.readValue(
                        json("null"),
                        TextPayload.class
                );

        assertNull(
                payload.value()
        );
    }

    // ==========================================
    // Valid enum values
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "REGISTERING",
            "READY",
            "SUSPECT",
            "UNREACHABLE",
            "DRAINING",
            "DISABLED",
            "REMOVED"
    })
    void shouldAcceptExactEnumNames(
            String status
    ) throws JsonProcessingException {

        StatusPayload payload =
                mapper.readValue(
                        json("\"" + status + "\""),
                        StatusPayload.class
                );

        assertEquals(
                NodeStatus.valueOf(status),
                payload.value()
        );
    }

    // ==========================================
    // Invalid enum representations
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "1",
            "2",
            "3",
            "4",
            "5",
            "6",
            "-1",
            "100"
    })
    void shouldRejectNumericEnumOrdinals(
            String rawValue
    ) {

        assertRejected(
                json(rawValue),
                StatusPayload.class
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "registering",
            "Registering",
            "ready",
            "Ready",
            "unknown",
            "UNKNOWN",
            "",
            "0",
            "1"
    })
    void shouldRejectInvalidEnumStrings(
            String value
    ) {

        assertRejected(
                json("\"" + value + "\""),
                StatusPayload.class
        );
    }

    // ==========================================
    // Boolean validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(booleans = {
            true,
            false
    })
    void shouldAcceptValidBooleanValues(
            boolean value
    ) throws JsonProcessingException {

        BooleanPayload payload =
                mapper.readValue(
                        json(Boolean.toString(value)),
                        BooleanPayload.class
                );

        assertEquals(
                value,
                payload.value()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"true\"",
            "\"false\"",
            "\"\"",
            "0",
            "1",
            "1.0",
            "null",
            "[]",
            "{}"
    })
    void shouldRejectInvalidBooleanTypes(
            String rawValue
    ) {

        assertRejected(
                json(rawValue),
                BooleanPayload.class
        );
    }

    // ==========================================
    // Structural JSON validation
    // ==========================================

    @Test
    void shouldRejectUnknownProperty() {

        assertRejected(
                """
                {
                    "value": 10,
                    "unknown": 20
                }
                """,
                IntegerPayload.class
        );
    }

    @Test
    void shouldRejectDuplicateProperties() {

        assertRejected(
                """
                {
                    "value": 10,
                    "value": 20
                }
                """,
                IntegerPayload.class
        );
    }

    @Test
    void shouldRejectTrailingJsonObject() {

        assertRejected(
                "{\"value\":10} {\"value\":20}",
                IntegerPayload.class
        );
    }

    @Test
    void shouldRejectMalformedJson() {

        assertRejected(
                "{\"value\":10",
                IntegerPayload.class
        );
    }

    // ==========================================
    // Optional DTO properties
    // ==========================================

    @Test
    void shouldPreserveOptionalNullProperties()
            throws JsonProcessingException {

        OptionalPayload payload =
                mapper.readValue(
                        """
                        {
                            "name": null,
                            "capacity": null
                        }
                        """,
                        OptionalPayload.class
                );

        assertNull(payload.name());

        assertNull(payload.capacity());
    }

    @Test
    void shouldPermitMissingOptionalProperties()
            throws JsonProcessingException {

        OptionalPayload payload =
                mapper.readValue(
                        "{}",
                        OptionalPayload.class
                );

        assertNull(payload.name());

        assertNull(payload.capacity());
    }

    // ==========================================
    // Java time compatibility
    // ==========================================

    @Test
    void shouldSerializeInstantAsIso8601Text()
            throws JsonProcessingException {

        Instant instant =
                Instant.parse(
                        "2026-12-05T06:00:00Z"
                );

        String body =
                mapper.writeValueAsString(
                        new TimestampPayload(instant)
                );

        assertEquals(
                instant.toString(),

                mapper.readTree(body)
                        .get("value")
                        .textValue()
        );
    }

    @Test
    void shouldDeserializeIso8601Instant()
            throws JsonProcessingException {

        String timestamp =
                "2026-12-05T06:00:00.123456Z";

        TimestampPayload payload =
                mapper.readValue(
                        json("\"" + timestamp + "\""),
                        TimestampPayload.class
                );

        assertEquals(
                Instant.parse(timestamp),
                payload.value()
        );
    }

    // ==========================================
    // Parser diagnostic configuration
    // ==========================================

    @Test
    void shouldDisableSourceInParserLocations() {

        assertFalse(
                mapper.getFactory().isEnabled(
                        StreamReadFeature
                                .INCLUDE_SOURCE_IN_LOCATION
                                .mappedFeature()
                )
        );
    }
}