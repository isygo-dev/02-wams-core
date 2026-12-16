package eu.isygoit.exception;

import eu.isygoit.annotation.MsgLocale;

@MsgLocale("key.expired.exception")
public class KeyExpiredException extends ManagedException {

    /**
     * Instantiates a new Key expired exception.
     *
     * @param s the message
     */
    public KeyExpiredException(String s) {
        super(s);
    }

    public KeyExpiredException(String s, Throwable cause) {
        super(s, cause);
    }
}
