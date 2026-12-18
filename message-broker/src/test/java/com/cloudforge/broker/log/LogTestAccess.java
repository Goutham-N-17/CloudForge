package com.cloudforge.broker.log;

import java.io.IOException;
import java.util.List;

/** Reads all committed records of a log for tests of other packages. */
public final class LogTestAccess {

    private LogTestAccess() {
    }

    public static List<Record> records(PartitionLog log) throws IOException, FrameException {
        return log.readCommitted();
    }
}
