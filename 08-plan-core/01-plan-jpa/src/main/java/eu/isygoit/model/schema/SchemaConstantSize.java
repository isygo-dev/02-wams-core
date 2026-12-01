package eu.isygoit.model.schema;

import eu.isygoit.enums.IEnumJobStatusCode;

/**
 * The interface Schema constant size.
 */
public interface SchemaConstantSize extends ComSchemaConstantSize {

    int PLAN_JOB_STATUS = IEnumJobStatusCode.STR_ENUM_SIZE;
    int PLAN_ERROR_CODE = 128;
    int PLAN_MESSAGE = 1000;
    int PLAN_CLIENT_REF = 128;
    int PLAN_ENGINE = 64;
    int PLAN_PROFILE = 64;
    int PLAN_RESULT_STATUS = 64;
    int PLAN_WORKER_ID = 96;
    int PLAN_SCENARIO_CODE = 64;
    int PLAN_SCENARIO_NAME = 128;
}
