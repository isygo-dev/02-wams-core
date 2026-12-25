package eu.isygoit.solver.cpsat;

import eu.isygoit.dto.request.params.NoOverlapParams;
import eu.isygoit.enums.IEnumEnforcement;
import eu.isygoit.solver.CompiledConstraint;
import eu.isygoit.solver.family.NoOverlapFamily;
import eu.isygoit.solver.index.CandidateIndex;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Engine-side constructive heuristic that builds a (usually near-feasible) schedule over the pruned {@link CandidateIndex}
 * and hands it to CP-SAT as a hint ({@link HintApplier#applyGreedy}).
 * <p>
 * Why: on large requests CP-SAT can spend the whole budget without a first incumbent (benchmark: 960 and 2,880 task
 * school timetables). A hint that already satisfies the resource and no-overlap rules gives the search a starting point
 * and, through {@code repair_hint}, a first solution in a fraction of the time.
 * <p>
 * It is advisory: the solver repairs or ignores whatever is wrong, so nothing here can change the set of valid plans.
 * Respected: start domains (slots, per-task and per-candidate runs), durations, resource capacity (unary or cumulative
 * by overlapping amounts), {@code no_overlap} groups of the non-SOFT constraints, precedence edges (all four types, lags),
 * requirement counts and one resource per requirement. Ignored (left to the solver): every other constraint family and
 * every objective.
 * <p>
 * Order: tasks with the fewest options first (most constrained), each after its predecessors. Placement: the earliest
 * feasible start; resources: the free candidate with the smallest accumulated load. Bounded by a wall-clock budget.
 * Stateless apart from the per-call working arrays; single thread. Units: ticks.
 */
final class GreedyConstructor {

    private static final int DEFAULT_MAX_TRIES_PER_TASK = 4096;
    private static final int MANY = -2;
    private final CandidateIndex index;
    private final long deadlineNanos;
    private final List<int[]>[] resourceBusy;      // per resource: {start, end, amount, task}
    private final List<int[]>[] groupBusy;         // per no-overlap group: {start, end, task}
    private final int[] gapOfGroup;
    private final int[][] groupsOfTask;
    private final long[] resourceLoad;
    private final int[] start;
    private final int[][] chosen;
    private final int[] placedDuration;
    private final boolean[] visiting;
    private final int[] predStart;
    private final int[] predCount;
    private final int[] predList;
    private final int[] succStart;
    private final int[] succList;

    private final int maxTriesPerTask;

    GreedyConstructor(CandidateIndex index, List<CompiledConstraint> constraints, long budgetMillis) {
        this(index, constraints, budgetMillis, DEFAULT_MAX_TRIES_PER_TASK);
    }

    @SuppressWarnings("unchecked")
    GreedyConstructor(CandidateIndex index, List<CompiledConstraint> constraints, long budgetMillis,
                      int maxTriesPerTask) {
        this.maxTriesPerTask = Math.max(1, maxTriesPerTask);
        this.index = index;
        this.deadlineNanos = System.nanoTime() + budgetMillis * 1_000_000L;
        this.resourceBusy = new List[index.resourceCount];
        this.resourceLoad = new long[index.resourceCount];
        this.start = new int[index.taskCount];
        Arrays.fill(start, -1);
        this.chosen = new int[index.taskCount][];
        this.placedDuration = new int[index.taskCount];
        this.visiting = new boolean[index.taskCount];

        List<int[]> groups = new ArrayList<>();
        List<Integer> gaps = new ArrayList<>();
        for (CompiledConstraint compiled : constraints) {
            if (!compiled.active() || !NoOverlapFamily.TYPE.equals(compiled.constraint().type())
                    || compiled.constraint().enforcement() == IEnumEnforcement.Types.SOFT
                    || !(compiled.params() instanceof NoOverlapParams params)) {
                continue;
            }
            for (int[] group : NoOverlapFamily.groups(index, compiled.constraint(), params)) {
                if (group.length >= 2) {
                    groups.add(group);
                    gaps.add(params.minGapTicks());
                }
            }
        }
        this.groupBusy = new List[groups.size()];
        this.gapOfGroup = new int[groups.size()];
        List<List<Integer>> byTask = new ArrayList<>();
        for (int t = 0; t < index.taskCount; t++) {
            byTask.add(new ArrayList<>(1));
        }
        for (int g = 0; g < groups.size(); g++) {
            gapOfGroup[g] = gaps.get(g);
            for (int t : groups.get(g)) {
                byTask.get(t).add(g);
            }
        }
        this.groupsOfTask = new int[index.taskCount][];
        for (int t = 0; t < index.taskCount; t++) {
            groupsOfTask[t] = byTask.get(t).stream().mapToInt(Integer::intValue).toArray();
        }

        // predecessor lists (CSR) from the edge arrays
        this.predCount = new int[index.taskCount];
        for (int e = 0; e < index.edgeCount; e++) {
            predCount[index.edgeSucc[e]]++;
        }
        this.predStart = new int[index.taskCount + 1];
        for (int t = 0; t < index.taskCount; t++) {
            predStart[t + 1] = predStart[t] + predCount[t];
        }
        this.predList = new int[index.edgeCount];
        int[] fill = new int[index.taskCount];
        for (int e = 0; e < index.edgeCount; e++) {
            int succ = index.edgeSucc[e];
            predList[predStart[succ] + fill[succ]++] = e;
        }
        // successor lists (CSR by predecessor), used by the repair step
        this.succStart = new int[index.taskCount + 1];
        for (int e = 0; e < index.edgeCount; e++) {
            succStart[index.edgePred[e] + 1]++;
        }
        for (int t = 0; t < index.taskCount; t++) {
            succStart[t + 1] += succStart[t];
        }
        this.succList = new int[index.edgeCount];
        int[] succFill = new int[index.taskCount];
        for (int e = 0; e < index.edgeCount; e++) {
            int pred = index.edgePred[e];
            succList[succStart[pred] + succFill[pred]++] = e;
        }
    }

    // ------------------------------------------------------------------------------------------------ repair

    /**
     * The single task blocking [s, end) in a busy list: -1 none, {@link #MANY} two or more.
     */
    private static int soleBlocker(List<int[]> busy, int s, int end, int gap, int self) {
        if (busy == null) {
            return -1;
        }
        int found = -1;
        for (int[] interval : busy) {
            int owner = interval[interval.length - 1];
            if (owner == self || !(s < interval[1] + gap && interval[0] < end + gap)) {
                continue;
            }
            if (found >= 0 && found != owner) {
                return MANY;
            }
            found = owner;
        }
        return found;
    }

    private static void removeOwner(List<int[]> busy, int task) {
        if (busy != null) {
            busy.removeIf(interval -> interval[interval.length - 1] == task);
        }
    }

    private static boolean clashes(List<int[]> busy, int s, int end, int gap) {
        if (busy == null) {
            return false;
        }
        for (int[] interval : busy) {
            if (s < interval[1] + gap && interval[0] < end + gap) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return the plan: start tick (or -1 when the task could not be placed) and chosen candidate indices per task
     */
    Plan run() {
        Integer[] order = new Integer[index.taskCount];
        for (int t = 0; t < order.length; t++) {
            order[t] = t;
        }
        long[] options = new long[index.taskCount];
        for (int t = 0; t < index.taskCount; t++) {
            options[t] = options(t);
        }
        Arrays.sort(order, Comparator.<Integer>comparingLong(t -> options[t]).thenComparingInt(t -> t));
        int placed = 0;
        for (int t : order) {
            if (timeUp()) {
                break;
            }
            place(t);
        }
        repair(order);
        for (int t = 0; t < index.taskCount; t++) {
            if (start[t] >= 0) {
                placed++;
            }
        }
        return new Plan(start, chosen, placed);
    }

    /**
     * Ejection chains for the tasks the greedy pass could not place: put the task where exactly ONE other task is in the
     * way (on a resource or a no-overlap group), move that task elsewhere, and keep the change only when it finds a new
     * place; otherwise everything is restored. Repeats while a round places at least one more task.
     */
    private void repair(Integer[] order) {
        for (int round = 0; round < 6 && !timeUp(); round++) {
            boolean progress = false;
            for (int t : order) {
                if (timeUp()) {
                    return;
                }
                if (start[t] < 0 && tryEject(t)) {
                    progress = true;
                }
            }
            if (!progress) {
                return;
            }
        }
    }

    private boolean tryEject(int t) {
        int[] durations = distinctDurations(t);
        int tries = 0;
        for (int s : startPoints(t)) {
            if (++tries > maxTriesPerTask || timeUp()) {
                return false;
            }
            for (int duration : durations) {
                int end = s + duration;
                if (!precedenceOk(t, s, duration)) {
                    continue;
                }
                int blocker = -1;
                boolean ok = true;
                for (int g : groupsOfTask[t]) {
                    int b = soleBlocker(groupBusy[g], s, end, gapOfGroup[g], t);
                    if (b == MANY) {
                        ok = false;
                        break;
                    }
                    if (b >= 0) {
                        if (blocker >= 0 && blocker != b) {
                            ok = false;
                            break;
                        }
                        blocker = b;
                    }
                }
                if (!ok) {
                    continue;
                }
                int[] pick = null;
                List<Integer> picks = new ArrayList<>();
                int[] holder = {blocker};
                if (!pickWithOneBlocker(t, s, end, duration, picks, holder)) {
                    continue;
                }
                blocker = holder[0];
                pick = picks.stream().mapToInt(Integer::intValue).toArray();
                if (blocker < 0) {
                    commit(t, s, duration, pick);
                    return true;
                }
                if (!movable(blocker)) {
                    continue;
                }
                int bStart = start[blocker];
                int bDuration = placedDuration[blocker];
                int[] bPick = chosen[blocker];
                unplace(blocker);
                commit(t, s, duration, pick);
                visiting[blocker] = false;
                place(blocker);
                if (start[blocker] >= 0) {
                    return true;
                }
                unplace(t);
                commit(blocker, bStart, bDuration, bPick);
            }
        }
        return false;
    }

    /**
     * Chooses the candidates of every requirement at [s, end) allowing at most one blocking task overall (shared through
     * {@code blockerHolder}); unit-capacity resources only. A conflict-free candidate is always preferred.
     */
    private boolean pickWithOneBlocker(int t, int s, int end, int duration, List<Integer> picks, int[] blockerHolder) {
        int blocker = blockerHolder[0];
        for (int q = index.taskReqStart[t]; q < index.taskReqStart[t + 1]; q++) {
            int needed = index.reqCount[q];
            List<int[]> options = new ArrayList<>(); // {candidate, blocker (-1 none)}
            for (int c = index.reqCandStart[q]; c < index.reqCandStart[q + 1]; c++) {
                int r = index.candResource[c];
                if (index.resNeverAvailable[r] || index.capacity[r] > 1 && resourceBusy[r] != null
                        || index.candDuration[c] != duration && index.candidateEnd(t) > index.candidateBegin(t)
                        || !startAllowed(c, s) || usedBy(picks, r)) {
                    continue;
                }
                int b = soleBlocker(resourceBusy[r], s, end, 0, t);
                if (b == MANY) {
                    continue;
                }
                options.add(new int[]{c, b});
            }
            options.sort(Comparator.<int[]>comparingInt(o -> o[1] >= 0 ? 1 : 0)
                    .thenComparingLong(o -> resourceLoad[index.candResource[o[0]]]));
            int taken = 0;
            for (int[] option : options) {
                if (taken == needed) {
                    break;
                }
                int b = option[1];
                if (b >= 0) {
                    if (blocker >= 0 && blocker != b) {
                        continue;
                    }
                    blocker = b;
                }
                picks.add(option[0]);
                taken++;
            }
            if (taken < needed) {
                return false;
            }
        }
        blockerHolder[0] = blocker;
        return true;
    }

    private boolean usedBy(List<Integer> picks, int resource) {
        for (int picked : picks) {
            if (index.candResource[picked] == resource) {
                return true;
            }
        }
        return false;
    }

    /**
     * A task may be moved only when no placed task depends on its position through a precedence edge.
     */
    private boolean movable(int task) {
        for (int k = succStart[task]; k < succStart[task + 1]; k++) {
            if (start[index.edgeSucc[succList[k]]] >= 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether every precedence edge between the task and the already placed tasks holds for the given position.
     */
    private boolean precedenceOk(int t, int s, int duration) {
        for (int k = predStart[t]; k < predStart[t + 1]; k++) {
            int e = predList[k];
            int p = index.edgePred[e];
            if (start[p] >= 0 && !edgeHolds(e, start[p], placedDuration[p], s, duration)) {
                return false;
            }
        }
        for (int k = succStart[t]; k < succStart[t + 1]; k++) {
            int e = succList[k];
            int q = index.edgeSucc[e];
            if (start[q] >= 0 && !edgeHolds(e, s, duration, start[q], placedDuration[q])) {
                return false;
            }
        }
        return true;
    }

    private boolean edgeHolds(int e, int startP, int durationP, int startQ, int durationQ) {
        // FINISH_START=0, START_START=1, FINISH_FINISH=2, START_FINISH=3
        int type = index.edgeType[e];
        long from = type == 0 || type == 2 ? (long) startP + durationP : startP;
        long to = type == 2 || type == 3 ? (long) startQ + durationQ : startQ;
        long gap = to - from;
        if (gap < index.edgeMinLag[e]) {
            return false;
        }
        return index.edgeMaxLag[e] == Integer.MAX_VALUE || gap <= index.edgeMaxLag[e];
    }

    private void unplace(int t) {
        int[] pick = chosen[t];
        if (pick != null) {
            for (int cand : pick) {
                int r = index.candResource[cand];
                removeOwner(resourceBusy[r], t);
                resourceLoad[r] -= placedDuration[t];
            }
        }
        for (int g : groupsOfTask[t]) {
            removeOwner(groupBusy[g], t);
        }
        start[t] = -1;
        chosen[t] = null;
        visiting[t] = false;
    }

    private boolean timeUp() {
        return System.nanoTime() > deadlineNanos;
    }

    private long options(int t) {
        long starts = Math.max(1, startPoints(t).length);
        long product = starts;
        for (int q = index.taskReqStart[t]; q < index.taskReqStart[t + 1]; q++) {
            product = Math.min(Long.MAX_VALUE / 4, product * Math.max(1, index.reqCandStart[q + 1] - index.reqCandStart[q]));
        }
        return product;
    }

    // ------------------------------------------------------------------------------------------------ placement

    private void place(int t) {
        if (start[t] >= 0 || visiting[t]) {
            return;
        }
        visiting[t] = true;
        int lower = Integer.MIN_VALUE;
        int upper = Integer.MAX_VALUE;
        for (int k = predStart[t]; k < predStart[t + 1]; k++) {
            int e = predList[k];
            int pred = index.edgePred[e];
            place(pred);
            if (start[pred] < 0) {
                continue; // an unplaced predecessor is not a reason to drop this task: the solver repairs it
            }
            int type = index.edgeType[e];
            int minLag = index.edgeMinLag[e];
            int maxLag = index.edgeMaxLag[e];
            // FINISH_START=0, START_START=1, FINISH_FINISH=2, START_FINISH=3 (PrecedenceRef.Type order)
            int predPoint = type == 0 || type == 2 ? start[pred] + placedDuration[pred] : start[pred];
            int ownOffset = type == 2 || type == 3 ? placedDurationGuess(t) : 0;
            long lo = (long) predPoint + minLag - ownOffset;
            lower = (int) Math.max(lower, Math.min(Integer.MAX_VALUE, lo));
            if (maxLag != Integer.MAX_VALUE) {
                long hi = (long) predPoint + maxLag - ownOffset;
                upper = (int) Math.min(upper, Math.max(Integer.MIN_VALUE, hi));
            }
        }
        int[] durations = distinctDurations(t);
        int[] points = startPoints(t);
        int tries = 0;
        for (int s : points) {
            if (s < lower) {
                continue;
            }
            if (s > upper || ++tries > maxTriesPerTask || timeUp()) {
                break;
            }
            for (int duration : durations) {
                if (!precedenceOk(t, s, duration)) {
                    continue; // e.g. a successor was placed while this task was still unplaced
                }
                int[] pick = tryStart(t, s, duration);
                if (pick != null) {
                    commit(t, s, duration, pick);
                    return;
                }
            }
        }
    }

    private int placedDurationGuess(int t) {
        int[] durations = distinctDurations(t);
        return durations.length == 0 ? 0 : durations[0];
    }

    /**
     * Distinct candidate durations of the task (or its own duration when it has no candidates).
     */
    private int[] distinctDurations(int t) {
        int begin = index.candidateBegin(t);
        int end = index.candidateEnd(t);
        if (begin == end) {
            return new int[]{index.duration(t)};
        }
        return java.util.stream.IntStream.range(begin, end).map(index::candidateDuration).distinct().sorted().toArray();
    }

    /**
     * Ascending start ticks to try: the task's slot starts, or a strided walk over its start runs.
     */
    private int[] startPoints(int t) {
        int slotFrom = index.taskSlotStart[t];
        int slotTo = index.taskSlotStart[t + 1];
        if (slotTo > slotFrom) {
            int[] values = new int[slotTo - slotFrom];
            for (int i = 0; i < values.length; i++) {
                values[i] = index.slotStart[index.taskSlots[slotFrom + i]];
            }
            Arrays.sort(values);
            return Arrays.stream(values).distinct().toArray();
        }
        int from = index.taskStartRunStart[t];
        int to = index.taskStartRunStart[t + 1];
        int stride = Math.max(1, index.duration(t));
        List<Integer> points = new ArrayList<>();
        if (to > from) {
            for (int i = from; i + 1 < to; i += 2) {
                for (long s = index.taskStartRuns[i]; s <= index.taskStartRuns[i + 1] && points.size() < maxTriesPerTask;
                     s += stride) {
                    points.add((int) s);
                }
            }
        } else {
            for (long s = index.estStart(t); s <= index.lstStart(t) && points.size() < maxTriesPerTask; s += stride) {
                points.add((int) s);
            }
        }
        return points.stream().mapToInt(Integer::intValue).toArray();
    }

    private int[] tryStart(int t, int s, int duration) {
        if (index.pinStart(t) >= 0 && index.pinStart(t) != s) {
            return null;
        }
        int end = s + duration;
        for (int g : groupsOfTask[t]) {
            if (clashes(groupBusy[g], s, end, gapOfGroup[g])) {
                return null;
            }
        }
        int requirements = index.taskReqStart[t + 1] - index.taskReqStart[t];
        List<Integer> picks = new ArrayList<>();
        for (int q = index.taskReqStart[t]; q < index.taskReqStart[t + 1]; q++) {
            int needed = index.reqCount[q];
            int[] free = new int[index.reqCandStart[q + 1] - index.reqCandStart[q]];
            int freeCount = 0;
            for (int c = index.reqCandStart[q]; c < index.reqCandStart[q + 1]; c++) {
                int cand = candidateAt(c);
                if (index.candDuration[cand] != duration && index.candidateEnd(t) > index.candidateBegin(t)
                        || !startAllowed(cand, s) || !resourceFree(cand, s, end, picks)) {
                    continue;
                }
                free[freeCount++] = cand;
            }
            if (freeCount < needed) {
                return null;
            }
            final int count = freeCount;
            Integer[] sorted = new Integer[count];
            for (int i = 0; i < count; i++) {
                sorted[i] = free[i];
            }
            Arrays.sort(sorted, Comparator.<Integer>comparingLong(c -> resourceLoad[index.candResource[c]])
                    .thenComparingInt(c -> c));
            for (int i = 0; i < needed; i++) {
                picks.add(sorted[i]);
            }
        }
        return requirements == 0 && picks.isEmpty() ? new int[0] : picks.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * Candidates are stored contiguously per requirement (reqCandStart is a CSR over candidate indices).
     */
    private int candidateAt(int position) {
        return position;
    }

    private boolean startAllowed(int cand, int s) {
        int from = index.candStartRunStart[cand];
        int to = index.candStartRunStart[cand + 1];
        if (to <= from) {
            return true;
        }
        for (int i = from; i + 1 < to; i += 2) {
            if (s >= index.candStartRuns[i] && s <= index.candStartRuns[i + 1]) {
                return true;
            }
        }
        return false;
    }

    private boolean resourceFree(int cand, int s, int end, List<Integer> alreadyPicked) {
        int r = index.candResource[cand];
        if (index.resNeverAvailable[r]) {
            return false;
        }
        for (int picked : alreadyPicked) {
            if (index.candResource[picked] == r) {
                return false; // one resource fills at most one requirement of a task
            }
        }
        List<int[]> busy = resourceBusy[r];
        if (busy == null) {
            return true;
        }
        int amount = Math.max(1, index.candAmount[cand]);
        int capacity = Math.max(1, index.capacity[r]);
        int overlapping = 0;
        for (int[] interval : busy) {
            if (s < interval[1] && interval[0] < end) {
                overlapping += interval[2];
                if (overlapping + amount > capacity) {
                    return false;
                }
            }
        }
        return true;
    }

    private void commit(int t, int s, int duration, int[] pick) {
        start[t] = s;
        chosen[t] = pick;
        placedDuration[t] = duration;
        int end = s + duration;
        for (int cand : pick) {
            int r = index.candResource[cand];
            if (resourceBusy[r] == null) {
                resourceBusy[r] = new ArrayList<>();
            }
            resourceBusy[r].add(new int[]{s, end, Math.max(1, index.candAmount[cand]), t});
            resourceLoad[r] += duration;
        }
        for (int g : groupsOfTask[t]) {
            if (groupBusy[g] == null) {
                groupBusy[g] = new ArrayList<>();
            }
            groupBusy[g].add(new int[]{s, end, t});
        }
    }

    record Plan(int[] start, int[][] chosen, int placed) {
    }
}
