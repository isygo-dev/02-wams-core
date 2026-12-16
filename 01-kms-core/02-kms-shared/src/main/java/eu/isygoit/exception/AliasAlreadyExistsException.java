package eu.isygoit.exception;

import eu.isygoit.annotation.MsgLocale;

@MsgLocale("alias.already.exists.exception")
public class AliasAlreadyExistsException extends ManagedException {

    /**
     * Instantiates a new Alias already exists exception.
     *
     * @param s the message
     */
    public AliasAlreadyExistsException(String s) {
        super(s);
    }

    public AliasAlreadyExistsException(String s, Throwable cause) {
        super(s, cause);
    }
}
