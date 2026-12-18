package eu.isygoit.solver.cpsat.contrib;

import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.Literal;
import eu.isygoit.dto.request.params.MinWeeklyRestParams;
import eu.isygoit.dto.request.params.PeriodSpec;
import eu.isygoit.solver.CompiledConstraint;
import eu.isygoit.solver.EnforcementSupport;
import eu.isygoit.solver.cpsat.BucketGrid;
import eu.isygoit.solver.cpsat.CpModelContext;
import eu.isygoit.solver.cpsat.CpSatConstraintContributor;
import eu.isygoit.solver.cpsat.Enforcer;
import eu.isygoit.solver.family.FamilySupport;
import eu.isygoit.solver.family.MinWeeklyRestFamily;
import eu.isygoit.solver.index.CandidateIndex;
import eu.isygoit.solver.spi.PeriodBuckets;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.util.*;

/**
 * CP-SAT formulation for fixed-time weekly roster tasks. A week's rest window can begin at week start or at
 * the end of one of the selected tasks, so only those candidate boundaries need to be modeled.
 */
@Component
public class MinWeeklyRestContributor implements CpSatConstraintContributor {

    private static final PeriodSpec WEEK = new PeriodSpec(PeriodSpec.Unit.WEEK, null);

    @Override
    public String type() {
        return MinWeeklyRestFamily.TYPE;
    }

    @Override
    public EnforcementSupport support() {
        return EnforcementSupport.HARD_ONLY;
    }

    @Override
    public void apply(CpModelContext ctx, CompiledConstraint compiled, Enforcer enforcer) {
        MinWeeklyRestParams params = (MinWeeklyRestParams) compiled.params();
        CandidateIndex index = ctx.index();
        BucketGrid weeks = ctx.buckets(WEEK);
        int[][] byResource = FamilySupport.candidatesByResource(index);
        ZoneId zone = ZoneId.of(Objects.requireNonNullElse(ctx.problem().timezone(), "UTC"));
        for (int resource : index.resolveResources(compiled.constraint().scope())) {
            ctx.checkpoint();
            List<Integer> candidates = Arrays.stream(byResource[resource]).boxed().toList();
            for (int week = 0; week < weeks.size(); week++) {
                int weekStart = weeks.lo()[week];
                int weekEnd = weeks.hi()[week];
                if (!MinWeeklyRestFamily.isCompleteWeek(index, weekStart, weekEnd, zone)) {
                    continue;
                }
                TreeSet<Integer> restStarts = new TreeSet<>();
                restStarts.add(weekStart);
                List<Literal> weekCandidates = new ArrayList<>();
                for (int candidate : candidates) {
                    int task = index.candidateTask(candidate);
                    if (index.estStart(task) != index.lstStart(task)) {
                        throw new IllegalArgumentException("min_weekly_rest requires fixed task starts");
                    }
                    int taskStart = index.estStart(task);
                    int taskEnd = index.estStart(task) + index.candidateDuration(candidate);
                    if (taskStart < weekEnd && taskEnd > weekStart) {
                        weekCandidates.add(ctx.cand(candidate));
                    }
                    if (taskEnd >= weekStart && taskEnd + params.minRestTicks() <= weekEnd) {
                        restStarts.add(taskEnd);
                    }
                }
                List<Literal> availableWindows = new ArrayList<>();
                boolean alwaysAvailable = false;
                for (int restStart : restStarts) {
                    int restEnd = restStart + params.minRestTicks();
                    if (restEnd > weekEnd) {
                        continue;
                    }
                    List<Literal> blockingCandidates = new ArrayList<>();
                    for (int candidate : candidates) {
                        int task = index.candidateTask(candidate);
                        int taskStart = index.estStart(task);
                        int taskEnd = taskStart + index.candidateDuration(candidate);
                        if (taskStart < restEnd && taskEnd > restStart) {
                            blockingCandidates.add(ctx.cand(candidate));
                        }
                    }
                    if (blockingCandidates.isEmpty()) {
                        alwaysAvailable = true;
                        break;
                    }
                    BoolVar available = ctx.model().newBoolVar("");
                    for (Literal blocking : blockingCandidates) {
                        ctx.model().addImplication(available, blocking.not());
                    }
                    List<Literal> allClearImpliesAvailable = new ArrayList<>(blockingCandidates);
                    allClearImpliesAvailable.add(available);
                    ctx.model().addBoolOr(allClearImpliesAvailable);
                    availableWindows.add(available);
                    ContribSupport.count(ctx, 1, 0, blockingCandidates.size() + 1L, 0);
                }
                if (alwaysAvailable) {
                    continue;
                }
                if (!availableWindows.isEmpty()) {
                    ctx.model().addBoolOr(availableWindows);
                    ContribSupport.count(ctx, 0, 0, 1, 0);
                } else if (!weekCandidates.isEmpty()) {
                    Literal[] mustNotWork = weekCandidates.stream().map(Literal::not).toArray(Literal[]::new);
                    ctx.model().addBoolOr(mustNotWork);
                    ContribSupport.count(ctx, 0, 0, 1, 0);
                }
            }
        }
    }
}
