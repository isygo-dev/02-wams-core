package eu.isygoit.service.impl;

import eu.isygoit.async.kafka.PlanJobEventProducer;
import eu.isygoit.dto.data.PlanJobEvent;
import eu.isygoit.enums.IEnumJobStatusCode;
import eu.isygoit.repository.PlanJobPayloadRepository;
import eu.isygoit.repository.PlanJobRepository;
import eu.isygoit.repository.PlanJobStatusView;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.EnumSet;

@Service
@Slf4j
public class PlanJobTerminalEventPublisher {
    private static final EnumSet<IEnumJobStatusCode.Types> TERMINAL_STATUSES = EnumSet.of(
            IEnumJobStatusCode.Types.SUCCEEDED,
            IEnumJobStatusCode.Types.INFEASIBLE,
            IEnumJobStatusCode.Types.FAILED,
            IEnumJobStatusCode.Types.CANCELLED);

    private final PlanJobRepository jobRepository;
    private final PlanJobPayloadRepository payloadRepository;
    private final PlanJobEventProducer eventProducer;

    public PlanJobTerminalEventPublisher(
            PlanJobRepository jobRepository,
            PlanJobPayloadRepository payloadRepository,
            PlanJobEventProducer eventProducer) {
        this.jobRepository = jobRepository;
        this.payloadRepository = payloadRepository;
        this.eventProducer = eventProducer;
    }

    public void publish(Long jobId) {
        try {
            PlanJobStatusView job = jobRepository.findStatusViewById(jobId).orElse(null);
            if (job == null || !TERMINAL_STATUSES.contains(job.getStatus())) {
                return;
            }
            boolean resultAvailable = job.getStatus() == IEnumJobStatusCode.Types.INFEASIBLE
                    || payloadRepository.hasResultPayload(jobId);
            eventProducer.publish(new PlanJobEvent(
                    job.getId(), job.getTenant(), job.getCode(), job.getClientRef(), job.getStatus().name(),
                    job.getResultStatus(), resultAvailable, job.getErrorCode(), job.getObjective()));
        } catch (RuntimeException exception) {
            log.warn("Could not publish terminal status event for planning job {}", jobId, exception);
        }
    }
}
