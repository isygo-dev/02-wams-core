package eu.isygoit.service.impl;

import eu.isygoit.dto.data.PlanJobStatusDto;
import eu.isygoit.solver.SolveProgress;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;

@Component
public class JobProgressRegistry {
    private static final int MAX_ENTRIES = 10_000;

    private final ConcurrentMap<Long, PlanJobStatusDto.Progress> progressByJob = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Long> insertionOrder = new ConcurrentLinkedQueue<>();

    public void update(Long jobId, SolveProgress progress) {
        if (jobId == null || progress == null) {
            return;
        }
        PlanJobStatusDto.Progress snapshot = new PlanJobStatusDto.Progress(
                progress.phase(),
                progress.tier(),
                progress.solutionCount(),
                progress.objective(),
                progress.bestBound(),
                progress.gap(),
                progress.elapsedMillis());
        if (progressByJob.putIfAbsent(jobId, snapshot) == null) {
            insertionOrder.offer(jobId);
        } else {
            progressByJob.put(jobId, snapshot);
        }
        while (progressByJob.size() > MAX_ENTRIES) {
            Long oldest = insertionOrder.poll();
            if (oldest == null) {
                return;
            }
            progressByJob.remove(oldest);
        }
    }

    public PlanJobStatusDto.Progress get(Long jobId) {
        return progressByJob.get(jobId);
    }
}
