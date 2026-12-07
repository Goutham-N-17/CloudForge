package com.cloudforge.agent.dto;

import com.cloudforge.agent.json.AgentJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AgentRegistrationRequestTest {

    // Fictional test data only.

    private static final String TOKEN =
            "A".repeat(43);

    private static final String NODE_NAME =
            "cloudforge-node-01";

    private static final String HOSTNAME =
            "cloudforge-linux";

    private static final String PLATFORM =
            "Linux";

    private static final String ARCHITECTURE =
            "amd64";

    private static final String OS_VERSION =
            "24.04";

    private static final String AGENT_VERSION =
            "0.1.0-SNAPSHOT";

    private static final Integer CPU_CAPACITY =
            8000;

    private static final Long MEMORY_CAPACITY =
            16384L;

    private static final Long DISK_CAPACITY =
            102400L;

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    // ==========================================
    // Reusable test fixtures
    // ==========================================

    private AgentRegistrationRequest validRequest() {

        return new AgentRegistrationRequest(
                TOKEN,
                NODE_NAME,
                HOSTNAME,
                PLATFORM,
                ARCHITECTURE,
                OS_VERSION,
                AGENT_VERSION,
                CPU_CAPACITY,
                MEMORY_CAPACITY,
                DISK_CAPACITY
        );
    }

    private AgentRegistrationRequest withText(
            String field,
            String value
    ) {

        return new AgentRegistrationRequest(

                field.equals("enrollmentToken")
                        ? value : TOKEN,

                field.equals("nodeName")
                        ? value : NODE_NAME,

                field.equals("hostname")
                        ? value : HOSTNAME,

                field.equals("platform")
                        ? value : PLATFORM,

                field.equals("architecture")
                        ? value : ARCHITECTURE,

                field.equals("osVersion")
                        ? value : OS_VERSION,

                field.equals("agentVersion")
                        ? value : AGENT_VERSION,

                CPU_CAPACITY,
                MEMORY_CAPACITY,
                DISK_CAPACITY
        );
    }

    private AgentRegistrationRequest withCapacities(
            Integer cpu,
            Long memory,
            Long disk
    ) {

        return new AgentRegistrationRequest(
                TOKEN,
                NODE_NAME,
                HOSTNAME,
                PLATFORM,
                ARCHITECTURE,
                OS_VERSION,
                AGENT_VERSION,
                cpu,
                memory,
                disk
        );
    }

    // ==========================================
    // Valid registration request
    // ==========================================

    @Test
    void shouldCreateValidRegistrationRequest() {

        AgentRegistrationRequest request =
                validRequest();

        assertAll(

                () -> assertEquals(
                        TOKEN,
                        request.enrollmentToken()
                ),

                () -> assertEquals(
                        NODE_NAME,
                        request.nodeName()
                ),

                () -> assertEquals(
                        HOSTNAME,
                        request.hostname()
                ),

                () -> assertEquals(
                        PLATFORM,
                        request.platform()
                ),

                () -> assertEquals(
                        ARCHITECTURE,
                        request.architecture()
                ),

                () -> assertEquals(
                        OS_VERSION,
                        request.osVersion()
                ),

                () -> assertEquals(
                        AGENT_VERSION,
                        request.agentVersion()
                ),

                () -> assertEquals(
                        CPU_CAPACITY,
                        request.cpuCapacityMillicores()
                ),

                () -> assertEquals(
                        MEMORY_CAPACITY,
                        request.memoryCapacityMib()
                ),

                () -> assertEquals(
                        DISK_CAPACITY,
                        request.diskCapacityMib()
                )
        );
    }

    // ==========================================
    // Enrollment token validation
    // ==========================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid-token",
            "\t",
            "\n",
            "\u0000"
    })
    void shouldRejectInvalidEnrollmentTokens(
            String token
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> withText(
                        "enrollmentToken",
                        token
                )
        );
    }

    @Test
    void shouldRejectNoncanonicalEnrollmentToken() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withText(
                        "enrollmentToken",
                        "A".repeat(42) + "B"
                )
        );
    }

    @Test
    void shouldRejectPaddedEnrollmentToken() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withText(
                        "enrollmentToken",
                        TOKEN + "="
                )
        );
    }

    @Test
    void shouldNotTrimEnrollmentToken() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withText(
                        "enrollmentToken",
                        " " + TOKEN
                )
        );

        assertThrows(
                IllegalArgumentException.class,

                () -> withText(
                        "enrollmentToken",
                        TOKEN + " "
                )
        );
    }

    // ==========================================
    // Required textual metadata
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeName",
            "hostname",
            "platform",
            "architecture",
            "agentVersion"
    })
    void shouldRejectNullRequiredMetadata(
            String field
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> withText(field, null)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeName",
            "hostname",
            "platform",
            "architecture",
            "agentVersion"
    })
    void shouldRejectBlankRequiredMetadata(
            String field
    ) {

        for (String value :
                new String[]{"", " ", "\t", "\n"}) {

            assertThrows(
                    IllegalArgumentException.class,

                    () -> withText(field, value)
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeName",
            "hostname",
            "platform",
            "architecture",
            "osVersion",
            "agentVersion"
    })
    void shouldRejectNulInMetadata(
            String field
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> withText(
                        field,
                        "invalid\u0000metadata"
                )
        );
    }

    // ==========================================
    // Node name normalization
    // ==========================================

    @Test
    void shouldNormalizeNodeName() {

        AgentRegistrationRequest request =
                withText(
                        "nodeName",
                        "  cloudforge-node-01  "
                );

        assertEquals(
                NODE_NAME,
                request.nodeName()
        );
    }

    @Test
    void shouldValidateNodeNameLengthBeforeNormalization() {

        String name =
                " " + "a".repeat(128);

        assertThrows(
                IllegalArgumentException.class,

                () -> withText(
                        "nodeName",
                        name
                )
        );
    }

    @Test
    void shouldPreserveOtherMetadata() {

        String hostname =
                " cloudforge-linux ";

        AgentRegistrationRequest request =
                withText(
                        "hostname",
                        hostname
                );

        assertEquals(
                hostname,
                request.hostname()
        );
    }

    // ==========================================
    // Metadata length boundaries
    // ==========================================

    private int maximumLength(String field) {

        return switch (field) {

            case "nodeName", "osVersion" -> 128;

            case "hostname" -> 255;

            case "platform",
                 "architecture",
                 "agentVersion" -> 50;

            default -> throw new IllegalArgumentException(
                    "Unknown test field"
            );
        };
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeName",
            "hostname",
            "platform",
            "architecture",
            "osVersion",
            "agentVersion"
    })
    void shouldAcceptMaximumMetadataLength(
            String field
    ) {

        String value =
                "a".repeat(maximumLength(field));

        assertDoesNotThrow(
                () -> withText(field, value)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeName",
            "hostname",
            "platform",
            "architecture",
            "osVersion",
            "agentVersion"
    })
    void shouldRejectOversizedMetadata(
            String field
    ) {

        String value =
                "a".repeat(
                        maximumLength(field) + 1
                );

        assertThrows(
                IllegalArgumentException.class,

                () -> withText(field, value)
        );
    }

    // ==========================================
    // Optional OS version
    // ==========================================

    @Test
    void shouldAcceptMissingOsVersion() {

        AgentRegistrationRequest request =
                withText(
                        "osVersion",
                        null
                );

        assertNull(
                request.osVersion()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "24.04",
            "6.8.0"
    })
    void shouldPreserveOptionalOsVersion(
            String version
    ) {

        AgentRegistrationRequest request =
                withText(
                        "osVersion",
                        version
                );

        assertEquals(
                version,
                request.osVersion()
        );
    }

    // ==========================================
    // CPU capacity validation
    // ==========================================

    @Test
    void shouldRejectMissingCpuCapacity() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withCapacities(
                        null,
                        MEMORY_CAPACITY,
                        DISK_CAPACITY
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            -1,
            -1000,
            Integer.MIN_VALUE
    })
    void shouldRejectNonpositiveCpuCapacity(
            int capacity
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> withCapacities(
                        capacity,
                        MEMORY_CAPACITY,
                        DISK_CAPACITY
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            1000,
            8000,
            Integer.MAX_VALUE
    })
    void shouldAcceptPositiveCpuCapacity(
            int capacity
    ) {

        AgentRegistrationRequest request =
                withCapacities(
                        capacity,
                        MEMORY_CAPACITY,
                        DISK_CAPACITY
                );

        assertEquals(
                Integer.valueOf(capacity),
                request.cpuCapacityMillicores()
        );
    }

    // ==========================================
    // Memory capacity validation
    // ==========================================

    @Test
    void shouldRejectMissingMemoryCapacity() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withCapacities(
                        CPU_CAPACITY,
                        null,
                        DISK_CAPACITY
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            -1L,
            -1024L,
            Long.MIN_VALUE
    })
    void shouldRejectNonpositiveMemoryCapacity(
            long capacity
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> withCapacities(
                        CPU_CAPACITY,
                        capacity,
                        DISK_CAPACITY
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            1024L,
            16384L,
            Long.MAX_VALUE
    })
    void shouldAcceptPositiveMemoryCapacity(
            long capacity
    ) {

        AgentRegistrationRequest request =
                withCapacities(
                        CPU_CAPACITY,
                        capacity,
                        DISK_CAPACITY
                );

        assertEquals(
                Long.valueOf(capacity),
                request.memoryCapacityMib()
        );
    }

    // ==========================================
    // Disk capacity validation
    // ==========================================

    @Test
    void shouldAcceptMissingDiskCapacity() {

        AgentRegistrationRequest request =
                withCapacities(
                        CPU_CAPACITY,
                        MEMORY_CAPACITY,
                        null
                );

        assertNull(
                request.diskCapacityMib()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            -1L,
            -1024L,
            Long.MIN_VALUE
    })
    void shouldRejectNonpositiveDiskCapacity(
            long capacity
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> withCapacities(
                        CPU_CAPACITY,
                        MEMORY_CAPACITY,
                        capacity
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            1024L,
            102400L,
            Long.MAX_VALUE
    })
    void shouldAcceptPositiveDiskCapacity(
            long capacity
    ) {

        AgentRegistrationRequest request =
                withCapacities(
                        CPU_CAPACITY,
                        MEMORY_CAPACITY,
                        capacity
                );

        assertEquals(
                Long.valueOf(capacity),
                request.diskCapacityMib()
        );
    }

    // ==========================================
    // JSON serialization contract
    // ==========================================

    @Test
    void shouldSerializeExactRegistrationProperties()
            throws Exception {

        String json =
                mapper.writeValueAsString(
                        validRequest()
                );

        JsonNode root =
                mapper.readTree(json);

        Set<String> actualFields =
                new HashSet<>();

        root.fieldNames()
                .forEachRemaining(actualFields::add);

        Set<String> expectedFields =
                Set.of(
                        "enrollmentToken",
                        "nodeName",
                        "hostname",
                        "platform",
                        "architecture",
                        "osVersion",
                        "agentVersion",
                        "cpuCapacityMillicores",
                        "memoryCapacityMib",
                        "diskCapacityMib"
                );

        assertEquals(
                expectedFields,
                actualFields
        );

        assertEquals(
                10,
                root.size()
        );
    }

    @Test
    void shouldSerializeEnrollmentTokenIntoRequest()
            throws Exception {

        JsonNode root =
                mapper.readTree(
                        mapper.writeValueAsString(
                                validRequest()
                        )
                );

        assertTrue(
                root.get("enrollmentToken")
                        .isTextual()
        );

        assertEquals(
                TOKEN,
                root.get("enrollmentToken")
                        .textValue()
        );
    }

    @Test
    void shouldSerializeMetadataAsText()
            throws Exception {

        JsonNode root =
                mapper.readTree(
                        mapper.writeValueAsString(
                                validRequest()
                        )
                );

        assertAll(

                () -> assertEquals(
                        NODE_NAME,
                        root.get("nodeName").textValue()
                ),

                () -> assertEquals(
                        HOSTNAME,
                        root.get("hostname").textValue()
                ),

                () -> assertEquals(
                        PLATFORM,
                        root.get("platform").textValue()
                ),

                () -> assertEquals(
                        ARCHITECTURE,
                        root.get("architecture").textValue()
                ),

                () -> assertEquals(
                        OS_VERSION,
                        root.get("osVersion").textValue()
                ),

                () -> assertEquals(
                        AGENT_VERSION,
                        root.get("agentVersion").textValue()
                )
        );
    }

    @Test
    void shouldSerializeCapacitiesAsIntegralNumbers()
            throws Exception {

        JsonNode root =
                mapper.readTree(
                        mapper.writeValueAsString(
                                validRequest()
                        )
                );

        assertTrue(
                root.get("cpuCapacityMillicores")
                        .isIntegralNumber()
        );

        assertTrue(
                root.get("memoryCapacityMib")
                        .isIntegralNumber()
        );

        assertTrue(
                root.get("diskCapacityMib")
                        .isIntegralNumber()
        );

        assertEquals(
                CPU_CAPACITY.intValue(),
                root.get("cpuCapacityMillicores")
                        .intValue()
        );

        assertEquals(
                MEMORY_CAPACITY.longValue(),
                root.get("memoryCapacityMib")
                        .longValue()
        );

        assertEquals(
                DISK_CAPACITY.longValue(),
                root.get("diskCapacityMib")
                        .longValue()
        );
    }

    @Test
    void shouldSerializeOptionalNullProperties()
            throws Exception {

        AgentRegistrationRequest request =
                new AgentRegistrationRequest(
                        TOKEN,
                        NODE_NAME,
                        HOSTNAME,
                        PLATFORM,
                        ARCHITECTURE,
                        null,
                        AGENT_VERSION,
                        CPU_CAPACITY,
                        MEMORY_CAPACITY,
                        null
                );

        JsonNode root =
                mapper.readTree(
                        mapper.writeValueAsString(
                                request
                        )
                );

        assertTrue(
                root.has("osVersion")
        );

        assertTrue(
                root.get("osVersion").isNull()
        );

        assertTrue(
                root.has("diskCapacityMib")
        );

        assertTrue(
                root.get("diskCapacityMib").isNull()
        );
    }

    @Test
    void shouldPreserveRequestThroughJsonRoundTrip()
            throws Exception {

        AgentRegistrationRequest original =
                validRequest();

        String json =
                mapper.writeValueAsString(original);

        AgentRegistrationRequest restored =
                mapper.readValue(
                        json,
                        AgentRegistrationRequest.class
                );

        assertEquals(
                original,
                restored
        );
    }

    // ==========================================
    // Diagnostic redaction
    // ==========================================

    @Test
    void shouldRedactEnrollmentTokenInToString() {

        String diagnostic =
                validRequest().toString();

        assertEquals(
                "AgentRegistrationRequest["
                        + "enrollmentToken=REDACTED, "
                        + "nodeMetadata=REDACTED]",
                diagnostic
        );

        assertFalse(
                diagnostic.contains(TOKEN)
        );
    }

    @Test
    void shouldRedactNodeMetadataInToString() {

        String diagnostic =
                validRequest().toString();

        assertFalse(
                diagnostic.contains(NODE_NAME)
        );

        assertFalse(
                diagnostic.contains(HOSTNAME)
        );

        assertFalse(
                diagnostic.contains(AGENT_VERSION)
        );
    }

    @Test
    void shouldNotExposeMalformedTokenInException() {

        String fictionalSecret =
                "fictional-sensitive-enrollment-value";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> withText(
                                "enrollmentToken",
                                fictionalSecret
                        )
                );

        assertEquals(
                "Invalid CloudForge secret format",
                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertNull(
                exception.getCause()
        );
    }

    @Test
    void shouldNotExposeMetadataInValidationException() {

        String fictionalMetadata =
                "private-metadata-".repeat(20);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> withText(
                                "hostname",
                                fictionalMetadata
                        )
                );

        assertEquals(
                "Invalid Hostname",
                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains(fictionalMetadata)
        );
    }
}