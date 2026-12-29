package com.cloudforge.agent;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentVersionTest {

        @Test
        void reportsTheVersionOfTheBuild() {

                String expected = System.getProperty("cloudforge.expected.version");

                assertNotNull(expected, "cloudforge.expected.version is set by the Maven build");
                assertFalse(expected.isBlank());
                assertEquals(expected, AgentVersion.current());
        }

        @Test
        void theBuildFillsTheResource() {

                assertNotNull(AgentVersion.class.getResource(AgentVersion.RESOURCE));
                assertFalse(AgentVersion.current().contains("@"));
                assertFalse(AgentVersion.current().equals(AgentVersion.UNKNOWN));
        }

        @Test
        void readsTheVersionEntry() {

                assertEquals("9.8.7", AgentVersion.load(text("version= 9.8.7 \n")));
        }

        @Test
        void reportsUnknownWithoutTheResource() {

                assertEquals(AgentVersion.UNKNOWN, AgentVersion.load(null));
        }

        @Test
        void reportsUnknownForAnUnfilteredOrEmptyVersion() {

                assertEquals(AgentVersion.UNKNOWN, AgentVersion.load(text("version=@project.version@\n")));
                assertEquals(AgentVersion.UNKNOWN, AgentVersion.load(text("version=\n")));
                assertEquals(AgentVersion.UNKNOWN, AgentVersion.load(text("other=1\n")));
        }

        @Test
        void failsWhenTheResourceCannotBeRead() {

                InputStream broken = new InputStream() {

                        @Override
                        public int read() throws IOException {

                                throw new IOException("unreadable");
                        }
                };

                assertThrows(UncheckedIOException.class, () -> AgentVersion.load(broken));
        }

        private static InputStream text(String content) {

                return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
        }
}
