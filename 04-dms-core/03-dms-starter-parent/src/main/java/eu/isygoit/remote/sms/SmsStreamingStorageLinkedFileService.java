package eu.isygoit.remote.sms;

import eu.isygoit.config.FeignConfig;
import eu.isygoit.constants.RestApiConstants;
import feign.Response;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Raw Feign client for streaming SMS object downloads without buffering them as a Resource.
 */
@FeignClient(configuration = FeignConfig.class, name = "storage-service",
        contextId = "linked-file-stream", path = "/api/v1/private/storage")
public interface SmsStreamingStorageLinkedFileService {

    @GetMapping(path = "/download")
    Response download(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.PATH) String path,
            @RequestParam(name = RestApiConstants.FILE_NAME) String fileName,
            @RequestParam(name = RestApiConstants.VERSION_ID, required = false) String versionId);
}
