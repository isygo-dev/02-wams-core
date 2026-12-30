package eu.isygoit.dto.exception;

import eu.isygoit.annotation.MsgLocale;
import eu.isygoit.exception.ManagedException;


/**
 * The type object storage exception.
 */
@MsgLocale("minio.get.object.exception")
public class ObjectStorageException extends ManagedException {

    /**
     * Instantiates a new object storage exception.
     *
     * @param message the message
     */
    public ObjectStorageException(String message) {
        super(message);
    }

    /**
     * Instantiates a new object storage exception.
     *
     * @param throwable the throwable
     */
    public ObjectStorageException(Throwable throwable) {
        super(throwable);
    }

    /**
     * Instantiates a new object storage exception.
     *
     * @param message the message
     * @param cause   the cause
     */
    public ObjectStorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
