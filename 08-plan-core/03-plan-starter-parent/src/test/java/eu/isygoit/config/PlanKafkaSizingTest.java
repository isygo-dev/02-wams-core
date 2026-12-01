package eu.isygoit.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlanKafkaSizingTest {
    @Test
    void derivesPollIntervalAndConsumerCountFromLimits() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.plan.kafka.max-poll-interval-ms", "")
                .withProperty("app.plan.kafka.consumers", "")
                .withProperty("app.plan.limits.max-time-seconds", "120")
                .withProperty("app.plan.limits.solve-queue-timeout-seconds", "30")
                .withProperty("app.plan.limits.max-workers", "4")
                .withProperty("app.plan.execution.stale-job-grace-seconds", "60");

        new PlanKafkaEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertEquals("330000", environment.getProperty("app.plan.kafka.max-poll-interval-ms"));
        assertEquals(String.valueOf(Math.max(1, Runtime.getRuntime().availableProcessors() / 4)),
                environment.getProperty("app.plan.kafka.consumers"));
    }

    @Test
    void preservesExplicitPollIntervalAndConsumerCount() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.plan.kafka.max-poll-interval-ms", "500000")
                .withProperty("app.plan.kafka.consumers", "3");

        new PlanKafkaEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertEquals("500000", environment.getProperty("app.plan.kafka.max-poll-interval-ms"));
        assertEquals("3", environment.getProperty("app.plan.kafka.consumers"));
    }

    @Test
    void rejectsPollIntervalsBelowTheConfiguredSolveWindow() {
        PlanKafkaProperties kafka = new PlanKafkaProperties();
        kafka.setMaxPollIntervalMs(3839999);
        kafka.setConsumers(1);
        kafka.setJobsTopicPartitions(1);
        PlanLimitsProperties limits = new PlanLimitsProperties();
        PlanKafkaStartupValidator validator = new PlanKafkaStartupValidator(
                kafka, limits, new MockEnvironment().withProperty("app.plan.execution.stale-job-grace-seconds", "240"));

        assertThrows(IllegalStateException.class, validator::validate);
    }

    @Test
    void rejectsFewerTopicPartitionsThanConsumers() {
        PlanKafkaProperties kafka = new PlanKafkaProperties();
        kafka.setMaxPollIntervalMs(3840000);
        kafka.setConsumers(3);
        kafka.setJobsTopicPartitions(2);
        PlanKafkaStartupValidator validator = new PlanKafkaStartupValidator(
                kafka, new PlanLimitsProperties(), new MockEnvironment());

        assertThrows(IllegalStateException.class, validator::validate);
    }
}
