package eu.isygoit.model;

import eu.isygoit.constants.TenantConstants;
import eu.isygoit.model.jakarta.AuditableEntity;
import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaConstantSize;
import eu.isygoit.model.schema.SchemaIndexConstantName;
import eu.isygoit.model.schema.SchemaTableConstantName;
import eu.isygoit.model.schema.SchemaUcConstantName;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.ColumnDefault;

/**
 * Tenant-scoped lineage for alternative versions of one logical planning request.
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = SchemaTableConstantName.T_PLAN_SCENARIO,
        uniqueConstraints = @UniqueConstraint(
                name = SchemaUcConstantName.UC_PLAN_SCENARIO_TENANT_CODE,
                columnNames = {SchemaColumnConstantName.C_TENANT, SchemaColumnConstantName.C_CODE}),
        indexes = @Index(name = SchemaIndexConstantName.IDX_PLAN_SCENARIO_TENANT_CREATED,
                columnList = SchemaColumnConstantName.C_TENANT + ", " + SchemaColumnConstantName.C_CREATE_DATE))
@ToString(callSuper = true)
public class PlanScenario extends AuditableEntity<Long> implements ITenantAssignable, ICodeAssignable {

    public static final String SEQUENCE_NAME = "plan_scenario_sequence";

    @Id
    @SequenceGenerator(name = "plan_scenario_seq_generator", sequenceName = SEQUENCE_NAME, allocationSize = 1)
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "plan_scenario_seq_generator")
    @Column(name = SchemaColumnConstantName.C_ID, updatable = false, nullable = false)
    private Long id;

    @ColumnDefault("'" + TenantConstants.DEFAULT_TENANT_NAME + "'")
    @Column(name = SchemaColumnConstantName.C_TENANT, length = SchemaConstantSize.TENANT, nullable = false,
            updatable = false)
    private String tenant;

    @Column(name = SchemaColumnConstantName.C_CODE, length = SchemaConstantSize.PLAN_SCENARIO_CODE,
            nullable = false, updatable = false)
    private String code;

    @Column(name = SchemaColumnConstantName.C_SCENARIO_NAME, length = SchemaConstantSize.PLAN_SCENARIO_NAME,
            nullable = false)
    private String name;

    @Column(name = SchemaColumnConstantName.C_BASE_REQUEST_HASH, length = 64, nullable = false, updatable = false)
    private String baseRequestHash;

    @Column(name = SchemaColumnConstantName.C_PARENT_SCENARIO_ID)
    private Long parentScenarioId;
}
