package eu.isygoit.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.isygoit.async.kafka.PlanLogKafkaProducer;
import eu.isygoit.dto.data.LogBucket;
import eu.isygoit.dto.data.LogEntry;
import eu.isygoit.dto.request.PlanningRequest;
import eu.isygoit.dto.request.SolverOptions;
import eu.isygoit.dto.response.Metrics;
import eu.isygoit.dto.response.ModelStats;
import eu.isygoit.dto.response.SolveResult;
import eu.isygoit.enums.IEnumJobStatusCode;
import eu.isygoit.enums.IEnumLogLevel;
import eu.isygoit.enums.IEnumSolverStatus;
import eu.isygoit.exception.InfeasibleException;
import eu.isygoit.exception.InvalidRequestException;
import eu.isygoit.exception.SolverBusyException;
import eu.isygoit.i18n.service.LocaleService;
import eu.isygoit.repository.PlanJobPayloadRepository;
import eu.isygoit.repository.PlanJobRepository;
import eu.isygoit.repository.PlanJobStatusView;
import eu.isygoit.service.impl.planning.PlanStageMetrics;
import eu.isygoit.service.impl.planning.PlanningService;
import eu.isygoit.solver.SolveListener;
import eu.isygoit.solver.SolveProgress;
import eu.isygoit.solver.SolverCancellationToken;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntSupplier;

/**
 * Worker side of the job lifecycle: loads a persisted job by id, claims it (CREATED -> NORMALIZING), solves it and
 * persists the terminal state. Called by the Kafka job consumer and by the local executor
 * ({@link JobDispatchService}).
 * <p>
 * Every state transition is one native statement of {@link PlanJobRepository} run in its own short transaction
 * (never one transaction around the solve). Phase 0/1 behaviour is kept: claim, stop handling; SolverBusy and
 * shutdown release the claim instead of failing the job.
 * <p>
 * Engine v2 additions: the solve gets a {@link SolveListener} that publishes throttled {@code PROGRESS} log entries
 * (best-effort: a log failure never reaches the solver), and a {@code STOPPED_FEASIBLE} result (a stop request while
 * the engine held an incumbent) is persisted while the job still ends {@code CANCELLED}. An INFEASIBLE result reaches
 * the processor as an {@link InfeasibleException} (job INFEASIBLE with its diagnostics), unchanged.
 */
@Service
@Slf4j
public class JobProcessor {
    /**
     * Minimum interval between two PROGRESS log entries of one job (the engines already throttle to about 1 s).
     */
    static final long PROGRESS_MIN_INTERVAL_NANOS = 1_000_000_000L;
    private static final String TENANT_SOLVE_LIMIT_MESSAGE_KEY = "plan.job.tenant.solve.limit";
    private final PlanningService planningService;
    private final PlanJobRepository jobRepository;
    private final PlanJobPayloadRepository jobPayloadRepository;
    private final PlanLogKafkaProducer logProducer;
    private final ObjectMapper objectMapper;
    private final JobCancellationRegistry cancellationRegistry;
    private final TransactionTemplate transactionTemplate;
    private final PlanStageMetrics planStageMetrics;
    private final JobProgressRegistry progressRegistry;
    private final PlanJobTerminalEventPublisher terminalEventPublisher;
    private final WorkerIdentity workerIdentity;
    private final int leaseSeconds;
    private final int hardTimeoutGraceSeconds;
    private final int maxSolvesPerTenant;
    private final LocaleService localeService;
    private final ScheduledExecutorService watchdogExecutor = Executors.newScheduledThreadPool(
            2, new DaemonThreadFactory());

    /**
     * Creates the processor.
     */
    public JobProcessor(
            PlanningService planningService,
            PlanJobRepository jobRepository,
            PlanJobPayloadRepository jobPayloadRepository,
            PlanLogKafkaProducer logProducer,
            ObjectMapper objectMapper,
            JobCancellationRegistry cancellationRegistry,
            PlatformTransactionManager transactionManager,
            PlanStageMetrics planStageMetrics,
            JobProgressRegistry progressRegistry,
            PlanJobTerminalEventPublisher terminalEventPublisher) {
        this(planningService, jobRepository, jobPayloadRepository, logProducer, objectMapper, cancellationRegistry,
                transactionManager, planStageMetrics, progressRegistry, terminalEventPublisher, new WorkerIdentity(),
                60, 60, 0);
    }

