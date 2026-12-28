package com.curiosityengine.api.page;

import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Checks of the item IDs that a request gave. A wrong one is a 400 whose text names the parameter and never its value,
 * because it may hold anything, a position too.
 */
public final class ItemIds {

    /** So many IDs fit into the address of a request, next to its headers. */
    public static final int MOST = 400;

    private static final Pattern QID = Pattern.compile("Q[1-9][0-9]*");

    private ItemIds() {
    }

    /** The ID of the page that was asked for. */
    static String one(String value) {
        return require(value, "An item ID is a Q and a number, for example Q5317.");
    }

    /** The IDs of a parameter that holds them separated by commas. Without a value there are none. */
    public static List<String> list(String parameter, @Nullable String value) {
        if (value == null || value.isEmpty()) {
            return List.of();
        }
        // With -1, an empty ID after the last comma is kept, and refused.
        String[] ids = value.split(",", -1);
        if (ids.length > MOST) {
            throw badRequest("The parameter '" + parameter + "' must hold at most " + MOST + " item IDs.");
        }
        for (String id : ids) {
            require(id, "The parameter '" + parameter + "' must hold item IDs, separated by commas. "
                    + "An item ID is a Q and a number, for example Q5317.");
        }
        return List.of(ids);
    }

    /** The ID of a parameter that may be left out: null without a value. */
    public static @Nullable String optional(String parameter, @Nullable String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return require(value,
                "The parameter '" + parameter + "' must be an item ID: a Q and a number, for example Q5317.");
    }

    private static String require(String id, String otherwise) {
        if (!QID.matcher(id).matches()) {
            throw badRequest(otherwise);
        }
        return id;
    }

    private static ResponseStatusException badRequest(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
