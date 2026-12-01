package eu.isygoit.service.impl;

import eu.isygoit.dto.request.SolverOptions;
import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaTableConstantName;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class PlanJobPayloadMigration implements SmartInitializingSingleton {
    private static final String PAYLOAD_MIGRATION = "plan_job_payload_v1";

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    public PlanJobPayloadMigration(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public void afterSingletonsInstantiated() {
        jdbcTemplate.execute("create table if not exists " + SchemaTableConstantName.T_PLAN_JOB_MIGRATION
                + " (migration_name varchar(100) primary key, completed_at timestamp with time zone "
                + "not null default current_timestamp)");
        Boolean migrationComplete = jdbcTemplate.queryForObject(
                "select exists (select 1 from " + SchemaTableConstantName.T_PLAN_JOB_MIGRATION
                        + " where migration_name = ?)",
                Boolean.class,
                PAYLOAD_MIGRATION);
        if (Boolean.TRUE.equals(migrationComplete)) {
            return;
        }

        Integer legacyColumnCount = jdbcTemplate.queryForObject(
                "select count(*) from information_schema.columns "
                        + "where table_schema = current_schema() and table_name = ? and column_name in (?, ?, ?)",
                Integer.class,
                SchemaTableConstantName.T_PLAN_JOB,
                SchemaColumnConstantName.C_REQUEST_JSON,
                SchemaColumnConstantName.C_RESULT_JSON,
                SchemaColumnConstantName.C_DIAGNOSTICS_JSON);
        if (legacyColumnCount != null && legacyColumnCount != 0 && legacyColumnCount != 3) {
            throw new IllegalStateException("Expected all three legacy plan_job payload columns, found "
                    + legacyColumnCount);
        }

        transactionTemplate.executeWithoutResult(status -> {
            if (legacyColumnCount != null && legacyColumnCount == 3) {
                jdbcTemplate.update("insert into " + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD
                                + " (" + SchemaColumnConstantName.C_JOB_ID + ", "
                                + SchemaColumnConstantName.C_REQUEST_JSON + ", "
                                + SchemaColumnConstantName.C_RESULT_JSON + ", "
                                + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + ") "
                                + "select " + SchemaColumnConstantName.C_ID + ", "
                                + SchemaColumnConstantName.C_REQUEST_JSON + ", "
                                + SchemaColumnConstantName.C_RESULT_JSON + ", "
                                + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + " from "
                                + SchemaTableConstantName.T_PLAN_JOB
                                + " where " + SchemaColumnConstantName.C_REQUEST_JSON + " is not null "
                                + "or " + SchemaColumnConstantName.C_RESULT_JSON + " is not null "
                                + "or " + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + " is not null "
                                + "on conflict (" + SchemaColumnConstantName.C_JOB_ID + ") do update set "
                                + SchemaColumnConstantName.C_REQUEST_JSON + " = coalesce("
                                + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD + "."
                                + SchemaColumnConstantName.C_REQUEST_JSON + ", excluded."
                                + SchemaColumnConstantName.C_REQUEST_JSON + "), "
                                + SchemaColumnConstantName.C_RESULT_JSON + " = coalesce("
                                + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD + "."
                                + SchemaColumnConstantName.C_RESULT_JSON + ", excluded."
                                + SchemaColumnConstantName.C_RESULT_JSON + "), "
                                + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + " = coalesce("
                                + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD + "."
                                + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + ", excluded."
                                + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + ")",
                        new Object[0]);
                jdbcTemplate.update("update " + SchemaTableConstantName.T_PLAN_JOB
                                + " set " + SchemaColumnConstantName.C_REQUEST_JSON + " = null, "
                                + SchemaColumnConstantName.C_RESULT_JSON + " = null, "
                                + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + " = null "
                                + "where " + SchemaColumnConstantName.C_REQUEST_JSON + " is not null "
                                + "or " + SchemaColumnConstantName.C_RESULT_JSON + " is not null "
                                + "or " + SchemaColumnConstantName.C_DIAGNOSTICS_JSON + " is not null",
                        new Object[0]);
                jdbcTemplate.update("update " + SchemaTableConstantName.T_PLAN_JOB + " j set "
                                + SchemaColumnConstantName.C_MAX_TIME_SECONDS + " = coalesce(cast(nullif(p."
                                + SchemaColumnConstantName.C_REQUEST_JSON
                                + " -> 'solverOptions' ->> 'maxTimeSeconds', '') as integer), ?) from "
                                + SchemaTableConstantName.T_PLAN_JOB_PAYLOAD + " p where p."
                                + SchemaColumnConstantName.C_JOB_ID + " = j." + SchemaColumnConstantName.C_ID
                                + " and p." + SchemaColumnConstantName.C_REQUEST_JSON + " is not null",
                        SolverOptions.DEFAULT_MAX_TIME_SECONDS);
            }
            jdbcTemplate.update("insert into " + SchemaTableConstantName.T_PLAN_JOB_MIGRATION
                            + " (migration_name) values (?) on conflict (migration_name) do nothing",
                    PAYLOAD_MIGRATION);
        });
    }
}
