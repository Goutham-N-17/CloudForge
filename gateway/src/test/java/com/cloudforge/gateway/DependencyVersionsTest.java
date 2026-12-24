package com.cloudforge.gateway;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the Jackson version shaded into this executable: 2.21.7 fixed
 * known vulnerabilities, and a change of the Spring Boot parent or of
 * jackson-bom.version must not bring an older one back unnoticed.
 */
class DependencyVersionsTest {

    @Test
    void shouldUsePatchedJackson() {

        com.fasterxml.jackson.core.Version core =
                com.fasterxml.jackson.core.json.PackageVersion.VERSION;
        com.fasterxml.jackson.core.Version databind =
                com.fasterxml.jackson.databind.cfg.PackageVersion.VERSION;

        assertTrue(atLeast(core, 2, 21, 7), "jackson-core " + core);
        assertTrue(atLeast(databind, 2, 21, 7), "jackson-databind " + databind);
    }


    private static boolean atLeast(
            com.fasterxml.jackson.core.Version version,
            int major,
            int minor,
            int patch
    ) {

        if (version.getMajorVersion() != major) {
            return version.getMajorVersion() > major;
        }

        if (version.getMinorVersion() != minor) {
            return version.getMinorVersion() > minor;
        }

        return version.getPatchLevel() >= patch;
    }
}
