package com.cloudforge.broker.storage;

import java.io.IOException;

/**
 * The broker storage cannot be used.
 *
 * <p>Messages are fixed texts that contain no path, so that they can
 * be logged and reported as they are.
 */
public class StorageException extends IOException {

    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
