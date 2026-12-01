package eu.isygoit.config;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class PlanKafkaStartupValidator implements SmartInitializingSingleton {
    private final PlanKafkaProperties kafka;
    private final PlanLimitsProperties limits;
    private final int staleJobGraceSeconds;

    public PlanKafkaStartupValidator(PlanKafkaProperties kafka, PlanLimitsProperties limits, Environment environment) {
        this.kafka = kafka;
        this.limits = limits;
        this.staleJobGraceSeconds = environment.getProperty(
                "app.plan.execution.stale-job-grace-seconds", Integer.class, 240);
    }

    @Override
    public void afterSingletonsInstantiated() {
        validate();
    }

    void validate() {
        long minimumPollIntervalMs = ((long) limits.getMaxTimeSeconds() + staleJobGraceSeconds) * 1000L;
        if (kafka.getMaxPollIntervalMs() == null || kafka.getMaxPollIntervalMs() <= 0) {
            throw new IllegalStateException("app.plan.kafka.max-poll-interval-ms must be a positive value");
        }
        if (kafka.getMaxPollIntervalMs() < minimumPollIntervalMs) {
            throw new IllegalStateException("app.plan.kafka.max-poll-interval-ms="
                    + kafka.getMaxPollIntervalMs() + " must be at least " + minimumPollIntervalMs
                    + " ms (max solver time + stale-job grace)");
        }
        if (kafka.getConsumers() == null || kafka.getConsumers() <= 0) {
            throw new IllegalStateException("app.plan.kafka.consumers must be a positive value");
        }
        if (kafka.getJobsTopicPartitions() <= 0) {
            throw new IllegalStateException("app.plan.kafka.jobs-topic-partitions must be a positive value");
        }
        if (kafka.getJobsTopicPartitions() < kafka.getConsumers()) {
            throw new IllegalStateException("app.plan.kafka.jobs-topic-partitions="
                    + kafka.getJobsTopicPartitions() + " must be at least app.plan.kafka.consumers="
                    + kafka.getConsumers());
        }
        if (kafka.getJobsTopicReplicas() <= 0) {
            throw new IllegalStateException("app.plan.kafka.jobs-topic-replicas must be a positive value");
        }
    }
}
