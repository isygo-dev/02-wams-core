package eu.isygoit.model;

import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaConstantSize;
import eu.isygoit.model.schema.SchemaIndexConstantName;
import eu.isygoit.model.schema.SchemaTableConstantName;
import eu.isygoit.model.schema.SchemaUcConstantName;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;

/**
 * Server-side state for an upload that is not yet a published linked file.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = SchemaTableConstantName.T_LINKED_FILE_UPLOAD_SESSION,
        uniqueConstraints = @UniqueConstraint(
                name = SchemaUcConstantName.UC_LINKED_FILE_UPLOAD_SESSION_CODE,
                columnNames = SchemaColumnConstantName.C_UPLOAD_SESSION_CODE),
        indexes = @Index(
                name = SchemaIndexConstantName.IX_LINKED_FILE_UPLOAD_SESSION_STATUS_EXPIRES_AT,
                columnList = SchemaColumnConstantName.C_UPLOAD_STATUS + ","
                        + SchemaColumnConstantName.C_UPLOAD_EXPIRES_AT))
public class LinkedFileUploadSession {

    @Id
    @Column(name = SchemaColumnConstantName.C_UPLOAD_SESSION_ID, length = SchemaConstantSize.S_UUID,
            nullable = false, updatable = false)
    private String id;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_SESSION_TENANT, length = SchemaConstantSize.TENANT,
            nullable = false, updatable = false)
    private String tenant;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_SESSION_CODE, length = SchemaConstantSize.CODE,
            nullable = false, updatable = false)
    private String code;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_ORIGINAL_FILE_NAME,
            length = SchemaConstantSize.FILE_NAME_SIZE, nullable = false, updatable = false)
    private String originalFileName;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_PATH, length = SchemaConstantSize.S_UPLOAD_PATH,
            nullable = false, updatable = false)
    private String path;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_EXTENSION,
            length = SchemaConstantSize.EXTENSION_SIZE, updatable = false)
    private String extension;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_CONTENT_TYPE,
            length = SchemaConstantSize.S_UPLOAD_CONTENT_TYPE, updatable = false)
    private String contentType;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_FILE_CATEGORY,
            length = SchemaConstantSize.S_NAME, updatable = false)
    private String fileCategory;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = SchemaColumnConstantName.C_UPLOAD_TAGS, columnDefinition = "jsonb", updatable = false)
    private Map<String, String> tags;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_EXPECTED_SIZE, nullable = false, updatable = false)
    private long expectedSize;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_STORAGE_OBJECT_NAME,
            length = SchemaConstantSize.FILE_NAME_SIZE, nullable = false, updatable = false)
    private String storageObjectName;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_MULTIPART_ID, length = SchemaConstantSize.S_TOKEN,
            updatable = false)
    private String multipartUploadId;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_MULTIPART, nullable = false, updatable = false)
    private boolean multipart;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_STATUS,
            length = SchemaConstantSize.S_UPLOAD_STATUS, nullable = false)
    private String status;

    @Column(name = SchemaColumnConstantName.C_UPLOAD_EXPIRES_AT, nullable = false, updatable = false)
    private Instant expiresAt;
}
