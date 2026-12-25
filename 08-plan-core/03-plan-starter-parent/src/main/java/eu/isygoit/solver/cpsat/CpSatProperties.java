package eu.isygoit.solver.cpsat;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Tuning knobs of the CP-SAT engine (prefix {@code app.plan.cpsat}, design 6.2 / 6.7 / 6.11 / 6.12).
 * <p>
 * Registered as a bean through {@code @EnableConfigurationProperties} in {@code PlanningEngineConfiguration} (WP7), exactly
 * like {@code PlanLimitsProperties}; every value has a safe default so the service starts without any configuration.
 * Read-only after binding; safe to share between threads. Time values are milliseconds, counts are plain numbers.
 * <p>
 * The first block controls model shaping and callbacks; the second block controls solver behaviour and is
 * meant to be tuned per environment (feasibility-first in production, optimization-friendly in benchmarks).
 */
@Data
@ConfigurationProperties(prefix = "app.plan.cpsat")
public class CpSatProperties {

    // ---------------------------------------------------------------------
    // Model shaping / callbacks (existing)
    // ---------------------------------------------------------------------

    /**
     * Gives CP-SAT variables human readable names (memory cost proportional to the number of candidates). Names are also
     * generated when {@code solverOptions.logSearch} is true.
     */
    private boolean namedVariables = false;

    /**
     * Maximum number of start choices of a slot-mode task for which one literal per allowed start is created; larger
     * domains fall back to the plain start domain without choice literals.
     */
    private int maxStartChoices = 256;

    /**
     * Kill switch of the symmetry breaking module (design 6.7 / R-11).
     */
    private boolean symmetryBreaking = true;

    /**
     * Deterministic time (CP-SAT {@code max_deterministic_time}) granted per second of {@code maxTimeSeconds} when
     * {@code solverOptions.deterministic} is true (design 6.12).
     */
    private double dtimePerSecond = 1.0;

    /**
     * Minimum interval between two {@code SolveListener.onProgress} events of the solution callback.
     */
    private long progressIntervalMillis = 1000L;

    /**
     * Minimum interval between two {@code SolveListener.onIncumbent} snapshots of the solution callback.
     */
    private long incumbentIntervalMillis = 2000L;

    // ---------------------------------------------------------------------
    // Solver behaviour (performance tuning)
    // ---------------------------------------------------------------------

    /**
     * Upper bound on the number of solver workers. OR-Tools' own guidance is that 8 threads is the portfolio-diversity
     * sweet spot for timetabling; raising it above 8 often slows wall-clock solve time because worker communication
     * dominates. The effective worker count is {@code min(solverOptions.numWorkers, min(this, limits.maxWorkers))}.
     * <p>
     * Default: {@code 8}. Set to a large value (e.g. {@code 2147483647}) to disable the cap and defer entirely to
     * {@code PlanLimitsProperties.maxWorkers}.
     */
    private int workerCap = 8;

    /**
     * Force-enable CP-SAT search logging regardless of {@code solverOptions.logSearch}. Should remain {@code false} in
     * production (log I/O and per-node formatting are measurable overhead); flip to {@code true} only during
     * diagnosis/benchmarks, or via an environment-specific profile.
     * <p>
     * Effective value: {@code solverOptions.logSearch || this}. Default: {@code false}.
     */
    private boolean logSearchProgress = false;

    /**
     * When the model carries an objective and the request did not explicitly ask for feasibility-only,
     * this default decides whether CP-SAT stops at the first feasible solution ({@code true}) or keeps optimizing
     * until the wall-clock budget is spent ({@code false}). Publication flows want {@code true}; offline
     * optimization jobs should override per request via {@code SolverOptions.feasibilityOnly=false}.
     * <p>
     * Default: {@code true}.
     */
    private boolean stopAfterFirstSolution = true;

    /**
     * Relative gap at which the solver stops when it <em>is</em> optimizing (either {@link #stopAfterFirstSolution}
     * is {@code false}, or the request passed {@code feasibilityOnly=false}). {@code 0} means "prove optimality" and
     * should only be used with a generous wall-clock budget.
     * <p>
     * Only consulted when the model has an objective and {@code gapTolerance} on the request is {@code <= 0}.
     * Default: {@code 0.01} (1 %).
     */
    private double defaultRelativeGap = 0.01d;

    /**
     * Repair budget for conflicting warm-start hints when {@link #repairHint} is enabled. A real timetable hint can
     * carry dozens of small inconsistencies (stale rooms, removed teachers); a budget of {@code 10} discards such a
     * hint almost immediately, while {@code 100–1000} gives CP-SAT room to repair it before falling back to a cold start.
     * <p>
     * Default: {@code 100}.
     */
    private int hintConflictLimit = 100;

    /**
     * Enables hint repair when the model carries hints. {@code false} disables hinting entirely (useful to benchmark
     * a cold-start baseline).
     * <p>
     * Default: {@code true}.
     */
    private boolean repairHint = true;

    /**
     * Hard cap on the number of conflicts before the solver aborts. Turns a hopeless infeasible model into a fast,
     * explicit failure instead of a wall-clock timeout, and pairs with {@code CpSolverStatus.INFEASIBLE} detection in
     * the generation service. {@code null} or {@code <= 0} means unbounded. The request-level
     * {@code SolverOptions.maxConflicts} overrides this when non-null.
     * <p>
     * Default: {@code null} (unbounded).
     */
    private Integer maxNumberOfConflicts = null;

    /**
     * Seed used when the request does not specify one (or when {@code SolverOptions.seed()} is {@code null}).
     * CP-SAT's own default is {@code 0}; keeping it here makes the value reproducible and configurable per environment.
     * <p>
     * Default: {@code 0}.
     */
    private long defaultSeed = 0L;

