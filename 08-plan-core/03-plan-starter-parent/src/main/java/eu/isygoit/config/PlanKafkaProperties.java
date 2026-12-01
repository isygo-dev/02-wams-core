package eu.isygoit.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.plan.kafka")
public class PlanKafkaProperties {
    private Integer maxPollIntervalMs;
    private Integer consumers;
    private int jobsTopicPartitions = 8;
    private int jobsTopicReplicas = 1;
}
