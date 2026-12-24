package com.curiosityengine.pipeline.books;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class BookParserTest {

    private final BookParser parser = new BookParser(JsonMapper.builder().build());

    @Test
    void parsesTheReply() {
        String json = """
                {"numFound": 2, "docs": [
                  {"key": "/works/OL1W", "title": " Invented Town ", "edition_count": 3, "first_publish_year": 1950,
                   "author_name": [" A. Writer ", "B. Writer"]},
                  {"key": "/works/OL2W", "title": "Undated", "author_name": ["A. Writer"]}]}""";

        assertThat(parser.books(json)).containsExactly(
                new Book("OL1W", "Invented Town", List.of("A. Writer", "B. Writer"), 1950, 3),
                new Book("OL2W", "Undated", List.of("A. Writer"), null, 0));
    }

    @Test
    void emptySubjectGivesNoBooks() {
        assertThat(parser.books("{\"numFound\": 0, \"docs\": []}")).isEmpty();
    }

    @Test
    void workWithoutTitleOrAuthorIsDropped() {
        String json = """
                {"docs": [
                  {"key": "/works/OL1W", "author_name": ["A. Writer"]},
                  {"key": "/works/OL2W", "title": "  ", "author_name": ["A. Writer"]},
                  {"key": "/works/OL3W", "title": "No authors"},
                  {"key": "/works/OL4W", "title": "Empty authors", "author_name": []},
                  {"key": "/works/OL5W", "title": "Blank author", "author_name": [" "]}]}""";

        assertThat(parser.books(json)).isEmpty();
    }

    @Test
    void workWithoutAWorkKeyIsDropped() {
        String json = """
                {"docs": [
                  {"title": "No key", "author_name": ["A. Writer"]},
                  {"key": "/books/OL1M", "title": "An edition", "author_name": ["A. Writer"]},
                  {"key": "/works/OL1W/../../x", "title": "Odd", "author_name": ["A. Writer"]},
                  {"key": "OL1W", "title": "Bare", "author_name": ["A. Writer"]}]}""";

        assertThat(parser.books(json)).isEmpty();
    }

    @Test
    void spamAuthorIsIgnored() {
        String json = """
                {"docs": [
                  {"key": "/works/OL1W", "title": "Kept",
                   "author_name": ["Phone Number List | Databases List", "A. Writer"]},
                  {"key": "/works/OL2W", "title": "Dropped",
                   "author_name": ["Phone Number List | Databases List"]}]}""";

        assertThat(parser.books(json)).containsExactly(new Book("OL1W", "Kept", List.of("A. Writer"), null, 0));
    }

    @Test
    void authorListedTwiceIsShownOnce() {
        String json = """
                {"docs": [{"key": "/works/OL1W", "title": "Twice",
                  "author_name": ["A. Writer", "B. Writer", " A. Writer "]}]}""";

        assertThat(parser.books(json))
                .containsExactly(new Book("OL1W", "Twice", List.of("A. Writer", "B. Writer"), null, 0));
    }
}
