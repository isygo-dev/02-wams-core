package eu.isygoit.model;

import eu.isygoit.constants.TenantConstants;
import eu.isygoit.model.jakarta.AuditableEntity;
import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaConstantSize;
import eu.isygoit.model.schema.SchemaTableConstantName;
import eu.isygoit.model.schema.SchemaUcConstantName;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.ColumnDefault;

import java.time.LocalDateTime;

/**
 * Usage counters of a key (US-KMS-029): kept apart from the key row so that counting an operation never touches
 * the key. Updated in batches from the audit writer; used when app.kms.usage-counters.enabled=true.
 */
@Getter
@Setter
@ToString
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = SchemaTableConstantName.T_KMS_KEY_USAGE,
        uniqueConstraints = {
                @UniqueConstraint(name = SchemaUcConstantName.UC_UK_KEY_USAGE_TENANT_KEY,
                        columnNames = {SchemaColumnConstantName.C_TENANT, SchemaColumnConstantName.C_KEY_ID})
        })
public class KmsKeyUsage extends AuditableEntity<Long> implements ITenantAssignable {

    @Id
    @SequenceGenerator(name = "kms_key_usage_seq", sequenceName = "kms_key_usage_sequence", allocationSize = 1)
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "kms_key_usage_seq")
    @Column(name = SchemaColumnConstantName.C_ID, updatable = false, nullable = false)
    private Long id;

    @ColumnDefault("'" + TenantConstants.DEFAULT_TENANT_NAME + "'")
    @Column(name = SchemaColumnConstantName.C_TENANT, length = SchemaConstantSize.TENANT, updatable = false, nullable = false)
    private String tenant;

    @Column(name = SchemaColumnConstantName.C_KEY_ID, nullable = false)
    private String keyId;

    @Builder.Default
    @Column(name = "ENCRYPT_COUNT", nullable = false)
    private Long encryptCount = 0L;

    @Builder.Default
    @Column(name = "DECRYPT_COUNT", nullable = false)
    private Long decryptCount = 0L;

    @Column(name = "LAST_USED_DATE")
    private LocalDateTime lastUsedDate;

    /**
     * Identity equality: two instances are equal when they have the same persistent id (never on the other fields,
     * which change and may hold secrets). Instances without id are equal only to themselves.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof KmsKeyUsage other)) {
            return false;
        }
        return getId() != null && getId().equals(other.getId());
    }

    @Override
    public int hashCode() {
        return 31;
    }
}
