package com.cloudforge.broker.log;

import com.cloudforge.broker.topic.Topic;

import java.util.List;

/** Appends a batch to one partition of a topic. */
@FunctionalInterface
public interface RecordAppender {

    /**
     * Appends the records as consecutive records and returns once
     * they are acknowledged by the sync policy.
     */
    PartitionLog.Appended append(Topic topic, int partition, List<RecordInput> records) throws LogException;
}
