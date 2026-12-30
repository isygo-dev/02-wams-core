package eu.isygoit.dto.data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Requests a time-limited URL for uploading one multipart part.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MultipartUploadPartRequestDto {

    @NotBlank
    private String objectName;
    @NotBlank
    private String uploadId;
    @Min(1)
    @Max(10000)
    private int partNumber;
    @Min(1)
    @Max(PresignedUrlRequestDto.MAX_EXPIRATION_SECONDS)
    private Long expirationSeconds;

    public MultipartUploadPartRequestDto(String objectName, String uploadId, int partNumber) {
        this(objectName, uploadId, partNumber, null);
    }
}
