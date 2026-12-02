package eu.isygoit.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.isygoit.async.kafka.PlanLogKafkaProducer;
import eu.isygoit.dto.data.LogEntry;
import eu.isygoit.dto.request.PlanningMeta;
import eu.isygoit.dto.request.PlanningRequest;
import eu.isygoit.dto.response.Diagnostics;
import eu.isygoit.dto.response.PlanningSolution;
import eu.isygoit.dto.response.SolveResult;
import eu.isygoit.enums.IEnumJobStatusCode;
import eu.isygoit.enums.IEnumLogLevel;
import eu.isygoit.enums.IEnumSolverStatus;
import eu.isygoit.exception.InfeasibleException;
import eu.isygoit.exception.SolverBusyException;
import eu.isygoit.i18n.service.LocaleService;
import eu.isygoit.repository.PlanJobRepository;
import eu.isygoit.repository.PlanJobPayloadRepository;
import eu.isygoit.repository.PlanJobStatusView;
import eu.isygoit.service.impl.planning.PlanStageMetrics;
import eu.isygoit.service.impl.planning.PlanningService;
import eu.isygoit.solver.SolveListener;
import eu.isygoit.solver.SolveProgress;
import eu.isygoit.solver.SolverCancellationToken;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class JobProcessorReliabilityTest {
    private static final Long JOB_ID = 42L;

    private final PlanningService planningService = mock(PlanningService.class);
    private final PlanJobRepository jobRepository = mock(PlanJobRepository.class);
    private final PlanJobPayloadRepository payloadRepository = mock(PlanJobPayloadRepository.class);
    private final PlanLogKafkaProducer logProducer = mock(PlanLogKafkaProducer.class);
    private final PlanJobTerminalEventPublisher terminalEventPublisher = mock(PlanJobTerminalEventPublisher.class);
    private final JobCancellationRegistry cancellationRegistry = new JobCancellationRegistry();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final JobProcessor jobProcessor = new JobProcessor(
            planningService, jobRepository, payloadRepository, logProducer, objectMapper, cancellationRegistry,
            mock(PlatformTransactionManager.class), mock(PlanStageMetrics.class), new JobProgressRegistry(),
            terminalEventPublisher);

    private static SolveResult stoppedResult() {
        return new SolveResult(IEnumSolverStatus.Types.STOPPED_FEASIBLE,
                new PlanningSolution(List.of(), List.of(), List.of(), List.of(), List.of(), 0.5),
                List.of(), null, null);
    }

    private void jobIsCreated() throws Exception {
        PlanJobStatusView view = mock(PlanJobStatusView.class);
        when(view.getId()).thenReturn(JOB_ID);
        when(view.getTenant()).thenReturn("test-tenant");
        when(view.getEngine()).thenReturn("cp_sat");
        when(view.getStatus()).thenReturn(IEnumJobStatusCode.Types.CREATED);
        when(jobRepository.findStatusViewById(JOB_ID)).thenReturn(Optional.of(view));
        when(payloadRepository.findRequestJson(JOB_ID)).thenReturn(Optional.of(objectMapper.writeValueAsString(request())));
    }

    @Test
    void doesNotProcessJobWhenAnotherWorkerOwnsTheClaim() throws Exception {
        jobIsCreated();
        when(jobRepository.claimForProcessing(eq(JOB_ID), any(Instant.class), anyString(), anyInt(), anyInt()))
                .thenReturn(0);

        jobProcessor.process(JOB_ID);

        verify(planningService, never()).solve(any(Long.class), any(), any(SolverCancellationToken.class), any(SolveListener.class));
        verify(jobRepository, never()).markSolving(any(), anyString(), any());
        verify(jobRepository, never()).markFailedIfSolving(any(), anyString(), any(), any());
    }

    @Test
    void ignoresUnknownAndTerminalJobs() {
        jobProcessor.process(JOB_ID);

        PlanJobStatusView done = mock(PlanJobStatusView.class);
        when(done.getStatus()).thenReturn(IEnumJobStatusCode.Types.SUCCEEDED);
        when(jobRepository.findStatusViewById(7L)).thenReturn(Optional.of(done));
        jobProcessor.process(7L);

        verify(jobRepository, never()).claimForProcessing(any(), any(), anyString(), anyInt(), anyInt());
    }

    @Test
    void ignoresMessagesFromAnOlderRunAttempt() throws Exception {
        jobIsCreated();

        jobProcessor.process(JOB_ID, 1, "test-tenant");

        verify(jobRepository, never()).claimForProcessing(any(), any(), anyString(), anyInt(), anyInt());
        verify(planningService, never()).solve(any(Long.class), any(), any(), any());
    }

    @Test
    void ignoresMessagesForAnotherTenant() throws Exception {
        jobIsCreated();

        jobProcessor.process(JOB_ID, 0, "other-tenant");

        verify(jobRepository, never()).claimForProcessing(any(), any(), anyString(), anyInt(), anyInt());
        verify(planningService, never()).solve(any(Long.class), any(), any(), any());
    }

    @Test
    void releasesClaimWhenTheConfiguredTenantSolveLimitIsExceeded() throws Exception {
        jobIsCreated();
        when(jobRepository.claimForProcessing(eq(JOB_ID), any(Instant.class), anyString(), anyInt(), anyInt()))
                .thenReturn(1);
        when(jobRepository.countActiveSolvesForTenant("test-tenant")).thenReturn(2L);
        LocaleService localeService = mock(LocaleService.class);
        when(localeService.getMessage(eq("plan.job.tenant.solve.limit"), eq(Locale.ENGLISH)))
                .thenReturn("localized-limit-message");
        JobProcessor limitedProcessor = new JobProcessor(
                planningService, jobRepository, payloadRepository, logProducer, objectMapper, cancellationRegistry,
                mock(PlatformTransactionManager.class), mock(PlanStageMetrics.class), new JobProgressRegistry(),
                terminalEventPublisher, new WorkerIdentity(), 60, 60, 1, localeService);

        limitedProcessor.process(JOB_ID);

        verify(jobRepository).countActiveSolvesForTenant("test-tenant");
        verify(jobRepository).releaseClaimForTenantLimit(eq(JOB_ID), anyString(), eq("localized-limit-message"));
        verify(planningService, never()).solve(any(Long.class), any(), any(), any());
        verify(jobRepository, never()).markSolving(any(), anyString(), any());
    }

    @Test
    void completesStopRequestBeforeStartingTheSolver() throws Exception {
        jobIsCreated();
        when(jobRepository.claimForProcessing(eq(JOB_ID), any(Instant.class), anyString(), anyInt(), anyInt()))
                .thenReturn(1);
        when(jobRepository.markSolving(eq(JOB_ID), anyString(), any())).thenReturn(0);
        when(jobRepository.completeStopped(eq(JOB_ID), anyString())).thenReturn(1);

        jobProcessor.process(JOB_ID);

        verify(planningService, never()).solve(any(Long.class), any(), any(SolverCancellationToken.class), any(SolveListener.class));
        verify(jobRepository).completeStopped(eq(JOB_ID), anyString());
    }

    @Test
    void marksUnexpectedSolverFailureAsTerminalJobFailure() throws Exception {
        jobIsCreated();
        when(jobRepository.claimForProcessing(eq(JOB_ID), any(Instant.class), anyString(), anyInt(), anyInt()))
                .thenReturn(1);
        when(jobRepository.markSolving(eq(JOB_ID), anyString(), any())).thenReturn(1);
        doThrow(new IllegalStateException("solver crashed"))
                .when(planningService).solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class), any(SolveListener.class));
        when(jobRepository.markFailedIfSolving(
                eq(JOB_ID), anyString(), eq("JOB_PROCESSING_FAILED"), any())).thenReturn(1);

        jobProcessor.process(JOB_ID);

        verify(jobRepository).markFailedIfSolving(eq(JOB_ID), anyString(), eq("JOB_PROCESSING_FAILED"),
                eq("Planning job failed unexpectedly"));
        verify(logProducer).publish(org.mockito.ArgumentMatchers.argThat(
                (LogEntry entry) -> JOB_ID.equals(entry.jobId()) && "test-tenant".equals(entry.tenant())));
    }

    @Test
    void solverBusyReleasesTheClaimInsteadOfFailingTheJob() throws Exception {
        jobIsCreated();
        when(jobRepository.claimForProcessing(eq(JOB_ID), any(Instant.class), anyString(), anyInt(), anyInt()))
                .thenReturn(1);
        when(jobRepository.markSolving(eq(JOB_ID), anyString(), any())).thenReturn(1);
        doThrow(new SolverBusyException(2, 30))
                .when(planningService).solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class), any(SolveListener.class));
        when(jobRepository.releaseClaim(eq(JOB_ID), anyString(), any())).thenReturn(1);

        jobProcessor.process(JOB_ID);

        verify(jobRepository).releaseClaim(eq(JOB_ID), anyString(), any());
        verify(jobRepository, never()).markFailedIfSolving(any(), anyString(), any(), any());
    }

    @Test
    void doesNotStartJobsWhileShuttingDown() {
        cancellationRegistry.beginShutdown();

        jobProcessor.process(JOB_ID);

        verify(jobRepository, never()).claimForProcessing(any(), any(), anyString(), anyInt(), anyInt());
    }

    @Test
    void solveInterruptedByShutdownIsReleasedNotCompleted() throws Exception {
        jobIsCreated();
        when(jobRepository.claimForProcessing(eq(JOB_ID), any(Instant.class), anyString(), anyInt(), anyInt()))
                .thenReturn(1);
        when(jobRepository.markSolving(eq(JOB_ID), anyString(), any())).thenReturn(1);
        when(jobRepository.releaseClaim(eq(JOB_ID), anyString(), any())).thenReturn(1);
        when(planningService.solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class),
                any(SolveListener.class)))
                .thenAnswer(invocation -> {
                    cancellationRegistry.beginShutdown();
                    cancellationRegistry.cancelAll();
                    return new SolveResult(IEnumSolverStatus.Types.FEASIBLE, null, List.of(), null, null);
                });

        jobProcessor.process(JOB_ID);

        verify(jobRepository).releaseClaim(eq(JOB_ID), anyString(), any());
        verify(payloadRepository, never()).completeResult(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void successfulSolvePersistsTheResultAndPublishesALog() throws Exception {
        jobIsCreated();
        when(jobRepository.claimForProcessing(eq(JOB_ID), any(Instant.class), anyString(), anyInt(), anyInt()))
                .thenReturn(1);
        when(jobRepository.markSolving(eq(JOB_ID), anyString(), any())).thenReturn(1);
        when(planningService.solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class),
                any(SolveListener.class)))
                .thenReturn(new SolveResult(IEnumSolverStatus.Types.OPTIMAL, null, List.of(), null, null));
        when(payloadRepository.completeResult(
                eq(JOB_ID), anyString(), eq("SUCCEEDED"), any(), eq("OPTIMAL"), any(), any(),
                any(), eq("OPTIMAL"), any()))
                .thenReturn(1);
        jobProcessor.process(JOB_ID);

        verify(payloadRepository).completeResult(eq(JOB_ID), anyString(), eq("SUCCEEDED"), any(), eq("OPTIMAL"), any(),
                any(Instant.class), org.mockito.ArgumentMatchers.isNull(), eq("OPTIMAL"), any(Instant.class));
        verify(terminalEventPublisher).publish(JOB_ID);
        verify(logProducer).publish(any(LogEntry.class));
    }

    @Test
    void stoppedFeasibleResultIsPersistedAndTheJobEndsCancelled() throws Exception {
        jobIsSolving();
        when(planningService.solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class),
                any(SolveListener.class))).thenReturn(stoppedResult());
        when(payloadRepository.completeStoppedWithResult(
                eq(JOB_ID), anyString(), any(), eq("STOPPED_FEASIBLE"), any(), any(Instant.class),
                eq("STOPPED_FEASIBLE"), any()))
                .thenReturn(1);

        jobProcessor.process(JOB_ID);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(payloadRepository).completeStoppedWithResult(eq(JOB_ID), anyString(), json.capture(),
                eq("STOPPED_FEASIBLE"), any(), any(Instant.class), eq("STOPPED_FEASIBLE"), any(Instant.class));
        assertTrue(json.getValue().contains("STOPPED_FEASIBLE"), "the incumbent result is what is stored");
        verify(payloadRepository, never()).completeResult(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(jobRepository, never()).completeStopped(any(), anyString());
        verify(logProducer).publish(any(LogEntry.class));
    }

    @Test
    void stoppedFeasibleFallsBackToThePlainStopWhenTheStopWasAlreadyCompleted() throws Exception {
        jobIsSolving();
        when(planningService.solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class),
                any(SolveListener.class))).thenReturn(stoppedResult());
        when(payloadRepository.completeStoppedWithResult(
                eq(JOB_ID), anyString(), any(), any(), any(), any(Instant.class), any(), any())).thenReturn(0);
        when(jobRepository.completeStopped(eq(JOB_ID), anyString())).thenReturn(1);

        jobProcessor.process(JOB_ID);

        verify(jobRepository).completeStopped(eq(JOB_ID), anyString());
        verify(payloadRepository, never()).completeResult(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void stoppedFeasibleInterruptedByShutdownIsReleasedNotPersisted() throws Exception {
        jobIsSolving();
        when(jobRepository.releaseClaim(eq(JOB_ID), anyString(), any())).thenReturn(1);
        when(planningService.solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class),
                any(SolveListener.class))).thenAnswer(invocation -> {
            cancellationRegistry.beginShutdown();
            cancellationRegistry.cancelAll();
            return stoppedResult();
        });

        jobProcessor.process(JOB_ID);

        verify(jobRepository).releaseClaim(eq(JOB_ID), anyString(), any());
        verify(payloadRepository, never()).completeStoppedWithResult(
                any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void unknownResultStillFailsTheJobWithSolverUnknown() throws Exception {
        jobIsSolving();
        when(planningService.solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class),
                any(SolveListener.class)))
                .thenReturn(new SolveResult(IEnumSolverStatus.Types.UNKNOWN, null, List.of(),
                        new Diagnostics("No feasible timetable was found within the search budget.",
                                List.of(), null, List.of(), null), null));
        when(payloadRepository.completeResult(
                eq(JOB_ID), anyString(), eq("FAILED"), any(), eq("UNKNOWN"), any(), any(),
                eq("SOLVER_UNKNOWN"), eq("No feasible timetable was found within the search budget."), any()))
                .thenReturn(1);

        jobProcessor.process(JOB_ID);

        verify(payloadRepository).completeResult(eq(JOB_ID), anyString(), eq("FAILED"), any(), eq("UNKNOWN"), any(),
                any(Instant.class), eq("SOLVER_UNKNOWN"),
                eq("No feasible timetable was found within the search budget."), any(Instant.class));
        verify(payloadRepository, never()).completeStoppedWithResult(
                any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void unknownResultWithoutUsefulDiagnosticsGetsAnActionableFallbackMessage() throws Exception {
        jobIsSolving();
        when(planningService.solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class),
                any(SolveListener.class)))
                .thenReturn(new SolveResult(IEnumSolverStatus.Types.UNKNOWN, null, List.of(),
                        new Diagnostics("UNKNOWN", List.of(), null, List.of(), null), null));
        String fallback = "No feasible timetable was found, and the solver did not prove that the model is infeasible.";
        when(payloadRepository.completeResult(
                eq(JOB_ID), anyString(), eq("FAILED"), any(), eq("UNKNOWN"), any(), any(),
                eq("SOLVER_UNKNOWN"), eq(fallback), any()))
                .thenReturn(1);

        jobProcessor.process(JOB_ID);

        verify(payloadRepository).completeResult(eq(JOB_ID), anyString(), eq("FAILED"), any(), eq("UNKNOWN"), any(),
                any(Instant.class), eq("SOLVER_UNKNOWN"), eq(fallback), any(Instant.class));
    }

    @Test
    void infeasibleResultStoresTheDiagnosticsAndTheInfeasibleStatus() throws Exception {
        jobIsSolving();
        doThrow(new InfeasibleException(new Diagnostics("No feasible plan", List.of(), null, List.of(), null)))
                .when(planningService).solve(eq(JOB_ID), any(PlanningRequest.class),
                        any(SolverCancellationToken.class), any(SolveListener.class));
        when(payloadRepository.completeInfeasible(eq(JOB_ID), anyString(), any(), any())).thenReturn(1);

        jobProcessor.process(JOB_ID);

        ArgumentCaptor<String> diagnostics = ArgumentCaptor.forClass(String.class);
        verify(payloadRepository).completeInfeasible(
                eq(JOB_ID), anyString(), eq("No feasible plan"), diagnostics.capture());
        assertTrue(diagnostics.getValue().contains("No feasible plan"));
        verify(payloadRepository, never()).completeResult(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void theSolverReceivesAListenerThatPublishesThrottledProgressLogs() throws Exception {
        jobIsSolving();
        when(planningService.solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class),
                any(SolveListener.class))).thenAnswer(invocation -> {
            SolveListener listener = invocation.getArgument(3);
            listener.onProgress(new SolveProgress(100, 1, 12.0, 10.0, 0.1667, 0, "SEARCH"));
            // within the throttle interval: remembered but not published
            listener.onProgress(new SolveProgress(200, 2, 11.0, null, null, 0, "SEARCH"));
            return new SolveResult(IEnumSolverStatus.Types.OPTIMAL, null, List.of(), null, null);
        });
        when(payloadRepository.completeResult(
                eq(JOB_ID), anyString(), eq("SUCCEEDED"), any(), eq("OPTIMAL"), any(), any(),
                any(), eq("OPTIMAL"), any()))
                .thenReturn(1);

        jobProcessor.process(JOB_ID);

        ArgumentCaptor<LogEntry> entries = ArgumentCaptor.forClass(LogEntry.class);
        verify(logProducer, times(2)).publish(entries.capture());
        LogEntry progress = entries.getAllValues().get(0);
        assertEquals("PROGRESS", progress.step());
        assertEquals(IEnumLogLevel.Types.INFO, progress.level());
        assertEquals(JOB_ID, progress.jobId());
        assertEquals("test-tenant", progress.tenant());
        assertEquals(100L, progress.durationMillis());
        assertEquals("phase=SEARCH tier=0 solutions=1 objective=12.0 bound=10.0 gap=16.67%", progress.message());
        assertEquals("SOLVE", entries.getAllValues().get(1).step());
    }

    @Test
    void aFailingLogPipelineNeverBreaksTheSolve() throws Exception {
        jobIsSolving();
        doThrow(new IllegalStateException("kafka down")).doNothing().when(logProducer).publish(any(LogEntry.class));
        when(planningService.solve(eq(JOB_ID), any(PlanningRequest.class), any(SolverCancellationToken.class),
                any(SolveListener.class))).thenAnswer(invocation -> {
            SolveListener listener = invocation.getArgument(3);
            listener.onProgress(new SolveProgress(100, 1, 12.0, 10.0, 0.1, 0, "SEARCH"));
            return new SolveResult(IEnumSolverStatus.Types.FEASIBLE, null, List.of(), null, null);
        });
        when(payloadRepository.completeResult(
                eq(JOB_ID), anyString(), eq("SUCCEEDED"), any(), eq("FEASIBLE"), any(), any(),
                any(), eq("FEASIBLE"), any()))
                .thenReturn(1);

        jobProcessor.process(JOB_ID);

        verify(payloadRepository).completeResult(eq(JOB_ID), anyString(), eq("SUCCEEDED"), any(), eq("FEASIBLE"), any(),
                any(Instant.class), any(), eq("FEASIBLE"), any(Instant.class));
        verify(jobRepository, never()).markFailedIfSolving(any(), anyString(), any(), any());
    }

    @Test
    void progressMessageIsLocaleIndependentAndMarksUnknownValues() {
        assertEquals("phase=BUILD tier=-2 solutions=0 objective=n/a bound=n/a gap=n/a",
                JobProcessor.describe(new SolveProgress(5, 0, null, null, null, -2, "BUILD")));
    }

    private PlanningRequest request() {
        return new PlanningRequest(
                new PlanningMeta("ref-1", "2.0", "test", "en", "UTC"),
                null, null, null, null, null, null, null, null, null, null, null);
    }

    private void jobIsSolving() throws Exception {
        jobIsCreated();
        when(jobRepository.claimForProcessing(eq(JOB_ID), any(Instant.class), anyString(), anyInt(), anyInt()))
                .thenReturn(1);
        when(jobRepository.markSolving(eq(JOB_ID), anyString(), any())).thenReturn(1);
    }
}
