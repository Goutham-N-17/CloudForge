package com.cloudforge.broker.log;

import java.io.IOException;
import java.util.List;

/** Reads committed records for tests of other packages, until the fetch API of D5.07 exists. */
public final class LogTestAccess {

    private LogTestAccess() {
    }

    public static List<Record> records(PartitionLog log) throws IOException, FrameException {
        return log.readCommitted();
    }
}
