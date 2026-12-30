package eu.isygoit.dto.data;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Identifies an object, optionally at a specific version, for deletion.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ObjectDeleteRequestDto {

    @NotBlank
    private String objectName;
    private String versionId;
}
