package com.cloudforge.agent;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

/**
 * The version of this Agent build, written by Maven into
 * agent-version.properties, so that a release never reports the
 * version of an earlier one.
 */
public final class AgentVersion {

        static final String RESOURCE = "agent-version.properties";

        static final String UNKNOWN = "unknown";

        private static final String CURRENT = load(
                        AgentVersion.class.getResourceAsStream(RESOURCE));

        private AgentVersion() {
        }

        /** The version of this build, or "unknown" when it was built without Maven. */
        public static String current() {

                return CURRENT;
        }

        static String load(InputStream resource) {

                if (resource == null) {

                        return UNKNOWN;
                }

                Properties properties = new Properties();

                try (resource) {

                        properties.load(resource);

                } catch (IOException exception) {

                        throw new UncheckedIOException(
                                        "The Agent version could not be read",
                                        exception);
                }

                String version = properties.getProperty("version", "").strip();

                // Unfiltered (@project.version@) or empty: not a Maven build.
                if (version.isEmpty() || version.contains("@")) {

                        return UNKNOWN;
                }

                return version;
        }
}
