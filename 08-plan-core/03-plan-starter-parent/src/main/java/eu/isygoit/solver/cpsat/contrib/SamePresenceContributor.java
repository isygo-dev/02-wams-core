package eu.isygoit.solver.cpsat.contrib;

import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.Literal;
import eu.isygoit.dto.request.params.SamePresenceParams;
import eu.isygoit.solver.CompiledConstraint;
import eu.isygoit.solver.EnforcementSupport;
import eu.isygoit.solver.cpsat.CpModelContext;
import eu.isygoit.solver.cpsat.CpSatConstraintContributor;
import eu.isygoit.solver.cpsat.Enforcer;
import eu.isygoit.solver.family.FamilySupport;
import eu.isygoit.solver.family.SamePresenceFamily;
import org.springframework.stereotype.Component;

/**
 * CP-SAT formulation of {@code same_presence}: for every pair of consecutive group members {@code (a, b)} the two
 * clauses "a selected implies b selected" and "b selected implies a selected", so that a group is entirely selected or
 * entirely unselected. A required task has a constant true presence literal, which forces the rest of its group.
 * One instance literal per consecutive pair (the checker's unit). HARD and RELAXABLE only (no soft form), through the
 * {@link Enforcer}. Stateless, thread-safe.
 */
@Component
public class SamePresenceContributor implements CpSatConstraintContributor {

    @Override
    public String type() {
        return SamePresenceFamily.TYPE;
    }

    @Override
    public EnforcementSupport support() {
        return new EnforcementSupport(true, false, true);
    }

    @Override
    public void apply(CpModelContext ctx, CompiledConstraint constraint, Enforcer enforcer) {
        SamePresenceParams p = (SamePresenceParams) constraint.params();
        CpModel model = ctx.model();
        int iterations = 0;
        for (int[] group : FamilySupport.groups(ctx.index(), constraint.constraint().scope(), p.groupByTagPrefix())) {
            for (int k = 0; k + 1 < group.length; k++) {
                if (++iterations % 1024 == 0) {
                    ctx.checkpoint();
                }
                int a = group[k];
                int b = group[k + 1];
                Literal presenceA = ctx.presence(a);
                Literal presenceB = ctx.presence(b);
                Literal instance = enforcer.instance(a, -1);
                ContribSupport.enforce(model.addBoolOr(new Literal[]{presenceA.not(), presenceB}), instance);
                ContribSupport.enforce(model.addBoolOr(new Literal[]{presenceB.not(), presenceA}), instance);
                ContribSupport.count(ctx, 0, 0, 2, 0);
            }
        }
    }
}
