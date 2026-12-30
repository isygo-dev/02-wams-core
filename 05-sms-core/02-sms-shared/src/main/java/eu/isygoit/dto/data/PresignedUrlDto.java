package eu.isygoit.dto.data;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

/**
 * A signed object URL and the request details required to use it.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PresignedUrlDto {

    private String url;
    private PresignedUrlMethod method;
    private Instant expiresAt;
    private Map<String, String> requiredHeaders;
}
