package eu.isygoit.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class PlanKafkaTopicConfiguration {
    @Bean
    public NewTopic planJobsTopic(
            @Value("${spring.kafka.topics.plan-jobs}") String topicName,
            PlanKafkaProperties properties) {
        return TopicBuilder.name(topicName)
                .partitions(properties.getJobsTopicPartitions())
                .replicas(properties.getJobsTopicReplicas())
                .build();
    }

    @Bean
    public NewTopic planJobsEventsTopic(
            @Value("${spring.kafka.topics.plan-jobs-events:isygo.plan.jobs.events}") String topicName,
            PlanKafkaProperties properties) {
        return TopicBuilder.name(topicName)
                .partitions(8)
                .replicas(properties.getJobsTopicReplicas())
                .build();
    }
}
