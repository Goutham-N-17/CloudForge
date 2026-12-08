package com.cloudforge.agent;

import com.cloudforge.agent.client.ControlPlaneClient;
import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.enrollment.AgentEnrollmentService;
import com.cloudforge.agent.enrollment.DefaultRegistrationRequestFactory;
import com.cloudforge.agent.enrollment.EnrollmentInput;
import com.cloudforge.agent.enrollment.RegistrationException;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.identity.AgentInstanceLock;
import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.agent.resource.ResourceCollector;
import com.cloudforge.agent.resource.LinuxResourceCollector;

import java.io.IOException;

public final class NodeAgentApplication {

        private static final String AGENT_VERSION = "0.1.0-SNAPSHOT";

        private NodeAgentApplication() {
        }

        public static void main(String[] args) {

                System.exit(run());
        }

        static int run() {

                System.out.println("==============================");
                System.out.println("CloudForge Node Agent");
                System.out.println("==============================");

                System.out.println(
                                "Agent Version: " + AGENT_VERSION);

                System.out.println(
                                "Java Version: "
                                                + System.getProperty("java.version"));

                System.out.println(
                                "Operating System: "
                                                + System.getProperty("os.name"));

                try {

                        AgentConfig config = AgentConfig.fromEnvironment();

                        try (AgentInstanceLock instanceLock = AgentInstanceLock.acquire(
                                        config.agentHome())) {

                                System.out.println(
                                                "Agent instance lock acquired");

                                ControlPlaneClient client = new ControlPlaneClient(
                                                config,
                                                AgentJson.createMapper());

                                ResourceCollector resourceCollector = new LinuxResourceCollector(
                                                config.agentHome());

                                AgentEnrollmentService enrollment = new AgentEnrollmentService(

                                                config,

                                                instanceLock,

                                                client::register,

                                                new DefaultRegistrationRequestFactory(
                                                                AGENT_VERSION,
                                                                resourceCollector),

                                                EnrollmentInput::fromEnvironment);

                                AgentIdentity identity = enrollment.initialize();

                                System.out.println(
                                                "Agent identity initialized successfully");

                                System.out.println(
                                                "Node ID: " + identity.nodeId());

                                System.out.println(
                                                "Registration Epoch: "
                                                                + identity.registrationEpoch());

                                System.out.println(
                                                "Heartbeat Interval: "
                                                                + identity.heartbeatIntervalSeconds()
                                                                + " seconds");

                                return 0;
                        }

                } catch (RegistrationException exception) {

                        System.err.println(
                                        "Agent registration failed: "
                                                        + exception.reason().name());

                        System.err.println(
                                        "Registration outcome: "
                                                        + exception.outcome().name());

                        return 1;

                } catch (IllegalArgumentException exception) {

                        System.err.println(
                                        "Invalid Agent configuration");

                        return 1;

                } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                        System.err.println(
                                        "Agent initialization interrupted");

                        return 1;

                } catch (IOException exception) {

                        System.err.println(
                                        "Agent initialization failed");

                        System.err.println(
                                        "Check Agent configuration and persistent "
                                                        + "enrollment state");

                        return 1;
                }
        }
}