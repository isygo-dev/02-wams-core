package eu.isygoit.dto.data;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * One provider-backed page of current objects in a bucket.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ObjectStoragePageDto {

    private List<FileStorageDto> content;
    private String nextCursor;
    private boolean hasMore;
}
