package com.cloudforge.broker.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageRootTest {

    @TempDir
    Path temporary;

    private Path data() {
        return temporary.resolve("data");
    }

    private static List<String> entries(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    private static String failure(Path directory) {
        return assertThrows(StorageException.class, () -> StorageRoot.open(directory)).getMessage();
    }

    @Test
    void shouldCreateAPrivateDirectoryMarkedAsBrokerStorage() throws Exception {

        try (StorageRoot root = StorageRoot.open(data())) {

            assertTrue(root.isHeld());
            assertEquals(data(), root.directory());
            assertEquals("rwx------", PosixFilePermissions.toString(
                    Files.getPosixFilePermissions(data(), LinkOption.NOFOLLOW_LINKS)));
            assertEquals(List.of(StorageRoot.FORMAT_FILE, StorageRoot.LOCK_FILE), entries(data()));
            assertEquals("cloudforge-broker-storage 1\n",
                    Files.readString(data().resolve(StorageRoot.FORMAT_FILE), StandardCharsets.US_ASCII));
            assertEquals("rw-------", PosixFilePermissions.toString(
                    Files.getPosixFilePermissions(data().resolve(StorageRoot.LOCK_FILE))));
            assertEquals("rw-------", PosixFilePermissions.toString(
                    Files.getPosixFilePermissions(data().resolve(StorageRoot.FORMAT_FILE))));
        }
    }

    @Test
    void shouldReopenItsOwnStorageAfterClose() throws Exception {

        StorageRoot first = StorageRoot.open(data());
        first.close();
        first.close();

        assertFalse(first.isHeld());

        try (StorageRoot second = StorageRoot.open(data())) {
            assertTrue(second.isHeld());
            assertEquals(List.of(StorageRoot.FORMAT_FILE, StorageRoot.LOCK_FILE), entries(data()));
        }
    }

    @Test
    void shouldRefuseASecondOwnerAndKeepTheFirst() throws Exception {

        try (StorageRoot first = StorageRoot.open(data())) {

            assertEquals("The data directory is in use by another broker", failure(data()));
            assertEquals("The data directory is in use by another broker", failure(data()));
            assertTrue(first.isHeld());
        }

        assertDoesNotThrow(() -> StorageRoot.open(data()).close());
    }

    @Test
    void shouldRefuseRelativeAndNonNormalizedPaths() {

        assertEquals("The data directory must be an absolute normalized path", failure(Path.of("relative")));
        assertEquals("The data directory must be an absolute normalized path",
                failure(temporary.resolve("a/../data")));
        assertEquals("The data directory must be an absolute normalized path", failure(Path.of("/")));
    }

    @Test
    void shouldRefuseAParentThatOtherUsersCanWrite() throws Exception {

        Path parent = temporary.resolve("shared");
        Files.createDirectory(parent);
        Files.setPosixFilePermissions(parent, PosixFilePermissions.fromString("rwxrwxrwx"));

        assertEquals("The parent of the data directory must belong to the broker user and be writable by it only",
                failure(parent.resolve("data")));
        assertFalse(Files.exists(parent.resolve("data")));
    }

    @Test
    void shouldRefuseAMissingParent() {

        assertEquals("The data directory could not be prepared", failure(temporary.resolve("missing/data")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"rwxr-x---", "rwxr-xr-x", "rwx-----x", "r-x------"})
    void shouldRefuseAnExistingDirectoryThatIsNotPrivate(String permissions) throws Exception {

        Files.createDirectory(data(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(permissions)));

        assertEquals("The data directory must belong to the broker user and have the permissions rwx------",
                failure(data()));
    }

    @Test
    void shouldRefuseASymbolicLinkAsDataDirectory() throws Exception {

        Path target = temporary.resolve("target");
        Files.createDirectory(target, PosixFilePermissions.asFileAttribute(StorageRoot.PRIVATE_DIRECTORY));
        Files.createSymbolicLink(data(), target);

        assertEquals("The data directory must not be a symbolic link", failure(data()));
        assertEquals(List.of(), entries(target));
    }

    @Test
    void shouldRefuseASymbolicLinkInThePath() throws Exception {

        Path real = temporary.resolve("real");
        Files.createDirectory(real);
        Files.createSymbolicLink(temporary.resolve("link"), real);

        assertEquals("The path of the data directory must not contain symbolic links",
                failure(temporary.resolve("link").resolve("data")));
        assertFalse(Files.exists(real.resolve("data")));
    }

    @Test
    void shouldRefuseAFile() throws Exception {

        Files.writeString(data(), "not a directory");

        assertEquals("The data directory is not a directory", failure(data()));
    }

    @Test
    void shouldLeaveADirectoryWithOtherDataUntouched() throws Exception {

        Files.createDirectory(data(), PosixFilePermissions.asFileAttribute(StorageRoot.PRIVATE_DIRECTORY));
        Files.writeString(data().resolve("notes.txt"), "other data");

        assertEquals("The data directory is not empty and is not broker storage", failure(data()));
        assertEquals(List.of("notes.txt"), entries(data()));
    }

    @Test
    void shouldRefuseAnUnsupportedFormat() throws Exception {

        StorageRoot.open(data()).close();
        Files.writeString(data().resolve(StorageRoot.FORMAT_FILE), "cloudforge-broker-storage 2\n");

        assertEquals("The data directory has an unsupported storage format", failure(data()));
    }

    @Test
    void shouldRefuseAFormatMarkThatIsNotAFile() throws Exception {

        Files.createDirectory(data(), PosixFilePermissions.asFileAttribute(StorageRoot.PRIVATE_DIRECTORY));
        Files.createDirectory(data().resolve(StorageRoot.FORMAT_FILE));

        assertEquals("The data directory has an unsupported storage format", failure(data()));
    }

    @Test
    void shouldReplaceAFormatMarkLeftUnfinished() throws Exception {

        Files.createDirectory(data(), PosixFilePermissions.asFileAttribute(StorageRoot.PRIVATE_DIRECTORY));
        Files.writeString(data().resolve(StorageRoot.FORMAT_FILE + AtomicFiles.TEMPORARY_SUFFIX), "cloudforge-bro");

        try (StorageRoot root = StorageRoot.open(data())) {
            assertTrue(root.isHeld());
        }

        assertEquals(List.of(StorageRoot.FORMAT_FILE, StorageRoot.LOCK_FILE), entries(data()));
    }

    @Test
    void shouldRefuseALockFileThatIsASymbolicLink() throws Exception {

        StorageRoot.open(data()).close();
        Path elsewhere = temporary.resolve("elsewhere.lock");
        Files.writeString(elsewhere, "");
        Files.delete(data().resolve(StorageRoot.LOCK_FILE));
        Files.createSymbolicLink(data().resolve(StorageRoot.LOCK_FILE), elsewhere);

        assertEquals("The broker lock file is not a regular file", failure(data()));
    }

    @Test
    void shouldRefuseALockFileWithHardLinks() throws Exception {

        StorageRoot.open(data()).close();
        Files.createLink(temporary.resolve("second.lock"), data().resolve(StorageRoot.LOCK_FILE));

        assertEquals("The broker lock file must not have hard links", failure(data()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ext4", "ext3", "xfs", "btrfs", "zfs", "f2fs", "overlay", "apfs"})
    void shouldAcceptLocalFileSystems(String type) {

        assertTrue(StorageRoot.isSupportedFileStore(type));
    }

    @ParameterizedTest
    @ValueSource(strings = {"9p", "v9fs", "drvfs", "nfs", "NFS4", "cifs", "smb3", "smbfs", "vboxsf",
            "tmpfs", "ramfs", "proc", "fuse", "fuseblk", "fuse.sshfs", "", " "})
    void shouldRefuseNetworkSharedAndMemoryFileSystems(String type) {

        assertFalse(StorageRoot.isSupportedFileStore(type));
    }

    @Test
    void shouldRefuseAnUnknownFileSystemType() {

        assertFalse(StorageRoot.isSupportedFileStore(null));
    }
}
