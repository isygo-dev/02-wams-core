package eu.isygoit.service.impl;

import eu.isygoit.repository.PlanJobRepository;
import eu.isygoit.repository.PlanJobStatusView;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JobDispatchRecoveryTest {
    private final PlanJobRepository jobRepository = mock(PlanJobRepository.class);
    private final JobDispatchService dispatchService = mock(JobDispatchService.class);
    private final JobCancellationRegistry registry = new JobCancellationRegistry();
    private final PlanJobTerminalEventPublisher terminalEventPublisher =
            mock(PlanJobTerminalEventPublisher.class);

    private JobDispatchRecovery recovery() {
        return new JobDispatchRecovery(jobRepository, dispatchService, registry, terminalEventPublisher,
                mock(PlatformTransactionManager.class), 100, 60, 300, 5);
    }

    private void kafka(boolean enabled) {
        when(dispatchService.isKafkaEnabled()).thenReturn(enabled);
    }

    private void localQueueCapacity(int capacity) {
        kafka(false);
        when(dispatchService.localQueueRemainingCapacity()).thenReturn(capacity);
    }

    private void jobExists(long id, String tenant) {
        jobExists(id, tenant, 0);
    }

    private void jobExists(long id, String tenant, int attempt) {
        PlanJobStatusView view = mock(PlanJobStatusView.class);
        when(view.getId()).thenReturn(id);
        when(view.getTenant()).thenReturn(tenant);
        when(view.getAttempt()).thenReturn(attempt);
        when(jobRepository.findStatusViewById(id)).thenReturn(Optional.of(view));
    }

    @Test
    void redispatchesOnlyJobsClaimedForDispatchWithTheRedispatchGrace() {
        kafka(true);
        jobExists(7L, "t1");
        when(jobRepository.claimForDispatch(any(Instant.class), any(Instant.class), eq(5), eq(100)))
                .thenReturn(List.of(7L));

        Instant before = Instant.now();
        recovery().recoverCreatedJobs();

        verify(dispatchService).dispatch(7L, "t1", 0);
        org.mockito.ArgumentCaptor<Instant> now = org.mockito.ArgumentCaptor.forClass(Instant.class);
        org.mockito.ArgumentCaptor<Instant> stale = org.mockito.ArgumentCaptor.forClass(Instant.class);
        verify(jobRepository).claimForDispatch(now.capture(), stale.capture(), eq(5), eq(100));
        assertFalse(now.getValue().isBefore(before));
        assertEquals(stale.getValue(), now.getValue().minusSeconds(300));
    }

    @Test
    void doesNotDispatchWhenNothingIsClaimed() {
        kafka(true);
        when(jobRepository.claimForDispatch(any(), any(), anyInt(), anyInt())).thenReturn(List.of());

        recovery().recoverCreatedJobs();

        verify(dispatchService, never()).dispatch(any(Long.class), any(), anyInt());
    }

    @Test
    void aClaimedJobThatDisappearedIsReleasedWithoutDispatch() {
        kafka(true);
        when(jobRepository.claimForDispatch(any(), any(), anyInt(), anyInt())).thenReturn(List.of(9L));

        recovery().recoverCreatedJobs();

        verify(dispatchService, never()).dispatch(any(Long.class), any(), anyInt());
        verify(jobRepository).releaseDispatchClaim(9L, false);
    }

    @Test
    void dispatchFailureKeepsTheAttemptAndReleasesTheClaim() {
        kafka(true);
        jobExists(7L, "t1");
        when(jobRepository.claimForDispatch(any(), any(), anyInt(), anyInt())).thenReturn(List.of(7L));
        doThrow(new IllegalStateException("broker down")).when(dispatchService).dispatch(7L, "t1", 0);

        recovery().recoverCreatedJobs();

        verify(jobRepository).releaseDispatchClaim(7L, false);
    }

    @Test
    void exhaustedDispatchAttemptsMoveTheJobToFailedWithDispatchFailed() {
        kafka(true);
        when(jobRepository.failExhaustedDispatch(
                any(Instant.class), eq(5), eq("DISPATCH_FAILED"), anyString(), eq(100)))
                .thenReturn(List.of(3L));

        recovery().recoverCreatedJobs();

        verify(jobRepository).failExhaustedDispatch(
                any(Instant.class), eq(5), eq("DISPATCH_FAILED"), anyString(), eq(100));
        verify(terminalEventPublisher).publish(3L);
    }

    @Test
    void localModeFullQueueDefersWithoutClaiming() {
        localQueueCapacity(0);

        recovery().recoverCreatedJobs();

        verify(jobRepository, never()).claimForDispatch(any(), any(), anyInt(), anyInt());
    }

    @Test
    void localModeClaimsAtMostTheRemainingQueueCapacity() {
        localQueueCapacity(3);

        recovery().recoverCreatedJobs();

        verify(jobRepository).claimForDispatch(any(), any(), eq(5), eq(3));
    }

    @Test
    void rejectedExecutionReleasesTheClaimsAndRefundsTheAttempt() {
        localQueueCapacity(10);
        jobExists(1L, "t1");
        jobExists(2L, "t1");
        when(jobRepository.claimForDispatch(any(), any(), anyInt(), anyInt())).thenReturn(List.of(1L, 2L));
        doThrow(new TaskRejectedException("full")).when(dispatchService).dispatch(1L, "t1", 0);

        recovery().recoverCreatedJobs();

        verify(jobRepository).releaseDispatchClaim(1L, true);
        verify(jobRepository).releaseDispatchClaim(2L, true);
        verify(jobRepository, never()).releaseDispatchClaim(any(), eq(false));
        verify(dispatchService, never()).dispatch(2L, "t1", 0);
    }

    @Test
    void marksExpiredProcessingJobsFailed() {
        kafka(true);
        when(jobRepository.findExpiredProcessingJobIds(eq(60), any())).thenReturn(List.of(4L));
        when(jobRepository.failExpiredProcessing(
                4L, 60, "JOB_PROCESSING_TIMEOUT",
                "Processing exceeded the solver time limit plus the recovery grace period"))
                .thenReturn(1);

        recovery().recoverCreatedJobs();

        verify(jobRepository).failExpiredProcessing(
                4L, 60, "JOB_PROCESSING_TIMEOUT",
                "Processing exceeded the solver time limit plus the recovery grace period");
        verify(terminalEventPublisher).publish(4L);
    }

    @Test
    void expiredLeaseIsRequeuedBeforeTheLegacyStaleJobFallback() {
        kafka(true);
        jobExists(13L, "t1", 1);
        when(jobRepository.findExpiredLeaseJobIds(100)).thenReturn(List.of(13L));
        when(jobRepository.recoverExpiredLease(13L, 2)).thenReturn(1);
        when(jobRepository.claimForDispatch(any(Instant.class), any(Instant.class), eq(5), eq(100)))
                .thenReturn(List.of(13L));

        recovery().recoverCreatedJobs();

        verify(jobRepository).recoverExpiredLease(13L, 2);
        verify(jobRepository).findExpiredProcessingJobIds(eq(60), any());
        verify(dispatchService).dispatch(13L, "t1", 1);
        verify(terminalEventPublisher, never()).publish(13L);
    }

    @Test
    void exhaustedWorkerAttemptsFailTheJobAndPublishATerminalEvent() {
        kafka(true);
        PlanJobStatusView failed = mock(PlanJobStatusView.class);
        when(failed.getId()).thenReturn(14L);
        when(failed.getStatus()).thenReturn(eu.isygoit.enums.IEnumJobStatusCode.Types.FAILED);
        when(jobRepository.findStatusViewById(14L)).thenReturn(Optional.of(failed));
        when(jobRepository.findExpiredLeaseJobIds(100)).thenReturn(List.of(14L));
        when(jobRepository.recoverExpiredLease(14L, 2)).thenReturn(1);

        recovery().recoverCreatedJobs();

        verify(terminalEventPublisher).publish(14L);
        verify(dispatchService, never()).dispatch(14L, null, 0);
    }

    @Test
    void cancelsStoppingJobsWhoseWorkerNeverAcknowledgedTheStop() {
        kafka(true);
        when(jobRepository.findExpiredStoppingJobIds(eq(60), any())).thenReturn(List.of(5L));
        when(jobRepository.cancelExpiredStopping(5L, 60, JobDispatchRecovery.STALE_STOP_MESSAGE)).thenReturn(1);

        recovery().recoverCreatedJobs();

        verify(jobRepository).cancelExpiredStopping(5L, 60, JobDispatchRecovery.STALE_STOP_MESSAGE);
        verify(terminalEventPublisher).publish(5L);
    }

    @Test
    void aFailingStepDoesNotStopTheOtherSteps() {
        kafka(true);
        when(jobRepository.findExpiredProcessingJobIds(anyInt(), any()))
                .thenThrow(new IllegalStateException("db"));

        recovery().recoverCreatedJobs();

        verify(jobRepository).claimForDispatch(any(), any(), eq(5), eq(100));
    }

    @Test
    void sweepsAreSkippedWhileShuttingDown() {
        registry.beginShutdown();

        recovery().recoverCreatedJobs();

        verify(jobRepository, never()).claimForDispatch(any(), any(), anyInt(), anyInt());
        verify(jobRepository, never()).findExpiredStoppingJobIds(anyInt(), any());
    }

    @Test
    void overlappingSweepIsSkipped() {
        kafka(true);
        JobDispatchRecovery recovery = recovery();
        when(jobRepository.findExpiredProcessingJobIds(anyInt(), any())).thenAnswer(invocation -> {
            recovery.recoverCreatedJobs(); // re-entrant call while the first sweep is running
            return List.of();
        });

        recovery.recoverCreatedJobs();

        verify(jobRepository).claimForDispatch(any(), any(), eq(5), eq(100));
        verify(jobRepository).findExpiredProcessingJobIds(anyInt(), any());
    }
}
