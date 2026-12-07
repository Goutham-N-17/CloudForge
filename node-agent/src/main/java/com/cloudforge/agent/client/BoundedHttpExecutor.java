package com.cloudforge.agent.client;

import java.io.IOException;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;

import java.time.Duration;

import java.util.Objects;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class BoundedHttpExecutor {

    private final HttpClient httpClient;

    // ==========================================
    // Constructor
    // ==========================================

    BoundedHttpExecutor(HttpClient httpClient) {

        this.httpClient = Objects.requireNonNull(
                httpClient,
                "HTTP client is required"
        );
    }

    // ==========================================
    // Bounded HTTP execution
    // ==========================================

    HttpResponse<byte[]> execute(
            HttpRequest request,
            Duration timeout,
            int maximumBytes
    ) throws IOException, InterruptedException {

        Objects.requireNonNull(
                request,
                "HTTP request is required"
        );

        long timeoutNanos =
                validateTimeout(timeout);

        if (maximumBytes <= 0) {

            throw new IllegalArgumentException(
                    "Maximum response size must be positive"
            );
        }

        // Avoid submitting a request when the
        // calling thread is already interrupted.

        if (Thread.interrupted()) {

            throw new InterruptedException(
                    "HTTP request interrupted"
            );
        }

        long startedAt = System.nanoTime();

        CompletableFuture<HttpResponse<byte[]>> future;

        try {

            future = httpClient.sendAsync(

                    request,

                    responseInfo ->
                            new BoundedBodySubscriber(
                                    maximumBytes
                            )
            );

        } catch (RuntimeException exception) {

            throw new IOException(
                    "Unable to initiate HTTP request"
            );
        }

        try {

            // Include request submission time
            // in the overall execution budget.

            long elapsedNanos =
                    System.nanoTime() - startedAt;

            long remainingNanos =
                    timeoutNanos - elapsedNanos;

            if (remainingNanos <= 0) {

                future.cancel(true);

                throw deadlineExceeded();
            }

            HttpResponse<byte[]> response =
                    future.get(
                            remainingNanos,
                            TimeUnit.NANOSECONDS
                    );

            // Reject a response if the execution
            // budget has already expired.

            if (System.nanoTime() - startedAt
                    >= timeoutNanos) {

                future.cancel(true);

                throw deadlineExceeded();
            }

            return response;

        } catch (TimeoutException exception) {

            future.cancel(true);

            throw deadlineExceeded();

        } catch (InterruptedException exception) {

            future.cancel(true);

            throw new InterruptedException(
                    "HTTP request interrupted"
            );

        } catch (CancellationException exception) {

            throw new IOException(
                    "HTTP request was cancelled"
            );

        } catch (ExecutionException exception) {

            throw sanitizeExecutionFailure(
                    exception.getCause()
            );
        }
    }

    // ==========================================
    // Timeout validation
    // ==========================================

    private static long validateTimeout(
            Duration timeout
    ) {

        Objects.requireNonNull(
                timeout,
                "HTTP execution timeout is required"
        );

        if (timeout.isZero()
                || timeout.isNegative()) {

            throw new IllegalArgumentException(
                    "HTTP execution timeout must be positive"
            );
        }

        try {

            return timeout.toNanos();

        } catch (ArithmeticException exception) {

            throw new IllegalArgumentException(
                    "HTTP execution timeout is too large"
            );
        }
    }

    // ==========================================
    // Deadline exception
    // ==========================================

    private static HttpTimeoutException deadlineExceeded() {

        return new HttpTimeoutException(
                "HTTP execution deadline exceeded"
        );
    }

    // ==========================================
    // Safe execution failure classification
    // ==========================================

    private static IOException sanitizeExecutionFailure(
            Throwable failure
    ) {

        Throwable current = failure;

        while (current instanceof CompletionException
                || current instanceof ExecutionException) {

            Throwable cause = current.getCause();

            if (cause == null || cause == current) {

                break;
            }

            current = cause;
        }

        if (current instanceof HttpTimeoutException) {

            return new HttpTimeoutException(
                    "HTTP request timed out"
            );
        }

        if (current instanceof CancellationException) {

            return new IOException(
                    "HTTP request was cancelled"
            );
        }

        return new IOException(
                "HTTP response could not be completed"
        );
    }
}