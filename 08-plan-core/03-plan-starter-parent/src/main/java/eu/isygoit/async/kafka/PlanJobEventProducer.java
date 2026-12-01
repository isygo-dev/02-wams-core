package eu.isygoit.async.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.isygoit.dto.data.PlanJobEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletionException;

@Service
@Slf4j
public class PlanJobEventProducer {
    private final PlanKafkaSender sender;
    private final ObjectMapper objectMapper;
    private final String topic;

    public PlanJobEventProducer(
            PlanKafkaSender sender,
            ObjectMapper objectMapper,
            @Value("${spring.kafka.topics.plan-jobs-events:isygo.plan.jobs.events}") String topic) {
        this.sender = sender;
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    public void publish(PlanJobEvent event) {
        byte[] payload;
        try {
            payload = objectMapper.writeValueAsBytes(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize plan job status event", exception);
        }

        sender.send(topic, event.jobId().toString(), payload)
                .whenComplete((result, failure) -> {
                    if (failure != null) {
                        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                                ? failure.getCause() : failure;
                        log.warn("Could not publish plan job status event for job {}", event.jobId(), cause);
                    }
                });
    }
}
