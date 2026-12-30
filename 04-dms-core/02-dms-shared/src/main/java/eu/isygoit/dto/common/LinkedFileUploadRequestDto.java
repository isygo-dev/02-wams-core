package eu.isygoit.dto.common;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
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
    @Size(max = 128)
    @Pattern(regexp = "^[^/\\\\\\\\]+$")
    private String originalFileName;
    @NotBlank
    @Size(max = 255)
    private String path;
    @NotNull
    @Positive
    private Long size;
    @Size(max = 255)
    private String contentType;
    @Size(max = 100)
    private Map<String, String> tags;
    @Size(max = 80)
    private String fileCategory;
}
