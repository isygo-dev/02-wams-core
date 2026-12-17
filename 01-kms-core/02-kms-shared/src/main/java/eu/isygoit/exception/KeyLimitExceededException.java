package eu.isygoit.exception;

import eu.isygoit.annotation.MsgLocale;

/**
 * A per-key quota (for example the number of on-demand rotations) has been reached.
 */
@MsgLocale("key.limit.exceeded.exception")
public class KeyLimitExceededException extends ManagedException {

    public KeyLimitExceededException(String s) {
        super(s);
    }
}