    public JobProcessor(
            PlanningService planningService,
            PlanJobRepository jobRepository,
            PlanJobPayloadRepository jobPayloadRepository,
            PlanLogKafkaProducer logProducer,
            ObjectMapper objectMapper,
            JobCancellationRegistry cancellationRegistry,
            PlatformTransactionManager transactionManager,
            PlanStageMetrics planStageMetrics,
            JobProgressRegistry progressRegistry,
            PlanJobTerminalEventPublisher terminalEventPublisher,
            WorkerIdentity workerIdentity,
            @Value("${app.plan.execution.lease-seconds:60}") int leaseSeconds,
            @Value("${app.plan.execution.hard-timeout-grace-seconds:60}") int hardTimeoutGraceSeconds,
            @Value("${app.plan.execution.max-solves-per-tenant:0}") int maxSolvesPerTenant) {
        this(planningService, jobRepository, jobPayloadRepository, logProducer, objectMapper, cancellationRegistry,
                transactionManager, planStageMetrics, progressRegistry, terminalEventPublisher, workerIdentity,
                leaseSeconds, hardTimeoutGraceSeconds, maxSolvesPerTenant, null);
    }

    @Autowired
    public JobProcessor(
            PlanningService planningService,
            PlanJobRepository jobRepository,
            PlanJobPayloadRepository jobPayloadRepository,
            PlanLogKafkaProducer logProducer,
            ObjectMapper objectMapper,
            JobCancellationRegistry cancellationRegistry,
            PlatformTransactionManager transactionManager,
            PlanStageMetrics planStageMetrics,
            JobProgressRegistry progressRegistry,
            PlanJobTerminalEventPublisher terminalEventPublisher,
            WorkerIdentity workerIdentity,
            @Value("${app.plan.execution.lease-seconds:60}") int leaseSeconds,
            @Value("${app.plan.execution.hard-timeout-grace-seconds:60}") int hardTimeoutGraceSeconds,
            @Value("${app.plan.execution.max-solves-per-tenant:0}") int maxSolvesPerTenant,
            LocaleService localeService) {
        if (leaseSeconds < 1) {
            throw new IllegalArgumentException("worker lease must be at least one second");
        }
        if (hardTimeoutGraceSeconds < 0) {
            throw new IllegalArgumentException("hard timeout grace must not be negative");
        }
        if (maxSolvesPerTenant < 0) {
            throw new IllegalArgumentException("maximum solves per tenant must not be negative");
        }
        this.planningService = planningService;
        this.jobRepository = jobRepository;
        this.jobPayloadRepository = jobPayloadRepository;
        this.logProducer = logProducer;
        this.objectMapper = objectMapper;
        this.cancellationRegistry = cancellationRegistry;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.planStageMetrics = planStageMetrics;
        this.progressRegistry = progressRegistry;
        this.terminalEventPublisher = terminalEventPublisher;
        this.workerIdentity = workerIdentity;
        this.leaseSeconds = leaseSeconds;
        this.hardTimeoutGraceSeconds = hardTimeoutGraceSeconds;
        this.maxSolvesPerTenant = maxSolvesPerTenant;
        this.localeService = localeService;
    }

    private static Double objective(SolveResult result) {
        return result.metrics() == null || result.metrics().search() == null
                ? null : result.metrics().search().objective();
    }

    /**
     * Message of a progress entry: {@code phase=SEARCH tier=0 solutions=3 objective=120.0 bound=100.0 gap=16.67%}
     * ({@code n/a} for unknown values; locale independent).
     */
    static String describe(SolveProgress progress) {
        return String.format(Locale.ROOT, "phase=%s tier=%d solutions=%d objective=%s bound=%s gap=%s",
                progress.phase() == null ? "n/a" : progress.phase(),
                progress.tier(),
                progress.solutionCount(),
                number(progress.objective()),
                number(progress.bestBound()),
                progress.gap() == null ? "n/a" : String.format(Locale.ROOT, "%.2f%%", progress.gap() * 100.0));
    }

