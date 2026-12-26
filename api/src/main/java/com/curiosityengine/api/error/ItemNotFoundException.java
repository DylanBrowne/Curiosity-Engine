package com.curiosityengine.api.error;

/** No item has the ID that was asked for. The message is shown to the reader. */
public class ItemNotFoundException extends RuntimeException {

    public ItemNotFoundException() {
        super("There is no item with this ID. It may have left with a newer build of the data. "
                + "Check the ID, or follow a link from another page.");
    }
}
