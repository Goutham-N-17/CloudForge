
package com.cloudforge.controlplane.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.json.JsonReadFeature;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;

import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class JsonConfiguration {

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer
            strictJsonCustomizer() {

        return builder -> {

            builder.featuresToEnable(

                    DeserializationFeature
                            .FAIL_ON_UNKNOWN_PROPERTIES,

                    DeserializationFeature
                            .FAIL_ON_TRAILING_TOKENS,

                    DeserializationFeature
                            .FAIL_ON_NUMBERS_FOR_ENUMS,

                    JsonParser.Feature
                            .STRICT_DUPLICATE_DETECTION
            );

            builder.featuresToDisable(

                    DeserializationFeature
                            .ACCEPT_FLOAT_AS_INT,

                    JsonReadFeature
                            .ALLOW_NON_NUMERIC_NUMBERS
                            .mappedFeature()
            );

            builder.postConfigurer(mapper -> {

                mapper.coercionConfigFor(
                        LogicalType.Integer
                )
                        .setCoercion(
                                CoercionInputShape.String,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.EmptyString,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.Float,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.Boolean,
                                CoercionAction.Fail
                        );

                mapper.coercionConfigFor(
                        LogicalType.Float
                )
                        .setCoercion(
                                CoercionInputShape.String,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.EmptyString,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.Boolean,
                                CoercionAction.Fail
                        );

                mapper.coercionConfigFor(
                        LogicalType.Textual
                )
                        .setCoercion(
                                CoercionInputShape.Integer,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.Float,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.Boolean,
                                CoercionAction.Fail
                        );

                mapper.coercionConfigFor(
                        LogicalType.Boolean
                )
                        .setCoercion(
                                CoercionInputShape.String,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.EmptyString,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.Integer,
                                CoercionAction.Fail
                        )
                        .setCoercion(
                                CoercionInputShape.Float,
                                CoercionAction.Fail
                        );
            });
        };
    }
}
