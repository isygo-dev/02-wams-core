package eu.isygoit.solver.objective;

import eu.isygoit.dto.request.params.LoadMetric;
import eu.isygoit.solver.spi.CandidateIndexView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NetLoadTest {

    /**
     * A task 0 with two breaks: 30 ticks at offset 120 and 15 ticks at offset 300 (45 ticks in total).
     */
    private CandidateIndexView indexWithBreaks() {
        CandidateIndexView index = mock(CandidateIndexView.class);
        when(index.taskBreaks(0)).thenReturn(new int[]{120, 30, 300, 15});
        when(index.taskBreaks(1)).thenReturn(new int[0]);
        return index;
    }

    @Test
    void grossMetricsIgnoreTheBreaks() {
        CandidateIndexView index = indexWithBreaks();

        assertEquals(480, NetLoad.taskLoad(index, 0, 480, LoadMetric.TICKS));
        assertEquals(1, NetLoad.taskLoad(index, 0, 480, LoadMetric.COUNT));
    }

    @Test
    void netMetricsRemoveTheBreaksFromTheDuration() {
        CandidateIndexView index = indexWithBreaks();

        assertEquals(435, NetLoad.taskLoad(index, 0, 480, LoadMetric.NET_TICKS));
        assertEquals(435, NetLoad.taskLoad(index, 0, 480, LoadMetric.NET_TICKS_SPLIT));
    }

    @Test
    void tasksWithoutBreaksAreUnchangedByTheNetMetrics() {
        CandidateIndexView index = indexWithBreaks();

        assertEquals(480, NetLoad.taskLoad(index, 1, 480, LoadMetric.NET_TICKS));
        assertEquals(480, NetLoad.taskLoad(index, 1, 480, LoadMetric.NET_TICKS_SPLIT));
    }

    @Test
    void breaksBeyondTheDurationAreNotCounted() {
        CandidateIndexView index = indexWithBreaks();

        // Only the first break (offset 120, 30 ticks) lies inside a 200-tick execution.
        assertEquals(170, NetLoad.taskLoad(index, 0, 200, LoadMetric.NET_TICKS));
    }

    @Test
    void workedTicksInAWindowRemoveOnlyTheBreaksInsideIt() {
        CandidateIndexView index = indexWithBreaks();

        // Task from tick 1000 to 1480. Window [1000, 1240): 240 ticks minus the first break (1120-1150) = 210.
        assertEquals(210, NetLoad.workedTicksInWindow(index, 0, 1000, 480, 1000, 1240));
        // Window [1240, 1480): 240 ticks minus the second break (1300-1315) = 225.
        assertEquals(225, NetLoad.workedTicksInWindow(index, 0, 1000, 480, 1240, 1480));
        // The two windows add up to the whole net load.
        assertEquals(435, 210 + 225);
    }

    @Test
    void workedTicksOutsideTheTaskAreZero() {
        CandidateIndexView index = indexWithBreaks();

        assertEquals(0, NetLoad.workedTicksInWindow(index, 0, 1000, 480, 0, 1000));
        assertEquals(0, NetLoad.workedTicksInWindow(index, 0, 1000, 480, 1480, 2000));
    }

    @Test
    void aBreakStraddlingTheWindowBoundaryIsSplit() {
        CandidateIndexView index = mock(CandidateIndexView.class);
        // Break of 60 ticks at offset 100: absolute 1100-1160.
        when(index.taskBreaks(0)).thenReturn(new int[]{100, 60});

        // Window [1000, 1130): 130 gross minus the 30 break ticks before 1130 = 100.
        assertEquals(100, NetLoad.workedTicksInWindow(index, 0, 1000, 480, 1000, 1130));
        // Window [1130, 1480): 350 gross minus the remaining 30 break ticks = 320.
        assertEquals(320, NetLoad.workedTicksInWindow(index, 0, 1000, 480, 1130, 1480));
    }
}
