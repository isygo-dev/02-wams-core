package eu.isygoit.service.impl.planning;

import eu.isygoit.dto.response.Metrics;
import eu.isygoit.dto.response.ModelStats;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Optional Micrometer export for per-solve stage durations and model sizes.
 */
@Component
@Slf4j
public class PlanStageMetrics {
    private final Supplier<MeterRegistry> registry;

    @Autowired
    public PlanStageMetrics(ObjectProvider<MeterRegistry> registryProvider) {
        this.registry = registryProvider::getIfAvailable;
    }

    public PlanStageMetrics(MeterRegistry meterRegistry) {
        this.registry = () -> meterRegistry;
    }

    private static void recordStage(MeterRegistry registry, String stage, String engine, long durationMillis) {
        Timer.builder("plan.stage.duration")
                .tag("stage", stage)
                .tag("engine", engine)
                .register(registry)
                .record(durationMillis, TimeUnit.MILLISECONDS);
    }

    private static void recordSize(MeterRegistry registry, String kind, long value) {
        DistributionSummary.builder("plan.model.size")
                .tag("kind", kind)
                .register(registry)
                .record(value);
    }

    public void record(Metrics metrics, String engine) {
        if (metrics == null) {
            return;
        }
        MeterRegistry meterRegistry = registry.get();
        if (meterRegistry == null) {
            return;
        }
        try {
            String engineTag = engine == null || engine.isBlank() ? "unknown" : engine;
            for (Map.Entry<String, Long> stage : metrics.stagesMillis().entrySet()) {
                if (stage.getKey().startsWith("presolved_")) {
                    continue;
                }
                recordStage(meterRegistry, stage.getKey(), engineTag, stage.getValue());
            }
            ModelStats model = metrics.model();
            if (model != null) {
                recordSize(meterRegistry, "vars", (long) model.boolVars() + model.intVars());
                recordSize(meterRegistry, "constraints", model.constraints());
                recordSize(meterRegistry, "intervals", model.intervals());
            }
            if (metrics.objectiveTerms() != null) {
                recordSize(meterRegistry, "terms", metrics.objectiveTerms());
            }
        } catch (RuntimeException exception) {
            log.warn("Could not publish planning metrics to Micrometer", exception);
        }
    }

    public void recordStage(String stage, String engine, long durationMillis) {
        if (stage == null || stage.isBlank() || durationMillis < 0) {
            throw new IllegalArgumentException("Stage and duration must be valid");
        }
        MeterRegistry meterRegistry = registry.get();
        if (meterRegistry == null) {
            return;
        }
        try {
            recordStage(meterRegistry, stage, engine == null || engine.isBlank() ? "unknown" : engine,
                    durationMillis);
        } catch (RuntimeException exception) {
            log.warn("Could not publish planning stage metric '{}'", stage, exception);
        }
    }
}
