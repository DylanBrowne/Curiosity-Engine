package com.curiosityengine.api.error;

/**
 * The position, the distance range or the sides of a part of the map in a request make no sense. The message is shown to
 * the reader.
 */
public class InvalidRangeException extends RuntimeException {

    public InvalidRangeException(String message) {
        super(message);
    }
}