    /**
     * When deterministic mode ({@code solverOptions.deterministic=true}) runs with more than one worker, enables CP-SAT's
     * {@code interleave_search}. Interleaved search gives deterministic results across runs on the same machine while
     * still exploiting multiple threads; leaving it off makes multi-worker deterministic runs pointless.
     * <p>
     * Default: {@code true}.
     */
    private boolean interleaveSearchOnDeterministic = true;

    /**
     * Builds a constructive (greedy) schedule and gives it to CP-SAT as a hint when the request carries no initial
     * solution. It gives large requests a first incumbent quickly; it never changes the set of valid plans.
     * <p>
     * Default: {@code true}.
     */
    private boolean greedyHint = true;

    /**
     * Smallest number of tasks for which the greedy hint is built (tiny models are solved instantly without it).
     * <p>
     * Default: {@code 100}.
     */
    private int greedyHintMinTasks = 100;

    /**
     * Wall-clock budget of the greedy construction, in milliseconds (it stops and keeps what it placed).
     * <p>
     * Default: {@code 3000}.
     */
    private long greedyHintMillis = 3000L;

    /**
     * Largest effective worker count for which the engine-side greedy hint is built. OR-Tools 9.15 aborts the whole JVM
     * ({@code Check failed: heuristics.fixed_search != nullptr}) in some multi-worker solves that carry a solution hint,
     * so the hint is limited to single-worker solves until a multi-worker configuration is verified on the target host
     * (see {@link #hintSafeMode}); raise it only after a bench run with {@code hintSafeMode=true} survives.
     * <p>
     * Default: {@code 1}.
     */
    private int greedyHintMaxWorkers = 1;

    /**
     * When a model carries a hint and runs on several workers, disable the local-search subsolvers that restart from the
     * hint ({@code use_feasibility_jump=false}, {@code num_violation_ls=0}). They are the suspected trigger of the native
     * abort above; the cost is a little less diversity in the portfolio.
     * <p>
     * Default: {@code true}.
     */
    private boolean hintSafeMode = true;

    /**
     * When CP-SAT ends without any solution (time limit), return the constructive greedy plan as a FEASIBLE result if it
     * passes the structural check and, later, the independent validator ({@code PlanningService} falls back to UNKNOWN when
     * the validator rejects it). Unlike the hint it never touches the solver, so it is safe with any number of workers.
     * <p>
     * Default: {@code true}.
     */
    private boolean greedyFallback = true;

    /**
     * Wall-clock budget of the fallback construction, in milliseconds.
     * <p>
     * Default: {@code 5000}.
     */
    private long greedyFallbackMillis = 5000L;

    /**
     * Bounds the presolve of large models: from {@link #largeModelVariables} variables the solver runs at most
     * {@link #largeModelPresolveIterations} presolve passes and limits the probing time. A real timetable request
     * (46,738 variables) spent 217 s of a 983 s solve in presolve without finding a first plan; the search, not the
     * presolve, is what finds plans. Disable to restore the OR-Tools defaults.
     * <p>
     * Default: {@code true}.
     */
    private boolean largeModelFastPresolve = true;

    /**
     * Model size (boolean + integer variables) from which {@link #largeModelFastPresolve} applies.
     * <p>
     * Default: {@code 30000}.
     */
    private int largeModelVariables = 30_000;

    /**
     * Presolve passes for a large model (OR-Tools default 3).
     * <p>
     * Default: {@code 1}.
     */
    private int largeModelPresolveIterations = 1;

    /**
     * Deterministic-time limit of the probing inside the presolve of a large model (OR-Tools default 30).
     * <p>
     * Default: {@code 10.0}.
     */
    private double largeModelProbingSeconds = 10.0d;

    /**
     * {@code cp_model_probing_level} for large models (OR-Tools default 2). Probing took 60-75 s of a ~78 s
     * presolve on a 46k-variable request; 0 disables it.
     * <p>
     * Default: {@code 0}.
     */
    private int largeModelProbingLevel = 0;

    // ---------------------------------------------------------------------
    // Calculation tuning (defaults are the historical values)
    // ---------------------------------------------------------------------

    /** Minimum time budget of one lexicographic tier, in milliseconds. */
    private long minTierMillis = 1000L;

    /** Above this number of precedence edges, the explanation model groups them. */
    private int explainGroupEdgesAbove = 5000;

    /** Start positions the greedy constructor tries for one task before giving up. */
    private int greedyMaxTriesPerTask = 4096;

    /**
     * Above this number of model variables an infeasible problem is not explained: the explanation builds a second
     * model of the same size and can exhaust the heap. The unexplained fallback diagnostics are returned instead.
     */
    private int explainMaxVariables = 150_000;

    /** Maximum core items re-examined by the infeasibility explanation. */
    private int explainMaxShrinkItems = 30;

    /** Share of the explanation budget given to the first solve. */
    private double explainFirstSolveShare = 0.6d;

    /** Minimum duration of one explanation solve, in seconds. */
    private double explainMinSolveSeconds = 0.5d;

    /** Share of the explanation budget given to each shrinking solve. */
    private double explainShrinkShare = 0.1d;

    /** Cost of dropping a relaxable constraint: {@code base * (1 + relaxation.priority)}. */
    private long relaxationBaseCost = 1000L;

    /** Probing level of the FAST_FEASIBLE profile. */
    private int fastProbingLevel = 1;

    /** Symmetry level of the FAST_FEASIBLE profile. */
    private int fastSymmetryLevel = 1;

    /** Linearization level of the FAST_FEASIBLE profile. */
    private int fastLinearizationLevel = 0;

    /** Linearization level of the OPTIMAL_QUALITY profile. */
    private int qualityLinearizationLevel = 2;
}
