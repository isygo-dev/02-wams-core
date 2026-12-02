package eu.isygoit.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.isygoit.dto.request.PlanningRequest;
import eu.isygoit.dto.request.SolverOptions;
import eu.isygoit.dto.response.Metrics;
import eu.isygoit.dto.response.ModelStats;
import eu.isygoit.dto.response.SearchStats;
import eu.isygoit.dto.response.SolveResult;
import eu.isygoit.exception.InfeasibleException;
import eu.isygoit.exception.InvalidRequestException;
import eu.isygoit.solver.SolverCancellationToken;
import eu.isygoit.service.impl.planning.PlanningService;
import eu.isygoit.solver.cpsat.CpSatProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.YamlMapFactoryBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Runs a reproducible, offline benchmark matrix without dispatching jobs through Kafka.
 */
@Component
@Profile("bench")
@Slf4j
public class BenchmarkRunner implements ApplicationRunner {
    private static final List<String> STAGES = List.of(
            "queue_wait", "validate", "normalize", "verify", "index", "presolve_analysis", "guard_wait",
            "model_build", "cp_presolve", "search", "extract", "post_validate", "persist");
    static final List<String> COLUMNS = List.of(
            "file", "config", "engine", "profile", "repeat", "total_ms", "queue_wait_ms", "validate_ms",
            "normalize_ms", "verify_ms",
            "index_ms", "presolve_analysis_ms", "guard_wait_ms", "model_build_ms", "cp_presolve_ms", "search_ms",
            "extract_ms", "post_validate_ms", "persist_ms", "candidates", "vars", "bool_vars", "int_vars",
            "constraints", "intervals", "terms", "first_solution_ms", "solutions_found", "branches", "conflicts",
            "presolved_vars", "presolved_constraints", "status", "objective", "bound", "gap", "heap_mb");

