package com.cloudforge.agent;

import com.cloudforge.agent.client.ControlPlaneClient;
import com.cloudforge.agent.config.AgentConfig;

import com.cloudforge.agent.enrollment.AgentEnrollmentService;
import com.cloudforge.agent.enrollment.DefaultRegistrationRequestFactory;
import com.cloudforge.agent.enrollment.EnrollmentInput;
import com.cloudforge.agent.enrollment.RegistrationException;

import com.cloudforge.agent.heartbeat.HeartbeatException;
import com.cloudforge.agent.heartbeat.HeartbeatLoop;
import com.cloudforge.agent.heartbeat.HeartbeatRetryPolicy;

import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.identity.AgentInstanceLock;
import com.cloudforge.agent.identity.CredentialStore;
import com.cloudforge.agent.identity.EnrollmentAttemptStore;
import com.cloudforge.agent.identity.HeartbeatSequenceStore;

import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandResultException;

import com.cloudforge.agent.command.execution.CommandDispatcher;
import com.cloudforge.agent.command.execution.CommandExecutionEligibility;
import com.cloudforge.agent.command.execution.CommandPayloadValidator;

import com.cloudforge.agent.command.execution.executor.NoOpCommandExecutor;
import com.cloudforge.agent.command.execution.executor.WorkloadCommandExecutor;

import com.cloudforge.agent.command.runtime.CommandProcessor;
import com.cloudforge.agent.command.runtime.CommandPollingLoop;

import com.cloudforge.agent.runtime.AgentRuntimeSupervisor;

import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.agent.workload.docker.DockerWorkloadRuntime;
import com.cloudforge.agent.workload.report.ReportTrigger;
import com.cloudforge.agent.workload.report.ReportingWorkloadRuntime;
import com.cloudforge.agent.workload.report.WorkloadReportException;
import com.cloudforge.agent.workload.report.WorkloadStatusReporter;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.NodeStatus;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.agent.resource.ResourceCollector;
import com.cloudforge.agent.resource.LinuxResourceCollector;

