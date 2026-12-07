package com.cloudforge.agent.identity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;

import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class SecureAgentDirectoryTest {

    @TempDir
    Path temporaryDirectory;

    private Path agentDirectory() {

        return temporaryDirectory.resolve("agent");
    }

    private Path createDirectory(
            Path path,
            String permissions
    ) throws IOException {

        Path directory = Files.createDirectory(path);

        Files.setPosixFilePermissions(
                directory,
                PosixFilePermissions.fromString(
                        permissions
                )
        );

        return directory;
    }

    @Test
    void shouldCreatePrivateAgentDirectory()
            throws IOException {

        Path directory =
                SecureAgentDirectory.prepare(
                        agentDirectory()
                );

        assertEquals(agentDirectory(), directory);

        assertTrue(
                Files.isDirectory(
                        directory,
                        LinkOption.NOFOLLOW_LINKS
                )
        );

        assertEquals(
                PosixFilePermissions.fromString(
                        "rwx------"
                ),
                Files.getPosixFilePermissions(directory)
        );
    }

    @Test
    void shouldReuseExistingPrivateDirectory()
            throws IOException {

        Path first =
                SecureAgentDirectory.prepare(
                        agentDirectory()
                );

        Path second =
                SecureAgentDirectory.prepare(
                        agentDirectory()
                );

        assertEquals(first, second);
    }

    @Test
    void shouldPreserveExistingDirectoryContents()
            throws IOException {

        Path directory =
                SecureAgentDirectory.prepare(
                        agentDirectory()
                );

        Path existingFile =
                directory.resolve("existing.txt");

        Files.writeString(existingFile, "preserve");

        SecureAgentDirectory.prepare(directory);

        assertEquals(
                "preserve",
                Files.readString(existingFile)
        );
    }

    @Test
    void shouldAssignCurrentUserAsOwner()
            throws IOException {

        Path directory =
                SecureAgentDirectory.prepare(
                        agentDirectory()
                );

        var expectedOwner =
                directory.getFileSystem()
                        .getUserPrincipalLookupService()
                        .lookupPrincipalByName(
                                System.getProperty("user.name")
                        );

        assertEquals(
                expectedOwner,
                Files.getOwner(directory)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "rwxr-xr-x",
            "rwxrwx---",
            "rwx------",
            "rwxrwxrwx",
            "r-x------",
            "rw-------",
            "---------"
    })
    void shouldEnforceExactPrivatePermissions(
            String permissions
    ) throws IOException {

        Path directory = createDirectory(
                agentDirectory(),
                permissions
        );

        try {

            if ("rwx------".equals(permissions)) {

                assertEquals(
                        directory,
                        SecureAgentDirectory.prepare(directory)
                );

            } else {

                assertThrows(
                        IOException.class,
                        () -> SecureAgentDirectory.prepare(
                                directory
                        )
                );
            }

            assertEquals(
                    PosixFilePermissions.fromString(
                            permissions
                    ),
                    Files.getPosixFilePermissions(
                            directory,
                            LinkOption.NOFOLLOW_LINKS
                    )
            );

        } finally {

            // Permit JUnit temporary directory cleanup.

            Files.setPosixFilePermissions(
                    directory,
                    PosixFilePermissions.fromString(
                            "rwx------"
                    )
            );
        }
    }

    @Test
    void shouldRejectRegularFile()
            throws IOException {

        Files.writeString(
                agentDirectory(),
                "not a directory"
        );

        assertThrows(
                IOException.class,
                () -> SecureAgentDirectory.prepare(
                        agentDirectory()
                )
        );

        assertTrue(
                Files.isRegularFile(agentDirectory())
        );
    }

    @Test
    void shouldRejectSymbolicLinkToDirectory()
            throws IOException {

        Path target = createDirectory(
                temporaryDirectory.resolve("target"),
                "rwx------"
        );

        Files.createSymbolicLink(
                agentDirectory(),
                target
        );

        assertThrows(
                IOException.class,
                () -> SecureAgentDirectory.prepare(
                        agentDirectory()
                )
        );

        assertTrue(
                Files.isSymbolicLink(agentDirectory())
        );
    }

    @Test
    void shouldRejectDanglingSymbolicLink()
            throws IOException {

        Files.createSymbolicLink(
                agentDirectory(),
                temporaryDirectory.resolve("missing")
        );

        assertThrows(
                IOException.class,
                () -> SecureAgentDirectory.prepare(
                        agentDirectory()
                )
        );
    }

    @Test
    void shouldRejectSymbolicLinkInParentPath()
            throws IOException {

        Path target = createDirectory(
                temporaryDirectory.resolve("target"),
                "rwx------"
        );

        Path link = temporaryDirectory.resolve("link");

        Files.createSymbolicLink(link, target);

        assertThrows(
                IOException.class,
                () -> SecureAgentDirectory.prepare(
                        link.resolve("agent")
                )
        );

        assertFalse(
                Files.exists(target.resolve("agent"))
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "rwxrwx---",
            "rwx---rwx",
            "rwxrwxrwx"
    })
    void shouldRejectWritableParent(
            String permissions
    ) throws IOException {

        Path parent = createDirectory(
                temporaryDirectory.resolve("parent"),
                permissions
        );

        try {

            assertThrows(
                    IOException.class,
                    () -> SecureAgentDirectory.prepare(
                            parent.resolve("agent")
                    )
            );

            assertFalse(
                    Files.exists(parent.resolve("agent"))
            );

        } finally {

            Files.setPosixFilePermissions(
                    parent,
                    PosixFilePermissions.fromString(
                            "rwx------"
                    )
            );
        }
    }

    @Test
    void shouldAcceptNonWritableSharedParent()
            throws IOException {

        Path parent = createDirectory(
                temporaryDirectory.resolve("parent"),
                "rwxr-xr-x"
        );

        Path directory = parent.resolve("agent");

        assertEquals(
                directory,
                SecureAgentDirectory.prepare(directory)
        );
    }

    @Test
    void shouldRejectMissingCustomParent() {

        Path directory =
                temporaryDirectory
                        .resolve("missing-parent")
                        .resolve("agent");

        assertThrows(
                IOException.class,
                () -> SecureAgentDirectory.prepare(directory)
        );

        assertFalse(
                Files.exists(directory.getParent())
        );
    }

    @Test
    void shouldRejectRelativePath() {

        assertThrows(
                IOException.class,
                () -> SecureAgentDirectory.prepare(
                        Path.of("relative-agent")
                )
        );
    }

    @Test
    void shouldRejectNullPath() {

        assertThrows(
                IOException.class,
                () -> SecureAgentDirectory.prepare(null)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/mnt/c/cloudforge/agent",
            "/mnt/d/cloudforge/agent",
            "/mnt/agent",
            "/"
    })
    void shouldRejectUnsupportedLocation(
            String location
    ) {

        assertThrows(
                IOException.class,
                () -> SecureAgentDirectory.prepare(
                        Path.of(location)
                )
        );
    }

    @Test
    void shouldNormalizeDirectoryPath()
            throws IOException {

        Path directory =
                temporaryDirectory
                        .resolve("unused")
                        .resolve("..")
                        .resolve("agent");

        assertEquals(
                agentDirectory(),
                SecureAgentDirectory.prepare(directory)
        );
    }

    @Test
    void shouldSynchronizeDirectory()
            throws IOException {

        Path directory =
                SecureAgentDirectory.prepare(
                        agentDirectory()
                );

        assertDoesNotThrow(
                () -> SecureAgentDirectory.forceDirectory(
                        directory
                )
        );
    }

    @Test
    void shouldSanitizeDirectoryFailure()
            throws IOException {

        Path directory =
                temporaryDirectory.resolve(
                        "fictional-sensitive-path"
                );

        Files.writeString(directory, "invalid");

        IOException exception =
                assertThrows(
                        IOException.class,
                        () -> SecureAgentDirectory.prepare(
                                directory
                        )
                );

        assertEquals(
                "Unable to prepare secure Agent directory",
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertFalse(
                exception.toString().contains(
                        "fictional-sensitive-path"
                )
        );
    }
}