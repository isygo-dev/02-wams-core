package eu.isygoit.service.impl;

import org.springframework.core.io.InputStreamResource;

import java.io.InputStream;

/**
 * Remote linked-file stream carrying the response metadata without buffering its content.
 */
public class LinkedFileStreamingResource extends InputStreamResource {

    private final String filename;
    private final String contentType;
    private final long contentLength;

    public LinkedFileStreamingResource(InputStream inputStream, String filename, String contentType,
                                       long contentLength) {
        super(inputStream);
        this.filename = filename;
        this.contentType = contentType;
        this.contentLength = contentLength;
    }

    @Override
    public String getFilename() {
        return filename;
    }

    @Override
    public long contentLength() {
        return contentLength;
    }

    public String getContentType() {
        return contentType;
    }
}
