package eu.isygoit.dto.common;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Metadata required to initialize a direct upload to SMS storage.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LinkedFileUploadRequestDto {

    @NotBlank
    private String originalFileName;
    @NotBlank
    private String path;
    @NotNull
    @Positive
    private Long size;
    private String contentType;
    private Map<String, String> tags;
    private String fileCategory;
}
