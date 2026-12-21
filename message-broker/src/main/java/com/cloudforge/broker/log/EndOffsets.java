package com.cloudforge.broker.log;

import com.cloudforge.broker.topic.Topic;

/** The committed end offsets of partitions. */
@FunctionalInterface
public interface EndOffsets {

    /** The next offset the partition assigns: every committed offset is below it. */
    long endOffset(Topic topic, int partition) throws LogException;
}
