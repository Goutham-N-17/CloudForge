package com.cloudforge.common.workload;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ImageReferenceTest {

    private static final String DIGEST =
            "@sha256:" + "0123456789abcdef".repeat(4);

    @ParameterizedTest
    @ValueSource(strings = {
            "nginx:alpine",
            "nginx:1.25",
            "library/nginx:1.27.3-alpine",
            "ghcr.io/example-org/my_app:v1",
            "registry.example.com:5000/team/app:2026.12",
            "localhost:5000/app__web:_internal",
            "app:UPPER-tag_1"
    })
    void shouldAcceptTaggedReference(String value) {
        assertEquals(value, new ImageReference(value).value());
        assertEquals(value, new ImageReference(value).toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nginx",
            "nginx:alpine",
            "ghcr.io/example-org/app"
    })
    void shouldAcceptDigestReference(String name) {
        String value = name + DIGEST;
        assertEquals(value, new ImageReference(value).value());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // Neither a tag nor a digest
            "nginx",
            "ghcr.io/example-org/app",
            "localhost:5000/app",

            // Malformed structure
            "",
            " ",
            ":alpine",
            "nginx:",
            "nginx:.hidden",
            "/nginx:alpine",
            "nginx//app:1",
            "Nginx:alpine",
            "nginx:alpine@sha256:abc",
            "nginx@md5:0123456789abcdef",
            "http://example.com/nginx:alpine",
            "../nginx:alpine",

            // Option and shell injection
            "-v:alpine",
            "--privileged",
            "--volume=/:/host",
            "nginx:alpine --privileged",
            "nginx:alpine;id",
            "nginx:alpine&&id",
            "nginx:alpine|id",
            "nginx:$(id)",
            "nginx:`id`",
            "nginx:alpine\n--privileged",
            "nginx:alpine\n",
            "\tnginx:alpine",
            "nginx:alpine\0",

            // Cyrillic letter that looks like a Latin "x"
            "nginх:alpine"
    })
    void shouldRejectUnsafeOrAmbiguousReference(String value) {

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> new ImageReference(value)
        );

        // Untrusted input must not be echoed into logs.
        assertEquals(
                "Invalid container image reference",
                exception.getMessage()
        );
    }

    @Test
    void shouldEnforceMaximumLength() {

        String longest = "a".repeat(
                ImageReference.MAX_LENGTH - ":1".length()
        ) + ":1";

        assertEquals(
                longest,
                new ImageReference(longest).value()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ImageReference("a" + longest)
        );
    }

    @Test
    void shouldRequireValue() {
        assertThrows(
                NullPointerException.class,
                () -> new ImageReference(null)
        );
    }
}
