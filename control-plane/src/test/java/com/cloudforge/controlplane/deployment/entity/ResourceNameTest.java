package com.cloudforge.controlplane.deployment.entity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceNameTest {

    private static final Instant NOW =
            Instant.parse("2026-12-14T10:00:00Z");

    @ParameterizedTest
    @ValueSource(strings = {
            "a",
            "7",
            "web",
            "web-1",
            "a--b",
            "0123456789012345678901234567890123456789"
                    + "01234567890123456789012"
    })
    void shouldAcceptValidName(String name) {
        assertTrue(ResourceName.isValid(name));
        assertEquals(name, ResourceName.require(name));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "Web",
            "-web",
            "web-",
            "web_1",
            "web.1",
            "web 1",
            "web\n",
            "wéb",
            "0123456789012345678901234567890123456789"
                    + "012345678901234567890123"
    })
    void shouldRejectInvalidName(String name) {
        assertFalse(ResourceName.isValid(name));
    }

    @Test
    void shouldValidateNamesOfProjectsAndApplications() {

        Project project = new Project("shop", NOW);

        assertEquals("shop", project.getName());
        assertEquals(
                "web",
                new Application(project, "web", NOW).getName()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new Project("Shop", NOW)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> new Application(project, "web/1", NOW)
        );
    }
}