    private static String number(Double value) {
        return value == null ? "n/a" : String.valueOf(value);
    }

    private static String resultMessage(SolveResult result) {
        if (result.status() != IEnumSolverStatus.Types.UNKNOWN) {
            return result.status().name();
        }
        String diagnostic = result.diagnostics() == null ? null : result.diagnostics().message();
        return diagnostic != null && !diagnostic.isBlank() && !"UNKNOWN".equalsIgnoreCase(diagnostic.trim())
                ? diagnostic.trim()
                : "No feasible timetable was found, and the solver did not prove that the model is infeasible.";
    }

    private static long elapsedNanosMillis(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private static SolveResult withQueueWait(SolveResult result, Instant submittedAt, Instant startedAt) {
        Metrics metrics = result.metrics();
        Map<String, Long> stages = metrics == null ? new TreeMap<>() : new TreeMap<>(metrics.stagesMillis());
        if (submittedAt != null && startedAt != null) {
            stages.put("queue_wait", Math.max(0L, ChronoUnit.MILLIS.between(submittedAt, startedAt)));
        }
        stages.putIfAbsent("persist", 0L);
        if (metrics == null) {
            Metrics emptyMetrics = new Metrics(0L, 0L, 0L, null, 0, null, null, List.of(),
                    stages, null, null, null);
            return result.withMetrics(emptyMetrics);
        }
        Metrics updated = metrics.withObservability(stages, metrics.presolveMillis(), metrics.usedHeapMb(),
                metrics.objectiveTerms());
        return result.withMetrics(updated);
    }

    private static SolveResult withPersistMetric(SolveResult result, long persistMillis) {
        Metrics metrics = result.metrics();
        if (metrics == null) {
            return result;
        }
        Map<String, Long> stages = new TreeMap<>(metrics.stagesMillis());
        stages.put("persist", persistMillis);
        Metrics updated = metrics.withObservability(stages, metrics.presolveMillis(), metrics.usedHeapMb(),
                metrics.objectiveTerms());
        return result.withMetrics(updated);
    }

    @PreDestroy
    void stopWatchdogExecutor() {
        watchdogExecutor.shutdownNow();
    }

    /**
     * Processes the job: no-op when the instance is shutting down, the job is unknown or already terminal, or
     * another worker owns the claim. Returns once the job reached a terminal state or its claim was released.
     *
     * @param jobId the database id of the plan job
     */
    public void process(Long jobId) {
        processInternal(jobId, null, null);
    }

    /**
     * Processes a queue message carrying the attempt and tenant captured at dispatch time.
     */
    public void process(Long jobId, int messageAttempt, String messageTenant) {
        processInternal(jobId, messageAttempt, messageTenant);
    }

    private void processInternal(Long jobId, Integer messageAttempt, String messageTenant) {
        if (cancellationRegistry.isShuttingDown()) {
            // Leave the job CREATED: the dispatch recovery sweep of a live instance re-publishes it.
            log.info("Not starting planning job {}: instance is shutting down", jobId);
            return;
        }
        PlanJobStatusView current = jobRepository.findStatusViewById(jobId).orElse(null);
        if (current == null || isTerminal(current.getStatus())) {
            return;
        }
        if (messageTenant != null && !messageTenant.equals(current.getTenant())) {
            log.warn("Ignoring planning job {} message for tenant {}; persisted tenant is {}",
                    jobId, messageTenant, current.getTenant());
            return;
        }
        if (messageAttempt != null && messageAttempt.intValue() != current.getAttempt()) {
            log.info("Ignoring stale or unexpected planning job {} message attempt {}; persisted attempt is {}",
                    jobId, messageAttempt, current.getAttempt());
            return;
        }
        String tenant = current.getTenant();
        String engine = current.getEngine();
        withDiagnosticContext(jobId, tenant, () -> processClaimed(jobId, current, tenant, engine));
    }

    private void processClaimed(Long jobId, PlanJobStatusView current, String tenant, String engine) {
        String ownerId = workerIdentity.id();

        Instant startedAt = Instant.now();
        if (!update(() -> jobRepository.claimForProcessing(
                jobId, startedAt, ownerId, leaseSeconds, current.getAttempt()))) {
            return;
        }
        try (JobCancellationRegistry.Registration registration = cancellationRegistry.register(jobId)) {
            PlanningRequest request;
            try {
                request = loadRequest(jobId);
            } catch (RuntimeException exception) {
                log.error("Could not load the request of planning job {}", jobId, exception);
                request = null;
            }
            if (request == null) {
                String message = "The stored planning request is missing or unreadable";
                long persistStartedNanos = System.nanoTime();
                if (update(() -> jobRepository.failIfNotTerminal(
                        jobId, ownerId, "REQUEST_UNAVAILABLE", message))) {
                    terminalEventPublisher.publish(jobId);
                    logTerminalMetrics(jobId, tenant, engine, "FAILED", current.getSubmittedAt(), startedAt,
                            elapsedNanosMillis(persistStartedNanos));
                }
                publishLog(jobId, tenant, engine, IEnumLogLevel.Types.ERROR, "LOAD", message, elapsedMillis(startedAt));
                return;
            }
            if (maxSolvesPerTenant > 0) {
                long activeSolves = jobRepository.countActiveSolvesForTenant(tenant);
                if (activeSolves > maxSolvesPerTenant) {
                    String message = tenantSolveLimitMessage(request);
                    if (update(() -> jobRepository.releaseClaimForTenantLimit(jobId, ownerId, message))) {
                        log.info("Released planning job {} for tenant {}: active solves {} exceed limit {}",
                                jobId, tenant, activeSolves, maxSolvesPerTenant);
                    } else {
                        log.warn("Could not release planning job {} after tenant solve limit check", jobId);
                    }
                    return;
                }
            }
            if (!update(() -> jobRepository.markSolving(jobId, ownerId, "Solving"))) {
                finishStopOrThrow(current, tenant, engine, current.getSubmittedAt(), startedAt);
                return;
            }

            SolveResult result;
            ProgressLogger progress = new ProgressLogger(jobId, tenant, engine);
            int maxTimeSeconds = request.solverOptions() == null
                    ? SolverOptions.DEFAULT_MAX_TIME_SECONDS : request.solverOptions().maxTimeSeconds();
            ScheduledFuture<?> hardTimeout = watchdogExecutor.schedule(
                    () -> enforceHardTimeout(jobId, ownerId, tenant, engine, current.getSubmittedAt(), startedAt,
                            registration.token()),
                    (long) maxTimeSeconds + hardTimeoutGraceSeconds, TimeUnit.SECONDS);
            try {
                result = planningService.solve(jobId, request, registration.token(), progress);
            } catch (InfeasibleException exception) {
                String diagnostics = serialize(exception.diagnostics());
                long persistStartedNanos = System.nanoTime();
                if (!update(() -> jobPayloadRepository.completeInfeasible(
                        jobId, ownerId, exception.getMessage(), diagnostics))) {
                    finishStopOrThrow(current, tenant, engine, current.getSubmittedAt(), startedAt);
                    return;
                }
                terminalEventPublisher.publish(jobId);
                logTerminalMetrics(jobId, tenant, engine, "INFEASIBLE", current.getSubmittedAt(), startedAt,
                        elapsedNanosMillis(persistStartedNanos));
                publishLog(jobId, tenant, engine, IEnumLogLevel.Types.WARN,
                        "SOLVE", exception.getMessage(), elapsedMillis(startedAt));
                return;
            } catch (InvalidRequestException exception) {
                long persistStartedNanos = System.nanoTime();
                if (!update(() -> jobRepository.markFailedIfSolving(
                        jobId, ownerId, exception.code(), exception.getMessage()))) {
                    finishStopOrThrow(current, tenant, engine, current.getSubmittedAt(), startedAt);
                    return;
                }
                terminalEventPublisher.publish(jobId);
                logTerminalMetrics(jobId, tenant, engine, "FAILED", current.getSubmittedAt(), startedAt,
                        elapsedNanosMillis(persistStartedNanos));
                publishLog(jobId, tenant, engine, IEnumLogLevel.Types.ERROR,
                        "VALIDATE", exception.getMessage(), elapsedMillis(startedAt));
                return;
            } catch (SolverBusyException exception) {
                log.info("Solver busy for planning job {}: {}", jobId, exception.getMessage());
                releaseForRedispatch(current, "Solver busy; the job will be dispatched again", tenant, engine,
                        current.getSubmittedAt(), startedAt);
                return;
            } catch (RuntimeException | OutOfMemoryError exception) {
                if (cancellationRegistry.isShuttingDown()) {
                    releaseForRedispatch(current, "Released on instance shutdown; the job will be dispatched again",
                            tenant, engine, current.getSubmittedAt(), startedAt);
                    return;
                }
                // An OutOfMemoryError used to escape and silently end the Kafka consumer thread: the job then sat
                // until its lease expired and was retried (and lost) again, and nothing was consumed afterwards.
                boolean outOfMemory = exception instanceof OutOfMemoryError;
                log.error("Unexpected solver failure for planning job {}", jobId, exception);
                String errorCode = outOfMemory ? "OUT_OF_MEMORY" : "JOB_PROCESSING_FAILED";
                String message = outOfMemory
                        ? "Plan Core ran out of memory while building or solving this model; raise the heap "
                        + "(-Xmx) or reduce the horizon/task count"
                        : "Planning job failed unexpectedly";
                long persistStartedNanos = System.nanoTime();
                if (!update(() -> jobRepository.markFailedIfSolving(
                        jobId, ownerId, errorCode, message))) {
                    finishStopOrThrow(current, tenant, engine, current.getSubmittedAt(), startedAt);
                    return;
                }
                terminalEventPublisher.publish(jobId);
                logTerminalMetrics(jobId, tenant, engine, "FAILED", current.getSubmittedAt(), startedAt,
                        elapsedNanosMillis(persistStartedNanos));
                publishLog(jobId, tenant, engine, IEnumLogLevel.Types.ERROR,
                        "SOLVE", message, elapsedMillis(startedAt));
                return;
            } finally {
                hardTimeout.cancel(false);
            }

            if (cancellationRegistry.isShuttingDown() && registration.token().isCancellationRequested()) {
                // Interrupted by the shutdown: the (possibly partial) result is discarded and the job is
                // given back so another instance solves it from scratch.
                releaseForRedispatch(current, "Released on instance shutdown; the job will be dispatched again",
                        tenant, engine, current.getSubmittedAt(), startedAt);
                return;
            }
            if (result.status() == IEnumSolverStatus.Types.STOPPED_FEASIBLE) {
                // A stop request met an incumbent: keep it. The job still ends CANCELLED (state machine untouched);
                // the status name goes to the message column like every other result status.
                result = withQueueWait(result, current.getSubmittedAt(), startedAt);
                recordQueueWaitMetric(result.engine() == null ? engine : result.engine(), result);
                Instant persistStartedAt = Instant.now();
                long persistStartedNanos = System.nanoTime();
                String stoppedJson = serialize(result);
                String stoppedStatus = result.status().name();
                Instant stoppedAt = Instant.now();
                Double stoppedObjective = objective(result);
                if (!update(() -> jobPayloadRepository.completeStoppedWithResult(
                        jobId, ownerId, stoppedJson, stoppedStatus, stoppedObjective, stoppedAt, stoppedStatus,
                        persistStartedAt))) {
                    // The stop was already completed meanwhile (expired STOPPING sweep): same fallback as every path.
                    finishStopOrThrow(current, tenant, engine, current.getSubmittedAt(), startedAt);
                    return;
                }
                terminalEventPublisher.publish(jobId);
                long persistMillis = elapsedNanosMillis(persistStartedNanos);
                result = withPersistMetric(result, persistMillis);
                String resultEngine = result.engine() == null ? engine : result.engine();
                planStageMetrics.recordStage("persist", resultEngine, persistMillis);
                logSolveMetrics(jobId, tenant, resultEngine, result, persistMillis);
                publishLog(jobId, tenant, engine, IEnumLogLevel.Types.INFO,
                        "SOLVE", stoppedStatus + progress.summarySuffix(), elapsedMillis(startedAt));
                return;
            }
            IEnumJobStatusCode.Types finalStatus = result.status() == IEnumSolverStatus.Types.UNKNOWN
                    ? IEnumJobStatusCode.Types.FAILED
                    : IEnumJobStatusCode.Types.SUCCEEDED;
            String errorCode = finalStatus == IEnumJobStatusCode.Types.FAILED ? "SOLVER_UNKNOWN" : null;
            result = withQueueWait(result, current.getSubmittedAt(), startedAt);
            recordQueueWaitMetric(result.engine() == null ? engine : result.engine(), result);
            Instant persistStartedAt = Instant.now();
            long persistStartedNanos = System.nanoTime();
            String resultJson = serialize(result);
            String resultStatus = result.status().name();
            Instant finishedAt = Instant.now();
            Double resultObjective = objective(result);
            String resultMessage = resultMessage(result);
            if (!update(() -> jobPayloadRepository.completeResult(
                    jobId, ownerId, finalStatus.name(), resultJson, resultStatus, resultObjective, finishedAt,
                    errorCode, resultMessage, persistStartedAt))) {
                finishStopOrThrow(current, tenant, engine, current.getSubmittedAt(), startedAt);
                return;
            }
            terminalEventPublisher.publish(jobId);
            long persistMillis = elapsedNanosMillis(persistStartedNanos);
            result = withPersistMetric(result, persistMillis);
            String resultEngine = result.engine() == null ? engine : result.engine();
            planStageMetrics.recordStage("persist", resultEngine, persistMillis);
            logSolveMetrics(jobId, tenant, resultEngine, result, persistMillis);
            String terminalMessage = finalStatus == IEnumJobStatusCode.Types.FAILED
                    ? resultStatus + ": " + resultMessage : resultStatus;
            publishLog(jobId, tenant, engine,
                    finalStatus == IEnumJobStatusCode.Types.FAILED
                            ? IEnumLogLevel.Types.ERROR : IEnumLogLevel.Types.INFO,
                    "SOLVE", terminalMessage, elapsedMillis(startedAt));
        }
    }

    private void withDiagnosticContext(Long jobId, String tenant, Runnable task) {
        String previousTenant = MDC.get("tenant");
        String previousJobId = MDC.get("jobId");
        if (tenant == null) {
            MDC.remove("tenant");
        } else {
            MDC.put("tenant", tenant);
        }
        MDC.put("jobId", String.valueOf(jobId));
        try {
            task.run();
        } finally {
            restoreMdc("tenant", previousTenant);
            restoreMdc("jobId", previousJobId);
        }
    }

    private void restoreMdc(String key, String previousValue) {
        if (previousValue == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previousValue);
        }
    }

