package eu.isygoit.dto.common;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

/**
 * Direct-upload instructions. Multipart upload IDs and object keys remain server-side.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LinkedFileUploadSessionDto {

    private String sessionId;
    private String code;
    private boolean multipart;
    private String url;
    private String method;
    private Map<String, String> requiredHeaders;
    private Instant expiresAt;
    private Long partSizeBytes;
}
