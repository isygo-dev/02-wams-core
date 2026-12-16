package eu.isygoit.exception;

import eu.isygoit.annotation.MsgLocale;

@MsgLocale("feature.not.enabled.exception")
public class FeatureNotEnabledException extends ManagedException {

    /**
     * Instantiates a new Feature not enabled exception.
     *
     * @param s the message
     */
    public FeatureNotEnabledException(String s) {
        super(s);
    }

    public FeatureNotEnabledException(String s, Throwable cause) {
        super(s, cause);
    }
}
