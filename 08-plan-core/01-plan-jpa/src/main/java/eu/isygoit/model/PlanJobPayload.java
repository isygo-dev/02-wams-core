package eu.isygoit.model;

import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaTableConstantName;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.MapsId;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = SchemaTableConstantName.T_PLAN_JOB_PAYLOAD)
public class PlanJobPayload {
    @Id
    @Column(name = SchemaColumnConstantName.C_JOB_ID, nullable = false, updatable = false)
    private Long jobId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = SchemaColumnConstantName.C_JOB_ID, nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private PlanJob job;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = SchemaColumnConstantName.C_REQUEST_JSON, columnDefinition = "jsonb")
    private String requestJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = SchemaColumnConstantName.C_RESULT_JSON, columnDefinition = "jsonb")
    private String resultJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = SchemaColumnConstantName.C_DIAGNOSTICS_JSON, columnDefinition = "jsonb")
    private String diagnosticsJson;
}
