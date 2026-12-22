package com.cloudforge.controlplane.provisioning.server;

import com.cloudforge.controlplane.config.ProvisioningProperties.Server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManagedServerSettingsCheckTest {

    private static final String PLATFORM =
            "jdbc:postgresql://127.0.0.1:5433/cloudforge";

    @Test
    void shouldAcceptAnotherServer() {

        assertThatCode(() -> ManagedServerSettingsCheck.check(
                server("127.0.0.1", 5434),
                PLATFORM
        )).doesNotThrowAnyException();

        assertThatCode(() -> ManagedServerSettingsCheck.check(
                server("managed-postgres", 5432),
                "jdbc:postgresql://postgres:5432/cloudforge"
        )).doesNotThrowAnyException();
    }

    @Test
    void shouldRefuseThePlatformServer() {

        assertPlatform(server("127.0.0.1", 5433), PLATFORM);
        assertPlatform(server("LOCALHOST", 5433),
                "jdbc:postgresql://localhost:5433/cloudforge");
        assertPlatform(server("localhost", 5433), PLATFORM);
        assertPlatform(server("127.0.0.1", 5432),
                "jdbc:postgresql://127.0.0.1/cloudforge");
    }

    @Test
    void shouldRefuseAPlatformAddressThatCannotBeCompared() {

        assertThatThrownBy(() -> ManagedServerSettingsCheck.check(
                server("127.0.0.1", 5434),
                "jdbc:postgresql://a:5433,b:5433/cloudforge"
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot be compared");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "-host", "host-", "a b", "host/x", "h;x"})
    void shouldRefuseAnInvalidHost(String host) {
        assertInvalid(new Server(host, 5434, "postgres", "prov", "p"),
                "host");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Postgres", "1db", "db-x", "db;x"})
    void shouldRefuseAnInvalidDatabaseOrUsername(String name) {
        assertInvalid(new Server("127.0.0.1", 5434, name, "prov", "p"),
                "database");
        assertInvalid(new Server("127.0.0.1", 5434, "postgres", name, "p"),
                "username");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void shouldRequireAPassword(String password) {
        assertInvalid(
                new Server("127.0.0.1", 5434, "postgres", "prov", password),
                "password"
        );
    }

    @Test
    void shouldKeepThePasswordOutOfTheTextForm() {

        String text = new Server(
                "127.0.0.1",
                5434,
                "postgres",
                "prov",
                "do-not-print"
        ).toString();

        org.assertj.core.api.Assertions.assertThat(text)
                .doesNotContain("do-not-print")
                .contains("password=<redacted>");
    }

    private static Server server(String host, int port) {
        return new Server(host, port, "postgres", "prov", "secret");
    }

    private static void assertPlatform(Server server, String platform) {
        assertThatThrownBy(() -> ManagedServerSettingsCheck.check(
                server,
                platform
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("platform database");
    }

    private static void assertInvalid(Server server, String name) {
        assertThatThrownBy(() -> ManagedServerSettingsCheck.check(
                server,
                PLATFORM
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("server." + name + " ");
    }
}
