package eu.isygoit.dto.common;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Temporary URL for uploading one part of a DMS-managed multipart session.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LinkedFileUploadPartUrlDto {

    private String url;
    private int partNumber;
    private Instant expiresAt;
}
