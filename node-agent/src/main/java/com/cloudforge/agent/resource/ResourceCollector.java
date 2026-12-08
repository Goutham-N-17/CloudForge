package com.cloudforge.agent.resource;

import java.io.IOException;

public interface ResourceCollector {

    ResourceCapacity collectCapacity()
            throws IOException;

    ResourceSnapshot collectSnapshot()
            throws IOException, InterruptedException;
}