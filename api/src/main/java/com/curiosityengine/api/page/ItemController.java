package com.curiosityengine.api.page;

import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ItemController {

    private static final Pattern QID = Pattern.compile("Q[1-9][0-9]*");

    private final PageService pages;

    ItemController(PageService pages) {
        this.pages = pages;
    }

    /** The ID is checked before the database is asked. */
    @GetMapping("/api/v1/items/{qid}")
    Page item(@PathVariable String qid) {
        if (!QID.matcher(qid).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "An item ID is a Q and a number, for example Q5317.");
        }
        return pages.page(qid);
    }
}
