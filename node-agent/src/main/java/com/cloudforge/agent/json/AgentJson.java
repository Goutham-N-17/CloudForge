
package com.cloudforge.agent.json;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

public final class AgentJson {

    private AgentJson() {
    }

    public static ObjectMapper createMapper() {

        return JsonMapper.builder()

                .addModule(new JavaTimeModule())

                .enable(
                        StreamReadFeature.STRICT_DUPLICATE_DETECTION
                )

                .enable(
                        DeserializationFeature.FAIL_ON_TRAILING_TOKENS
                )

                .enable(
                        DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES
                )

                .disable(
                        SerializationFeature.WRITE_DATES_AS_TIMESTAMPS
                )

                .build();
    }
}
