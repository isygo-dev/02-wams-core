package eu.isygoit.service.impl;

import eu.isygoit.async.kafka.PlanJobEventProducer;
import eu.isygoit.dto.data.PlanJobEvent;
import eu.isygoit.enums.IEnumJobStatusCode;
import eu.isygoit.repository.PlanJobPayloadRepository;
import eu.isygoit.repository.PlanJobRepository;
import eu.isygoit.repository.PlanJobStatusView;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlanJobTerminalEventPublisherTest {
    private final PlanJobRepository jobRepository = mock(PlanJobRepository.class);
    private final PlanJobPayloadRepository payloadRepository = mock(PlanJobPayloadRepository.class);
    private final PlanJobEventProducer eventProducer = mock(PlanJobEventProducer.class);
    private final PlanJobTerminalEventPublisher publisher =
            new PlanJobTerminalEventPublisher(jobRepository, payloadRepository, eventProducer);

    @Test
    void publishesPersistedTerminalMetadataAndResultAvailability() {
        PlanJobStatusView job = mock(PlanJobStatusView.class);
        when(job.getId()).thenReturn(7L);
        when(job.getTenant()).thenReturn("tenant");
        when(job.getCode()).thenReturn("PLN-000007");
        when(job.getClientRef()).thenReturn("client-7");
        when(job.getStatus()).thenReturn(IEnumJobStatusCode.Types.SUCCEEDED);
        when(job.getResultStatus()).thenReturn("OPTIMAL");
        when(job.getErrorCode()).thenReturn(null);
        when(job.getObjective()).thenReturn(42.0);
        when(jobRepository.findStatusViewById(7L)).thenReturn(Optional.of(job));
        when(payloadRepository.hasResultPayload(7L)).thenReturn(true);

        publisher.publish(7L);

        ArgumentCaptor<PlanJobEvent> event = ArgumentCaptor.forClass(PlanJobEvent.class);
        verify(eventProducer).publish(event.capture());
        assertEquals(new PlanJobEvent(7L, "tenant", "PLN-000007", "client-7", "SUCCEEDED",
                "OPTIMAL", true, null, 42.0), event.getValue());
    }

    @Test
    void infeasibleJobsHaveAnAvailableResultWithoutAResultJsonPayload() {
        PlanJobStatusView job = mock(PlanJobStatusView.class);
        when(job.getId()).thenReturn(8L);
        when(job.getStatus()).thenReturn(IEnumJobStatusCode.Types.INFEASIBLE);
        when(jobRepository.findStatusViewById(8L)).thenReturn(Optional.of(job));

        publisher.publish(8L);

        ArgumentCaptor<PlanJobEvent> event = ArgumentCaptor.forClass(PlanJobEvent.class);
        verify(eventProducer).publish(event.capture());
        assertTrue(event.getValue().resultAvailable());
        verify(payloadRepository, never()).hasResultPayload(any());
    }

    @Test
    void nonTerminalJobsDoNotProduceTerminalEvents() {
        PlanJobStatusView job = mock(PlanJobStatusView.class);
        when(job.getStatus()).thenReturn(IEnumJobStatusCode.Types.STOPPING);
        when(jobRepository.findStatusViewById(9L)).thenReturn(Optional.of(job));

        publisher.publish(9L);

        verify(eventProducer, never()).publish(any(PlanJobEvent.class));
    }

    @Test
    void producerFailuresDoNotEscapeTheTerminalTransition() {
        PlanJobStatusView job = mock(PlanJobStatusView.class);
        when(job.getId()).thenReturn(10L);
        when(job.getStatus()).thenReturn(IEnumJobStatusCode.Types.FAILED);
        when(jobRepository.findStatusViewById(10L)).thenReturn(Optional.of(job));
        doThrow(new IllegalStateException("broker unavailable")).when(eventProducer).publish(any(PlanJobEvent.class));

        assertDoesNotThrow(() -> publisher.publish(10L));

        verify(eventProducer).publish(any(PlanJobEvent.class));
    }
}
