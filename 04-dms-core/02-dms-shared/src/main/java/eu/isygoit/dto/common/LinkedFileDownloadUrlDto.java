package eu.isygoit.dto.common;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Temporary direct-download URL for a remotely stored linked file.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LinkedFileDownloadUrlDto {

    private String url;
    private Instant expiresAt;
}
