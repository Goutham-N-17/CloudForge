package com.cloudforge.controlplane.provisioning.server;

import com.cloudforge.controlplane.security.SecretGenerator;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The verifier sent instead of a password. That PostgreSQL accepts
 * it is shown by PostgresManagedServerCredentialsIntegrationTest.
 */
class PostgresManagedServerVerifierTest {

    private final String password = new SecretGenerator().generateSecret();

    @Test
    void shouldSendOnlyAVerifierWithARandomSalt() {

        String first = PostgresManagedServer.verifier(password.toCharArray());
        String second = PostgresManagedServer.verifier(password.toCharArray());

        for (String verifier : new String[] {first, second}) {
            assertThat(verifier)
                    .matches("SCRAM-SHA-256\\$4096:[A-Za-z0-9+/=]+"
                            + "\\$[A-Za-z0-9+/=]+:[A-Za-z0-9+/=]+")
                    .doesNotContain(password)
                    .doesNotContain("'");
        }

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void shouldLeaveThePasswordOfTheCallerAsItWas() {

        char[] given = password.toCharArray();

        PostgresManagedServer.verifier(given);

        assertThat(given).isEqualTo(password.toCharArray());
    }

    @Test
    void shouldRefuseAnEmptyPassword() {

        char[] empty = new char[0];

        assertThatThrownBy(() -> PostgresManagedServer.verifier(empty))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A password cannot be empty");
        assertThat(Arrays.equals(empty, new char[0])).isTrue();
    }
}
