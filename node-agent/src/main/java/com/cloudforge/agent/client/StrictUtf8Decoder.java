package com.cloudforge.agent.client;

import java.io.IOException;

import java.nio.ByteBuffer;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

import java.util.Objects;

final class StrictUtf8Decoder {

    private StrictUtf8Decoder() {
    }

    // ==========================================
    // Strict UTF-8 response decoding
    // ==========================================

    static String decode(byte[] bytes)
            throws IOException {

        Objects.requireNonNull(
                bytes,
                "Response bytes are required"
        );

        try {

            String decoded =
                    StandardCharsets.UTF_8

                            .newDecoder()

                            .onMalformedInput(
                                    CodingErrorAction.REPORT
                            )

                            .onUnmappableCharacter(
                                    CodingErrorAction.REPORT
                            )

                            .decode(
                                    ByteBuffer.wrap(bytes)
                            )

                            .toString();

            // CloudForge HTTP JSON responses must
            // not begin with a UTF-8 byte order mark.

            if (!decoded.isEmpty()
                    && decoded.charAt(0) == '\uFEFF') {

                throw new IOException(
                        "HTTP response contains an unexpected byte order mark"
                );
            }

            return decoded;

        } catch (CharacterCodingException exception) {

            throw new IOException(
                    "HTTP response contains invalid UTF-8"
            );
        }
    }
}