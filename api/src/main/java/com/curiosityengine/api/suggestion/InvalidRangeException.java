package com.curiosityengine.api.suggestion;

/** The position or the distance range of a request makes no sense. The message is shown to the reader. */
public class InvalidRangeException extends RuntimeException {

    public InvalidRangeException(String message) {
        super(message);
    }
}
