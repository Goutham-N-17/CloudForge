package com.cloudforge.agent.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import java.util.Arrays;
import java.util.List;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class BoundedBodySubscriberTest {

    private static final int DEFAULT_LIMIT = 16384;

    // ==========================================
    // Recording subscription
    // ==========================================

    private static final class RecordingSubscription
            implements Flow.Subscription {

        private int requestCalls;

        private long requestedItems;

        private int cancellationCalls;

        @Override
        public void request(long count) {

            requestCalls++;

            requestedItems += count;
        }

        @Override
        public void cancel() {

            cancellationCalls++;
        }
    }

    // ==========================================
    // Test fixture
    // ==========================================

    private static final class Fixture {

        private final BoundedBodySubscriber subscriber;

        private final RecordingSubscription subscription;

        private Fixture(int maximumBytes) {

            subscriber =
                    new BoundedBodySubscriber(maximumBytes);

            subscription =
                    new RecordingSubscription();

            subscriber.onSubscribe(subscription);
        }
    }

    // ==========================================
    // Reusable helpers
    // ==========================================

    private static ByteBuffer bytes(String value) {

        return ByteBuffer.wrap(
                value.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static byte[] payload(int length) {

        byte[] result = new byte[length];

        Arrays.fill(result, (byte) 65);

        return result;
    }

    private static byte[] completedBody(
            BoundedBodySubscriber subscriber
    ) throws Exception {

        return subscriber.getBody()
                .toCompletableFuture()
                .get(1, TimeUnit.SECONDS);
    }

    private static IOException assertBodyFailure(
            BoundedBodySubscriber subscriber,
            String expectedMessage
    ) {

        ExecutionException exception =
                assertThrows(
                        ExecutionException.class,

                        () -> subscriber.getBody()
                                .toCompletableFuture()
                                .get(1, TimeUnit.SECONDS)
                );

        IOException cause =
                assertInstanceOf(
                        IOException.class,
                        exception.getCause()
                );

        assertEquals(
                expectedMessage,
                cause.getMessage()
        );

        assertNull(cause.getCause());

        return cause;
    }

    // ==========================================
    // Constructor validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            -1,
            -100,
            Integer.MIN_VALUE
    })
    void shouldRejectInvalidMaximumSize(int limit) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> new BoundedBodySubscriber(limit)
                );

        assertEquals(
                "Maximum response size must be positive",
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            4096,
            16384,
            65536,
            Integer.MAX_VALUE
    })
    void shouldAcceptPositiveMaximumSize(int limit) {

        assertDoesNotThrow(
                () -> new BoundedBodySubscriber(limit)
        );
    }

    // ==========================================
    // Initial completion state
    // ==========================================

    @Test
    void shouldStartWithIncompleteBody() {

        BoundedBodySubscriber subscriber =
                new BoundedBodySubscriber(DEFAULT_LIMIT);

        assertFalse(
                subscriber.getBody()
                        .toCompletableFuture()
                        .isDone()
        );
    }

    @Test
    void shouldRemainIncompleteUntilOnComplete() {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                List.of(bytes("hello"))
        );

        assertFalse(
                fixture.subscriber.getBody()
                        .toCompletableFuture()
                        .isDone()
        );
    }

    // ==========================================
    // Successful response consumption
    // ==========================================

    @Test
    void shouldAcceptEmptyResponse() throws Exception {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onComplete();

        assertArrayEquals(
                new byte[0],
                completedBody(fixture.subscriber)
        );

        assertEquals(
                0,
                fixture.subscription.cancellationCalls
        );
    }

    @Test
    void shouldConsumeSingleBuffer() throws Exception {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                List.of(bytes("hello"))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldConsumeMultipleBuffersInOneBatch()
            throws Exception {

        Fixture fixture = new Fixture(32);

        fixture.subscriber.onNext(
                List.of(
                        bytes("Cloud"),
                        bytes("Forge"),
                        bytes("Agent")
                )
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "CloudForgeAgent"
                        .getBytes(StandardCharsets.UTF_8),

                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldConsumeMultipleDeliveredBatches()
            throws Exception {

        Fixture fixture = new Fixture(32);

        fixture.subscriber.onNext(
                List.of(bytes("Cloud"))
        );

        fixture.subscriber.onNext(
                List.of(bytes("Forge"))
        );

        fixture.subscriber.onNext(
                List.of(bytes("Agent"))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "CloudForgeAgent"
                        .getBytes(StandardCharsets.UTF_8),

                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldAcceptEmptyBatch() throws Exception {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(List.of());

        fixture.subscriber.onNext(
                List.of(bytes("hello"))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldAcceptEmptyBuffers() throws Exception {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                List.of(
                        ByteBuffer.allocate(0),
                        bytes("hello"),
                        ByteBuffer.allocate(0)
                )
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    // ==========================================
    // Response size boundaries
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            1,
            7,
            8
    })
    void shouldAcceptPayloadWithinMaximumSize(int length)
            throws Exception {

        Fixture fixture = new Fixture(8);

        byte[] expected = payload(length);

        fixture.subscriber.onNext(
                List.of(ByteBuffer.wrap(expected))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                expected,
                completedBody(fixture.subscriber)
        );

        assertEquals(
                0,
                fixture.subscription.cancellationCalls
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            9,
            16,
            100,
            4096
    })
    void shouldRejectOversizedPayload(int length) {

        Fixture fixture = new Fixture(8);

        fixture.subscriber.onNext(
                List.of(
                        ByteBuffer.wrap(payload(length))
                )
        );

        assertBodyFailure(
                fixture.subscriber,
                "HTTP response exceeds maximum size"
        );

        assertEquals(
                1,
                fixture.subscription.cancellationCalls
        );
    }

    @Test
    void shouldAcceptExactMaximumAcrossBatches()
            throws Exception {

        Fixture fixture = new Fixture(8);

        fixture.subscriber.onNext(
                List.of(bytes("1234"))
        );

        fixture.subscriber.onNext(
                List.of(bytes("5678"))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "12345678"
                        .getBytes(StandardCharsets.UTF_8),

                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldRejectOneAdditionalByteAfterMaximum() {

        Fixture fixture = new Fixture(8);

        fixture.subscriber.onNext(
                List.of(bytes("12345678"))
        );

        fixture.subscriber.onNext(
                List.of(bytes("9"))
        );

        assertBodyFailure(
                fixture.subscriber,
                "HTTP response exceeds maximum size"
        );

        assertEquals(
                1,
                fixture.subscription.cancellationCalls
        );
    }

    @Test
    void shouldRejectCombinedOversizedBatch() {

        Fixture fixture = new Fixture(8);

        fixture.subscriber.onNext(
                List.of(
                        bytes("12345"),
                        bytes("6789")
                )
        );

        assertBodyFailure(
                fixture.subscriber,
                "HTTP response exceeds maximum size"
        );
    }

    @Test
    void shouldRejectBatchExceedingRemainingCapacity() {

        Fixture fixture = new Fixture(8);

        fixture.subscriber.onNext(
                List.of(bytes("1234"))
        );

        fixture.subscriber.onNext(
                List.of(
                        bytes("56"),
                        bytes("789")
                )
        );

        assertBodyFailure(
                fixture.subscriber,
                "HTTP response exceeds maximum size"
        );
    }

    // ==========================================
    // Production-sized response boundaries
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            4095,
            4096,
            4097,
            8192,
            16383,
            16384
    })
    void shouldAcceptValidProductionSizedBodies(int length)
            throws Exception {

        Fixture fixture =
                new Fixture(DEFAULT_LIMIT);

        byte[] expected = payload(length);

        fixture.subscriber.onNext(
                List.of(ByteBuffer.wrap(expected))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                expected,
                completedBody(fixture.subscriber)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            32768,
            65536
    })
    void shouldRejectOversizedProductionBodies(int length) {

        Fixture fixture =
                new Fixture(DEFAULT_LIMIT);

        fixture.subscriber.onNext(
                List.of(
                        ByteBuffer.wrap(payload(length))
                )
        );

        assertBodyFailure(
                fixture.subscriber,
                "HTTP response exceeds maximum size"
        );
    }

    @Test
    void shouldAcceptExactProductionLimitAcrossBatches()
            throws Exception {

        Fixture fixture =
                new Fixture(DEFAULT_LIMIT);

        for (int index = 0; index < 4; index++) {

            fixture.subscriber.onNext(
                    List.of(
                            ByteBuffer.wrap(payload(4096))
                    )
            );
        }

        fixture.subscriber.onComplete();

        assertArrayEquals(
                payload(DEFAULT_LIMIT),
                completedBody(fixture.subscriber)
        );

        assertEquals(
                5,
                fixture.subscription.requestCalls
        );
    }

    // ==========================================
    // ByteBuffer compatibility
    // ==========================================

    @Test
    void shouldPreserveOriginalBufferPositionAndLimit()
            throws Exception {

        Fixture fixture = new Fixture(16);

        ByteBuffer source = bytes("0123456789");

        source.position(2);

        source.limit(7);

        fixture.subscriber.onNext(List.of(source));

        fixture.subscriber.onComplete();

        assertEquals(2, source.position());

        assertEquals(7, source.limit());

        assertArrayEquals(
                "23456".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldCountRemainingBytesInsteadOfCapacity()
            throws Exception {

        Fixture fixture = new Fixture(4);

        ByteBuffer source =
                ByteBuffer.allocate(100);

        source.put(
                "1234".getBytes(StandardCharsets.UTF_8)
        );

        source.flip();

        assertEquals(100, source.capacity());

        assertEquals(4, source.remaining());

        fixture.subscriber.onNext(List.of(source));

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "1234".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldConsumeDirectByteBuffer()
            throws Exception {

        Fixture fixture = new Fixture(16);

        ByteBuffer source =
                ByteBuffer.allocateDirect(5);

        source.put(
                "hello".getBytes(StandardCharsets.UTF_8)
        );

        source.flip();

        fixture.subscriber.onNext(List.of(source));

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldConsumeReadOnlyByteBuffer()
            throws Exception {

        Fixture fixture = new Fixture(16);

        ByteBuffer source =
                bytes("hello").asReadOnlyBuffer();

        fixture.subscriber.onNext(List.of(source));

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldConsumeSlicedByteBuffer()
            throws Exception {

        Fixture fixture = new Fixture(16);

        ByteBuffer original = bytes("XXhelloYY");

        original.position(2);

        original.limit(7);

        ByteBuffer slice = original.slice();

        fixture.subscriber.onNext(List.of(slice));

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );

        assertEquals(0, slice.position());

        assertEquals(2, original.position());
    }

    @Test
    void shouldCopyDataBeforeReturningFromOnNext()
            throws Exception {

        Fixture fixture = new Fixture(16);

        byte[] original =
                "hello".getBytes(StandardCharsets.UTF_8);

        fixture.subscriber.onNext(
                List.of(ByteBuffer.wrap(original))
        );

        Arrays.fill(original, (byte) 88);

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldPreserveBinaryData() throws Exception {

        Fixture fixture = new Fixture(16);

        byte[] expected = {
                0,
                1,
                127,
                (byte) 128,
                (byte) 255
        };

        fixture.subscriber.onNext(
                List.of(ByteBuffer.wrap(expected))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                expected,
                completedBody(fixture.subscriber)
        );
    }

    // ==========================================
    // Backpressure verification
    // ==========================================

    @Test
    void shouldRequestOneItemOnSubscription() {

        Fixture fixture = new Fixture(16);

        assertEquals(
                1,
                fixture.subscription.requestCalls
        );

        assertEquals(
                1L,
                fixture.subscription.requestedItems
        );
    }

    @Test
    void shouldRequestNextItemAfterValidBatch() {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                List.of(bytes("hello"))
        );

        assertEquals(
                2,
                fixture.subscription.requestCalls
        );

        assertEquals(
                2L,
                fixture.subscription.requestedItems
        );
    }

    @Test
    void shouldRequestOnlyOneItemPerDeliveredBatch() {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                List.of(
                        bytes("a"),
                        bytes("b"),
                        bytes("c")
                )
        );

        assertEquals(
                2,
                fixture.subscription.requestCalls
        );

        assertEquals(
                2L,
                fixture.subscription.requestedItems
        );
    }

    @Test
    void shouldNotRequestAnotherItemAfterOverflow() {

        Fixture fixture = new Fixture(4);

        fixture.subscriber.onNext(
                List.of(bytes("12345"))
        );

        assertEquals(
                1,
                fixture.subscription.requestCalls
        );

        assertEquals(
                1,
                fixture.subscription.cancellationCalls
        );
    }

    @Test
    void shouldNotRequestAnotherItemAfterCompletion() {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onComplete();

        fixture.subscriber.onNext(
                List.of(bytes("ignored"))
        );

        assertEquals(
                1,
                fixture.subscription.requestCalls
        );
    }

    // ==========================================
    // Subscription management
    // ==========================================

    @Test
    void shouldCancelDuplicateSubscription()
            throws Exception {

        Fixture fixture = new Fixture(16);

        RecordingSubscription duplicate =
                new RecordingSubscription();

        fixture.subscriber.onSubscribe(duplicate);

        assertEquals(
                1,
                duplicate.cancellationCalls
        );

        assertEquals(
                0,
                duplicate.requestCalls
        );

        assertEquals(
                0,
                fixture.subscription.cancellationCalls
        );

        fixture.subscriber.onNext(
                List.of(bytes("hello"))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldCancelSubscriptionAfterCompletion() {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onComplete();

        RecordingSubscription lateSubscription =
                new RecordingSubscription();

        fixture.subscriber.onSubscribe(lateSubscription);

        assertEquals(
                1,
                lateSubscription.cancellationCalls
        );

        assertEquals(
                0,
                lateSubscription.requestCalls
        );
    }

    @Test
    void shouldCancelSubscriptionAfterFailure() {

        Fixture fixture = new Fixture(4);

        fixture.subscriber.onNext(
                List.of(bytes("12345"))
        );

        RecordingSubscription lateSubscription =
                new RecordingSubscription();

        fixture.subscriber.onSubscribe(lateSubscription);

        assertEquals(
                1,
                lateSubscription.cancellationCalls
        );

        assertEquals(
                0,
                lateSubscription.requestCalls
        );
    }

    @Test
    void shouldRejectOnNextBeforeSubscription() {

        BoundedBodySubscriber subscriber =
                new BoundedBodySubscriber(16);

        subscriber.onNext(
                List.of(bytes("hello"))
        );

        assertBodyFailure(
                subscriber,
                "Invalid HTTP response subscription"
        );
    }

    @Test
    void shouldRejectCompletionBeforeSubscription() {

        BoundedBodySubscriber subscriber =
                new BoundedBodySubscriber(16);

        subscriber.onComplete();

        assertBodyFailure(
                subscriber,
                "Invalid HTTP response subscription"
        );
    }

    @Test
    void shouldRejectNullSubscription() {

        BoundedBodySubscriber subscriber =
                new BoundedBodySubscriber(16);

        assertThrows(
                NullPointerException.class,

                () -> subscriber.onSubscribe(null)
        );
    }

    @Test
    void shouldRejectNullBufferList() {

        Fixture fixture = new Fixture(16);

        assertThrows(
                NullPointerException.class,

                () -> fixture.subscriber.onNext(null)
        );
    }

    @Test
    void shouldRejectNullBufferInsideBatch() {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                Arrays.asList(
                        bytes("hello"),
                        null
                )
        );

        assertBodyFailure(
                fixture.subscriber,
                "Invalid HTTP response buffer"
        );

        assertEquals(
                1,
                fixture.subscription.cancellationCalls
        );
    }

    // ==========================================
    // Publisher error handling
    // ==========================================

    @Test
    void shouldCompleteExceptionallyOnPublisherError() {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onError(
                new IOException("Simulated network failure")
        );

        assertBodyFailure(
                fixture.subscriber,
                "HTTP response body could not be read"
        );

        assertEquals(
                1,
                fixture.subscription.cancellationCalls
        );
    }

    @Test
    void shouldRejectPartialBodyAfterPublisherError() {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                List.of(bytes("partial"))
        );

        fixture.subscriber.onError(
                new IOException("Connection closed")
        );

        assertBodyFailure(
                fixture.subscriber,
                "HTTP response body could not be read"
        );
    }

    @Test
    void shouldSanitizePublisherErrorDetails() {

        Fixture fixture = new Fixture(16);

        String fictionalSecret =
                "fictional-sensitive-response-secret";

        fixture.subscriber.onError(
                new IOException(fictionalSecret)
        );

        IOException exception =
                assertBodyFailure(
                        fixture.subscriber,
                        "HTTP response body could not be read"
                );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertNull(exception.getCause());

        assertEquals(
                0,
                exception.getSuppressed().length
        );
    }

    @Test
    void shouldRejectNullPublisherError() {

        Fixture fixture = new Fixture(16);

        assertThrows(
                NullPointerException.class,

                () -> fixture.subscriber.onError(null)
        );
    }

    // ==========================================
    // Terminal state protection
    // ==========================================

    @Test
    void shouldIgnoreRepeatedCompletion()
            throws Exception {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                List.of(bytes("hello"))
        );

        fixture.subscriber.onComplete();

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldIgnoreDataAfterCompletion()
            throws Exception {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                List.of(bytes("hello"))
        );

        fixture.subscriber.onComplete();

        fixture.subscriber.onNext(
                List.of(bytes("ignored"))
        );

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldIgnoreErrorAfterSuccessfulCompletion()
            throws Exception {

        Fixture fixture = new Fixture(16);

        fixture.subscriber.onNext(
                List.of(bytes("hello"))
        );

        fixture.subscriber.onComplete();

        fixture.subscriber.onError(
                new IOException("Late error")
        );

        assertArrayEquals(
                "hello".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );

        assertEquals(
                0,
                fixture.subscription.cancellationCalls
        );
    }

    @Test
    void shouldPreserveFailureAfterLateCompletion() {

        Fixture fixture = new Fixture(4);

        fixture.subscriber.onNext(
                List.of(bytes("12345"))
        );

        fixture.subscriber.onComplete();

        assertBodyFailure(
                fixture.subscriber,
                "HTTP response exceeds maximum size"
        );
    }

    @Test
    void shouldIgnoreDataAfterFailure() {

        Fixture fixture = new Fixture(4);

        fixture.subscriber.onNext(
                List.of(bytes("12345"))
        );

        fixture.subscriber.onNext(
                List.of(bytes("1"))
        );

        assertBodyFailure(
                fixture.subscriber,
                "HTTP response exceeds maximum size"
        );

        assertEquals(
                1,
                fixture.subscription.requestCalls
        );

        assertEquals(
                1,
                fixture.subscription.cancellationCalls
        );
    }

    @Test
    void shouldCancelSubscriptionOnlyOnce() {

        Fixture fixture = new Fixture(4);

        fixture.subscriber.onNext(
                List.of(bytes("12345"))
        );

        fixture.subscriber.onError(
                new IOException("Late failure")
        );

        fixture.subscriber.onComplete();

        assertEquals(
                1,
                fixture.subscription.cancellationCalls
        );
    }

    // ==========================================
    // Completion stage encapsulation
    // ==========================================

    @Test
    void shouldPreventExternalFutureCompletion()
            throws Exception {

        Fixture fixture = new Fixture(16);

        CompletableFuture<byte[]> externalFuture =
                fixture.subscriber.getBody()
                        .toCompletableFuture();

        externalFuture.complete(
                "injected".getBytes(StandardCharsets.UTF_8)
        );

        assertFalse(
                fixture.subscriber.getBody()
                        .toCompletableFuture()
                        .isDone()
        );

        fixture.subscriber.onNext(
                List.of(bytes("actual"))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "actual".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );
    }

    @Test
    void shouldPreventExternalFutureCancellation()
            throws Exception {

        Fixture fixture = new Fixture(16);

        CompletableFuture<byte[]> externalFuture =
                fixture.subscriber.getBody()
                        .toCompletableFuture();

        externalFuture.cancel(true);

        assertFalse(
                fixture.subscriber.getBody()
                        .toCompletableFuture()
                        .isDone()
        );

        fixture.subscriber.onNext(
                List.of(bytes("actual"))
        );

        fixture.subscriber.onComplete();

        assertArrayEquals(
                "actual".getBytes(StandardCharsets.UTF_8),
                completedBody(fixture.subscriber)
        );

        assertEquals(
                0,
                fixture.subscription.cancellationCalls
        );
    }
}