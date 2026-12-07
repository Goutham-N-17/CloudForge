package com.cloudforge.agent.client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import java.net.http.HttpResponse;

import java.nio.ByteBuffer;

import java.util.List;
import java.util.Objects;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

final class BoundedBodySubscriber
        implements HttpResponse.BodySubscriber<byte[]> {

    private static final int INITIAL_BUFFER_LIMIT = 4096;

    private final int maximumBytes;

    private final ByteArrayOutputStream buffer;

    private final CompletableFuture<byte[]> bodyFuture;

    private Flow.Subscription subscription;

    private int receivedBytes;

    private boolean terminated;

    // ==========================================
    // Constructor
    // ==========================================

    BoundedBodySubscriber(int maximumBytes) {

        if (maximumBytes <= 0) {

            throw new IllegalArgumentException(
                    "Maximum response size must be positive"
            );
        }

        this.maximumBytes = maximumBytes;

        this.buffer = new ByteArrayOutputStream(
                Math.min(
                        maximumBytes,
                        INITIAL_BUFFER_LIMIT
                )
        );

        this.bodyFuture = new CompletableFuture<>();
    }

    // ==========================================
    // Body completion stage
    // ==========================================

    @Override
    public CompletionStage<byte[]> getBody() {

        return bodyFuture.minimalCompletionStage();
    }

    // ==========================================
    // Subscription management
    // ==========================================

    @Override
    public void onSubscribe(
            Flow.Subscription incomingSubscription
    ) {

        Objects.requireNonNull(
                incomingSubscription,
                "Subscription is required"
        );

        if (subscription != null || terminated) {

            incomingSubscription.cancel();

            return;
        }

        subscription = incomingSubscription;

        subscription.request(1);
    }

    // ==========================================
    // Incremental body consumption
    // ==========================================

    @Override
    public void onNext(List<ByteBuffer> buffers) {

        Objects.requireNonNull(
                buffers,
                "Response buffers are required"
        );

        if (terminated) {

            return;
        }

        if (subscription == null) {

            fail(
                    new IOException(
                            "Invalid HTTP response subscription"
                    )
            );

            return;
        }

        int remainingCapacity =
                maximumBytes - receivedBytes;

        // Validate the complete delivered batch
        // before copying any of its contents.

        for (ByteBuffer source : buffers) {

            if (source == null) {

                fail(
                        new IOException(
                                "Invalid HTTP response buffer"
                        )
                );

                return;
            }

            int incomingBytes =
                    source.remaining();

            if (incomingBytes > remainingCapacity) {

                fail(
                        new IOException(
                                "HTTP response exceeds maximum size"
                        )
                );

                return;
            }

            remainingCapacity -= incomingBytes;
        }

        // Every buffer in this batch fits within
        // the remaining application byte budget.

        for (ByteBuffer source : buffers) {

            ByteBuffer readable =
                    source.asReadOnlyBuffer();

            byte[] chunk =
                    new byte[
                            Math.min(
                                    readable.remaining(),
                                    INITIAL_BUFFER_LIMIT
                            )
                    ];

            while (readable.hasRemaining()) {

                int length =
                        Math.min(
                                readable.remaining(),
                                chunk.length
                        );

                readable.get(
                        chunk,
                        0,
                        length
                );

                buffer.write(
                        chunk,
                        0,
                        length
                );

                receivedBytes += length;
            }
        }

        // Request the next delivered batch only
        // after processing the current batch.

        subscription.request(1);
    }

    // ==========================================
    // Publisher failure handling
    // ==========================================

    @Override
    public void onError(Throwable throwable) {

        Objects.requireNonNull(
                throwable,
                "Response error is required"
        );

        fail(
                new IOException(
                        "HTTP response body could not be read"
                )
        );
    }

    // ==========================================
    // Successful body completion
    // ==========================================

    @Override
    public void onComplete() {

        if (terminated) {

            return;
        }

        if (subscription == null) {

            fail(
                    new IOException(
                            "Invalid HTTP response subscription"
                    )
            );

            return;
        }

        terminated = true;

        byte[] completedBody =
                buffer.toByteArray();

        buffer.reset();

        bodyFuture.complete(completedBody);
    }

    // ==========================================
    // Terminal failure handling
    // ==========================================

    private void fail(IOException exception) {

        if (terminated) {

            return;
        }

        terminated = true;

        buffer.reset();

        try {

            if (subscription != null) {

                subscription.cancel();
            }

        } finally {

            bodyFuture.completeExceptionally(
                    exception
            );
        }
    }
}