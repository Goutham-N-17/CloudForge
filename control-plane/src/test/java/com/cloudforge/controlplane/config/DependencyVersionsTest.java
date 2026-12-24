package com.cloudforge.controlplane.config;

import com.fasterxml.jackson.core.Version;
import org.apache.catalina.util.ServerInfo;
import org.apache.logging.log4j.LogManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.postgresql.util.DriverInfo;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the dependency versions that fixed known vulnerabilities, so a
 * change of the Spring Boot parent or of a version property cannot bring
 * a vulnerable version back unnoticed.
 */
class DependencyVersionsTest {

    @Test
    @DisplayName("Embedded Tomcat must be 10.1.62 or later")
    void shouldUsePatchedTomcat() {

        // For example 10.1.62.0
        assertThat(atLeast(ServerInfo.getServerNumber(), 10, 1, 62))
                .as("Tomcat %s", ServerInfo.getServerNumber())
                .isTrue();
    }


    @Test
    @DisplayName("PostgreSQL JDBC driver must be 42.7.12 or later")
    void shouldUsePatchedPostgresqlDriver() throws ReflectiveOperationException {

        // Read from the loaded class: the compiler would copy the
        // constant of the driver this test was compiled against.
        String version = (String) DriverInfo.class
                .getField("DRIVER_VERSION")
                .get(null);

        assertThat(atLeast(version, 42, 7, 12))
                .as("PostgreSQL JDBC %s", version)
                .isTrue();
    }


    @Test
    @DisplayName("Jackson core and databind must be 2.21.7 or later")
    void shouldUsePatchedJackson() {

        assertThat(atLeast(com.fasterxml.jackson.core.json.PackageVersion.VERSION, 2, 21, 7))
                .as("jackson-core %s", com.fasterxml.jackson.core.json.PackageVersion.VERSION)
                .isTrue();

        assertThat(atLeast(com.fasterxml.jackson.databind.cfg.PackageVersion.VERSION, 2, 21, 7))
                .as("jackson-databind %s", com.fasterxml.jackson.databind.cfg.PackageVersion.VERSION)
                .isTrue();
    }


    @Test
    @DisplayName("Log4j API of the logging bridge must be 2.25.5 or later")
    void shouldUsePatchedLog4jApi() throws IOException {

        Properties properties = new Properties();

        try (InputStream in = LogManager.class.getResourceAsStream(
                "/META-INF/maven/org.apache.logging.log4j/log4j-api/pom.properties")) {

            assertThat(in).as("log4j-api pom.properties").isNotNull();
            properties.load(in);
        }

        String version = properties.getProperty("version");

        assertThat(atLeast(version, 2, 25, 5))
                .as("log4j-api %s", version)
                .isTrue();
    }


    private static boolean atLeast(Version version, int... minimum) {

        return compare(
                new int[] {version.getMajorVersion(), version.getMinorVersion(), version.getPatchLevel()},
                minimum
        ) >= 0;
    }


    private static boolean atLeast(String version, int... minimum) {

        int[] parts = Arrays.stream(version.split("[.-]"))
                .limit(minimum.length)
                .mapToInt(Integer::parseInt)
                .toArray();

        return compare(parts, minimum) >= 0;
    }


    private static int compare(int[] actual, int[] minimum) {

        for (int i = 0; i < minimum.length; i++) {

            int part = i < actual.length ? actual[i] : 0;

            if (part != minimum[i]) {
                return Integer.compare(part, minimum[i]);
            }
        }

        return 0;
    }
}
