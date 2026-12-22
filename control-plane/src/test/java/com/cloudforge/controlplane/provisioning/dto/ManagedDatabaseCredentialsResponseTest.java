package com.cloudforge.controlplane.provisioning.dto;

import com.cloudforge.controlplane.security.SecretGenerator;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ManagedDatabaseCredentialsResponseTest {

    @Test
    void shouldLeaveThePasswordOutOfItsText() {

        String password = new SecretGenerator().generateSecret();
        UUID id = UUID.randomUUID();

        ManagedDatabaseCredentialsResponse response =
                new ManagedDatabaseCredentialsResponse(
                        id,
                        "127.0.0.1",
                        5434,
                        "cfdb_x",
                        "cfrole_x",
                        password,
                        Instant.parse("2026-12-22T06:00:05Z")
                );

        assertThat(response.toString())
                .doesNotContain(password)
                .contains("password=[REDACTED]")
                .contains(id.toString())
                .contains("username=cfrole_x");
        assertThat(response.password()).isEqualTo(password);
    }
}
