package com.cloudforge.broker.config;

/**
 * Size, count and concurrency limits of the broker.
 *
 * <p>Every limit is bounded, and the limits must agree with each
 * other: a batch must hold one record of the largest size, a
 * partition log must hold one batch of the largest size, and the
 * broker must hold one topic with the most partitions.
 *
 * @param maxValueBytes         largest record value
 * @param maxKeyBytes           largest record key
 * @param maxBatchRecords       most records in one publish request
 * @param maxBatchBytes         most key, value and event ID bytes in one publish request
 * @param maxPartitionsPerTopic most partitions of one topic
 * @param maxTopics             most topics of the broker
 * @param maxTotalPartitions    most partitions of all topics together
 * @param maxPartitionBytes     largest partition log file
 * @param minFreeDiskBytes      free space the storage device keeps; publishing stops below it
 * @param maxConcurrentRequests most API requests handled at once
 * @param maxFetchRecords       most records in one fetch answer
 * @param maxFetchBytes         most key, value and event ID bytes in one fetch answer
 */
public record BrokerLimits(
        int maxValueBytes,
        int maxKeyBytes,
        int maxBatchRecords,
        int maxBatchBytes,
        int maxPartitionsPerTopic,
        int maxTopics,
        int maxTotalPartitions,
        long maxPartitionBytes,
        long minFreeDiskBytes,
        int maxConcurrentRequests,
        int maxFetchRecords,
        int maxFetchBytes
) {

    /** Longest optional event ID of a record, in ASCII characters. Part of the record format. */
    public static final int MAX_EVENT_ID_LENGTH = 128;

    /** Fixed part of a version 1 record frame, without event ID, key and value. */
    public static final int FRAME_OVERHEAD_BYTES = 36;

    public static final long KIB = 1024L;
    public static final long MIB = 1024L * KIB;
    public static final long GIB = 1024L * MIB;
    public static final long TIB = 1024L * GIB;

    public static final BrokerLimits DEFAULTS = new BrokerLimits(
            (int) MIB,
            256,
            100,
            (int) (4 * MIB),
            32,
            100,
            256,
            GIB,
            512 * MIB,
            64,
            1_000,
            (int) (8 * MIB)
    );

    /** Largest value the record format allows; the configured limit is at most this. */
    public static final int MAX_VALUE_LIMIT = (int) (16 * MIB);
    /** Largest key the record format allows; the configured limit is at most this. */
    public static final int MAX_KEY_LIMIT = 4_096;
    static final int MAX_BATCH_RECORDS_LIMIT = 1_000;
    static final int MIN_BATCH_BYTES = (int) KIB;
    static final int MAX_BATCH_BYTES_LIMIT = (int) (64 * MIB);
    static final int MAX_PARTITIONS_PER_TOPIC_LIMIT = 256;
    static final int MAX_TOPICS_LIMIT = 10_000;
    static final int MAX_TOTAL_PARTITIONS_LIMIT = 4_096;
    static final long MIN_PARTITION_BYTES = MIB;
    static final long MAX_PARTITION_BYTES_LIMIT = TIB;
    static final long MAX_FREE_DISK_LIMIT = TIB;
    static final int MAX_CONCURRENCY_LIMIT = 1_024;
    static final int MAX_FETCH_RECORDS_LIMIT = 10_000;
    static final int MIN_FETCH_BYTES = (int) KIB;
    static final int MAX_FETCH_BYTES_LIMIT = (int) (64 * MIB);

    public BrokerLimits {

        requireBetween("Maximum value size", maxValueBytes, 1, MAX_VALUE_LIMIT);
        requireBetween("Maximum key size", maxKeyBytes, 1, MAX_KEY_LIMIT);
        requireBetween("Maximum batch records", maxBatchRecords, 1, MAX_BATCH_RECORDS_LIMIT);
        requireBetween("Maximum batch size", maxBatchBytes, MIN_BATCH_BYTES, MAX_BATCH_BYTES_LIMIT);
        requireBetween("Maximum partitions per topic", maxPartitionsPerTopic, 1, MAX_PARTITIONS_PER_TOPIC_LIMIT);
        requireBetween("Maximum topics", maxTopics, 1, MAX_TOPICS_LIMIT);
        requireBetween("Maximum total partitions", maxTotalPartitions, 1, MAX_TOTAL_PARTITIONS_LIMIT);
        requireBetween("Maximum partition size", maxPartitionBytes, MIN_PARTITION_BYTES, MAX_PARTITION_BYTES_LIMIT);
        requireBetween("Minimum free disk space", minFreeDiskBytes, 0, MAX_FREE_DISK_LIMIT);
        requireBetween("Maximum concurrent requests", maxConcurrentRequests, 1, MAX_CONCURRENCY_LIMIT);
        requireBetween("Maximum fetch records", maxFetchRecords, 1, MAX_FETCH_RECORDS_LIMIT);
        requireBetween("Maximum fetch size", maxFetchBytes, MIN_FETCH_BYTES, MAX_FETCH_BYTES_LIMIT);

        if ((long) maxValueBytes + maxKeyBytes + MAX_EVENT_ID_LENGTH > maxBatchBytes) {
            throw new IllegalArgumentException(
                    "Maximum batch size must hold one record of the largest key, value and event ID");
        }

        if (maxBatchFrameBytes(maxBatchRecords, maxBatchBytes) > maxPartitionBytes) {
            throw new IllegalArgumentException(
                    "Maximum partition size must hold one batch of the largest size");
        }

        if (maxPartitionsPerTopic > maxTotalPartitions) {
            throw new IllegalArgumentException(
                    "Maximum total partitions must hold one topic with the most partitions");
        }
    }

    /**
     * Most bytes one publish request can add to a partition log: the
     * data of the batch and the fixed part of every frame.
     */
    public long maxBatchFrameBytes() {
        return maxBatchFrameBytes(maxBatchRecords, maxBatchBytes);
    }

    private static long maxBatchFrameBytes(int records, int bytes) {
        return (long) bytes + (long) records * FRAME_OVERHEAD_BYTES;
    }

    static void requireBetween(String name, long value, long min, long max) {

        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
    }
}
