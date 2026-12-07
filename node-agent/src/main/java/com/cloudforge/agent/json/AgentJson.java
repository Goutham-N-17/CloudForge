package com.cloudforge.agent.json;

import com.fasterxml.jackson.core.StreamReadFeature;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Centralized JSON configuration for the CloudForge
 * Node Agent.
 *
 * Rejects malformed JSON and inappropriate implicit
 * type conversions at the communication boundary.
 */
public final class AgentJson {

    private AgentJson() {
    }

    public static ObjectMapper createMapper() {

        return JsonMapper.builder()

                // =====================================
                // Java time support
                // =====================================

                .addModule(
                        new JavaTimeModule()
                )

                // =====================================
                // Structural JSON validation
                // =====================================

                .enable(
                        StreamReadFeature
                                .STRICT_DUPLICATE_DETECTION
                )

                .disable(
                        StreamReadFeature
                                .INCLUDE_SOURCE_IN_LOCATION
                )

                .enable(
                        DeserializationFeature
                                .FAIL_ON_TRAILING_TOKENS
                )

                .enable(
                        DeserializationFeature
                                .FAIL_ON_UNKNOWN_PROPERTIES
                )

                // =====================================
                // Primitive and numeric validation
                // =====================================

                .enable(
                        DeserializationFeature
                                .FAIL_ON_NULL_FOR_PRIMITIVES
                )

                .disable(
                        DeserializationFeature
                                .ACCEPT_FLOAT_AS_INT
                )

                .disable(
                        MapperFeature
                                .ALLOW_COERCION_OF_SCALARS
                )

                // =====================================
                // Enum validation
                // =====================================

                .enable(
                        DeserializationFeature
                                .FAIL_ON_NUMBERS_FOR_ENUMS
                )

                .disable(
                        MapperFeature
                                .ACCEPT_CASE_INSENSITIVE_ENUMS
                )

                .disable(
                        DeserializationFeature
                                .READ_UNKNOWN_ENUM_VALUES_AS_NULL
                )

                .disable(
                        DeserializationFeature
                                .READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE
                )

                // =====================================
                // Integer coercion restrictions
                // =====================================

                .withCoercionConfig(
                        LogicalType.Integer,

                        config -> config

                                .setCoercion(
                                        CoercionInputShape.String,
                                        CoercionAction.Fail
                                )

                                .setCoercion(
                                        CoercionInputShape.Float,
                                        CoercionAction.Fail
                                )

                                .setCoercion(
                                        CoercionInputShape.Boolean,
                                        CoercionAction.Fail
                                )

                                .setCoercion(
                                        CoercionInputShape.EmptyString,
                                        CoercionAction.Fail
                                )
                )

                // =====================================
                // Text coercion restrictions
                // =====================================

                .withCoercionConfig(
                        LogicalType.Textual,

                        config -> config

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
                                )
                )

                // =====================================
                // Timestamp serialization
                // =====================================

                .disable(
                        SerializationFeature
                                .WRITE_DATES_AS_TIMESTAMPS
                )

                .build();
    }
}