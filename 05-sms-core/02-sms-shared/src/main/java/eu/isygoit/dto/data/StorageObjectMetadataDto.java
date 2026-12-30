package eu.isygoit.dto.data;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Provider-neutral metadata returned for an object.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StorageObjectMetadataDto {

    private String objectName;
    private String bucketName;
    private long size;
    private String contentType;
    private String etag;
    private String versionID;
    private boolean currentVersion;
    private Map<String, String> tags;
    private Map<String, String> metadata;
    private String lastModified;
}
