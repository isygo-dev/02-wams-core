package eu.isygoit.repository;

import eu.isygoit.enums.IEnumJobStatusCode;
import eu.isygoit.model.PlanJob;
import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaTableConstantName;
import eu.isygoit.repository.tenancy.JpaPagingAndSortingTenantAndCodeAssignableRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PlanJobRepository extends JpaPagingAndSortingTenantAndCodeAssignableRepository<PlanJob, Long> {
    List<PlanJob> findAllByOrderBySubmittedAtDesc(Pageable pageable);

    /**
     * Lightweight status lookup (no jsonb payload columns).
     */
    Optional<PlanJobStatusView> findStatusViewById(Long id);

    /**
     * Lightweight recent-jobs listing (no jsonb payload columns), newest first.
     */
    List<PlanJobStatusView> findStatusViewsByOrderBySubmittedAtDesc(Pageable pageable);

    long countByStatus(IEnumJobStatusCode.Types status);

    @Query(value = "select count(*) from " + SchemaTableConstantName.T_PLAN_JOB
            + " where " + SchemaColumnConstantName.C_TENANT + " = :tenant "
            + "and " + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING')",
            nativeQuery = true)
    long countActiveSolvesForTenant(@Param("tenant") String tenant);

    /**
     * Tenant-scoped variant of {@link #countGroupedByStatus()} (uses idx_plan_job_tenant_submitted).
     */
    @Query("select j.status as status, count(j) as total from PlanJob j where j.tenant = :tenant group by j.status")
    List<PlanJobStatusCount> countGroupedByStatusForTenant(@Param("tenant") String tenant);

    /**
     * Lightweight recent-jobs listing of one tenant (no jsonb payload columns), newest first.
     */
    List<PlanJobStatusView> findStatusViewsByTenantOrderBySubmittedAtDesc(String tenant, Pageable pageable);

    /**
     * Records the dispatch made by the submitting instance (first dispatch only).
     */
    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_DISPATCHED_AT + " = :dispatchedAt, "
            + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS + " = " + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS + " + 1, "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'CREATED' "
            + "and " + SchemaColumnConstantName.C_DISPATCHED_AT + " is null",
            nativeQuery = true)
    int markDispatched(@Param("jobId") Long jobId, @Param("dispatchedAt") Instant dispatchedAt);

    /**
     * Atomic batch claim: one UPDATE ... RETURNING over a row-locked (skip locked) selection, so concurrent
     * instances never claim the same job.
     */
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_DISPATCHED_AT + " = :now, "
            + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS + " = " + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS + " + 1, "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " in (select " + SchemaColumnConstantName.C_ID
            + " from " + SchemaTableConstantName.T_PLAN_JOB
            + " where " + SchemaColumnConstantName.C_STATUS + " = 'CREATED' "
            + "and exists (select 1 from " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD + " p where p."
            + SchemaColumnConstantName.C_JOB_ID + " = " + SchemaTableConstantName.T_PLAN_JOB + "."
            + SchemaColumnConstantName.C_ID + " and p." + SchemaColumnConstantName.C_REQUEST_JSON + " is not null) "
            + "and (" + SchemaColumnConstantName.C_DISPATCHED_AT + " is null or "
            + SchemaColumnConstantName.C_DISPATCHED_AT + " < :staleBefore) "
            + "and " + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS + " < :maxAttempts "
            + "order by " + SchemaColumnConstantName.C_SUBMITTED_AT + " asc "
            + "limit :limit for update skip locked) "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'CREATED' "
            + "returning " + SchemaColumnConstantName.C_ID,
            nativeQuery = true)
    List<Long> claimForDispatch(
            @Param("now") Instant now,
            @Param("staleBefore") Instant staleBefore,
            @Param("maxAttempts") int maxAttempts,
            @Param("limit") int limit);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_DISPATCHED_AT + " = null, "
            + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS + " = case when :refund then greatest("
            + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS + " - 1, 0) else "
            + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS + " end, "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'CREATED'",
            nativeQuery = true)
    int releaseDispatchClaim(@Param("jobId") Long jobId, @Param("refund") boolean refund);

    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'FAILED', "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = current_timestamp, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_ERROR_CODE + " = " + PlanJobSql.ERROR_CODE_PARAM + ", "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " in (select " + SchemaColumnConstantName.C_ID
            + " from " + SchemaTableConstantName.T_PLAN_JOB
            + " where " + SchemaColumnConstantName.C_STATUS + " = 'CREATED' "
            + "and " + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS + " >= :maxAttempts "
            + "and (" + SchemaColumnConstantName.C_DISPATCHED_AT + " is null or "
            + SchemaColumnConstantName.C_DISPATCHED_AT + " < :staleBefore) "
            + "order by " + SchemaColumnConstantName.C_SUBMITTED_AT + " asc "
            + "limit :limit for update skip locked) "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'CREATED' "
            + "returning " + SchemaColumnConstantName.C_ID,
            nativeQuery = true)
    List<Long> failExhaustedDispatch(
            @Param("staleBefore") Instant staleBefore,
            @Param("maxAttempts") int maxAttempts,
            @Param("errorCode") String errorCode,
            @Param("message") String message,
            @Param("limit") int limit);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'CREATED', "
            + SchemaColumnConstantName.C_STARTED_AT + " = null, "
            + SchemaColumnConstantName.C_DISPATCHED_AT + " = null, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING') "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp",
            nativeQuery = true)
    int releaseClaim(@Param("jobId") Long jobId, @Param("workerId") String workerId, @Param("message") String message);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'CREATED', "
            + SchemaColumnConstantName.C_STARTED_AT + " = null, "
            + SchemaColumnConstantName.C_DISPATCHED_AT + " = null, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_ATTEMPT + " = greatest(" + SchemaColumnConstantName.C_ATTEMPT + " - 1, 0), "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING') "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp",
            nativeQuery = true)
    int releaseClaimForTenantLimit(
            @Param("jobId") Long jobId, @Param("workerId") String workerId, @Param("message") String message);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'FAILED', "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = current_timestamp, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_ERROR_CODE + " = " + PlanJobSql.ERROR_CODE_PARAM + ", "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " in ('CREATED', 'NORMALIZING', 'SOLVING', 'STOPPING') "
            + "and ((:workerId is null and " + SchemaColumnConstantName.C_WORKER_ID + " is null) or "
            + "(" + SchemaColumnConstantName.C_WORKER_ID + " = :workerId and "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp))",
            nativeQuery = true)
    int failIfNotTerminal(
            @Param("jobId") Long jobId,
            @Param("workerId") String workerId,
            @Param("errorCode") String errorCode,
            @Param("message") String message);

    @Query(value = "select " + SchemaColumnConstantName.C_ID
            + " from " + SchemaTableConstantName.T_PLAN_JOB
            + " where " + SchemaColumnConstantName.C_STATUS + " = 'STOPPING' "
            + "and " + SchemaColumnConstantName.C_UPDATE_DATE + " < localtimestamp - :graceSeconds * interval '1 second' "
            + "order by " + SchemaColumnConstantName.C_UPDATE_DATE + " asc",
            nativeQuery = true)
    List<Long> findExpiredStoppingJobIds(@Param("graceSeconds") int graceSeconds, Pageable pageable);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'CANCELLED', "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = current_timestamp, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'STOPPING' "
            + "and " + SchemaColumnConstantName.C_UPDATE_DATE + " < localtimestamp - :graceSeconds * interval '1 second'",
            nativeQuery = true)
    int cancelExpiredStopping(
            @Param("jobId") Long jobId,
            @Param("graceSeconds") int graceSeconds,
            @Param("message") String message);

    /**
     * One grouped query replacing one count query per status.
     */
    @Query("select j.status as status, count(j) as total from PlanJob j group by j.status")
    List<PlanJobStatusCount> countGroupedByStatus();

    @Query(value = "select cast(p." + SchemaColumnConstantName.C_REQUEST_JSON + " as text)"
            + " from " + SchemaTableConstantName.T_PLAN_JOB + " j join "
            + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD + " p on p." + SchemaColumnConstantName.C_JOB_ID
            + " = j." + SchemaColumnConstantName.C_ID
            + " where j." + SchemaColumnConstantName.C_STATUS + " = 'CREATED' "
            + "and p." + SchemaColumnConstantName.C_REQUEST_JSON + " is not null "
            + "order by j." + SchemaColumnConstantName.C_SUBMITTED_AT + " asc",
            nativeQuery = true)
    List<String> findCreatedRequestJson(Pageable pageable);

    @Query(value = "select j." + SchemaColumnConstantName.C_ID
            + " from " + SchemaTableConstantName.T_PLAN_JOB + " j "
            + " where j." + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING') "
            + "and j." + SchemaColumnConstantName.C_STARTED_AT + " is not null "
            + "and j." + SchemaColumnConstantName.C_LEASE_UNTIL + " is null "
            + "and j." + SchemaColumnConstantName.C_STARTED_AT + " < current_timestamp - ("
            + "j." + SchemaColumnConstantName.C_MAX_TIME_SECONDS + " + :graceSeconds) * interval '1 second' "
            + "order by j." + SchemaColumnConstantName.C_STARTED_AT + " asc",
            nativeQuery = true)
    List<Long> findExpiredProcessingJobIds(
            @Param("graceSeconds") int graceSeconds,
            Pageable pageable);

    @Query(value = "select " + SchemaColumnConstantName.C_ID
            + " from " + SchemaTableConstantName.T_PLAN_JOB
            + " where " + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING') "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " < current_timestamp "
            + "order by " + SchemaColumnConstantName.C_LEASE_UNTIL + " asc "
            + "limit :limit for update skip locked",
            nativeQuery = true)
    List<Long> findExpiredLeaseJobIds(@Param("limit") int limit);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = case when "
            + SchemaColumnConstantName.C_ATTEMPT + " < :maxAttempts then 'CREATED' else 'FAILED' end, "
            + SchemaColumnConstantName.C_STARTED_AT + " = null, "
            + SchemaColumnConstantName.C_DISPATCHED_AT + " = null, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = case when "
            + SchemaColumnConstantName.C_ATTEMPT + " < :maxAttempts then null else current_timestamp end, "
            + SchemaColumnConstantName.C_ERROR_CODE + " = case when "
            + SchemaColumnConstantName.C_ATTEMPT + " < :maxAttempts then null else 'WORKER_LOST' end, "
            + SchemaColumnConstantName.C_MESSAGE + " = case when "
            + SchemaColumnConstantName.C_ATTEMPT + " < :maxAttempts then 'Worker lease expired; job re-queued' "
            + "else 'Worker lease expired after maximum run attempts' end, "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING') "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " < current_timestamp",
            nativeQuery = true)
    int recoverExpiredLease(@Param("jobId") Long jobId, @Param("maxAttempts") int maxAttempts);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_LEASE_UNTIL
            + " = current_timestamp + (:leaseSeconds * interval '1 second') "
            + "where " + SchemaColumnConstantName.C_ID + " in (:jobIds) "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING', 'STOPPING') "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp",
            nativeQuery = true)
    int heartbeat(
            @Param("jobIds") List<Long> jobIds,
            @Param("workerId") String workerId,
            @Param("leaseSeconds") int leaseSeconds);

    @Query(value = "select exists (select 1 from " + SchemaTableConstantName.T_PLAN_JOB
            + " where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING', 'STOPPING') "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp)",
            nativeQuery = true)
    boolean ownsActiveLease(@Param("jobId") Long jobId, @Param("workerId") String workerId);

    @Query(value = "select coalesce(p."
            + SchemaColumnConstantName.C_REQUEST_JSON + " ->> 'tenant', j."
            + SchemaColumnConstantName.C_TENANT + ")"
            + " from " + SchemaTableConstantName.T_PLAN_JOB + " j left join "
            + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD + " p on p." + SchemaColumnConstantName.C_JOB_ID
            + " = j." + SchemaColumnConstantName.C_ID
            + " where j." + SchemaColumnConstantName.C_ID + " = :jobId",
            nativeQuery = true)
    Optional<String> findTenantByJobId(@Param("jobId") Long jobId);

    /**
     * Idempotent insert of a CREATED job. The primary key comes from {@code plan_job_sequence} (same sequence as the
     * JPA generator, allocationSize 1). A job whose (tenant, client_ref) already exists is NOT inserted.
     * (A native statement is kept instead of JPA save so the idempotency race is resolved atomically by PostgreSQL.)
     *
     * @return the new job id, or empty when the (tenant, client_ref) pair already exists
     */
    @Query(value = "with inserted as (insert into " + SchemaTableConstantName.T_PLAN_JOB
            + " (" + SchemaColumnConstantName.C_ID
            + ", " + SchemaColumnConstantName.C_TENANT
            + ", " + SchemaColumnConstantName.C_CODE
            + ", " + SchemaColumnConstantName.C_CLIENT_REF
            + ", " + SchemaColumnConstantName.C_SCENARIO_ID
            + ", " + SchemaColumnConstantName.C_PROFILE
            + ", " + SchemaColumnConstantName.C_ENGINE
            + ", " + SchemaColumnConstantName.C_STATUS
            + ", " + SchemaColumnConstantName.C_SUBMITTED_AT
            + ", " + SchemaColumnConstantName.C_MESSAGE
            + ", " + SchemaColumnConstantName.C_MAX_TIME_SECONDS
            + ", " + SchemaColumnConstantName.C_DISPATCH_ATTEMPTS
            + ", " + SchemaColumnConstantName.C_VERSION
            + ", " + SchemaColumnConstantName.C_CREATE_DATE
            + ", " + SchemaColumnConstantName.C_CREATED_BY
            + ", " + SchemaColumnConstantName.C_UPDATE_DATE
            + ", " + SchemaColumnConstantName.C_UPDATED_BY + ") "
            + "values (nextval('" + PlanJob.SEQUENCE_NAME + "'), :tenant, :code, cast(:clientRef as text), "
            + "cast(:scenarioId as bigint), cast(:profile as text), cast(:engine as text), 'CREATED', "
            + ":submittedAt, " + PlanJobSql.MESSAGE_PARAM + ", :maxTimeSeconds, "
            + "0, 0, localtimestamp, :actor, localtimestamp, :actor) "
            + "on conflict (" + SchemaColumnConstantName.C_TENANT + ", " + SchemaColumnConstantName.C_CLIENT_REF
            + ") do nothing "
            + "returning " + SchemaColumnConstantName.C_ID + ") "
            + "insert into " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
            + " (" + SchemaColumnConstantName.C_JOB_ID + ", " + SchemaColumnConstantName.C_REQUEST_JSON + ") "
            + "select " + SchemaColumnConstantName.C_ID + ", cast(:requestJson as jsonb) from inserted where true "
            + "returning " + SchemaColumnConstantName.C_JOB_ID,
            nativeQuery = true)
    Optional<Long> insertCreatedIfAbsent(
            @Param("tenant") String tenant,
            @Param("code") String code,
            @Param("clientRef") String clientRef,
            @Param("scenarioId") Long scenarioId,
            @Param("profile") String profile,
            @Param("engine") String engine,
            @Param("submittedAt") Instant submittedAt,
            @Param("message") String message,
            @Param("maxTimeSeconds") int maxTimeSeconds,
            @Param("requestJson") String requestJson,
            @Param("actor") String actor);

    /**
     * Idempotency lookup by the client reference (case-sensitive, as the unique constraint).
     */
    Optional<PlanJob> findByTenantAndClientRef(String tenant, String clientRef);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'NORMALIZING', "
            + SchemaColumnConstantName.C_STARTED_AT + " = :startedAt, "
            + SchemaColumnConstantName.C_WORKER_ID + " = :workerId, "
            + SchemaColumnConstantName.C_LEASE_UNTIL
            + " = current_timestamp + (:leaseSeconds * interval '1 second'), "
            + SchemaColumnConstantName.C_ATTEMPT + " = " + SchemaColumnConstantName.C_ATTEMPT + " + 1, "
            + SchemaColumnConstantName.C_MESSAGE + " = 'Normalizing request', "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'CREATED' "
            + "and " + SchemaColumnConstantName.C_ATTEMPT + " = :expectedAttempt",
            nativeQuery = true)
    int claimForProcessing(
            @Param("jobId") Long jobId,
            @Param("startedAt") Instant startedAt,
            @Param("workerId") String workerId,
            @Param("leaseSeconds") int leaseSeconds,
            @Param("expectedAttempt") int expectedAttempt);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'SOLVING', "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'NORMALIZING' "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp",
            nativeQuery = true)
    int markSolving(@Param("jobId") Long jobId, @Param("workerId") String workerId, @Param("message") String message);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB + " j "
            + "set " + SchemaColumnConstantName.C_STATUS + " = 'FAILED', "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = current_timestamp, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_ERROR_CODE + " = " + PlanJobSql.ERROR_CODE_PARAM + ", "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'SOLVING' "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp",
            nativeQuery = true)
    int markFailedIfSolving(
            @Param("jobId") Long jobId,
            @Param("workerId") String workerId,
            @Param("errorCode") String errorCode,
            @Param("message") String message);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'FAILED', "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = current_timestamp, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_ERROR_CODE + " = " + PlanJobSql.ERROR_CODE_PARAM + ", "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where j." + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and j." + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING') "
            + "and j." + SchemaColumnConstantName.C_STARTED_AT + " is not null "
            + "and j." + SchemaColumnConstantName.C_STARTED_AT + " < current_timestamp - ("
            + "j." + SchemaColumnConstantName.C_MAX_TIME_SECONDS + " + :graceSeconds) * interval '1 second' "
            + "and j." + SchemaColumnConstantName.C_LEASE_UNTIL + " is null",
            nativeQuery = true)
    int failExpiredProcessing(
            @Param("jobId") Long jobId,
            @Param("graceSeconds") int graceSeconds,
            @Param("errorCode") String errorCode,
            @Param("message") String message);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'CANCELLED', "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = current_timestamp, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_MESSAGE + " = 'Cancelled', "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'CREATED'",
            nativeQuery = true)
    int cancelIfRunning(@Param("jobId") Long jobId);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'STOPPING', "
            + SchemaColumnConstantName.C_MESSAGE + " = 'Stop requested', "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " in ('NORMALIZING', 'SOLVING')",
            nativeQuery = true)
    int stopIfProcessing(@Param("jobId") Long jobId);

    @Query(value = "select " + SchemaColumnConstantName.C_ID
            + " from " + SchemaTableConstantName.T_PLAN_JOB
            + " where " + SchemaColumnConstantName.C_STATUS + " = 'STOPPING' "
            + "order by " + SchemaColumnConstantName.C_SUBMITTED_AT + " asc",
            nativeQuery = true)
    List<Long> findStoppingJobIds(Pageable pageable);

    @Modifying(clearAutomatically = true)
    @Query(value = "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'CANCELLED', "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = current_timestamp, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_MESSAGE + " = 'Cancelled', "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'STOPPING' "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp",
            nativeQuery = true)
    int completeStopped(@Param("jobId") Long jobId, @Param("workerId") String workerId);

    /**
     * Finishes a stopped job (STOPPING -> CANCELLED) while keeping the best solution found before the stop
     * (solver status STOPPED_FEASIBLE): the incumbent result is stored in the result column.
     */
    @Modifying(clearAutomatically = true)
    @Query(value = "delete from " + SchemaTableConstantName.T_PLAN_JOB
            + " where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS
            + " in ('SUCCEEDED', 'INFEASIBLE', 'FAILED', 'CANCELLED')",
            nativeQuery = true)
    int deleteIfTerminal(@Param("jobId") Long jobId);
}
