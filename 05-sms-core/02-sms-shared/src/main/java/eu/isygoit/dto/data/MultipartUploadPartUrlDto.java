package eu.isygoit.dto.data;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Presigned URL and part number for a multipart upload.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MultipartUploadPartUrlDto {

    private String url;
    private int partNumber;
    private Instant expiresAt;
}
