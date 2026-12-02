
package com.cloudforge.controlplane.config.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

public final class StrictDoubleDeserializer
        extends JsonDeserializer<Double> {

    @Override
    public Double deserialize(
            JsonParser parser,
            DeserializationContext context
    ) throws IOException {

        JsonToken token = parser.currentToken();

        if (token != JsonToken.VALUE_NUMBER_INT
                && token != JsonToken.VALUE_NUMBER_FLOAT) {

            return context.reportInputMismatch(
                    Double.class,
                    "Expected a JSON numeric value"
            );
        }

        double value = parser.getDoubleValue();

        if (!Double.isFinite(value)) {

            return context.reportInputMismatch(
                    Double.class,
                    "Numeric value must be finite"
            );
        }

        return value;
    }
}
