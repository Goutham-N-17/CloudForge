
package com.cloudforge.controlplane.node.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record NodeRegistrationRequest(

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        String enrollmentToken,

        @NotBlank
        @Size(max = 128)
        @Pattern(regexp = "[^\\x00]*")
        String nodeName,

        @NotBlank
        @Size(max = 255)
        @Pattern(regexp = "[^\\x00]*")
        String hostname,

        @NotBlank
        @Size(max = 50)
        @Pattern(regexp = "[^\\x00]*")
        String platform,

        @NotBlank
        @Size(max = 50)
        @Pattern(regexp = "[^\\x00]*")
        String architecture,

        @Size(max = 128)
        @Pattern(regexp = "[^\\x00]*")
        String osVersion,

        @NotBlank
        @Size(max = 50)
        @Pattern(regexp = "[^\\x00]*")
        String agentVersion,

        @NotNull
        @Positive
        Integer cpuCapacityMillicores,

        @NotNull
        @Positive
        Long memoryCapacityMib,

        @Positive
        Long diskCapacityMib

) {

    @Override
    public String toString() {

        return "NodeRegistrationRequest["
                + "enrollmentToken=REDACTED, "
                + "nodeMetadata=REDACTED"
                + "]";
    }
}