    private final ObjectMapper objectMapper;
    private final PlanningService planningService;
    private final CpSatProperties cpSatProperties;
    private final Resource configuration;
    private final String outputPath;
    private final ConfigurableApplicationContext applicationContext;
    /** Stands in for the job queue hand-off: the solve runs on this thread, queue_wait is submit-to-start latency. */
    private final ExecutorService dispatcher = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "bench-dispatch");
        thread.setDaemon(true);
        return thread;
    });

    /** Optional base directory for relative bench inputs (the IDE working dir is not the plan-core folder). */
    @Value("${app.plan.benchmark.input-dir:}")
    private String inputDir = "";

    public BenchmarkRunner(
            ObjectMapper objectMapper,
            PlanningService planningService,
            CpSatProperties cpSatProperties,
            @Value("classpath:bench.yml") Resource configuration,
            @Value("${app.plan.benchmark.output:build/benchmarks.csv}") String outputPath,
            ConfigurableApplicationContext applicationContext) {
        this.objectMapper = objectMapper;
        this.planningService = planningService;
        this.cpSatProperties = cpSatProperties;
        this.configuration = configuration;
        this.outputPath = outputPath;
        this.applicationContext = applicationContext;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        BenchmarkConfig benchmark = loadConfiguration();
        Path output = Path.of(outputPath);
        Path parent = output.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        boolean writeHeader = !Files.exists(output) || Files.size(output) == 0L;
        String header = String.join(",", COLUMNS);
        if (!writeHeader) {
            try (var reader = Files.newBufferedReader(output, StandardCharsets.UTF_8)) {
                if (!header.equals(reader.readLine())) {
                    throw new IllegalStateException("Existing benchmark CSV has an incompatible header; "
                            + "choose a new output path or move the old file before running the matrix");
                }
            }
        }
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            if (writeHeader) {
                writer.write(header);
                writer.newLine();
            }
            for (String file : benchmark.inputs()) {
                PlanningRequest request = readRequest(file);
                for (BenchmarkCase benchmarkCase : benchmark.configurations()) {
                    if (!benchmarkCase.accepts(file)) {
                        continue;
                    }
                    for (int repeat = 1; repeat <= benchmark.repeats(); repeat++) {
                        Map<String, Object> originalProperties = new LinkedHashMap<>();
                        SolveResult result = null;
                        Map<String, Long> extraStages = new HashMap<>();
                        String status;
                        try {
                            try {
                                applyOverrides(benchmarkCase.cpsatOverrides(), originalProperties);
                                result = solveDispatched(withOptions(request, benchmarkCase), extraStages);
                                status = result.status() == null ? "UNKNOWN" : result.status().name();
                            } catch (InfeasibleException exception) {
                                status = "INFEASIBLE";
                                log.info("Benchmark input {} with config {} is infeasible", file, benchmarkCase.name());
                            } catch (InvalidRequestException exception) {
                                status = "ERROR:" + exception.code();
                                log.warn("Benchmark input {} with config {} failed validation: {}",
                                        file, benchmarkCase.name(), exception.code());
                            } catch (RuntimeException exception) {
                                status = "ERROR:" + exception.getClass().getSimpleName();
                                log.error("Benchmark input {} with config {} failed",
                                        file, benchmarkCase.name(), exception);
                            }
                        } finally {
                            restoreProperties(originalProperties);
                        }
                        writer.write(csvRow(file, benchmarkCase.name(), benchmarkCase.engine(),
                                benchmarkCase.profile(), repeat, result, status, extraStages));
                        writer.newLine();
                        writer.flush();
                    }
                }
            }
        }
        dispatcher.shutdownNow();
        System.exit(SpringApplication.exit(applicationContext));
    }

    /**
     * Runs the solve through a one-thread hand-off (queue_wait) and serializes the result like JobProcessor does before
     * its jsonb write (persist). The database write itself is not included: it needs a persisted job row.
     */
    private SolveResult solveDispatched(PlanningRequest request, Map<String, Long> stages) {
        long enqueuedNanos = System.nanoTime();
        Future<SolveResult> future = dispatcher.submit(() -> {
            stages.put("queue_wait", (System.nanoTime() - enqueuedNanos) / 1_000_000L);
            return planningService.solve(null, request, new SolverCancellationToken());
        });
        SolveResult result;
        try {
            result = future.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Benchmark interrupted", exception);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(exception.getCause());
        }
        long persistStartedNanos = System.nanoTime();
        try {
            objectMapper.writeValueAsString(result);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not serialize the benchmark result", exception);
        }
        stages.put("persist", (System.nanoTime() - persistStartedNanos) / 1_000_000L);
        return result;
    }

    private BenchmarkConfig loadConfiguration() throws IOException {
        YamlMapFactoryBean yaml = new YamlMapFactoryBean();
        yaml.setResources(configuration);
        Map<String, Object> root = Objects.requireNonNull(yaml.getObject(), "bench.yml is empty");
        Object config = root.get("bench");
        if (config == null) {
            throw new IllegalStateException("bench.yml must contain a 'bench' mapping");
        }
        BenchmarkConfig benchmark = objectMapper.convertValue(config, BenchmarkConfig.class);
        if (benchmark.inputs().isEmpty() || benchmark.configurations().isEmpty() || benchmark.repeats() < 1) {
            throw new IllegalStateException("bench.yml must define inputs, configurations, and positive repeats");
        }
        return benchmark;
    }

    private PlanningRequest readRequest(String file) throws IOException {
        Resource input = new org.springframework.core.io.FileSystemResource(file);
        if (!input.exists() && inputDir != null && !inputDir.isBlank()) {
            input = new org.springframework.core.io.FileSystemResource(Path.of(inputDir).resolve(file));
        }
        if (!input.exists()) {
            input = new org.springframework.core.io.ClassPathResource(file);
        }
        if (!input.exists()) {
            throw new IllegalStateException("Benchmark input does not exist: " + file);
        }
        try (var stream = input.getInputStream()) {
            return objectMapper.readValue(stream, PlanningRequest.class);
        }
    }

    private void applyOverrides(Map<String, Object> overrides, Map<String, Object> original) {
        BeanWrapper wrapper = new BeanWrapperImpl(cpSatProperties);
        if (overrides == null) {
            return;
        }
        for (Map.Entry<String, Object> override : overrides.entrySet()) {
            String property = override.getKey();
            if (!wrapper.isReadableProperty(property) || !wrapper.isWritableProperty(property)) {
                throw new IllegalArgumentException("Unknown app.plan.cpsat override: " + property);
            }
            original.put(property, wrapper.getPropertyValue(property));
            wrapper.setPropertyValue(property, override.getValue());
        }
    }

    private void restoreProperties(Map<String, Object> original) {
        BeanWrapper wrapper = new BeanWrapperImpl(cpSatProperties);
        original.forEach(wrapper::setPropertyValue);
    }

    private static PlanningRequest withOptions(PlanningRequest request, BenchmarkCase benchmarkCase) {
        SolverOptions original = request.solverOptions();
        String engine = benchmarkCase.engine();
        boolean cpSat = SolverOptions.ENGINE_CP_SAT.equals(engine);
        SolverOptions options = new SolverOptions(
                engine,
                benchmarkCase.maxTimeSeconds(),
                benchmarkCase.workers(),
                benchmarkCase.seed(),
                false,
                original.relaxationLevels(),
                true,
                original.objectiveScale(),
                cpSat ? 0.0d : original.gapTolerance(),
                original.lexicographicMode(),
                original.explainInfeasibility(),
                original.explainTimeSeconds(),
                original.keepIncumbentOnStop(),
                false,
                benchmarkCase.feasibilityMode() != null ? benchmarkCase.feasibilityMode()
                        : cpSat ? SolverOptions.FeasibilityMode.FORCE_OPTIMIZE : original.feasibilityMode(),
                original.maxConflicts(),
                benchmarkCase.profile());
        return new PlanningRequest(request.meta(), request.domain(), request.horizon(), request.slots(),
                request.calendars(), request.setupMatrices(), request.resources(), request.tasks(),
                request.constraints(), request.objectives(), options, request.initialSolution());
    }

    static String csvRow(String file, String config, String engine,
                         SolverOptions.SolverProfile profile, int repeat, SolveResult result, String status,
                         Map<String, Long> extraStages) {
        Metrics metrics = result == null ? null : result.metrics();
        Map<String, Long> stages = new HashMap<>(metrics == null ? Map.of() : metrics.stagesMillis());
        if (metrics != null && metrics.presolveMillis() != null) {
            stages.putIfAbsent("cp_presolve", metrics.presolveMillis());
        }
        stages.putAll(extraStages);
        ModelStats model = metrics == null ? null : metrics.model();
        SearchStats search = metrics == null ? null : metrics.search();
        List<String> values = new ArrayList<>();
        values.add(file);
        values.add(config);
        values.add(engine);
        values.add(SolverOptions.ENGINE_CP_SAT.equals(engine)
                ? (profile == null ? SolverOptions.SolverProfile.BALANCED.name() : profile.name()) : "n/a");
        values.add(Integer.toString(repeat));
        values.add(metrics == null ? "" : Long.toString(metrics.durationMillis()));
        for (String stage : STAGES) {
            values.add(stages.containsKey(stage) ? Long.toString(stages.get(stage)) : "");
        }
        values.add(model == null ? "" : Integer.toString(model.candidates()));
        values.add(model == null ? "" : Integer.toString(model.boolVars() + model.intVars()));
        values.add(model == null ? "" : Integer.toString(model.boolVars()));
        values.add(model == null ? "" : Integer.toString(model.intVars()));
        values.add(model == null ? "" : Long.toString(model.constraints()));
        values.add(model == null ? "" : Long.toString(model.intervals()));
        values.add(metrics == null || metrics.objectiveTerms() == null ? "" : metrics.objectiveTerms().toString());
        values.add(metrics == null || metrics.timeToFirstSolutionMillis() == null
                ? "" : metrics.timeToFirstSolutionMillis().toString());
        values.add(search == null ? "" : Integer.toString(search.solutionsFound()));
        values.add(search == null ? "" : Long.toString(search.branches()));
        values.add(search == null ? "" : Long.toString(search.conflicts()));
        values.add(stages.containsKey("presolved_vars") ? Long.toString(stages.get("presolved_vars")) : "");
        values.add(stages.containsKey("presolved_constraints")
                ? Long.toString(stages.get("presolved_constraints")) : "");
        values.add(status);
        values.add(search == null || search.objective() == null ? "" : search.objective().toString());
        values.add(search == null || search.bestBound() == null ? "" : search.bestBound().toString());
        values.add(search == null || search.gap() == null ? "" : search.gap().toString());
        values.add(metrics == null || metrics.usedHeapMb() == null ? "" : metrics.usedHeapMb().toString());
        return values.stream().map(BenchmarkRunner::escapeCsv).reduce((left, right) -> left + "," + right).orElse("");
    }

    private static String escapeCsv(String value) {
        if (value.indexOf(',') < 0 && value.indexOf('"') < 0 && value.indexOf('\n') < 0) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private record BenchmarkConfig(List<String> inputs, List<BenchmarkCase> configurations, int repeats) {
        private BenchmarkConfig {
            inputs = inputs == null ? List.of() : List.copyOf(inputs);
            configurations = configurations == null ? List.of() : List.copyOf(configurations);
        }
    }

    private record BenchmarkCase(
            String name,
            String engine,
            int workers,
            int maxTimeSeconds,
            long seed,
            SolverOptions.SolverProfile profile,
            SolverOptions.FeasibilityMode feasibilityMode,
            Map<String, Object> cpsatOverrides,
            List<String> onlyInputs,
            List<String> skipInputs) {
        boolean accepts(String file) {
            boolean included = onlyInputs == null || onlyInputs.isEmpty() || onlyInputs.stream().anyMatch(file::contains);
            return included && (skipInputs == null || skipInputs.stream().noneMatch(file::contains));
        }
    }
}