    private PlanningRequest loadRequest(Long jobId) {
        String json = jobPayloadRepository.findRequestJson(jobId).orElse(null);
        if (json == null) {
            return null;
        }

        try {
            return objectMapper.readValue(json, PlanningRequest.class);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not deserialize the persisted planning request", exception);
        }
    }

    private String tenantSolveLimitMessage(PlanningRequest request) {
        if (localeService == null) {
            return TENANT_SOLVE_LIMIT_MESSAGE_KEY;
        }
        String language = request == null || request.meta() == null || request.meta().locale() == null
                || request.meta().locale().isBlank() ? "en" : request.meta().locale();
        Locale requestedLocale = Locale.forLanguageTag(language.replace('_', '-'));
        String message = localeService.getMessage(TENANT_SOLVE_LIMIT_MESSAGE_KEY, requestedLocale);
        if (message == null || message.isBlank() || message.equals(TENANT_SOLVE_LIMIT_MESSAGE_KEY)) {
            message = localeService.getMessage(TENANT_SOLVE_LIMIT_MESSAGE_KEY, Locale.ENGLISH);
        }
        if (message == null || message.isBlank() || message.equals(TENANT_SOLVE_LIMIT_MESSAGE_KEY)) {
            throw new IllegalStateException("Missing translation for " + TENANT_SOLVE_LIMIT_MESSAGE_KEY);
        }
        return message;
    }

