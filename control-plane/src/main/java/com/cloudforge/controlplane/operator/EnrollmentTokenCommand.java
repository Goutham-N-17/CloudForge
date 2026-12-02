
package com.cloudforge.controlplane.operator;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.WebApplicationType;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import org.springframework.core.env.Environment;

import org.springframework.stereotype.Component;

import java.io.PrintStream;

import java.time.Duration;

import java.util.List;
import java.util.Objects;
import java.util.Set;


@Component
@ConditionalOnProperty(
        prefix = "cloudforge.operator",
        name = "command",
        havingValue = "issue-enrollment-token"
)
public class EnrollmentTokenCommand
        implements ApplicationRunner {

    private static final Set<String> ALLOWED_OPTIONS =
            Set.of(
                    "cloudforge.operator.command",
                    "cloudforge.operator.description",
                    "cloudforge.operator.lifetime-minutes",
                    "spring.main.web-application-type"
            );

    private final EnrollmentTokenService tokenService;

    private final Environment environment;


    public EnrollmentTokenCommand(
            EnrollmentTokenService tokenService,
            Environment environment
    ) {

        this.tokenService = Objects.requireNonNull(
                tokenService
        );

        this.environment = Objects.requireNonNull(
                environment
        );
    }


    @Override
    public void run(ApplicationArguments arguments) {

        execute(
                arguments,
                System.out
        );
    }


    void execute(
            ApplicationArguments arguments,
            PrintStream output
    ) {

        Objects.requireNonNull(arguments);

        Objects.requireNonNull(output);

        validateArguments(arguments);

        String description = readOptionalArgument(
                arguments,
                "cloudforge.operator.description"
        );

        String lifetimeValue = readOptionalArgument(
                arguments,
                "cloudforge.operator.lifetime-minutes"
        );

        Duration lifetime = parseLifetime(
                lifetimeValue
        );

        IssuedEnrollmentToken issued =
                tokenService.issueToken(
                        description,
                        lifetime
                );

        output.println();

        output.println(
                "CLOUDFORGE ENROLLMENT TOKEN ISSUED"
        );

        output.println(
                "Token ID: " + issued.tokenId()
        );

        output.println(
                "Created at: " + issued.createdAt()
        );

        output.println(
                "Expires at: " + issued.expiresAt()
        );

        output.println(
                "Enrollment token: " + issued.rawToken()
        );

        output.println(
                "Store this token securely."
        );

        output.println(
                "It will not be displayed again."
        );
    }


    private void validateArguments(
            ApplicationArguments arguments
    ) {

        String webApplicationType =
                environment.getProperty(
                        "spring.main.web-application-type"
                );

        if (
                webApplicationType == null
                || !WebApplicationType.NONE.name()
                        .equalsIgnoreCase(webApplicationType)
        ) {

            throw new IllegalArgumentException(
                    "Operator command requires non-web application mode"
            );
        }

        if (!arguments.getNonOptionArgs().isEmpty()) {

            throw new IllegalArgumentException(
                    "Unexpected positional operator arguments"
            );
        }

        for (String option : arguments.getOptionNames()) {

            if (!ALLOWED_OPTIONS.contains(option)) {

                throw new IllegalArgumentException(
                        "Unsupported operator argument"
                );
            }
        }

        String command = readOptionalArgument(
                arguments,
                "cloudforge.operator.command"
        );

        if (!"issue-enrollment-token".equals(command)) {

            throw new IllegalArgumentException(
                    "Explicit enrollment token command is required"
            );
        }

        String explicitWebMode = readOptionalArgument(
                arguments,
                "spring.main.web-application-type"
        );

        if (!"none".equalsIgnoreCase(explicitWebMode)) {

            throw new IllegalArgumentException(
                    "Explicit non-web mode is required"
            );
        }
    }


    private String readOptionalArgument(
            ApplicationArguments arguments,
            String name
    ) {

        if (!arguments.containsOption(name)) {

            return null;
        }

        List<String> values =
                arguments.getOptionValues(name);

        if (
                values == null
                || values.size() != 1
                || values.getFirst().isBlank()
        ) {

            throw new IllegalArgumentException(
                    "Operator argument requires exactly one non-blank value"
            );
        }

        return values.getFirst();
    }


    private Duration parseLifetime(
            String value
    ) {

        if (value == null) {

            return null;
        }

        long minutes;

        try {

            minutes = Long.parseLong(value);

        } catch (NumberFormatException exception) {

            throw new IllegalArgumentException(
                    "Token lifetime must be an integer"
            );
        }

        if (minutes < 1 || minutes > 60) {

            throw new IllegalArgumentException(
                    "Token lifetime must be between 1 and 60 minutes"
            );
        }

        return Duration.ofMinutes(minutes);
    }
}
