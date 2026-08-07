package org.xxg.backend.backend.exception;

public class LicenseRequiredException extends RuntimeException {

    public LicenseRequiredException(String message) {
        super(message);
    }
}