    /**
     * Runs one modifying repository statement in its own transaction.
     *
     * @return true when at least one row was changed
     */
    private boolean update(IntSupplier statement) {
        Boolean changed = transactionTemplate.execute(status -> statement.getAsInt() > 0);
        return Boolean.TRUE.equals(changed);
    }

    private void enforceHardTimeout(
            Long jobId,
            String ownerId,
            String tenant,
            String engine,
            Instant submittedAt,
            Instant startedAt,
            SolverCancellationToken token) {
        String message = "Solver exceeded the hard timeout";
        long persistStartedNanos = System.nanoTime();
        try {
            boolean failed = update(
                    () -> jobRepository.markFailedIfSolving(jobId, ownerId, "SOLVER_OVERRUN", message));
            token.cancel();
            if (failed) {
                terminalEventPublisher.publish(jobId);
                logTerminalMetrics(jobId, tenant, engine, "FAILED", submittedAt, startedAt,
                        elapsedNanosMillis(persistStartedNanos));
                log.error("SOLVER_OVERRUN for planning job {} after maxTimeSeconds plus {}s grace",
                        jobId, hardTimeoutGraceSeconds);
            }
        } finally {
            token.cancel();
        }
    }

    /**
     * Gives the claim back (NORMALIZING/SOLVING -> CREATED, dispatch attempts unchanged). When the state moved on
     * meanwhile (a user stop), the regular stop completion applies.
     */
    private void releaseForRedispatch(PlanJobStatusView job, String message, String tenant, String engine,
                                      Instant submittedAt, Instant startedAt) {
        Long jobId = job.getId();
        if (update(() -> jobRepository.releaseClaim(jobId, workerIdentity.id(), message))) {
            log.info("Released the claim of planning job {}: {}", jobId, message);
            return;
        }
        finishStopOrThrow(job, tenant, engine, submittedAt, startedAt);
    }

