
package com.cloudforge.agent;

import com.cloudforge.agent.client.ControlPlaneClient;
import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.json.AgentJson;

import java.io.IOException;

public final class NodeAgentApplication {

    private NodeAgentApplication() {
    }

    public static void main(String[] args) {

        System.exit(run());
    }

    static int run() {

        System.out.println(
                "===================================="
        );

        System.out.println(
                "       CloudForge Node Agent"
        );

        System.out.println(
                "===================================="
        );

        System.out.println(
                "Agent Version: 0.1.0-SNAPSHOT"
        );

        System.out.println(
                "Java Version: "
                        + System.getProperty("java.version")
        );

        System.out.println(
                "Operating System: "
                        + System.getProperty("os.name")
        );

        try {

            AgentConfig config =
                    AgentConfig.fromEnvironment();

            ControlPlaneClient client =
                    new ControlPlaneClient(
                            config,
                            AgentJson.createMapper()
                    );

            System.out.println(
                    "Control Plane: "
                            + config.controlPlaneUrl()
            );

            System.out.println(
                    "Checking Control Plane connectivity..."
            );

            if (!client.checkHealth()) {

                System.err.println(
                        "Control Plane health check failed."
                );

                return 1;
            }

            System.out.println(
                    "Control Plane Status: UP"
            );

            System.out.println(
                    "Agent foundation initialized successfully."
            );

            return 0;

        } catch (IllegalArgumentException exception) {

            System.err.println(
                    "Agent configuration is invalid."
            );

            return 1;

        } catch (IOException exception) {

            System.err.println(
                    "Unable to verify Control Plane connectivity."
            );

            return 1;

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            System.err.println(
                    "Agent initialization interrupted."
            );

            return 1;
        }
    }
}
