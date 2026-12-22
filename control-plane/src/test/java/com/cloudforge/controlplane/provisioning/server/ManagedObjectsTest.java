package com.cloudforge.controlplane.provisioning.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManagedObjectsTest {

    private static final UUID ID =
            UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");

    private static final String SUFFIX = "0f8fad5bd9cb469fa16570867728950e";

    @Test
    void shouldAcceptTheGeneratedNames() {

        ManagedObjects objects = new ManagedObjects(
                ID,
                "cfdb_" + SUFFIX,
                "cfrole_" + SUFFIX
        );

        assertThat(objects.quotedDatabase())
                .isEqualTo("\"cfdb_" + SUFFIX + "\"");
        assertThat(objects.quotedRole())
                .isEqualTo("\"cfrole_" + SUFFIX + "\"");
        assertThat(objects.marker())
                .isEqualTo("cloudforge:managed-database:" + ID);
        assertThat(objects.lockKey())
                .isEqualTo(ID.getMostSignificantBits()
                        ^ ID.getLeastSignificantBits());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "cfdb_00000000000000000000000000000000",
            "cfdb_" + SUFFIX + "x",
            "CFDB_" + SUFFIX,
            "cfdb_0F8FAD5BD9CB469FA16570867728950E",
            "postgres",
            "cfdb_" + SUFFIX + "\"; DROP DATABASE postgres; --",
            ""
    })
    void shouldRefuseADatabaseNameThatWasNotGenerated(String name) {

        assertThatThrownBy(() -> new ManagedObjects(
                ID,
                name,
                "cfrole_" + SUFFIX
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "cfrole_00000000000000000000000000000000",
            "cfdb_" + SUFFIX,
            "cloudforge_provisioner",
            "postgres",
            "cfrole_" + SUFFIX + " SUPERUSER"
    })
    void shouldRefuseARoleNameThatWasNotGenerated(String name) {

        assertThatThrownBy(() -> new ManagedObjects(
                ID,
                "cfdb_" + SUFFIX,
                name
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRefuseMissingValues() {

        assertThatThrownBy(() -> new ManagedObjects(
                null,
                "cfdb_" + SUFFIX,
                "cfrole_" + SUFFIX
        )).isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> new ManagedObjects(
                ID,
                null,
                "cfrole_" + SUFFIX
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new ManagedObjects(
                ID,
                "cfdb_" + SUFFIX,
                null
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldKeepServerTextOutOfTheMessage() {

        ManagedServerException failure = new ManagedServerException(
                ManagedServerException.Reason.SERVER_ERROR,
                "42501"
        );

        assertThat(failure.getMessage())
                .isEqualTo("SERVER_ERROR, SQL state 42501");
        assertThat(new ManagedServerException(
                ManagedServerException.Reason.OPERATION_BUSY
        ).getMessage()).isEqualTo("OPERATION_BUSY");
        assertThat(ManagedServerException.Reason.UNEXPECTED_OBJECT
                .isRetryable()).isFalse();
        assertThat(ManagedServerException.Reason.SERVER_UNAVAILABLE
                .isRetryable()).isTrue();
    }
}
