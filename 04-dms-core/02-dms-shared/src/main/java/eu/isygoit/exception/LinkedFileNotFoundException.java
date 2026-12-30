package eu.isygoit.exception;

import eu.isygoit.annotation.MsgLocale;
import org.springframework.http.HttpStatus;


/**
 * The type Linked file not found exception.
 */
@MsgLocale(value = "linked.file.not.found.exception", httpStatus = HttpStatus.NOT_FOUND)
public class LinkedFileNotFoundException extends ManagedException {

    /**
     * Instantiates a new Linked file not found exception.
     *
     * @param message the message
     */
    public LinkedFileNotFoundException(String message) {
        super(message);
    }

    /**
     * Instantiates a new Linked file not found exception.
     *
     * @param throwable the throwable
     */
    public LinkedFileNotFoundException(Throwable throwable) {
        super(throwable);
    }

    /**
     * Instantiates a new Linked file not found exception.
     *
     * @param message the message
     * @param cause   the cause
     */
    public LinkedFileNotFoundException(String message, Throwable cause) {
        super(message, cause);
    }
}
