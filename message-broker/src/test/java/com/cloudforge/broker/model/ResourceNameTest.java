package com.cloudforge.broker.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceNameTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "a",
            "orders",
            "workload.events",
            "billing_v2",
            "audit-log-2026",
            "a0123456789012345678901234567890123456789012345678901234567890b"
    })
    void shouldAcceptValidNames(String value) {

        assertTrue(ResourceName.isValid(value));
        assertEquals(value, new ResourceName(value).value());
        assertEquals(Optional.of(new ResourceName(value)), ResourceName.parse(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            ".",
            "..",
            "../orders",
            "orders/../x",
            "a/b",
            "a\\b",
            "/orders",
            "a..b",
            "Orders",
            "1orders",
            "_orders",
            "-orders",
            ".orders",
            "orders events",
            "orders%2f",
            "orders\u0000",
            "ordérs",
            "a01234567890123456789012345678901234567890123456789012345678901bc"
    })
    void shouldRejectInvalidAndPathLikeNames(String value) {

        assertFalse(ResourceName.isValid(value));
        assertEquals(Optional.empty(), ResourceName.parse(value));
        assertThrows(IllegalArgumentException.class, () -> new ResourceName(value));
    }

    @Test
    void shouldRejectNull() {

        assertFalse(ResourceName.isValid(null));
        assertEquals(Optional.empty(), ResourceName.parse(null));
        assertThrows(NullPointerException.class, () -> new ResourceName(null));
    }

    @Test
    void shouldAllowSixtyThreeCharactersOnly() {

        assertTrue(ResourceName.isValid("a".repeat(ResourceName.MAX_LENGTH)));
        assertFalse(ResourceName.isValid("a".repeat(ResourceName.MAX_LENGTH + 1)));
    }

    @Test
    void shouldCompareAndPrintTheValue() {

        assertTrue(new ResourceName("alpha").compareTo(new ResourceName("beta")) < 0);
        assertEquals("alpha", new ResourceName("alpha").toString());
    }
}
