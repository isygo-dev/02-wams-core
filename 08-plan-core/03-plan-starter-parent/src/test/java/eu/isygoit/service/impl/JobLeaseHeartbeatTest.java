package eu.isygoit.service.impl;

import eu.isygoit.repository.PlanJobRepository;
import eu.isygoit.solver.SolverCancellationToken;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class JobLeaseHeartbeatTest {
    @Test
    void cancelsLocalSolveWhenItsLeaseWasLost() {
        PlanJobRepository repository = mock(PlanJobRepository.class);
        JobCancellationRegistry registry = new JobCancellationRegistry();
        WorkerIdentity workerIdentity = new WorkerIdentity();
        JobCancellationRegistry.Registration registration = registry.register(15L);
        when(repository.heartbeat(anyList(), anyString(), anyInt())).thenReturn(0);
        when(repository.ownsActiveLease(15L, workerIdentity.id())).thenReturn(false);

        new JobLeaseHeartbeat(repository, registry, workerIdentity, 60, 15_000).heartbeat();

        SolverCancellationToken token = registration.token();
        assertTrue(token.isCancellationRequested());
        registration.close();
    }
}
