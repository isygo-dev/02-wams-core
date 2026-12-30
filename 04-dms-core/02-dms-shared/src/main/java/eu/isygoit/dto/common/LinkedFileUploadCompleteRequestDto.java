package eu.isygoit.dto.common;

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
 * Parts returned by the object store after a direct multipart transfer.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LinkedFileUploadCompleteRequestDto {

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
