package com.cloudforge.gateway.http;

import java.io.IOException;

/**
 * Signals that an answer has started and cannot be completed.
 *
 * <p>The listener then closes the client connection without writing
 * anything more, so the client sees an incomplete answer instead of
 * waiting for the rest or receiving a chunked answer that looks
 * complete.
 */
public final class AbortedExchangeException extends IOException {

    public AbortedExchangeException() {
        super("The answer could not be completed");
    }
}
