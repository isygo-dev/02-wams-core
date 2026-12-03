package eu.isygoit.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Publishes derived values before Camel resolves the Kafka endpoint placeholders.
 */
public final class PlanKafkaEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    private static final String MAX_POLL_INTERVAL = "app.plan.kafka.max-poll-interval-ms";
    private static final String CONSUMERS = "app.plan.kafka.consumers";

    private static int integerProperty(ConfigurableEnvironment environment, String name, int defaultValue) {
        Integer value = integerOrNull(environment.getProperty(name));
        return value == null ? defaultValue : value;
    }

    private static Integer integerOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Expected an integer for property value '" + value + "'", exception);
        }
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        Integer maxPollIntervalMs = integerOrNull(environment.getProperty(MAX_POLL_INTERVAL));
        if (maxPollIntervalMs == null) {
            maxPollIntervalMs = integerOrNull(environment.getProperty("PLAN_KAFKA_MAX_POLL_INTERVAL_MS"));
        }
        if (maxPollIntervalMs == null) {
            PlanLimitsProperties limits = Binder.get(environment)
                    .bind("app.plan.limits", PlanLimitsProperties.class)
                    .orElseGet(PlanLimitsProperties::new);
            long staleGraceSeconds = integerProperty(
                    environment, "app.plan.execution.stale-job-grace-seconds", 240);
            long derivedMillis;
            try {
                long totalSeconds = Math.addExact(Math.addExact(
                        Math.addExact((long) limits.getMaxTimeSeconds(), staleGraceSeconds),
                        limits.getSolveQueueTimeoutSeconds()), 120L);
                derivedMillis = Math.multiplyExact(totalSeconds, 1000L);
            } catch (ArithmeticException exception) {
                throw new IllegalStateException("Cannot derive app.plan.kafka.max-poll-interval-ms from the "
                        + "configured planning limits", exception);
            }
            if (derivedMillis > Integer.MAX_VALUE) {
                throw new IllegalStateException("Derived app.plan.kafka.max-poll-interval-ms exceeds Kafka's "
                        + "maximum supported interval: " + derivedMillis);
            }
            maxPollIntervalMs = (int) derivedMillis;
        }
        defaults.put(MAX_POLL_INTERVAL, maxPollIntervalMs);

        Integer consumers = integerOrNull(environment.getProperty(CONSUMERS));
        if (consumers == null) {
            consumers = integerOrNull(environment.getProperty("PLAN_KAFKA_CONSUMERS"));
        }
        if (consumers == null) {
            PlanLimitsProperties limits = Binder.get(environment)
                    .bind("app.plan.limits", PlanLimitsProperties.class)
                    .orElseGet(PlanLimitsProperties::new);
            consumers = limits.resolveMaxConcurrentSolves();
        }
        defaults.put(CONSUMERS, consumers);

        environment.getPropertySources().addFirst(new MapPropertySource("planKafkaDerivedProperties", defaults));
    }

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }
}
