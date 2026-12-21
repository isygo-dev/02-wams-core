package eu.isygoit.solver.family;

import eu.isygoit.dto.request.Constraint;
import eu.isygoit.dto.request.ConstraintScope;
import eu.isygoit.dto.request.params.SamePresenceParams;
import eu.isygoit.enums.IEnumEnforcement;
import eu.isygoit.solver.spi.*;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Constraint family {@code same_presence}: the tasks of a group are all selected or all unselected (all-or-nothing).
 * Groups are formed by {@code groupByTagPrefix} (one group per matching task tag) or, without prefix, by the scope (one
 * group, {@code kind=tag} typically). Typical use: a main task and its satellite tasks that only make sense together.
 * <p>
 * Semantics (model and checker): consecutive members {@code (a, b)} of a group (ascending task index) must be both
 * selected or both unselected. Supports HARD and RELAXABLE (no soft form). One violation per offending consecutive pair
 * (measure 1). Stateless, thread-safe.
 */
@Component
public class SamePresenceFamily implements ConstraintFamily {

    /**
     * Family id.
     */
    public static final String TYPE = "same_presence";
    /**
     * Violation code reported by the checker.
     */
    public static final String CODE = "SAME_PRESENCE_VIOLATED";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public Class<?> paramsType() {
        return SamePresenceParams.class;
    }

    @Override
    public Set<IEnumEnforcement.Types> supportedEnforcements() {
        return FamilySupport.HARD_RELAXABLE;
    }

    @Override
    public String descriptionKey() {
        return "plan.constraint.same_presence.description";
    }

    @Override
    public List<String> paramsHint() {
        return List.of("groupByTagPrefix");
    }

    @Override
    public ScopeKind scopeKind() {
        return ScopeKind.GROUPS;
    }

    @Override
    public void validate(ValidationContext ctx, Constraint constraint, Object params) {
        if (!(params instanceof SamePresenceParams p)) {
            return;
        }
        boolean noPrefix = p.groupByTagPrefix() == null || p.groupByTagPrefix().isBlank();
        if (noPrefix && ConstraintScope.ALL.equals(constraint.scope().kind())) {
            ctx.error("PARAMS_INVALID", FamilySupport.path(ctx, constraint, "params.groupByTagPrefix"),
                    "params.groupByTagPrefix is required unless the scope selects one group (kind tag)");
        }
    }

    @Override
    public ModelCost estimate(CandidateIndexView index, Constraint constraint, Object params) {
        String prefix = params instanceof SamePresenceParams p ? p.groupByTagPrefix() : null;
        long clauses = 0;
        for (int[] group : FamilySupport.groups(index, constraint.scope(), prefix)) {
            clauses += 2L * (group.length - 1);
        }
        return new ModelCost(0, 0, clauses, 0, 0, 0);
    }

    @Override
    public ConstraintChecker checker() {
        return new Checker();
    }

    /**
     * Independent checker: compares the selection of consecutive group members.
     */
    static final class Checker implements ConstraintChecker {
        @Override
        public void check(CheckContext ctx, Constraint constraint, Object params, ViolationSink sink) {
            if (!(params instanceof SamePresenceParams p)) {
                return;
            }
            CandidateIndexView index = ctx.index();
            SolutionView solution = ctx.solution();
            for (int[] group : FamilySupport.groups(index, constraint.scope(), p.groupByTagPrefix())) {
                for (int k = 0; k + 1 < group.length; k++) {
                    int a = group[k];
                    int b = group[k + 1];
                    if (solution.selected(a) != solution.selected(b)) {
                        sink.violation(index.taskId(a), null, CODE,
                                "tasks " + index.taskId(a) + " and " + index.taskId(b)
                                        + " must be both selected or both unselected", 1);
                    }
                }
            }
        }
    }
}
