package eu.isygoit.dto.data;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Identifies an initiated multipart upload.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MultipartUploadDto {

    private String uploadId;
}
