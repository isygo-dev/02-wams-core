package eu.isygoit.service.impl;

import eu.isygoit.repository.PlanJobRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
@Slf4j
public class JobLeaseHeartbeat {
    private final PlanJobRepository jobRepository;
    private final JobCancellationRegistry cancellationRegistry;
    private final WorkerIdentity workerIdentity;
    private final int leaseSeconds;

    public JobLeaseHeartbeat(
            PlanJobRepository jobRepository,
            JobCancellationRegistry cancellationRegistry,
            WorkerIdentity workerIdentity,
            @Value("${app.plan.execution.lease-seconds:60}") int leaseSeconds,
            @Value("${app.plan.execution.heartbeat-ms:15000}") long heartbeatMs) {
        if (leaseSeconds < 1) {
            throw new IllegalArgumentException("worker lease must be at least one second");
        }
        if (heartbeatMs < 1 || heartbeatMs >= leaseSeconds * 1000L) {
            throw new IllegalArgumentException("heartbeat interval must be positive and shorter than the worker lease");
        }
        this.jobRepository = jobRepository;
        this.cancellationRegistry = cancellationRegistry;
        this.workerIdentity = workerIdentity;
        this.leaseSeconds = leaseSeconds;
    }

    @Scheduled(fixedDelayString = "${app.plan.execution.heartbeat-ms:15000}")
    @Transactional
    public void heartbeat() {
        if (cancellationRegistry.isShuttingDown()) {
            return;
        }
        List<Long> activeJobIds = cancellationRegistry.activeJobIds();
        if (activeJobIds.isEmpty()) {
            return;
        }
        int renewed = jobRepository.heartbeat(activeJobIds, workerIdentity.id(), leaseSeconds);
        if (renewed == activeJobIds.size()) {
            return;
        }
        for (Long jobId : activeJobIds) {
            if (!jobRepository.ownsActiveLease(jobId, workerIdentity.id())) {
                log.warn("Worker {} lost the lease for planning job {}; requesting solver cancellation",
                        workerIdentity.id(), jobId);
                cancellationRegistry.cancel(jobId);
            }
        }
    }
}
