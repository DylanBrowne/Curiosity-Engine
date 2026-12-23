package com.curiosityengine.pipeline.books;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads the raw lists of works from Open Library. No I/O, and no judgment about which books are worth
 * showing: that is {@link BookSelector}'s. Any field can be missing, and a work that cannot be linked or
 * named (no work key, title or author) is left out.
 */
@Component
class BookParser {

    private static final Pattern WORK_KEY = Pattern.compile("/works/(OL[0-9]+W)");

    private final ObjectMapper mapper;

    BookParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** The works of a reply to {@link OpenLibraryClient#subject}. */
    List<Book> subject(String json) {
        List<Book> books = new ArrayList<>();
        for (JsonNode work : mapper.readTree(json).path("works")) {
            List<String> authors = new ArrayList<>();
            for (JsonNode author : work.path("authors")) {
                addName(authors, author.path("name"));
            }
            addBook(books, work, authors);
        }
        return books;
    }

    /** The works of a reply to {@link OpenLibraryClient#author}. */
    List<Book> author(String json) {
        List<Book> books = new ArrayList<>();
        for (JsonNode work : mapper.readTree(json).path("docs")) {
            List<String> authors = new ArrayList<>();
            for (JsonNode name : work.path("author_name")) {
                addName(authors, name);
            }
            addBook(books, work, authors);
        }
        return books;
    }

    private static void addName(List<String> names, JsonNode node) {
        String name = node.asString("").strip();
        // Spammers have renamed real author records, to "Phone Number List | Databases List" for one.
        if (!name.isEmpty() && !name.contains("|")) {
            names.add(name);
        }
    }

    private static void addBook(List<Book> books, JsonNode work, List<String> authors) {
        // The key becomes a link, so only the shape of a work key is accepted.
        Matcher key = WORK_KEY.matcher(work.path("key").asString(""));
        String title = work.path("title").asString("").strip();
        if (!key.matches() || title.isEmpty() || authors.isEmpty()) {
            return;
        }
        JsonNode year = work.path("first_publish_year");
        books.add(new Book(key.group(1), title, List.copyOf(authors), year.isInt() ? year.intValue() : null,
                work.path("edition_count").asInt(0)));
    }
}