    private void finishStopOrThrow(
            PlanJobStatusView job, String tenant, String engine, Instant submittedAt, Instant startedAt) {
        Long jobId = job.getId();
        long persistStartedNanos = System.nanoTime();
        String ownerId = workerIdentity.id();
        if (update(() -> jobRepository.completeStopped(jobId, ownerId))) {
            terminalEventPublisher.publish(jobId);
            logTerminalMetrics(jobId, tenant, engine, "CANCELLED", submittedAt, startedAt,
                    elapsedNanosMillis(persistStartedNanos));
            return;
        }
        PlanJobStatusView current = jobRepository.findStatusViewById(jobId)
                .orElseThrow(() -> new IllegalStateException(
                        "Planning job disappeared while processing: " + jobId));
        if (isTerminal(current.getStatus())) {
            return;
        }
        if (!ownerId.equals(current.getWorkerId()) || !jobRepository.ownsActiveLease(jobId, ownerId)) {
            log.warn("Worker {} lost ownership of planning job {}; dropping its result",
                    ownerId, jobId);
            return;
        }
        throw new IllegalStateException(
                "Could not complete the planning job after its state changed to " + current.getStatus());
    }

    private void logTerminalMetrics(Long jobId, String tenant, String engine, String status, Instant submittedAt,
                                    Instant startedAt, long persistMillis) {
        Map<String, Long> stages = new TreeMap<>();
        if (submittedAt != null && startedAt != null) {
            stages.put("queue_wait", Math.max(0L, ChronoUnit.MILLIS.between(submittedAt, startedAt)));
        }
        stages.put("persist", persistMillis);
        stages.forEach((stage, duration) -> planStageMetrics.recordStage(stage, engine, duration));
        log.info("Planning job metrics jobId={} tenant={} engine={} status={} durationMs={} stagesMs={} "
                        + "persistMs={} vars={} constraints={} intervals={} objectiveTerms={} presolveMs={} heapMb={}",
                jobId, tenant, engine, status, elapsedMillis(startedAt), stages, persistMillis,
                null, null, null, null, null, null);
    }

