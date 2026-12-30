package eu.isygoit.exception;

import eu.isygoit.annotation.MsgLocale;
import org.springframework.http.HttpStatus;

@MsgLocale(value = "store.file.exception", httpStatus = HttpStatus.SERVICE_UNAVAILABLE)
public class DmsStorageUnavailableException extends ManagedException {

    public DmsStorageUnavailableException(String message) {
        super(message);
    }

    public DmsStorageUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
