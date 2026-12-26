package com.curiosityengine.api.error;

/** The graph has no place that may be suggested, wherever one asks from. The message is shown to the reader. */
public class NoSuggestionsException extends RuntimeException {

    public NoSuggestionsException() {
        super("There are no places to suggest at the moment. Try again later.");
    }
}
