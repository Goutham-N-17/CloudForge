package com.cloudforge.broker.log;

/** A frame that is not a valid version 1 frame at its position. */
public final class FrameException extends Exception {

    public FrameException(String message) {
        super(message);
    }
}