    private void publishLog(Long jobId, String tenant, String engine, IEnumLogLevel.Types level, String step,
                            String message, long duration) {
        Instant now = Instant.now();
        Instant bucket = LogBucket.start(now);
        logProducer.publish(new LogEntry(jobId, tenant, bucket, now,
                UUID.randomUUID(), level, step,
                engine == null ? SolverOptions.DEFAULT_ENGINE : engine,
                message, null, duration, null, null));
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize the planning job payload", e);
        }
    }

    private long elapsedMillis(Instant startedAt) {
        return ChronoUnit.MILLIS.between(startedAt, Instant.now());
    }

    private void recordQueueWaitMetric(String engine, SolveResult result) {
        Metrics metrics = result.metrics();
        if (metrics != null && metrics.stagesMillis().containsKey("queue_wait")) {
            planStageMetrics.recordStage("queue_wait", engine, metrics.stagesMillis().get("queue_wait"));
        }
    }

    private void logSolveMetrics(Long jobId, String tenant, String engine, SolveResult result, long persistMillis) {
        Metrics metrics = result.metrics();
        ModelStats model = metrics == null ? null : metrics.model();
        log.info("Planning job metrics jobId={} tenant={} engine={} engineSelectionReason={} status={} durationMs={} stagesMs={} "
                        + "persistMs={} vars={} constraints={} intervals={} objectiveTerms={} presolveMs={} heapMb={}",
                jobId, tenant, engine, result.engineSelectionReason(), result.status(),
                metrics == null ? null : metrics.durationMillis(),
                metrics == null ? Map.of() : metrics.stagesMillis(),
                persistMillis,
                model == null ? null : (long) model.boolVars() + model.intVars(),
                model == null ? null : model.constraints(),
                model == null ? null : model.intervals(),
                metrics == null ? null : metrics.objectiveTerms(),
                metrics == null ? null : metrics.presolveMillis(),
                metrics == null ? null : metrics.usedHeapMb());
    }

    private boolean isTerminal(IEnumJobStatusCode.Types status) {
        return status == IEnumJobStatusCode.Types.SUCCEEDED
                || status == IEnumJobStatusCode.Types.INFEASIBLE
                || status == IEnumJobStatusCode.Types.FAILED
                || status == IEnumJobStatusCode.Types.CANCELLED;
    }

    private static final class DaemonThreadFactory implements ThreadFactory {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "plan-job-hard-timeout");
            thread.setDaemon(true);
            return thread;
        }
    }

    /**
     * Throttled progress publisher handed to the engine: at most one {@code PROGRESS} INFO entry per
     * {@link #PROGRESS_MIN_INTERVAL_NANOS}, every event is remembered so the final log line can carry the last
     * objective / bound / solution count. Never throws and never blocks on the log pipeline (the producer is
     * fire-and-forget), so a solver callback thread is never delayed or broken by logging.
     */
    final class ProgressLogger implements SolveListener {
        private final Long jobId;
        private final String tenant;
        private final String engine;
        private long lastPublishedNanos;
        private boolean published;
        private volatile SolveProgress latest;

        ProgressLogger(Long jobId, String tenant, String engine) {
            this.jobId = jobId;
            this.tenant = tenant;
            this.engine = engine;
        }

        @Override
        public void onProgress(SolveProgress progress) {
            if (progress == null) {
                return;
            }
            latest = progress;
            progressRegistry.update(jobId, progress);
            try {
                long now = System.nanoTime();
                synchronized (this) {
                    if (published && now - lastPublishedNanos < PROGRESS_MIN_INTERVAL_NANOS) {
                        return;
                    }
                    published = true;
                    lastPublishedNanos = now;
                }
                publishLog(jobId, tenant, engine, IEnumLogLevel.Types.INFO, "PROGRESS",
                        describe(progress), progress.elapsedMillis());
            } catch (RuntimeException exception) {
                log.debug("Progress log of planning job {} dropped", jobId, exception);
            }
        }

        /**
         * @return {@code " (last: ...)"} describing the last progress event, or an empty string when none arrived
         */
        String summarySuffix() {
            SolveProgress last = latest;
            return last == null ? "" : " (last: " + describe(last) + ")";
        }

        /**
         * @return the latest progress event, or {@code null} when the engine reported none
         */
        SolveProgress latest() {
            return latest;
        }
    }
}
