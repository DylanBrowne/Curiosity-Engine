package com.curiosityengine.pipeline.story;

/** Picks the sentence of a place's summary that would make someone want to see it. A language model does this. */
interface StoryPicker {

    /** The name of the model. Stored answers of another one do not count. */
    String model();

    /** The version of the instructions. Stored answers of another one do not count. */
    int promptVersion();

    /**
     * Asks about one place. The picker must number {@code target.sentences()} from 1, in order, with none left out:
     * the number in the reply refers to that list.
     *
     * @return the reply as received, which may be anything; {@link AnswerCheck} reads it
     * @throws NoAnswerException     if no reply came
     * @throws IllegalStateException if no place could be answered; the message says what to change
     */
    String ask(StoryTarget target) throws NoAnswerException;

    /** No reply came: a timeout, a lost connection or an overloaded service. Asking again may work. */
    class NoAnswerException extends Exception {

        NoAnswerException(String message) {
            super(message);
        }

        NoAnswerException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
