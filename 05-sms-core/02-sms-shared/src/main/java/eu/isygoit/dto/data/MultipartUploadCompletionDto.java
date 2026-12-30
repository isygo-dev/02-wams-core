package eu.isygoit.dto.data;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Completes a multipart upload using the part numbers and ETags returned by storage.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MultipartUploadCompletionDto {

    @NotBlank
    private String objectName;
    @NotBlank
    private String uploadId;
    @NotEmpty
    private List<@Valid Part> parts;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Part {

        @Min(1)
        @Max(10000)
        private int partNumber;
        @NotBlank
        private String etag;
    }
}
