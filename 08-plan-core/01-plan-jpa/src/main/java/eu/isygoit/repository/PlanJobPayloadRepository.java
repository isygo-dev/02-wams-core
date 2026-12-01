package eu.isygoit.repository;

import eu.isygoit.model.PlanJobPayload;
import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaTableConstantName;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PlanJobPayloadRepository extends JpaRepository<PlanJobPayload, Long> {
    @Modifying(clearAutomatically = true)
    @Query(value = "with completed as ("
            + "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = :status, "
            + SchemaColumnConstantName.C_RESULT_STATUS + " = :resultStatus, "
            + SchemaColumnConstantName.C_OBJECTIVE + " = :objective, "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = :finishedAt, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_ERROR_CODE + " = " + PlanJobSql.ERROR_CODE_PARAM + ", "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'SOLVING' "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp "
            + "returning " + SchemaColumnConstantName.C_ID + ") "
            + "insert into " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
            + " (" + SchemaColumnConstantName.C_JOB_ID + ", " + SchemaColumnConstantName.C_RESULT_JSON + ") "
            + "select " + SchemaColumnConstantName.C_ID + ", jsonb_set(cast(:resultJson as jsonb), "
            + "'{metrics,stagesMillis,persist}', to_jsonb(greatest(0, "
            + "cast(floor(extract(epoch from (clock_timestamp() - :persistStartedAt)) * 1000) as bigint))), true) "
            + "from completed where true on conflict (" + SchemaColumnConstantName.C_JOB_ID + ") do update set "
            + SchemaColumnConstantName.C_RESULT_JSON + " = excluded." + SchemaColumnConstantName.C_RESULT_JSON,
            nativeQuery = true)
    int completeResult(
            @Param("jobId") Long jobId,
            @Param("workerId") String workerId,
            @Param("status") String status,
            @Param("resultJson") String resultJson,
            @Param("resultStatus") String resultStatus,
            @Param("objective") Double objective,
            @Param("finishedAt") Instant finishedAt,
            @Param("errorCode") String errorCode,
            @Param("message") String message,
            @Param("persistStartedAt") Instant persistStartedAt);

    @Modifying(clearAutomatically = true)
    @Query(value = "with completed as ("
            + "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'INFEASIBLE', "
            + SchemaColumnConstantName.C_RESULT_STATUS + " = 'INFEASIBLE', "
            + SchemaColumnConstantName.C_OBJECTIVE + " = null, "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = current_timestamp, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_ERROR_CODE + " = 'INFEASIBLE', "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'SOLVING' "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp "
            + "returning " + SchemaColumnConstantName.C_ID + ") "
            + "insert into " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
            + " (" + SchemaColumnConstantName.C_JOB_ID + ", " + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + ") "
            + "select " + SchemaColumnConstantName.C_ID + ", cast(:diagnostics as jsonb) from completed where true "
            + "on conflict (" + SchemaColumnConstantName.C_JOB_ID + ") do update set "
            + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + " = excluded."
            + SchemaColumnConstantName.C_DIAGNOSTICS_JSON,
            nativeQuery = true)
    int completeInfeasible(
            @Param("jobId") Long jobId,
            @Param("workerId") String workerId,
            @Param("message") String message,
            @Param("diagnostics") String diagnostics);

    @Modifying(clearAutomatically = true)
    @Query(value = "with completed as ("
            + "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_STATUS + " = 'CANCELLED', "
            + SchemaColumnConstantName.C_RESULT_STATUS + " = :resultStatus, "
            + SchemaColumnConstantName.C_OBJECTIVE + " = :objective, "
            + SchemaColumnConstantName.C_COMPLETED_AT + " = :finishedAt, "
            + SchemaColumnConstantName.C_WORKER_ID + " = null, "
            + SchemaColumnConstantName.C_LEASE_UNTIL + " = null, "
            + SchemaColumnConstantName.C_MESSAGE + " = " + PlanJobSql.MESSAGE_PARAM + ", "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'STOPPING' "
            + "and " + SchemaColumnConstantName.C_WORKER_ID + " = :workerId "
            + "and " + SchemaColumnConstantName.C_LEASE_UNTIL + " > current_timestamp "
            + "returning " + SchemaColumnConstantName.C_ID + ") "
            + "insert into " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
            + " (" + SchemaColumnConstantName.C_JOB_ID + ", " + SchemaColumnConstantName.C_RESULT_JSON + ") "
            + "select " + SchemaColumnConstantName.C_ID + ", jsonb_set(cast(:resultJson as jsonb), "
            + "'{metrics,stagesMillis,persist}', to_jsonb(greatest(0, "
            + "cast(floor(extract(epoch from (clock_timestamp() - :persistStartedAt)) * 1000) as bigint))), true) "
            + "from completed where true on conflict (" + SchemaColumnConstantName.C_JOB_ID + ") do update set "
            + SchemaColumnConstantName.C_RESULT_JSON + " = excluded." + SchemaColumnConstantName.C_RESULT_JSON,
            nativeQuery = true)
    int completeStoppedWithResult(
            @Param("jobId") Long jobId,
            @Param("workerId") String workerId,
            @Param("resultJson") String resultJson,
            @Param("resultStatus") String resultStatus,
            @Param("objective") Double objective,
            @Param("finishedAt") Instant finishedAt,
            @Param("message") String message,
            @Param("persistStartedAt") Instant persistStartedAt);

    @Modifying(clearAutomatically = true)
    @Query(value = "with changed as ("
            + "update " + SchemaTableConstantName.T_PLAN_JOB
            + " set " + SchemaColumnConstantName.C_MESSAGE + " = 'Job updated', "
            + SchemaColumnConstantName.C_MAX_TIME_SECONDS + " = :maxTimeSeconds, "
            + PlanJobSql.SET_AUDIT_AND_VERSION
            + "where " + SchemaColumnConstantName.C_ID + " = :jobId "
            + "and " + SchemaColumnConstantName.C_STATUS + " = 'CREATED' "
            + "returning " + SchemaColumnConstantName.C_ID + ") "
            + "insert into " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
            + " (" + SchemaColumnConstantName.C_JOB_ID + ", " + SchemaColumnConstantName.C_REQUEST_JSON + ") "
            + "select " + SchemaColumnConstantName.C_ID + ", cast(:requestJson as jsonb) from changed where true "
            + "on conflict (" + SchemaColumnConstantName.C_JOB_ID + ") do update set "
            + SchemaColumnConstantName.C_REQUEST_JSON + " = excluded."
            + SchemaColumnConstantName.C_REQUEST_JSON,
            nativeQuery = true)
    int updateRequest(
            @Param("jobId") Long jobId,
            @Param("maxTimeSeconds") int maxTimeSeconds,
            @Param("requestJson") String requestJson);

    @Query(value = "select cast(" + SchemaColumnConstantName.C_REQUEST_JSON + " as text)"
            + " from " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
            + " where " + SchemaColumnConstantName.C_JOB_ID + " = :jobId",
            nativeQuery = true)
    Optional<String> findRequestJson(@Param("jobId") Long jobId);

    @Query(value = "select cast(" + SchemaColumnConstantName.C_RESULT_JSON + " as text)"
            + " from " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
            + " where " + SchemaColumnConstantName.C_JOB_ID + " = :jobId",
            nativeQuery = true)
    Optional<String> findResultJson(@Param("jobId") Long jobId);

    @Query(value = "select exists (select 1 from " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
            + " where " + SchemaColumnConstantName.C_JOB_ID + " = :jobId and "
            + SchemaColumnConstantName.C_RESULT_JSON + " is not null)",
            nativeQuery = true)
    boolean hasResultPayload(@Param("jobId") Long jobId);

    @Query(value = "select cast(" + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + " as text)"
            + " from " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
            + " where " + SchemaColumnConstantName.C_JOB_ID + " = :jobId",
            nativeQuery = true)
    Optional<String> findDiagnosticsJson(@Param("jobId") Long jobId);
}
