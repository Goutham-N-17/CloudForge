package com.cloudforge.agent.identity;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;

import java.util.Set;

final class SecureAgentDirectory {

    private static final Set<PosixFilePermission> PRIVATE_PERMISSIONS =
            Set.copyOf(
                    PosixFilePermissions.fromString("rwx------")
            );

    private SecureAgentDirectory() {
    }

    static Path prepare(Path agentHome) throws IOException {

        if (agentHome == null || !agentHome.isAbsolute()) {

            throw new IOException(
                    "Agent directory must be an absolute path"
            );
        }

        Path directory = agentHome.normalize();

        if (directory.startsWith(Path.of("/mnt"))
                || directory.getParent() == null) {

            throw new IOException(
                    "Unsupported Agent directory location"
            );
        }

        try {

            if (!directory.getFileSystem()
                    .supportedFileAttributeViews()
                    .contains("posix")) {

                throw new IOException(
                        "POSIX filesystem permissions are required"
                );
            }

            UserPrincipal expectedOwner =
                    directory.getFileSystem()
                            .getUserPrincipalLookupService()
                            .lookupPrincipalByName(
                                    System.getProperty("user.name")
                            );

            Path userHome = Path.of(
                    System.getProperty("user.home")
            ).toAbsolutePath().normalize();

            Path defaultParent =
                    userHome.resolve(".cloudforge");

            Path defaultDirectory =
                    defaultParent.resolve("agent");

            if (directory.equals(defaultDirectory)) {

                validateTrustedParent(userHome, expectedOwner);

                createPrivateDirectory(
                        defaultParent,
                        expectedOwner
                );
            }

            Path parent = directory.getParent();

            validateTrustedParent(parent, expectedOwner);

            createPrivateDirectory(
                    directory,
                    expectedOwner
            );

            return directory;

        } catch (IOException | RuntimeException exception) {

            throw new IOException(
                    "Unable to prepare secure Agent directory"
            );
        }
    }

    private static void validateTrustedParent(
            Path parent,
            UserPrincipal expectedOwner
    ) throws IOException {

        rejectSymbolicLinks(parent);

        PosixFileAttributes attributes =
                readAttributes(parent);

        if (!attributes.isDirectory()
                || !attributes.owner().equals(expectedOwner)
                || attributes.permissions().contains(
                        PosixFilePermission.GROUP_WRITE
                )
                || attributes.permissions().contains(
                        PosixFilePermission.OTHERS_WRITE
                )) {

            throw new IOException(
                    "Agent directory parent is not trusted"
            );
        }
    }

    private static void createPrivateDirectory(
            Path directory,
            UserPrincipal expectedOwner
    ) throws IOException {

        rejectSymbolicLinks(directory.getParent());

        try {

            Files.createDirectory(
                    directory,
                    PosixFilePermissions.asFileAttribute(
                            PRIVATE_PERMISSIONS
                    )
            );

        } catch (FileAlreadyExistsException exception) {

            // Existing directories must pass validation.
        }

        validatePrivateDirectory(
                directory,
                expectedOwner
        );

        // Persist the parent directory entry.

        forceDirectory(directory.getParent());
    }

    private static void validatePrivateDirectory(
            Path directory,
            UserPrincipal expectedOwner
    ) throws IOException {

        rejectSymbolicLinks(directory);

        PosixFileAttributes attributes =
                readAttributes(directory);

        if (!attributes.isDirectory()) {

            throw new IOException(
                    "Agent storage path is not a directory"
            );
        }

        if (!attributes.owner().equals(expectedOwner)) {

            throw new IOException(
                    "Agent directory ownership is invalid"
            );
        }

        if (!attributes.permissions().equals(
                PRIVATE_PERMISSIONS
        )) {

            throw new IOException(
                    "Agent directory permissions are invalid"
            );
        }
    }

    private static PosixFileAttributes readAttributes(
            Path path
    ) throws IOException {

        return Files.readAttributes(
                path,
                PosixFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS
        );
    }

    private static void rejectSymbolicLinks(
            Path path
    ) throws IOException {

        Path current = path.getRoot();

        for (Path component : path) {

            current = current.resolve(component);

            if (Files.isSymbolicLink(current)) {

                throw new IOException(
                        "Symbolic links are not permitted"
                );
            }
        }
    }

    static void forceDirectory(Path directory)
            throws IOException {

        try (
                FileChannel channel = FileChannel.open(
                        directory,
                        StandardOpenOption.READ,
                        LinkOption.NOFOLLOW_LINKS
                )
        ) {

            channel.force(true);
        }
    }
}