package com.cloudforge.broker.log;

import com.cloudforge.broker.topic.Topic;

/** Reads committed records of one partition of a topic. */
@FunctionalInterface
public interface RecordReader {

    /**
     * Reads committed records from an offset, at most maxRecords and,
     * after the first record, at most maxBytes of event ID, key and
     * value bytes.
     */
    PartitionLog.Fetched read(Topic topic, int partition, long offset, int maxRecords, int maxBytes)
            throws LogException;
}