import java.io.IOException;
import java.time.Clock;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class NodeAgentApplication {

        private static final String AGENT_VERSION = "0.1.0-SNAPSHOT";

        private enum StartupMode {

                RUN,

                INITIALIZE_ONLY,

                INITIALIZE_HEARTBEAT_SEQUENCE
        }

        private NodeAgentApplication() {
        }

        public static void main(String[] args) {

                System.exit(run(args));
        }

        static int run() {

                return run(new String[0]);
        }

        static int run(String[] args) {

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

                Thread agentThread = Thread.currentThread();

                CountDownLatch shutdownComplete = new CountDownLatch(1);

                Thread shutdownHook = new Thread(() -> {

                        agentThread.interrupt();

                        try {

                                shutdownComplete.await(
                                                15,
                                                TimeUnit.SECONDS);

                        } catch (InterruptedException exception) {

                                Thread.currentThread().interrupt();
                        }

                }, "cloudforge-agent-shutdown");

                try {

                        StartupMode mode = parseMode(args);

                        AgentConfig config = AgentConfig.fromEnvironment();

                        Runtime.getRuntime().addShutdownHook(
                                        shutdownHook);

                        try (
                                        AgentInstanceLock instanceLock = AgentInstanceLock.acquire(
                                                        config.agentHome())) {

                                System.out.println(
                                                "Agent instance lock acquired");

                                HeartbeatSequenceStore sequenceStore = new HeartbeatSequenceStore(
                                                instanceLock);

                                if (mode == StartupMode.INITIALIZE_HEARTBEAT_SEQUENCE) {

                                        initializeLegacySequence(
                                                        config,
                                                        instanceLock,
                                                        sequenceStore);

                                        return 0;
                                }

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

                                if (mode == StartupMode.INITIALIZE_ONLY) {

                                        return 0;
                                }

                                // Never reset or recreate missing sequence
                                // state during normal Agent startup.

                                sequenceStore.load(identity);

                                // ========================================================
                                // Command execution infrastructure
                                // ========================================================

                                CommandPayloadValidator payloadValidator = new CommandPayloadValidator();

                                NoOpCommandExecutor noOpExecutor = new NoOpCommandExecutor(
                                                payloadValidator);

                                ReportTrigger reportTrigger = new ReportTrigger();

                                WorkloadRuntime workloadRuntime = new ReportingWorkloadRuntime(
                                                new DockerWorkloadRuntime(System.out::println),
                                                reportTrigger::request);

                                Clock clock = Clock.systemUTC();

                                CommandDispatcher dispatcher = new CommandDispatcher(
                                                List.of(
                                                                noOpExecutor,
                                                                new WorkloadCommandExecutor(
                                                                                CommandType.WORKLOAD_START,
                                                                                workloadRuntime,
                                                                                clock),
                                                                new WorkloadCommandExecutor(
                                                                                CommandType.WORKLOAD_STOP,
                                                                                workloadRuntime,
                                                                                clock),
                                                                new WorkloadCommandExecutor(
                                                                                CommandType.WORKLOAD_RESTART,
                                                                                workloadRuntime,
                                                                                clock)));

                                CommandExecutionEligibility eligibility = new CommandExecutionEligibility();

                                CommandProcessor commandProcessor = new CommandProcessor(
                                                client,
                                                eligibility,
                                                dispatcher);

                                CommandPollingLoop commandPollingLoop = new CommandPollingLoop(
                                                identity,
                                                commandProcessor,
                                                System.out::println);

                                // ========================================================
                                // Initial readiness coordination
                                // ========================================================

                                AtomicReference<AgentRuntimeSupervisor> supervisorReference = new AtomicReference<>();

                                // ========================================================
                                // Workload status reporting
                                // ========================================================

                                WorkloadStatusReporter statusReporter = new WorkloadStatusReporter(
                                                identity,
                                                workloadRuntime,
                                                sequenceStore::reserveNext,
                                                client::reportWorkloadStatus,
                                                client::reportWorkloadInventory,
                                                reportTrigger::await,
                                                System.out::println);

                                // ========================================================
                                // Heartbeat worker
                                // ========================================================

                                HeartbeatLoop heartbeatLoop = new HeartbeatLoop(

                                                identity,

                                                resourceCollector,

                                                sequenceStore::reserveNext,

                                                client::heartbeat,

                                                new HeartbeatRetryPolicy(),

                                                duration -> Thread.sleep(duration),

                                                System.out::println,

                                                response -> {

                                                        if (response.status() == NodeStatus.READY) {

                                                                supervisorReference.get()
                                                                                .signalReady();
                                                        }

                                                        // Registration and a recovery from
                                                        // UNREACHABLE require an inventory.
                                                        if (response.reconciliationRequired()) {

                                                                statusReporter.requestInventory();
                                                        }
                                                });

                                // ========================================================
                                // Independent worker supervision
                                // ========================================================

                                AgentRuntimeSupervisor supervisor = new AgentRuntimeSupervisor(

                                                heartbeatLoop::run,

                                                commandPollingLoop::run,

                                                statusReporter::run,

                                                System.out::println);

                                // Publish the supervisor before starting either worker.

                                supervisorReference.set(supervisor);

                                System.out.println(
                                                "Supported command types: "
                                                                + dispatcher.supportedCommandTypes());

                                supervisor.run();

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

                } catch (HeartbeatException exception) {

                        System.err.println(
                                        "Agent heartbeat terminated: "
                                                        + exception.reason().name());

                        return 1;

                } catch (CommandClaimException exception) {

                        System.err.println(
                                        "Agent command claiming terminated: "
                                                        + exception.reason().name());

                        System.err.println(
                                        "Allocation outcome uncertain: "
                                                        + exception.isAllocationOutcomeUncertain());

                        return 1;

                } catch (CommandResultException exception) {

                        System.err.println(
                                        "Agent command result reporting terminated: "
                                                        + exception.reason().name());

                        System.err.println(
                                        "Result submission outcome uncertain: "
                                                        + exception.isSubmissionOutcomeUncertain());

                        return 1;
                } catch (WorkloadReportException exception) {

                        System.err.println(
                                        "Agent workload reporting terminated: "
                                                        + exception.reason().name());

                        return 1;

                } catch (IllegalArgumentException exception) {

                        System.err.println(
                                        "Invalid Agent configuration or startup mode");

                        return 1;

                } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                        System.out.println(
                                        "Agent interrupted; stopping safely");

                        return 0;

                } catch (IOException exception) {

                        System.err.println(
                                        "Agent initialization or execution failed");

                        System.err.println(
                                        "Check Agent configuration and persistent state");

                        return 1;

                } finally {

                        shutdownComplete.countDown();

                        try {

                                Runtime.getRuntime().removeShutdownHook(
                                                shutdownHook);

                        } catch (IllegalStateException ignored) {

                                // JVM shutdown is already in progress.
                        }
                }
        }

        private static StartupMode parseMode(
                        String[] args) {

                if (args.length == 0) {

                        return StartupMode.RUN;
                }

                if (args.length != 1) {

                        throw new IllegalArgumentException(
                                        "Invalid startup arguments");
                }

                return switch (args[0]) {

                        case "--initialize-only" ->
                                StartupMode.INITIALIZE_ONLY;

                        case "--initialize-heartbeat-sequence" ->
                                StartupMode.INITIALIZE_HEARTBEAT_SEQUENCE;

                        default ->
                                throw new IllegalArgumentException(
                                                "Unknown startup mode");
                };
        }

        private static void initializeLegacySequence(
                        AgentConfig config,
                        AgentInstanceLock instanceLock,
                        HeartbeatSequenceStore sequenceStore) throws IOException {

                AgentIdentity identity = new CredentialStore(instanceLock)
                                .load()
                                .orElseThrow(
                                                () -> new IOException(
                                                                "Existing identity is required"));

                if (!identity.matchesControlPlane(
                                config.controlPlaneUrl())
                                || !identity.matchesNodeName(
                                                config.nodeName())) {

                        throw new IOException(
                                        "Configured identity mismatch");
                }

                if (new EnrollmentAttemptStore(instanceLock)
                                .load().isPresent()) {

                        throw new IOException(
                                        "Pending enrollment must be resolved first");
                }

                // Operator must independently verify that the
                // server-side heartbeat sequence is zero.

                sequenceStore.initializeNew(identity);

                System.out.println(
                                "Heartbeat sequence initialized successfully");

                System.out.println(
                                "Node ID: " + identity.nodeId());

                System.out.println(
                                "Last reserved sequence: 0");
        }
}