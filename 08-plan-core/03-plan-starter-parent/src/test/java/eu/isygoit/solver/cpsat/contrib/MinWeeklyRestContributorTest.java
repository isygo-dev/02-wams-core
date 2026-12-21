package eu.isygoit.solver.cpsat.contrib;

import eu.isygoit.dto.request.Constraint;
import eu.isygoit.dto.request.PlanningProblem;
import eu.isygoit.enums.IEnumEnforcement;
import eu.isygoit.solver.EnforcementSupport;
import eu.isygoit.solver.cpsat.Enforcer;
import eu.isygoit.solver.family.FamilyKit;
import eu.isygoit.solver.family.MinWeeklyRestFamily;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static eu.isygoit.solver.family.FamilyKit.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinWeeklyRestContributorTest {

    private final MinWeeklyRestFamily family = new MinWeeklyRestFamily();
    private final MinWeeklyRestContributor contributor = new MinWeeklyRestContributor();

    @BeforeEach
    void requiresNatives() {
        Assumptions.assumeTrue(ContribFixture.nativeAvailable(), "OR-Tools natives not available");
    }

    private Constraint constraint() {
        return FamilyKit.constraint("c", "min_weekly_rest", IEnumEnforcement.Types.STRICTLY_REQUIRED,
                null, 0, map("minRestTicks", 24));
    }

    private ContribFixture fixture(String... resources) {
        List<eu.isygoit.dto.request.Resource> resourceList = new ArrayList<>();
        for (String resource : resources) {
            resourceList.add(FamilyKit.resource(resource, 1, "employee"));
        }
        List<eu.isygoit.dto.request.Task> tasks = new ArrayList<>();
        for (int day = 0; day < 7; day++) {
            tasks.add(FamilyKit.task("d" + day, 8));
        }
        Constraint constraint = constraint();
        PlanningProblem problem = FamilyKit.problem(FamilyKit.horizon(168, 3600), "UTC",
                resourceList, tasks, List.of(constraint));
        FamilyKit.View view = FamilyKit.View.of(problem).allCandidates();
        for (int day = 0; day < 7; day++) {
            view.pinned("d" + day, day * 24 + 8);
        }
        return ContribFixture.of(view);
    }

    @Test
    void identityAndSupport() {
        assertEquals("min_weekly_rest", contributor.type());
        assertEquals(EnforcementSupport.HARD_ONLY, contributor.support());
    }

    @Test
    void hardConstraintRejectsDailyShiftsWithoutAFullRestWindow() {
        Constraint constraint = constraint();
        ContribFixture fixture = fixture("ana");
        contributor.apply(fixture.ctx, fixture.compile(family, constraint),
                new ContribFixture.FakeEnforcer(Enforcer.Mode.HARD, fixture));
        assertTrue(fixture.solve(null).infeasible());
    }

    @Test
    void hardConstraintAllowsAResourceWithAFullWeeklyRestWindow() {
        Constraint constraint = constraint();
        ContribFixture fixture = fixture("ana", "ben");
        contributor.apply(fixture.ctx, fixture.compile(family, constraint),
                new ContribFixture.FakeEnforcer(Enforcer.Mode.HARD, fixture));
        assertTrue(fixture.solve(null).solved());
    }
}
